package com.adrielmusic.app.ui.screens

import com.adrielmusic.app.share.LyricsShare
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.ui.semantics.Role
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Button
import androidx.compose.material3.AssistChip
import androidx.compose.foundation.selection.toggleable
import androidx.activity.compose.BackHandler
import androidx.compose.material.icons.rounded.Translate
import androidx.compose.material3.IconToggleButton
import com.adrielmusic.app.online.LyricsTranslation
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.adrielmusic.app.data.LyricLine
import com.adrielmusic.app.data.OwnLyrics
import com.adrielmusic.app.data.Lyrics
import com.adrielmusic.app.data.Song
import com.adrielmusic.app.data.lineAt
import com.adrielmusic.app.playback.Karaoke
import com.adrielmusic.app.playback.PlayerConnection
import com.adrielmusic.app.playback.PlayerState
import com.adrielmusic.app.playback.TimingState
import com.adrielmusic.app.ui.megabytes
import kotlinx.coroutines.delay
import java.util.Locale

/** Verso cantado agora, ou -1 antes do primeiro. Só muda de valor quando o verso muda. */
@Composable
fun rememberCurrentLine(player: PlayerConnection, state: PlayerState, lines: List<LyricLine>, offsetMs: Long): Int {
    var line by remember(lines) { mutableIntStateOf(lines.lineAt(player.positionMs - offsetMs)) }
    val owner = LocalLifecycleOwner.current
    LaunchedEffect(lines, offsetMs, state, owner) {
        if (lines.isEmpty()) return@LaunchedEffect
        owner.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                line = lines.lineAt(player.positionMs - offsetMs)
                delay(if (state.isPlaying) 80 else 500)
            }
        }
    }
    return line
}

