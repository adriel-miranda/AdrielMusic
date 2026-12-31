package com.adrielmusic.app

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import com.adrielmusic.app.data.ROCK_STYLES
import com.adrielmusic.app.data.Settings
import com.adrielmusic.app.data.Song
import com.adrielmusic.app.data.findDuplicates
import com.adrielmusic.app.online.packed
import com.adrielmusic.app.online.unpackVerses
import com.adrielmusic.app.playback.EqPreset
import com.adrielmusic.app.playback.EqState
import com.adrielmusic.app.playback.EqualizerProcessor
import com.adrielmusic.app.playback.Loudness
import com.adrielmusic.app.playback.LoudnessMeter
import com.adrielmusic.app.playback.SleepTimer
import com.adrielmusic.app.playback.gainsFor
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.sin

class SoundTest {
    private val rate = 48_000

    private fun equalize(gains: List<Int>?, input: ShortArray): ShortArray {
        val p = EqualizerProcessor(EqState().also { it.gains = gains })
        p.configure(AudioProcessor.AudioFormat(rate, 1, C.ENCODING_PCM_16BIT))
        p.flush()
        val buffer = ByteBuffer.allocateDirect(input.size * 2).order(ByteOrder.nativeOrder())
        input.forEach { buffer.putShort(it) }
        buffer.flip()
        p.queueInput(buffer)
        val out = p.output
        return ShortArray(out.remaining() / 2) { out.short }
    }

    private fun tone(hz: Int, level: Double, seconds: Int = 1) = ShortArray(rate * seconds) { (sin(2 * PI * hz * it / rate) * level * 32767).toInt().toShort() }
    private fun ShortArray.peak() = drop(size / 2).maxOf { abs(it.toInt()) }.toDouble()

    @Test fun `equalizador desligado nao altera nada`() {
        val sound = tone(440, 0.8)
        assertArrayEquals(sound, equalize(null, sound))
    }

    @Test fun `mais graves reforca os graves sem distorcer`() {
        fun db(hz: Int) = 20 * log10(equalize(EqPreset.BASS.gains, tone(hz, 0.5)).peak() / tone(hz, 0.5).peak())
        assertTrue("graves ${db(60)}, agudos ${db(5_000)}", db(60) - db(5_000) in 6.0..10.0)
        EqPreset.entries.forEach { preset ->
            listOf(40, 60, 100, 230, 910, 3_600, 9_000, 14_000).forEach { hz ->
                assertTrue("${preset.label} em $hz Hz", equalize(preset.gains, tone(hz, 0.99)).peak() < 32_700)
            }
        }
    }

    @Test fun `volume percebido segue a norma`() {
        // Referência da BS.1770: tom de 997 Hz no máximo, em um canal, mede -3,01.
        fun measure(level: Double) = LoudnessMeter(rate, 1).also { m -> repeat(rate * 3) { m.add(sin(2 * PI * 997 * it / rate) * level) } }.result()
        assertEquals(-3.01f, measure(1.0)!!, 0.05f)
        assertEquals(-23.01f, measure(0.1)!!, 0.05f)
        assertNull(measure(0.0))
        assertEquals(1f, Loudness.gain(-23f), 0f)
        assertEquals(0.5f, Loudness.gain(-10f), 0.01f)
    }

    @Test fun `timer conta o tempo e esquece o que venceu`() {
        var now = 0L
        val timer = SleepTimer { now }
        timer.start(15)
        now = 14 * 60_000
        assertEquals(60_000L, timer.leftMs())
        timer.clearExpired()
        assertTrue(timer.state.value != null)
        now = 16 * 60_000
        timer.clearExpired()
        assertNull(timer.state.value)
    }

    private fun song(id: Long, title: String, artist: String, seconds: Int, size: Int = 1, favorite: Boolean = false) =
        Song(id = id, uri = "file:///$id", fileKey = "$id.mp3|$size", title = title, artist = artist, durationMs = seconds * 1000L, addedAt = id, favoritedAt = if (favorite) 1 else 0)

    @Test fun `encontra repetidas sem confundir versoes`() {
        val found = findDuplicates(
            listOf(
                song(1, "Garota (Official Video)", "Lia", 200, 5), song(2, "garota", "Lia", 201, 9), song(3, "Garota (Ao Vivo)", "Lia", 200),
                song(4, "Garota", "Outro", 200), song(5, "Garota", "Lia", 260), song(6, "Mar", "Lia", 100, 1, favorite = true), song(7, "Mar", "Lia", 100, 9),
                song(8, "Lia - Mar", "", 100, 99),
            ),
        ).map { g -> g.map { it.id } }
        assertEquals(listOf(listOf(2L, 1L), listOf(6L, 7L, 8L)), found)
    }

    @Test fun `traducao guardada volta igual`() {
        val verses = mapOf("Hello = \"you\"" to "Olá, você", "Bye" to "Tchau")
        assertEquals(verses, unpackVerses(verses.packed()))
    }

    private fun song(genre: String, title: String = "Farol") = Song(id = 1, uri = "", fileKey = "1", title = title, artist = "Lia", album = "", durationMs = 1, genre = genre)

    @Test fun `equalizador segue o genero e fica normal nos que nao tem estilo`() {
        fun style(genre: String) = EqPreset.of(song(genre))
        for (rock in listOf("Rock", "Nu metal", "Metal", "Punk", "Grunge", "Rock nacional", "Hard Rock")) assertEquals(rock, EqPreset.ROCK, style(rock))
        for (pop in listOf("Pop", "K-pop")) assertEquals(pop, EqPreset.POP, style(pop))
        for (electronic in listOf("Eletrônica", "Phonk", "Techno")) assertEquals(electronic, EqPreset.ELECTRONIC, style(electronic))
        // Todos os subgêneros que o app conhece, e os que só aparecem escritos nos arquivos.
        for (rock in ROCK_STYLES + listOf("Kawaii metal", "Punk rock", "Stoner metal", "Math rock", "Djent", "Emocore")) assertEquals(rock, EqPreset.ROCK, style(rock))
        for (pop in listOf("Synthpop", "J-pop", "Dance pop", "Indie pop", "Electropop")) assertEquals(pop, EqPreset.POP, style(pop))
        for (electronic in listOf("Deep house", "Trance", "Dubstep", "Drum and bass", "EDM", "Synthwave", "Lo-fi")) assertEquals(electronic, EqPreset.ELECTRONIC, style(electronic))
        for (acoustic in listOf("Bossa nova", "Indie folk")) assertEquals(acoustic, EqPreset.ACOUSTIC, style(acoustic))
        assertEquals(EqPreset.ACOUSTIC, style("Folk"))
        assertEquals(EqPreset.ACOUSTIC, EqPreset.of(song("Rock", "Farol (Acústico)")))
        for (other in listOf("", "Rap", "Rap de anime", "Sertanejo", "Clássica", "Gênero inventado")) assertEquals(other, EqPreset.FLAT, style(other))
        assertEquals(EqPreset.FLAT, EqPreset.of(null))
        assertEquals(EqPreset.ROCK.gains, Settings().gainsFor(song("Rock")))
        assertNull(Settings().gainsFor(song("Sertanejo")))
        assertNull(Settings(equalizer = false).gainsFor(song("Rock")))
        assertEquals(EqPreset.BASS.gains, Settings(eqAuto = false, eqGains = EqPreset.BASS.gains).gainsFor(song("Rock")))
    }
}
