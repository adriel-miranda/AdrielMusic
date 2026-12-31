package com.adrielmusic.app

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isSelected
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.core.graphics.ColorUtils
import androidx.test.core.app.ApplicationProvider
import com.adrielmusic.app.data.Accent
import com.adrielmusic.app.data.ThemeMode
import com.adrielmusic.app.online.ArtistPhoto
import com.adrielmusic.app.share.Backdrop
import com.adrielmusic.app.share.CARD_HEIGHT
import com.adrielmusic.app.share.CARD_WIDTH
import com.adrielmusic.app.share.CardPart
import com.adrielmusic.app.share.CardStyle
import com.adrielmusic.app.share.LyricsShare
import com.adrielmusic.app.share.ShareContent
import com.adrielmusic.app.share.SongShare
import com.adrielmusic.app.share.cardColor
import com.adrielmusic.app.share.drawCard
import com.adrielmusic.app.share.drift
import com.adrielmusic.app.ui.AdrielMusicTheme
import com.adrielmusic.app.ui.ShareSheet
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import kotlin.math.abs

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w360dp-h780dp-xhdpi")
class ShareBackdropTest {
    @get:Rule val rule = createComposeRule()
    private val app = ApplicationProvider.getApplicationContext<AdrielMusicApp>()

    private fun picture(name: String, vararg colors: Int) = File(app.cacheDir, "$name.png").also { file ->
        val b = Bitmap.createBitmap(400, 400, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(b)
        colors.forEachIndexed { i, c -> canvas.save(); canvas.clipRect(i * 400 / colors.size, 0, 400, 400); canvas.drawColor(c); canvas.restore() }
        file.outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }
    private val cover = picture("capa", 0xFFC01020.toInt(), 0xFF200408.toInt(), 0xFFE04050.toInt())
    private val photo = picture("banda", 0xFF2060A0.toInt(), 0xFFE0C080.toInt())
    private val song = SongShare("Rudo Surebrec: DO PARAÍSO AO INFERNO", "7 Minutoz", cover.path)

    private fun keep(name: String, card: Bitmap) { System.getenv("CARTOES")?.let { dir -> File(dir, "$name.png").outputStream().use { card.compress(Bitmap.CompressFormat.PNG, 100, it) } } }

    @Test fun `o fundo que se mexe sempre cobre a tela e termina onde comecou`() {
        val steps = (0..200).map { drift(it / 200f) }
        steps.forEach { assertTrue(abs(it.x) <= it.scale - 1 && abs(it.y) <= it.scale - 1) }
        assertEquals(steps.first().x, steps.last().x, 1e-4f)
        assertEquals(steps.first().scale, steps.last().scale, 1e-4f)
        assertTrue(steps.maxOf { it.x } - steps.minOf { it.x } > 0.15f)
    }

    @Test fun `a frente e transparente em volta do quadro e o credito da foto aparece`() {
        val back = Backdrop(android.graphics.BitmapFactory.decodeFile(photo.path), "Fulana de Tal, CC BY-SA 4.0")
        val front = drawCard(app, song, CardStyle.PHOTO, false, back, CardPart.FRONT)
        assertTrue(Color.alpha(front.getPixel(20, 20)) < 80)
        assertEquals(255, Color.alpha(front.getPixel(540, 700)))
        val behind = drawCard(app, song, CardStyle.PHOTO, false, back, CardPart.BACK)
        assertEquals(0xFF2060A0.toInt(), behind.getPixel(20, 20))
        assertEquals(0xFFE0C080.toInt(), behind.getPixel(1060, 1900))
        val without = drawCard(app, song, CardStyle.PHOTO, false, Backdrop(back.picture), CardPart.FRONT)
        fun ink(b: Bitmap) = (0 until CARD_WIDTH).count { x -> (1690..1720).any { y -> Color.alpha(b.getPixel(x, y)) > 120 } }
        assertTrue(ink(front) > 50)
        assertEquals(0, ink(without))
    }

    @Test fun `todos os fundos desenham a musica e a letra`() {
        val back = Backdrop(android.graphics.BitmapFactory.decodeFile(photo.path))
        val lyrics = LyricsShare("Farol", "Lia", cover.path, listOf("Um verso bem comprido para ocupar mais de uma linha", "Outro verso"), listOf("", ""))
        for (style in CardStyle.entries) for (content in listOf<ShareContent>(song, lyrics)) {
            val card = drawCard(app, content, style, false, back)
            assertEquals(CARD_HEIGHT, card.height)
            assertEquals(255, Color.alpha(card.getPixel(5, 5)))
            keep("${content.javaClass.simpleName}-$style", card)
        }
        // O branco sempre pode ser lido sobre a cor da capa.
        for (c in listOf(Color.WHITE, Color.YELLOW, Color.CYAN, Color.BLACK, 0xFF80FF80.toInt())) assertTrue(ColorUtils.calculateContrast(Color.WHITE, cardColor(picture("cor", c).path)) >= 4.5)
        assertNotEquals(cardColor(null), cardColor(cover.path))
    }

    private fun wait(text: String) = rule.waitUntil(8_000) { rule.onAllNodes(hasText(text, substring = true)).fetchSemanticsNodes().isNotEmpty() }

    @Test fun `a aba comeca pela foto do artista e troca de fundo`() {
        rule.mainClock.autoAdvance = false
        rule.setContent { AdrielMusicTheme(ThemeMode.DARK, Accent.entries[0]) { ShareSheet(song, {}, { ArtistPhoto(photo, "") }) {} } }
        fun settle(text: String) { repeat(40) { rule.mainClock.advanceTimeBy(100); Thread.sleep(20) }; wait(text) }
        settle("Vira um vídeo de 8 segundos")
        rule.onNode(hasContentDescription("Foto do artista em movimento") and isSelected()).assertExists()
        rule.onNodeWithContentDescription("Sua foto ou vídeo").assertExists()
        rule.onNodeWithContentDescription("Cor lisa").performScrollTo().performClick()
        settle("Cor lisa")
        rule.onNode(hasContentDescription("Cor lisa") and isSelected()).assertExists()
        assertTrue(rule.onAllNodes(hasText("Vira um vídeo", substring = true)).fetchSemanticsNodes().isEmpty())
    }

    @Test fun `sem capa e sem foto sobram os fundos que nao precisam delas`() {
        rule.mainClock.autoAdvance = false
        rule.setContent { AdrielMusicTheme(ThemeMode.DARK, Accent.entries[0]) { ShareSheet(SongShare("Farol", "Lia", null), {}) {} } }
        repeat(20) { rule.mainClock.advanceTimeBy(100); Thread.sleep(20) }
        wait("Cor lisa")
        assertTrue(rule.onAllNodes(hasContentDescription("em movimento", substring = true)).fetchSemanticsNodes().isEmpty())
    }
}
