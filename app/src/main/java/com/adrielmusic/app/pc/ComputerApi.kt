package com.adrielmusic.app.pc

import android.content.res.AssetFileDescriptor
import android.os.SystemClock
import android.webkit.MimeTypeMap
import androidx.core.net.toUri
import com.adrielmusic.app.AdrielMusicApp
import com.adrielmusic.app.BuildConfig
import com.adrielmusic.app.data.ArtistOrigin
import com.adrielmusic.app.data.KeptOffline
import com.adrielmusic.app.data.Listen
import com.adrielmusic.app.data.Lyrics
import com.adrielmusic.app.data.LyricsIndex
import com.adrielmusic.app.data.Pace
import com.adrielmusic.app.data.PlacedArtist
import com.adrielmusic.app.data.Playlist
import com.adrielmusic.app.data.Rhythm
import com.adrielmusic.app.data.Song
import com.adrielmusic.app.data.WORKOUT_MIN
import com.adrielmusic.app.data.artistClues
import com.adrielmusic.app.data.comparable
import com.adrielmusic.app.data.continuation
import com.adrielmusic.app.data.languageTag
import com.adrielmusic.app.data.mixes
import com.adrielmusic.app.data.pickGenre
import com.adrielmusic.app.data.pickLanguage
import com.adrielmusic.app.data.readyForWorkout
import com.adrielmusic.app.data.similarTo
import com.adrielmusic.app.data.songsWithArtist
import com.adrielmusic.app.data.typedGenre
import com.adrielmusic.app.data.workout
import com.adrielmusic.app.data.worldArtists
import com.adrielmusic.app.drive.DriveCache
import com.adrielmusic.app.drive.driveId
import com.adrielmusic.app.drive.isAway
import com.adrielmusic.app.drive.lacksOriginal
import com.adrielmusic.app.online.LyricsTranslation
import com.adrielmusic.app.online.isOldTranslation
import com.adrielmusic.app.online.onlyFacts
import com.adrielmusic.app.online.unpackVerses
import com.adrielmusic.app.playback.Loudness
import com.adrielmusic.app.playback.VoiceMode
import com.adrielmusic.app.ui.aboutWhom
import java.io.File
import java.io.FileInputStream
import java.io.InputStream
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

/** Responde aos pedidos do programa do computador. Só os computadores autorizados passam de [hello] e [pair]. */
class ComputerApi(private val app: AdrielMusicApp, private val onUse: () -> Unit = {}) {
    private val computers = app.computers
    private val dao get() = app.repository.dao
    private val loudness by lazy { Loudness(app, dao) }

    fun handle(request: HttpRequest): HttpResponse {
        if (!isLocal(request.from)) return error(403, "rede")
        if (request.path == "/hello") return if (request.method == "GET") hello() else error(404, "caminho")
        if (request.path == "/pair") return if (request.method == "POST") pair(request) else error(404, "caminho")
        val key = request.headers["authorization"]?.takeIf { it.startsWith("Bearer ") }?.substring(7)
        if (key == null || computers.find(key) == null) return error(401, "chave")
        onUse()
        return runBlocking { answer(request) }
    }

    private fun hello() = json(
        JSONObject().put("app", "AdrielMusic").put("api", 1).put("id", computers.phoneId).put("name", computers.phoneName)
            .put("version", BuildConfig.VERSION_NAME).put("time", System.currentTimeMillis()).put("pairing", computers.pairing.value?.blocked == false),
    )

    private fun pair(request: HttpRequest): HttpResponse {
        val body = request.json() ?: return error(400, "pedido")
        return when (val result = computers.pair(body.optString("code"), body.optString("name"))) {
            is PairResult.Done -> { onUse(); json(JSONObject().put("key", result.key).put("id", computers.phoneId).put("name", computers.phoneName)) }
            PairResult.Wrong -> error(403, "codigo")
            PairResult.Closed -> error(409, "fechado")
            PairResult.Blocked -> error(429, "bloqueado")
        }
    }

