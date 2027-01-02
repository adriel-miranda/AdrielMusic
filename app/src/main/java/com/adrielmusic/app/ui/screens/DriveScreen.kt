package com.adrielmusic.app.ui.screens

import android.os.Build
import android.app.Activity
import android.app.PendingIntent
import android.content.Intent
import android.net.Uri
import android.provider.Settings as AndroidSettings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Cloud
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.adrielmusic.app.BuildConfig
import com.adrielmusic.app.data.Settings
import com.adrielmusic.app.drive.DriveAccess
import com.adrielmusic.app.drive.DriveCache
import com.adrielmusic.app.drive.DriveProblem
import com.adrielmusic.app.drive.DriveState
import com.adrielmusic.app.drive.FreePlan
import com.adrielmusic.app.drive.isAway
import com.adrielmusic.app.drive.isInDrive
import com.adrielmusic.app.drive.mayErase
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.adrielmusic.app.playback.SongShrinker
import com.adrielmusic.app.ui.ConfirmDialog
import com.adrielmusic.app.ui.Library
import com.adrielmusic.app.ui.MusicViewModel
import com.adrielmusic.app.ui.ScreenBar
import com.adrielmusic.app.ui.megabytes
import com.adrielmusic.app.ui.songCount
import java.util.Locale

private fun size(bytes: Long) = if (bytes < 1_000_000_000) megabytes(bytes) else "%.1f GB".format(Locale("pt", "BR"), bytes / 1e9)

/** O que a tela mostra sobre o Drive. [here] ainda ocupam o celular; [only] só estão no Drive. */
data class DriveSummary(val total: Int, val there: Int, val here: Int, val only: Int, val cached: Long, /** Versões compactadas prontas e o espaço de todas. */ val small: Int = 0, val smallBytes: Long = 0, /** Marcadas para ficar offline e quantas já tocam sem internet. */ val kept: Int = 0, val keptReady: Int = 0)

class DriveActions(
    val connect: () -> Unit, val upload: (Boolean) -> Unit, val free: () -> Unit, val bringBack: () -> Unit, val leave: () -> Unit,
    val onMobile: (Boolean) -> Unit, val space: (Int) -> Unit, val small: (Boolean) -> Unit = {}, val alone: (Boolean) -> Unit = {}, val allowErase: () -> Unit = {},
)

@Composable
fun DriveScreen(vm: MusicViewModel, library: Library, settings: Settings, onBack: () -> Unit) {
    val state by vm.drive.state.collectAsStateWithLifecycle()
    val files by vm.driveFiles.collectAsStateWithLifecycle()
    val denied by vm.driveDenied.collectAsStateWithLifecycle()
    val connecting by vm.connectingDrive.collectAsStateWithLifecycle()
    val plan by vm.freePlan.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var allowed by remember { mutableStateOf(mayErase(context)) }
    LifecycleResumeEffect(Unit) { allowed = mayErase(context); onPauseOrDispose {} }
    val google = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { vm.driveAnswered(it.data) }
    val erase = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { vm.filesErased(it.resultCode == Activity.RESULT_OK) }
    fun request(screen: PendingIntent) = IntentSenderRequest.Builder(screen.intentSender).build()
    val keys = remember(files) { files.mapTo(HashSet()) { it.fileKey } }
    val kept by vm.keptSongs.collectAsStateWithLifecycle()
    val summary = remember(library.songs, keys, state, kept) {
        val there = library.songs.filter { it.fileKey in keys }
        DriveSummary(library.songs.size, there.size, there.count { !it.isInDrive }, library.songs.count { it.isInDrive }, DriveCache.allBytes, DriveCache.smallFiles.size, library.songs.sumOf { SongShrinker.bytesFor(it.durationMs) }, kept.size, kept.count { !it.isAway })
    }
    DriveContent(
        settings, state, summary, denied, connecting, onBack,
        DriveActions(
            { vm.connectDrive { google.launch(request(it)) } }, vm::uploadToDrive, vm::planToFree, vm::bringDriveBack, vm::leaveDrive,
            { on -> vm.updateSettings { it.copy(driveOnMobile = on) } }, { mb -> vm.updateSettings { it.copy(driveCacheMb = mb) } }, vm::smallCopies, vm::driveAlone,
            {
                if (Build.VERSION.SDK_INT >= 31) runCatching { context.startActivity(Intent(AndroidSettings.ACTION_REQUEST_MANAGE_MEDIA, Uri.parse("package:${context.packageName}"))) }
            },
        ),
        asks = Build.VERSION.SDK_INT >= 31 && !allowed,
    )
    plan?.let { FreeDialog(it, settings.driveSmall, { vm.freePlan.value = null }) { vm.freeSpace(it) { screen -> erase.launch(request(screen)) } } }
}

