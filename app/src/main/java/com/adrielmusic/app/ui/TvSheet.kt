package com.adrielmusic.app.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.adrielmusic.app.tv.TvOutput

/** Como levar a música para a televisão. [tvName] é a televisão em uso, se houver. */
@Composable
fun TvSheet(tvName: String?, tvLayout: Boolean, onLayout: (Boolean) -> Unit, say: (String) -> Unit, onDismiss: () -> Unit) = Sheet(onDismiss) {
    val context = LocalContext.current
    Column(Modifier.padding(horizontal = 24.dp)) {
        Text("Ver na televisão", style = MaterialTheme.typography.titleLarge)
        Text(
            if (tvName != null) "Mostrando em “$tvName”. Use o celular como controle e deixe a tela dele acesa."
            else "1. Ligue a televisão no mesmo Wi-Fi do celular.\n2. Toque em Procurar televisão e escolha a sua. Em alguns celulares a função se chama Smart View, Transmitir ou Espelhar tela.\n3. Volte ao AdrielMusic: a televisão mostra a capa, a letra e as próximas músicas, e o som sai nela.",
            Modifier.padding(vertical = 12.dp), style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Button({ if (!TvOutput.openPicker(context)) say("Abra a transmissão de tela pelos atalhos do celular.") }) { Text(if (tvName == null) "Procurar televisão" else "Trocar ou desconectar") }
    }
    Row(
        Modifier.fillMaxWidth().toggleable(tvLayout, role = Role.Switch, onValueChange = onLayout).padding(horizontal = 24.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f).padding(end = 16.dp)) {
            Text("Tela feita para televisão", style = MaterialTheme.typography.bodyLarge)
            Text("Desligada, a televisão mostra uma cópia do celular", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(tvLayout, null)
    }
}
