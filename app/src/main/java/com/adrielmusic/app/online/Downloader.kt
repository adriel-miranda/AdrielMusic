package com.adrielmusic.app.online

import com.adrielmusic.app.data.MusicRepository
import com.adrielmusic.app.data.Song
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.UnknownHostException
import kotlin.coroutines.coroutineContext

data class DownloadRequest(
    val url: String,
    val fileName: String,
    val title: String = "",
    val artist: String = "",
    val album: String = "",
    val artworkUrl: String? = null,
    /** Cabeçalhos do navegador (cookies, página de origem), para sites que os exigem. */
    val headers: Map<String, String> = emptyMap(),
) {
    val label get() = title.ifBlank { fileName }
}

/** [progress] de 0 a 1, ou nulo quando o site não informa o tamanho. */
data class ActiveDownload(val label: String, val progress: Float?)

/** Baixa para a biblioteca. Só entra o que o Android reconhece como áudio; o resto é apagado. */
class Downloader(
    private val repository: MusicRepository, private val scope: CoroutineScope,
    /** Só os testes trocam, para usar um servidor local. */
    private val allowedProtocol: String = "https",
) {
    private val _active = MutableStateFlow<Map<String, ActiveDownload>>(emptyMap())
    val active = _active.asStateFlow()
    private val jobs = mutableMapOf<String, Job>()
    private val slots = Semaphore(2)

    fun start(request: DownloadRequest, onDone: (String) -> Unit) = launch(request.url, request.label, onDone) { fetch(request) }

    private fun launch(key: String, label: String, onDone: (String) -> Unit, work: suspend () -> String) {
        if (key in jobs) return
        _active.update { it + (key to ActiveDownload(label, null)) }
        jobs[key] = scope.launch {
            val message = try {
                slots.withPermit { withContext(Dispatchers.IO) { work() } }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                explain(e)
            } finally {
                jobs -= key
                _active.update { it - key }
            }
            onDone(message)
        }
    }

    fun cancelAll() = jobs.values.toList().forEach(Job::cancel)

    private suspend fun fetch(request: DownloadRequest): String {
        val file = repository.newDownloadFile(request.fileName)
        var keep = false
        try {
            val connection = open(request.url, request.headers)
            try {
                if (connection.contentType.orEmpty().startsWith("text/")) throw NotAudioException()
                val total = connection.contentLengthLong
                if (total > MAX_BYTES) throw TooLargeException()
                connection.inputStream.use { input ->
                    file.outputStream().use { output ->
                        val buffer = ByteArray(64 * 1024)
                        var done = 0L
                        var shown = -1
                        while (true) {
                            coroutineContext.ensureActive()
                            val n = input.read(buffer)
                            if (n < 0) break
                            output.write(buffer, 0, n)
                            done += n
                            if (done > MAX_BYTES) throw TooLargeException()
                            val percent = if (total > 0) (done * 100 / total).toInt() else -1
                            if (percent != shown) {
                                shown = percent
                                _active.update { it + (request.url to ActiveDownload(request.label, if (percent < 0) null else percent / 100f)) }
                            }
                        }
                        if (total in (done + 1)..Long.MAX_VALUE) throw IOException("Download incompleto")
                    }
                }
            } finally {
                connection.disconnect()
            }
            val cover = request.artworkUrl?.let { runCatching { fetchImage(it) }.getOrNull() }
            val song: Song = try {
                repository.addDownloaded(file, request, cover)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                throw NotAudioException()
            } ?: return "“${request.label}” já está na biblioteca."
            keep = true
            return "“${song.title}” foi baixada para a biblioteca."
        } finally {
            if (!keep) file.delete()
        }
    }

    private fun fetchImage(url: String): ByteArray? {
        val connection = open(url, emptyMap())
        return try {
            connection.inputStream.use { it.readNBytesCompat(5 * 1024 * 1024) }
        } finally {
            connection.disconnect()
        }
    }

    /** Segue redirecionamentos, aceitando somente endereços seguros (https). */
    private fun open(start: String, headers: Map<String, String>): HttpURLConnection {
        var url = URL(start)
        val origin = url.host
        repeat(8) {
            if (url.protocol != allowedProtocol) throw InsecureException()
            val c = url.openConnection() as HttpURLConnection
            c.instanceFollowRedirects = false
            c.connectTimeout = 20_000
            c.readTimeout = 30_000
            // Cookies pertencem ao site de origem e não acompanham o redirecionamento a outro.
            headers.forEach { (k, v) -> if (k != "Cookie" || url.host == origin) c.setRequestProperty(k, v) }
            when (val code = c.responseCode) {
                in 200..299 -> return c
                in 300..399 -> {
                    val next = c.getHeaderField("Location")
                    c.disconnect()
                    url = URL(url, next ?: throw HttpException(code))
                }
                else -> { c.disconnect(); throw HttpException(code) }
            }
        }
        throw IOException("Redirecionamentos demais")
    }

    private companion object {
        const val MAX_BYTES = 500L * 1024 * 1024
    }
}

private class NotAudioException : IOException()
private class InsecureException : IOException()
private class TooLargeException : IOException()

private fun java.io.InputStream.readNBytesCompat(max: Int): ByteArray? {
    val out = java.io.ByteArrayOutputStream()
    val buffer = ByteArray(16 * 1024)
    while (true) {
        val n = read(buffer)
        if (n < 0) return out.toByteArray()
        out.write(buffer, 0, n)
        if (out.size() > max) return null
    }
}

fun explain(e: Throwable): String = when (e) {
    is NotAudioException -> "O que o site enviou não é um áudio. Nada foi guardado."
    is InsecureException -> "O site não usa conexão segura (https), então o download foi bloqueado."
    is TooLargeException -> "O arquivo é grande demais (mais de 500 MB)."
    is UnknownHostException -> "Sem internet. Confira a conexão e tente de novo."
    is HttpException -> when (e.code) {
        429 -> "O limite gratuito de buscas da sua rede acabou por enquanto. Tente mais tarde ou use outra rede."
        401, 403 -> "O site não liberou este arquivo."
        404, 410 -> "O arquivo não existe mais no site."
        else -> "O site está com problema (erro ${e.code}). Tente mais tarde."
    }
    else -> "A conexão falhou. Tente de novo."
}
