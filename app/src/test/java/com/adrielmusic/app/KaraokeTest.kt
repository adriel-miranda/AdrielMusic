package com.adrielmusic.app

import android.content.Context
import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor.AudioFormat
import androidx.test.core.app.ApplicationProvider
import com.adrielmusic.app.data.SettingsStore
import com.adrielmusic.app.data.Song
import com.adrielmusic.app.playback.CenterCut
import com.adrielmusic.app.playback.Karaoke
import com.adrielmusic.app.playback.KaraokeMaker
import com.adrielmusic.app.playback.SeparationProcessor
import com.adrielmusic.app.playback.VoiceMode
import com.adrielmusic.app.playback.VoiceProcessor
import com.adrielmusic.app.playback.VoiceSeparator
import com.adrielmusic.app.playback.VoiceState
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin
import kotlin.math.sqrt

@RunWith(RobolectricTestRunner::class)
class KaraokeTest {
    private val rate = 44_100
    private fun tone(hz: Double, i: Int) = (0.3 * sin(2 * PI * hz * i / rate)).toFloat()

    /** Quanto de uma frequência existe em um lado, de [from] em diante. */
    private fun level(samples: FloatArray, channel: Int, hz: Double, from: Int): Double {
        var a = 0.0; var b = 0.0; var n = 0
        for (i in from until samples.size / 2) { val x = samples[2 * i + channel]; a += x * sin(2 * PI * hz * i / rate); b += x * sin(2 * PI * hz * i / rate + PI / 2); n++ }
        return 2 * sqrt(a * a + b * b) / n
    }

    private fun reduce(n: Int, left: (Int) -> Float, right: (Int) -> Float, start: Float = 0f, amount: (Int) -> Float): FloatArray {
        val cut = CenterCut(rate).apply { reset(start) }
        for (i in 0 until n) cut.add(left(i), right(i), amount(i))
        cut.finish()
        return cut.output.copyOf(cut.ready)
    }

    @Test fun `tira o centro e preserva os lados e os graves`() {
        val out = reduce(rate * 2, { tone(1_000.0, it) + tone(2_500.0, it) + tone(60.0, it) }, { tone(1_000.0, it) + tone(60.0, it) }, start = 1f) { 1f }
        assertEquals(rate * 2, out.size / 2)
        assertTrue("voz ${level(out, 0, 1_000.0, 8_000)}", level(out, 0, 1_000.0, 8_000) < 0.01)
        assertTrue(level(out, 1, 1_000.0, 8_000) < 0.01)
        assertEquals(0.3, level(out, 0, 2_500.0, 8_000), 0.02)
        assertEquals(0.3, level(out, 1, 60.0, 8_000), 0.02)
    }

    @Test fun `ligar e desligar no meio nao corta nem desloca o som`() {
        val n = rate * 3
        val l = { i: Int -> tone(700.0, i) }
        val r = { i: Int -> tone(1_900.0, i) }
        // Lados sem nada em comum: a saída tem de ser igual à entrada o tempo todo, inclusive nas trocas.
        val out = reduce(n, l, r) { i -> if (i in 30_011..70_123 || i in 90_000..90_500) 1f else 0f }
        assertEquals(n, out.size / 2)
        for (i in 0 until n) { assertEquals(l(i), out[2 * i], 0.012f); assertEquals(r(i), out[2 * i + 1], 0.012f) }
        // Longe das trocas, sem a redução, é bit a bit o original.
        for (i in 100_000 until n) assertEquals(l(i), out[2 * i], 0f)
    }

    private fun pcm(n: Int, sample: (Int) -> Float): ByteBuffer = ByteBuffer.allocateDirect(n * 2).order(ByteOrder.nativeOrder()).apply {
        for (i in 0 until n) putShort((sample(i) * 32767).toInt().toShort()); flip()
    }

    private fun VoiceProcessor.play(input: ByteBuffer): Int {
        var size = 0
        while (input.hasRemaining()) {
            val end = input.limit()
            input.limit(minOf(end, input.position() + 8_192))
            queueInput(input)
            size += getOutput().remaining()
            input.limit(end)
        }
        queueEndOfStream()
        size += getOutput().remaining()
        assertTrue(isEnded)
        return size
    }

    @Test fun `gravacao mono continua tocando e e avisada`() {
        val state = VoiceState().apply { amount = 1f }
        val processor = VoiceProcessor(state, reports = true).apply { configure(AudioFormat(rate, 2, C.ENCODING_PCM_16BIT)); flush() }
        val seconds = 8
        assertEquals(seconds * rate * 4, processor.play(pcm(seconds * rate * 2) { tone(440.0, it / 2) }))
        assertTrue(state.mono.value)
        state.songChanged()
        assertFalse(state.mono.value)
        processor.flush()
        processor.play(pcm(seconds * rate * 2) { if (it % 2 == 0) tone(440.0, it / 2) else tone(660.0, it / 2) })
        assertFalse(state.mono.value)
    }

    @Test fun `separacao entrega as mesmas amostras no mesmo lugar`() {
        // Do tamanho de um bloco e meio, com sobra quebrada.
        val n = 512 * 1024 + 300_007
        for (gain in listOf(1f, 0f)) {
            val separator = VoiceSeparator { _, out -> out.fill(gain) }
            val out = FloatArray(n * 2)
            var at = 0
            fun drain() { separator.output.copyInto(out, at, 0, separator.ready); at += separator.ready; separator.ready = 0 }
            for (i in 0 until n) { separator.add(tone(440.0, i), tone(3_000.0, i)); if (separator.ready > 0) drain() }
            separator.finish(); drain()
            assertEquals(n * 2, at)
            var worst = 0f
            for (i in 0 until n) worst = maxOf(worst, abs(out[2 * i] - gain * tone(440.0, i)), abs(out[2 * i + 1] - gain * tone(3_000.0, i)))
            assertTrue("diferença $worst", worst < 1e-3f)
        }
    }

