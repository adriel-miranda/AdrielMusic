package com.adrielmusic.app.data

import com.adrielmusic.app.drive.isAway
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.ConcurrentLinkedDeque
import java.util.concurrent.atomic.AtomicInteger

/** Se a IA pode escrever letras agora, ou o que falta. */
enum class WriterNeed { READY, DOWNLOAD, WIFI, SPACE, WEAK, BATTERY, GONE, OFF }

/** Escreve a letra de uma música ouvindo-a, no próprio aparelho. */
interface LyricsWriter {
    fun need(): WriterNeed
    suspend fun download(onProgress: (Float) -> Unit)
    /** A letra no formato LRC, ou nulo quando não deu para entender o canto. */
    suspend fun write(song: Song, onProgress: (Float) -> Unit): String?
}

/** O que a IA está fazendo, para a tela da letra. */
data class WriterState(val need: WriterNeed = WriterNeed.OFF, /** De 0 a 1; nulo quando não está baixando. */ val downloading: Float? = null, val writing: String? = null, val progress: Float = 0f)

data class LyricsResult(val found: Int, val written: Int)

/**
 * Coloca a letra em toda a biblioteca sem ninguém pedir: procura nos acervos e, para as que nenhum tem, a IA ouve a música e
 * escreve. Uma letra de verdade que apareça depois entra no lugar da que a IA escreveu.
 */
