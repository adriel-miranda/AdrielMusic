package com.adrielmusic.app.data

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.Closeable
import java.io.IOException

/** Quantas músicas receberam gênero e quantas ficaram sem, porque o acervo não informa. */
data class GenreResult(val found: Int, val unknown: Int, /** As que ainda esperam uma resposta da internet. */ val waiting: Int = 0, /** As que a IA ouviu e classificou. */ val guessed: Int = 0)

/** Dá um palpite de gênero pelo som. */
interface GenreListener : Closeable {
    /** Vazio quando não há certeza. */
    suspend fun genreOf(song: Song): String
}

private const val FIRST_WAIT_MS = 60_000L
private const val LAST_WAIT_MS = 15 * 60_000L

/** Repete a procura enquanto houver músicas sem resposta, com pausas cada vez maiores. */
internal suspend fun keepClassifying(pendingCount: Flow<Int>, pause: suspend (Long) -> Unit, run: suspend () -> Int?) {
    val counts = pendingCount.distinctUntilChanged()
    var wait = FIRST_WAIT_MS
    while (true) {
        val before = counts.first { it > 0 }
        pause(1_000)
        val pending = run()
        val left = counts.first()
        // Chegaram músicas durante a procura: vão para a próxima, sem espera.
        if (pending != null && left > pending) continue
        wait = if (left < before) FIRST_WAIT_MS else (wait * 2).coerceAtMost(LAST_WAIT_MS)
        // Música nova não precisa esperar.
        if (left > 0) withTimeoutOrNull(wait) { counts.first { it > left } }
    }
}

internal fun mainArtists(songs: List<Song>): (Song) -> String {
    val names = songs.mapTo(HashSet()) { it.artist.lowercase() }
    return { song -> mainArtist(song.artist) { it.lowercase() in names }.trim() }
}

/**
 * Guarda o gênero que a pessoa escolheu. As outras músicas do mesmo artista que estão sem gênero ficam com ele também;
 * devolve quais foram.
 */
suspend fun MusicDao.pickGenre(ids: List<Long>, genre: String): List<Long> {
    chooseGenre(ids, genre)
    if (genre.isEmpty()) return emptyList()
    val songs = allSongs()
    val artistOf = mainArtists(songs)
    val chosen = ids.toHashSet()
    val artists = songs.filter { it.id in chosen }.mapNotNullTo(HashSet()) { song -> artistOf(song).lowercase().ifEmpty { null } }
    val others = songs.filter { (it.genre.isEmpty() || it.genreHint == GenreHint.GUESS) && it.genreState != GenreState.CHOSEN && artistOf(it).lowercase() in artists }.map { it.id }
    others.chunked(500).forEach { foundGenre(it, genre, GenreState.AUTO) }
    return others
}

/**
 * Descobre o gênero das músicas que ainda não têm: primeiro no arquivo, depois nas outras músicas do
 * mesmo artista e, depois, na internet. Sem conexão ou com o acervo ocupado, o app insiste com pausas
 * e, se não der, as que faltam esperam a próxima vez. As que continuam sem gênero, a IA ouve.
 */
