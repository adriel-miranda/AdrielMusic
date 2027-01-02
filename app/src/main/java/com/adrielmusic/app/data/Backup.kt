package com.adrielmusic.app.data

import android.content.Context
import androidx.core.net.toUri
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.File
import java.io.FilterInputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.util.zip.Deflater
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/** Tudo o que o usuário montou no app, sem depender dos números internos deste aparelho. */
data class BackupData(
    val songs: List<Song>, val playlists: List<SavedPlaylist>, val ignored: List<IgnoredFile>,
    val listens: List<Listen>, val lyrics: List<Lyrics>, val loudness: List<SongLoudness>, val origins: List<ArtistOrigin> = emptyList(),
    val members: List<BandMember> = emptyList(),
)

/** Cada item da lista importada leva a chave do arquivo que o atendeu, se houver. */
data class SavedPlaylist(val playlist: Playlist, val songKeys: List<String>, val entries: List<Pair<ListEntry, String?>>)

data class RestoredBackup(val settings: JSONObject, val songs: Int, val playlists: Int, val withoutFile: Int)

/** O arquivo escolhido não é uma cópia do AdrielMusic, está incompleto ou é de uma versão mais nova. */
class BackupException(message: String) : IOException(message)

/** Endereço das músicas restauradas até o arquivo delas ser encontrado no celular. */
private const val NO_FILE = "ausente:"
private const val FORMAT = 1
private const val INDEX = "adrielmusic.json"
private val imageName = Regex("(artwork|covers)/[0-9a-f]{16,64}\\.jpg")

/**
 * Junta o que está no aparelho com o que veio da cópia. A edição mais recente das informações vale;
 * favorito e datas nunca se perdem.
 */
fun Song.mergedWith(saved: Song): Song {
    val info = if (saved.editedAt > editedAt) saved else this
    val kind = if (saved.genreState > genreState) saved else this
    val sung = if (saved.languageState > languageState) saved else this
    return copy(
        uri = if (saved.uri == NO_FILE) uri else saved.uri,
        title = info.title, artist = info.artist, album = info.album, albumArtist = info.albumArtist,
        artworkPath = info.artworkPath ?: artworkPath ?: saved.artworkPath,
        genre = kind.genre, genreState = kind.genreState, genreHint = kind.genreHint, language = sung.language, languageState = sung.languageState, editedAt = info.editedAt, trimStartMs = info.trimStartMs, trimEndMs = info.trimEndMs,
        addedAt = minOf(addedAt, saved.addedAt), lastPlayedAt = maxOf(lastPlayedAt, saved.lastPlayedAt),
        favoritedAt = maxOf(favoritedAt, saved.favoritedAt),
    )
}

/** Lê e escreve a cópia de segurança: um ZIP com um índice em JSON, as capas e, se pedido, as músicas guardadas no app. */
class Backup(private val context: Context) {
    suspend fun collect(dao: MusicDao): BackupData {
        val songs = dao.allSongs()
        val keys = songs.associate { it.id to it.fileKey }
        return BackupData(
            songs,
            dao.allPlaylists().map { p -> SavedPlaylist(p, dao.playlistSongIds(p.id).mapNotNull(keys::get), dao.listEntries(p.id).map { it to it.songId?.let(keys::get) }) },
            dao.ignoredFiles(), dao.allListens(), dao.allLyrics(), dao.allLoudness(), dao.origins().filter { it.country.isNotEmpty() }, dao.bandMembers(),
        )
    }

