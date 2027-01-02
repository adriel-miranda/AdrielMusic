package com.adrielmusic.app.data

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.net.Uri
import com.adrielmusic.app.BuildConfig
import com.adrielmusic.app.drive.DriveApi
import com.adrielmusic.app.drive.DriveCache
import com.adrielmusic.app.drive.isAway
import com.adrielmusic.app.drive.isInDrive
import com.adrielmusic.app.drive.uri
import android.os.Build
import android.provider.DocumentsContract
import android.provider.MediaStore
import android.provider.OpenableColumns
import androidx.core.content.ContextCompat
import androidx.core.net.toUri
import com.adrielmusic.app.online.DownloadRequest
import com.adrielmusic.app.ui.searchable
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest

data class ImportProgress(val done: Int, val total: Int)
/** [removed]: ficaram de fora porque a pessoa já as tinha retirado. */
data class ImportResult(val added: Int, val duplicates: Int, val failed: Int, val removed: Int = 0)

/** Biblioteca: importa arquivos, lê as informações das músicas e cuida das playlists. */
class MusicRepository(
    private val context: Context,
    val dao: MusicDao,
    private val appScope: CoroutineScope,
) {
    private val resolver = context.contentResolver
    private val copiesDir = File(context.filesDir, "music")
    private val artworkDir = File(context.filesDir, "artwork")
    private val coversDir = File(context.filesDir, "covers")
    private val importLock = Mutex()

    private val _progress = MutableStateFlow<ImportProgress?>(null)
    val importProgress = _progress.asStateFlow()

    // ---- Importação -------------------------------------------------------------------------

    /** Roda no escopo do app: girar a tela ou sair dela não interrompe a importação. */
    fun importFiles(uris: List<Uri>, onDone: (ImportResult) -> Unit) = runImport(uris, fromPicker = true, onDone)

    val canScan
        get() = ContextCompat.checkSelfPermission(context, AUDIO_PERMISSION) == PackageManager.PERMISSION_GRANTED

    /** Procura músicas no aparelho a pedido do usuário. As que ele retirou não voltam, a não ser que tenha esvaziado a biblioteca. */
    fun scanDevice(onDone: (ImportResult) -> Unit) {
        appScope.launch {
            val found = findOnDevice(asked = true)
            runImport(found.new, fromPicker = false) { onDone(it.copy(duplicates = it.duplicates + found.known, removed = it.removed + found.removed)) }
        }
    }

    /**
     * Mantém a biblioteca em dia sem o usuário pedir: acrescenta arquivos novos, religa os que
     * mudaram de pasta e marca os que sumiram.
     */
    suspend fun sync(addNew: Boolean): Int {
        refreshAvailability()
        if (!addNew || !canScan || importLock.isLocked) return 0
        val found = findOnDevice(asked = false)
        if (found.new.isEmpty()) return 0
        val result = importAll(found.new, fromPicker = false)
        refreshAvailability()
        return result.added
    }

    /**
     * As versões até a 2.0 traziam os áudios do WhatsApp na busca. Tira da biblioteca, uma única vez,
     * os que vieram dela; favoritas, as que estão em playlists e as escolhidas à mão ficam.
     */
    suspend fun removeWhatsAppAudios(): Int {
        val prefs = context.getSharedPreferences("library", Context.MODE_PRIVATE)
        if (prefs.getBoolean("whatsappRemoved", false)) return 0
        val audios = dao.songsWithoutUse().filter { isWhatsAppAudio(it.fileKey) && it.uri.toUri().authority == MediaStore.AUTHORITY }
        if (audios.isNotEmpty()) removeSongs(audios)
        prefs.edit().putBoolean("whatsappRemoved", true).apply()
        return audios.size
    }

    /** As gravações de voz que versões até a 2.5 traziam na busca. Mesmas regras: uma vez só, e as que têm uso ficam. */
    suspend fun removeRecordings(): Int = withContext(Dispatchers.IO) {
        val prefs = context.getSharedPreferences("library", Context.MODE_PRIVATE)
        if (prefs.getBoolean("recordingsRemoved", false) || !canScan) return@withContext 0
        val files = runCatching { queryDevice() }.getOrNull() ?: return@withContext 0
        val recordings = files.filter { it.isRecording }.mapTo(HashSet()) { it.uri.toString() }
        val songs = dao.songsWithoutUse().filter { it.uri in recordings && it.editedAt == 0L }
        if (songs.isNotEmpty()) removeSongs(songs)
        prefs.edit().putBoolean("recordingsRemoved", true).apply()
        songs.size
    }

    private class DeviceFile(val uri: Uri, val key: String, val isRecording: Boolean)

    private class Found(val new: List<Uri>, val known: Int, val removed: Int)

    /** Uma única consulta ao Android; só abre os arquivos que ainda não estão na biblioteca. */
    private suspend fun findOnDevice(asked: Boolean): Found = withContext(Dispatchers.IO) {
        val missing = _missing.value
        val known = dao.allSongs().filterNot { it.id in missing }.mapTo(HashSet()) { it.fileKey }
        val ignored = dao.ignoredFiles().filter { it.keepOut || !asked }.mapTo(HashSet()) { it.fileKey }
        val files = runCatching { queryMediaStore() }.getOrDefault(emptyList())
        Found(files.filter { (_, key) -> key !in known && key !in ignored }.map { it.first }, files.count { it.second in known }, files.count { it.second !in known && it.second in ignored })
    }

    private fun runImport(uris: List<Uri>, fromPicker: Boolean, onDone: (ImportResult) -> Unit) {
        appScope.launch {
            val result = importAll(uris, fromPicker)
            refreshAvailability()
            onDone(result)
        }
    }

    /** As retiradas pelo usuário, prontas para comparar com cada arquivo novo. */
    private class Removed(files: List<IgnoredFile>) {
        val keys = files.mapTo(HashSet()) { it.fileKey }
        private val recordings = files.filter { it.title.isNotBlank() }.map { it to Recording(it.title, it.artist, it.durationMs) }.groupBy { it.second.key }

        fun sameAs(recording: Recording) = recordings[recording.key].orEmpty().filter { it.second.isSame(recording) }.map { it.first }
    }

    private enum class Outcome { ADDED, KNOWN, REMOVED }

    /** Com [bringBack], o usuário pediu estas de volta: nada as barra. */
    private suspend fun importAll(uris: List<Uri>, fromPicker: Boolean, bringBack: Boolean = false): ImportResult = importLock.withLock {
        val out = Removed(if (bringBack) emptyList() else dao.ignoredFiles().filter { it.keepOut })
        var removed = 0
        var added = 0
        var duplicates = 0
        var failed = 0
        try {
            uris.forEachIndexed { i, uri ->
                _progress.value = ImportProgress(i, uris.size)
                val outcome = runCatching { withContext(Dispatchers.IO) { importOne(uri, fromPicker, out) } }
                when (outcome.getOrNull()) {
                    Outcome.ADDED -> added++
                    Outcome.KNOWN -> duplicates++
                    Outcome.REMOVED -> removed++
                    null -> failed++
                }
            }
        } finally {
            _progress.value = null
        }
        ImportResult(added, duplicates, failed, removed)
    }

    /** Exceção = arquivo inválido. */
    private suspend fun importOne(source: Uri, fromPicker: Boolean, out: Removed): Outcome {
        val (name, size) = describe(source)
        val key = "$name|$size"
        val existing = dao.songByFileKey(key)
        if (existing == null && key in out.keys) return Outcome.REMOVED
        if (existing != null && isReadable(existing.uri)) return Outcome.KNOWN

        // Lê antes de guardar, para não deixar cópia nem permissão de um arquivo que não é áudio.
        val tags = readTags(source, name)
        if (existing == null && !fromPicker && isRemovedCopy(tags, size, out)) {
            // Guarda este arquivo também, para não precisar abri-lo de novo a cada busca.
            dao.ignore(listOf(tags.copy(fileKey = key).asRemoved()))
            tags.artworkPath?.let { if (dao.countArtworkUses(it) == 0) File(it).delete() }
            return Outcome.REMOVED
        }
        dao.stopIgnoring(key)
        val uri = if (fromPicker) keepAccess(source, name) else source
        if (existing != null) {
            dao.updateUri(existing.id, uri.toString())
            return Outcome.ADDED
        }
        val id = dao.insertSong(tags.copy(uri = uri.toString(), fileKey = key, addedAt = System.currentTimeMillis()))
        return if (id != -1L) Outcome.ADDED else Outcome.KNOWN
    }

    /**
     * Se o arquivo achado na busca é uma música retirada com outro nome: o mesmo arquivo renomeado ou mais uma cópia da gravação
     * que continua na biblioteca. Uma gravação retirada que não está mais lá pode entrar por um arquivo diferente.
     */
    private suspend fun isRemovedCopy(found: Song, size: Long, out: Removed): Boolean {
        val recording = found.recording
        val same = out.sameAs(recording)
        if (same.isEmpty()) return false
        return same.any { it.fileKey.substringAfterLast('|') == size.toString() } || dao.allSongs().any { it.id !in _missing.value && it.recording.isSame(recording) }
    }

    private fun Song.asRemoved(keepOut: Boolean = true) = IgnoredFile(fileKey, title, artist, durationMs, System.currentTimeMillis(), keepOut)

    /** O que o usuário retirou e não volta nas buscas. Os áudios do WhatsApp saíram por conta do app e nunca são buscados. */
    val removedFiles = dao.observeRemoved().map { files -> files.filterNot { isWhatsAppAudio(it.fileKey) } }

    /** Desfaz a retirada. Devolve quantas voltaram; as outras já não estão no aparelho ou foram escolhidas de outro lugar. */
    suspend fun bringBack(files: List<IgnoredFile>): Int {
        val keys = files.mapTo(HashSet()) { it.fileKey }
        val found = withContext(Dispatchers.IO) { runCatching { queryDevice() }.getOrDefault(emptyList()) }.filter { it.key in keys }.distinctBy { it.key }
        keys.forEach { dao.stopIgnoring(it) }
        val result = importAll(found.map { it.uri }, fromPicker = false, bringBack = true)
        val inDrive = (keys - found.mapTo(HashSet()) { it.key }).mapNotNull { dao.driveFile(it) }
        val fromDrive = addFromDrive(inDrive)
        refreshAvailability()
        return result.added + fromDrive
    }

    /** Músicas que só estão no Google Drive. O gênero, o idioma e a letra são procurados como os das outras. */
    suspend fun addFromDrive(files: List<DriveFile>): Int = files.count { f ->
        dao.stopIgnoring(f.fileKey)
        dao.insertSong(
            Song(uri = f.uri, fileKey = f.fileKey, title = f.title.ifBlank { "Sem título" }, artist = f.artist, album = f.album, durationMs = f.durationMs, addedAt = System.currentTimeMillis(), genreState = GenreState.SEARCH),
        ) != -1L
    }

    /** A música volta do Drive para dentro do app. */
    suspend fun keepInside(song: Song, file: File) {
        val extension = DriveApi.extensionOf(song.uri.substringAfterLast('/'))
        val target = File(copiesDir.apply { mkdirs() }, "${System.nanoTime()}" + if (extension.isEmpty()) "" else ".$extension")
        if (!file.renameTo(target)) { file.copyTo(target); file.delete() }
        dao.updateUri(song.id, target.toUri().toString())
    }

    /**
     * Mantém o acesso ao arquivo original quando ele está no aparelho. O Android limita quantos
     * acessos um app pode guardar e descarta os mais antigos; perto do limite, ou se o arquivo
     * estiver na nuvem, guardamos uma cópia para a música nunca deixar de tocar sem internet.
     */
    private fun keepAccess(source: Uri, name: String): Uri {
        val limit = if (Build.VERSION.SDK_INT >= 30) 500 else 120
        if (source.authority in LOCAL_AUTHORITIES && resolver.persistedUriPermissions.size < limit) {
            try {
                resolver.takePersistableUriPermission(source, Intent.FLAG_GRANT_READ_URI_PERMISSION)
                return source
            } catch (_: SecurityException) {
                // Sem acesso permanente: segue para a cópia.
            }
        }
        copiesDir.mkdirs()
        val extension = name.substringAfterLast('.', "").filter(Char::isLetterOrDigit).take(5)
        val target = File(copiesDir, "${System.nanoTime()}.$extension")
        try {
            resolver.openInputStream(source)!!.use { input -> target.outputStream().use(input::copyTo) }
        } catch (e: Exception) {
            target.delete()
            throw e
        }
        return target.toUri()
    }

    fun newDownloadFile(name: String): File {
        val extension = name.substringAfterLast('.', "").filter(Char::isLetterOrDigit).take(5)
        return File(copiesDir.apply { mkdirs() }, "${System.nanoTime()}.$extension")
    }

    /** A música já baixada deste endereço, se o arquivo ainda existir. */
    suspend fun downloaded(url: String): Song? = dao.songByFileKey(downloadKey(url))?.takeIf { isReadable(it.uri) }

    /** Guarda uma música baixada. Nulo = já existia; exceção = o arquivo não é áudio. */
    suspend fun addDownloaded(file: File, request: DownloadRequest, cover: ByteArray?): Song? {
        val key = downloadKey(request.url)
        val existing = dao.songByFileKey(key)
        if (existing != null && isReadable(existing.uri)) return null
        val uri = file.toUri()
        val tags = readTags(uri, request.fileName)
        if (existing != null) {
            dao.updateUri(existing.id, uri.toString())
            return existing
        }
        val song = tags.copy(
            uri = uri.toString(), fileKey = key, addedAt = System.currentTimeMillis(),
            title = request.title.ifBlank { tags.title },
            artist = tags.artist.ifBlank { request.artist },
            album = tags.album.ifBlank { request.album },
            artworkPath = tags.artworkPath ?: cover?.let { runCatching { saveArtwork(it) }.getOrNull() },
        )
        return song.takeIf { dao.insertSong(it) != -1L }
    }

    private fun describe(uri: Uri): Pair<String, Long> {
        var name = uri.lastPathSegment ?: "audio"
        var size = -1L
        resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use {
            if (it.moveToFirst()) {
                if (!it.isNull(0)) name = it.getString(0)
                if (!it.isNull(1)) size = it.getLong(1)
            }
        }
        return name to size
    }

    /** Endereço e identificação (nome e tamanho) de cada música do aparelho. */
    private fun queryMediaStore(): List<Pair<Uri, String>> =
        queryDevice().filterNot { it.isRecording || isWhatsAppAudio(it.key) }.map { it.uri to it.key }

    private fun queryDevice(): List<DeviceFile> {
        val base = MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
        @Suppress("DEPRECATION") // Só para reconhecer a pasta; o arquivo é aberto pelo endereço do Android.
        val folder = if (Build.VERSION.SDK_INT >= 29) MediaStore.Audio.Media.RELATIVE_PATH else MediaStore.Audio.Media.DATA
        val columns = arrayOf(MediaStore.Audio.Media._ID, MediaStore.Audio.Media.DISPLAY_NAME, MediaStore.Audio.Media.SIZE, folder, MediaStore.Audio.Media.ARTIST) +
            if (Build.VERSION.SDK_INT >= 31) arrayOf(MediaStore.Audio.Media.IS_RECORDING) else emptyArray()
        // Ignora toques, notificações e áudios curtos de conversa.
        val where = "${MediaStore.Audio.Media.IS_MUSIC} != 0 AND ${MediaStore.Audio.Media.DURATION} >= 30000"
        val files = mutableListOf<DeviceFile>()
        resolver.query(base, columns, where, null, null)?.use {
            while (it.moveToNext()) {
                val name = it.getString(1).orEmpty()
                val recording = (it.columnCount > 5 && it.getInt(5) != 0) || isVoiceRecording(name, it.getString(3).orEmpty(), it.getString(4).orEmpty())
                files += DeviceFile(ContentUris.withAppendedId(base, it.getLong(0)), "$name|${it.getLong(2)}", recording)
            }
        }
        return files
    }

    private fun readTags(uri: Uri, fileName: String): Song {
        val r = MediaMetadataRetriever()
        try {
            r.setDataSource(context, uri)
            fun tag(key: Int) = r.extractMetadata(key)?.trim().orEmpty()
            val duration = tag(MediaMetadataRetriever.METADATA_KEY_DURATION).toLongOrNull()
            require(duration != null && duration > 0) { "Arquivo sem áudio" }
            val guess = guessFromFileName(fileName)
            val title = tag(MediaMetadataRetriever.METADATA_KEY_TITLE)
            val genre = genreFromTag(tag(MediaMetadataRetriever.METADATA_KEY_GENRE))
            return Song(
                uri = "", fileKey = "",
                title = title.ifBlank { guess.second },
                artist = tag(MediaMetadataRetriever.METADATA_KEY_ARTIST)
                    .ifBlank { if (title.isBlank()) guess.first else "" },
                album = tag(MediaMetadataRetriever.METADATA_KEY_ALBUM),
                genre = genre, genreState = GenreState.SEARCH,
                genreHint = if (genre.isEmpty()) GenreHint.NONE else if (isBroad(genre)) GenreHint.BROAD else GenreHint.RECHECK,
                albumArtist = tag(MediaMetadataRetriever.METADATA_KEY_ALBUMARTIST),
                trackNumber = trackOrder(
                    tag(MediaMetadataRetriever.METADATA_KEY_DISC_NUMBER),
                    tag(MediaMetadataRetriever.METADATA_KEY_CD_TRACK_NUMBER),
                ),
                durationMs = duration,
                artworkPath = runCatching { r.embeddedPicture?.let(::saveArtwork) }.getOrNull(),
            )
        } finally {
            r.release()
        }
    }

    /** O gênero gravado no arquivo de uma música que já está na biblioteca; vazio se ele não informa. */
    fun readGenre(song: Song): String {
        if (song.isAway) return ""
        val r = MediaMetadataRetriever()
        return try {
            r.setDataSource(context, song.uri.toUri())
            genreFromTag(r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_GENRE).orEmpty())
        } catch (_: Exception) {
            ""
        } finally {
            r.release()
        }
    }

    /** Guarda a capa reduzida. Músicas do mesmo álbum compartilham o mesmo arquivo. */
    private fun saveArtwork(bytes: ByteArray): String? = saveImage(bytes, artworkDir)

    private fun saveImage(bytes: ByteArray, dir: File): String? {
        val hash = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }.take(32)
        val file = File(dir.apply { mkdirs() }, "$hash.jpg")
        if (file.exists()) return file.path
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        val options = BitmapFactory.Options()
        while (minOf(bounds.outWidth, bounds.outHeight) / (options.inSampleSize.coerceAtLeast(1) * 2) >= 600) {
            options.inSampleSize = options.inSampleSize.coerceAtLeast(1) * 2
        }
        val bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options) ?: return null
        file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.JPEG, 88, it) }
        return file.path
    }

    // ---- Manutenção da biblioteca -------------------------------------------------------------

    /** As do Drive não são abertas aqui: isso as baixaria. */
    private fun isReadable(uri: String): Boolean = uri.startsWith("content://${BuildConfig.APPLICATION_ID}.drive/") ||
        runCatching { resolver.openFileDescriptor(uri.toUri(), "r")!!.close() }.isSuccess

    private val _missing = MutableStateFlow<Set<Long>>(emptySet())

    /** Músicas cujo arquivo foi apagado, movido ou está em um cartão removido. */
    val missing = _missing.asStateFlow()

    suspend fun refreshAvailability() = withContext(Dispatchers.IO) {
        val inDrive = dao.driveFiles().associateBy { it.fileKey }
        _missing.value = dao.allSongs().filter { song ->
            val file = inDrive[song.fileKey]
            when {
                song.isInDrive -> file == null && song.isAway
                isReadable(song.uri) -> false
                // O arquivo saiu do celular, mas há uma cópia no Drive: passa a tocar de lá.
                file != null -> { dao.updateUri(song.id, file.uri); false }
                else -> true
            }
        }.mapTo(HashSet()) { it.id }
    }

    /**
     * Tira da biblioteca. O arquivo original do usuário nunca é apagado. Com [keepOut], elas não voltam nas buscas,
     * nem se o arquivo que sumiu reaparecer.
     */
    suspend fun removeSongs(songs: List<Song>, keepOut: Boolean = true) = withContext(Dispatchers.IO) {
        dao.ignore(songs.filter { !it.isOnlyCopy || dao.driveFile(it.fileKey) != null }.map { it.asRemoved(keepOut) })
        songs.forEach { song ->
            dao.deleteSong(song.id)
            val uri = song.uri.toUri()
            if (uri.scheme == "file") {
                uri.path?.let(::File)?.takeIf { it.parentFile == copiesDir }?.delete()
            } else if (song.isInDrive) {
                // No Drive ela continua; no celular, não ocupa mais espaço.
                DriveCache.file(DriveCache.idOf(song.uri)).delete()
            } else {
                runCatching { resolver.releasePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
            }
            song.artworkPath?.let { if (dao.countArtworkUses(it) == 0) File(it).delete() }
        }
        _missing.value -= songs.map { it.id }.toSet()
    }

    // ---- Playlists ----------------------------------------------------------------------------

    /** Nulo quando o arquivo não pôde ser lido ou é grande demais para ser uma lista. */
    suspend fun readSongList(uri: Uri): SongList? = withContext(Dispatchers.IO) {
        runCatching {
            val (name, size) = describe(uri)
            if (size > MAX_LIST_BYTES) return@runCatching null
            val text = resolver.openInputStream(uri)!!.use { it.readBytes() }.takeIf { it.size <= MAX_LIST_BYTES }?.decodeToString()
            text?.let { parseSongList(it, name) }
        }.getOrNull()
    }

    /** Cria a playlist com as músicas da lista que já estão na biblioteca; as outras ficam aguardando. */
    suspend fun createFromList(name: String, songs: List<ListedSong>, cover: ByteArray? = null): Long = withContext(Dispatchers.Default) {
        val id = dao.insertPlaylist(Playlist(name = name.trim(), createdAt = System.currentTimeMillis(), coverPath = cover?.let { runCatching { saveImage(it, coversDir) }.getOrNull() }))
        dao.insertListEntries(songs.mapIndexed { i, s -> ListEntry(id, i, s.title, s.artist, s.durationMs, spotifyId = s.spotifyId, previewUrl = s.previewUrl) })
        dao.fillList(id, SongMatcher(dao.allSongs()))
        id
    }

    /** Completa as listas com o que chegou à biblioteca. Devolve quantas entraram em cada playlist. */
    suspend fun completeLists(): Map<Long, Int> = withContext(Dispatchers.Default) {
        val lists = dao.incompleteLists()
        if (lists.isEmpty()) return@withContext emptyMap()
        val matcher = SongMatcher(dao.allSongs())
        lists.associateWith { dao.fillList(it, matcher) }.filterValues { it > 0 }
    }

    /** Copia a imagem escolhida, reduzida, para a capa não depender do arquivo original. */
    suspend fun saveCover(uri: Uri): String? = withContext(Dispatchers.IO) {
        runCatching { resolver.openInputStream(uri)?.use { it.readBytes() }?.let { saveImage(it, coversDir) } }.getOrNull()
    }

    /**
     * Grava as informações escolhidas pelo usuário. Valem no app; o arquivo da música não muda.
     * [others] são as outras músicas do álbum que recebem o mesmo álbum e a mesma capa.
     */
    suspend fun editSong(song: Song, edit: SongEdit, others: List<Song>): List<Song>? = withContext(Dispatchers.IO) {
        val cover = when {
            edit.newCover != null -> runCatching { resolver.openInputStream(edit.newCover)?.use { it.readBytes() }?.let { saveArtwork(it) } }.getOrNull() ?: return@withContext null
            edit.removeCover -> null
            else -> song.artworkPath
        }
        save(song, edit, cover, others, dao.allSongs())
    }

    /** Aceita todas as sugestões de uma vez. Uma capa que não veio não impede o nome. Devolve as músicas mudadas. */
    suspend fun tidy(suggestions: List<TidySuggestion>, download: (String) -> ByteArray, onProgress: (Int) -> Unit): List<Song> = withContext(Dispatchers.IO) {
        suggestions.mapIndexedNotNull { i, s ->
            onProgress(i)
            val library = dao.allSongs()
            val song = library.firstOrNull { it.id == s.song.id } ?: return@mapIndexedNotNull null
            val cover = s.coverUrl?.let { runCatching { saveArtwork(download(it)) }.getOrNull() } ?: song.artworkPath
            save(song, SongEdit(s.title, s.artist, s.album, null, false, song.genre), cover, emptyList(), library, keepLyrics = true).single()
        }
    }

    /** Com [keepLyrics], a letra que já foi achada ou escrita pela pessoa continua: era da mesma música. */
    private suspend fun save(song: Song, edit: SongEdit, cover: String?, others: List<Song>, library: List<Song>, keepLyrics: Boolean = false): List<Song> {
        val changed = song.edited(edit.title, edit.artist, edit.album, library).copy(artworkPath = cover)
            .withGenre(typedGenre(edit.genre, library.map { it.genre }.filter { it.isNotEmpty() }), song)
        val coverChanged = cover != song.artworkPath
        val all = listOf(changed) + others.map {
            it.copy(album = changed.album, albumArtist = changed.albumArtist.ifBlank { changed.artist }, artworkPath = if (coverChanged) cover else it.artworkPath)
        }
        // A letra foi achada pelo nome antigo: com outro nome, é procurada de novo.
        val renamed = (changed.title.searchable() != song.title.searchable() || changed.artist.searchable() != song.artist.searchable()) &&
            !(keepLyrics && dao.lyrics(song.fileKey).let { it != null && it.rule != Lyrics.AI })
        val named = if (renamed && changed.languageState != LanguageState.CHOSEN) all[0].copy(language = "", languageState = LanguageState.NEW) else all[0]
        val first = if (others.isEmpty()) named else named.copy(albumArtist = changed.albumArtist.ifBlank { changed.artist })
        val saved = listOf(first) + all.drop(1)
        dao.saveEdits(saved, if (renamed) listOf(song.fileKey) else emptyList(), System.currentTimeMillis())
        (listOf(song) + others).mapNotNull { it.artworkPath }.distinct().forEach { if (it != cover && dao.countArtworkUses(it) == 0) File(it).delete() }
        return saved
    }

    // ---- Cópia de segurança -------------------------------------------------------------------

    private val backup = Backup(context)

    /** Músicas cujo único arquivo está dentro do app e se perderia ao desinstalar. */
    suspend fun songsInsideApp(): Pair<Int, Long> = withContext(Dispatchers.IO) {
        val files = dao.allSongs().mapNotNull { it.insideApp(copiesDir) }
        files.size to files.sumOf { it.length() }
    }

    suspend fun saveBackup(target: Uri, settings: JSONObject, withAudio: Boolean, onProgress: (Float?) -> Unit) = withContext(Dispatchers.IO) {
        val data = backup.collect(dao)
        val audio = if (withAudio) data.songs.mapNotNull { song -> song.insideApp(copiesDir)?.let { song.fileKey to it } }.toMap() else emptyMap()
        try {
            resolver.openOutputStream(target, "wt")!!.use { backup.write(it, data, settings, audio, onProgress) }
            onProgress(null)
            // Alguns lugares só deixam ler depois; nesse caso, vale a gravação sem erro.
            runCatching { resolver.openInputStream(target) }.getOrNull()?.use(backup::check)
        } catch (e: Exception) {
            // Uma cópia pela metade enganaria o usuário.
            runCatching { DocumentsContract.deleteDocument(resolver, target) }
            throw e
        }
    }

    suspend fun restoreBackup(source: Uri, onProgress: (Float?) -> Unit): RestoredBackup = importLock.withLock {
        withContext(Dispatchers.IO) {
            val here = dao.allSongs().filter { isReadable(it.uri) }.mapTo(HashSet()) { it.fileKey }
            val (_, size) = describe(source)
            val read = resolver.openInputStream(source)!!.use { backup.read(it, size, copiesDir, skipAudio = here, onProgress) }
            try {
                dao.restore(read.data)
            } catch (e: Exception) {
                read.audio.forEach { it.delete() }
                throw e
            }
            refreshAvailability()
            val missing = _missing.value
            val keys = read.data.songs.mapTo(HashSet()) { it.fileKey }
            RestoredBackup(read.settings, read.data.songs.size, read.data.playlists.size, dao.allSongs().count { it.id in missing && it.fileKey in keys })
        }
    }

    suspend fun toggleFavorite(song: Song) =
        dao.setFavoritedAt(song.id, if (song.isFavorite) 0 else System.currentTimeMillis())

    /** Busca na ordem pedida; em lotes por causa do limite de variáveis do SQLite. */
    suspend fun songsInOrder(ids: List<Long>): List<Song> {
        val byId = ids.distinct().chunked(900).flatMap { dao.songsByIds(it) }.associateBy { it.id }
        return ids.mapNotNull(byId::get)
    }

    companion object {
        private const val MAX_LIST_BYTES = 5 * 1024 * 1024
        val AUDIO_PERMISSION =
            if (Build.VERSION.SDK_INT >= 33) Manifest.permission.READ_MEDIA_AUDIO else Manifest.permission.READ_EXTERNAL_STORAGE

        private val LOCAL_AUTHORITIES = setOf(
            "com.android.providers.media.documents",
            "com.android.providers.downloads.documents",
            "com.android.externalstorage.documents",
        )
    }
}

