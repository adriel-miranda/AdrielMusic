package com.adrielmusic.app.ui

import android.content.ActivityNotFoundException
import android.graphics.Bitmap
import android.graphics.Matrix
import android.net.Uri
import android.view.TextureView
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Chat
import androidx.compose.material.icons.rounded.AddCircleOutline
import androidx.compose.material.icons.rounded.AddPhotoAlternate
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.PhotoCamera
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.StickyNote2
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import androidx.media3.exoplayer.ExoPlayer
import coil.compose.AsyncImage
import coil.imageLoader
import coil.request.ImageRequest
import coil.request.SuccessResult
import coil.size.Scale
import com.adrielmusic.app.online.ArtistPhoto
import com.adrielmusic.app.share.Backdrop
import com.adrielmusic.app.share.CARD_HEIGHT
import com.adrielmusic.app.share.CARD_WIDTH
import com.adrielmusic.app.share.CardPart
import com.adrielmusic.app.share.CardStyle
import com.adrielmusic.app.share.DRIFT_MS
import com.adrielmusic.app.share.LyricsShare
import com.adrielmusic.app.share.ShareContent
import com.adrielmusic.app.share.ShareVideo
import com.adrielmusic.app.share.Sharing
import com.adrielmusic.app.share.SongShare
import com.adrielmusic.app.share.TopShare
import com.adrielmusic.app.share.artwork
import com.adrielmusic.app.share.cardColor
import com.adrielmusic.app.share.drawCard
import com.adrielmusic.app.share.drift
import com.adrielmusic.app.share.loadArtwork
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import kotlin.math.max

/** A foto ou o vídeo que a pessoa escolheu para o fundo. */
private class OwnBackdrop(val uri: Uri, val isVideo: Boolean, val image: Backdrop?)

/** O cartão desenhado: pronto em [whole] ou, quando o fundo se mexe, em duas partes. */
private class DrawnCard(val style: CardStyle, val whole: Bitmap?, val back: Bitmap?, val front: Bitmap?, val video: Uri?)

