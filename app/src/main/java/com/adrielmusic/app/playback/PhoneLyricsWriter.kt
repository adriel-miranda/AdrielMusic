package com.adrielmusic.app.playback

import android.app.ActivityManager
import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.PowerManager
import android.os.Process
import com.adrielmusic.app.data.LyricsWriter
import com.adrielmusic.app.data.Song
import com.adrielmusic.app.data.WriterNeed
import com.adrielmusic.app.online.SpeechPack
import com.adrielmusic.app.online.SpeechPacks
import com.adrielmusic.app.online.WrongPackException
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.util.concurrent.Executors

/** Escreve letras com o Parakeet, baixado uma única vez e só no Wi-Fi. */
class PhoneLyricsWriter(private val context: Context, private val packs: SpeechPacks, private val turn: Mutex, private val wanted: () -> Boolean) : LyricsWriter {
    /** O pacote mudou na internet; só uma versão nova do app sabe usar o outro. */
    private val marks = context.getSharedPreferences("escritor", Context.MODE_PRIVATE)

    override fun need(): WriterNeed {
        if (!wanted()) return WriterNeed.OFF
        val memory = ActivityManager.MemoryInfo().also { context.getSystemService(ActivityManager::class.java).getMemoryInfo(it) }
        // Em 32 bits, o modelo não cabe no espaço de um app, por mais memória que haja.
        if (memory.totalMem < LEAST_MEMORY || !Process.is64Bit()) return WriterNeed.WEAK
        if (context.getSystemService(PowerManager::class.java).isPowerSaveMode) return WriterNeed.BATTERY
        if (packs.has(SpeechPack.WRITER)) return WriterNeed.READY
        if (marks.getString("recusado", null) == SpeechPack.WRITER.sha256) return WriterNeed.GONE
        if (packs.freeSpace() < SpeechPack.WRITER.neededSpace + SPARE_SPACE) return WriterNeed.SPACE
        return if (onWifi()) WriterNeed.DOWNLOAD else WriterNeed.WIFI
    }

    /** Uma rede que não gasta o plano de dados. */
    private fun onWifi(): Boolean {
        val network = context.getSystemService(ConnectivityManager::class.java)
        val now = network.getNetworkCapabilities(network.activeNetwork) ?: return false
        return now.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) && now.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
    }

    override suspend fun download(onProgress: (Float) -> Unit) {
        var percent = -1
        try {
            packs.download(SpeechPack.WRITER) {
                val now = (it * 100).toInt()
                if (now != percent) {
                    percent = now
                    // Saiu do Wi-Fi ou desligou nas configurações: para aqui, e continua depois de onde parou.
                    if (!wanted() || it < FETCHED && !onWifi()) throw java.io.IOException("Interrompido")
                    onProgress(it)
                }
            }
        } catch (e: WrongPackException) {
            marks.edit().putString("recusado", SpeechPack.WRITER.sha256).apply()
            throw e
        }
    }

    override suspend fun write(song: Song, onProgress: (Float) -> Unit): String? = turn.withLock {
        // Uma linha só, com prioridade baixa, que as da rede herdam: o som e a tela vêm antes.
        Executors.newSingleThreadExecutor { work -> Thread({ Process.setThreadPriority(LOW_PRIORITY); work.run() }, "letra") }.asCoroutineDispatcher().use { worker ->
            withContext(worker) {
                val ears = VoiceEars(bands = VoiceEars.WIDE, mask = null)
                var heardMs = 0.0
                readPcm(context, song, listOf(0L to Long.MAX_VALUE), {}) { rate, channels, next, samples ->
                    repeat(samples / channels) {
                        val left = next().toFloat()
                        val right = if (channels > 1) next().toFloat() else left
                        repeat(channels - 2) { next() }
                        ears.add(rate, left, right)
                    }
                    heardMs += samples / channels * 1000.0 / rate
                    onProgress((heardMs / song.durationMs.coerceAtLeast(1)).toFloat().coerceAtMost(1f) * READING)
                }
                ears.finish()
                ensureActive()
                SongWriter(packs, Runtime.getRuntime().availableProcessors().coerceIn(1, 4)).use { it.lyricsOf(ears.frames) { done -> ensureActive(); onProgress(READING + (1 - READING) * done) } }
            }
        }
    }

    private companion object {
        const val READING = 0.15f
        /** Daqui em diante, o pacote já está no aparelho. */
        const val FETCHED = 0.84f
        /** Aparelhos vendidos com 4 GB dizem ter um pouco menos. */
        const val LEAST_MEMORY = 3_300L * 1024 * 1024
        /** O que continua livre para as músicas e fotos. */
        const val SPARE_SPACE = 1_000L * 1024 * 1024
    }
}

/** A letra da música inteira, com os tempos, ou nulo. */
internal fun SongWriter.lyricsOf(frames: List<FloatArray>, onProgress: (Float) -> Unit): String? = versesFrom(hearWords(frames, { tokens[it].startsWith("▁") }, ::hear, onProgress), tokens)
