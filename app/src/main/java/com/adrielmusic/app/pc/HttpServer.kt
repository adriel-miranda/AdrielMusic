package com.adrielmusic.app.pc

import java.io.BufferedInputStream
import java.io.Closeable
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.URLDecoder
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.SynchronousQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

class HttpRequest(
    val method: String, val path: String, val query: Map<String, String>, val headers: Map<String, String>, val body: ByteArray, val from: InetAddress,
)

/** Um conteúdo que pode ser lido a partir de qualquer ponto, para avançar a música sem baixá-la inteira. */
interface Content : Closeable {
    val size: Long
    fun openAt(position: Long): InputStream
}

class HttpResponse(
    val status: Int, val type: String = "application/json; charset=utf-8", val bytes: ByteArray = ByteArray(0),
    val content: Content? = null, val headers: Map<String, String> = emptyMap(),
)

/** Servidor HTTP/1.1 mínimo: só o que o programa do computador usa. */
class HttpServer(private val handle: (HttpRequest) -> HttpResponse) : Closeable {
    private val pool = ThreadPoolExecutor(0, MAX_CONNECTIONS, 30, TimeUnit.SECONDS, SynchronousQueue())
    private val open: MutableSet<Socket> = ConcurrentHashMap.newKeySet()
    private var server: ServerSocket? = null

    /** Devolve a porta em uso. Falha se ela já estiver ocupada. */
    fun start(port: Int): Int {
        val socket = ServerSocket()
        try {
            socket.reuseAddress = true
            socket.bind(InetSocketAddress(port))
        } catch (e: IOException) {
            socket.close()
            throw e
        }
        server = socket
        thread(name = "computador", isDaemon = true) {
            while (!socket.isClosed) {
                val client = try { socket.accept() } catch (_: IOException) { if (socket.isClosed) break else continue }
                open += client
                try {
                    pool.execute { serve(client) }
                } catch (_: RejectedExecutionException) {
                    discard(client)
                }
            }
        }
        return socket.localPort
    }

    override fun close() {
        runCatching { server?.close() }
        open.forEach(::discard)
        pool.shutdownNow()
    }

    private fun discard(socket: Socket) {
        open -= socket
        runCatching { socket.close() }
    }

    private fun serve(socket: Socket) {
        try {
            socket.soTimeout = IDLE_SECONDS * 1000
            socket.tcpNoDelay = true
            socket.keepAlive = true
            val input = BufferedInputStream(socket.getInputStream())
            val output = socket.getOutputStream()
            while (true) {
                val request = read(input, socket.inetAddress) ?: break
                val response = try {
                    handle(request)
                } catch (_: Exception) {
                    HttpResponse(500)
                }
                write(output, request, response)
                if (request.headers["connection"].equals("close", ignoreCase = true)) break
            }
        } catch (_: IOException) {
            // O computador fechou a conexão ou pulou a música: é o normal.
        } finally {
            discard(socket)
        }
    }

    private fun read(input: InputStream, from: InetAddress): HttpRequest? {
        var left = MAX_HEADER
        fun line(): String? {
            val text = StringBuilder()
            while (true) {
                val c = input.read()
                if (c < 0) return null
                if (--left < 0) throw IOException("Pedido grande demais")
                if (c == '\n'.code) return text.toString().trimEnd('\r')
                text.append(c.toChar())
            }
        }
        val first = line()?.split(' ') ?: return null
        if (first.size != 3) return null
        val headers = HashMap<String, String>()
        while (true) {
            val header = line() ?: return null
            if (header.isEmpty()) break
            headers[header.substringBefore(':').trim().lowercase()] = header.substringAfter(':', "").trim()
        }
        val length = headers["content-length"]?.toIntOrNull() ?: 0
        if (length !in 0..MAX_BODY || "transfer-encoding" in headers) throw IOException("Conteúdo não aceito")
        val body = ByteArray(length)
        var at = 0
        while (at < length) at += input.read(body, at, length - at).also { if (it < 0) throw IOException("Incompleto") }
        fun decode(s: String) = try { URLDecoder.decode(s, "UTF-8") } catch (_: IllegalArgumentException) { "" }
        val query = first[1].substringAfter('?', "").split('&').filter { it.isNotEmpty() }.associate { decode(it.substringBefore('=')) to decode(it.substringAfter('=', "")) }
        return HttpRequest(first[0], decode(first[1].substringBefore('?')), query, headers, body, from)
    }

