package com.adrielmusic.app.ui.screens

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.adrielmusic.app.data.OwnLyrics
import com.adrielmusic.app.data.Song

/** A busca que a pessoa faria à mão. */
internal fun lyricsSearchAddress(song: Song) = "https://www.google.com/search?q=" + Uri.encode(listOf("letra", song.title, song.artist).filter { it.isNotBlank() }.joinToString(" "))

/** Sem letra no acervo: a pessoa encontra em um site, copia, e o celular faz acompanhar o canto. */
@Composable
internal fun MissingLyrics(song: Song, onWrite: (String) -> Unit, say: (String) -> Unit) {
    val links = LocalUriHandler.current
    val clipboard = LocalClipboardManager.current
    Column(Modifier.padding(horizontal = 32.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("Não encontrei a letra desta música.", textAlign = TextAlign.Center, style = MaterialTheme.typography.titleMedium)
        Text(
            "Ache a letra em um site, copie e cole aqui. Depois, o celular ouve a música e faz a letra acompanhar o canto.",
            textAlign = TextAlign.Center, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Button({ runCatching { links.openUri(lyricsSearchAddress(song)) }.onFailure { say("Nenhum navegador abre neste celular.") } }) {
            Icon(Icons.Rounded.Search, null, Modifier.padding(end = 8.dp)); Text("Procurar na internet")
        }
        OutlinedButton({ onWrite(clipboard.getText()?.text.orEmpty().take(OwnLyrics.LONGEST)) }) {
            Icon(Icons.Rounded.ContentPaste, null, Modifier.padding(end = 8.dp)); Text("Colar letra")
        }
    }
}

/** Colar, conferir e corrigir uma letra. */
@Composable
internal fun LyricsEditor(start: String, own: Boolean, modifier: Modifier, onCancel: () -> Unit, onDelete: () -> Unit, onSave: (String) -> Unit) {
    var text by rememberSaveable { mutableStateOf(start) }
    BackHandler(onBack = onCancel)
    Text(
        "Um verso por linha. Apague o que não for cantado, como anúncios e nomes de compositores.", Modifier.padding(horizontal = 24.dp, vertical = 8.dp),
        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    OutlinedTextField(
        text, { text = it.take(OwnLyrics.LONGEST) }, modifier.fillMaxWidth().padding(horizontal = 16.dp),
        placeholder = { Text("Toque e segure aqui para colar a letra") }, textStyle = MaterialTheme.typography.bodyLarge,
    )
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
        TextButton(onCancel) { Text("Cancelar") }
        if (own) TextButton(onDelete) { Text("Apagar letra", color = MaterialTheme.colorScheme.error) }
        Button({ onSave(text) }, enabled = text.any { it.isLetter() }) { Text("Salvar") }
    }
}