    fun write(output: OutputStream, data: BackupData, settings: JSONObject, audio: Map<String, File>, onProgress: (Float?) -> Unit) {
        val images = (data.songs.map { it.artworkPath } + data.playlists.map { it.playlist.coverPath } + data.listens.map { it.artworkPath })
            .filterNotNull().distinct().map(::File).filter { it.exists() && imageName.matches(it.entryName) }
        val sounds = audio.entries.mapIndexed { i, (key, file) -> Triple(key, "audio/$i.${file.extension}", file) }
        val total = (images.sumOf { it.length() } + sounds.sumOf { it.third.length() }).coerceAtLeast(1)
        var done = 0L
        ZipOutputStream(output.buffered()).use { zip ->
            // Capas e músicas já são compactadas. O nível vale para o arquivo todo: no Android, mudá-lo no meio corrompe o item seguinte.
            zip.setLevel(Deflater.BEST_SPEED)
            fun add(name: String, file: File) {
                zip.putNextEntry(ZipEntry(name))
                file.inputStream().use { it.copyTo(zip) }
                zip.closeEntry()
                done += file.length()
                onProgress(done / total.toFloat())
            }
            zip.putNextEntry(ZipEntry(INDEX))
            zip.write(data.toJson(settings, sounds.associate { it.first to it.second }).toString().toByteArray())
            zip.closeEntry()
            images.forEach { add(it.entryName, it) }
            sounds.forEach { (_, name, file) -> add(name, file) }
        }
    }

    /** Lê a cópia inteira de volta; o ZIP guarda uma soma de verificação de cada item. */
    fun check(input: InputStream) = ZipInputStream(input.buffered()).use { zip ->
        val buffer = ByteArray(64 * 1024)
        var items = 0
        while (zip.nextEntry != null) {
            items++
            while (zip.read(buffer) >= 0) Unit
        }
        if (items == 0) throw BackupException("A cópia não foi gravada. Tente em outra pasta.")
    }

    class Read(val data: BackupData, val settings: JSONObject, val audio: List<File>)

    /** Nada no app muda aqui: se o arquivo estiver com defeito, as músicas já copiadas são apagadas. */
    fun read(input: InputStream, size: Long, copiesDir: File, skipAudio: Set<String>, onProgress: (Float?) -> Unit): Read {
        val counter = Counter(input)
        val written = HashMap<String, File>()
        try {
            ZipInputStream(counter.buffered()).use { zip ->
                if (zip.nextEntry?.name != INDEX) throw BackupException("Este arquivo não é uma cópia do AdrielMusic.")
                val json = JSONObject(zip.readBytes().decodeToString())
                if (json.getInt("format") > FORMAT) throw BackupException("Esta cópia foi feita por uma versão mais nova do app. Atualize o AdrielMusic.")
                val songs = json.getJSONArray("songs").objects()
                val sounds = songs.filter { it.has("audio") }.associate { it.getString("audio") to it.getString("fileKey") }
                val seen = HashSet<String>()
                while (true) {
                    val entry = zip.nextEntry ?: break
                    val key = sounds[entry.name]
                    if (key != null) seen += entry.name
                    when {
                        imageName.matches(entry.name) -> image(entry.name).takeIf { !it.exists() }?.let { target ->
                            target.parentFile?.mkdirs()
                            // Só ganha o nome final depois de completa.
                            val partial = File(target.path + ".tmp")
                            partial.outputStream().use { zip.copyTo(it) }
                            partial.renameTo(target)
                        }
                        key != null && key !in skipAudio && key !in written -> {
                            val extension = entry.name.substringAfterLast('.', "").filter(Char::isLetterOrDigit).take(5)
                            val target = File(copiesDir.apply { mkdirs() }, "${System.nanoTime()}.$extension")
                            written[key] = target
                            target.outputStream().use { zip.copyTo(it) }
                        }
                    }
                    if (size > 0) onProgress((counter.count / size.toFloat()).coerceIn(0f, 1f))
                }
                if (!seen.containsAll(sounds.keys)) throw BackupException("Esta cópia está incompleta.")
                return Read(json.toData(songs, written), json.optJSONObject("settings") ?: JSONObject(), written.values.toList())
            }
        } catch (e: Exception) {
            written.values.forEach { it.delete() }
            throw if (e is JSONException) BackupException("Esta cópia está com defeito.") else e
        }
    }

