package com.adrielmusic.app.drive

import android.app.PendingIntent
import android.content.ContentUris
import android.content.Context
import android.net.ConnectivityManager
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.webkit.MimeTypeMap
import androidx.core.net.toUri
import com.adrielmusic.app.data.DriveFile
import com.adrielmusic.app.data.MusicRepository
import com.adrielmusic.app.data.Settings
import com.adrielmusic.app.data.KeptOffline
import com.adrielmusic.app.data.Song
import com.adrielmusic.app.playback.SongShrinker
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.InterruptedIOException
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import android.os.SystemClock
import java.io.FileNotFoundException
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import kotlin.coroutines.coroutineContext

enum class Link { NONE, METERED, FREE }

/** O que aconteceu com a música que a pessoa acabou de marcar para ficar offline. */
enum class Kept { HERE, DOWNLOADED, WAITS_WIFI, NO_INTERNET, NO_SPACE, GONE }

data class DriveWork(val label: String, val done: Int, val total: Int)

data class DriveState(val work: DriveWork? = null, val problem: DriveProblem? = null, /** Nulo = não se sabe ou sem limite. */ val freeBytes: Long? = null, /** O que não pôde ser lido ou mandado. */ val failed: Int = 0,
    /** As que estão descendo para ficar sempre no celular. */ val keeping: DriveWork? = null, /** As versões compactadas em andamento. */ val shrinking: DriveWork? = null,
)

/** As músicas que já estão no Drive e ainda ocupam o celular. */
class FreePlan(val songs: List<Song>, val bytes: Long, /** Pede a confirmação do Android para apagar os arquivos das pastas do celular. */ val confirm: PendingIntent?, /** As que só a pessoa pode apagar. */ val byHand: Int, /** As marcadas para ficar offline, que não saem. */ val kept: Int = 0, /** As que ainda não têm a versão compactada. */ val unready: Int = 0)

