package com.adrielmusic.app.playback

import com.adrielmusic.app.AdrielMusicApp
import android.content.Context
import android.os.SystemClock
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.extractor.DefaultExtractorsFactory
import androidx.media3.extractor.mp3.Mp3Extractor
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * Cuida do volume do tocador: transição suave entre músicas, volume equilibrado e timer para dormir.
 *
 * Na transição, um segundo tocador assume só o final da música atual enquanto o principal já passa
 * para a próxima. Assim a fila, a notificação e os controles continuam em um único tocador.
 */
@OptIn(UnstableApi::class)
class Mixer(
    private val context: Context, private val player: ExoPlayer, private val eq: EqState, private val voice: VoiceState, private val sleep: SleepTimer, private val scope: CoroutineScope,
) : Player.Listener {
    var crossfadeMs = 0L
        set(value) { field = value; if (value == 0L) dropTail() }

    private var tail: ExoPlayer? = null
    private var tailLevel = 1f
    private var fadeStartedAt: Long? = null
    private var fadeLength = 0L
    /** A música atual não vai ter transição (não deu tempo de preparar ou o arquivo falhou). */
    private var skipThisSong = false
    private var failures = 0
    private var switching = false
    private var mainFade = 1f
    private var sleepFade = 1f
    private var level = 1f
    private var wantedLevel = 1f
    private var loop: Job? = null

    /** [smooth]: a música já está tocando, então o ajuste é gradual. */
    fun setLevel(value: Float, smooth: Boolean) {
        wantedLevel = value
        if (!smooth || !player.playWhenReady) level = value
        applyVolume()
    }

    private fun applyVolume() {
        val v = (level * mainFade * sleepFade).coerceIn(0f, 1f)
        if (player.volume != v) player.volume = v
    }

    override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
        if (!playWhenReady && reason == Player.PLAY_WHEN_READY_CHANGE_REASON_END_OF_MEDIA_ITEM) sleep.cancel()
        loop?.cancel()
        if (!playWhenReady) return dropTail()
        sleep.clearExpired()
        sleepFade = 1f
        applyVolume()
        loop = scope.launch { while (true) delay(step()) }
    }

    override fun onPlaybackStateChanged(state: Int) {
        if (state == Player.STATE_ENDED && sleep.state.value == SleepTimer.EndOfSong) sleep.cancel()
    }

    override fun onPlaybackSuppressionReasonChanged(reason: Int) {
        if (reason != Player.PLAYBACK_SUPPRESSION_REASON_NONE) dropTail()
    }

    override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
        skipThisSong = false
        failures = 0
        if (!switching) dropTail()
    }

    override fun onPositionDiscontinuity(old: Player.PositionInfo, new: Player.PositionInfo, reason: Int) {
        // Avançar ou voltar antes da transição: ela será preparada de novo na hora certa.
        if (!switching && reason == Player.DISCONTINUITY_REASON_SEEK && fadeStartedAt == null) { dropTail(); skipThisSong = false }
    }

    override fun onPlayerError(error: PlaybackException) = dropTail()

    fun release() {
        loop?.cancel()
        dropTail()
    }

    private fun dropTail() {
        tail?.release()
        tail = null
        fadeStartedAt = null
        mainFade = 1f
        applyVolume()
    }

    /** Faz o que for preciso agora e devolve quanto esperar até a próxima checagem. */
    private fun step(): Long {
        var wait = 1_000L
        val left = sleep.leftMs()
        if (left != null && left <= 0) {
            sleep.cancel()
            player.pause()
            return wait
        }
        sleepFade = if (left == null) 1f else (left / SLEEP_FADE_MS.toFloat()).coerceIn(0f, 1f)
        if (left != null) wait = minOf(wait, if (left < SLEEP_FADE_MS) 50 else left - SLEEP_FADE_MS)
        if (level != wantedLevel) {
            level += (wantedLevel - level).coerceIn(-0.02f, 0.02f)
            wait = 40
        }
        wait = minOf(wait, crossfade())
        applyVolume()
        return wait.coerceAtLeast(15)
    }

    private fun crossfade(): Long {
        val now = SystemClock.elapsedRealtime()
        fadeStartedAt?.let { started ->
            val t = ((now - started) / fadeLength.toFloat()).coerceIn(0f, 1f)
            if (t >= 1f) { dropTail(); return 1_000 }
            // Curvas de energia constante: a soma das duas não dá um "buraco" no meio.
            mainFade = sin(t * PI / 2).toFloat()
            tail?.volume = tailLevel * cos(t * PI / 2).toFloat() * sleepFade
            return 30
        }
        val possible = crossfadeMs > 0 && !skipThisSong && sleep.state.value != SleepTimer.EndOfSong && player.playbackState == Player.STATE_READY &&
            player.repeatMode != Player.REPEAT_MODE_ONE && player.hasNextMediaItem() && player.duration > 0
        if (!possible) {
            if (tail != null) dropTail()
            return 1_000
        }
        val speed = player.playbackParameters.speed
        // Músicas curtas têm transição menor, de no máximo um quarto delas.
        val fade = minOf(crossfadeMs, (player.duration / 4 / speed).toLong())
        val left = ((player.duration - player.currentPosition) / speed).toLong()
        val t = tail
        if (t == null) {
            if (left > fade + PREPARE_MS) return left - fade - PREPARE_MS
            if (left > fade + LEAD_MS) tail = prepareTail(player.duration - ((fade + LEAD_MS) * speed).toLong()) else skipThisSong = true
            return 30
        }
        if (left > fade + LEAD_MS) return minOf(left - fade - LEAD_MS, 200)
        // Começa mudo um instante antes, para a troca não ter falha.
        if (!t.playWhenReady && t.playbackState == Player.STATE_READY) t.play()
        if (left > fade) return 15
        if (t.isPlaying) switchToNext(t, fade)
        else if (left < fade - 1_000) { dropTail(); skipThisSong = true }
        return 15
    }

    private fun switchToNext(t: ExoPlayer, fade: Long) {
        tailLevel = level
        t.volume = tailLevel * sleepFade
        mainFade = 0f
        applyVolume()
        fadeStartedAt = SystemClock.elapsedRealtime()
        fadeLength = fade
        switching = true
        player.seekToNextMediaItem()
        switching = false
    }

    private fun prepareTail(positionMs: Long): ExoPlayer {
        // Em MP3 de taxa variável, o índice deixa a posição exata.
        val extractors = DefaultExtractorsFactory().setMp3ExtractorFlags(Mp3Extractor.FLAG_ENABLE_INDEX_SEEKING)
        return ExoPlayer.Builder(context, equalizedRenderers(context, eq, voice, main = false)).setMediaSourceFactory(DefaultMediaSourceFactory(DriveSource.Factory(context, (context.applicationContext as AdrielMusicApp).drive, waits = false), extractors))
            // O foco de áudio já é do tocador principal.
            .setAudioAttributes(AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MUSIC).build(), false)
            .build().apply {
                addListener(object : Player.Listener {
                    override fun onPlayerError(error: PlaybackException) {
                        if (tail !== this@apply) return
                        dropTail()
                        // O decodificador do aparelho pode estar ocupado por um instante: tenta de novo enquanto der tempo.
                        if (++failures >= 3) skipThisSong = true
                    }
                })
                volume = 0f
                playbackParameters = player.playbackParameters
                skipSilenceEnabled = player.skipSilenceEnabled
                setMediaItem(player.currentMediaItem!!, positionMs)
                prepare()
            }
    }

    private companion object {
        const val PREPARE_MS = 8_000L
        const val LEAD_MS = 250L
        const val SLEEP_FADE_MS = 10_000L
    }
}
