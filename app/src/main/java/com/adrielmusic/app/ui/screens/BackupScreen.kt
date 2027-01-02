package com.adrielmusic.app.ui.screens

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.semantics.Role
import com.adrielmusic.app.data.PickedFolder
import com.adrielmusic.app.data.RestoredBackup
import com.adrielmusic.app.data.Settings
import com.adrielmusic.app.ui.ScreenBar
import com.adrielmusic.app.ui.songCount
import java.text.DateFormat
import java.time.LocalDate
import java.util.Date
import java.util.Locale

private val portuguese = Locale("pt", "BR")

@Composable
fun BackupScreen(lastAt: Long, insideApp: suspend () -> Pair<Int, Long>, say: (String) -> Unit, onBack: () -> Unit, onSave: (Uri, Boolean) -> Unit, onRestore: (Uri) -> Unit,
    settings: Settings = Settings(), onFolder: (Uri) -> Unit = {}, onStopAuto: () -> Unit = {}, onAutoNow: () -> Unit = {},
) {
    val folder = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { if (it != null) onFolder(it) }
    fun chooseFolder() { runCatching { folder.launch(null) }.onFailure { say("Este aparelho não tem um seletor de pastas.") } }
    val inside by produceState(0 to 0L) { value = insideApp() }
    var withAudio by rememberSaveable { mutableStateOf(true) }
    val create = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { if (it != null) onSave(it, withAudio) }
    val open = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { if (it != null) onRestore(it) }
    Column(Modifier.fillMaxSize()) {
        ScreenBar("Cópia de segurança", onBack)
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 8.dp)) {
            Text("Fazer uma cópia", style = MaterialTheme.typography.titleLarge)
            Detail("Guarda em um arquivo suas playlists, favoritas, histórico, letras, traduções, capas, cortes e ajustes. Escolha uma pasta do Google Drive ou outro lugar fora do celular.")
            if (inside.first > 0) {
                Row(Modifier.fillMaxWidth().toggleable(withAudio, role = Role.Checkbox, onValueChange = { withAudio = it }).padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(withAudio, null)
                    Column(Modifier.padding(start = 14.dp)) {
                        Text("Incluir ${songCount(inside.first)} que só ${if (inside.first == 1) "existe" else "existem"} dentro do app")
                        Text(
                            String.format(portuguese, "%.0f MB. Sem isso, elas se perdem se o app for desinstalado", (inside.second / 1_048_576.0).coerceAtLeast(1.0)),
                            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
            Detail("As músicas que ficam nas pastas do celular não entram na cópia. Ao trocar de aparelho, copie-as também, sem mudar o nome delas. As que o app já mandou para o Google Drive voltam sozinhas quando você entra na mesma conta.")
            Button({ runCatching { create.launch("AdrielMusic-${LocalDate.now()}.zip") }.onFailure { say("Este aparelho não tem um seletor de arquivos.") } }) {
                Icon(Icons.Rounded.Save, null); Text("Escolher onde salvar", Modifier.padding(start = 8.dp))
            }
            Detail(if (lastAt > 0) "Última cópia: ${DateFormat.getDateTimeInstance(DateFormat.LONG, DateFormat.SHORT, portuguese).format(Date(lastAt))}" else "Você ainda não fez nenhuma cópia.")
            HorizontalDivider(Modifier.padding(vertical = 18.dp), color = MaterialTheme.colorScheme.outlineVariant)
            val auto = settings.autoBackupFolder.isNotEmpty()
            Row(Modifier.fillMaxWidth().toggleable(auto, role = Role.Switch) { if (it) chooseFolder() else onStopAuto() }.padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Cópia automática", Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
                Switch(auto, null)
            }
            if (!auto) Detail("Uma vez por semana, o app grava a cópia sozinho em uma pasta que você escolher. Ficam as quatro mais recentes.")
            else {
                Detail(
                    "Pasta: ${PickedFolder.nameOf(settings.autoBackupFolder)}\n" + when {
                        settings.autoBackupFailed -> "Não consegui gravar na última vez. Veja se a pasta ainda existe e se há espaço, ou escolha outra."
                        settings.autoBackupAt > 0 -> "Última: ${DateFormat.getDateTimeInstance(DateFormat.LONG, DateFormat.SHORT, portuguese).format(Date(settings.autoBackupAt))}"
                        else -> "Fazendo a primeira cópia."
                    },
                )
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) { OutlinedButton(onAutoNow) { Text("Fazer agora") }; TextButton(::chooseFolder) { Text("Trocar de pasta") } }
            }
            Detail("Se a pasta fica no próprio celular, ela se perde junto com ele: de vez em quando, guarde uma cópia fora. As músicas que só existem dentro do app entram apenas na cópia feita à mão, para a automática ser pequena.")
            HorizontalDivider(Modifier.padding(vertical = 18.dp), color = MaterialTheme.colorScheme.outlineVariant)
            Text("Restaurar", style = MaterialTheme.typography.titleLarge)
            Detail("Junta a cópia ao que já está no app: nenhuma música, playlist ou audição é apagada. Os ajustes passam a ser os da cópia.")
            OutlinedButton({ runCatching { open.launch(arrayOf("application/zip", "application/x-zip-compressed", "application/octet-stream")) }.onFailure { say("Este aparelho não tem um seletor de arquivos.") } }) {
                Icon(Icons.Rounded.Restore, null); Text("Escolher a cópia", Modifier.padding(start = 8.dp))
            }
        }
    }
}

@Composable
private fun Detail(text: String) = Text(text, Modifier.padding(vertical = 10.dp), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)

/** Fica na tela até terminar, para o app não ser fechado no meio. */
@Composable
fun BackupProgress(label: String, progress: Float?) = AlertDialog(
    {}, title = { Text(label) }, confirmButton = {},
    text = { if (progress == null) LinearProgressIndicator(Modifier.fillMaxWidth()) else LinearProgressIndicator({ progress }, Modifier.fillMaxWidth()) },
)

@Composable
fun RestoredDialog(result: RestoredBackup, onScan: () -> Unit, onDismiss: () -> Unit) = AlertDialog(
    onDismiss, title = { Text("Cópia restaurada") },
    text = {
        Text(
            "${songCount(result.songs)} e ${if (result.playlists == 1) "1 playlist" else "${result.playlists} playlists"}." +
                if (result.withoutFile > 0) "\n\nFalta encontrar o arquivo de ${songCount(result.withoutFile)}. Se já estão neste celular, toque em Buscar: elas voltam para o lugar certo nas playlists." else "",
        )
    },
    confirmButton = { if (result.withoutFile > 0) TextButton({ onDismiss(); onScan() }) { Text("Buscar no celular") } else TextButton(onDismiss) { Text("Pronto") } },
    dismissButton = { if (result.withoutFile > 0) TextButton(onDismiss) { Text("Agora não") } },
)
