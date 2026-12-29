package com.adrielmusic.app.ui.screens

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import android.app.Activity
import android.content.pm.ActivityInfo
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.semantics.Role
import androidx.lifecycle.repeatOnLifecycle
import com.adrielmusic.app.data.LyricLine
import com.adrielmusic.app.data.Song
import com.adrielmusic.app.playback.Karaoke
import com.adrielmusic.app.playback.PlayerConnection
import com.adrielmusic.app.playback.PlayerState
import com.adrielmusic.app.playback.VoiceMode
import com.adrielmusic.app.ui.act
import com.adrielmusic.app.ui.describe
import kotlinx.coroutines.delay

/** Letra em tela cheia com o celular deitado. Nas pausas, avisa quando a voz vai entrar. */
@Composable
fun KaraokeScreen(
    song: Song, lines: List<LyricLine>, current: Int, verses: Map<String, String>, offsetMs: Long, state: PlayerState, player: PlayerConnection,
    karaoke: Karaoke, say: (String) -> Unit, onClose: () -> Unit,
) {
    BackHandler(onBack = onClose)
    LocalActivity.current?.let { FullScreen(it) }
    // A voz muda só enquanto o karaokê está aberto.
    DisposableEffect(karaoke) { karaoke.open(); onDispose { karaoke.close() } }
    KeepScreenOn(true)
    val mode by karaoke.mode.collectAsStateWithLifecycle()
    var choosing by rememberSaveable { mutableStateOf(false) }
    val next = (current + 1 until lines.size).firstOrNull { lines[it].text.isNotEmpty() }
    val now = lines.getOrNull(current)?.text.orEmpty()
    val countdown = rememberCountdown(next?.takeIf { now.isEmpty() }?.let { lines[it].timeMs + offsetMs }, state, player)
    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        Glow(animated = false)
        BoxWithConstraints(Modifier.fillMaxSize().safeDrawingPadding().padding(horizontal = 24.dp, vertical = 8.dp)) {
            val big = (minOf(maxHeight.value / 8.2f, maxWidth.value / 13f)).coerceIn(26f, 72f)
            Column(Modifier.fillMaxSize()) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClose) { Icon(Icons.Rounded.Close, "Sair do karaokê") }
                    Text(
                        "${song.title} · ${song.displayArtist}", Modifier.weight(1f).padding(horizontal = 8.dp), maxLines = 1, overflow = TextOverflow.Ellipsis,
                        textAlign = TextAlign.Center, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    VoiceButton(mode) { choosing = !choosing }
                    IconButton({ player.seekTo(0) }) { Icon(Icons.Rounded.Replay, "Recomeçar") }
                    IconButton(player::togglePlay) { Icon(if (state.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, if (state.isPlaying) "Pausar" else "Tocar", Modifier.size(32.dp)) }
                }
                VoiceNotice(song, mode, karaoke, say)
                AnimatedContent(
                    current, Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center,
                    transitionSpec = { (fadeIn() + slideInVertically { it / 6 }) togetherWith fadeOut() }, label = "verso",
                ) { i ->
                    val text = lines.getOrNull(i)?.text.orEmpty()
                    Column(Modifier.fillMaxWidth(), Arrangement.Center, Alignment.CenterHorizontally) {
                        Text(
                            text.ifEmpty { if (countdown != null) "$countdown" else "♪" }, maxLines = 3, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center,
                            style = MaterialTheme.typography.headlineMedium.copy(fontSize = big.sp, lineHeight = (big * 1.15f).sp), color = MaterialTheme.colorScheme.primary,
                        )
                        verses[text]?.let {
                            Text(it, Modifier.padding(top = 6.dp), maxLines = 2, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center, style = MaterialTheme.typography.titleLarge)
                        }
                    }
                }
                Text(
                    next?.let { lines[it].text }.orEmpty(), Modifier.fillMaxWidth().padding(bottom = 10.dp), maxLines = 2, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center,
                    style = MaterialTheme.typography.headlineSmall.copy(fontSize = (big * 0.55f).sp, lineHeight = (big * 0.7f).sp), color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (choosing) VoicePanel(song, mode, karaoke, say) { choosing = false }
        }
    }
}

