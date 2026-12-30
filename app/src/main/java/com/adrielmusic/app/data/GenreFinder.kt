package com.adrielmusic.app.data

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.IOException

/** Quantas músicas receberam gênero e quantas ficaram sem, porque o acervo não informa. */
data class GenreResult(val found: Int, val unknown: Int, /** As que ainda esperam uma resposta da internet. */ val waiting: Int = 0)

private fun mainArtists(songs: List<Song>): (Song) -> String {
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
    val others = songs.filter { it.genre.isEmpty() && it.genreState != GenreState.CHOSEN && artistOf(it).lowercase() in artists }.map { it.id }
    others.chunked(500).forEach { foundGenre(it, genre, GenreState.AUTO) }
    return others
}

/**
 * Descobre o gênero das músicas que ainda não têm: primeiro no arquivo, depois nas outras músicas do
 * mesmo artista e, por último, na internet. Sem conexão ou com o acervo ocupado, o app insiste com pausas
 * e, se não der, as que faltam esperam a próxima vez.
 */
class GenreFinder(
    private val dao: MusicDao, private val readFile: (Song) -> String,
    /** Para cada artista, o gênero do primeiro dos nomes dele que o acervo conhece, ou vazio. Lança [IOException] sem resposta. */
    private val searchArtists: suspend (List<List<String>>) -> List<String>, private val canSearch: () -> Boolean,
    private val pause: suspend (Long) -> Unit = { delay(it) },
) {
    private val running = Mutex()
    private val _results = MutableSharedFlow<GenreResult>(extraBufferCapacity = 1)
    val results = _results.asSharedFlow()

    private var watching = false
    private var found = 0
    private var unknown = 0
    private var announced = false

    /** Classifica o que entra na biblioteca e volta às músicas que ficaram na espera enquanto o app está aberto. */
    fun watch(scope: CoroutineScope) {
        if (watching) return
        watching = true
        scope.launch {
            val counts = dao.observeWithoutGenreCheck().distinctUntilChanged()
            var wait = FIRST_WAIT_MS
            while (true) {
                val before = counts.first { it > 0 }
                pause(1_000)
                run()
                val left = counts.first()
                wait = if (left < before) FIRST_WAIT_MS else (wait * 2).coerceAtMost(LAST_WAIT_MS)
                // Música nova não precisa esperar.
                if (left > 0) withTimeoutOrNull(wait) { counts.first { it > left } }
            }
        }
    }

    suspend fun run() {
        if (!running.tryLock()) return
        try {
            val result = withContext(Dispatchers.IO) { classify() }
            found += result.found
            unknown += result.unknown
            // Avisa na primeira rodada e no fim, e não a cada nova tentativa.
            if (found + unknown > 0 && (result.waiting == 0 || !announced)) {
                _results.tryEmit(GenreResult(found, unknown, result.waiting))
                found = 0
                unknown = 0
            }
            announced = result.waiting > 0
        } finally {
            running.unlock()
        }
    }

    private suspend fun classify(): GenreResult {
        var found = 0
        var unknown = 0
        suspend fun set(songs: List<Song>, genre: String) {
            songs.chunked(500).forEach { part -> dao.foundGenre(part.map { it.id }, genre, GenreState.AUTO) }
            if (genre.isEmpty()) unknown += songs.size else found += songs.size
        }
        dao.allSongs().filter { it.genreState == GenreState.NEW }.forEach { song ->
            val genre = readFile(song)
            if (genre.isEmpty()) dao.foundGenre(listOf(song.id), "", GenreState.SEARCH) else set(listOf(song), genre)
        }
        val songs = dao.allSongs()
        val artistOf = mainArtists(songs)
        fun keyOf(song: Song) = artistOf(song).lowercase()
        val known = songs.filter { it.genre.isNotEmpty() }.groupBy(::keyOf).mapValues { usualGenre(it.value) }
        val without = songs.filter { it.genre.isEmpty() && it.genreState != GenreState.CHOSEN }.groupBy(::keyOf)
        // O que dá para saber no próprio celular vem antes, para não esperar pela internet.
        for ((key, list) in without) {
            if (key.isEmpty()) set(list.filter { it.genreState == GenreState.SEARCH }, "") else known[key]?.let { set(list, it) }
        }
        if (!canSearch()) return GenreResult(found, unknown)
        val queue = ArrayDeque(
            without.filterKeys { it.isNotEmpty() && it !in known }.values
                .map { list -> list.filter { it.genreState == GenreState.SEARCH } }.filter { it.isNotEmpty() }
                // Os artistas com mais músicas primeiro.
                .sortedByDescending { it.size }.chunked(TOGETHER),
        )
        var failures = 0
        while (queue.isNotEmpty() && canSearch()) {
            val artists = queue.removeFirst()
            try {
                val genres = searchArtists(artists.map { searchNames(artistOf(it[0])) })
                artists.zip(genres).forEach { (list, genre) ->
                    // Em um pedido com vários artistas pode faltar algum: esse é procurado sozinho.
                    if (genre.isEmpty() && artists.size > 1) queue.addLast(listOf(list)) else set(list, genre)
                }
                failures = 0
            } catch (e: CancellationException) {
                throw e
            } catch (_: IOException) {
                queue.addLast(artists)
                pause(PAUSES_MS.getOrNull(failures++) ?: break)
            }
        }
        return GenreResult(found, unknown, queue.sumOf { artists -> artists.sumOf { it.size } })
    }

    private companion object {
        /** Entre uma falha e a tentativa seguinte. */
        val PAUSES_MS = listOf(2_000L, 4_000L, 8_000L, 15_000L, 30_000L)
        /** Artistas por pedido. */
        const val TOGETHER = 8
        const val FIRST_WAIT_MS = 60_000L
        const val LAST_WAIT_MS = 15 * 60_000L
    }

    /** O que a pessoa escolheu vale mais do que o que o app achou. */
    private fun usualGenre(songs: List<Song>): String =
        songs.filter { it.genreState == GenreState.CHOSEN }.ifEmpty { songs }.groupingBy { it.genre }.eachCount().maxBy { it.value }.key
}