    private suspend fun answer(request: HttpRequest): HttpResponse {
        val parts = request.path.trim('/').split('/')
        val id = parts.getOrNull(1)?.toLongOrNull()
        val body = if (request.method == "POST") request.json() ?: return error(400, "pedido") else JSONObject()
        return when ("${request.method} ${parts[0]}${if (parts.size > 2) "/${parts[2]}" else ""}") {
            "GET library" -> unlessKnown(request, library())
            "GET listens" -> unlessKnown(request, listens())
            "GET song", "HEAD song" -> withSong(id) { audio(it, request.query["voice"]) }
            "GET song/similar" -> withSong(id) { song -> json(JSONObject().put("songs", ids(similarTo(song, here(), dao.allListens())))) }
            "GET mixes" -> json(JSONObject().put("mixes", array(mixes(here(), dao.allListens())) { JSONObject().put("id", it.id).put("name", it.name).put("detail", it.detail).put("songs", ids(it.songs)) }))
            "GET workout" -> workoutSongs(request.query["pace"].orEmpty(), request.query["minutes"]?.toIntOrNull() ?: 30)
            "POST song/more" -> withSong(id) { song -> json(JSONObject().put("songs", ids(continuation(song, body.ids(), playable(), dao.allListens())))) }
            "POST offline" -> keepOffline(body.optString("item"), body.optBoolean("on"))
            "GET verses" -> verses(request.query["q"].orEmpty())
            "GET world" -> world()
            "GET artist" -> artist(request.query["name"].orEmpty())
            "GET photo" -> photo(request.query["name"].orEmpty())
            "POST country" -> country(body)
            "GET cover" -> cover(parts.getOrNull(1).orEmpty())
            "GET loudness" -> withSong(id) { json(JSONObject().put("loud", loudness.of(it).toDouble())) }
            "GET lyrics" -> withSong(id) { lyrics(it) }
            "POST lyrics/offset" -> withSong(id) { dao.setLyricsOffset(it.fileKey, body.optLong("offset").coerceIn(-600_000, 600_000)); ok() }
            "POST lyrics/translate" -> withSong(id) { translate(it, body.optBoolean("download")) }
            "GET karaoke" -> withSong(id) { karaoke(it) }
            "POST karaoke" -> withSong(id) { song -> withContext(Dispatchers.Main) { app.karaoke.prepare(song) {} }; karaoke(song) }
            "POST karaoke/cancel" -> withSong(id) { song -> withContext(Dispatchers.Main) { app.karaoke.cancel(song.id) }; ok() }
            "POST played" -> withSong(id) { dao.markPlayed(it.id, System.currentTimeMillis()); ok() }
            "POST listen" -> withSong(id) { listen(it, body) }
            "POST favorite" -> withSong(id) { dao.setFavoritedAt(it.id, if (body.optBoolean("on")) System.currentTimeMillis() else 0); ok() }
            "POST genre" -> json(JSONObject().put("others", JSONArray(dao.pickGenre(body.ids(), typedGenre(body.optString("genre"), dao.allSongs().map { it.genre }.distinct())))))
            "POST language" -> json(JSONObject().put("others", JSONArray(dao.pickLanguage(body.ids(), languageTag(body.optString("language"))))))
            "POST playlists" -> newPlaylist(body)
            "POST playlist/add" -> withPlaylist(id) { ok().also { _ -> dao.addToPlaylist(it.id, body.ids()) } }
            "POST playlist/remove" -> withPlaylist(id) { ok().also { _ -> body.ids().forEach { song -> dao.removeFromPlaylist(it.id, song) } } }
            else -> error(404, "caminho")
        }
    }

    // ---- Biblioteca ------------------------------------------------------------------------------