/** O que o usuário escreveu na tela de edição. */
data class SongEdit(val title: String, val artist: String, val album: String, val newCover: Uri?, val removeCover: Boolean, val genre: String)

/** A música com os textos novos, no mesmo grupo do álbum que já existir com esse nome. */
internal fun Song.edited(title: String, artist: String, album: String, library: List<Song>): Song {
    val newArtist = artist.trim()
    val newAlbum = album.trim()
    val owner = when {
        newAlbum == this.album -> if (albumArtist == this.artist) newArtist else albumArtist
        newAlbum.isEmpty() -> ""
        else -> library.firstOrNull { it.id != id && it.album.equals(newAlbum, true) && (it.artist.equals(newArtist, true) || it.albumArtist.equals(newArtist, true)) }
            ?.let { it.albumArtist.ifBlank { it.artist } }.orEmpty()
    }
    return copy(title = title.trim().ifBlank { this.title }, artist = newArtist, album = newAlbum, albumArtist = owner)
}

/** Outro gênero é escolha da pessoa. Se só o artista mudou, o que o app achou antes é conferido de novo. */
internal fun Song.withGenre(genre: String, before: Song): Song = when {
    genre != before.genre -> copy(genre = genre, genreState = GenreState.CHOSEN, genreHint = GenreHint.NONE)
    genreState != GenreState.CHOSEN && !artist.equals(before.artist, ignoreCase = true) -> copy(genre = "", genreState = GenreState.NEW, genreHint = GenreHint.NONE)
    else -> this
}

