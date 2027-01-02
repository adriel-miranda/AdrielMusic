package com.adrielmusic.app.drive

import android.net.Uri
import com.adrielmusic.app.data.DriveFile
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.DigestInputStream
import java.security.MessageDigest

enum class DriveProblem(val text: String) {
    OFFLINE("Sem conexão com o Google Drive. O app tenta de novo depois."),
    SIGNED_OUT("O Google pediu para entrar de novo. Toque em Conectar."),
    NOT_READY("O Google ainda não reconhece este app. Confira os passos em “Preparar o Google”."),
    WRONG_ACCOUNT("O Google abriu outra conta. Toque em Conectar e escolha a que aparece nesta tela."),
    FULL("O Google Drive está cheio. Libere espaço nele e tente de novo."),
    GONE("Este arquivo não está mais no Google Drive."),
    WIFI_ONLY("Esta música está no Google Drive e os dados móveis estão desligados para ele."),
}

class DriveException(val problem: DriveProblem) : IOException(problem.text)

data class DriveAbout(val email: String, /** Nulo = sem limite. */ val freeBytes: Long?)

/**
 * O pouco da API do Google Drive que o app usa. Com a permissão "drive.file", ele só enxerga os arquivos que ele mesmo criou.
 * [token] recebe a chave recusada, se houve uma, e devolve outra. Tudo aqui espera a rede: nunca na linha principal.
 */
class DriveApi(private val token: (refused: String?) -> String, private val base: String = "https://www.googleapis.com") {
    private fun open(method: String, url: String, key: String) = (URL(url).openConnection() as HttpURLConnection).apply {
        requestMethod = method
        connectTimeout = 15_000
        readTimeout = 60_000
        setRequestProperty("Authorization", "Bearer $key")
    }

    /** Repete uma vez com outra chave: a do Google vale por cerca de uma hora. */
    private fun <T> call(method: String, url: String, prepare: HttpURLConnection.() -> Unit = {}, read: HttpURLConnection.() -> T): T {
        var key = token(null)
        repeat(2) { turn ->
            val c = open(method, url, key)
            try {
                c.prepare()
                val code = c.responseCode
                if (code in 200..299) return c.read()
                if (code == 401 && turn == 0) { key = token(key); return@repeat }
                throw c.problem(code)
            } finally {
                c.disconnect()
            }
        }
        throw DriveException(DriveProblem.SIGNED_OUT)
    }

    private fun HttpURLConnection.problem(code: Int): IOException {
        val why = runCatching { errorStream?.use { it.readBytes().decodeToString() } }.getOrNull().orEmpty()
        return when {
            code == 401 -> DriveException(DriveProblem.SIGNED_OUT)
            "storageQuotaExceeded" in why -> DriveException(DriveProblem.FULL)
            "accessNotConfigured" in why || "SERVICE_DISABLED" in why -> DriveException(DriveProblem.NOT_READY)
            "insufficientPermissions" in why || "ACCESS_TOKEN_SCOPE_INSUFFICIENT" in why -> DriveException(DriveProblem.SIGNED_OUT)
            code == 404 -> DriveException(DriveProblem.GONE)
            else -> IOException("Drive: $code")
        }
    }

    private fun HttpURLConnection.json() = try { JSONObject(inputStream.use { it.readBytes() }.decodeToString()) } catch (e: JSONException) { throw IOException(e) }

    private fun send(method: String, url: String, body: JSONObject): JSONObject = call(method, url, {
        doOutput = true
        setRequestProperty("Content-Type", "application/json; charset=UTF-8")
        outputStream.use { it.write(body.toString().toByteArray()) }
    }) { json() }

    fun about(): DriveAbout = call("GET", "$base/drive/v3/about?fields=user(emailAddress),storageQuota(limit,usage)") {
        val answer = json()
        val quota = answer.optJSONObject("storageQuota")
        val limit = quota?.optString("limit")?.toLongOrNull()
        DriveAbout(answer.optJSONObject("user")?.optString("emailAddress").orEmpty().ifEmpty { "Google Drive" }, limit?.let { (it - (quota.optString("usage").toLongOrNull() ?: 0)).coerceAtLeast(0) })
    }