@Composable
internal fun FreeDialog(plan: FreePlan, small: Boolean, onDismiss: () -> Unit, onConfirm: () -> Unit) = ConfirmDialog(
    "Liberar ${size(plan.bytes)}?",
    "${songCount(plan.songs.size)} ${if (plan.songs.size == 1) "sai" else "saem"} do celular e ${if (plan.songs.size == 1) "passa" else "passam"} a tocar do Google Drive, onde já conferi que estão. " + (if (small) "Sem internet, tocam as versões menores, que já estão prontas." else "Sem internet, tocam só as que você mais ouve e as ouvidas por último.") +
        (if (plan.unready > 0) "\n\n${songCount(plan.unready)} ${if (plan.unready == 1) "continua" else "continuam"} no celular até a versão menor ficar pronta." else "") +
        (if (plan.kept > 0) "\n\n${songCount(plan.kept)} ${if (plan.kept == 1) "continua" else "continuam"} no celular porque você marcou para ficar offline." else "") +
        (if (plan.confirm != null) "\n\nEm seguida, o Android pede para confirmar que o app pode apagar os arquivos." else "") +
        (if (plan.byHand > 0) "\n\n${songCount(plan.byHand)} só você pode apagar, no gerenciador de arquivos do celular. Depois disso, o app passa a tocá-las do Drive sozinho." else ""),
    "Liberar", onDismiss, onConfirm,
)

