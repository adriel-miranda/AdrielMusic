package com.adrielmusic.app.ui

import androidx.compose.material.icons.rounded.Person
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.layout.ContentScale
import coil.compose.AsyncImage
import android.net.ConnectivityManager
import android.net.Network
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.SmartDisplay
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.adrielmusic.app.data.Song
import com.adrielmusic.app.data.comparable
import com.adrielmusic.app.online.ArtistInfo
import com.adrielmusic.app.online.onlyFacts
import com.adrielmusic.app.online.ArtistPhoto
import com.adrielmusic.app.online.videoAddress

/** Se o celular está conectado agora; muda sozinho quando a internet cai ou volta. */
@Composable
fun rememberOnline(): Boolean {
    val manager = LocalContext.current.getSystemService(ConnectivityManager::class.java)
    val online = remember { mutableStateOf(manager?.activeNetwork != null) }
    DisposableEffect(manager) {
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) { online.value = true }
            override fun onLost(network: Network) { online.value = false }
        }
        val watching = manager != null && runCatching { manager.registerDefaultNetworkCallback(callback) }.isSuccess
        onDispose { if (watching) manager.unregisterNetworkCallback(callback) }
    }
    return online.value
}

/** Leva ao clipe no YouTube. Só aparece com internet. */
@Composable
fun VideoLink(song: Song, onFailed: (String) -> Unit) {
    if (!rememberOnline()) return
    val links = LocalUriHandler.current
    Row(
        Modifier.clip(RoundedCornerShape(6.dp)).clickable(role = Role.Button) { runCatching { links.openUri(videoAddress(song)) }.onFailure { onFailed("Nenhum aplicativo abre o YouTube neste celular.") } }.padding(vertical = 5.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Rounded.SmartDisplay, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.primary)
        Text("Ver clipe no YouTube", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
    }
}

sealed interface ArtistPage {
    data object Loading : ArtistPage
    data object Offline : ArtistPage
    data object NotFound : ArtistPage
    data class Found(val info: ArtistInfo) : ArtistPage
}

sealed interface PhotoState {
    data object Loading : PhotoState
    /** Sem internet: aí vale a capa. */
    data object Offline : PhotoState
    data object NotFound : PhotoState
    data class Found(val photo: ArtistPhoto) : PhotoState
}

/** A capa só entra no lugar da foto do artista quando falta internet. */
internal fun coverInstead(photo: PhotoState, online: Boolean) = photo == PhotoState.Offline || photo !is PhotoState.Found && !online

/** A foto do artista ou o que fica no lugar dela: a capa sem internet e, se ninguém tem a foto, uma silhueta. */
@Composable
internal fun ArtistPicture(artist: String, photo: PhotoState, online: Boolean, cover: String?, modifier: Modifier = Modifier) = Box(modifier) {
    val found = (photo as? PhotoState.Found)?.photo
    Artwork(cover.takeIf { coverInstead(photo, online) }, artist, Modifier.fillMaxSize(), RoundedCornerShape(0.dp), Icons.Rounded.Person, iconSize = 64.dp)
    // Os rostos costumam ficar na parte de cima.
    if (found != null) AsyncImage(found.file, "Foto de $artist", Modifier.fillMaxSize(), alignment = BiasAlignment(0f, -0.75f), contentScale = ContentScale.Crop)
}

/** De quem é o texto, quando não é do nome inteiro que está na página. */
internal fun aboutWhom(artist: String, info: ArtistInfo): String? = when {
    info.work.isNotEmpty() -> "${info.name} aparece no artigo de “${info.work}”"
    comparable(info.name) != comparable(artist) -> "Sobre ${info.name}"
    else -> null
}

/** A mini biografia na página do artista. */
@Composable
fun ArtistAbout(artist: String, page: ArtistPage, onRetry: () -> Unit) {
    var open by rememberSaveable { mutableStateOf(false) }
    val links = LocalUriHandler.current
    val soft = MaterialTheme.colorScheme.onSurfaceVariant
    val body = MaterialTheme.typography.bodyMedium
    Surface(Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 18.dp), shape = RoundedCornerShape(12.dp), color = MaterialTheme.colorScheme.surfaceContainerHigh) {
        Column(Modifier.animateContentSize().padding(16.dp)) {
            when (page) {
                ArtistPage.Loading -> Text("Procurando a biografia…", style = body, color = soft)
                ArtistPage.NotFound -> Text("Nenhum dos acervos pesquisados conhece um artista com este nome.", style = body, color = soft)
                ArtistPage.Offline -> Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Não deu para buscar a biografia agora. Confira a internet.", Modifier.weight(1f), style = body, color = soft)
                    TextButton(onRetry) { Text("Tentar de novo") }
                }
                is ArtistPage.Found -> {
                    val info = page.info
                    val whose = aboutWhom(artist, info)
                    if (whose != null) Text(whose, Modifier.padding(bottom = 4.dp), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                    Text(info.summary.ifEmpty { "Biografia" }, style = MaterialTheme.typography.titleMedium)
                    var long by remember { mutableStateOf(false) }
                    Text(info.text, Modifier.padding(top = 8.dp), maxLines = if (open) Int.MAX_VALUE else 5, overflow = TextOverflow.Ellipsis, onTextLayout = { if (it.hasVisualOverflow) long = true }, style = body, color = soft)
                    FlowRow(Modifier.padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(4.dp), itemVerticalAlignment = Alignment.CenterVertically) {
                        if (long) TextButton({ open = !open }) { Text(if (open) "Mostrar menos" else "Ler mais") }
                        TextButton({ runCatching { links.openUri(info.page) } }) {
                            Text(info.source)
                            Icon(Icons.AutoMirrored.Rounded.OpenInNew, null, Modifier.padding(start = 6.dp).size(16.dp))
                        }
                    }
                    if (info.onlyFacts) Text("Resumo feito com dados da Deezer e do MusicBrainz: não encontramos uma biografia escrita.", style = MaterialTheme.typography.bodySmall, color = soft)
                    if (info.language != "pt") Text(if (info.translated) "Traduzido do inglês pelo celular." else "Este texto só existe em inglês.", style = MaterialTheme.typography.bodySmall, color = soft)
                }
            }
        }
    }
}