/** No player: o verso atual e, embaixo, a tradução dele ou o próximo verso. Um toque abre a letra inteira. */
@Composable
fun LyricsStrip(lines: List<LyricLine>, current: Int, verses: Map<String, String>, modifier: Modifier = Modifier, onOpen: () -> Unit) {
    Column(
        modifier.fillMaxWidth().height(56.dp).clip(RoundedCornerShape(12.dp)).clickable(onClickLabel = "Abrir letra", onClick = onOpen),
        verticalArrangement = Arrangement.Center,
    ) {
        AnimatedContent(current, transitionSpec = { fadeIn() togetherWith fadeOut() }, label = "verso") { i ->
            Column(Modifier.fillMaxWidth()) {
                Text(
                    lines.getOrNull(i)?.shown ?: NOTE, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    (if (verses.isEmpty()) lines.getOrNull(i + 1)?.shown else verses[lines.getOrNull(i)?.text]).orEmpty(), Modifier.padding(top = 2.dp), maxLines = 1, overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

private const val NOTE = "♪"
private val LyricLine.shown get() = text.ifEmpty { NOTE }

/** Letra da música que está tocando; acompanha o canto e a troca de música. */
@Composable
fun LyricsScreen(
    song: Song, result: Result<Lyrics?>?, lines: List<LyricLine>, current: Int, shift: Long, state: PlayerState, player: PlayerConnection,
    translate: Boolean, translation: LyricsTranslation?, onTranslate: (Boolean) -> Unit, onDownloadTranslator: () -> Unit,
    timing: TimingState?, onTiming: () -> Unit, onCancelTiming: () -> Unit,
    karaokeSound: Karaoke, say: (String) -> Unit, onOffset: (Long) -> Unit, onWrite: (String) -> Unit, onDelete: () -> Unit, onRetry: () -> Unit, onShare: (LyricsShare) -> Unit, onClose: () -> Unit, ai: String? = null,
) {
    var picking by rememberSaveable(song.id) { mutableStateOf(false) }
    var karaoke by rememberSaveable { mutableStateOf(false) }
    var onSite by rememberSaveable(song.id) { mutableStateOf(false) }
    /** O texto com que a edição começa. */
    var writing by rememberSaveable(song.id) { mutableStateOf<String?>(null) }
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(Modifier.safeDrawingPadding()) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClose) { Icon(Icons.Rounded.KeyboardArrowDown, "Fechar letra") }
                Column(Modifier.weight(1f).padding(horizontal = 6.dp)) {
                    Text(song.title, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleMedium)
                    Text(
                        song.displayArtist, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (result?.getOrNull() != null) IconToggleButton(translate, onTranslate) {
                    Icon(Icons.Rounded.Translate, if (translate) "Mostrar só a letra original" else "Traduzir para o português")
                }
            }
            val lyrics = result?.getOrNull()
            val verses = (translation as? LyricsTranslation.Ready)?.verses.orEmpty()
            writing?.let { start ->
                LyricsEditor(start, lyrics?.rule == Lyrics.OWN, Modifier.weight(1f), { writing = null }, { writing = null; onDelete() }) { writing = null; onWrite(it) }
                return@Column
            }
            if (onSite) {
                LyricsSite(song, Modifier.weight(1f), say, { onSite = false }) { onSite = false; writing = it }
                return@Column
            }
            val edit = { writing = lyrics?.let(OwnLyrics::editable) }
            if (lyrics != null && picking) {
                BackHandler { picking = false }
                // Sem os tempos, a letra simples também serve; as linhas em branco separam estrofes.
                val texts = remember(lines, lyrics.text) { lines.map { it.text }.ifEmpty { lyrics.text.lines().map(String::trim) }.filter { it.isNotEmpty() } }
                VersePicker(texts, lines.getOrNull(current)?.text, verses, Modifier.weight(1f), { picking = false }) { chosen ->
                    picking = false
                    onShare(LyricsShare(song.title, song.displayArtist, song.artworkPath, chosen.map { texts[it] }, chosen.map { verses[texts[it]].orEmpty() }))
                }
                return@Column
            }
            if (lyrics != null) Row(Modifier.padding(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (lines.isNotEmpty()) AssistChip({ karaoke = true }, { Text("Karaokê") }, leadingIcon = { Icon(Icons.Rounded.Mic, null, Modifier.size(18.dp)) })
                AssistChip({ picking = true }, { Text("Compartilhar trecho") }, leadingIcon = { Icon(Icons.Rounded.Share, null, Modifier.size(18.dp)) })
            }
            if (translate && lyrics != null) TranslationStatus(translation, onDownloadTranslator)
            when {
                lyrics != null && lines.isNotEmpty() -> {
                    KeepScreenOn(state.isPlaying)
                    SyncedLyrics(song.id, lines, current, verses, lyrics, edit, Modifier.weight(1f)) { player.seekTo((it.timeMs + shift).coerceAtLeast(0)) }
                    val first = lines.firstOrNull { it.text.isNotEmpty() }
                    SyncAdjust(lyrics.offsetMs, onOffset) { if (first != null) onOffset(player.positionMs + song.trimStartMs - first.timeMs) }
                }
                lyrics != null -> {
                    TimingStatus(timing, onTiming, onCancelTiming)
                    PlainLyrics(song.id, lyrics, verses, edit, Modifier.weight(1f))
                }
                else -> Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                    if (result == null) {
                        CircularProgressIndicator()
                    } else if (result.isSuccess) {
                        MissingLyrics(song, ai, { onSite = true }, { writing = it }, say)
                    } else {
                        Column(Modifier.padding(40.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(
                                "Não foi possível buscar a letra. Confira a internet.",
                                textAlign = TextAlign.Center, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            TextButton(onRetry) { Text("Tentar de novo") }
                        }
                    }
                }
            }
            SongProgress(song, state, player, controls = true, modifier = Modifier.align(Alignment.CenterHorizontally).widthIn(max = 520.dp).padding(start = 24.dp, end = 24.dp, bottom = 10.dp))
        }
    }
    if (karaoke && lines.isNotEmpty()) KaraokeScreen(song, lines, current, (translation as? LyricsTranslation.Ready)?.verses.orEmpty(), shift, state, player, karaokeSound, say) { karaoke = false }
}

/** Escolha dos versos que vão para o cartão, a partir do que está sendo cantado. */
@Composable
private fun VersePicker(texts: List<String>, current: String?, verses: Map<String, String>, modifier: Modifier, onCancel: () -> Unit, onDone: (List<Int>) -> Unit) {
    var chosen by rememberSaveable { mutableStateOf(emptyList<Int>()) }
    val list = rememberLazyListState((texts.indexOf(current) - 2).coerceAtLeast(0))
    Text(
        "Toque em até $MAX_VERSES versos.", Modifier.padding(horizontal = 24.dp, vertical = 8.dp),
        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    LazyColumn(modifier, list) {
        itemsIndexed(texts) { i, text ->
            val on = i in chosen
            Row(
                Modifier.fillMaxWidth().toggleable(on, enabled = on || chosen.size < MAX_VERSES, role = Role.Checkbox) { chosen = if (it) (chosen + i).sorted() else chosen - i }
                    .padding(horizontal = 20.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Checkbox(on, null, enabled = on || chosen.size < MAX_VERSES)
                Column(Modifier.padding(start = 14.dp)) {
                    Text(text, style = MaterialTheme.typography.titleMedium, color = if (on) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface)
                    verses[text]?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                }
            }
        }
    }
    Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
        TextButton(onCancel) { Text("Cancelar") }
        Button({ onDone(chosen) }, enabled = chosen.isNotEmpty()) { Text("Criar cartão") }
    }
}

private const val MAX_VERSES = 6

@Composable
internal fun KeepScreenOn(on: Boolean) {
    val view = LocalView.current
    DisposableEffect(on) {
        view.keepScreenOn = on
        onDispose { view.keepScreenOn = false }
    }
}

@Composable
private fun SyncedLyrics(songId: Long, lines: List<LyricLine>, current: Int, verses: Map<String, String>, lyrics: Lyrics, onEdit: () -> Unit, modifier: Modifier, onSeek: (LyricLine) -> Unit) = BoxWithConstraints(modifier) {
    val list = rememberLazyListState()
    val dragged by list.interactionSource.collectIsDraggedAsState()
    // Quem rola a letra com o dedo tem alguns segundos para ler antes de ela voltar ao verso atual.
    var reading by remember(songId) { mutableStateOf(false) }
    LaunchedEffect(dragged) {
        if (dragged) reading = true
        else if (reading) { delay(4_000); reading = false }
    }
    var placed by remember(lines) { mutableStateOf(false) }
    LaunchedEffect(lines, current, reading) {
        if (reading) return@LaunchedEffect
        val target = current.coerceAtLeast(0)
        if (placed) list.animateScrollToItem(target) else list.scrollToItem(target)
        placed = true
    }
    LazyColumn(state = list, contentPadding = PaddingValues(top = maxHeight * 0.34f, bottom = maxHeight * 0.55f)) {
        itemsIndexed(lines) { i, line ->
            val on = i == current
            val color by animateColorAsState(
                when {
                    on -> MaterialTheme.colorScheme.primary
                    else -> MaterialTheme.colorScheme.onSurface.copy(alpha = if (i < current) 0.35f else 0.6f)
                }, label = "cor do verso",
            )
            Column(
                Modifier.fillMaxWidth().semantics { selected = on }.clickable(onClickLabel = "Tocar deste verso") { onSeek(line) }.padding(horizontal = 24.dp, vertical = 9.dp),
            ) {
                Text(line.shown, style = MaterialTheme.typography.headlineSmall, color = color)
                verses[line.text]?.let { Text(it, Modifier.padding(top = 2.dp), style = MaterialTheme.typography.bodyLarge, color = color) }
            }
        }
        item { Credit(lyrics, onEdit, Modifier.padding(horizontal = 24.dp)) }
    }
}

@Composable
private fun SyncAdjust(offsetMs: Long, onOffset: (Long) -> Unit, onVoiceNow: () -> Unit) = Column {
    TextButton(onVoiceNow, Modifier.align(Alignment.CenterHorizontally)) { Text("A voz entrou agora: começar a letra aqui") }
    Row(
    Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically,
) {
    TextButton({ onOffset((offsetMs - 500).coerceAtLeast(-LIMIT)) }) { Text("Adiantar letra") }
    TextButton({ onOffset(0) }, enabled = offsetMs != 0L) {
        Text(if (offsetMs == 0L) "Em sincronia" else String.format(Locale("pt", "BR"), "%+.1f s", offsetMs / 1000f))
    }
    TextButton({ onOffset((offsetMs + 500).coerceAtMost(LIMIT)) }) { Text("Atrasar letra") }
    }
}

private const val LIMIT = 600_000L

@Composable
private fun PlainLyrics(songId: Long, lyrics: Lyrics, verses: Map<String, String>, onEdit: () -> Unit, modifier: Modifier) = SelectionContainer(modifier) {
    val text = lyrics.text
    val scroll = remember(songId) { androidx.compose.foundation.ScrollState(0) }
    Column(Modifier.fillMaxSize().verticalScroll(scroll).padding(horizontal = 24.dp, vertical = 12.dp)) {
        val style = MaterialTheme.typography.titleLarge.copy(lineHeight = MaterialTheme.typography.headlineMedium.lineHeight)
        if (verses.isEmpty()) Text(text, style = style)
        else text.lines().forEach { line ->
            Text(line, style = style)
            verses[line.trim()]?.let {
                Text(it, Modifier.padding(bottom = 10.dp), style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.primary)
            }
        }
        Credit(lyrics, onEdit)
    }
}

@Composable
private fun Credit(lyrics: Lyrics, onEdit: () -> Unit, modifier: Modifier = Modifier) = Column(modifier.padding(top = 28.dp, bottom = 20.dp)) {
    val ai = lyrics.rule == Lyrics.AI
    val from = if (ai) "Letra escrita pela IA do celular, que ouviu a música. Pode ter palavras erradas. Se a letra certa aparecer na internet, ela entra no lugar desta." else if (lyrics.rule == Lyrics.OWN) "Letra colocada por você" else "Letra do LRCLIB"
    Text(
        if (!ai && lyrics.synced.orEmpty().startsWith(Lyrics.HEARD)) "$from. O tempo dos versos foi encontrado pelo celular, ouvindo a música, e pode ter pequenos erros." else from,
        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    TextButton(onEdit, contentPadding = PaddingValues(0.dp)) { Text("Corrigir ou trocar a letra") }
}

/** O que falta para uma letra sem tempos acompanhar o canto. */
@Composable
private fun TimingStatus(state: TimingState?, onStart: () -> Unit, onCancel: () -> Unit) {
    val text = when (state) {
        null, TimingState.Done -> return
        is TimingState.NeedsDownload -> "Esta letra veio sem o tempo dos versos. O celular pode ouvir a música e encontrar cada um. Baixe uma vez (${megabytes(state.bytes)}); depois funciona sem internet."
        is TimingState.Downloading -> "Baixando… ${(state.progress * 100).toInt()}%"
        TimingState.Waiting -> "Esta letra vai acompanhar o canto assim que a música anterior terminar de ser ouvida."
        is TimingState.Listening -> "Ouvindo a música para a letra acompanhar o canto… ${(state.progress * 100).toInt()}%"
        TimingState.NotHeard -> "Não consegui entender bem o canto desta música, então a letra fica sem acompanhar."
        TimingState.UnknownLanguage -> "Esta letra veio sem o tempo dos versos, e não sei ouvir este idioma. Se você achar a letra com os tempos (LRC), pode colar em “Corrigir ou trocar a letra”."
        TimingState.DownloadFailed -> "Não foi possível baixar. Confira a internet e o espaço livre."
        TimingState.Failed -> "Não foi possível ouvir esta música."
        TimingState.Cancelled -> "Esta letra está sem o tempo dos versos."
    }
    Row(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(text, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        when (state) {
            is TimingState.NeedsDownload -> TextButton(onStart) { Text("Baixar") }
            is TimingState.Downloading, TimingState.Waiting, is TimingState.Listening -> TextButton(onCancel) { Text("Cancelar") }
            TimingState.DownloadFailed, TimingState.Failed -> TextButton(onStart) { Text("Tentar de novo") }
            TimingState.Cancelled -> TextButton(onStart) { Text("Acompanhar") }
            else -> {}
        }
    }
}

/** O que falta para a tradução aparecer; nada quando ela já está na tela. */
@Composable
private fun TranslationStatus(translation: LyricsTranslation?, onDownload: () -> Unit) {
    val text = when (translation) {
        is LyricsTranslation.Ready -> return
        null -> "Traduzindo a letra…"
        is LyricsTranslation.Working -> if (translation.downloading) "Baixando o tradutor e traduzindo. Você pode continuar ouvindo." else "Traduzindo a letra…"
        is LyricsTranslation.NeedsDownload -> "Para traduzir do ${translation.language}, baixe o tradutor (cerca de 30 MB por idioma). Depois funciona sem internet."
        LyricsTranslation.AlreadyPortuguese -> "Esta letra já está em português."
        LyricsTranslation.UnknownLanguage -> "Não reconheci o idioma desta letra."
        LyricsTranslation.Failed -> "Não foi possível traduzir. Confira a internet e o espaço livre."
    }
    Row(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(text, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        when (translation) {
            null, is LyricsTranslation.Working -> CircularProgressIndicator(Modifier.padding(start = 12.dp).size(22.dp), strokeWidth = 2.dp)
            is LyricsTranslation.NeedsDownload -> TextButton(onDownload) { Text("Baixar") }
            LyricsTranslation.Failed -> TextButton(onDownload) { Text("Tentar de novo") }
            else -> {}
        }
    }
}
