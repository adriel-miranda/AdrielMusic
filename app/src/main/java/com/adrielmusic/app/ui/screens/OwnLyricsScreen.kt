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
import androidx.compose.material.icons.rounded.Lyrics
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
import com.adrielmusic.app.data.LyricsFinder
import com.adrielmusic.app.data.OwnLyrics
import com.adrielmusic.app.data.WriterNeed
import com.adrielmusic.app.data.WriterState
import com.adrielmusic.app.online.SpeechPack
import com.adrielmusic.app.ui.megabytes
import com.adrielmusic.app.data.Song

/** A busca que a pessoa faria à mão. */
internal fun lyricsSearchAddress(song: Song) = "https://www.google.com/search?q=" + Uri.encode(listOf("letra", song.title, song.artist).filter { it.isNotBlank() }.joinToString(" "))

/** O que o app está fazendo sozinho por uma música sem letra; nulo quando não há mais o que fazer. */
internal fun writerText(song: Song, work: WriterState): String? = when {
    work.writing == song.fileKey -> "Ninguém tem esta letra, então a IA está ouvindo a música e escrevendo. ${(work.progress * 100).toInt()}%"
    !LyricsFinder.canWrite(song) || work.need == WriterNeed.OFF || work.need == WriterNeed.GONE -> null
    work.need == WriterNeed.WEAK -> "A IA que escreve letras precisa de um celular de 64 bits com 4 GB de memória ou mais."
    work.need == WriterNeed.BATTERY -> "A IA escreve esta letra quando a economia de bateria for desligada."
    work.need == WriterNeed.SPACE -> "Para a IA escrever esta letra, libere cerca de 2,8 GB no celular. Depois de pronta, ela ocupa ${megabytes(671_000_000)}."
    work.need == WriterNeed.WIFI -> "Assim que houver Wi-Fi, o app baixa a IA (${megabytes(SpeechPack.WRITER.bytes)}, uma vez só) e escreve esta letra sozinho."
    work.downloading != null -> "Baixando a IA que escreve esta letra: ${(work.downloading * 100).toInt()}%. É uma vez só."
    work.writing != null -> "A IA escreve esta letra assim que terminar a da música anterior."
    else -> null
}

/** Sem letra no acervo: o app segue tentando sozinho; quem preferir encontra em um site, copia, e o celular faz acompanhar o canto. */
@Composable
internal fun MissingLyrics(song: Song, ai: String?, onSite: () -> Unit, onWrite: (String) -> Unit, say: (String) -> Unit) {
    val links = LocalUriHandler.current
    val clipboard = LocalClipboardManager.current
    Column(Modifier.padding(horizontal = 32.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("Não encontrei a letra desta música.", textAlign = TextAlign.Center, style = MaterialTheme.typography.titleMedium)
        if (ai != null) Text(ai, textAlign = TextAlign.Center, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.primary)
        Text(
            (if (ai != null) "Não precisa fazer nada. Se quiser a letra certa agora, abra" else "Abra") + " a letra no site Letras e traga para cá com um toque, ou copie de outro site e cole. Depois, o celular ouve a música e faz a letra acompanhar o canto.",
            textAlign = TextAlign.Center, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Button(onSite) { Icon(Icons.Rounded.Lyrics, null, Modifier.padding(end = 8.dp)); Text("Procurar no Letras") }
        OutlinedButton({ runCatching { links.openUri(lyricsSearchAddress(song)) }.onFailure { say("Nenhum navegador abre neste celular.") } }) {
            Icon(Icons.Rounded.Search, null, Modifier.padding(end = 8.dp)); Text("Procurar em outros sites")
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