class LyricsFinder(
    private val dao: MusicDao,
    /** Procura e guarda a letra; devolve se a música passou a ter uma de verdade. Falha sem resposta da internet. */
    private val search: suspend (Song) -> Boolean, private val canSearch: () -> Boolean, private val writer: LyricsWriter,
    /** As que a procura de idiomas ainda vai buscar. */
    private val waitLanguages: () -> Boolean = { false },
    private val now: () -> Long = System::currentTimeMillis, private val pause: suspend (Long) -> Unit = { delay(it) },
) {
    private val _state = MutableStateFlow(WriterState())
    val state = _state.asStateFlow()
    private val _changed = MutableSharedFlow<String>(extraBufferCapacity = 64)
    /** O arquivo de cada música que acabou de ganhar uma letra. */
    val changed = _changed.asSharedFlow()
    private val _results = MutableSharedFlow<LyricsResult>(extraBufferCapacity = 4)
    val results = _results.asSharedFlow()
    private val searching = Mutex()
    private val writing = Mutex()
    private val toSearch = Channel<Unit>(Channel.CONFLATED)
    private val toWrite = Channel<Unit>(Channel.CONFLATED)
    private val unreadable = HashSet<String>()
    private var broken = false
    private var watching = false
    /** A música que a pessoa abriu passa na frente. */
    @Volatile private var wanted: String? = null

    fun watch(scope: CoroutineScope) {
        if (watching) return
        watching = true
        scope.launch { dao.observeSongCount().distinctUntilChanged().collect { toSearch.trySend(Unit) } }
        scope.launch { dao.observeWithoutLanguageCheck().distinctUntilChanged().collect { toSearch.trySend(Unit) } }
        // De tempos em tempos também: a internet, o Wi-Fi e o espaço livre mudam.
        scope.launch { while (true) { withTimeoutOrNull(EVERY_MS) { toSearch.receive() }; pause(1_000); quietly { run() } } }
        scope.launch { while (true) { withTimeoutOrNull(EVERY_MS) { toWrite.receive() }; quietly { write() } } }
    }

    /** Um erro aqui, como falta de espaço para gravar, não pode fechar o app: a próxima volta tenta de novo. */
    private suspend fun quietly(work: suspend () -> Unit) { try { work() } catch (e: CancellationException) { throw e } catch (_: Exception) {} }

    /** Uma escolha mudou nas configurações. */
    fun check() { toSearch.trySend(Unit); toWrite.trySend(Unit) }

    /** A pessoa está com esta música aberta e ela não tem letra. */
    fun want(song: Song) { if (wanted != song.fileKey) { wanted = song.fileKey; toWrite.trySend(Unit) } }

    private fun List<Song>.inOrder() = sortedWith(compareBy({ it.fileKey != wanted }, { -it.lastPlayedAt }, { -it.favoritedAt }, { -it.id }))

    suspend fun run() {
        if (!searching.tryLock()) return
        try { withContext(Dispatchers.IO) { searchAll() } } finally { searching.unlock(); toWrite.trySend(Unit) }
    }

    private suspend fun searchAll() {
        if (!canSearch()) return
        val kinds = dao.lyricsKinds().associate { it.fileKey to it.rule }
        val tries = dao.lyricsTries().associateBy { it.fileKey }
        val queue = ConcurrentLinkedDeque(dao.allSongs().filter { song ->
            val kind = kinds[song.fileKey]
            val tried = tries[song.fileKey]?.takeIf { it.asked == song.askedLyrics }
            (kind == null || kind == Lyrics.AI) && (tried == null || tried.isOld(now())) && !(waitLanguages() && song.languageState == LanguageState.NEW)
        }.inOrder())
        val found = AtomicInteger()
        val failures = AtomicInteger()
        coroutineScope {
            repeat(TOGETHER) {
                launch {
                    while (failures.get() < 3 && canSearch()) {
                        val song = queue.pollFirst() ?: break
                        try {
                            if (search(song)) { found.incrementAndGet(); _changed.tryEmit(song.fileKey) }
                            failures.set(0)
                            pause(150)
                        } catch (e: CancellationException) {
                            throw e
                        } catch (_: Exception) {
                            // Sem internet: as que faltam esperam a próxima vez.
                            pause(1_000L * failures.incrementAndGet())
                        }
                    }
                }
            }
        }
        if (found.get() > 0) _results.tryEmit(LyricsResult(found.get(), 0))
    }

    /** As que já foram procuradas e continuam sem letra, uma por vez. */
    suspend fun write() {
        if (!writing.tryLock()) return
        var written = 0
        try {
            withContext(Dispatchers.IO) {
                while (!broken) {
                    val need = writer.need()
                    _state.value = WriterState(need)
                    if (need != WriterNeed.READY && need != WriterNeed.DOWNLOAD) break
                    val song = nextToWrite() ?: break
                    if (need == WriterNeed.DOWNLOAD) {
                        // Sem internet no meio do caminho, continua depois de onde parou.
                        try {
                            _state.value = WriterState(need, downloading = 0f)
                            writer.download { _state.value = WriterState(need, downloading = (it * 100).toInt() / 100f) }
                        } catch (e: CancellationException) { throw e } catch (_: Exception) { break }
                        continue
                    }
                    _state.value = WriterState(need, writing = song.fileKey)
                    val lrc = try {
                        writer.write(song) { _state.value = WriterState(need, writing = song.fileKey, progress = (it * 100).toInt() / 100f) }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        // Arquivo ausente ou ilegível: fica para outra vez.
                        unreadable += song.fileKey
                        continue
                    }
                    if (lrc == null) {
                        dao.saveLyricsTry(dao.lyricsTry(song.fileKey)?.copy(heard = true) ?: LyricsTry(song.fileKey, song.askedLyrics, 0, heard = true))
                    } else if (dao.addAiLyrics(Lyrics(song.fileKey, parseLrc(lrc).map { it.text }.filter { it.isNotEmpty() }.joinToString("\n"), Lyrics.HEARD + "\n" + lrc, rule = Lyrics.AI))) {
                        written++
                        _changed.tryEmit(song.fileKey)
                    }
                }
            }
        } catch (e: Error) {
            // Um aparelho em que a rede não abre fica sem esta parte, e o resto do app segue.
            if (e is LinkageError || e is OutOfMemoryError) broken = true else throw e
        } finally {
            _state.value = WriterState(if (broken) WriterNeed.WEAK else writer.need())
            if (written > 0) _results.tryEmit(LyricsResult(0, written))
            writing.unlock()
        }
    }

    private suspend fun nextToWrite(): Song? {
        val has = dao.lyricsKinds().mapTo(HashSet()) { it.fileKey }
        val tries = dao.lyricsTries().associateBy { it.fileKey }
        return dao.allSongs().filter { song ->
            val tried = tries[song.fileKey]
            song.fileKey !in has && !song.isAway && song.fileKey !in unreadable && tried?.heard != true && song.durationMs in SHORTEST_MS..LONGEST_MS && canWrite(song) &&
                // Primeiro os acervos: a letra de verdade é sempre melhor.
                (tried?.asked == song.askedLyrics && tried.searchedAt > 0 || !canSearch())
        }.inOrder().firstOrNull()
    }

    companion object {
        private const val TOGETHER = 3
        private const val EVERY_MS = 5 * 60_000L
        private const val SHORTEST_MS = 30_000L
        private const val LONGEST_MS = 12 * 60_000L
        /** Os idiomas em que a IA sabe escrever. */
        private val WRITTEN = "bg hr cs da nl en et fi fr de el hu it lv lt mt pl pt ro sk sl es sv ru uk".split(" ").toSet()

        /** Sem idioma definido, ela tenta; só não quando o título já mostra que é em outro alfabeto. */
        fun canWrite(song: Song) = if (song.language.isNotEmpty()) song.language.substringBefore('-') in WRITTEN else languageOfTitle(song.title).let { it.isEmpty() || it in WRITTEN }
    }
}
