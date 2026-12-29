package com.adrielmusic.app.share

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.text.TextUtils
import androidx.core.content.res.ResourcesCompat
import com.adrielmusic.app.R
import kotlin.math.max

data class CardRow(val title: String, val detail: String, val artworkPath: String?)

/** O que vai no cartão. */
sealed interface ShareContent {
    val caption: String
}

data class SongShare(val title: String, val artist: String, val artworkPath: String?) : ShareContent {
    override val caption get() = "Estou ouvindo “$title”, de $artist, no AdrielMusic."
}

data class TopShare(val period: String, val minutes: String, val songs: List<CardRow>, val artists: List<CardRow>) : ShareContent {
    override val caption get() = "Minhas mais ouvidas de $period no AdrielMusic."
}

/** Trecho da letra; [translations] tem um item por verso, vazio quando não há tradução. */
data class LyricsShare(val title: String, val artist: String, val artworkPath: String?, val verses: List<String>, val translations: List<String>) : ShareContent {
    override val caption get() = "“$title”, de $artist. Ouvindo no AdrielMusic."
    val hasTranslation get() = translations.any { it.isNotBlank() }
}

enum class CardStyle(val label: String) { PURPLE("Roxo"), COVER("Cores da capa"), DARK("Escuro") }

const val CARD_WIDTH = 1080
const val CARD_HEIGHT = 1920
private const val LYRICS_HEIGHT = 980.0

/**
 * Desenha o cartão no formato dos Stories. O conteúdo fica na faixa central, longe dos botões do
 * Instagram e dentro do recorte do feed.
 */
/** [alternate]: artistas em vez de músicas, ou a letra com a tradução. */
fun drawCard(context: Context, content: ShareContent, style: CardStyle, alternate: Boolean): Bitmap {
    val bitmap = Bitmap.createBitmap(CARD_WIDTH, CARD_HEIGHT, Bitmap.Config.ARGB_8888)
    CardPainter(context, Canvas(bitmap)).draw(content, style, alternate)
    return bitmap
}

private class CardPainter(context: Context, private val canvas: Canvas) {
    private val semiBold = ResourcesCompat.getFont(context, R.font.montserrat_600) ?: Typeface.DEFAULT
    private val bold = ResourcesCompat.getFont(context, R.font.montserrat_700) ?: Typeface.DEFAULT_BOLD
    private val logo = ResourcesCompat.getFont(context, R.font.montserrat_800_italic) ?: Typeface.DEFAULT_BOLD
    private val smooth = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val soft = Color.argb(215, 255, 255, 255)

    fun draw(content: ShareContent, style: CardStyle, alternate: Boolean) {
        val rows = (content as? TopShare)?.let { if (alternate) it.artists else it.songs }.orEmpty().take(5)
        background(style, (content as? SongShare)?.artworkPath ?: (content as? LyricsShare)?.artworkPath ?: rows.firstOrNull()?.artworkPath)
        when (content) {
            is SongShare -> song(content)
            is TopShare -> top(content, rows, alternate)
            is LyricsShare -> lyrics(content, alternate)
        }
        wordmark()
    }

    private fun background(style: CardStyle, artwork: String?) {
        fun gradient(vararg colors: Int) {
            smooth.shader = LinearGradient(0f, 0f, CARD_WIDTH * 0.6f, CARD_HEIGHT.toFloat(), colors, null, Shader.TileMode.CLAMP)
            canvas.drawPaint(smooth)
            smooth.shader = null
        }
        val cover = if (style == CardStyle.COVER) load(artwork, 64) else null
        when {
            cover != null -> {
                // Reduzir a capa a poucos pontos e ampliar deixa só as cores, sem desenho.
                val colors = Bitmap.createScaledBitmap(cover, 5, 8, true)
                canvas.drawBitmap(Bitmap.createScaledBitmap(colors, 135, 240, true), null, Rect(0, 0, CARD_WIDTH, CARD_HEIGHT), smooth)
                canvas.drawColor(Color.argb(120, 7, 3, 15))
            }
            style == CardStyle.DARK -> gradient(0xFF1B0A38.toInt(), 0xFF07030F.toInt(), 0xFF07030F.toInt())
            else -> gradient(0xFF4B1BFF.toInt(), 0xFF7A1CFF.toInt(), 0xFF2A0A5E.toInt())
        }
    }

    private fun song(s: SongShare) {
        text("OUVINDO AGORA", 330f, 34f, semiBold, soft, 1)
        cover(s.artworkPath, RectF(170f, 410f, 910f, 1150f), 44f)
        val end = text(s.title, 1200f, 66f, bold, Color.WHITE, 2)
        text(s.artist, end + 14f, 42f, semiBold, soft, 1)
    }

