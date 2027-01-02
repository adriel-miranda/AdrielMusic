package com.adrielmusic.app.ui

import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Category
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.Tv
import androidx.compose.material.icons.rounded.ContentCut
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Share
import android.content.Intent
import android.content.pm.PackageManager
import android.content.ClipboardManager
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.automirrored.rounded.PlaylistPlay
import androidx.compose.material.icons.automirrored.rounded.PlaylistAddCheck
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.AudioFile
import androidx.compose.material.icons.rounded.CloudDownload
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material.icons.rounded.RemoveCircleOutline
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import coil.compose.AsyncImage
import com.adrielmusic.app.data.GenreHint
import com.adrielmusic.app.drive.lacksOriginal
import com.adrielmusic.app.data.KeptOffline
import androidx.compose.material.icons.rounded.DownloadForOffline
import androidx.compose.material.icons.rounded.OfflinePin
import com.adrielmusic.app.data.LanguageState
import com.adrielmusic.app.data.languageName
import com.adrielmusic.app.data.MusicRepository
import com.adrielmusic.app.data.PlaylistSummary
import com.adrielmusic.app.data.SongList
import com.adrielmusic.app.online.spotifyLink
import com.adrielmusic.app.data.Song

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun Sheet(onDismiss: () -> Unit, content: @Composable () -> Unit) {
    ModalBottomSheet(
        onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
    ) {
        Column(Modifier.verticalScroll(rememberScrollState()).navigationBarsPadding().padding(bottom = 12.dp)) { content() }
    }
}