    private fun write(output: OutputStream, request: HttpRequest, response: HttpResponse) {
        val content = response.content
        content.use {
            val size = content?.size ?: response.bytes.size.toLong()
            val range = if (content != null && response.status == 200) request.headers["range"]?.let { parseRange(it, size) } else null
            val status = when { range == null -> response.status; range.isEmpty() -> 416; else -> 206 }
            val length = when { range == null -> size; range.isEmpty() -> 0; else -> range.last - range.first + 1 }
            val head = StringBuilder("HTTP/1.1 $status ${REASONS[status] ?: "OK"}\r\n")
            fun header(name: String, value: String) { head.append(name).append(": ").append(value).append("\r\n") }
            header("Content-Type", response.type)
            header("Content-Length", length.toString())
            header("Keep-Alive", "timeout=$IDLE_SECONDS")
            header("X-Content-Type-Options", "nosniff")
            if (content != null) header("Accept-Ranges", "bytes")
            if (status == 206) header("Content-Range", "bytes ${range!!.first}-${range.last}/$size")
            if (status == 416) header("Content-Range", "bytes */$size")
            response.headers.forEach(::header)
            output.write(head.append("\r\n").toString().toByteArray(Charsets.ISO_8859_1))
            if (request.method != "HEAD" && length > 0) {
                if (content == null) output.write(response.bytes) else copy(content.openAt(range?.first ?: 0), output, length)
            }
            output.flush()
        }
    }

    private fun copy(from: InputStream, to: OutputStream, length: Long) = from.use {
        val buffer = ByteArray(64 * 1024)
        var left = length
        while (left > 0) {
            val n = from.read(buffer, 0, minOf(buffer.size.toLong(), left).toInt())
            // O arquivo mudou no meio: melhor encerrar do que mandar um pedaço como se estivesse completo.
            if (n < 0) throw IOException("Arquivo menor que o esperado")
            to.write(buffer, 0, n)
            left -= n
        }
    }

    private companion object {
        const val MAX_CONNECTIONS = 24
        const val IDLE_SECONDS = 20
        const val MAX_HEADER = 16 * 1024
        const val MAX_BODY = 1024 * 1024
        val REASONS = mapOf(
            200 to "OK", 206 to "Partial Content", 304 to "Not Modified", 400 to "Bad Request", 401 to "Unauthorized", 403 to "Forbidden", 404 to "Not Found",
            409 to "Conflict", 416 to "Range Not Satisfiable", 429 to "Too Many Requests", 500 to "Internal Server Error", 503 to "Service Unavailable",
        )
    }
}

/** Trecho pedido pelo cabeçalho Range. Nulo: não entendido, manda tudo; vazio: fora do arquivo. */
internal fun parseRange(header: String, size: Long): LongRange? {
    val (from, to) = Regex("""bytes=(\d*)-(\d*)""").matchEntire(header.trim())?.destructured ?: return null
    val range = when {
        from.isEmpty() && to.isEmpty() -> return null
        from.isEmpty() -> maxOf(0, size - (to.toLongOrNull() ?: return null)) until size
        else -> (from.toLongOrNull() ?: return null)..minOf(size - 1, if (to.isEmpty()) size - 1 else to.toLongOrNull() ?: return null)
    }
    return if (range.first >= size || range.isEmpty()) LongRange.EMPTY else range
}