    private fun search(query: String, fields: String): Sequence<JSONObject> = sequence {
        var page = ""
        do {
            val answer = call("GET", "$base/drive/v3/files?pageSize=1000&spaces=drive&q=${Uri.encode(query)}&fields=${Uri.encode("nextPageToken,files($fields)")}" + if (page.isEmpty()) "" else "&pageToken=${Uri.encode(page)}") { json() }
            val files = answer.optJSONArray("files") ?: JSONArray()
            for (i in 0 until files.length()) yield(files.getJSONObject(i))
            page = answer.optString("nextPageToken")
        } while (page.isNotEmpty())
    }

    /** A pasta "AdrielMusic" do Drive da pessoa, criada na primeira vez. Ela pode ser renomeada ou movida. */
    fun folder(): String = search("mimeType = '$FOLDER' and trashed = false", "id").firstOrNull()?.getString("id")
        ?: send("POST", "$base/drive/v3/files?fields=id", JSONObject().put("name", "AdrielMusic").put("mimeType", FOLDER)).getString("id")

    /** As músicas que o app já mandou e que não foram para a lixeira. */
    fun songs(): List<DriveFile> = search("mimeType != '$FOLDER' and trashed = false", "id,name,size,description").mapNotNull { f ->
        val about = runCatching { JSONObject(f.optString("description")) }.getOrNull() ?: return@mapNotNull null
        val key = about.optString("fileKey")
        if (key.isEmpty()) return@mapNotNull null
        DriveFile(key, f.getString("id"), f.optString("size").toLongOrNull() ?: 0, extensionOf(f.optString("name")), about.optString("title"), about.optString("artist"), about.optString("album"), about.optLong("durationMs"))
    }.distinctBy { it.fileKey }.toList()

    /** Manda um arquivo e confere a soma dele. O que chegou com defeito é apagado e vira erro. */
    fun upload(song: DriveFile, name: String, mime: String, folder: String, open: () -> InputStream): DriveFile {
        val about = JSONObject().put("fileKey", song.fileKey).put("title", song.title).put("artist", song.artist).put("album", song.album).put("durationMs", song.durationMs)
        val address = call("POST", "$base/upload/drive/v3/files?uploadType=resumable&fields=id,size,md5Checksum", {
            doOutput = true
            setRequestProperty("Content-Type", "application/json; charset=UTF-8")
            setRequestProperty("X-Upload-Content-Type", mime)
            setRequestProperty("X-Upload-Content-Length", song.size.toString())
            outputStream.use { it.write(JSONObject().put("name", name).put("description", about.toString()).put("parents", JSONArray().put(folder)).toString().toByteArray()) }
        }) { getHeaderField("Location") ?: throw IOException("Drive: sem endereço") }
        var sum = ""
        val sent = call("PUT", address, {
            doOutput = true
            setRequestProperty("Content-Type", mime)
            setFixedLengthStreamingMode(song.size)
            val digest = MessageDigest.getInstance("MD5")
            DigestInputStream(open(), digest).use { input -> outputStream.use { input.copyTo(it, 64 * 1024) } }
            sum = digest.digest().joinToString("") { "%02x".format(it) }
        }) { json() }
        val id = sent.getString("id")
        if (sent.optString("md5Checksum") != sum) {
            runCatching { call("DELETE", "$base/drive/v3/files/${Uri.encode(id)}") {} }
            throw IOException("Drive: arquivo com defeito")
        }
        return song.copy(driveId = id)
    }

    /** [target] só existe depois de o arquivo chegar inteiro. */
    fun download(id: String, target: File) {
        val partial = File(target.path + ".parte")
        try {
            call("GET", "$base/drive/v3/files/${Uri.encode(id)}?alt=media") {
                val length = contentLengthLong
                inputStream.use { input -> partial.outputStream().use { input.copyTo(it, 64 * 1024) } }
                if (length >= 0 && partial.length() != length) throw IOException("Drive: download incompleto")
            }
            if (!partial.renameTo(target)) throw IOException("Não foi possível guardar o arquivo")
        } finally {
            partial.delete()
        }
    }

    companion object {
        private const val FOLDER = "application/vnd.google-apps.folder"
        fun extensionOf(name: String) = name.substringAfterLast('.', "").lowercase().filter { it in 'a'..'z' || it in '0'..'9' }.take(5)
    }
}