    private suspend fun library(): JSONObject {
        val loud = dao.allLoudness().associate { it.fileKey to it.lufs }
        val missing = app.repository.missing.value
        val settings = app.settings.settings.value
        // [news] diz ao computador o que este celular sabe responder.
        return JSONObject().put("news", 2).put("offline", if (settings.driveAccount.isEmpty()) JSONObject.NULL else kept())
            .put("songs", array(dao.allSongs()) {
                JSONObject().put("id", it.id).put("key", app.karaoke.name(it.fileKey)).put("title", it.title).put("artist", it.artist)
                    .put("album", it.album).put("genre", it.genre).put("language", it.language).put("albumArtist", it.albumArtist).put("track", it.trackNumber).put("duration", it.durationMs)
                    .put("trimStart", it.trimStartMs).put("trimEnd", it.trimEndMs).put("cover", coverName(it.artworkPath))
                    .put("added", it.addedAt).put("played", it.lastPlayedAt).put("favorite", it.favoritedAt)
                    .put("loud", loud[it.fileKey]?.toDouble() ?: JSONObject.NULL).put("karaoke", app.karaoke.isReady(it)).put("missing", it.id in missing).put("away", it.isAway).put("small", it.lacksOriginal)
            })
            .put("playlists", array(dao.allPlaylists()) {
                JSONObject().put("id", it.id).put("name", it.name).put("cover", coverName(it.coverPath)).put("songs", JSONArray(dao.playlistSongIds(it.id)))
            })
            .put("settings", JSONObject().put("theme", settings.theme.name).put("accent", settings.accent.name).put("evenVolume", settings.evenVolume).put("monthGoal", settings.monthGoal))
    }

    /** As que podem tocar agora. */
    private suspend fun here() = app.repository.missing.value.let { gone -> dao.allSongs().filter { it.id !in gone } }

    /** As que podem tocar agora, contando as que só estão no Google Drive. */
    private suspend fun playable() = here().filter(app.drive::canPlayNow)

    private suspend fun workoutSongs(pace: String, minutes: Int): HttpResponse {
        val wanted = Pace.entries.firstOrNull { it.name == pace } ?: return error(400, "ritmo")
        val rhythms = dao.rhythms().associate { it.fileKey to Rhythm(it.bpm, it.energy) }
        val songs = playable()
        val chosen = workout(songs, rhythms, wanted, minutes.coerceIn(5, 240), dao.allListens().groupingBy { it.fileKey }.eachCount())
        val beats = chosen.mapNotNull { rhythms[it.fileKey]?.bpm?.takeIf { bpm -> bpm > 0 } }
        return json(
            JSONObject().put("songs", ids(chosen)).put("slowest", beats.minOrNull() ?: 0).put("fastest", beats.maxOrNull() ?: 0).put("ready", readyForWorkout(songs, rhythms) >= WORKOUT_MIN)
                .put("checked", dao.allSongs().count { it.fileKey in rhythms }).put("measuring", app.settings.settings.value.findRhythm),
        )
    }

    /** O que está marcado para ficar offline. O computador conhece as músicas pelo número: "s:12". */
    private suspend fun kept(): JSONArray {
        val items = dao.kept().toSet()
        return JSONArray(items.filter { !it.startsWith(KeptOffline.song("")) } + dao.allSongs().filter { KeptOffline.song(it.fileKey) in items }.map { "s:${it.id}" })
    }

    private suspend fun keepOffline(item: String, on: Boolean): HttpResponse {
        if (app.settings.settings.value.driveAccount.isEmpty()) return error(409, "drive")
        val id = item.substringAfter(':', "").toLongOrNull()
        val known = when {
            item == KeptOffline.FAVORITES -> item
            item.startsWith("s:") -> dao.allSongs().firstOrNull { it.id == id }?.let { KeptOffline.song(it.fileKey) }
            item.startsWith("p:") -> dao.allPlaylists().firstOrNull { it.id == id }?.let { KeptOffline.playlist(it.id) }
            else -> null
        } ?: return error(404, "item")
        if (on) dao.keepOffline(KeptOffline(known)) else dao.stopKeeping(known)
        // Com o app fechado, ninguém mais repararia na mudança.
        val song = if (on && item.startsWith("s:")) dao.allSongs().firstOrNull { it.id == id } else null
        app.scope.launch { song?.let { app.drive.keepNow(it) }; app.drive.chores() }
        return ok()
    }

