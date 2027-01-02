package com.adrielmusic.app.ui

import com.adrielmusic.app.drive.isAway
import androidx.compose.material.icons.rounded.Cloud
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.adrielmusic.app.data.Song
import java.io.File
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sin

/** O nome da marca, com "Music" no degradê do logotipo. */
@Composable
fun Wordmark(size: TextUnit, modifier: Modifier = Modifier, first: Color = MaterialTheme.colorScheme.onSurface, second: Brush = Brand.swoosh) {
    Text(
        buildAnnotatedString {
            withStyle(SpanStyle(color = first)) { append("Adriel") }
            withStyle(SpanStyle(brush = second)) { append("Music") }
        },
        modifier = modifier,
        fontFamily = Montserrat, fontWeight = FontWeight.ExtraBold, fontStyle = FontStyle.Italic,
        fontSize = size, letterSpacing = size * -0.03f, maxLines = 1,
    )
}

/** Barras segmentadas do logotipo. Movem-se só quando [active]; paradas, ficam baixas. */
@Composable
fun Equalizer(active: Boolean, modifier: Modifier = Modifier, bars: Int = 24, alpha: Float = 1f) {
    val level by animateFloatAsState(if (active) 1f else 0.18f, tween(500), label = "nível")
    var time by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(active) {
        if (!active) return@LaunchedEffect
        val origin = time
        val start = withFrameNanos { it }
        while (true) withFrameNanos { time = origin + (it - start) / 1e9f }
    }
    val colors = LocalPlayerColors.current
    Canvas(modifier) {
        val gap = 3.dp.toPx()
        val barWidth = (size.width - gap * (bars - 1)) / bars
        val segment = 4.dp.toPx()
        val rows = (size.height / (segment + gap)).toInt().coerceAtLeast(1)
        for (i in 0 until bars) {
            val wave = abs(sin(time * (2.1f + i % 5 * 0.55f) + i * 1.7f)) * 0.7f + abs(sin(time * 1.3f + i * 0.6f)) * 0.3f
            val lit = (wave * level * rows).roundToInt().coerceAtLeast(1)
            for (row in 0 until lit) {
                drawRoundRect(
                    color = lerp(colors[0], colors[1], row / rows.toFloat()).copy(alpha = alpha),
                    topLeft = Offset(i * (barWidth + gap), size.height - (row + 1) * (segment + gap)),
                    size = Size(barWidth, segment),
                    cornerRadius = CornerRadius(1.dp.toPx()),
                )
            }
        }
    }
}

/** Capa do álbum ou, sem capa, um degradê da marca que varia conforme o nome. */
@Composable
fun Artwork(
    path: String?, seed: String, modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(8.dp), icon: ImageVector = Icons.Rounded.MusicNote, iconSize: Dp = 24.dp,
) {
    Box(modifier.clip(shape), contentAlignment = Alignment.Center) {
        val t = (seed.hashCode() and 0xFF) / 255f
        Box(
            Modifier.fillMaxSize().background(
                Brush.linearGradient(listOf(lerp(Brand.Indigo, Brand.Violet, t), lerp(Color(0xFF2A0A5E), Color(0xFF8A1AA6), t))),
            ),
        )
        Icon(icon, null, Modifier.size(iconSize), tint = Color.White.copy(alpha = 0.85f))
        if (path != null) AsyncImage(File(path), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun SongRow(
    song: Song, isCurrent: Boolean, isPlaying: Boolean, onClick: () -> Unit, onMenu: () -> Unit,
    modifier: Modifier = Modifier, available: Boolean = true, handle: (@Composable () -> Unit)? = null,
) {
    Row(
        modifier.fillMaxWidth()
            .combinedClickable(onClick = onClick, onLongClickLabel = "Mais opções", onLongClick = onMenu)
            .padding(start = 20.dp, end = 4.dp, top = 7.dp, bottom = 7.dp).alpha(if (available) 1f else 0.5f),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(50.dp)) {
            Artwork(song.artworkPath, song.albumKeyOrTitle(), Modifier.fillMaxSize())
            if (isCurrent) {
                Box(
                    Modifier.fillMaxSize().clip(RoundedCornerShape(8.dp)).background(Color.Black.copy(alpha = 0.6f)),
                    contentAlignment = Alignment.Center,
                ) { Equalizer(isPlaying, Modifier.size(24.dp, 28.dp), bars = 3) }
            }
        }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(
                song.title, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleMedium,
                color = if (isCurrent) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (song.isFavorite) {
                    Icon(
                        Icons.Rounded.Favorite, "Favorita", Modifier.padding(end = 5.dp).size(13.dp),
                        tint = MaterialTheme.colorScheme.primary,
                    )
                }
                if (song.isAway) Icon(Icons.Rounded.Cloud, "No Google Drive", Modifier.padding(end = 5.dp).size(13.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(
                    if (available) song.displayArtist else "Arquivo não encontrado · ${song.displayArtist}", maxLines = 1, overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        if (handle == null) {
            Text(
                formatTime(song.playMs), Modifier.padding(start = 10.dp),
                style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        IconButton(onMenu) {
            Icon(Icons.Rounded.MoreVert, "Opções de ${song.title}", tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        handle?.invoke()
    }
}

fun Song.albumKeyOrTitle() = album.ifBlank { title }

@Composable
fun EmptyState(
    icon: ImageVector, title: String, text: String, modifier: Modifier = Modifier,
    actionLabel: String? = null, onAction: () -> Unit = {}, secondLabel: String? = null, onSecond: () -> Unit = {},
) {
    Column(
        modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 40.dp, vertical = 48.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
    ) {
        Box(
            Modifier.size(84.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primaryContainer),
            contentAlignment = Alignment.Center,
        ) { Icon(icon, null, Modifier.size(38.dp), tint = MaterialTheme.colorScheme.onPrimaryContainer) }
        Text(title, Modifier.padding(top = 22.dp), style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center)
        Text(
            text, Modifier.padding(top = 8.dp).widthIn(max = 320.dp), textAlign = TextAlign.Center,
            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (actionLabel != null) {
            Spacer(Modifier.height(22.dp))
            Button(onAction) { Text(actionLabel) }
            if (secondLabel != null) TextButton(onSecond, Modifier.padding(top = 4.dp)) { Text(secondLabel) }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ScreenBar(title: String, onBack: (() -> Unit)? = null, actions: @Composable RowScope.() -> Unit = {}) {
    TopAppBar(
        title = { Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.headlineSmall) },
        navigationIcon = {
            if (onBack != null) IconButton(onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Voltar") }
        },
        actions = actions,
        colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.Transparent, scrolledContainerColor = Color.Transparent),
    )
}
