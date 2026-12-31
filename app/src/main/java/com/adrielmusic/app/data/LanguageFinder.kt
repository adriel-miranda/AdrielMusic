package com.adrielmusic.app.data

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.Closeable

data class LanguageResult(val found: Int, val unknown: Int, /** As que a IA reconheceu ouvindo. */ val heard: Int = 0)

/** Reconhece o idioma pelo som. */
interface LanguageListener : Closeable {
    /** Vazio quando não há certeza. */
    suspend fun languageOf(song: Song): String
}

/** As músicas sem letra no acervo seguem as outras do mesmo artista, quando quase todas são do mesmo idioma. */
suspend fun MusicDao.guessLanguages(): List<Long> {
    val songs = allSongs()
    val artistOf = mainArtists(songs)
    val known = songs.filter { it.languageState >= LanguageState.AUTO && it.language.isNotEmpty() && it.language != INSTRUMENTAL }.groupBy { artistOf(it).lowercase() }
    return songs.filter { it.languageState == LanguageState.UNKNOWN || it.languageState == LanguageState.UNSURE }.mapNotNull { song ->
        val tag = languageByScript(song.title).ifEmpty {
            val others = artistOf(song).lowercase().ifEmpty { null }?.let(known::get).orEmpty()
            val (most, count) = others.groupingBy { it.language }.eachCount().maxByOrNull { it.value } ?: return@mapNotNull null
            if (count * 5 >= others.size * 4 && (others.size > 1 || others[0].languageState == LanguageState.CHOSEN)) most else ""
        }
        if (tag.isEmpty()) null else song.id.also { foundLanguage(it, tag, LanguageState.GUESS) }
    }
}

/** Guarda o idioma que a pessoa escolheu; devolve as outras músicas que ganharam idioma por causa disso. */
suspend fun MusicDao.pickLanguage(ids: List<Long>, tag: String): List<Long> {
    chooseLanguage(ids, tag)
    return if (tag.isEmpty()) emptyList() else guessLanguages()
}

/**
 * Descobre em que idioma cada música é cantada, pela letra: a que o app já tem ou a do acervo.
 * O reconhecimento é feito no celular. Sem conexão, as que faltam esperam a próxima vez. As que ficam sem letra, a IA ouve.
 */
class LanguageFinder(
    private val dao: MusicDao,
    /** A letra, ou vazio quando o acervo não tem. Falha sem resposta da internet. */
    private val searchLyrics: suspend (Song) -> String, private val identify: suspend (String) -> String?, private val canSearch: () -> Boolean,
    private val canListen: () -> Boolean = { false }, private val openListener: () -> LanguageListener = { error("Sem IA") },
    private val pause: suspend (Long) -> Unit = { delay(it) },
) {
    private val running = Mutex()
    private val _results = MutableSharedFlow<LanguageResult>(extraBufferCapacity = 1)
    val results = _results.asSharedFlow()
    private val listening = Mutex()
    private val toHear = Channel<Unit>(Channel.CONFLATED)
    private val unreadable = HashSet<Long>()
    private var broken = false
    private var watching = false
    private var found = 0
    private var unknown = 0

    /** Confere o que entra na biblioteca enquanto o app está aberto. */
    fun watch(scope: CoroutineScope) {
        if (watching) return
        watching = true
        scope.launch { for (go in toHear) listen() }
        // As que já estavam sem idioma antes desta versão.
        toHear.trySend(Unit)
        scope.launch { keepClassifying(dao.observeWithoutLanguageCheck(), pause) { run() } }
    }

    /** Devolve quantas continuam sem resposta, ou nulo se já havia uma procura em andamento. */
    suspend fun run(): Int? {
        if (!running.tryLock()) return null
        try {
            return withContext(Dispatchers.IO) { classify() }
        } finally {
            running.unlock()
            toHear.trySend(Unit)
        }
    }

    /** Ouve as que ficaram sem idioma, uma por vez. */
    suspend fun listen() = listening.withLock {
        withContext(Dispatchers.IO) {
            val songs = dao.allSongs().filter { it.languageState == LanguageState.UNKNOWN && it.id !in unreadable }
            if (songs.isEmpty() || broken || !canListen()) return@withContext
            var heard = 0
            var unsure = 0
            // Um aparelho em que a rede não abre fica sem os palpites, e o resto do app segue.
            fun giveUp(e: Throwable) { if (e is LinkageError || e is OutOfMemoryError) broken = true else throw e }
            try {
                openListener().use { listener ->
                    for (song in songs) {
                        if (broken || !canListen()) break
                        val tag = try {
                            listener.languageOf(song)
                        } catch (e: CancellationException) {
                            throw e
                        } catch (_: Exception) {
                            // Arquivo ausente ou ilegível: fica para outra vez.
                            unreadable += song.id
                            continue
                        }
                        dao.foundLanguage(song.id, tag, if (tag.isEmpty()) LanguageState.UNSURE else LanguageState.GUESS)
                        if (tag.isEmpty()) unsure++ else heard++
                    }
                }
            } catch (e: Error) {
                giveUp(e)
            } finally {
                if (heard + unsure > 0) _results.tryEmit(LanguageResult(0, unsure, heard))
            }
        }
    }

    private suspend fun classify(): Int {
        val (ready, missing) = dao.allSongs().filter { it.languageState == LanguageState.NEW }.map { it to dao.lyrics(it.fileKey)?.text }.partition { it.second != null }
        // As que já têm letra guardada não dependem da internet.
        val queue = ArrayDeque(ready + missing)
        val total = queue.size
        var checked = 0
        var failures = 0
        val failed = HashSet<Long>()
        while (queue.isNotEmpty()) {
            val (song, saved) = queue.first()
            if (saved == null && !canSearch()) break
            queue.removeFirst()
            try {
                val tag = lyricsLanguage(saved ?: searchLyrics(song), identify)
                dao.foundLanguage(song.id, tag, if (tag.isEmpty()) LanguageState.UNKNOWN else LanguageState.AUTO)
                if (tag.isEmpty()) unknown++ else found++
                checked++
                failures = 0
                // O acervo é gratuito: um pedido por vez, com uma folga entre eles.
                if (saved == null) pause(300)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // Uma música que falha duas vezes não segura as outras.
                if (failed.add(song.id)) queue.addLast(song to saved)
                if (++failures >= 4) break
                pause(2_000L * failures)
            }
        }
        val guessed = if (checked > 0) dao.guessLanguages().size else 0
        found += guessed
        unknown = (unknown - guessed).coerceAtLeast(0)
        if (dao.countWithoutLanguageCheck() == 0 && found + unknown > 0) {
            _results.tryEmit(LanguageResult(found, unknown))
            found = 0
            unknown = 0
        }
        // Só as desta rodada: as que chegaram enquanto isso vão para a próxima, sem espera.
        return total - checked
    }
}
