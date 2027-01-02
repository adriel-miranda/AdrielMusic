package com.adrielmusic.app.data

import com.adrielmusic.app.drive.isAway
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.Closeable
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ConcurrentLinkedDeque
import java.util.concurrent.atomic.AtomicInteger

data class LanguageResult(val found: Int, val unknown: Int, /** As que a IA reconheceu ouvindo. */ val heard: Int = 0)

/** Reconhece o idioma pelo som. */
interface LanguageListener : Closeable {
    /** Vazio quando não há certeza. [expected] é o idioma que o título sugere: sozinho não decide, mas desempata. */
    suspend fun languageOf(song: Song, expected: String): String
}

/** As músicas sem letra no acervo seguem as outras do mesmo artista, quando quase todas são do mesmo idioma. */
suspend fun MusicDao.guessLanguages(): List<Long> {
    val songs = allSongs()
    val artistOf = mainArtists(songs)
    val known = songs.filter { it.languageState >= LanguageState.AUTO && it.language.isNotEmpty() && it.language != INSTRUMENTAL }.groupBy { artistOf(it).lowercase() }
    // Sem letra de nenhuma, valem três ou mais do artista que a IA ouviu e em que só achou um idioma.
    val heard = songs.filter { it.languageState == LanguageState.GUESS && it.language != INSTRUMENTAL }.groupBy { artistOf(it).lowercase() }
    return songs.filter { it.languageState == LanguageState.UNKNOWN || it.languageState == LanguageState.UNSURE }.mapNotNull { song ->
        val artist = artistOf(song).lowercase()
        fun byOthers(): String {
            val others = if (artist.isEmpty()) emptyList() else known[artist].orEmpty()
            val (most, count) = others.groupingBy { it.language }.eachCount().maxByOrNull { it.value }
                ?: return if (artist.isEmpty()) "" else heard[artist].orEmpty().let { list -> if (list.size >= 3) list.map { it.language }.distinct().singleOrNull().orEmpty() else "" }
            return if (count * 5 >= others.size * 4 && (others.size > 1 || others[0].languageState == LanguageState.CHOSEN)) most else ""
        }
        val tag = languageByScript(song.title).ifEmpty { byOthers() }.ifEmpty { languageByGenre(song.genre) }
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
    private val counting = Mutex()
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
            if (broken || !canListen() || nextToHear() == null) return@withContext
            var heard = 0
            var unsure = 0
            // Um aparelho em que a rede não abre fica sem os palpites, e o resto do app segue.
            fun giveUp(e: Throwable) { if (e is LinkageError || e is OutOfMemoryError) broken = true else throw e }
            try {
                openListener().use { listener ->
                    while (canListen()) {
                        val song = nextToHear() ?: break
                        val tag = try {
                            listener.languageOf(song, expected(song))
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

    /**
     * A próxima sem idioma. O que já dá para deduzir não é ouvido, nem as de um artista que ainda tem letras sendo procuradas.
     * Quem tem mais músicas vem antes: poucas ouvidas bastam para as outras dele.
     */
    private suspend fun nextToHear(): Song? {
        dao.guessLanguages()
        val songs = dao.allSongs()
        val artistOf = mainArtists(songs)
        fun keyOf(song: Song) = artistOf(song).lowercase()
        val searching = if (running.isLocked) songs.filter { it.languageState == LanguageState.NEW }.mapTo(HashSet(), ::keyOf) else emptySet()
        return songs.filter { it.languageState == LanguageState.UNKNOWN && !it.isAway && it.id !in unreadable && keyOf(it).let { key -> key.isEmpty() || key !in searching } }
            .groupBy(::keyOf).maxByOrNull { (key, list) -> if (key.isEmpty()) 0 else list.size }?.value?.first()
    }

    /** O idioma que o título e o gênero sugerem; vazio quando não dizem nada. */
    private suspend fun expected(song: Song): String = when (song.genre) {
        "K-pop" -> "ko"
        "J-rock" -> "ja"
        else -> if (song.title.count { it.isLetter() } < 8) "" else try { languageTag(identify(song.title)) } catch (e: CancellationException) { throw e } catch (_: Exception) { "" }
    }

    private suspend fun classify(): Int {
        val new = dao.allSongs().filter { it.languageState == LanguageState.NEW }
        val (ready, missing) = new.map { it to dao.lyrics(it.fileKey)?.text }.partition { it.second != null }
        // Os títulos em japonês e coreano e as letras já guardadas não dependem da internet.
        val (clear, others) = missing.partition { languageOfTitle(it.first.title).isNotEmpty() }
        clear.forEach { (song, _) -> dao.foundLanguage(song.id, languageOfTitle(song.title), LanguageState.GUESS) }
        found += clear.size
        val queue = ConcurrentLinkedDeque(ready + others)
        val total = new.size
        val checked = AtomicInteger(clear.size)
        val failures = AtomicInteger()
        val failed = ConcurrentHashMap.newKeySet<Long>()
        suspend fun work() {
            while (failures.get() < 4) {
                val (song, saved) = queue.pollFirst() ?: return
                if (saved == null && !canSearch()) return
                try {
                    val tag = lyricsLanguage(saved ?: searchLyrics(song), identify)
                    dao.foundLanguage(song.id, tag, if (tag.isEmpty()) LanguageState.UNKNOWN else LanguageState.AUTO)
                    counting.withLock { if (tag.isEmpty()) unknown++ else found++ }
                    checked.incrementAndGet()
                    failures.set(0)
                    // As que ficaram sem letra já podem ser ouvidas enquanto as outras são procuradas.
                    if (tag.isEmpty()) toHear.trySend(Unit)
                    // O acervo é gratuito: poucos pedidos por vez, com uma folga entre eles.
                    if (saved == null) pause(150)
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    // Uma música que falha duas vezes não segura as outras.
                    if (failed.add(song.id)) queue.addLast(song to saved)
                    val now = failures.incrementAndGet()
                    if (now < 4) pause(2_000L * now)
                }
            }
        }
        coroutineScope { repeat(TOGETHER) { launch { work() } } }
        val guessed = if (checked.get() > 0) dao.guessLanguages().size else 0
        found += guessed
        unknown = (unknown - guessed).coerceAtLeast(0)
        if (dao.countWithoutLanguageCheck() == 0 && found + unknown > 0) {
            _results.tryEmit(LanguageResult(found, unknown))
            found = 0
            unknown = 0
        }
        // Só as desta rodada: as que chegaram enquanto isso vão para a próxima, sem espera.
        return total - checked.get()
    }

    private companion object {
        /** Letras procuradas ao mesmo tempo. */
        const val TOGETHER = 4
    }
}
