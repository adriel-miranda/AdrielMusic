package com.adrielmusic.app.ui

import android.content.Context
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.keyframes
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.platform.LocalContext
import androidx.core.graphics.toColorInt
import org.json.JSONArray

private class Layer(val path: Path, val brush: Brush, val alpha: Float, val width: Float, val part: String)

/** Os desenhos foram feitos em um quadro deste tamanho. */
private const val FRAME = 240f
private const val EYES_Y = 134f
private var drawings: List<List<Layer>>? = null

private fun drawings(context: Context) = drawings ?: run {
    val stages = JSONArray(context.assets.open("personagem.json").bufferedReader().use { it.readText() })
    List(stages.length()) { i ->
        val layers = stages.getJSONObject(i).getJSONArray("layers")
        List(layers.length()) { layers.getJSONArray(it).let(::layer) }
    }.also { drawings = it }
}

private fun layer(data: JSONArray): Layer {
    val path = PathParser().parsePathString(data.getString(0)).toPath()
    val colors = data.getJSONArray(1).let { list -> List(list.length()) { Color(list.getString(it).toColorInt()) } }
    val box = path.getBounds()
    return Layer(path, if (colors.size == 1) SolidColor(colors[0]) else Brush.verticalGradient(colors, box.top, box.bottom), data.getDouble(2).toFloat(), data.getDouble(3).toFloat(), data.optString(4))
}

/** O quanto cada movimento andou. Só é lido ao desenhar, para não refazer a tela a cada quadro. */
private class Motion(val beat: State<Float>, val sway: State<Float>, val eyes: State<Float>)

/** Balança no ritmo, com os pés no chão, e pisca de vez em quando. */
@Composable
private fun rememberMotion(): Motion {
    val moves = rememberInfiniteTransition(label = "personagem")
    return Motion(
        moves.animateFloat(0f, 1f, infiniteRepeatable(tween(450, easing = FastOutSlowInEasing), RepeatMode.Reverse), label = "ritmo"),
        moves.animateFloat(-1f, 1f, infiniteRepeatable(tween(900, easing = FastOutSlowInEasing), RepeatMode.Reverse), label = "balanço"),
        moves.animateFloat(1f, 1f, infiniteRepeatable(keyframes { durationMillis = 3_600; 1f at 3_300; 0.08f at 3_400; 1f at 3_520 }), label = "olhos"),
    )
}

/**
 * O personagem no estágio [level]. Com [silhouette], só a sombra dele, para os que ainda não chegaram.
 * Com [animated], ele balança, pisca, e as notas e os brilhos em volta pulsam.
 */
@Composable
fun Avatar(level: Int, modifier: Modifier = Modifier, silhouette: Color? = null, animated: Boolean = false) {
    val motion = if (animated) rememberMotion() else null
    val context = LocalContext.current
    val layers = remember(level) { drawings(context)[level] }
    val moving = if (motion == null) Modifier else Modifier.graphicsLayer {
        transformOrigin = TransformOrigin(0.5f, 0.88f)
        rotationZ = 2.5f * motion.sway.value
        scaleX = 1f - 0.015f * motion.beat.value
        scaleY = 1f + 0.04f * motion.beat.value
    }
    Canvas(modifier.then(moving)) {
        scale(size.minDimension / FRAME, Offset.Zero) {
            for (it in layers) {
                val style = if (it.width > 0) Stroke(it.width, cap = StrokeCap.Round, join = StrokeJoin.Round) else Fill
                if (motion != null && it.part == "olho") scale(1f, motion.eyes.value, Offset(FRAME / 2, EYES_Y)) { drawPath(it.path, it.brush, it.alpha, style) }
                else if (motion != null && it.part == "brilho") drawPath(it.path, it.brush, it.alpha * (1f - 0.55f * motion.beat.value), style)
                else if (silhouette == null) drawPath(it.path, it.brush, it.alpha, style) else if (it.alpha == 1f) drawPath(it.path, silhouette, style = style)
            }
        }
    }
}