/** Prévia do cartão, escolha do fundo e para onde enviar. */
@Composable
fun ShareSheet(content: ShareContent, say: (String) -> Unit, photoOf: suspend (String) -> ArtistPhoto? = { null }, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val sharing = remember { Sharing(context) }
    val scope = rememberCoroutineScope()
    /** Artistas em vez de músicas, ou a letra com a tradução. */
    var alternate by remember { mutableStateOf((content as? LyricsShare)?.hasTranslation == true) }
    val artwork = content.artwork(alternate)
    val photo by produceState<ArtistPhoto?>(null, content) {
        val artist = (content as? SongShare)?.artist ?: (content as? LyricsShare)?.artist
        if (artist != null) value = photoOf(artist)
    }
    var own by remember { mutableStateOf<OwnBackdrop?>(null) }
    var chosen by remember { mutableStateOf<CardStyle?>(null) }
    val styles = CardStyle.entries.filter {
        when (it) {
            CardStyle.PHOTO -> photo != null
            CardStyle.MOVING, CardStyle.COVER -> artwork != null
            CardStyle.PAPER -> content is SongShare
            else -> true
        }
    }
    val start = if (content is SongShare) styles.first() else if (artwork != null) CardStyle.COVER else CardStyle.PURPLE
    val style = chosen?.takeIf { it in styles && (it != CardStyle.OWN || own != null) } ?: start
    val card by produceState<DrawnCard?>(null, content, style, alternate, photo, own) {
        value = withContext(Dispatchers.Default) {
            val backdrop = when (style) {
                CardStyle.PHOTO -> photo?.let { p -> loadArtwork(p.file.path, 1400)?.let { Backdrop(it, p.credit) } }
                CardStyle.MOVING -> artwork?.let { path -> loadArtwork(path, 1400)?.let { Backdrop(it) } }
                CardStyle.OWN -> own?.image
                else -> null
            }
            fun part(part: CardPart) = drawCard(context, content, style, alternate, backdrop, part)
            val video = own?.takeIf { style == CardStyle.OWN && it.isVideo }?.uri
            when {
                video != null -> DrawnCard(style, null, null, part(CardPart.FRONT), video)
                style.moves && backdrop != null -> DrawnCard(style, null, part(CardPart.BACK), part(CardPart.FRONT), null)
                else -> DrawnCard(style, part(CardPart.ALL), null, null, null)
            }
        }
    }

    /** Aparece dentro da aba: um aviso comum ficaria atrás dela. */
    var problem by remember { mutableStateOf<String?>(null) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) scope.launch {
            val isVideo = context.contentResolver.getType(uri).orEmpty().startsWith("video/")
            val image = if (isVideo) null else context.readPicture(uri)
            if (isVideo || image != null) { own = OwnBackdrop(uri, isVideo, image); chosen = CardStyle.OWN } else problem = "Não foi possível abrir essa foto."
        }
    }
    fun choose(style: CardStyle) {
        problem = null
        if (style == CardStyle.OWN) picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo)) else chosen = style
    }

    var working by remember { mutableStateOf<Job?>(null) }
    var progress by remember { mutableFloatStateOf(0f) }
    fun withCard(action: suspend (DrawnCard, File?) -> Unit) {
        val ready = card?.takeIf { it.style == style } ?: return
        if (working?.isActive == true) return
        progress = 0f
        problem = null
        working = scope.launch {
            try {
                val video = ready.front?.let { front ->
                    val back = ready.back?.let { back -> withContext(Dispatchers.IO) { sharing.newFile("jpg").also { file -> file.outputStream().use { back.compress(Bitmap.CompressFormat.JPEG, 92, it) } } } }
                    try {
                        sharing.newFile("mp4").also { ShareVideo(context).make(ready.video ?: Uri.fromFile(back!!), ready.video != null, front, it) { done -> progress = done } }
                    } finally {
                        back?.delete()
                    }
                }
                action(ready, video)
                onDismiss()
            } catch (e: CancellationException) {
                throw e
            } catch (_: ActivityNotFoundException) {
                say(if (ready.whole == null) "Esse app não aceitou o vídeo." else "Esse app não aceitou a imagem.")
                onDismiss()
            } catch (_: Exception) {
                problem = if (ready.whole == null) "Não foi possível criar o vídeo neste celular. Tente a cor lisa ou o degradê, que são imagens." else "Não foi possível criar a imagem. Veja se há espaço livre no celular."
            } finally {
                working = null
            }
        }
    }
    fun open(action: (Uri) -> Unit) = withCard { ready, video -> action(video?.let(sharing::address) ?: withContext(Dispatchers.IO) { sharing.temporaryFile(ready.whole!!) }) }

    Sheet(onDismiss) {
        Box(Modifier.fillMaxWidth().padding(bottom = 12.dp), contentAlignment = Alignment.Center) {
            val shape = Modifier.height(330.dp).aspectRatio(CARD_WIDTH / CARD_HEIGHT.toFloat()).clip(RoundedCornerShape(16.dp))
            Box(shape.background(MaterialTheme.colorScheme.surfaceContainerHighest)) {
                card?.let { c ->
                    c.video?.let { VideoBackdrop(it) }
                    c.back?.let { MovingBackdrop(it) }
                    Image((c.whole ?: c.front!!).asImageBitmap(), "Prévia do cartão", Modifier.fillMaxSize())
                }
            }
        }
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            styles.forEach { Swatch(it, it == style, artwork, photo?.file, own) { choose(it) } }
        }
        val moving = card?.whole == null && (style.moves || style == CardStyle.OWN)
        Text(
            style.label + when {
                style == CardStyle.OWN && own?.isVideo == true -> ". Vídeo sem som, com até 15 segundos."
                moving -> ". Vira um vídeo de ${DRIFT_MS / 1000} segundos, sem som."
                else -> ""
            },
            Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center,
        )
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
        problem?.let { Text(it, Modifier.padding(horizontal = 24.dp, vertical = 6.dp), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error) }
        val busy = working != null
        if (busy && moving) {
            Text("Preparando o vídeo… ${(progress * 100).toInt()}%", Modifier.padding(horizontal = 24.dp, vertical = 6.dp), style = MaterialTheme.typography.bodyMedium)
            LinearProgressIndicator({ progress }, Modifier.fillMaxWidth().padding(horizontal = 24.dp))
        }
        if (sharing.hasStories) SheetAction(Icons.Rounded.AddCircleOutline, "Stories do Instagram", enabled = !busy) { open(sharing::toStories) }
        if (sharing.hasInstagram) SheetAction(Icons.Rounded.PhotoCamera, "Instagram", "Escolha entre publicação e mensagem", !busy) { open(sharing::toInstagram) }
        if (sharing.hasWhatsApp) SheetAction(Icons.AutoMirrored.Rounded.Chat, "WhatsApp", "Status ou uma conversa", !busy) { open { sharing.toWhatsApp(it, content.caption) } }
        SheetAction(Icons.Rounded.Share, "Outros apps", enabled = !busy) { open { sharing.toOthers(it, content.caption) } }
        if (sharing.canSave) SheetAction(Icons.Rounded.Download, "Salvar na galeria", enabled = !busy) {
            withCard { ready, video ->
                withContext(Dispatchers.IO) { if (android.os.Build.VERSION.SDK_INT >= 29) { if (video != null) sharing.saveToGallery(video) else sharing.saveToGallery(ready.whole!!) } }
                say(if (video != null) "Vídeo salvo na galeria." else "Imagem salva na galeria.")
            }
        }
    }
}