private fun Song.insideApp(dir: File): File? =
    uri.toUri().takeIf { it.scheme == "file" }?.path?.let(::File)?.takeIf { it.parentFile == dir && it.exists() }

/** Identifica na biblioteca o que veio de um endereço da internet. */
fun downloadKey(url: String) = "download|$url"

/** Áudios enviados (AUD) e mensagens de voz (PTT) do WhatsApp: "AUD-20240304-WA0026.m4a". */
fun isWhatsAppAudio(fileName: String) = Regex("""^(AUD|PTT)-\d{8}-WA\d+""", RegexOption.IGNORE_CASE).containsMatchIn(fileName)

private val recorderFolder = Regex(
    "recordings?|(voice|sound|audio|call|easy)?[ _-]*record(er|ings?)|record|gravador( de (voz|som|[áa]udio))?|grava[çc](ão|ao|ões|oes)( de (voz|chamadas?))?|voice[ _-]*(notes?|memos?)|call|phonerecord",
    RegexOption.IGNORE_CASE,
)
private val recorderName = Regex(
    "((minha|nova|new|my|standard|call|voice|gravação de|gravacao de)[ _-]*)*(voz|voice|chamada|call|grava[çc][ãa]o|gravando|recording|record|rec|memo|[áa]udio|sound)?([ _.()-]*\\d+)+[ _.()-]*",
    RegexOption.IGNORE_CASE,
)