    private fun lyrics(s: LyricsShare, translated: Boolean) {
        cover(s.artworkPath, RectF(90f, 290f, 230f, 430f), 20f)
        text(s.title, 308f, 44f, bold, Color.WHITE, 1, left = 262f, width = 728, center = false)
        text(s.artist, 368f, 34f, semiBold, soft, 1, left = 262f, width = 728, center = false)
        val second = if (translated) s.translations else s.verses.map { "" }
        // A maior letra em que o trecho inteiro cabe no cartão.
        var size = 70f
        fun gap() = size * 0.45f
        fun small() = size * 0.62f
        fun height() = s.verses.indices.sumOf { i ->
            (layout(s.verses[i], size, bold, Color.WHITE).height + gap() + if (second[i].isBlank()) 0f else layout(second[i], small(), semiBold, soft).height + 6f).toDouble()
        }
        while (size > 24f && height() > LYRICS_HEIGHT) size -= 2f
        var y = 480f + ((LYRICS_HEIGHT - height()) / 2).toFloat().coerceAtLeast(0f)
        s.verses.forEachIndexed { i, verse ->
            y = text(verse, y, size, bold, Color.WHITE, 9, center = false)
            if (second[i].isNotBlank()) y = text(second[i], y + 6f, small(), semiBold, soft, 9, center = false)
            y += gap()
        }
    }

    private fun top(t: TopShare, rows: List<CardRow>, artists: Boolean) {
        var y = text(if (artists) "Meus artistas mais ouvidos" else "Minhas mais ouvidas", 300f, 62f, bold, Color.WHITE, 2)
        y = text("${t.period} · ${t.minutes}", y + 8f, 38f, semiBold, soft, 1) + 44f
        rows.forEachIndexed { i, row ->
            text("${i + 1}", y + 32f, 58f, bold, Color.WHITE, 1, left = 90f, width = 80, center = false)
            cover(row.artworkPath, RectF(180f, y, 320f, y + 140f), if (artists) 70f else 20f)
            text(row.title, y + 18f, 42f, bold, Color.WHITE, 1, left = 356f, width = 640, center = false)
            text(row.detail, y + 76f, 32f, semiBold, soft, 1, left = 356f, width = 640, center = false)
            y += 176f
        }
    }

    private fun wordmark() {
        val paint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { typeface = logo; textSize = 58f; color = Color.WHITE }
        val text = "AdrielMusic"
        canvas.drawText(text, (CARD_WIDTH - paint.measureText(text)) / 2, 1570f, paint)
        text("Suas músicas, sempre com você!", 1588f, 28f, semiBold, soft, 1)
    }

    /** Escreve e devolve onde o texto terminou. */
    private fun text(
        value: String, y: Float, size: Float, font: Typeface, color: Int, lines: Int, left: Float = 90f, width: Int = 900, center: Boolean = true,
    ): Float {
        val layout = layout(value, size, font, color, lines, width, center)
        canvas.save()
        canvas.translate(left, y)
        layout.draw(canvas)
        canvas.restore()
        return y + layout.height
    }

    private fun layout(value: String, size: Float, font: Typeface, color: Int, lines: Int = 9, width: Int = 900, center: Boolean = false): StaticLayout {
        val paint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { typeface = font; textSize = size; this.color = color }
        return StaticLayout.Builder.obtain(value, 0, value.length, paint, width).setMaxLines(lines).setEllipsize(TextUtils.TruncateAt.END)
            .setAlignment(if (center) Layout.Alignment.ALIGN_CENTER else Layout.Alignment.ALIGN_NORMAL).setIncludePad(false).build()
    }

    private fun cover(path: String?, area: RectF, radius: Float) {
        canvas.save()
        canvas.clipPath(Path().apply { addRoundRect(area, radius, radius, Path.Direction.CW) })
        val art = load(path, area.width().toInt())
        if (art != null) {
            val side = minOf(art.width, art.height)
            val x = (art.width - side) / 2
            val y = (art.height - side) / 2
            canvas.drawBitmap(art, Rect(x, y, x + side, y + side), area, smooth)
        } else {
            smooth.shader = LinearGradient(area.left, area.top, area.right, area.bottom, 0xFFA24BFF.toInt(), 0xFFE02BFF.toInt(), Shader.TileMode.CLAMP)
            canvas.drawRect(area, smooth)
            smooth.shader = null
            val paint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textSize = area.height() * 0.5f; color = Color.WHITE; textAlign = Paint.Align.CENTER }
            canvas.drawText("♪", area.centerX(), area.centerY() + area.height() * 0.17f, paint)
        }
        canvas.restore()
    }

    private fun load(path: String?, size: Int): Bitmap? = path?.let { loadArtwork(it, size) }
}

/** Abre a capa já perto do tamanho pedido, para não gastar memória. */
fun loadArtwork(path: String, size: Int): Bitmap? {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeFile(path, bounds)
    val options = BitmapFactory.Options().apply {
        inSampleSize = 1
        while (max(bounds.outWidth, bounds.outHeight) / (inSampleSize * 2) >= size) inSampleSize *= 2
    }
    return BitmapFactory.decodeFile(path, options)
}