@Composable
internal fun DriveContent(settings: Settings, state: DriveState, summary: DriveSummary, denied: DriveProblem?, connecting: Boolean, onBack: () -> Unit, actions: DriveActions, only: String = BuildConfig.DRIVE_ACCOUNT, asks: Boolean = false) {
    val on = settings.driveAccount.isNotEmpty()
    var bringing by remember { mutableStateOf(false) }
    var goingAlone by remember { mutableStateOf(false) }
    var erasingSmall by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize()) {
        ScreenBar("Músicas no Google Drive", onBack)
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 8.dp)) {
            if (!on) {
                Detail("As músicas ficam em uma pasta do seu Google Drive e saem do celular. Ao tocar, o app baixa a música na hora e guarda as mais recentes. O espaço do Drive é o da sua conta do Google: 15 GB na gratuita.")
                Detail("O app só enxerga os arquivos que ele mesmo manda. Ele não vê o resto do seu Drive nem a sua senha.")
                if (only.isNotEmpty()) {
                    Text("Conta: $only", Modifier.padding(top = 6.dp), style = MaterialTheme.typography.titleMedium)
                    Detail("As músicas ficam no Drive desta conta. Ela precisa estar adicionada no celular.")
                    val context = LocalContext.current
                    TextButton({ runCatching { context.startActivity(Intent(AndroidSettings.ACTION_ADD_ACCOUNT).putExtra(AndroidSettings.EXTRA_ACCOUNT_TYPES, arrayOf("com.google"))) } }) { Text("Adicionar a conta ao celular") }
                }
                Button(actions.connect, enabled = !connecting) { Icon(Icons.Rounded.Cloud, null); Text(if (connecting) "Conectando…" else "Conectar ao Google Drive", Modifier.padding(start = 8.dp)) }
                denied?.let { Warning(it.text) }
                GoogleSteps(open = denied == DriveProblem.NOT_READY, only)
                return@Column
            }
            Text("${summary.there} de ${songCount(summary.total)} no Drive", style = MaterialTheme.typography.headlineSmall)
            Detail("Conta: ${settings.driveAccount}" + (state.freeBytes?.let { "\n${size(it)} livres no Drive" } ?: "") + "\n${size(summary.cached)} de músicas do Drive guardados no celular")
            listOfNotNull(state.work, state.keeping, state.shrinking).forEach {
                LinearProgressIndicator({ it.done / it.total.coerceAtLeast(1).toFloat() }, Modifier.fillMaxWidth())
                Text("${it.label}: ${it.done} de ${it.total}", Modifier.padding(top = 4.dp, bottom = 8.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            state.problem?.let {
                Warning(it.text)
                if (it == DriveProblem.SIGNED_OUT || it == DriveProblem.NOT_READY) Button(actions.connect, Modifier.padding(bottom = 8.dp), enabled = !connecting) { Text("Conectar") }
            }
            if (state.failed > 0) Warning("${songCount(state.failed)} não ${if (state.failed == 1) "pôde ser passada" else "puderam ser passadas"}. O app tenta de novo na próxima vez.")
            Switcher(
                "Cuidar das músicas sozinho",
                "Cada música nova do celular entra no app, vai para o Drive, ganha a versão menor e só então a original sai do celular, sem você precisar fazer nada",
                settings.driveAuto,
            ) { on -> if (on) goingAlone = true else actions.alone(false) }
            if (settings.driveAuto && asks) {
                Detail("Falta permitir que o app gerencie mídia. Sem isso, o Android pergunta antes de apagar.")
                TextButton(actions.allowErase) { Text("Permitir") }
            }
            Switcher("Mandar as músicas para o Drive", "As que faltam e as novas, só no Wi-Fi. Com o app fechado, continua sozinho enquanto o celular carrega; com ele aberto, vai mais rápido", settings.driveUpload, actions.upload)
            Switcher("Tocar do Drive sem Wi-Fi", "Cada música gasta de 3 a 10 MB dos dados móveis na primeira vez" + if (settings.driveSmall) ". Desligado, tocam as versões menores" else "", settings.driveOnMobile, actions.onMobile)
            Text("Espaço no celular para as do Drive", Modifier.padding(top = 10.dp), style = MaterialTheme.typography.bodyLarge)
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(500, 1_000, 2_000, 5_000, 10_000).forEach { mb -> FilterChip(settings.driveCacheMb == mb, { actions.space(mb) }, { Text(size(mb * 1_000_000L).removeSuffix(" GB").let { if (mb < 1_000) it else it.removeSuffix(",0") + " GB" }) }) }
            }
            Detail("Quando enche, saem as que há mais tempo não tocam. Elas continuam no Drive.")
            Switcher(
                "Versões menores para ouvir offline",
                "Uma cópia compactada de cada música fica no celular e toca sem internet ou quando ela está lenta; no Wi-Fi, toca a original do Drive. Para as suas ${songCount(summary.total)}, cerca de ${size(summary.smallBytes)}",
                settings.driveSmall,
            ) { on -> if (on || summary.small == 0) actions.small(on) else erasingSmall = true }
            if (settings.driveSmall) Detail("${summary.small} de ${summary.there} prontas." + if (summary.small < summary.there) " Leva um tempo na primeira vez e espera se a economia de bateria estiver ligada." else "")
            if (summary.kept > 0) Detail("${songCount(summary.kept)} ${if (summary.kept == 1) "marcada" else "marcadas"} para ficar offline, ${summary.keptReady} já no celular. Não contam no espaço acima.")
            else Detail("Para uma música, playlist ou as favoritas ficarem sempre no celular, abra o menu delas e toque em “Manter offline”.")
            HorizontalDivider(Modifier.padding(vertical = 12.dp), color = MaterialTheme.colorScheme.outlineVariant)
            val busy = state.work != null
            Button(actions.free, enabled = summary.here > 0 && !busy) { Text("Liberar espaço no celular") }
            Detail(if (summary.here > 0) "${songCount(summary.here)} ${if (summary.here == 1) "já está" else "já estão"} no Drive e ainda ${if (summary.here == 1) "ocupa" else "ocupam"} o celular." else "Nada a liberar por enquanto.")
            if (summary.only > 0) {
                OutlinedButton({ bringing = true }, enabled = !busy) { Text("Trazer todas de volta") }
                Detail("${songCount(summary.only)} só ${if (summary.only == 1) "está" else "estão"} no Drive. Não apague a pasta “AdrielMusic” de lá. Para desconectar, traga todas de volta antes.")
            } else TextButton(actions.leave, enabled = !busy) { Text("Desconectar") }
        }
    }
    if (goingAlone) ConfirmDialog(
        "Cuidar das músicas sozinho?",
        "As originais saem do celular assim que estiverem no Drive e com a versão menor pronta. Vale para as novas e para as que já estão aqui. As marcadas para ficar offline não saem.\n\nAs das pastas do celular são apagadas delas quando o app está aberto.",
        "Ligar", { goingAlone = false },
    ) { goingAlone = false; actions.alone(true) }
    if (erasingSmall) ConfirmDialog("Apagar as versões menores?", "As músicas que só estão no Drive voltam a precisar de internet.", "Apagar", { erasingSmall = false }) { erasingSmall = false; actions.small(false) }
    if (bringing) ConfirmDialog("Trazer ${songCount(summary.only)}?", "O app baixa todas do Drive e guarda dentro dele. Elas voltam a ocupar o celular e continuam também no Drive.", "Trazer", { bringing = false }) { bringing = false; actions.bringBack() }
}

