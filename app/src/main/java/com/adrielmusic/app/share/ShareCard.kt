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
import androidx.core.graphics.ColorUtils
import com.adrielmusic.app.R
import com.adrielmusic.app.ui.mainColors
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

enum class CardStyle(val label: String) {
    PHOTO("Foto do artista em movimento"), MOVING("Capa em movimento"), SOLID("Cor lisa"), GRADIENT("Degradê"), PAPER("Cartão de papel"), OWN("Sua foto ou vídeo"),
    COVER("Cores da capa"), PURPLE("Roxo"), DARK("Escuro");

    val moves get() = this == PHOTO || this == MOVING
}

/** As partes do cartão: em um vídeo, o que fica na frente é desenhado sobre o fundo que se mexe. */
enum class CardPart { ALL, BACK, FRONT }

/** A imagem atrás do cartão e, quando a licença pede, o autor dela. */
class Backdrop(val picture: Bitmap, val credit: String = "")

const val CARD_WIDTH = 1080
const val CARD_HEIGHT = 1920
private const val LYRICS_HEIGHT = 980.0

/**
 * Desenha o cartão no formato dos Stories. O conteúdo fica na faixa central, longe dos botões do
 * Instagram e dentro do recorte do feed.
 */
/** [alternate]: artistas em vez de músicas, ou a letra com a tradução. */
fun drawCard(context: Context, content: ShareContent, style: CardStyle, alternate: Boolean, backdrop: Backdrop? = null, part: CardPart = CardPart.ALL): Bitmap {
    val bitmap = Bitmap.createBitmap(CARD_WIDTH, CARD_HEIGHT, Bitmap.Config.ARGB_8888)
    CardPainter(context, Canvas(bitmap)).draw(content, style, alternate, backdrop, part)
    return bitmap
}

/** A cor mais presente na capa, escura o bastante para o texto branco. Sem capa, o roxo da marca. */
fun cardColor(artworkPath: String?): Int {
    val art = artworkPath?.let { loadArtwork(it, 48) } ?: return 0xFF5A1BC9.toInt()
    val small = Bitmap.createScaledBitmap(art, 48, 48, true)
    val main = mainColors(IntArray(48 * 48).also { small.getPixels(it, 0, 48, 0, 0, 48, 48) }).first()
    val hsl = FloatArray(3)
    ColorUtils.colorToHSL(main, hsl)
    hsl[2] = hsl[2].coerceIn(0.18f, 0.36f)
    while (ColorUtils.calculateContrast(Color.WHITE, ColorUtils.HSLToColor(hsl)) < 4.5 && hsl[2] > 0.1f) hsl[2] -= 0.02f
    return ColorUtils.HSLToColor(hsl)
}

/** A capa usada no fundo e nas cores. */
fun ShareContent.artwork(alternate: Boolean): String? = when (this) {
    is SongShare -> artworkPath
    is LyricsShare -> artworkPath
    is TopShare -> (if (alternate) artists else songs).firstOrNull()?.artworkPath
}

private class CardPainter(context: Context, private val canvas: Canvas) {
    private val semiBold = ResourcesCompat.getFont(context, R.font.montserrat_600) ?: Typeface.DEFAULT
    private val bold = ResourcesCompat.getFont(context, R.font.montserrat_700) ?: Typeface.DEFAULT_BOLD
    private val logo = ResourcesCompat.getFont(context, R.font.montserrat_800_italic) ?: Typeface.DEFAULT_BOLD
    private val smooth = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val soft = Color.argb(215, 255, 255, 255)