    private class Counter(input: InputStream) : FilterInputStream(input) {
        var count = 0L
        override fun read() = super.read().also { if (it >= 0) count++ }
        override fun read(b: ByteArray, off: Int, len: Int) = super.read(b, off, len).also { if (it > 0) count += it }
    }

    private val File.entryName get() = "${parentFile?.name}/$name"
    private fun image(name: String) = File(context.filesDir, name)

    /** Cópias de antes da 2.11: o gênero do arquivo ainda não tinha sido comparado com o do acervo. */
    private fun unchecked(song: JSONObject) =
        song.optInt("genreRule") < 2 && song.optInt("genreState") == GenreState.AUTO && song.optInt("genreHint") == GenreHint.NONE && song.optString("genre").isNotEmpty()

    /** Caminho da capa neste aparelho, se ela veio na cópia. */
    private fun JSONObject.localImage(key: String): String? =
        text(key)?.takeIf(imageName::matches)?.let(::image)?.takeIf { it.exists() }?.path

    // ---- JSON ---------------------------------------------------------------------------------

    private fun BackupData.toJson(settings: JSONObject, sounds: Map<String, String>) = JSONObject()
        .put("format", FORMAT).put("createdAt", System.currentTimeMillis()).put("settings", settings)
        .put("songs", array(songs) {
            put("fileKey", it.fileKey).put("title", it.title).put("artist", it.artist).put("album", it.album).put("albumArtist", it.albumArtist)
            put("track", it.trackNumber).put("durationMs", it.durationMs).put("artwork", it.artworkPath?.let(::File)?.entryName)
            put("addedAt", it.addedAt).put("lastPlayedAt", it.lastPlayedAt).put("favoritedAt", it.favoritedAt)
            put("editedAt", it.editedAt).put("trimStartMs", it.trimStartMs).put("trimEndMs", it.trimEndMs).put("genre", it.genre).put("genreState", it.genreState).put("genreHint", it.genreHint).put("genreRule", 2).put("language", it.language).put("languageState", it.languageState).put("audio", sounds[it.fileKey])
        })
        .put("playlists", array(playlists) { p ->
            put("name", p.playlist.name).put("createdAt", p.playlist.createdAt).put("cover", p.playlist.coverPath?.let(::File)?.entryName)
            put("songs", JSONArray(p.songKeys))
            put("entries", array(p.entries) { (e, key) ->
                put("position", e.position).put("title", e.title).put("artist", e.artist).put("durationMs", e.durationMs)
                put("spotifyId", e.spotifyId).put("previewUrl", e.previewUrl).put("song", key)
            })
        })
        .put("ignored", JSONArray(ignored.map { it.fileKey }))
        .put("removed", array(ignored) { put("fileKey", it.fileKey).put("title", it.title).put("artist", it.artist).put("durationMs", it.durationMs).put("removedAt", it.removedAt).put("keepOut", it.keepOut) })
        .put("listens", array(listens) {
            put("startedAt", it.startedAt).put("fileKey", it.fileKey).put("title", it.title).put("artist", it.artist)
            put("artwork", it.artworkPath?.let(::File)?.entryName).put("listenedMs", it.listenedMs)
        })
        .put("lyrics", array(lyrics) {
            put("fileKey", it.fileKey).put("text", it.text).put("synced", it.synced).put("offsetMs", it.offsetMs).put("translation", it.translation).put("own", it.rule == Lyrics.OWN).put("ai", it.rule == Lyrics.AI)
        })
        .put("loudness", array(loudness) { put("fileKey", it.fileKey).put("lufs", it.lufs.toDouble()) })
        .put("origins", array(origins) { put("name", it.name).put("country", it.country).put("place", it.place).put("kind", it.kind).put("checkedAt", it.checkedAt) })
        .put("members", array(members) { put("band", it.band).put("name", it.name).put("country", it.country).put("place", it.place).put("kind", it.kind).put("roles", it.roles).put("former", it.isFormer).put("position", it.position) })