/** Com mais de uma conta no navegador, abre já na certa. */
internal fun googlePage(address: String, account: String) = if (account.isEmpty()) address else "$address?authuser=${Uri.encode(account)}"

/** O Google só aceita apps que se apresentaram a ele. É feito uma vez, pelo dono da conta. */
@Composable
private fun GoogleSteps(open: Boolean, only: String) {
    var shown by rememberSaveable(open) { mutableStateOf(open) }
    val links = LocalUriHandler.current
    val context = LocalContext.current
    Row(Modifier.fillMaxWidth().padding(top = 12.dp).clickable(role = Role.Button) { shown = !shown }.heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
        Text("Preparar o Google (só na primeira vez)", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
        Icon(if (shown) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore, if (shown) "Fechar" else "Abrir")
    }
    if (!shown) return
    Detail("O Google só libera o Drive para apps registrados. É grátis, leva uns dez minutos e fica mais fácil no computador." + if (only.isEmpty()) "" else " Faça tudo com a conta $only.")
    @Composable fun Step(text: String, button: String? = null, address: String = "") {
        Text(text, Modifier.padding(top = 10.dp), style = MaterialTheme.typography.bodyMedium)
        if (button != null) TextButton({ runCatching { links.openUri(googlePage(address, only)) } }) { Text(button) }
    }
    Step("1. Crie um projeto com o nome que quiser.", "Abrir o Google Cloud", "https://console.cloud.google.com/projectcreate")
    Step("2. Com ele escolhido, ative a Google Drive API.", "Abrir a Google Drive API", "https://console.cloud.google.com/apis/library/drive.googleapis.com")
    Step("3. Em Google Auth Platform, preencha o nome do app e o e-mail ${only.ifEmpty { "da sua conta" }} e escolha o público Externo. Depois, em Público, toque em Publicar app.", "Abrir a Google Auth Platform", "https://console.cloud.google.com/auth/audience")
    Step("4. Em Clientes, crie um cliente do tipo Android com estes dois dados:", "Abrir Clientes", "https://console.cloud.google.com/auth/clients")
    Copyable("Nome do pacote", context.packageName)
    Copyable("SHA-1", remember { DriveAccess.signature(context) })
    Step("5. Volte aqui e toque em Conectar. Pode levar alguns minutos para valer.")
}

@Composable
private fun Copyable(label: String, value: String) {
    val context = LocalContext.current
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            SelectionContainer { Text(value, style = MaterialTheme.typography.bodyMedium) }
        }
        IconButton({ context.getSystemService(android.content.ClipboardManager::class.java)?.setPrimaryClip(android.content.ClipData.newPlainText(label, value)) }) { Icon(Icons.Rounded.ContentCopy, "Copiar $label") }
    }
}

@Composable
private fun Detail(text: String) = Text(text, Modifier.padding(vertical = 8.dp), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)

@Composable
private fun Warning(text: String) = Text(text, Modifier.padding(vertical = 8.dp), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)

@Composable
private fun Switcher(title: String, detail: String, checked: Boolean, onChange: (Boolean) -> Unit) = Row(
    Modifier.fillMaxWidth().toggleable(checked, role = Role.Switch, onValueChange = onChange).padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically,
) {
    Column(Modifier.weight(1f).padding(end = 16.dp)) {
        Text(title, style = MaterialTheme.typography.bodyLarge)
        Text(detail, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    Switch(checked, null)
}
