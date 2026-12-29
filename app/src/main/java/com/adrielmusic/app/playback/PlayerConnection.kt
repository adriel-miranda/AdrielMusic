package com.adrielmusic.app.playback

import android.content.ComponentName
import android.content.Context
import android.os.Bundle
import androidx.core.content.ContextCompat
import androidx.media3.common.C
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionToken
import com.adrielmusic.app.data.Song
import com.google.common.util.concurrent.ListenableFuture
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

/** [index] é a posição interna no player; muda quando a fila é editada. */
data class QueueEntry(val index: Int, val songId: Long)

data class PlayerState(
    val songId: Long? = null,
    val isPlaying: Boolean = false,
    val shuffle: Boolean = false,
    val repeatMode: Int = Player.REPEAT_MODE_OFF,
    /** Na ordem em que vai tocar, inclusive no modo aleatório. */
    val queue: List<QueueEntry> = emptyList(),
    val queuePosition: Int = 0,
)

/** Ponte entre a interface e o [PlaybackService]. Usar somente na thread principal. */
class PlayerConnection(private val context: Context, private val onError: (songId: Long?) -> Unit) {
    private var future: ListenableFuture<MediaController>? = null
    private var controller: MediaController? = null
    private val pending = mutableListOf<(MediaController) -> Unit>()

    private val _state = MutableStateFlow(PlayerState())
    val state = _state.asStateFlow()

    fun connect() {
        if (future != null) return
        val token = SessionToken(context, ComponentName(context, PlaybackService::class.java))
        val connecting = MediaController.Builder(context, token).setListener(object : MediaController.Listener {
            override fun onDisconnected(c: MediaController) {
                if (controller === c) disconnect()
            }
        }).buildAsync()
        future = connecting
        connecting.addListener({
            if (future !== connecting) return@addListener
            val c = runCatching { connecting.get() }.getOrNull()
            if (c == null) {
                future = null
                return@addListener
            }
            controller = c
            c.addListener(listener)
            publish(c, queueChanged = true)
            pending.forEach { it(c) }
            pending.clear()
        }, ContextCompat.getMainExecutor(context))
    }

    fun disconnect() {
        controller?.removeListener(listener)
        controller = null
        future?.let(MediaController::releaseFuture)
        future = null
    }

    private fun withController(action: (MediaController) -> Unit) {
        controller?.let(action) ?: run {
            pending += action
            connect()
        }
    }

    val positionMs get() = controller?.currentPosition?.coerceAtLeast(0) ?: 0
    val durationMs get() = controller?.duration?.takeIf { it != C.TIME_UNSET && it > 0 } ?: 0

    private fun send(action: String, args: Bundle.() -> Unit = {}) =
        withController { it.sendCustomCommand(SessionCommand(action, Bundle.EMPTY), Bundle().apply(args)) }

    /** [shuffle] nulo mantém o modo atual. */
    fun play(songs: List<Song>, startIndex: Int, shuffle: Boolean? = null) {
        if (songs.isEmpty()) return
        send(QueueCommand.PLAY) {
            putLongArray("ids", songs.ids())
            putInt("index", startIndex)
            shuffle?.let { putBoolean("shuffle", it) }
        }
    }

    fun playInOrder(songs: List<Song>) = play(songs, 0, shuffle = false)

    fun playShuffled(songs: List<Song>) {
        if (songs.isNotEmpty()) play(songs, songs.indices.random(), shuffle = true)
    }

    private fun List<Song>.ids() = LongArray(size) { this[it].id }

    fun togglePlay() = withController {
        if (it.isPlaying) it.pause() else {
            if (it.playbackState == Player.STATE_IDLE) it.prepare()
            if (it.playbackState == Player.STATE_ENDED) it.seekToDefaultPosition(0)
            it.play()
        }
    }

    fun next() = withController { it.seekToNext() }
    fun previous() = withController { it.seekToPrevious() }
    fun previousTrack() = withController { it.seekToPreviousMediaItem() }
    fun seekTo(ms: Long) = withController { it.seekTo(ms) }
    fun toggleShuffle() = withController { it.shuffleModeEnabled = !it.shuffleModeEnabled }

    fun cycleRepeat() = withController {
        it.repeatMode = when (it.repeatMode) {
            Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ALL
            Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE
            else -> Player.REPEAT_MODE_OFF
        }
    }

    fun playNext(songs: List<Song>) = send(QueueCommand.ADD) { putLongArray("ids", songs.ids()); putBoolean("next", true) }
    fun addToQueue(songs: List<Song>) = send(QueueCommand.ADD) { putLongArray("ids", songs.ids()) }

    /** Posições na ordem de reprodução. */
    fun move(from: Int, to: Int) = send(QueueCommand.MOVE) { putInt("from", from); putInt("to", to) }

    /** Tira tudo, menos a música atual. */
    /** Músicas editadas ou cortadas. */
    fun refresh(songs: List<Song>) = send(QueueCommand.REFRESH) { putLongArray("ids", songs.ids()) }

    fun clearQueue() = send(QueueCommand.CLEAR)

    fun jumpTo(index: Int) = withController {
        if (index !in 0 until it.mediaItemCount) return@withController
        it.seekToDefaultPosition(index)
        if (it.playbackState == Player.STATE_IDLE) it.prepare()
        it.play()
    }

    fun removeAt(index: Int) = withController { if (index in 0 until it.mediaItemCount) it.removeMediaItem(index) }

    /** Tira da fila as músicas removidas da biblioteca. */
    fun forget(ids: Set<Long>) = withController {
        for (i in it.mediaItemCount - 1 downTo 0) {
            if (it.getMediaItemAt(i).mediaId.toLongOrNull() in ids) it.removeMediaItem(i)
        }
    }

    private fun publish(p: Player, queueChanged: Boolean) {
        val queue = if (queueChanged) {
            p.playOrder().map { QueueEntry(it, p.getMediaItemAt(it).mediaId.toLongOrNull() ?: -1) }
        } else {
            _state.value.queue
        }
        _state.value = PlayerState(
            songId = p.currentMediaItem?.mediaId?.toLongOrNull(),
            isPlaying = p.isPlaying,
            shuffle = p.shuffleModeEnabled,
            repeatMode = p.repeatMode,
            queue = queue,
            queuePosition = queue.indexOfFirst { it.index == p.currentMediaItemIndex }.coerceAtLeast(0),
        )
    }

    private val listener = object : Player.Listener {
        override fun onEvents(player: Player, events: Player.Events) =
            publish(player, events.containsAny(Player.EVENT_TIMELINE_CHANGED, Player.EVENT_SHUFFLE_MODE_ENABLED_CHANGED))

        override fun onPlayerError(error: PlaybackException) =
            onError(controller?.currentMediaItem?.mediaId?.toLongOrNull())
    }
}