/** Um fundo para escolher, mostrado como ele é. */
@Composable
private fun Swatch(style: CardStyle, selected: Boolean, artwork: String?, photo: File?, own: OwnBackdrop?, onClick: () -> Unit) {
    val main = remember(artwork) { Color(cardColor(artwork)) }
    val back = when (style) {
        CardStyle.SOLID -> Brush.linearGradient(listOf(main, main))
        CardStyle.GRADIENT -> Brush.verticalGradient(listOf(main, Color(0xFF0A070C)))
        CardStyle.PAPER -> Brush.linearGradient(listOf(Color(0xFFF7F3E9), Color(0xFFF7F3E9)))
        CardStyle.PURPLE -> Brush.linearGradient(listOf(Color(0xFF4B1BFF), Color(0xFF7A1CFF), Color(0xFF2A0A5E)))
        CardStyle.DARK -> Brush.linearGradient(listOf(Color(0xFF1B0A38), Color(0xFF07030F)))
        else -> MaterialTheme.colorScheme.surfaceContainerHighest.let { Brush.linearGradient(listOf(it, it)) }
    }
    Box(
        Modifier.size(48.dp).border(2.dp, if (selected) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.outlineVariant, CircleShape).padding(4.dp).clip(CircleShape).background(back)
            .selectable(selected, role = Role.RadioButton, onClick = onClick).semantics { contentDescription = style.label },
        contentAlignment = Alignment.Center,
    ) {
        when (style) {
            CardStyle.PHOTO -> AsyncImage(photo, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            CardStyle.MOVING -> AsyncImage(artwork?.let(::File), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            CardStyle.COVER -> remember(artwork) { artwork?.let { loadArtwork(it, 32) }?.let { Bitmap.createScaledBitmap(it, 3, 3, true).asImageBitmap() } }?.let { Image(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
            CardStyle.PAPER -> Icon(Icons.Rounded.StickyNote2, null, Modifier.size(20.dp), tint = Color(0xFF17131A))
            CardStyle.OWN -> own?.image?.let { Image(it.picture.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) } ?: Icon(Icons.Rounded.AddPhotoAlternate, null, Modifier.size(20.dp))
            else -> {}
        }
    }
}

/** O mesmo passeio que o vídeo terá. */
@Composable
private fun MovingBackdrop(picture: Bitmap) {
    val turn by rememberInfiniteTransition(label = "fundo").animateFloat(0f, 1f, infiniteRepeatable(tween(DRIFT_MS, easing = LinearEasing)), label = "volta")
    Image(picture.asImageBitmap(), null, Modifier.fillMaxSize().graphicsLayer {
        val d = drift(turn)
        scaleX = d.scale
        scaleY = d.scale
        translationX = d.x * size.width / 2
        translationY = -d.y * size.height / 2
    })
}

/** O vídeo escolhido, sem som e repetindo, cortado como ficará no cartão. */
@Composable
private fun VideoBackdrop(uri: Uri) {
    val context = LocalContext.current
    val player = remember(uri) {
        ExoPlayer.Builder(context).build().apply {
            volume = 0f
            repeatMode = Player.REPEAT_MODE_ONE
            setMediaItem(MediaItem.Builder().setUri(uri).setClippingConfiguration(MediaItem.ClippingConfiguration.Builder().setEndPositionMs(ShareVideo.LONGEST_MS).build()).build())
            prepare()
            play()
        }
    }
    var video by remember(uri) { mutableStateOf(VideoSize.UNKNOWN) }
    DisposableEffect(player) {
        player.addListener(object : Player.Listener { override fun onVideoSizeChanged(videoSize: VideoSize) { video = videoSize } })
        onDispose { player.release() }
    }
    AndroidView({ TextureView(it) }, Modifier.fillMaxSize()) { view ->
        player.setVideoTextureView(view)
        if (video.width > 0 && video.height > 0) view.post {
            // A tela estica o vídeo; aqui ele volta à proporção certa, cobrindo tudo.
            val scale = max(view.width / (video.width * video.pixelWidthHeightRatio), view.height / video.height.toFloat())
            view.setTransform(Matrix().apply { setScale(video.width * video.pixelWidthHeightRatio * scale / view.width, video.height * scale / view.height, view.width / 2f, view.height / 2f) })
        }
    }
}

/** Abre a foto já na posição certa e perto do tamanho do cartão. */
private suspend fun android.content.Context.readPicture(uri: Uri): Backdrop? {
    val request = ImageRequest.Builder(this).data(uri).size(CARD_WIDTH, CARD_HEIGHT).scale(Scale.FILL).allowHardware(false).build()
    val drawable = (imageLoader.execute(request) as? SuccessResult)?.drawable
    return (drawable as? android.graphics.drawable.BitmapDrawable)?.bitmap?.let { Backdrop(it) }
}
