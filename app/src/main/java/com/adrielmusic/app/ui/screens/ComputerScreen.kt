package com.adrielmusic.app.ui.screens

import android.text.format.DateUtils
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Computer
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.adrielmusic.app.pc.Computer
import com.adrielmusic.app.pc.ComputerService
import com.adrielmusic.app.pc.Computers
import com.adrielmusic.app.pc.localAddresses
import com.adrielmusic.app.ui.ConfirmDialog
import com.adrielmusic.app.ui.Montserrat
import com.adrielmusic.app.ui.ScreenBar
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

@Composable
fun ComputerScreen(computers: Computers, onChange: (Boolean) -> Unit, onBack: () -> Unit) {
    val on by computers.enabled.collectAsStateWithLifecycle()
    val port by ComputerService.port.collectAsStateWithLifecycle()
    val all by computers.all.collectAsStateWithLifecycle()
    val pairing by computers.pairing.collectAsStateWithLifecycle()
    var removing by remember { mutableStateOf<Computer?>(null) }
    // O código deixa de valer assim que esta tela sai da frente.
    LifecycleResumeEffect(on) {
        if (on) computers.openPairing()
        onPauseOrDispose { computers.closePairing() }
    }
    val addresses by produceState(emptyList<String>(), on) {
        while (on) { value = withContext(Dispatchers.IO) { localAddresses() }; delay(3_000) }
        value = emptyList()
    }

    Column(Modifier.fillMaxSize()) {
        ScreenBar("Ouvir no computador", onBack)
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 8.dp)) {
            Row(
                Modifier.fillMaxWidth().toggleable(on, role = Role.Switch, onValueChange = onChange).padding(vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f).padding(end = 16.dp)) {
                    Text("Tocar as músicas deste celular no Windows", style = MaterialTheme.typography.titleMedium)
                    Note("Elas continuam guardadas aqui. O computador toca pelo Wi-Fi, sem usar a internet.")
                }
                Switch(on, null)
            }
            if (on) {
                HorizontalDivider(Modifier.padding(vertical = 14.dp), color = MaterialTheme.colorScheme.outlineVariant)
                when {
                    port == ComputerService.FAILED -> Note("Não foi possível abrir a conexão. Desligue e ligue de novo.")
                    addresses.isEmpty() -> Note("Este celular não está em uma rede Wi-Fi. Conecte os dois à mesma rede, ou ligue o roteador do celular e conecte o computador nele.")
                    else -> Connect(pairing?.code, pairing?.blocked == true, addresses, computers::openPairing)
                }
            }
            if (all.isNotEmpty()) {
                HorizontalDivider(Modifier.padding(vertical = 14.dp), color = MaterialTheme.colorScheme.outlineVariant)
                Text("Computadores conectados", style = MaterialTheme.typography.titleLarge)
                all.forEach { computer ->
                    Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.Computer, null, tint = MaterialTheme.colorScheme.primary)
                        Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
                            Text(computer.name, style = MaterialTheme.typography.bodyLarge)
                            Text("Usado ${seen(computer.lastSeenAt)}", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        IconButton({ removing = computer }) { Icon(Icons.Rounded.Delete, "Remover ${computer.name}") }
                    }
                }
            }
            if (on) {
                HorizontalDivider(Modifier.padding(vertical = 14.dp), color = MaterialTheme.colorScheme.outlineVariant)
                Note("Use só na sua rede de casa, não em Wi-Fi público. Enquanto estiver ligado, uma notificação ou a lista de apps ativos mostra o AdrielMusic. O celular só fica acordado enquanto o computador está tocando ou com o programa aberto na tela.")
            }
        }
    }
    removing?.let { computer ->
        ConfirmDialog("Remover este computador?", "“${computer.name}” deixa de acessar suas músicas. Para voltar, será preciso digitar um código novo.", "Remover", { removing = null }) { computers.remove(computer.id) }
    }
}

@Composable
private fun Connect(code: String?, blocked: Boolean, addresses: List<String>, newCode: () -> Unit) {
    Text("Conectar um computador", style = MaterialTheme.typography.titleLarge)
    Note("Abra o AdrielMusic no Windows, conectado à mesma rede Wi-Fi, e digite este código:")
    if (blocked) {
        Note("O código foi errado cinco vezes e deixou de valer.")
        Button(newCode) { Text("Mostrar outro código") }
        return
    }
    Text(
        code?.chunked(3)?.joinToString(" ").orEmpty(),
        Modifier.padding(vertical = 6.dp).semantics { contentDescription = "Código ${code.orEmpty().toList().joinToString(" ")}" },
        fontFamily = Montserrat, fontSize = 44.sp, color = MaterialTheme.colorScheme.primary, letterSpacing = 2.sp,
    )
    Note("Ele só vale enquanto esta tela estiver aberta. Se o computador não achar o celular, digite nele também este endereço: ${addresses.joinToString(" ou ")}")
}

private fun seen(at: Long): String {
    val now = System.currentTimeMillis()
    return if (now - at < 120_000) "agora há pouco" else DateUtils.getRelativeTimeSpanString(at, now, DateUtils.MINUTE_IN_MILLIS).toString().lowercase()
}

@Composable
private fun Note(text: String) = Text(text, Modifier.padding(vertical = 8.dp), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
