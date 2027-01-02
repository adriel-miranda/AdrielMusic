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
    /** Os arquivos do pacote que são guardados, e com que nome. */
    internal val files: Map<String, String> = mapOf("model.int8.onnx" to "modelo.onnx", "tokens.txt" to TOKENS),
    /** O pacote e o modelo aberto, ao mesmo tempo. */
    internal val neededSpace: Long = 450L * 1024 * 1024,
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
    ),
    /** Escreve a letra que nenhum acervo tem. Os nomes não mudam: um arquivo procura o outro pelo nome. */
    WRITER(
        "sherpa-onnx-nemo-parakeet-tdt-0.6b-v3-int8", "45894326b0394a80b928be7f80dad937e94275acd0ebbd8de356c95f4d539f9d", 488_140_948, emptyList(),
        files = listOf("encoder.int8.onnx", "encoder.int8.weights", "decoder.int8.onnx", "joiner.int8.onnx").associateWith { it } + ("tokens.txt" to TOKENS),
        neededSpace = 1_600L * 1024 * 1024,
    );

    /** Onde começam os pedaços de palavra de um idioma, e quantos são. */
    internal fun piecesOf(language: String, tokens: Int): Pair<Int, Int> = if (this != EUROPEAN) 0 to tokens else languages.indexOf(language) * PER_LANGUAGE to PER_LANGUAGE

    companion object {
        private const val PER_LANGUAGE = 256
        fun of(language: String) = entries.firstOrNull { language in it.languages }
    }
}

private const val TOKENS = "pedacos.txt"

/** O pacote que está na internet não é mais o que este app conhece: baixar de novo não adianta. */
class WrongPackException : IOException("Arquivo diferente do esperado")

/** Os modelos de fala guardados no aparelho. */
class SpeechPacks(context: Context, private val source: String = "https://github.com/k2-fsa/sherpa-onnx/releases/download/asr-models") {
    // Fora da cópia de segurança: dá para baixar de novo.
    private val root = File(context.noBackupFilesDir, "fala")

    fun file(pack: SpeechPack, name: String) = File(folder(pack), name)
    fun model(pack: SpeechPack) = file(pack, "modelo.onnx")
    fun tokens(pack: SpeechPack) = file(pack, TOKENS)
    fun has(pack: SpeechPack) = pack.files.values.all { file(pack, it).isFile }
    fun freeSpace(): Long { root.mkdirs(); return root.usableSpace + partOf(SpeechPack.WRITER).length() }
    fun bytes() = root.walk().filter { it.isFile }.sumOf { it.length() }
    fun delete() { root.deleteRecursively() }
    private fun folder(pack: SpeechPack) = File(root, pack.name.lowercase())
    /** O que já chegou do pacote, para continuar de onde parou. */
    private fun partOf(pack: SpeechPack) = File(root, "${pack.name.lowercase()}.pacote")

    /** Se a internet cair, a próxima vez continua de onde esta parou. */
    suspend fun download(pack: SpeechPack, sha256: String = pack.sha256, size: Long = pack.bytes, onProgress: (Float) -> Unit) = withContext(Dispatchers.IO) {
        val part = File(root, "${pack.name.lowercase()}.baixando")
        part.deleteRecursively()
        if (!part.mkdirs()) throw IOException("Sem lugar para o modelo")
        val file = partOf(pack)
        if (part.usableSpace + file.length() < pack.neededSpace) { part.deleteRecursively(); throw IOException("Sem espaço") }
        try {
            if (file.length() > size) file.delete()
            if (file.length() < size) fetch(pack, file, size) { onProgress(it * 0.85f) }
            val digest = MessageDigest.getInstance("SHA-256")
            file.inputStream().use { input -> input.copy({ ensureActive() }) { buffer, count, _ -> digest.update(buffer, 0, count) } }
            if (digest.digest().joinToString("") { "%02x".format(it) } != sha256) { file.delete(); throw WrongPackException() }
            // O resto é o tempo de abrir o pacote.
            var opened = 0L
            TarArchiveInputStream(BZip2CompressorInputStream(file.inputStream().buffered(1 shl 16))).use { tar ->
                while (true) {
                    val entry = tar.nextTarEntry ?: break
                    val name = pack.files[entry.name.substringAfterLast('/')] ?: continue
                    File(part, name).outputStream().use { out ->
                        tar.copy({ ensureActive() }) { buffer, count, _ ->
                            out.write(buffer, 0, count)
                            opened += count
                            onProgress(0.85f + 0.15f * (opened / (size * 1.4f)).coerceAtMost(1f))
                        }
                    }
                }
            }
            if (!pack.files.values.all { File(part, it).isFile }) throw WrongPackException()
            file.delete()
            folder(pack).deleteRecursively()
            if (!part.renameTo(folder(pack))) throw IOException("Não foi possível guardar")
        } finally {
            part.deleteRecursively()
        }
    }

    private suspend fun fetch(pack: SpeechPack, file: File, size: Long, onProgress: (Float) -> Unit) = withContext(Dispatchers.IO) {
        val have = file.length()
        val c = URL("$source/${pack.archive}.tar.bz2").openConnection() as HttpURLConnection
        try {
            c.connectTimeout = 15_000
            c.readTimeout = 30_000
            if (have > 0) c.setRequestProperty("Range", "bytes=$have-")
            val code = c.responseCode
            if (code == 416) { file.delete(); throw IOException("Não deu para continuar") }
            if (code != 200 && code != 206) throw HttpException(code)
            val before = if (code == 206) have else 0
            // Antes de gastar a internet com um arquivo que não serve.
            if (c.contentLengthLong >= 0 && before + c.contentLengthLong != size) { file.delete(); throw WrongPackException() }
            java.io.FileOutputStream(file, code == 206).use { out ->
                c.inputStream.copy({ ensureActive() }) { buffer, count, done ->
                    out.write(buffer, 0, count)
                    onProgress(((before + done) / size.toFloat()).coerceAtMost(1f))
                }
            }
            if (file.length() != size) throw IOException("Arquivo incompleto")
        } finally {
            c.disconnect()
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
}