    private fun ids(songs: List<Song>) = JSONArray(songs.map { it.id })

    private var index: Pair<Long, LyricsIndex>? = null

    /** As letras ficam prontas por um minuto: a pessoa ainda está digitando. */
    private suspend fun verses(text: String): HttpResponse {
        val now = System.currentTimeMillis()
        val ready = index?.takeIf { now - it.first in 0..60_000 }?.second ?: LyricsIndex(dao.allLyrics()).also { index = now to it }
        val byKey = dao.allSongs().associateBy { it.fileKey }
        return json(JSONObject().put("found", array(ready.find(text.take(200)).filter { it.fileKey in byKey }.take(50)) { JSONObject().put("id", byKey.getValue(it.fileKey).id).put("verse", it.verse) }))
    }

    // ---- Artistas e países -----------------------------------------------------------------------

    private suspend fun world(): HttpResponse {
        val world = worldArtists(dao.allSongs(), dao.origins())
        val members = dao.bandMembers().groupBy { it.band }
        fun artists(list: List<PlacedArtist>) = array(list) { a ->
            JSONObject().put("name", a.name).put("detail", a.detail).put("songs", ids(a.songs)).put("group", a.origin?.kind == ArtistOrigin.FORMED).put("members", array(members[comparable(a.name)].orEmpty()) {
                JSONObject().put("name", it.name).put("country", it.country).put("origin", it.origin).put("roles", it.roles).put("former", it.isFormer)
            })
        }
        return json(
            JSONObject().put("countries", array(world.countries) { JSONObject().put("code", it.code).put("artists", artists(it.artists)) })
                .put("unknown", artists(world.unknown)).put("waiting", world.waiting).put("searching", app.settings.settings.value.findCountries),
        )
    }

    private suspend fun country(body: JSONObject): HttpResponse {
        val name = comparable(body.optString("artist"))
        val code = body.optString("country")
        if (name.isEmpty() || code !in java.util.Locale.getISOCountries()) return error(400, "pais")
        dao.saveOrigins(listOf(ArtistOrigin(name, code, "", ArtistOrigin.CHOSEN, System.currentTimeMillis())))
        return ok()
    }

    /** As pistas separam artistas de mesmo nome e não saem do celular. */
    private suspend fun <T> about(name: String, search: suspend (List<String>, List<String>) -> T?): Result<T?> = dao.allSongs().let { songs ->
        val own = songsWithArtist(songs, name)
        // Só quem está na biblioteca: o celular não pesquisa nomes soltos a pedido da rede.
        if (name.isBlank() || own.isEmpty()) Result.success(null) else try { Result.success(search(artistClues(songs, name), own.map { it.title })) } catch (e: java.io.IOException) { Result.failure(e) }
    }

    private suspend fun artist(name: String): HttpResponse {
        val info = about(name) { clues, titles -> app.artists.of(name, clues, titles) }.getOrElse { return error(503, "internet") } ?: return json(JSONObject().put("found", false))
        return json(
            JSONObject().put("found", true).put("whose", aboutWhom(name, info) ?: JSONObject.NULL).put("summary", info.summary).put("text", info.text).put("page", info.page).put("source", info.source)
                .put("language", info.language).put("translated", info.translated).put("onlyFacts", info.onlyFacts),
        )
    }

    private suspend fun photo(name: String): HttpResponse {
        val photo = about(name) { clues, titles -> app.photos.of(name, clues, titles) }.getOrElse { return error(503, "internet") }
        return if (photo == null || !photo.file.isFile) error(404, "foto") else HttpResponse(200, "image/jpeg", content = FileContent(photo.file))
    }

    /** O histórico, para as mais ouvidas. Cada música aparece uma vez, com os textos da última audição. */
    private suspend fun listens(): JSONObject {
        val all = dao.allListens()
        val order = LinkedHashMap<String, Int>()
        val rows = all.map { JSONArray(listOf(it.startedAt, order.getOrPut(it.fileKey) { order.size }, it.listenedMs)) }
        val last = all.associateBy { it.fileKey }
        val ids = dao.allSongs().associate { it.fileKey to it.id }
        return JSONObject().put("listens", JSONArray(rows)).put("songs", array(order.keys) { key ->
            val l = last.getValue(key)
            JSONObject().put("id", ids[key] ?: JSONObject.NULL).put("title", l.title).put("artist", l.artist).put("cover", coverName(l.artworkPath))
        })
    }

