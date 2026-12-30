package com.adrielmusic.app.pc

import android.content.Context
import android.provider.Settings
import android.os.Build
import androidx.core.content.edit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import org.json.JSONArray
import org.json.JSONObject
import java.net.Inet4Address
import java.net.Inet6Address
import java.net.InetAddress
import java.net.NetworkInterface
import java.security.MessageDigest
import java.security.SecureRandom

/** Um computador autorizado. A chave dele não fica guardada, só um resumo que permite conferi-la. */
data class Computer(val id: String, val name: String, val keyHash: String, val lastSeenAt: Long)

/** Nulo: a tela está fechada e ninguém pode se conectar. [blocked]: erraram o código vezes demais. */
data class PairingCode(val code: String, val wrong: Int = 0) {
    val blocked get() = wrong >= MAX_WRONG
    companion object { const val MAX_WRONG = 5 }
}

sealed interface PairResult {
    data class Done(val key: String) : PairResult
    data object Wrong : PairResult
    data object Closed : PairResult
    data object Blocked : PairResult
}

/** Quem pode ouvir as músicas pela rede de casa, e se a função está ligada. */
class Computers(context: Context, private val now: () -> Long = System::currentTimeMillis) {
    private val prefs = context.getSharedPreferences("computers", Context.MODE_PRIVATE)
    private val random = SecureRandom()

    private val _enabled = MutableStateFlow(prefs.getBoolean("enabled", false))
    val enabled = _enabled.asStateFlow()

    private val _all = MutableStateFlow(load())
    val all = _all.asStateFlow()

    private val _pairing = MutableStateFlow<PairingCode?>(null)
    val pairing = _pairing.asStateFlow()

    /** Identifica este celular para o computador, mesmo se o endereço dele na rede mudar. */
    val phoneId: String = prefs.getString("phoneId", null) ?: secret(8).also { prefs.edit { putString("phoneId", it) } }
    val phoneName: String = Settings.Global.getString(context.contentResolver, Settings.Global.DEVICE_NAME)?.takeIf { it.isNotBlank() } ?: Build.MODEL.orEmpty().ifBlank { "Celular" }

    fun setEnabled(on: Boolean) {
        _enabled.value = on
        prefs.edit { putBoolean("enabled", on) }
    }

    /** O código só vale enquanto a tela que o mostra está aberta. */
    fun openPairing() { _pairing.value = PairingCode("%06d".format(random.nextInt(1_000_000))) }
    fun closePairing() { _pairing.value = null }

    @Synchronized
    fun pair(code: String, name: String): PairResult {
        val open = _pairing.value ?: return PairResult.Closed
        if (open.blocked) return PairResult.Blocked
        if (!same(code.filter(Char::isDigit), open.code)) {
            val next = open.copy(wrong = open.wrong + 1)
            _pairing.value = next
            return if (next.blocked) PairResult.Blocked else PairResult.Wrong
        }
        val key = secret(24)
        val clean = name.filterNot(Char::isISOControl).trim().take(60).ifBlank { "Computador" }
        _all.update { it + Computer(secret(6), clean, hash(key), now()) }
        save()
        // Cada código serve para um computador só.
        openPairing()
        return PairResult.Done(key)
    }

    fun find(key: String): Computer? {
        val wanted = hash(key)
        val found = _all.value.firstOrNull { same(it.keyHash, wanted) } ?: return null
        // Um minuto de precisão basta para mostrar na tela.
        if (now() - found.lastSeenAt > 60_000) {
            _all.update { all -> all.map { if (it.id == found.id) it.copy(lastSeenAt = now()) else it } }
            save()
        }
        return found
    }

    fun remove(id: String) {
        _all.update { all -> all.filter { it.id != id } }
        save()
    }

    private fun save() = prefs.edit {
        putString("all", JSONArray(_all.value.map { JSONObject().put("id", it.id).put("name", it.name).put("key", it.keyHash).put("seen", it.lastSeenAt) }).toString())
    }

    private fun load(): List<Computer> = runCatching {
        val saved = JSONArray(prefs.getString("all", "[]"))
        (0 until saved.length()).map { i -> saved.getJSONObject(i).let { Computer(it.getString("id"), it.getString("name"), it.getString("key"), it.optLong("seen")) } }
    }.getOrDefault(emptyList())

    private fun secret(bytes: Int) = ByteArray(bytes).also(random::nextBytes).hex()
    private fun hash(text: String) = MessageDigest.getInstance("SHA-256").digest(text.toByteArray()).hex()
    private fun same(a: String, b: String) = MessageDigest.isEqual(a.toByteArray(), b.toByteArray())
    private fun ByteArray.hex() = joinToString("") { "%02x".format(it) }
}

/** Só aparelhos da mesma rede: nada que venha da internet é atendido. */
internal fun isLocal(address: InetAddress): Boolean = when {
    address.isLoopbackAddress || address.isSiteLocalAddress || address.isLinkLocalAddress -> true
    address is Inet6Address -> address.address[0].toInt() and 0xFE == 0xFC
    else -> false
}

/** Endereços deste celular na rede de casa, para quem precisar digitar no computador. */
fun localAddresses(): List<String> = runCatching {
    NetworkInterface.getNetworkInterfaces().toList().filter { n ->
        runCatching { n.isUp && !n.isLoopback && !n.isPointToPoint }.getOrDefault(false) && !Regex("(rmnet|ccmni|pdp|tun|ppp|dummy).*").matches(n.name)
    }.flatMap { n -> n.inetAddresses.toList().filter { it is Inet4Address && it.isSiteLocalAddress }.map { n.name to it.hostAddress!! } }
        // O Wi-Fi primeiro.
        .sortedBy { (name, _) -> if (name.startsWith("wlan")) 0 else 1 }.map { it.second }.distinct()
}.getOrDefault(emptyList())