/**
 * Gravação do gravador de voz ou de chamadas: pela pasta em que os gravadores salvam ou por um nome
 * como "Voz 003" ou "20240304_101010", este só quando o arquivo não traz artista.
 */
fun isVoiceRecording(fileName: String, folder: String, artist: String): Boolean {
    val folders = folder.split('/').let { if (folder.startsWith("/")) it.dropLast(1) else it }
    if (folders.any { recorderFolder.matches(it.trim()) }) return true
    val untagged = artist.isBlank() || artist == MediaStore.UNKNOWN_STRING
    val base = fileName.substringBeforeLast('.')
    return untagged && recorderName.matches(base) && (base.count(Char::isDigit) >= 8 || base.any(Char::isLetter))
}

/** "Artista - Música.mp3" → (Artista, Música); sem hífen, o nome inteiro vira o título. */
internal fun guessFromFileName(fileName: String): Pair<String, String> {
    val base = fileName.substringBeforeLast('.').replace('_', ' ').trim().ifBlank { fileName }
    val parts = base.split(" - ", limit = 2).map(String::trim)
    val artistIsTrackNumber = parts[0].all { it.isDigit() || it == '.' }
    return when {
        parts.size < 2 || parts[1].isEmpty() -> "" to base
        artistIsTrackNumber -> "" to parts[1]
        else -> parts[0] to parts[1]
    }
}

/** Combina disco e faixa ("2/2", "5/12") em um número que ordena corretamente. */
internal fun trackOrder(disc: String, track: String): Int {
    fun first(s: String) = s.substringBefore('/').trim().toIntOrNull() ?: 0
    return first(disc).coerceAtLeast(1) * 1000 + first(track)
}