@Composable
fun SheetAction(icon: ImageVector, text: String, detail: String? = null, enabled: Boolean = true, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(enabled, onClick = onClick).padding(horizontal = 24.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, tint = MaterialTheme.colorScheme.primary)
        Column(Modifier.padding(start = 20.dp)) {
            Text(text, style = MaterialTheme.typography.bodyLarge)
            if (detail != null) {
                Text(detail, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

/** Em qual playlist o menu foi aberto, para oferecer ordenar e retirar. */
data class PlaylistContext(val playlistId: Long)
data class MenuTarget(val song: Song, val playlist: PlaylistContext? = null, val fromPlayer: Boolean = false)

@Composable
fun SongMenu(
    target: MenuTarget, vm: MusicViewModel, onDismiss: () -> Unit, onAddToPlaylist: (Song) -> Unit,
    onOpenArtist: (Song) -> Unit, onOpenAlbum: (Song) -> Unit, onRemove: (Song) -> Unit,
    onShare: (Song) -> Unit, onSleep: () -> Unit, onEqualizer: () -> Unit, onEdit: (Song) -> Unit, onGenre: (Song) -> Unit, onLanguage: (Song) -> Unit, onTrim: (Song) -> Unit, onTv: () -> Unit, onSimilar: (Song) -> Unit,
) {
    val song = target.song
    fun action(block: () -> Unit): () -> Unit = { onDismiss(); block() }
    Sheet(onDismiss) {
        Row(Modifier.padding(start = 24.dp, end = 24.dp, bottom = 14.dp), verticalAlignment = Alignment.CenterVertically) {
            Artwork(song.artworkPath, song.albumKeyOrTitle(), Modifier.size(52.dp))
            Column(Modifier.padding(start = 14.dp)) {
                Text(song.title, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleMedium)
                Text(
                    "${song.displayArtist} · ${song.displayAlbum}", maxLines = 1, overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        if (target.fromPlayer) {
            SheetAction(Icons.Rounded.Bedtime, "Timer para dormir", sleepTimerText(vm.sleepTimer), onClick = action(onSleep))
            SheetAction(Icons.Rounded.GraphicEq, "Equalizador", onClick = action(onEqualizer))
            SheetAction(Icons.Rounded.Tv, "Ver na televisão", onClick = action(onTv))
        }
        SheetAction(Icons.Rounded.Share, "Compartilhar", onClick = action { onShare(song) })
        SheetAction(Icons.AutoMirrored.Rounded.PlaylistPlay, "Tocar a seguir", onClick = action { vm.playNext(song) })
        SheetAction(Icons.AutoMirrored.Rounded.QueueMusic, "Adicionar à fila", onClick = action { vm.addToQueue(song) })
        SheetAction(Icons.AutoMirrored.Rounded.PlaylistAdd, "Adicionar a uma playlist", onClick = action { onAddToPlaylist(song) })
        SheetAction(Icons.Rounded.AutoAwesome, "Parecidas com esta", "Uma playlist pronta com o que você já tem", onClick = action { onSimilar(song) })
        val driveSettings by vm.settings.collectAsStateWithLifecycle()
        val keptItems by vm.keptItems.collectAsStateWithLifecycle()
        if (driveSettings.driveAccount.isNotEmpty()) {
            val item = KeptOffline.song(song.fileKey)
            val kept = item in keptItems
            SheetAction(
                if (kept) Icons.Rounded.OfflinePin else Icons.Rounded.DownloadForOffline, if (kept) "Não manter mais offline" else "Manter offline",
                when {
                    kept -> if (song.lacksOriginal) "A original ainda vai baixar no Wi-Fi" else "No celular, com a qualidade original"
                    song.lacksOriginal -> "Baixa de novo do Google Drive, com a qualidade original"
                    else -> "Fica sempre no celular, com a qualidade original"
                }, onClick = action { vm.keepOffline(song, !kept) },
            )
        }
        SheetAction(
            if (song.isFavorite) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
            if (song.isFavorite) "Tirar dos favoritos" else "Favoritar", onClick = action { vm.toggleFavorite(song) },
        )
        target.playlist?.let { p ->
            SheetAction(
                Icons.Rounded.RemoveCircleOutline, "Tirar desta playlist",
                onClick = action { vm.removeFromPlaylist(p.playlistId, song) },
            )
        }
        SheetAction(Icons.Rounded.Edit, "Editar informações", onClick = action { onEdit(song) })
        SheetAction(Icons.Rounded.Category, "Gênero", song.genre.ifEmpty { "Escolher" } + if (song.genreHint == GenreHint.GUESS) " (palpite da IA)" else "", onClick = action { onGenre(song) })
        SheetAction(Icons.Rounded.Language, "Idioma", (if (song.language.isEmpty()) "Escolher" else languageName(song.language)) + if (song.language.isNotEmpty() && song.languageState == LanguageState.GUESS) " (deduzido)" else "", onClick = action { onLanguage(song) })
        SheetAction(Icons.Rounded.ContentCut, "Cortar música", if (song.isTrimmed) "Tocando só um trecho" else null, onClick = action { onTrim(song) })
        val (karaoke, karaokeDetail) = vm.karaoke.describe(song)
        SheetAction(Icons.Rounded.Mic, karaoke, karaokeDetail, onClick = action { vm.karaoke.act(song, vm::say) })
        SheetAction(Icons.Rounded.Person, "Ver artista", onClick = action { onOpenArtist(song) })
        SheetAction(Icons.Rounded.Album, "Ver álbum", onClick = action { onOpenAlbum(song) })
        SheetAction(Icons.Rounded.Delete, "Remover da biblioteca", onClick = action { onRemove(song) })
    }
}

@Composable
fun AddToPlaylistSheet(
    playlists: List<PlaylistSummary>, /** As que já têm a música; nulo enquanto confere. */ inside: Set<Long>?, onDismiss: () -> Unit, onCreate: () -> Unit, onPick: (PlaylistSummary) -> Unit,
) = Sheet(onDismiss) {
    val already = playlists.filter { it.id in inside.orEmpty() }
    Text("Adicionar à playlist", Modifier.padding(horizontal = 24.dp), style = MaterialTheme.typography.titleLarge)
    if (already.isNotEmpty()) {
        Text(
            "Já está em " + already.map { "“${it.name}”" }.let { if (it.size == 1) it[0] else it.dropLast(1).joinToString(", ") + " e " + it.last() } + ".",
            Modifier.padding(start = 24.dp, end = 24.dp, top = 4.dp), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary,
        )
    }
    SheetAction(Icons.Rounded.Add, "Nova playlist", onClick = onCreate)
    if (inside != null) playlists.forEach {
        if (it.id in inside) SheetAction(Icons.Rounded.CheckCircle, it.name, "Já está nesta playlist · ${songCount(it.songCount)}", enabled = false) {}
        else SheetAction(Icons.AutoMirrored.Rounded.QueueMusic, it.name, songCount(it.songCount)) { onPick(it) }
    }
}

@Composable
fun NameDialog(title: String, confirm: String, initial: String = "", onDismiss: () -> Unit, onConfirm: (String) -> Unit) {
    var name by rememberSaveable { mutableStateOf(initial) }
    val focus = remember { FocusRequester() }
    fun submit() { if (name.isNotBlank()) { onConfirm(name); onDismiss() } }
    AlertDialog(
        onDismiss,
        title = { Text(title) },
        text = {
            OutlinedTextField(
                name, { name = it.take(60) }, Modifier.focusRequester(focus), label = { Text("Nome da playlist") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions { submit() },
            )
            LaunchedEffect(Unit) { focus.requestFocus() }
        },
        confirmButton = { TextButton({ submit() }, enabled = name.isNotBlank()) { Text(confirm) } },
        dismissButton = { TextButton(onDismiss) { Text("Cancelar") } },
    )
}

/** Recebe o link colado aqui ou vindo do botão Compartilhar do Spotify. */
@Composable
fun SpotifyDialog(initial: String, onDismiss: () -> Unit, onRead: (String) -> Unit) = LinkDialog(
    "Link do Spotify", "Playlist, álbum ou música", initial, { spotifyLink(it) != null }, "Este não é um link de música, álbum ou playlist do Spotify.",
    "Cria uma playlist na mesma ordem, com as músicas que você já tem no celular. Nada é baixado.", "Ler lista", onDismiss, onRead,
)

@Composable
private fun LinkDialog(
    title: String, label: String, initial: String, isValid: (String) -> Boolean, error: String, hint: String, confirm: String,
    onDismiss: () -> Unit, onConfirm: (String) -> Unit,
) {
    var link by rememberSaveable { mutableStateOf(initial) }
    val clipboard = LocalContext.current.getSystemService(ClipboardManager::class.java)
    val valid = isValid(link)
    fun submit() { if (valid) { onConfirm(link); onDismiss() } }
    AlertDialog(
        onDismiss,
        title = { Text(title) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                OutlinedTextField(
                    link, { link = it.take(2_000) }, Modifier.fillMaxWidth(), label = { Text(label) }, singleLine = true,
                    isError = link.isNotBlank() && !valid,
                    supportingText = {
                        Text(if (link.isNotBlank() && !valid) error else hint)
                    },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions { submit() },
                )
                TextButton({ clipboard?.primaryClip?.getItemAt(0)?.text?.let { link = it.toString().trim().take(2_000) } }) { Text("Colar") }
            }
        },
        confirmButton = { TextButton(::submit, enabled = valid) { Text(confirm) } },
        dismissButton = { TextButton(onDismiss) { Text("Cancelar") } },
    )
}

@Composable
fun ConfirmDialog(title: String, text: String, confirm: String, onDismiss: () -> Unit, onConfirm: () -> Unit) = AlertDialog(
    onDismiss,
    title = { Text(title) },
    text = { Text(text) },
    confirmButton = { TextButton({ onConfirm(); onDismiss() }) { Text(confirm) } },
    dismissButton = { TextButton(onDismiss) { Text("Cancelar") } },
)

/** Nome e capa da playlist. A imagem vem do seletor de fotos do Android, que não exige permissão. */
@Composable
fun EditPlaylistDialog(
    playlist: PlaylistSummary, onDismiss: () -> Unit, onSave: (name: String, newCover: Uri?, removeCover: Boolean) -> Unit,
) {
    var name by rememberSaveable { mutableStateOf(playlist.name) }
    var picked by rememberSaveable { mutableStateOf<Uri?>(null) }
    var removed by rememberSaveable { mutableStateOf(false) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) {
        if (it != null) { picked = it; removed = false }
    }
    fun pick() = picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
    AlertDialog(
        onDismiss,
        title = { Text("Editar playlist") },
        text = {
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()), horizontalAlignment = Alignment.CenterHorizontally) {
                Box(Modifier.size(132.dp).clip(RoundedCornerShape(14.dp)).clickable(onClickLabel = "Escolher capa", onClick = ::pick)) {
                    Artwork(
                        if (removed) playlist.songArtworkPath else playlist.artworkPath, playlist.name, Modifier.fillMaxSize(),
                        icon = Icons.AutoMirrored.Rounded.QueueMusic, iconSize = 44.dp,
                    )
                    picked?.let { AsyncImage(it, "Capa escolhida", Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
                }
                Row {
                    TextButton(::pick) { Text("Escolher capa") }
                    if (picked != null || (playlist.coverPath != null && !removed)) {
                        TextButton({ picked = null; removed = playlist.coverPath != null }) { Text("Tirar capa") }
                    }
                }
                OutlinedTextField(
                    name, { name = it.take(60) }, label = { Text("Nome da playlist") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Done),
                )
            }
        },
        confirmButton = { TextButton({ onSave(name, picked, removed); onDismiss() }, enabled = name.isNotBlank()) { Text("Salvar") } },
        dismissButton = { TextButton(onDismiss) { Text("Cancelar") } },
    )
}

/** Ações de importação, já ligadas ao seletor de arquivos e ao pedido de permissão. */
class ImportActions(val pickFiles: () -> Unit, val scanDevice: () -> Unit, val pickList: () -> Unit)

@Composable
fun rememberImportActions(vm: MusicViewModel, onList: (SongList) -> Unit): ImportActions {
    val context = LocalContext.current
    var showDenied by rememberSaveable { mutableStateOf(false) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments(), vm::importFiles)
    val listPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { if (it != null) vm.readSongList(it, onList) }
    val permission = MusicRepository.AUDIO_PERMISSION
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) vm.scanDevice() else showDenied = true
    }
    if (showDenied) {
        AlertDialog(
            { showDenied = false },
            title = { Text("Sem acesso às músicas") },
            text = { Text("Para procurar sozinho, o AdrielMusic precisa da permissão de música e áudio. Você também pode escolher os arquivos sem dar essa permissão.") },
            confirmButton = {
                TextButton({
                    showDenied = false
                    context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null)))
                }) { Text("Abrir configurações") }
            },
            dismissButton = { TextButton({ showDenied = false }) { Text("Agora não") } },
        )
    }
    return ImportActions(
        pickFiles = {
            runCatching { picker.launch(arrayOf("audio/*", "application/ogg", "application/x-flac")) }
                .onFailure { vm.say("Este aparelho não tem um seletor de arquivos.") }
        },
        scanDevice = {
            if (ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED) vm.scanDevice()
            else ask.launch(permission)
        },
        pickList = {
            runCatching { listPicker.launch(arrayOf("text/*", "application/xhtml+xml", "application/vnd.ms-excel", "application/octet-stream")) }
                .onFailure { vm.say("Este aparelho não tem um seletor de arquivos.") }
        },
    )
}

@Composable
fun ImportSheet(actions: ImportActions, onOnline: () -> Unit, onSpotify: () -> Unit, onDismiss: () -> Unit) = Sheet(onDismiss) {
    Text("Adicionar músicas", Modifier.padding(start = 24.dp, bottom = 8.dp), style = MaterialTheme.typography.titleLarge)
    SheetAction(Icons.Rounded.AudioFile, "Escolher arquivos", "Selecione uma ou várias músicas") { onDismiss(); actions.pickFiles() }
    SheetAction(Icons.Rounded.PhoneAndroid, "Buscar no celular", "Encontra todas as músicas de uma vez") { onDismiss(); actions.scanDevice() }
    SheetAction(Icons.Rounded.CloudDownload, "Baixar da internet", "Músicas gratuitas ou de um site") { onDismiss(); onOnline() }
    SheetAction(Icons.Rounded.Link, "Link do Spotify", "Monta a playlist com as músicas que você já tem") { onDismiss(); onSpotify() }
    SheetAction(Icons.AutoMirrored.Rounded.PlaylistAddCheck, "Importar lista", "De um arquivo HTML, CSV ou de texto") { onDismiss(); actions.pickList() }
}