class GenreFinder(
    private val dao: MusicDao, private val readFile: (Song) -> String,
    /** Para cada artista, o gênero do primeiro dos nomes dele que o acervo conhece, ou vazio. Lança [IOException] sem resposta. */
    private val searchArtists: suspend (List<List<String>>) -> List<String>, private val canSearch: () -> Boolean,
    private val canListen: () -> Boolean = { false }, private val openListener: () -> GenreListener = { error("Sem IA") },
    private val pause: suspend (Long) -> Unit = { delay(it) },
) {
    private val running = Mutex()
    private val _results = MutableSharedFlow<GenreResult>(extraBufferCapacity = 1)
    val results = _results.asSharedFlow()

    private val listening = Mutex()
    private val toHear = Channel<Unit>(Channel.CONFLATED)
    /** Já foram procuradas nesta sessão, mas a internet ainda não respondeu. */
    @Volatile private var tried = emptySet<Long>()
    private val unreadable = HashSet<Long>()
    private var broken = false

    private var watching = false
    private var found = 0
    private var unknown = 0
    private var announced = false

    /** Classifica o que entra na biblioteca e volta às músicas que ficaram na espera enquanto o app está aberto. */
    fun watch(scope: CoroutineScope) {
        if (watching) return
        watching = true
        scope.launch { for (go in toHear) listen() }
        scope.launch {
            keepClassifying(dao.observeWithoutGenreCheck(), pause) { run() }
        }
    }

    /** Devolve quantas continuam sem resposta, ou nulo se já havia uma procura em andamento. */
    suspend fun run(): Int? {
        if (!running.tryLock()) return null
        try {
            val pending = HashSet<Long>()
            val result = withContext(Dispatchers.IO) { classify(pending) }
            found += result.found
            unknown += result.unknown
            // Avisa na primeira rodada e no fim, e não a cada nova tentativa.
            if (found + unknown > 0 && (result.waiting == 0 || !announced)) {
                _results.tryEmit(GenreResult(found, unknown, result.waiting))
                found = 0
                unknown = 0
            }
            announced = result.waiting > 0
            tried = pending
            toHear.trySend(Unit)
            return pending.size
        } finally {
            running.unlock()
        }
    }

    /** Ouve as que ficaram sem gênero, uma por vez. */
    suspend fun listen() = listening.withLock {
        withContext(Dispatchers.IO) {
            val songs = dao.allSongs().filter { song ->
                song.genre.isEmpty() && song.genreHint == GenreHint.NONE && song.id !in unreadable &&
                    (song.genreState == GenreState.AUTO || song.genreState == GenreState.SEARCH && song.id in tried)
            }
            if (songs.isEmpty() || broken || !canListen()) return@withContext
            val opened = try {
                openListener()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                // Um aparelho em que a rede não abre fica sem os palpites, e o resto do app segue.
                if (e is Exception || e is LinkageError || e is OutOfMemoryError) { broken = true; return@withContext } else throw e
            }
            var guessed = 0
            var unsure = 0
            try {
                opened.use { listener ->
                    for (song in songs) {
                        if (!canListen()) break
                        val genre = try {
                            listener.genreOf(song)
                        } catch (e: CancellationException) {
                            throw e
                        } catch (_: Exception) {
                            // Arquivo ausente ou ilegível: fica para outra vez.
                            unreadable += song.id
                            continue
                        }
                        dao.guessGenre(song.id, genre, if (genre.isEmpty()) GenreHint.UNSURE else GenreHint.GUESS)
                        if (genre.isEmpty()) unsure++ else guessed++
                    }
                }
            } finally {
                if (guessed > 0) _results.tryEmit(GenreResult(0, unsure, guessed = guessed))
            }
        }
    }

    /** [pending] recebe as que ficaram sem resposta. */
    private suspend fun classify(pending: MutableSet<Long>): GenreResult {
        var found = 0
        var unknown = 0
        suspend fun set(songs: List<Song>, genre: String) {
            // Um gênero amplo do arquivo só dá lugar a uma variação dele.
            val (better, same) = songs.partition { genre.isNotEmpty() && (it.genreHint != GenreHint.BROAD || refines(genre, it.genre)) }
            better.chunked(500).forEach { part -> dao.foundGenre(part.map { it.id }, genre, GenreState.AUTO) }
            same.chunked(500).forEach { part -> dao.genreChecked(part.map { it.id }, GenreState.AUTO) }
            found += better.size
            unknown += same.count { it.genre.isEmpty() }
        }
        dao.allSongs().filter { it.genreState == GenreState.NEW }.forEach { song ->
            val genre = readFile(song)
            when {
                song.genreHint == GenreHint.BROAD -> if (refines(genre, song.genre)) set(listOf(song), genre) else dao.genreChecked(listOf(song.id), GenreState.SEARCH)
                genre.isEmpty() -> dao.genreChecked(listOf(song.id), GenreState.SEARCH)
                isBroad(genre) -> dao.foundGenre(listOf(song.id), genre, GenreState.SEARCH, GenreHint.BROAD)
                else -> set(listOf(song), genre)
            }
        }
        val songs = dao.allSongs()
        val artistOf = mainArtists(songs)
        fun keyOf(song: Song) = artistOf(song).lowercase()
        val known = songs.filter { it.genre.isNotEmpty() && it.genreHint == GenreHint.NONE }.groupBy(::keyOf).mapValues { usualGenre(it.value) }
        val without = songs.filter { (it.genre.isEmpty() || it.genreHint != GenreHint.NONE) && it.genreState != GenreState.CHOSEN }.groupBy(::keyOf)
        // O que dá para saber no próprio celular vem antes, para não esperar pela internet.
        for ((key, list) in without) {
            if (key.isEmpty()) set(list.filter { it.genreState == GenreState.SEARCH }, "") else known[key]?.let { set(list, it) }
        }
        val queue = ArrayDeque(
            without.filterKeys { it.isNotEmpty() && it !in known }.values
                .map { list -> list.filter { it.genreState == GenreState.SEARCH } }.filter { it.isNotEmpty() }
                // Quem não tem gênero nenhum vem antes de quem só espera a variação; depois, os artistas com mais músicas.
                .sortedWith(compareByDescending<List<Song>> { list -> list.any { it.genre.isEmpty() } }.thenByDescending { it.size }).chunked(TOGETHER),
        )
        var failures = 0
        // As que não têm o que procurar na internet já podem ser ouvidas.
        toHear.trySend(Unit)
        while (queue.isNotEmpty() && canSearch()) {
            val artists = queue.removeFirst()
            try {
                val genres = searchArtists(artists.map { searchNames(artistOf(it[0])) })
                artists.zip(genres).forEach { (list, genre) ->
                    // Em um pedido com vários artistas pode faltar algum: esse é procurado sozinho.
                    if (genre.isEmpty() && artists.size > 1) queue.addLast(listOf(list)) else set(list, genre)
                }
                failures = 0
                toHear.trySend(Unit)
            } catch (e: CancellationException) {
                throw e
            } catch (_: IOException) {
                queue.addLast(artists)
                pause(PAUSES_MS.getOrNull(failures++) ?: break)
            }
        }
        queue.forEach { artists -> artists.forEach { list -> list.mapTo(pending) { it.id } } }
        return GenreResult(found, unknown, if (canSearch()) pending.size else 0)
    }

    private companion object {
        /** Entre uma falha e a tentativa seguinte. */
        val PAUSES_MS = listOf(2_000L, 4_000L, 8_000L, 15_000L, 30_000L)
        /** Artistas por pedido. */
        const val TOGETHER = 8
    }

    /** O que a pessoa escolheu vale mais do que o que o app achou. */
    private fun usualGenre(songs: List<Song>): String =
        songs.filter { it.genreState == GenreState.CHOSEN }.ifEmpty { songs }.groupingBy { it.genre }.eachCount().maxBy { it.value }.key
}
