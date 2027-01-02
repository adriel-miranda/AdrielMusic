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
import com.adrielmusic.app.data.Song
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileNotFoundException
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import kotlin.coroutines.coroutineContext

enum class Link { NONE, METERED, FREE }

data class DriveWork(val label: String, val done: Int, val total: Int)

data class DriveState(val work: DriveWork? = null, val problem: DriveProblem? = null, /** Nulo = não se sabe ou sem limite. */ val freeBytes: Long? = null, /** O que não pôde ser lido ou mandado. */ val failed: Int = 0)

/** As músicas que já estão no Drive e ainda ocupam o celular. */
class FreePlan(val songs: List<Song>, val bytes: Long, /** Pede a confirmação do Android para apagar os arquivos das pastas do celular. */ val confirm: PendingIntent?, /** As que só a pessoa pode apagar. */ val byHand: Int)

/** Guarda as músicas no Google Drive e traz de volta, na hora, a que vai tocar. */
class DriveSongs(
    private val context: Context, private val repository: MusicRepository, private val api: DriveApi,
    private val settings: () -> Settings, private val link: () -> Link = { linkOf(context) },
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
        withContext(Dispatchers.IO) { work() }.also { _state.value = _state.value.copy(problem = null) }
    } catch (e: CancellationException) {
        throw e
    } catch (e: DriveException) {
        _state.value = _state.value.copy(problem = e.problem); null
    } catch (_: IOException) {
        _state.value = _state.value.copy(problem = DriveProblem.OFFLINE); null
    } finally {
        _state.value = _state.value.copy(work = null)
    }

    /** A conta que entrou agora; nula se o Google recusou ou se não é a [only], quando há uma certa. */
    suspend fun connected(only: String = ""): String? = guarded {
        api.about().also {
            if (only.isNotEmpty() && !it.email.equals(only, ignoreCase = true)) throw DriveException(DriveProblem.WRONG_ACCOUNT)
            _state.value = _state.value.copy(freeBytes = it.freeBytes)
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
        _state.value = _state.value.copy(freeBytes = api.about().freeBytes)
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
                if (queue.isEmpty()) { _state.value = _state.value.copy(failed = 0); return@guarded }
                val folder = api.folder()
                var failed = 0
                var inARow = 0
                queue.forEachIndexed { i, song ->
                    coroutineContext.ensureActive()
                    if (!settings().driveUpload || link() != Link.FREE) return@guarded
                    _state.value = _state.value.copy(work = DriveWork("Mandando para o Drive", i, queue.size), failed = failed)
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
                _state.value = _state.value.copy(failed = failed, freeBytes = api.about().freeBytes)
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

    // ---- Espaço no celular -----------------------------------------------------------------------

    private fun Song.isInsideApp() = uri.startsWith("file:")

    /** O que pode sair do celular. Confere antes, no próprio Drive, que cada arquivo está lá. Nulo sem conexão. */
    suspend fun planToFree(): FreePlan? = working.withLock {
        guarded {
            look(asked = false)
            val there = dao.driveFiles().associateBy { it.fileKey }
            val missing = repository.missing.value
            val here = dao.allSongs().filter { !it.isInDrive && it.fileKey in there && it.id !in missing }
            val files = here.filterNot { it.isInsideApp() }
            val media = files.mapNotNull { song -> mediaUri(song.uri.toUri()) }
            val ask = if (Build.VERSION.SDK_INT >= 30 && media.isNotEmpty()) runCatching { MediaStore.createDeleteRequest(resolver, media) }.getOrNull() else null
            FreePlan(here, here.sumOf { there.getValue(it.fileKey).size }, ask, if (ask == null) files.size else files.size - media.size)
        }
    }

    private fun mediaUri(uri: Uri): Uri? = when {
        Build.VERSION.SDK_INT < 30 -> null
        uri.authority == MediaStore.AUTHORITY -> uri
        else -> runCatching { MediaStore.getMediaUri(context, uri) }.getOrNull()
    }?.takeIf { runCatching { ContentUris.parseId(it) }.getOrDefault(-1) > 0 }

    /** Guarda uma cópia das mais ouvidas, até metade do espaço combinado, para continuarem tocando sem internet. */
    suspend fun keepFavorites(songs: List<Song>) = withContext(Dispatchers.IO) {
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
            if (needed > context.filesDir.usableSpace - 300_000_000) { _state.value = _state.value.copy(failed = songs.size); return@guarded false }
            var failed = 0
            songs.forEachIndexed { i, song ->
                coroutineContext.ensureActive()
                _state.value = _state.value.copy(work = DriveWork("Trazendo para o celular", i, songs.size))
                try {
                    repository.keepInside(song, fetch(song.driveId!!))
                } catch (e: DriveException) {
                    if (e.problem != DriveProblem.GONE) throw e
                    failed++
                }
            }
            _state.value = _state.value.copy(failed = failed)
            failed == 0
        } ?: false
    }

    // ---- Tocar -----------------------------------------------------------------------------------

    private val turns = ConcurrentHashMap<String, Any>()

    /** O arquivo no celular, baixado agora se preciso. Espera a rede: nunca na linha principal. */
    fun fetch(id: String): File = synchronized(turns.getOrPut(id) { Any() }) {
        val file = DriveCache.file(id)
        if (!file.isFile) {
            when (link()) {
                Link.NONE -> throw DriveException(DriveProblem.OFFLINE)
                Link.METERED -> if (!settings().driveOnMobile) throw DriveException(DriveProblem.WIFI_ONLY)
                Link.FREE -> Unit
            }
            api.download(id, file)
        }
        file.setLastModified(System.currentTimeMillis())
        DriveCache.trim(limit, keep = id)
        file
    }

    /** Deixa a próxima da fila pronta, para não haver espera entre as músicas. */
    suspend fun prepare(uri: String) { withContext(Dispatchers.IO) { runCatching { fetch(DriveCache.idOf(uri)) } } }
}

private fun linkOf(context: Context): Link {
    val manager = context.getSystemService(ConnectivityManager::class.java) ?: return Link.NONE
    return if (manager.activeNetwork == null) Link.NONE else if (manager.isActiveNetworkMetered) Link.METERED else Link.FREE
}
