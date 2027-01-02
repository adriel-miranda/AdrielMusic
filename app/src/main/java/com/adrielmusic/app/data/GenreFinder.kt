package com.adrielmusic.app.data

import com.adrielmusic.app.drive.isAway
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.Closeable
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap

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
    others.chunked(500).forEach { foundGenre(it, artistWide(genre), GenreState.AUTO) }
    return others
}

/**
 * Descobre o gênero das músicas que ainda não têm: primeiro no arquivo, depois nas outras músicas do
 * mesmo artista e, depois, na internet. Sem conexão ou com o acervo ocupado, o app insiste com pausas
 * e, se não der, as que faltam esperam a próxima vez. As que continuam sem gênero, a IA ouve.
 */
class GenreFinder(
    private val dao: MusicDao, private val readFile: (Song) -> String,
    /** Para cada artista, os gêneros marcados no primeiro dos nomes dele que o acervo conhece, ou nada. Lança [IOException] sem resposta. */
    private val searchArtists: suspend (List<List<String>>) -> List<List<Pair<String, Int>>>, private val canSearch: () -> Boolean,
    private val canListen: () -> Boolean = { false }, private val openListener: () -> GenreListener = { error("Sem IA") },
    /** O gênero das músicas de um artista que o acervo principal não conhece, procurado em outro. Lança [IOException] sem resposta. */
    private val searchElsewhere: suspend (List<Song>) -> String = { "" },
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
        scope.launch { applySureGenres() }
        scope.launch {
            keepClassifying(dao.observeWithoutGenreCheck(), pause) { run() }
        }
    }

    /** Põe os raps de anime e as bandas sem dúvida no gênero certo sempre que uma música entra, muda de nome ou recebe um gênero. Não toca no que a pessoa escolheu. */
    internal suspend fun applySureGenres() = withContext(Dispatchers.Default) {
        val seen = HashMap<Long, Int>()
        dao.observeSongs().conflate().collect { songs ->
            songs.filter { it.genreState != GenreState.CHOSEN }
                .filter { val now = listOf(it.title, it.artist, it.album, it.genre).hashCode(); seen.put(it.id, now) != now }
                .groupBy { it.sureGenre() }.forEach { (genre, list) ->
                    if (genre.isNotEmpty()) list.filter { it.genre != genre }.chunked(500).forEach { part -> dao.setSureGenre(part.map { it.id }, genre) }
                }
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
                song.genre.isEmpty() && song.genreHint == GenreHint.NONE && !song.isAway && song.id !in unreadable &&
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
        suspend fun set(songs: List<Song>, genreOf: (Song) -> String) = songs.groupBy(genreOf).forEach { (genre, list) ->
            val (better, same) = list.partition { genre.isNotEmpty() && (it.genre != genre || it.genreHint == GenreHint.GUESS) }
            better.chunked(500).forEach { part -> dao.foundGenre(part.map { it.id }, genre, GenreState.AUTO) }
            same.chunked(500).forEach { part -> dao.genreChecked(part.map { it.id }, GenreState.AUTO) }
            found += better.size
            unknown += same.count { it.genre.isEmpty() }
        }
        fun isOpen(song: Song) = song.genre.isEmpty() || song.genreHint == GenreHint.GUESS
        dao.allSongs().filter { it.genreState == GenreState.NEW }.forEach { song ->
            val genre = readFile(song)
            when {
                genre.isEmpty() || song.genreHint == GenreHint.BROAD && !refines(genre, song.genre) -> dao.genreChecked(listOf(song.id), GenreState.SEARCH)
                else -> {
                    dao.foundGenre(listOf(song.id), genre, GenreState.SEARCH, if (isBroad(genre)) GenreHint.BROAD else GenreHint.RECHECK)
                    if (!isBroad(genre)) found++
                }
            }
        }
        val songs = dao.allSongs()
        val artistOf = mainArtists(songs)
        fun keyOf(song: Song) = artistOf(song).lowercase()
        val known = songs.filter { it.genre.isNotEmpty() && (it.genreHint == GenreHint.NONE || it.genreHint == GenreHint.RECHECK) }.groupBy(::keyOf)
        val unsettled = songs.filter { (it.genre.isEmpty() || it.genreHint != GenreHint.NONE) && it.genreState != GenreState.CHOSEN }.groupBy(::keyOf)
        val toSearch = mutableListOf<List<Song>>()
        var nameless = emptyList<Song>()
        // O que dá para saber no próprio celular vem antes, para não esperar pela internet.
        for ((key, list) in unsettled) {
            val searching = list.filter { it.genreState == GenreState.SEARCH }
            val same = known[key]
            if (key.isEmpty()) { nameless = searching; continue }
            if (same == null) { toSearch += searching; continue }
            val usual = artistWide(usualGenre(same))
            fun fits(song: Song) = if (isOpen(song) || refines(usual, song.genre)) usual else song.genre
            val (recheck, others) = list.partition { it.genreHint == GenreHint.RECHECK }
            when {
                // A pessoa já disse o gênero de uma música dele: as outras ficam como estão.
                same.any { it.genreState == GenreState.CHOSEN } -> set(list) { fits(it) }
                same.any { it.genreHint == GenreHint.NONE } -> { set(others) { fits(it) }; toSearch += recheck }
                // Por enquanto, só o arquivo de outra música dele informa.
                else -> {
                    val open = others.filter(::isOpen)
                    open.chunked(500).forEach { part -> dao.foundGenre(part.map { it.id }, usual, GenreState.SEARCH, GenreHint.RECHECK) }
                    found += open.size
                    toSearch += recheck + open.map { it.copy(genre = usual, genreState = GenreState.SEARCH, genreHint = GenreHint.RECHECK) } + searching.filter { it.genreHint == GenreHint.BROAD }
                }
            }
        }
        val queue = ArrayDeque(
            toSearch.filter { it.isNotEmpty() }
                // Quem não tem gênero nenhum vem antes de quem só espera a conferência; depois, os artistas com mais músicas.
                .sortedWith(compareByDescending<List<Song>> { list -> list.any { it.genre.isEmpty() } }.thenByDescending { it.size }).chunked(TOGETHER),
        )
        var failures = 0
        /** O que o outro acervo já respondeu, pelo artista. */
        val elsewhere = ConcurrentHashMap<String, String>()
        // Sem artista, só o título pode dizer alguma coisa.
        if (nameless.isNotEmpty()) {
            val answers = if (!canSearch()) emptyMap() else together(nameless) { song -> if (isOpen(song)) searchElsewhere(listOf(song)) else song.genre }
            set(nameless.filter { answers[it] != null || !canSearch() }) { answers[it] ?: if (isOpen(it)) "" else it.genre }
            nameless.filter { canSearch() && answers[it] == null }.mapTo(pending) { it.id }
        }
        // As que não têm o que procurar na internet já podem ser ouvidas.
        toHear.trySend(Unit)
        while (queue.isNotEmpty() && canSearch()) {
            val artists = queue.removeFirst()
            try {
                val genres = searchArtists(artists.map { searchNames(artistOf(it[0])) })
                // Em um pedido com vários artistas pode faltar algum: esse é procurado sozinho. Enquanto espera a vez, o outro acervo já responde.
                val missing = artists.zip(genres).filter { it.second.isEmpty() && artists.size > 1 }.map { it.first }
                val open = missing.filter { it.any(::isOpen) }
                val quick = together(open) { list -> searchElsewhere(list).also { elsewhere[keyOf(list[0])] = it } }
                missing.forEach { list ->
                    val genre = artistWide(quick[list].orEmpty())
                    if (genre.isEmpty()) { queue.addLast(listOf(list)); return@forEach }
                    val now = list.filter(::isOpen)
                    now.chunked(500).forEach { part -> dao.foundGenre(part.map { it.id }, genre, GenreState.SEARCH, GenreHint.RECHECK) }
                    found += now.size
                    queue.addLast(listOf(list.map { if (isOpen(it)) it.copy(genre = genre, genreHint = GenreHint.RECHECK) else it }))
                }
                artists.zip(genres).forEach { (list, votes) ->
                    if (votes.isEmpty() && artists.size > 1) return@forEach
                    if (votes.isEmpty() && list.any(::isOpen)) {
                        val key = keyOf(list[0])
                        val genre = elsewhere[key] ?: searchElsewhere(list).also { elsewhere[key] = it }
                        artistWide(genre).let { top -> set(list) { if (isOpen(it)) top else it.genre } }
                    } else artistWide(mostVoted(votes)).let { top -> set(list) { if (isOpen(it)) top else betterGenre(it.genre, votes) } }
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
        val left = queue.flatten().flatten()
        left.mapTo(pending) { it.id }
        // As que já têm um gênero são conferidas em silêncio.
        return GenreResult(found, unknown, if (canSearch()) pending.size.coerceAtMost(left.count { it.genre.isEmpty() } + nameless.count { it.id in pending }) else 0)
    }

    /** Alguns pedidos ao mesmo tempo. O que falhou fica de fora da resposta. */
    private suspend fun <T> together(items: List<T>, ask: suspend (T) -> String): Map<T, String> = coroutineScope {
        val places = Semaphore(4)
        items.map { item -> async { places.withPermit { try { item to ask(item) } catch (_: IOException) { null } } } }.awaitAll().filterNotNull().toMap()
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
