package com.adrielmusic.app.ui.screens

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.annotation.OptIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import com.adrielmusic.app.data.Song
import com.adrielmusic.app.playback.seekableExtractors
import com.adrielmusic.app.ui.Artwork
import com.adrielmusic.app.ui.ScreenBar
import com.adrielmusic.app.ui.albumKeyOrTitle
import kotlinx.coroutines.delay
import java.util.Locale

private const val SHORTEST = 5_000L

private fun exact(ms: Long) = String.format(Locale("pt", "BR"), "%d:%04.1f", ms / 60_000, ms % 60_000 / 1000.0)

/** Escolhe um trecho ouvindo a música: para tocar só ele no app ou para virar toque de celular. */
@OptIn(UnstableApi::class)
@Composable
fun TrimScreen(
    song: Song, creating: Boolean, say: (String) -> Unit, onBack: () -> Unit, onTrim: (Long, Long) -> Unit, onRingtone: (Long, Long, onDone: () -> Unit) -> Unit,
) {
    val context = LocalContext.current
    val total = song.durationMs
    var start by rememberSaveable { mutableLongStateOf(song.trimStartMs) }
    var end by rememberSaveable { mutableLongStateOf(if (song.trimEndMs > 0) song.trimEndMs else total) }
    var playing by remember { mutableStateOf(false) }
    var position by remember { mutableLongStateOf(start) }
    var done by rememberSaveable { mutableStateOf(false) }
    val currentSay by rememberUpdatedState(say)
    val player = remember(song.uri) {
        ExoPlayer.Builder(context).setMediaSourceFactory(DefaultMediaSourceFactory(context, seekableExtractors()))
            // Com o foco de áudio, a música que estiver tocando no app pausa durante a prévia.
            .setAudioAttributes(AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MUSIC).build(), true)
            .build().apply { setMediaItem(MediaItem.fromUri(song.uri)); prepare() }
    }
    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) { playing = playWhenReady }
            override fun onPlayerError(error: PlaybackException) { player.pause(); currentSay("Não foi possível tocar esta música.") }
        }
        player.addListener(listener)
        onDispose { player.release() }
    }
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { player.pause() }
    LaunchedEffect(playing) {
        while (playing) {
            position = player.currentPosition
            if (position >= end || player.playbackState == Player.STATE_ENDED) player.pause()
            delay(40)
        }
    }
    fun listen(from: Long) {
        if (player.playbackState == Player.STATE_IDLE) player.prepare()
        player.seekTo(from)
        position = from
        player.play()
    }
    fun setStart(ms: Long) { start = ms.coerceIn(0, (end - SHORTEST).coerceAtLeast(0)) }
    fun setEnd(ms: Long) { end = ms.coerceIn((start + SHORTEST).coerceAtMost(total), total) }

    Column(Modifier.fillMaxSize()) {
        ScreenBar("Cortar música", onBack)
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp)) {
            Row(Modifier.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Artwork(song.artworkPath, song.albumKeyOrTitle(), Modifier.size(56.dp))
                Column(Modifier.padding(start = 14.dp)) {
                    Text(song.title, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleMedium)
                    Text(song.displayArtist, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            if (total < SHORTEST * 2) {
                Text("Esta música é curta demais para cortar.", Modifier.padding(vertical = 20.dp))
                return@Column
            }
            RangeSlider(
                start.toFloat()..end.toFloat(),
                { range -> if (range.start.toLong() != start) setStart(range.start.toLong()); if (range.endInclusive.toLong() != end) setEnd(range.endInclusive.toLong()) },
                Modifier.padding(top = 12.dp), valueRange = 0f..total.toFloat(),
            )
            Text(
                (if (playing) "Tocando ${exact(position)} · " else "") + "Trecho de ${exact(end - start)}", Modifier.fillMaxWidth().padding(vertical = 8.dp),
                textAlign = TextAlign.Center, style = MaterialTheme.typography.titleMedium,
            )
            Edge("Começo", start, playing, ::setStart) { setStart(player.currentPosition) }
            Edge("Fim", end, playing, ::setEnd) { setEnd(player.currentPosition) }
            Row(Modifier.padding(top = 14.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                if (playing) {
                    FilledTonalButton({ player.pause() }) { Icon(Icons.Rounded.Pause, null); Text("Parar", Modifier.padding(start = 6.dp)) }
                } else {
                    FilledTonalButton({ listen(start) }) { Icon(Icons.Rounded.PlayArrow, null); Text("Ouvir trecho", Modifier.padding(start = 6.dp)) }
                    OutlinedButton({ listen((end - 4_000).coerceAtLeast(start)) }) { Text("Ouvir o final") }
                }
            }
            HorizontalDivider(Modifier.padding(vertical = 22.dp), color = MaterialTheme.colorScheme.outlineVariant)

            val newEnd = if (end >= total) 0 else end
            Text("Tocar só este trecho", style = MaterialTheme.typography.titleMedium)
            Explain("O AdrielMusic passa a tocar a música assim. O arquivo não muda, e você pode desfazer quando quiser.")
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Button({ player.pause(); onTrim(start, newEnd); onBack() }, enabled = start != song.trimStartMs || newEnd != song.trimEndMs) { Text("Salvar corte") }
                if (song.isTrimmed) OutlinedButton({ player.pause(); onTrim(0, 0); onBack() }) { Text("Voltar à música inteira") }
            }
            if (Build.VERSION.SDK_INT >= 29) {
                Text("Toque de celular", Modifier.padding(top = 26.dp), style = MaterialTheme.typography.titleMedium)
                Explain("Cria um arquivo novo com o trecho na pasta de toques." + if (end - start > 40_000) " Toques costumam ter até 30 segundos; o seu trecho está maior." else "")
                Button({ player.pause(); onRingtone(start, end) { done = true } }, enabled = !creating) { Text(if (creating) "Criando…" else "Criar toque") }
            }
            Spacer(Modifier.height(28.dp))
        }
    }
    if (done) AlertDialog(
        { done = false }, title = { Text("Toque criado") },
        text = { Text("Agora escolha “${song.title} (toque)” nos ajustes de som do celular, em Toque do telefone.") },
        confirmButton = {
            TextButton({ done = false; runCatching { context.startActivity(Intent(Settings.ACTION_SOUND_SETTINGS)) }.onFailure { say("Abra os ajustes de som do celular.") } }) { Text("Abrir ajustes") }
        },
        dismissButton = { TextButton({ done = false }) { Text("Agora não") } },
    )
}

@Composable
private fun Explain(text: String) = Text(text, Modifier.padding(top = 4.dp, bottom = 10.dp), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)

@Composable
private fun Edge(label: String, value: Long, playing: Boolean, onChange: (Long) -> Unit, onHere: () -> Unit) = Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
    Text(label, Modifier.width(70.dp), style = MaterialTheme.typography.bodyLarge)
    IconButton({ onChange(value - 500) }) { Icon(Icons.Rounded.Remove, "$label meio segundo antes") }
    Text(exact(value), Modifier.width(72.dp), textAlign = TextAlign.Center, style = MaterialTheme.typography.titleMedium)
    IconButton({ onChange(value + 500) }) { Icon(Icons.Rounded.Add, "$label meio segundo depois") }
    Spacer(Modifier.weight(1f))
    if (playing) TextButton(onHere) { Text("Marcar aqui") }
}
