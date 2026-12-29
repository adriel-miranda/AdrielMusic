package com.adrielmusic.app.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.view.View
import android.widget.RemoteViews
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.adrielmusic.app.AdrielMusicApp
import com.adrielmusic.app.MainActivity
import com.adrielmusic.app.R
import com.adrielmusic.app.playback.PlaybackService
import com.adrielmusic.app.playback.toMediaItem
import com.adrielmusic.app.share.loadArtwork
import kotlinx.coroutines.delay
import kotlinx.coroutines.guava.await
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/** Capa, título e controles na tela inicial do celular. */
class PlayerWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) = background(context) { app ->
        val now = shown
        if (now != null) return@background draw(app, now)
        // O app não está tocando: mostra a música em que o usuário parou.
        val saved = app.settings.loadQueue()
        val song = saved?.let { app.repository.songsInOrder(listOf(it.songIds.getOrNull(it.index) ?: -1)).firstOrNull() }
        show(app, song?.toMediaItem()?.mediaMetadata, false)
    }

    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action
        if (action != TOGGLE && action != NEXT && action != PREVIOUS) return super.onReceive(context, intent)
        background(context) { app -> withTimeoutOrNull(8_000) { control(app, action) } }
    }

    private fun background(context: Context, work: suspend (AdrielMusicApp) -> Unit) {
        val app = context.applicationContext as AdrielMusicApp
        val pending = goAsync()
        app.scope.launch { try { work(app) } finally { pending.finish() } }
    }

    private suspend fun control(app: AdrielMusicApp, action: String) {
        val connecting = MediaController.Builder(app, SessionToken(app, ComponentName(app, PlaybackService::class.java))).buildAsync()
        try {
            val player = connecting.await()
            // Com o app fechado, a fila salva leva um instante para voltar.
            withTimeoutOrNull(3_000) { while (player.mediaItemCount == 0) delay(50) } ?: return show(app, null, false)
            when (action) {
                NEXT -> player.seekToNext()
                PREVIOUS -> player.seekToPrevious()
                else -> if (player.isPlaying) player.pause() else {
                    if (player.playbackState == Player.STATE_IDLE) player.prepare()
                    if (player.playbackState == Player.STATE_ENDED) player.seekToDefaultPosition(0)
                    player.play()
                }
            }
            // O serviço precisa de um momento para se manter sozinho antes de soltarmos a conexão.
            delay(1_500)
        } catch (_: java.util.concurrent.ExecutionException) {
        } finally {
            MediaController.releaseFuture(connecting)
        }
    }

    private data class Shown(val title: String?, val artist: String?, val artworkPath: String?, val playing: Boolean)

    companion object {
        private const val TOGGLE = "com.adrielmusic.app.widget.TOGGLE"
        private const val NEXT = "com.adrielmusic.app.widget.NEXT"
        private const val PREVIOUS = "com.adrielmusic.app.widget.PREVIOUS"
        private var shown: Shown? = null
        private var cover: Pair<String, Bitmap?>? = null

        private fun name(context: Context) = ComponentName(context, PlayerWidget::class.java)

        /** Chamado a cada mudança no player; só redesenha se algo visível mudou. */
        fun show(context: Context, song: MediaMetadata?, playing: Boolean) {
            val now = Shown(song?.title?.toString(), song?.artist?.toString(), song?.artworkUri?.path, playing && song != null)
            if (now == shown) return
            shown = now
            draw(context, now)
        }

        private fun draw(context: Context, now: Shown) {
            val manager = AppWidgetManager.getInstance(context) ?: return
            if (manager.getAppWidgetIds(name(context)).isEmpty()) return
            val views = RemoteViews(context.packageName, R.layout.widget_player)
            views.setTextViewText(R.id.widget_title, now.title ?: "AdrielMusic")
            views.setTextViewText(R.id.widget_artist, if (now.title == null) "Toque para escolher uma música" else now.artist.orEmpty())
            val art = now.artworkPath?.let { path -> cover?.takeIf { it.first == path } ?: (path to loadArtwork(path, 200)).also { cover = it } }?.second
            if (art != null) views.setImageViewBitmap(R.id.widget_cover, art) else views.setImageViewResource(R.id.widget_cover, R.drawable.logo_mark)
            views.setImageViewResource(R.id.widget_play, if (now.playing) R.drawable.widget_pause else R.drawable.widget_play)
            views.setContentDescription(R.id.widget_play, if (now.playing) "Pausar" else "Tocar")
            views.setViewVisibility(R.id.widget_controls, if (now.title == null) View.GONE else View.VISIBLE)
            fun button(id: Int, action: String) = views.setOnClickPendingIntent(
                id, PendingIntent.getBroadcast(context, 0, Intent(action).setComponent(name(context)).addFlags(Intent.FLAG_RECEIVER_FOREGROUND), PendingIntent.FLAG_IMMUTABLE),
            )
            button(R.id.widget_previous, PREVIOUS)
            button(R.id.widget_play, TOGGLE)
            button(R.id.widget_next, NEXT)
            views.setOnClickPendingIntent(
                R.id.widget_root,
                PendingIntent.getActivity(
                    context, 1, Intent(context, MainActivity::class.java).putExtra(MainActivity.EXTRA_OPEN_PLAYER, now.title != null),
                    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
                ),
            )
            manager.updateAppWidget(name(context), views)
        }

        fun canPin(context: Context) = AppWidgetManager.getInstance(context)?.isRequestPinAppWidgetSupported == true
        fun pin(context: Context) { AppWidgetManager.getInstance(context)?.requestPinAppWidget(name(context), null, null) }
    }
}
