package com.adrielmusic.app.online

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream
import org.apache.commons.compress.compressors.bzip2.BZip2CompressorInputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/**
 * Os modelos de fala FastConformer, da NVIDIA, e SenseVoice, da Alibaba (FunASR), convertidos pelo projeto sherpa-onnx.
 * São baixados da página dele no GitHub só quando a pessoa pede, e conferidos antes do uso.
 */
enum class SpeechPack(
    internal val archive: String, internal val sha256: String, val bytes: Long, private val languages: List<String>,
    /** A parte dos versos que precisa soar com clareza para os tempos valerem. */
    internal val enough: Double = 0.35,
) {
    PORTUGUESE(
        "sherpa-onnx-nemo-stt_pt_fastconformer_hybrid_large_pc-int8", "bf340af23de6e49550ee8eb83d6fc205d288aca18083a9bcec53e31b4a4f101b", 103_316_407,
        listOf("pt"),
    ),
    // Na ordem em que os pedaços de cada idioma aparecem no modelo.
    EUROPEAN(
        "sherpa-onnx-nemo-fast-conformer-ctc-be-de-en-es-fr-hr-it-pl-ru-uk-20k-int8", "2116eebbfc923ee3332a244e8c933ccc1b7e6783070f7bf842d0b5fc64f6ae33", 102_261_698,
        listOf("be", "de", "en", "es", "it", "ru", "uk", "fr", "hr", "pl"),
    ),
    /**
     * Com a letra certa, em 7 músicas medidas, de 4% a 63% dos versos soam com clareza e os tempos caem no lugar; com a de
     * outra música, nenhum.
     */
    ASIAN(
        "sherpa-onnx-sense-voice-zh-en-ja-ko-yue-int8-2024-07-17", "7d1efa2138a65b0b488df37f8b89e3d91a60676e416f515b952358d83dfd347e", 163_002_883,
        listOf("ja", "ko", "zh", "yue"), enough = 0.15,
    );

    /** Onde começam os pedaços de palavra de um idioma, e quantos são. */
    internal fun piecesOf(language: String, tokens: Int): Pair<Int, Int> = if (this != EUROPEAN) 0 to tokens else languages.indexOf(language) * PER_LANGUAGE to PER_LANGUAGE

    companion object {
        private const val PER_LANGUAGE = 256
        fun of(language: String) = entries.firstOrNull { language in it.languages }
    }
}

/** Os modelos de fala guardados no aparelho. */
class SpeechPacks(context: Context, private val source: String = "https://github.com/k2-fsa/sherpa-onnx/releases/download/asr-models") {
    // Fora da cópia de segurança: dá para baixar de novo.
    private val root = File(context.noBackupFilesDir, "fala")

    fun model(pack: SpeechPack) = File(folder(pack), MODEL)
    fun tokens(pack: SpeechPack) = File(folder(pack), TOKENS)
    fun has(pack: SpeechPack) = model(pack).isFile && tokens(pack).isFile
    fun bytes() = root.walk().filter { it.isFile }.sumOf { it.length() }
    fun delete() { root.deleteRecursively() }
    private fun folder(pack: SpeechPack) = File(root, pack.name.lowercase())

    suspend fun download(pack: SpeechPack, sha256: String = pack.sha256, onProgress: (Float) -> Unit) = withContext(Dispatchers.IO) {
        val part = File(root, "${pack.name.lowercase()}.baixando")
        part.deleteRecursively()
        if (!part.mkdirs()) throw IOException("Sem lugar para o modelo")
        if (part.usableSpace < NEEDED_SPACE) { part.deleteRecursively(); throw IOException("Sem espaço") }
        try {
            val file = File(part, "pacote")
            val c = URL("$source/${pack.archive}.tar.bz2").openConnection() as HttpURLConnection
            try {
                c.connectTimeout = 15_000
                c.readTimeout = 30_000
                if (c.responseCode != 200) throw HttpException(c.responseCode)
                val digest = MessageDigest.getInstance("SHA-256")
                file.outputStream().use { out ->
                    c.inputStream.copy({ ensureActive() }) { buffer, size, done ->
                        digest.update(buffer, 0, size)
                        out.write(buffer, 0, size)
                        // O resto é o tempo de abrir o pacote.
                        onProgress((done / pack.bytes.toFloat()).coerceAtMost(1f) * 0.85f)
                    }
                }
                if (digest.digest().joinToString("") { "%02x".format(it) } != sha256) throw IOException("Arquivo adulterado ou incompleto")
            } finally {
                c.disconnect()
            }
            TarArchiveInputStream(BZip2CompressorInputStream(file.inputStream().buffered(1 shl 16))).use { tar ->
                while (true) {
                    val entry = tar.nextTarEntry ?: break
                    val name = when (entry.name.substringAfterLast('/')) { "model.int8.onnx" -> MODEL; "tokens.txt" -> TOKENS; else -> continue }
                    File(part, name).outputStream().use { out ->
                        tar.copy({ ensureActive() }) { buffer, size, done ->
                            out.write(buffer, 0, size)
                            if (name == MODEL) onProgress(0.85f + 0.15f * (done / entry.size.toFloat()))
                        }
                    }
                }
            }
            if (!File(part, MODEL).isFile || !File(part, TOKENS).isFile) throw IOException("Pacote incompleto")
            file.delete()
            folder(pack).deleteRecursively()
            if (!part.renameTo(folder(pack))) throw IOException("Não foi possível guardar")
        } finally {
            part.deleteRecursively()
        }
    }

    private inline fun InputStream.copy(check: () -> Unit, take: (ByteArray, Int, Long) -> Unit) {
        val buffer = ByteArray(1 shl 16)
        var done = 0L
        while (true) {
            check()
            val size = read(buffer)
            if (size < 0) break
            done += size
            take(buffer, size, done)
        }
    }

    private companion object {
        const val MODEL = "modelo.onnx"
        const val TOKENS = "pedacos.txt"
        /** O pacote e o modelo aberto, ao mesmo tempo. */
        const val NEEDED_SPACE = 450L * 1024 * 1024
    }
}
