package com.adrielmusic.app.ui

import com.adrielmusic.app.share.LyricsShare
import android.content.ActivityNotFoundException
import android.graphics.Bitmap
import android.net.Uri
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Chat
import androidx.compose.material.icons.rounded.AddCircleOutline
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.PhotoCamera
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.adrielmusic.app.share.CARD_HEIGHT
import com.adrielmusic.app.share.CARD_WIDTH
import com.adrielmusic.app.share.CardStyle
import com.adrielmusic.app.share.ShareContent
import com.adrielmusic.app.share.Sharing
import com.adrielmusic.app.share.SongShare
import com.adrielmusic.app.share.TopShare
import com.adrielmusic.app.share.drawCard
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException

/** Prévia do cartão, escolha do visual e para onde enviar. */
@Composable
fun ShareSheet(content: ShareContent, say: (String) -> Unit, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val sharing = remember { Sharing(context) }
    val scope = rememberCoroutineScope()
    /** Artistas em vez de músicas, ou a letra com a tradução. */
    var alternate by remember { mutableStateOf((content as? LyricsShare)?.hasTranslation == true) }
    val hasCover = when (content) {
        is SongShare -> content.artworkPath != null
        is LyricsShare -> content.artworkPath != null
        is TopShare -> (if (alternate) content.artists else content.songs).firstOrNull()?.artworkPath != null
    }
    var chosen by remember { mutableStateOf(CardStyle.COVER) }
    val style = if (chosen == CardStyle.COVER && !hasCover) CardStyle.PURPLE else chosen
    val card by produceState<Bitmap?>(null, content, style, alternate) {
        value = withContext(Dispatchers.Default) { drawCard(context, content, style, alternate) }
    }

    fun withCard(action: suspend (Bitmap) -> Unit) {
        val ready = card ?: return
        scope.launch {
            try {
                action(ready)
                onDismiss()
            } catch (_: IOException) {
                say("Não foi possível criar a imagem. Veja se há espaço livre no celular.")
                onDismiss()
            } catch (_: ActivityNotFoundException) {
                say("Esse app não aceitou a imagem.")
                onDismiss()
            }
        }
    }
    fun open(action: (Uri) -> Unit) = withCard { ready -> action(withContext(Dispatchers.IO) { sharing.temporaryFile(ready) }) }

    Sheet(onDismiss) {
        Box(Modifier.fillMaxWidth().padding(bottom = 12.dp), contentAlignment = Alignment.Center) {
            val shape = Modifier.height(330.dp).aspectRatio(CARD_WIDTH / CARD_HEIGHT.toFloat()).clip(RoundedCornerShape(16.dp))
            card?.let { Image(it.asImageBitmap(), "Prévia do cartão", shape) } ?: Box(shape.background(MaterialTheme.colorScheme.surfaceContainerHighest))
        }
        Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            CardStyle.entries.filter { it != CardStyle.COVER || hasCover }.forEach { FilterChip(it == style, { chosen = it }, { Text(it.label) }) }
        }
        if (content is TopShare && content.artists.isNotEmpty()) {
            Row(Modifier.padding(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(!alternate, { alternate = false }, { Text("Músicas") })
                FilterChip(alternate, { alternate = true }, { Text("Artistas") })
            }
        }
        if (content is LyricsShare && content.hasTranslation) {
            Row(Modifier.padding(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(!alternate, { alternate = false }, { Text("Só a letra") })
                FilterChip(alternate, { alternate = true }, { Text("Com tradução") })
            }
        }
        if (sharing.hasStories) SheetAction(Icons.Rounded.AddCircleOutline, "Stories do Instagram") { open(sharing::toStories) }
        if (sharing.hasInstagram) SheetAction(Icons.Rounded.PhotoCamera, "Instagram", "Escolha entre publicação e mensagem") { open(sharing::toInstagram) }
        if (sharing.hasWhatsApp) SheetAction(Icons.AutoMirrored.Rounded.Chat, "WhatsApp", "Status ou uma conversa") { open { sharing.toWhatsApp(it, content.caption) } }
        SheetAction(Icons.Rounded.Share, "Outros apps") { open { sharing.toOthers(it, content.caption) } }
        if (sharing.canSave) SheetAction(Icons.Rounded.Download, "Salvar na galeria") {
            withCard { withContext(Dispatchers.IO) { if (android.os.Build.VERSION.SDK_INT >= 29) sharing.saveToGallery(it) }; say("Imagem salva na galeria.") }
        }
    }
}