    private fun JSONObject.toData(songs: List<JSONObject>, audio: Map<String, File>) = BackupData(
        songs.map {
            val key = it.getString("fileKey")
            Song(
                uri = audio[key]?.toUri()?.toString() ?: NO_FILE, fileKey = key, title = it.getString("title"), artist = it.optString("artist"),
                album = it.optString("album"), albumArtist = it.optString("albumArtist"), trackNumber = it.optInt("track"), durationMs = it.optLong("durationMs"),
                artworkPath = it.localImage("artwork"), addedAt = it.optLong("addedAt"), lastPlayedAt = it.optLong("lastPlayedAt"),
                favoritedAt = it.optLong("favoritedAt"), editedAt = it.optLong("editedAt"), trimStartMs = it.optLong("trimStartMs"), trimEndMs = it.optLong("trimEndMs"),
                genre = it.optString("genre"), genreState = if (unchecked(it)) GenreState.SEARCH else it.optInt("genreState").coerceIn(GenreState.NEW, GenreState.CHOSEN),
                genreHint = if (unchecked(it)) GenreHint.RECHECK else it.optInt("genreHint").coerceIn(GenreHint.NONE, GenreHint.RECHECK),
                language = it.optString("language"), languageState = it.optInt("languageState").coerceIn(LanguageState.NEW, LanguageState.CHOSEN),
            )
        },
        list("playlists").map { p ->
            SavedPlaylist(
                Playlist(name = p.getString("name"), createdAt = p.getLong("createdAt"), coverPath = p.localImage("cover")), p.strings("songs"),
                p.list("entries").map { e ->
                    ListEntry(0, e.getInt("position"), e.getString("title"), e.optString("artist"), e.optLong("durationMs"), spotifyId = e.text("spotifyId"), previewUrl = e.text("previewUrl")) to e.text("song")
                },
            )
        },
        // As cópias anteriores à 2.19 só têm a chave de cada arquivo.
        list("removed").map { IgnoredFile(it.getString("fileKey"), it.optString("title"), it.optString("artist"), it.optLong("durationMs"), it.optLong("removedAt"), it.optBoolean("keepOut", true)) }
            .ifEmpty { strings("ignored").map { IgnoredFile(it) } },
        list("listens").map { Listen(it.getLong("startedAt"), it.getString("fileKey"), it.getString("title"), it.optString("artist"), it.localImage("artwork"), it.optLong("listenedMs")) },
        list("lyrics").map { Lyrics(it.getString("fileKey"), it.getString("text"), it.text("synced"), it.optLong("offsetMs"), it.text("translation"), if (it.optBoolean("own")) Lyrics.OWN else if (it.optBoolean("ai")) Lyrics.AI else 0) },
        list("loudness").map { SongLoudness(it.getString("fileKey"), it.getDouble("lufs").toFloat()) },
        list("origins").map { ArtistOrigin(it.getString("name"), it.getString("country"), it.optString("place"), it.optInt("kind").coerceIn(ArtistOrigin.UNKNOWN, ArtistOrigin.CHOSEN), it.optLong("checkedAt")) },
        list("members").map { BandMember(it.getString("band"), it.getString("name"), it.optString("country"), it.optString("place"), it.optInt("kind").coerceIn(ArtistOrigin.UNKNOWN, ArtistOrigin.LINKED), it.optString("roles"), it.optBoolean("former"), it.optInt("position")) },
    )

    private fun <T> array(items: List<T>, fill: JSONObject.(T) -> Unit) = JSONArray().apply { items.forEach { put(JSONObject().apply { fill(it) }) } }
    private fun JSONArray.objects() = List(length()) { getJSONObject(it) }
    private fun JSONObject.list(key: String) = optJSONArray(key)?.objects().orEmpty()
    private fun JSONObject.strings(key: String) = optJSONArray(key)?.let { a -> List(a.length()) { a.getString(it) } }.orEmpty()
    private fun JSONObject.text(key: String) = if (isNull(key)) null else getString(key)
}
