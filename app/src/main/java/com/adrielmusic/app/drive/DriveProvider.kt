package com.adrielmusic.app.drive

import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import android.webkit.MimeTypeMap
import com.adrielmusic.app.AdrielMusicApp
import com.adrielmusic.app.BuildConfig
import com.adrielmusic.app.data.DriveFile
import com.adrielmusic.app.data.Song
import java.io.File
import java.io.FileNotFoundException
import java.io.IOException

internal const val AUTHORITY = "${BuildConfig.APPLICATION_ID}.drive"

/** O endereço com que o resto do app lê esta música, como se fosse um arquivo do celular. */
val DriveFile.uri get() = "content://$AUTHORITY/$driveId" + if (extension.isEmpty()) "" else ".$extension"

/** O único arquivo está no Google Drive. */
val Song.isInDrive get() = uri.startsWith("content://$AUTHORITY/")

/** Ler o arquivo agora baixaria a música: o que é feito sem ninguém pedir deixa para depois. */
val Song.isAway get() = isInDrive && !DriveCache.has(uri)

/** Toca aqui sem internet, mas só na versão compactada, ou nem isso. */
val Song.lacksOriginal get() = isInDrive && (DriveCache.dir == null || runCatching { DriveCache.original(DriveCache.idOf(uri)) == null }.getOrDefault(true))

val Song.driveId get() = if (isInDrive) DriveCache.idOf(uri) else null

/** As músicas do Drive que também estão no celular. Saem as que há mais tempo não tocam. */
object DriveCache {
    @Volatile var dir: File? = null

    fun idOf(uri: String) = uri.substringAfterLast('/').substringBefore('.')
    fun file(id: String): File {
        require(id.isNotEmpty() && id.all { it.isLetterOrDigit() || it == '-' || it == '_' })
        return File(requireNotNull(dir).apply { mkdirs() }, id)
    }
    /** As marcadas para ficar sempre no celular e as versões compactadas têm pastas próprias: o limite de espaço não vale para elas. */
    fun kept(id: String) = beside("drive-sempre", id)
    fun small(id: String) = beside("drive-menores", id)
    private fun beside(name: String, id: String) = File(File(requireNotNull(dir).parentFile, name).apply { mkdirs() }, file(id).name)

    /** O arquivo original que já está no celular. */
    fun original(id: String): File? = kept(id).takeIf { it.isFile } ?: file(id).takeIf { it.isFile }
    fun best(id: String): File? = original(id) ?: small(id).takeIf { it.isFile }
    fun isSmall(file: File) = file.parentFile?.name == "drive-menores"
    fun has(uri: String) = dir != null && runCatching { best(idOf(uri)) != null }.getOrDefault(false)
    fun forget(id: String) { listOf(file(id), kept(id), small(id)).forEach(File::delete) }
    val keptFiles get() = listed("drive-sempre")
    val smallFiles get() = listed("drive-menores")
    private fun listed(name: String) = dir?.let { File(it.parentFile, name).listFiles() }.orEmpty().filter { it.isFile && '.' !in it.name }
    fun clearSmall() { dir?.let { File(it.parentFile, "drive-menores").deleteRecursively() } }
    /** Tudo o que as músicas do Drive ocupam no celular. */
    val allBytes get() = bytes + (keptFiles + smallFiles).sumOf { it.length() }
    private val files get() = dir?.listFiles().orEmpty().filter { it.isFile && '.' !in it.name }
    val bytes get() = files.sumOf { it.length() }

    @Synchronized
    fun trim(limit: Long, keep: String? = null) {
        val all = files.sortedBy { it.lastModified() }
        var total = all.sumOf { it.length() }
        for (file in all) {
            if (total <= limit) break
            if (file.name == keep) continue
            val size = file.length()
            if (file.delete()) total -= size
        }
    }
}

/** Entrega ao player, e só a este app, a música que está no Drive: baixa na primeira vez e guarda. */
class DriveProvider : ContentProvider() {
    override fun onCreate(): Boolean {
        DriveCache.dir = File(context!!.noBackupFilesDir, "drive")
        return true
    }

    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
        if (mode != "r") throw FileNotFoundException("Só leitura")
        val file = try {
            (context!!.applicationContext as AdrielMusicApp).drive.fetch(DriveCache.idOf(uri.toString()))
        } catch (e: IOException) {
            throw FileNotFoundException(e.message).apply { initCause(e) }
        }
        return ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
    }

    override fun getType(uri: Uri): String = if (runCatching { DriveCache.best(DriveCache.idOf(uri.toString()))?.let(::isMp4) }.getOrNull() == true) "audio/mp4" else MimeTypeMap.getSingleton().getMimeTypeFromExtension(uri.lastPathSegment.orEmpty().substringAfterLast('.', "")) ?: "audio/mpeg"

    /** A versão compactada é sempre MP4, seja qual for o nome do original. */
    private fun isMp4(file: File) = file.inputStream().use { input -> ByteArray(8).let { input.read(it) == 8 && String(it, 4, 4, Charsets.US_ASCII) == "ftyp" } }

    override fun query(uri: Uri, projection: Array<out String>?, selection: String?, args: Array<out String>?, order: String?): Cursor {
        val columns = projection ?: arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE)
        return MatrixCursor(columns).apply {
            addRow(columns.map { when (it) { OpenableColumns.DISPLAY_NAME -> uri.lastPathSegment; OpenableColumns.SIZE -> DriveCache.best(DriveCache.idOf(uri.toString()))?.length(); else -> null } })
        }
    }

    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun update(uri: Uri, values: ContentValues?, selection: String?, args: Array<out String>?) = 0
    override fun delete(uri: Uri, selection: String?, args: Array<out String>?) = 0
}