    @Test fun `conversao gera o instrumental e a guia com a voz baixinha`() {
        val n = 100_000
        var guide = 0; var peak = 0; var frames = 0L
        // Rede de mentira: nada é instrumento, então o instrumental é silêncio e a guia, a música a 25%.
        val processor = SeparationProcessor({ _, out -> out.fill(0f) }, { s, size -> guide += size; for (i in 0 until size) peak = maxOf(peak, abs(s[i].toInt())) }) { frames = it }
        processor.configure(AudioFormat(rate, 1, C.ENCODING_PCM_16BIT)); processor.flush()
        processor.queueInput(pcm(n) { tone(440.0, it) })
        var size = processor.getOutput().remaining()
        processor.queueEndOfStream()
        val out = processor.getOutput(); size += out.remaining()
        while (out.hasRemaining()) assertTrue(abs(out.short.toInt()) <= 1)
        assertEquals(n * 4, size)
        assertEquals(n * 2, guide)
        assertEquals(n.toLong(), frames)
        assertEquals(0.3 * 32767 * 0.25, peak.toDouble(), 3.0)
    }

    // ---- Músicas preparadas ---------------------------------------------------------------------

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val folder = File(context.noBackupFilesDir, "karaoke")

    private inner class FakeMaker(val gate: CompletableDeferred<Unit> = CompletableDeferred(Unit), val fail: Boolean = false) : KaraokeMaker(context) {
        override suspend fun make(song: Song, withoutVoice: File, lowVoice: File, onProgress: (Float) -> Unit) {
            withoutVoice.writeBytes(ByteArray(10)); onProgress(0.5f)
            gate.await()
            if (fail) throw IOException()
            lowVoice.writeBytes(ByteArray(20))
        }
    }

    private fun song(id: Long) = Song(id, "content://m/$id", "musica$id.mp3|1", "Música $id", durationMs = 200_000)

    @Test fun `prepara, usa no modo certo e apaga`() = runBlocking {
        val karaoke = Karaoke(context, SettingsStore(context), scope, FakeMaker())
        val done = CompletableDeferred<String>()
        karaoke.prepare(song(1)) { done.complete(it) }
        assertEquals("Karaokê de “Música 1” pronto.", withTimeout(20_000) { done.await() })
        assertTrue(karaoke.isReady(song(1)))
        assertEquals(30L, karaoke.size(song(1)))
        // Fora do karaokê toca a original.
        assertNull(karaoke.file("musica1.mp3|1"))
        karaoke.open()
        assertEquals(VoiceMode.OFF, karaoke.mode.value)
        assertEquals(10L, karaoke.file("musica1.mp3|1")!!.length())
        karaoke.choose(VoiceMode.LOW)
        assertEquals(20L, karaoke.file("musica1.mp3|1")!!.length())
        assertNull(karaoke.file("musica2.mp3|1"))
        karaoke.close()
        assertEquals(VoiceMode.NORMAL, karaoke.mode.value)
        // A escolha vale para a próxima vez, mesmo com o app reaberto.
        val reopened = Karaoke(context, SettingsStore(context), scope, FakeMaker())
        withTimeout(20_000) { reopened.ready.first { it.size == 1 } }
        reopened.open()
        assertEquals(VoiceMode.LOW, reopened.mode.value)
        reopened.delete(listOf("musica1.mp3|1"))
        assertFalse(reopened.isReady(song(1)))
        withTimeout(20_000) { while (folder.list().orEmpty().isNotEmpty()) kotlinx.coroutines.delay(20) }
    }

    @Test fun `cancelar ou falhar nao deixa restos`() = runBlocking {
        val gate = CompletableDeferred<Unit>()
        val karaoke = Karaoke(context, SettingsStore(context), scope, FakeMaker(gate, fail = true))
        val said = CompletableDeferred<String>()
        karaoke.prepare(song(3)) { said.complete(it) }
        karaoke.prepare(song(4)) { throw AssertionError("cancelada não avisa") }
        withTimeout(20_000) { karaoke.work.first { all -> all.any { it.songId == 3L && it.progress == 0.5f } } }
        assertEquals(2, karaoke.work.value.size)
        karaoke.cancel(4)
        gate.complete(Unit)
        assertEquals("Não foi possível preparar o karaokê de “Música 3”.", withTimeout(20_000) { said.await() })
        withTimeout(20_000) { karaoke.work.first { it.isEmpty() } }
        assertEquals(0, karaoke.ready.value.size)
        // Cancelar no mesmo instante e pedir de novo. A trava impede que o primeiro pedido termine antes do cancelamento.
        val hold = CompletableDeferred<Unit>()
        val again = Karaoke(context, SettingsStore(context), scope, FakeMaker(hold))
        again.prepare(song(5)) { }
        again.cancel(5)
        assertEquals(0, again.work.value.size)
        val done = CompletableDeferred<String>()
        again.prepare(song(5)) { done.complete(it) }
        hold.complete(Unit)
        assertEquals("Karaokê de “Música 5” pronto.", withTimeout(20_000) { done.await() })
        assertEquals(0, again.work.value.size)
        again.deleteAll()
        withTimeout(20_000) { while (folder.list().orEmpty().isNotEmpty()) kotlinx.coroutines.delay(20) }
        assertEquals(emptyList<String>(), folder.list().orEmpty().toList())
    }
}
