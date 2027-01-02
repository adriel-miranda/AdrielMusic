package com.adrielmusic.app

import android.Manifest
import android.app.Application
import android.content.ContentProvider
import android.content.ContentUris
import android.content.ContentValues
import android.content.pm.ProviderInfo
import android.database.Cursor
import android.database.MatrixCursor
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.MediaStore
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.adrielmusic.app.data.IgnoredFile
import com.adrielmusic.app.data.ImportResult
import com.adrielmusic.app.data.MusicDatabase
import com.adrielmusic.app.data.MusicRepository
import com.adrielmusic.app.data.findDuplicates
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowMediaMetadataRetriever
import org.robolectric.shadows.util.DataSource
import java.io.File

/** O celular de mentira: os arquivos que o Android diz ter. */
private class DeviceFile(val id: Long, val name: String, val size: Long)
private val device = mutableListOf<DeviceFile>()

class FakeMedia : ContentProvider() {
    override fun onCreate() = true
    override fun query(uri: Uri, projection: Array<String>?, selection: String?, args: Array<String>?, sort: String?): Cursor {
        val one = uri.lastPathSegment?.toLongOrNull()
        return MatrixCursor(projection!!).apply {
            device.filter { one == null || it.id == one }.forEach { f ->
                addRow(projection.map { when (it) { MediaStore.Audio.Media._ID -> f.id; MediaStore.Audio.Media.DISPLAY_NAME -> f.name; MediaStore.Audio.Media.SIZE -> f.size; MediaStore.Audio.Media.IS_RECORDING -> 0; else -> "Music/" } })
            }
        }
    }
    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
        if (device.none { it.id == uri.lastPathSegment?.toLongOrNull() }) throw java.io.FileNotFoundException()
        return ParcelFileDescriptor.open(File.createTempFile("musica", ".mp3"), ParcelFileDescriptor.MODE_READ_ONLY)
    }
    override fun getType(uri: Uri) = "audio/mpeg"
    override fun insert(uri: Uri, values: ContentValues?) = null
    override fun delete(uri: Uri, selection: String?, args: Array<String>?) = 0
    override fun update(uri: Uri, values: ContentValues?, selection: String?, args: Array<String>?) = 0
}

@RunWith(RobolectricTestRunner::class)
class RemovedTest {
    private val app = ApplicationProvider.getApplicationContext<Application>()
    private lateinit var db: MusicDatabase
    private lateinit var repo: MusicRepository

    @Before fun open() {
        device.clear()
        Robolectric.buildContentProvider(FakeMedia::class.java).create(ProviderInfo().apply { authority = MediaStore.AUTHORITY })
        shadowOf(app).grantPermissions(Manifest.permission.READ_EXTERNAL_STORAGE, Manifest.permission.READ_MEDIA_AUDIO)
        db = Room.inMemoryDatabaseBuilder(app, MusicDatabase::class.java).build()
        repo = MusicRepository(app, db.dao(), CoroutineScope(Dispatchers.IO))
    }
    @After fun close() = db.close()

    private fun uri(id: Long) = ContentUris.withAppendedId(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, id)
    private fun put(id: Long, name: String, size: Long, title: String, artist: String = "Lia", ms: Long = 200_000) {
        device += DeviceFile(id, name, size)
        val source = DataSource.toDataSource(app, uri(id))
        ShadowMediaMetadataRetriever.addMetadata(source, MediaMetadataRetriever.METADATA_KEY_DURATION, "$ms")
        ShadowMediaMetadataRetriever.addMetadata(source, MediaMetadataRetriever.METADATA_KEY_TITLE, title)
        ShadowMediaMetadataRetriever.addMetadata(source, MediaMetadataRetriever.METADATA_KEY_ARTIST, artist)
    }
    private suspend fun scan() = CompletableDeferred<ImportResult>().also { done -> repo.scanDevice { done.complete(it) } }.await()
    private suspend fun pick(id: Long) = CompletableDeferred<ImportResult>().also { done -> repo.importFiles(listOf(uri(id))) { done.complete(it) } }.await()
    private suspend fun names() = db.dao().allSongs().map { it.fileKey.substringBefore('|') }.sorted()

    @Test fun `repetida retirada nao volta em nenhuma busca`() = runBlocking {
        put(1, "farol.mp3", 900, "Farol"); put(2, "farol (1).mp3", 800, "Farol"); put(3, "mare.mp3", 700, "Maré")
        assertEquals(ImportResult(3, 0, 0), scan())
        app.contentResolver.openFileDescriptor(uri(1), "r")!!.close()
        val (keep, copy) = findDuplicates(db.dao().allSongs()).single()
        db.dao().mergeInto(keep, listOf(copy))
        repo.removeSongs(listOf(copy))
        assertEquals(listOf("farol.mp3", "mare.mp3"), names())
        assertEquals(ImportResult(0, 2, 0, 1), scan())
        assertEquals(0, repo.sync(addNew = true))
        assertEquals(1, pick(2).removed)
        // A mesma cópia com outro nome, e mais uma cópia que apareceu depois.
        device.removeAll { it.id == 2L }
        put(4, "Lia - Farol.mp3", 800, "Farol"); put(5, "farol novo.mp3", 850, "Farol"); put(6, "nova.mp3", 600, "Nova"); put(7, "farol vivo.mp3", 850, "Farol (Ao vivo)")
        assertEquals(ImportResult(2, 2, 0, 2), scan())
        assertEquals(listOf("farol vivo.mp3", "farol.mp3", "mare.mp3", "nova.mp3"), names())
        assertEquals(ImportResult(0, 4, 0, 2), scan())
        // Pedindo de volta, entra e continua entrando em dia.
        val out = repo.removedFiles.first()
        assertEquals(3, out.size)
        assertEquals(1, repo.bringBack(out.filter { it.fileKey == "farol novo.mp3|850" }))
        assertEquals(ImportResult(0, 5, 0, 1), scan())
    }

    @Test fun `retirada nao volta, mas uma gravacao diferente entra, e esvaziar recomeca`() = runBlocking {
        put(1, "farol.mp3", 900, "Farol"); put(2, "mare.mp3", 700, "Maré")
        scan()
        repo.removeSongs(db.dao().allSongs().filter { it.title == "Farol" })
        assertEquals(ImportResult(0, 1, 0, 1), scan())
        put(3, "farol melhor.mp3", 5_000, "Farol")
        assertEquals(ImportResult(1, 1, 0, 1), scan())
        repo.removeSongs(db.dao().allSongs(), keepOut = false)
        assertEquals(0, repo.sync(addNew = true))
        assertEquals(listOf("farol.mp3"), repo.removedFiles.first().map { it.fileKey.substringBefore('|') })
        assertEquals(ImportResult(2, 0, 0, 1), scan())
        // Da versão anterior, só a chave é conhecida.
        db.dao().ignore(listOf(IgnoredFile("antiga.mp3|10"))); put(9, "antiga.mp3", 10, "Antiga")
        assertEquals(ImportResult(0, 2, 0, 2), scan())
    }
}