    /** Se nada mudou desde a última vez, não manda tudo de novo. */
    private fun unlessKnown(request: HttpRequest, value: JSONObject): HttpResponse {
        val bytes = value.toString().toByteArray()
        val tag = "\"${java.util.UUID.nameUUIDFromBytes(bytes)}\""
        val headers = mapOf("ETag" to tag)
        return if (request.headers["if-none-match"] == tag) HttpResponse(304, headers = headers) else HttpResponse(200, bytes = bytes, headers = headers)
    }

    private suspend fun newPlaylist(body: JSONObject): HttpResponse {
        val name = body.optString("name").trim().take(80)
        if (name.isEmpty()) return error(400, "nome")
        val id = dao.insertPlaylist(Playlist(name = name, createdAt = System.currentTimeMillis()))
        dao.addToPlaylist(id, body.ids())
        return json(JSONObject().put("id", id))
    }

    private suspend fun listen(song: Song, body: JSONObject): HttpResponse {
        val at = body.optLong("startedAt")
        val listened = body.optLong("listenedMs")
        if (at !in 1..System.currentTimeMillis() + 60_000 || listened !in 1..86_400_000) return error(400, "pedido")
        dao.saveListen(Listen(at, song.fileKey, song.title, song.artist, song.artworkPath, listened))
        return ok()
    }

    // ---- Arquivos --------------------------------------------------------------------------------

    private val chosen = ConcurrentHashMap<String, Pair<Boolean, Long>>()

    private fun audio(song: Song, voice: String?): HttpResponse {
        if (voice != null) {
            val mode = VoiceMode.entries.firstOrNull { it.name == voice } ?: return error(400, "voz")
            val file = app.karaoke.file(song.fileKey, mode)?.takeIf(File::isFile) ?: return error(404, "karaoke")
            return HttpResponse(200, "audio/mp4", content = FileContent(file))
        }
        val uri = song.uri.toUri()
        val path = uri.path.takeIf { uri.scheme == "file" }
        return try {
            song.driveId?.let { id ->
                // O computador pede a música em pedaços: todos precisam sair do mesmo arquivo.
                val now = SystemClock.elapsedRealtime()
                val file = app.drive.toPlay(id, chosen[id]?.takeIf { now - it.second < 15 * 60_000 }?.first)
                chosen[id] = DriveCache.isSmall(file) to now
                return HttpResponse(200, if (DriveCache.isSmall(file)) "audio/mp4" else app.contentResolver.getType(uri) ?: "audio/mpeg", content = FileContent(file))
            }
            if (path != null) HttpResponse(200, mimeType(File(path).extension), content = FileContent(File(path).also { require(it.isFile) }))
            else HttpResponse(200, app.contentResolver.getType(uri) ?: "application/octet-stream", content = DescriptorContent(app.contentResolver.openAssetFileDescriptor(uri, "r")!!))
        } catch (_: Exception) {
            // Apagada, movida ou em um cartão retirado.
            error(404, "arquivo")
        }
    }

    private fun mimeType(extension: String) = MimeTypeMap.getSingleton().getMimeTypeFromExtension(extension.lowercase()) ?: "application/octet-stream"

    private fun coverName(path: String?): Any = path?.let(::File)?.let { "${it.parentFile?.name}-${it.name}" } ?: JSONObject.NULL

    private fun cover(name: String): HttpResponse {
        val (folder, file) = Regex("(artwork|covers)-([A-Za-z0-9_-]+\\.[a-z0-9]+)").matchEntire(name)?.destructured ?: return error(404, "capa")
        val image = File(File(app.filesDir, folder), file)
        if (!image.isFile) return error(404, "capa")
        return HttpResponse(200, mimeType(image.extension), content = FileContent(image))
    }