/** Guarda as músicas no Google Drive e traz de volta, na hora, a que vai tocar. */
class DriveSongs(
    private val context: Context, private val repository: MusicRepository, private val api: DriveApi,
    private val settings: () -> Settings, /** Compacta a música do primeiro endereço no arquivo. */ private val compact: suspend (String, File) -> Unit = { _, _ -> throw IOException() },
    private val isRested: () -> Boolean = { true }, /** Quanto a música espera pela original quando a versão compactada já está aqui. */ private val patience: Long = 8_000, private val link: () -> Link = { linkOf(context) },
) {
    private val dao = repository.dao
    private val resolver = context.contentResolver
    private val _state = MutableStateFlow(DriveState())
    val state = _state.asStateFlow()
    /** A lista do Drive e o envio mexem na mesma tabela: um por vez. */
    private val working = Mutex()
    private val isOn get() = settings().driveAccount.isNotEmpty()
    private val limit get() = settings().driveCacheMb * 1_000_000L

    private suspend fun <T> guarded(work: suspend () -> T): T? = try {
        withContext(Dispatchers.IO) { work() }.also { _state.update { now -> now.copy(problem = null) } }
    } catch (e: CancellationException) {
        throw e
    } catch (e: DriveException) {
        _state.update { now -> now.copy(problem = e.problem) }; null
    } catch (_: IOException) {
        _state.update { now -> now.copy(problem = DriveProblem.OFFLINE) }; null
    } finally {
        _state.update { now -> now.copy(work = null) }
    }

    /** A conta que entrou agora; nula se o Google recusou ou se não é a [only], quando há uma certa. */
    suspend fun connected(only: String = ""): String? = guarded {
        api.about().also {
            if (only.isNotEmpty() && !it.email.equals(only, ignoreCase = true)) throw DriveException(DriveProblem.WRONG_ACCOUNT)
            _state.update { now -> now.copy(freeBytes = it.freeBytes) }
        }.email
    }

    /**
     * Confere o que há no Drive: religa as músicas que sumiram do celular e traz para a lista as que só estão lá, como em um
     * celular novo. As que a pessoa retirou continuam fora. Devolve quantas entraram.
     */
    suspend fun sync(asked: Boolean = false): Int = if (!isOn) 0 else working.withLock { guarded { look(asked) } ?: 0 }

    private suspend fun look(asked: Boolean): Int {
        val files = api.songs()
        dao.replaceDriveFiles(files)
        _state.update { now -> now.copy(freeBytes = api.about().freeBytes) }
        val out = dao.ignoredFiles().filter { it.keepOut || !asked }.mapTo(HashSet()) { it.fileKey }
        val known = dao.allSongs().mapTo(HashSet()) { it.fileKey }
        val added = repository.addFromDrive(files.filter { it.fileKey !in known && it.fileKey !in out })
        repository.refreshAvailability()
        return added
    }

    /** Manda as que faltam, uma a uma, só no Wi-Fi e enquanto a função estiver ligada. De onde parou, continua depois. */
    suspend fun upload() {
        if (!isOn || !settings().driveUpload || link() != Link.FREE || !working.tryLock()) return
        try {
            guarded {
                look(asked = false)
                val there = dao.driveFiles().mapTo(HashSet()) { it.fileKey }
                val missing = repository.missing.value
                val queue = dao.allSongs().filter { !it.isInDrive && it.fileKey !in there && it.id !in missing }.sortedByDescending { it.lastPlayedAt }
                if (queue.isEmpty()) { _state.update { now -> now.copy(failed = 0) }; return@guarded }
                val folder = api.folder()
                var failed = 0
                var inARow = 0
                queue.forEachIndexed { i, song ->
                    coroutineContext.ensureActive()
                    if (!settings().driveUpload || link() != Link.FREE) return@guarded
                    _state.update { now -> now.copy(work = DriveWork("Mandando para o Drive", i, queue.size), failed = failed) }
                    try {
                        dao.saveDriveFiles(listOf(send(song, folder)))
                        inARow = 0
                    } catch (e: DriveException) {
                        throw e
                    } catch (e: FileNotFoundException) {
                        failed++
                    } catch (e: IOException) {
                        // Uma falha pode ser do arquivo; várias seguidas são da conexão.
                        failed++
                        if (++inARow >= 3) throw e
                    } catch (_: SecurityException) {
                        failed++
                    }
                }
                _state.update { now -> now.copy(failed = failed, freeBytes = api.about().freeBytes) }
            }
        } finally {
            working.unlock()
        }
    }

    private fun send(song: Song, folder: String): DriveFile {
        val uri = song.uri.toUri()
        val size = resolver.openAssetFileDescriptor(uri, "r")?.use { it.length } ?: throw FileNotFoundException(song.uri)
        if (size <= 0) throw FileNotFoundException(song.uri)
        val extension = DriveApi.extensionOf(if (uri.scheme == "file") uri.lastPathSegment.orEmpty() else song.fileKey.substringBeforeLast('|'))
        val name = listOf(song.artist, song.title).filter { it.isNotBlank() }.joinToString(" - ").replace(Regex("""[\\/:*?"<>|\n]"""), "_").take(150) + if (extension.isEmpty()) "" else ".$extension"
        val mime = MimeTypeMap.getSingleton().getMimeTypeFromExtension(extension) ?: "audio/mpeg"
        return api.upload(DriveFile(song.fileKey, "", size, extension, song.title, song.artist, song.album, song.durationMs), name, mime, folder) { resolver.openInputStream(uri) ?: throw FileNotFoundException(song.uri) }
    }

    // ---- Sem ninguém pedir -----------------------------------------------------------------------

    /** Um trabalho por vez: quem pede durante ele espera, e o que mudou nesse meio-tempo ganha outra volta. */
    private class Turn(private val work: suspend () -> Unit) {
        private val busy = Mutex()
        @Volatile private var again = false
        suspend fun run() {
            again = true
            busy.withLock {
                while (again) {
                    again = false
                    try { work() } catch (e: Throwable) { again = true; throw e }
                }
            }
        }
    }
    private val uploading = Turn(::upload)
    private val keeping = Turn(::keepOffline)
    private val shrinking = Turn(::shrink)

    /** Manda as que faltam, baixa as marcadas para ficar offline e faz as versões compactadas. */
    suspend fun chores() {
        if (!isOn) return
        coroutineScope {
            launch { keeping.run() }
            launch { shrinking.run() }
            uploading.run()
            // As que acabaram de subir.
            launch { shrinking.run() }
        }
    }

    /**
     * Traz agora a original de uma música marcada pela própria pessoa, sem esperar a fila das playlists. Vale também nos dados
     * móveis, se ela deixou o Drive usá-los.
     */
    suspend fun keepNow(song: Song): Kept = withContext(Dispatchers.IO) {
        val id = song.driveId ?: return@withContext Kept.HERE
        val wasHere = DriveCache.original(id) != null
        if (!wasHere) {
            when (blocked()) { null -> Unit; DriveProblem.WIFI_ONLY -> return@withContext Kept.WAITS_WIFI; else -> return@withContext Kept.NO_INTERNET }
            if (context.noBackupFilesDir.usableSpace < (dao.driveFile(song.fileKey)?.size ?: 0) + RESERVE) return@withContext Kept.NO_SPACE
        }
        try {
            fetch(id, original = true)
        } catch (e: DriveException) {
            return@withContext if (e.problem == DriveProblem.GONE) Kept.GONE else Kept.NO_INTERNET
        } catch (_: IOException) {
            return@withContext Kept.NO_INTERNET
        }
        // Na pasta das marcadas, o limite de espaço não a apaga.
        if (song.fileKey in dao.keptSongs().map { it.fileKey }) DriveCache.file(id).let { if (it.isFile) it.renameTo(DriveCache.kept(id)) }
        if (wasHere) Kept.HERE else Kept.DOWNLOADED
    }

    /** As marcadas passam a ter o arquivo original em uma pasta sem limite; as desmarcadas voltam para a das recentes. */
    private suspend fun keepOffline() = withContext(Dispatchers.IO) {
        if (!isOn) return@withContext
        // Primeiro as escolhidas uma a uma; depois, as das playlists e das favoritas.
        val marked = dao.kept().toSet()
        val ids = dao.keptSongs().sortedByDescending { KeptOffline.song(it.fileKey) in marked }.mapNotNull { it.driveId }
        val wanted = ids.toHashSet()
        DriveCache.keptFiles.filter { it.name !in wanted }.forEach { file -> file.setLastModified(System.currentTimeMillis()); file.renameTo(DriveCache.file(file.name)) }
        DriveCache.trim(limit)
        ids.forEach { id -> DriveCache.file(id).let { if (it.isFile) it.renameTo(DriveCache.kept(id)) } }
        try {
            val sizes = dao.driveFiles().associate { it.driveId to it.size }
            val lacking = ids.filter { !DriveCache.kept(it).isFile }
            for ((i, id) in lacking.withIndex()) {
                coroutineContext.ensureActive()
                if (!isOn || link() != Link.FREE || context.noBackupFilesDir.usableSpace < (sizes[id] ?: 0) + RESERVE) break
                _state.update { now -> now.copy(keeping = DriveWork("Baixando para ficar offline", i, lacking.size)) }
                try {
                    api.download(id, DriveCache.kept(id))
                } catch (e: DriveException) {
                    // A que sumiu do Drive não impede as outras.
                    if (e.problem != DriveProblem.GONE) throw e
                }
            }
        } catch (e: DriveException) {
            _state.update { now -> now.copy(problem = e.problem) }
        } catch (_: IOException) {
            _state.update { now -> now.copy(problem = DriveProblem.OFFLINE) }
        } finally {
            _state.update { now -> now.copy(keeping = null) }
        }
    }

    /** Uma versão compactada de cada música que está no Drive. A do celular é lida nele mesmo; a que já saiu é baixada no Wi-Fi e apagada em seguida. */
    private suspend fun shrink() = withContext(Dispatchers.IO) {
        if (!isOn || !settings().driveSmall) return@withContext
        val files = dao.driveFiles().associateBy { it.fileKey }
        val missing = repository.missing.value
        val lacking = dao.allSongs().filter { song -> song.id !in missing && files[song.fileKey]?.let { !DriveCache.small(it.driveId).isFile } == true }.sortedByDescending { it.lastPlayedAt }
        try {
            for ((i, song) in lacking.withIndex()) {
                coroutineContext.ensureActive()
                val file = files.getValue(song.fileKey)
                if (!isOn || !settings().driveSmall || !isRested() || context.noBackupFilesDir.usableSpace < file.size * 2 + RESERVE) break
                _state.update { now -> now.copy(shrinking = DriveWork("Fazendo as versões menores", i, lacking.size)) }
                try {
                    shrinkOne(song, file)
                } catch (e: DriveException) {
                    if (e.problem != DriveProblem.GONE) { _state.update { now -> now.copy(problem = e.problem) }; break }
                } catch (_: IOException) {
                    // Arquivo ilegível ou conexão que caiu: fica para a próxima vez.
                } catch (_: SecurityException) {
                }
            }
        } finally {
            _state.update { now -> now.copy(shrinking = null) }
        }
    }

    private suspend fun shrinkOne(song: Song, file: DriveFile) {
        val target = DriveCache.small(file.driveId)
        val fetched = File(target.path + ".baixada")
        val made = File(target.path + ".nova")
        try {
            val source = when {
                !song.isInDrive -> song.uri
                else -> (DriveCache.original(file.driveId) ?: if (link() == Link.FREE) fetched.also { api.download(file.driveId, it) } else return).toUri().toString()
            }
            val expected = SongShrinker.bytesFor(song.durationMs)
            val done = file.size > expected * 11 / 10 && try {
                compact(source, made)
                // Uma versão pela metade não serve: a original vai sair do celular.
                made.length() in expected / 3 until file.size
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                false
            }
            // A que já é pequena, ou que o celular não conseguiu compactar, fica como é.
            if (!done) resolver.openInputStream(source.toUri())?.use { input -> made.outputStream().use { input.copyTo(it) } } ?: throw FileNotFoundException(source)
            if (settings().driveSmall && !made.renameTo(target)) throw IOException()
        } finally {
            fetched.delete()
            made.delete()
        }
    }

    /** Se dá para tocar sem esperar por uma internet que não há. */
    fun canPlayNow(song: Song) = !song.isAway || when (link()) { Link.NONE -> false; Link.METERED -> settings().driveOnMobile; Link.FREE -> true }

    // ---- Espaço no celular -----------------------------------------------------------------------

    private fun Song.isInsideApp() = uri.startsWith("file:")

    /**
     * Tira do celular, sem ninguém pedir, as que já têm a versão compactada. As de dentro do app saem aqui mesmo; para as das
     * pastas do celular, devolve o pedido ao Android, que só pode ser feito com o app aberto. As ouvidas há pouco esperam.
     */
    suspend fun autoFree(): PendingIntent? {
        if (!isOn || !settings().driveAuto || !settings().driveSmall || link() == Link.NONE) return null
        val plan = planToFree(playedBefore = System.currentTimeMillis() - 30 * 60_000) ?: return null
        free(plan.songs)
        return plan.confirm
    }

    /** O que pode sair do celular. Confere antes, no próprio Drive, que cada arquivo está lá. Nulo sem conexão. */
    suspend fun planToFree(playedBefore: Long = Long.MAX_VALUE): FreePlan? = working.withLock {
        guarded {
            look(asked = false)
            val there = dao.driveFiles().associateBy { it.fileKey }
            val missing = repository.missing.value
            val kept = dao.keptSongs().mapTo(HashSet()) { it.id }
            val (staying, going) = dao.allSongs().filter { !it.isInDrive && it.fileKey in there && it.id !in missing && it.lastPlayedAt < playedBefore }.partition { it.id in kept }
            val (here, unready) = going.partition { !settings().driveSmall || DriveCache.small(there.getValue(it.fileKey).driveId).isFile }
            val files = here.filterNot { it.isInsideApp() }
            val media = files.mapNotNull { song -> mediaUri(song.uri.toUri()) }
            val ask = if (Build.VERSION.SDK_INT >= 30 && media.isNotEmpty()) runCatching { MediaStore.createDeleteRequest(resolver, media) }.getOrNull() else null
            FreePlan(here, here.sumOf { there.getValue(it.fileKey).size }, ask, if (ask == null) files.size else files.size - media.size, staying.size, unready.size)
        }
    }

    private fun mediaUri(uri: Uri): Uri? = when {
        Build.VERSION.SDK_INT < 30 -> null
        uri.authority == MediaStore.AUTHORITY -> uri
        else -> runCatching { MediaStore.getMediaUri(context, uri) }.getOrNull()
    }?.takeIf { runCatching { ContentUris.parseId(it) }.getOrDefault(-1) > 0 }

    /** Guarda uma cópia das mais ouvidas, até metade do espaço combinado, para continuarem tocando sem internet. */
    suspend fun keepFavorites(songs: List<Song>) = withContext(Dispatchers.IO) {
        // Com as versões menores, todas já tocam sem internet.
        if (settings().driveSmall) return@withContext
        val plays = dao.allListens().groupingBy { it.fileKey }.eachCount()
        val files = dao.driveFiles().associateBy { it.fileKey }
        var room = minOf(limit / 2, (DriveCache.dir?.parentFile?.usableSpace ?: 0) / 3)
        for (song in songs.sortedWith(compareByDescending<Song> { plays[it.fileKey] ?: 0 }.thenByDescending { it.lastPlayedAt })) {
            val file = files[song.fileKey] ?: continue
            if (file.size > room) break
            val target = DriveCache.file(file.driveId)
            if (!target.isFile) runCatching {
                resolver.openInputStream(song.uri.toUri())!!.use { input -> File(target.path + ".parte").let { part -> part.outputStream().use { input.copyTo(it) }; part.renameTo(target) } }
                target.setLastModified(song.lastPlayedAt.coerceAtLeast(1))
            }
            room -= file.size
        }
    }

    /** Apaga as que estão dentro do app. As das pastas do celular já foram apagadas pelo Android, com a confirmação dele. */
    suspend fun free(songs: List<Song>) = withContext(Dispatchers.IO) {
        for (song in songs.filter { it.isInsideApp() }) {
            val file = dao.driveFile(song.fileKey) ?: continue
            dao.updateUri(song.id, file.uri)
            song.uri.toUri().path?.let(::File)?.delete()
        }
        repository.refreshAvailability()
    }

    /** Baixa todas de volta para dentro do app. Falso se não terminou. */
    suspend fun bringBack(): Boolean = working.withLock {
        guarded {
            val files = dao.driveFiles().associateBy { it.driveId }
            val songs = dao.allSongs().filter { it.isInDrive }
            val needed = songs.sumOf { files[it.driveId]?.size ?: 0 }
            if (needed > context.filesDir.usableSpace - 300_000_000) { _state.update { now -> now.copy(failed = songs.size) }; return@guarded false }
            var failed = 0
            songs.forEachIndexed { i, song ->
                coroutineContext.ensureActive()
                _state.update { now -> now.copy(work = DriveWork("Trazendo para o celular", i, songs.size)) }
                try {
                    repository.keepInside(song, fetch(song.driveId!!, original = true))
                    DriveCache.forget(song.driveId!!)
                } catch (e: DriveException) {
                    if (e.problem != DriveProblem.GONE) throw e
                    failed++
                }
            }
            _state.update { now -> now.copy(failed = failed) }
            // As originais estão aqui: as versões menores só ocupariam espaço.
            if (failed == 0) DriveCache.clearSmall()
            failed == 0
        } ?: false
    }

    // ---- Tocar -----------------------------------------------------------------------------------

    private val turns = ConcurrentHashMap<String, Any>()

    /** O arquivo no celular, baixado agora se preciso. Com [original], a versão compactada não serve. Espera a rede: nunca na linha principal. */
    fun fetch(id: String, original: Boolean = false): File = synchronized(turns.getOrPut(id) { Any() }) {
        (if (original) DriveCache.original(id) else DriveCache.best(id))?.let { it.setLastModified(System.currentTimeMillis()); return it }
        val file = DriveCache.file(id)
        blocked()?.let { throw DriveException(it) }
        api.download(id, file)
        DriveCache.trim(limit, keep = id)
        file
    }

    /** Por que não dá para baixar agora; nulo se dá. */
    private fun blocked() = when (link()) {
        Link.NONE -> DriveProblem.OFFLINE
        Link.METERED -> DriveProblem.WIFI_ONLY.takeIf { !settings().driveOnMobile }
        Link.FREE -> null
    }

    private val downloads = Executors.newCachedThreadPool { Thread(it, "original do Drive").apply { isDaemon = true } }
    @Volatile private var slowUntil = 0L

    /**
     * O arquivo que vai tocar: a original sempre que der e, sem internet ou com ela lenta, a versão compactada. [small] é o que a
     * mesma reprodução já escolheu, que não muda no meio. O que a pessoa não está ouvindo lê por [fetch], que não gasta internet à toa.
     */
    fun toPlay(id: String, small: Boolean? = null, waits: Boolean = true): File {
        val reserve = DriveCache.small(id).takeIf { it.isFile }
        if (small == false || reserve == null) return fetch(id, original = true)
        if (small == true) return reserve
        DriveCache.original(id)?.let { it.setLastModified(System.currentTimeMillis()); return it }
        if (!waits || !isOn || blocked() != null || SystemClock.elapsedRealtime() < slowUntil) return reserve
        // O download continua mesmo se a espera acabar: da próxima vez, a original já está aqui.
        val download = downloads.submit<File> { fetch(id, original = true) }
        return try {
            download.get(patience, TimeUnit.MILLISECONDS)
        } catch (_: InterruptedException) {
            // Pularam a música durante a espera.
            throw InterruptedIOException()
        } catch (_: Exception) {
            // Com a internet ruim, as próximas não esperam de novo por um tempo.
            slowUntil = SystemClock.elapsedRealtime() + 120_000
            reserve
        }
    }

    /** Deixa a original da próxima da fila pronta, para não haver espera entre as músicas. */
    suspend fun prepare(uri: String) { withContext(Dispatchers.IO) { runCatching { fetch(DriveCache.idOf(uri), original = true) } } }
}

/** O que sempre fica livre no celular. */
private const val RESERVE = 500_000_000L

private fun linkOf(context: Context): Link {
    val manager = context.getSystemService(ConnectivityManager::class.java) ?: return Link.NONE
    return if (manager.activeNetwork == null) Link.NONE else if (manager.isActiveNetworkMetered) Link.METERED else Link.FREE
}

/** Se o Android deixa o app apagar músicas das pastas do celular sem perguntar a cada vez. */
fun mayErase(context: Context) = Build.VERSION.SDK_INT >= 31 && MediaStore.canManageMedia(context)