/** Mostra como a voz está e abre as opções dela. */
@Composable
private fun VoiceButton(mode: VoiceMode, onClick: () -> Unit) = TextButton(onClick) {
    Icon(if (mode == VoiceMode.OFF) Icons.Rounded.MicOff else Icons.Rounded.Mic, null, Modifier.padding(end = 6.dp).size(20.dp))
    Text(mode.label)
}

/** Fica na própria tela: uma janela de menu traria de volta as barras do Android. */
@Composable
private fun BoxScope.VoicePanel(song: Song, mode: VoiceMode, karaoke: Karaoke, say: (String) -> Unit, onDismiss: () -> Unit) {
    BackHandler(onBack = onDismiss)
    val ready by karaoke.ready.collectAsStateWithLifecycle()
    val work by karaoke.work.collectAsStateWithLifecycle()
    Box(Modifier.matchParentSize().clickable(remember { MutableInteractionSource() }, indication = null, onClickLabel = "Fechar opções da voz", onClick = onDismiss))
    Surface(Modifier.align(Alignment.TopEnd).padding(top = 48.dp).width(320.dp), RoundedCornerShape(16.dp), MaterialTheme.colorScheme.surfaceContainerHigh, shadowElevation = 8.dp) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(vertical = 6.dp)) {
            VoiceMode.entries.forEach {
                Row(
                    Modifier.fillMaxWidth().selectable(it == mode, role = Role.RadioButton) { karaoke.choose(it); onDismiss() }.padding(horizontal = 20.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(it.label, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
                    if (it == mode) Icon(Icons.Rounded.Check, null, tint = MaterialTheme.colorScheme.primary)
                }
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            val (title, detail) = remember(song, ready, work) { karaoke.describe(song) }
            Row(Modifier.fillMaxWidth().clickable { karaoke.act(song, say); onDismiss() }.padding(horizontal = 20.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.AutoAwesome, null, tint = MaterialTheme.colorScheme.primary)
                Column(Modifier.padding(start = 16.dp)) {
                    Text(title, style = MaterialTheme.typography.bodyLarge)
                    Text(detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

/** Andamento do preparo ou, em gravação mono, o motivo de a voz continuar. */
@Composable
private fun VoiceNotice(song: Song, mode: VoiceMode, karaoke: Karaoke, say: (String) -> Unit) {
    val ready by karaoke.ready.collectAsStateWithLifecycle()
    val mono by karaoke.voice.mono.collectAsStateWithLifecycle()
    val work by karaoke.work.collectAsStateWithLifecycle()
    val mine = work.firstOrNull { it.songId == song.id }
    val style = MaterialTheme.typography.bodyMedium
    when {
        mine != null -> Text(
            mine.progress?.let { "Preparando o karaokê: ${(it * 100).toInt()}%. Pode ir cantando." } ?: "Esta música está na fila de preparo.",
            Modifier.fillMaxWidth(), textAlign = TextAlign.Center, style = style, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        mono && mode != VoiceMode.NORMAL && remember(song, ready) { !karaoke.isReady(song) } -> TextButton({ karaoke.act(song, say) }, Modifier.fillMaxWidth()) {
            Text("Nesta gravação a voz não sai na hora. Toque para preparar com inteligência artificial.", textAlign = TextAlign.Center, style = style)
        }
    }
}

/** 3, 2, 1 antes de a voz entrar; nulo no resto do tempo. */
@Composable
private fun rememberCountdown(atMs: Long?, state: PlayerState, player: PlayerConnection): Int? {
    var left by remember(atMs) { mutableStateOf<Int?>(null) }
    val owner = LocalLifecycleOwner.current
    LaunchedEffect(atMs, state, owner) {
        if (atMs == null) return@LaunchedEffect
        owner.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                left = ((atMs - player.positionMs + 999) / 1000).toInt().takeIf { it in 1..3 }
                delay(100)
            }
        }
    }
    return left
}

@Composable
private fun FullScreen(activity: Activity) = DisposableEffect(activity) {
    val bars = WindowCompat.getInsetsController(activity.window, activity.window.decorView)
    bars.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
    bars.hide(WindowInsetsCompat.Type.systemBars())
    activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
    onDispose {
        bars.show(WindowInsetsCompat.Type.systemBars())
        // Se a tela for recriada, o karaokê continua deitado.
        if (!activity.isChangingConfigurations) activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
    }
}