    // ---- Letra e karaokê -------------------------------------------------------------------------

    private suspend fun lyrics(song: Song): HttpResponse {
        val lyrics = app.lyrics.of(song).getOrElse { return error(503, "internet") } ?: return json(JSONObject().put("found", false))
        return json(
            JSONObject().put("found", true).put("text", lyrics.text).put("synced", lyrics.synced.orEmpty().takeIf { it != Lyrics.NOT_HEARD }.orEmpty()).put("offset", lyrics.offsetMs)
                .put("translation", lyrics.translation?.takeIf { !isOldTranslation(it) }?.let { JSONObject(unpackVerses(it)) } ?: JSONObject.NULL),
        )
    }

    private suspend fun translate(song: Song, download: Boolean): HttpResponse {
        val lyrics = dao.lyrics(song.fileKey) ?: return error(404, "letra")
        val answer = JSONObject()
        when (val result = app.lyrics.translate(song, lyrics, download)) {
            is LyricsTranslation.Ready -> answer.put("state", "ready").put("verses", JSONObject(result.verses))
            is LyricsTranslation.NeedsDownload -> answer.put("state", "download").put("language", result.language)
            LyricsTranslation.AlreadyPortuguese -> answer.put("state", "portuguese")
            LyricsTranslation.UnknownLanguage -> answer.put("state", "unknown")
            LyricsTranslation.Failed, is LyricsTranslation.Working -> answer.put("state", "failed")
        }
        return json(answer)
    }

    private fun karaoke(song: Song): HttpResponse {
        val work = app.karaoke.work.value.firstOrNull { it.songId == song.id }
        return json(JSONObject().put("ready", app.karaoke.isReady(song)).put("working", work != null).put("progress", work?.progress?.toDouble() ?: JSONObject.NULL))
    }

    // ---- Apoio -----------------------------------------------------------------------------------

    private suspend fun withSong(id: Long?, block: suspend (Song) -> HttpResponse): HttpResponse =
        id?.let { dao.songsByIds(listOf(it)).firstOrNull() }?.let { block(it) } ?: error(404, "musica")

    private suspend fun withPlaylist(id: Long?, block: suspend (Playlist) -> HttpResponse): HttpResponse =
        dao.allPlaylists().firstOrNull { it.id == id }?.let { block(it) } ?: error(404, "playlist")

    private suspend fun JSONObject.ids(): List<Long> {
        val wanted = optJSONArray("songs")?.let { a -> (0 until a.length()).map { a.optLong(it) } }.orEmpty().take(20_000)
        return app.repository.songsInOrder(wanted).map { it.id }
    }

    private inline fun <T> array(items: Iterable<T>, toJson: (T) -> JSONObject) = JSONArray().apply { items.forEach { put(toJson(it)) } }
    private fun HttpRequest.json() = runCatching { JSONObject(body.decodeToString().ifBlank { "{}" }) }.getOrNull()
    private fun json(value: JSONObject) = HttpResponse(200, bytes = value.toString().toByteArray())
    private fun ok() = json(JSONObject())
    private fun error(status: Int, reason: String) = HttpResponse(status, bytes = JSONObject().put("error", reason).toString().toByteArray())
}

private class FileContent(private val file: File) : Content {
    override val size = file.length()
    override fun openAt(position: Long): InputStream = FileInputStream(file).apply { channel.position(position) }
    override fun close() = Unit
}

/** Música que ficou na pasta do usuário, aberta pelo sistema. */
private class DescriptorContent(private val descriptor: AssetFileDescriptor) : Content {
    override val size = descriptor.length.takeIf { it >= 0 } ?: descriptor.parcelFileDescriptor.statSize.also { if (it < 0) { descriptor.close(); throw java.io.IOException("Tamanho desconhecido") } }
    override fun openAt(position: Long): InputStream = FileInputStream(descriptor.fileDescriptor).apply { channel.position(descriptor.startOffset + position) }
    override fun close() = descriptor.close()
}
