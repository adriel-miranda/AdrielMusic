package com.adrielmusic.app.online

import android.content.Context
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.supervisorScope

data class OnlineState(
    val query: String = "",
    val loading: Boolean = false,
    val tracks: List<OnlineTrack> = emptyList(),
    val albums: List<OnlineAlbum> = emptyList(),
    val error: String? = null,
    /** Um dos catálogos não respondeu, mas o outro trouxe resultados. */
    val partial: String? = null,
    /** Faixas dos discos abertos; nulo enquanto carregam. */
    val opened: Map<String, List<OnlineTrack>?> = emptyMap(),
    val previewUrl: String? = null,
)

/** Pesquisa no catálogo gratuito e prévia das músicas, direto da internet. */
class OnlineSearch(private val context: Context, private val scope: CoroutineScope) {
    private val _state = MutableStateFlow(OnlineState())
    val state = _state.asStateFlow()
    private var search: Job? = null
    private var preview: ExoPlayer? = null

    fun search(query: String) {
        val q = query.trim()
        if (q.isEmpty()) return
        search?.cancel()
        stopPreview()
        _state.value = OnlineState(query = q, loading = true)
        search = scope.launch {
            // Os dois catálogos são independentes: se um falhar, o outro ainda aparece.
            supervisorScope {
                val tracks = async { Catalog.searchTracks(q) }
                val albums = async { Catalog.searchAlbums(q) }
                val t = attempt { tracks.await() }
                _state.update { it.copy(tracks = t.getOrDefault(emptyList())) }
                val a = attempt { albums.await() }
                _state.update {
                    it.copy(
                        loading = false, albums = a.getOrDefault(emptyList()),
                        error = if (t.getOrNull().isNullOrEmpty() && a.getOrNull().isNullOrEmpty()) {
                            (t.exceptionOrNull() ?: a.exceptionOrNull())?.let(::explain)
                        } else null,
                        partial = when {
                            t.isFailure -> "O catálogo do Jamendo não respondeu. " + explain(t.exceptionOrNull()!!)
                            a.isFailure -> "O Internet Archive não respondeu. " + explain(a.exceptionOrNull()!!)
                            else -> null
                        },
                    )
                }
            }
        }
    }

    fun toggleAlbum(album: OnlineAlbum, onError: (String) -> Unit) {
        if (album.id in _state.value.opened) {
            _state.update { it.copy(opened = it.opened - album.id) }
            return
        }
        _state.update { it.copy(opened = it.opened + (album.id to null)) }
        scope.launch {
            val result = attempt { Catalog.albumTracks(album) }
            _state.update { s ->
                if (album.id !in s.opened) return@update s
                s.copy(opened = result.getOrNull()?.let { s.opened + (album.id to it) } ?: (s.opened - album.id))
            }
            result.exceptionOrNull()?.let { onError(explain(it)) }
        }
    }

    /** Toca a prévia. O foco de áudio pausa o que estiver tocando na biblioteca. */
    fun togglePreview(track: OnlineTrack, onError: (String) -> Unit) {
        if (_state.value.previewUrl == track.url) return stopPreview()
        stopPreview()
        _state.update { it.copy(previewUrl = track.url) }
        preview = ExoPlayer.Builder(context)
            .setAudioAttributes(
                AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MUSIC).build(), true,
            ).build().apply {
                addListener(object : Player.Listener {
                    override fun onPlaybackStateChanged(state: Int) { if (state == Player.STATE_ENDED) stopPreview() }
                    override fun onPlayWhenReadyChanged(play: Boolean, reason: Int) { if (!play) stopPreview() }
                    override fun onPlayerError(error: PlaybackException) {
                        stopPreview()
                        onError("Não foi possível tocar a prévia.")
                    }
                })
                setMediaItem(MediaItem.fromUri(track.url))
                prepare()
                play()
            }
    }

    fun stopPreview() {
        val p = preview ?: return
        preview = null
        _state.update { it.copy(previewUrl = null) }
        p.release()
    }

    fun release() = stopPreview()
}

private inline fun <T> attempt(block: () -> T): Result<T> = try {
    Result.success(block())
} catch (e: CancellationException) {
    throw e
} catch (e: Exception) {
    Result.failure(e)
}