    fun draw(content: ShareContent, style: CardStyle, alternate: Boolean, backdrop: Backdrop?, part: CardPart) {
        val rows = (content as? TopShare)?.let { if (alternate) it.artists else it.songs }.orEmpty().take(5)
        val overPicture = style.moves || style == CardStyle.OWN
        if (part != CardPart.FRONT) {
            if (overPicture && backdrop != null) fill(backdrop.picture) else background(style, content.artwork(alternate))
        }
        if (part == CardPart.BACK) return
        // Sobre uma foto, as letras precisam de um fundo mais escuro. A música tem o próprio quadro.
        if (overPicture) canvas.drawColor(if (content is SongShare) Color.argb(50, 0, 0, 0) else Color.argb(150, 7, 3, 15))
        if (style == CardStyle.PHOTO && !backdrop?.credit.isNullOrEmpty()) text("Foto: ${backdrop!!.credit}", 1690f, 22f, semiBold, Color.argb(190, 255, 255, 255), 2)
        when (content) {
            is SongShare -> if (style < CardStyle.COVER) return framed(content, style) else song(content)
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
            style == CardStyle.SOLID -> canvas.drawColor(cardColor(artwork))
            style == CardStyle.GRADIENT || style == CardStyle.PAPER -> {
                smooth.shader = LinearGradient(0f, 0f, 0f, CARD_HEIGHT.toFloat(), cardColor(artwork), 0xFF0A070C.toInt(), Shader.TileMode.CLAMP)
                canvas.drawPaint(smooth)
                smooth.shader = null
            }
            style == CardStyle.DARK -> gradient(0xFF1B0A38.toInt(), 0xFF07030F.toInt(), 0xFF07030F.toInt())
            else -> gradient(0xFF4B1BFF.toInt(), 0xFF7A1CFF.toInt(), 0xFF2A0A5E.toInt())
        }
    }

    /** Cobre a tela inteira, sem deformar. */
    private fun fill(picture: Bitmap) {
        val scale = max(CARD_WIDTH / picture.width.toFloat(), CARD_HEIGHT / picture.height.toFloat())
        val w = picture.width * scale
        val h = picture.height * scale
        val area = RectF((CARD_WIDTH - w) / 2, (CARD_HEIGHT - h) / 2, (CARD_WIDTH + w) / 2, (CARD_HEIGHT + h) / 2)
        canvas.drawBitmap(picture, null, area, smooth)
    }

    /** A música em um quadro escuro sobre o fundo ou em um cartão de papel inclinado. */
    private fun framed(s: SongShare, style: CardStyle) {
        val paper = style == CardStyle.PAPER
        val ink = if (paper) 0xFF17131A.toInt() else Color.WHITE
        val inkSoft = if (paper) 0xFF5F5863.toInt() else soft
        val title = layout(s.title, 54f, bold, ink, 2, 780)
        val name = layout(s.artist, 40f, semiBold, inkSoft, 1, 780)
        val height = 60f + 780f + 40f + title.height + 10f + name.height + 40f + 60f + 50f
        val area = RectF(90f, (CARD_HEIGHT - height) / 2 - 40f, 990f, (CARD_HEIGHT + height) / 2 - 40f)
        canvas.save()
        if (paper) canvas.rotate(-5f, area.centerX(), area.centerY())
        val back = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = if (paper) 0xFFF7F3E9.toInt() else Color.argb(150, 12, 8, 14) }
        if (paper) {
            back.color = Color.argb(70, 0, 0, 0)
            canvas.drawRoundRect(RectF(area).apply { offset(10f, 18f) }, 36f, 36f, back)
            back.color = 0xFFF7F3E9.toInt()
        }
        canvas.drawRoundRect(area, 36f, 36f, back)
        cover(s.artworkPath, RectF(150f, area.top + 60f, 930f, area.top + 840f), 16f)
        var y = area.top + 880f
        for (line in listOf(title, name)) {
            canvas.save()
            canvas.translate(150f, y)
            line.draw(canvas)
            canvas.restore()
            y += line.height + 10f
        }
        val paint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { typeface = logo; textSize = 44f; color = ink }
        canvas.drawText("AdrielMusic", 150f, y + 74f, paint)
        canvas.restore()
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
