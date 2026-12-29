package com.adrielmusic.app.ui

import android.graphics.Bitmap
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.core.graphics.ColorUtils
import com.adrielmusic.app.share.loadArtwork
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.abs
import kotlin.math.roundToInt

/** Três cores usadas nas luzes, nas barras e no botão do player. Sem capa, são as da marca. */
val LocalPlayerColors = compositionLocalOf { brandColors }
private val brandColors = listOf(Brand.Violet, Brand.Magenta, Brand.Violet)

/**
 * As cores principais de uma imagem, da mais presente à menos. Capas em preto e branco dão tons de cinza.
 * [pixels] em ARGB.
 */
fun mainColors(pixels: IntArray): List<Int> {
    class Bin { var weight = 0f; var r = 0f; var g = 0f; var b = 0f }
    val bins = Array(24) { Bin() }
    val hsv = FloatArray(3)
    var colored = 0
    var light = 0f
    pixels.forEach { p ->
        android.graphics.Color.colorToHSV(p, hsv)
        light += hsv[2]
        if (hsv[1] < 0.25f || hsv[2] < 0.2f) return@forEach
        colored++
        val w = hsv[1] * hsv[2]
        bins[(hsv[0] / 15f).toInt().coerceIn(0, 23)].apply {
            weight += w
            r += w * android.graphics.Color.red(p); g += w * android.graphics.Color.green(p); b += w * android.graphics.Color.blue(p)
        }
    }
    if (colored < pixels.size * 0.03f) {
        val base = (light / pixels.size.coerceAtLeast(1)).coerceIn(0.35f, 0.75f)
        return listOf(base, (base + 0.2f).coerceAtMost(0.9f), base - 0.15f).map { android.graphics.Color.HSVToColor(floatArrayOf(0f, 0f, it)) }
    }
    val total = bins.sumOf { it.weight.toDouble() }
    val chosen = mutableListOf<Int>()
    bins.indices.sortedByDescending { bins[it].weight }.forEach { i ->
        val far = chosen.all { j -> abs(i - j).let { minOf(it, 24 - it) } >= 3 }
        if (chosen.size < 3 && far && bins[i].weight >= total * 0.06) chosen += i
    }
    return chosen.map { i -> bins[i].let { android.graphics.Color.rgb((it.r / it.weight).roundToInt(), (it.g / it.weight).roundToInt(), (it.b / it.weight).roundToInt()) } }
}

private fun Color.withLightness(change: (Float) -> Float): Color {
    val hsl = FloatArray(3)
    ColorUtils.colorToHSL(toArgb(), hsl)
    hsl[2] = change(hsl[2]).coerceIn(0f, 1f)
    return Color(ColorUtils.HSLToColor(hsl))
}

/** Completa três cores: uma capa de um tom só usa variações dele. */
private fun three(colors: List<Int>): List<Color> {
    val c = colors.map { Color(it).withLightness { l -> l.coerceIn(0.38f, 0.62f) } }
    return listOf(c[0], c.getOrNull(1) ?: c[0].withLightness { it + 0.14f }, c.getOrNull(2) ?: c[0].withLightness { it - 0.1f })
}

private val known = ConcurrentHashMap<String, List<Color>>()

private fun read(path: String): List<Color> = known.getOrPut(path) {
    val art = loadArtwork(path, 48) ?: return brandColors
    val small = Bitmap.createScaledBitmap(art, 48, 48, true)
    three(mainColors(IntArray(48 * 48).also { small.getPixels(it, 0, 48, 0, 0, 48, 48) }))
}

/** Branco ou preto, o que for mais legível sobre todas as [colors]. */
fun readableOn(colors: List<Color>): Color {
    fun worst(text: Color) = colors.minOf { ColorUtils.calculateContrast(text.toArgb(), it.toArgb()) }
    return if (worst(Color.White) >= 3 || worst(Color.White) >= worst(Color.Black)) Color.White else Color.Black
}

private fun ColorScheme.from(colors: List<Color>): ColorScheme {
    val dark = background.luminance() < 0.5f
    val main = colors[0]
    // O fundo preto puro, para quem escolheu esse tema, continua preto.
    val back = if (background == Color.Black) background else if (dark) lerp(Color(0xFF060606), main, 0.10f) else lerp(Color.White, main, 0.06f)
    var strong = main
    repeat(20) {
        if (ColorUtils.calculateContrast(strong.toArgb(), back.toArgb()) < 5.5) strong = strong.withLightness { if (dark) it + 0.04f else it - 0.04f }
    }
    val text = if (dark) Color(0xFFF7F5F8) else Color(0xFF161318)
    fun layer(amount: Float) = lerp(back, lerp(main, if (dark) Color.White else Color.Black, 0.2f), amount)
    return copy(
        primary = strong, onPrimary = readableOn(listOf(strong)), secondary = strong, onSecondary = readableOn(listOf(strong)),
        primaryContainer = layer(0.25f), onPrimaryContainer = text, secondaryContainer = layer(0.25f), onSecondaryContainer = text,
        background = back, onBackground = text, surface = back, onSurface = text,
        surfaceVariant = layer(0.14f), onSurfaceVariant = if (dark) Color(0xFFCFC9D2) else Color(0xFF524D55),
        surfaceContainerLow = layer(0.04f), surfaceContainer = layer(0.07f), surfaceContainerHigh = layer(0.10f), surfaceContainerHighest = layer(0.14f),
        outline = layer(0.4f), outlineVariant = layer(0.2f),
    )
}

/** Veste a área de reprodução (player, letra e fila) com as cores da capa. O resto do app não muda. */
@Composable
fun PlayerTheme(artworkPath: String?, content: @Composable () -> Unit) {
    var colors by remember { mutableStateOf(if (artworkPath == null) brandColors else known[artworkPath] ?: brandColors) }
    LaunchedEffect(artworkPath) { colors = if (artworkPath == null) brandColors else withContext(Dispatchers.Default) { read(artworkPath) } }
    val app = MaterialTheme.colorScheme
    val smooth = tween<Color>(700)
    val a by animateColorAsState(colors[0], smooth, label = "cor 1")
    val b by animateColorAsState(colors[1], smooth, label = "cor 2")
    val c by animateColorAsState(colors[2], smooth, label = "cor 3")
    val now = listOf(a, b, c)
    val scheme = remember(app, now, colors) { if (colors === brandColors) app else app.from(now) }
    CompositionLocalProvider(LocalPlayerColors provides now) { MaterialTheme(scheme, content = content) }
}
