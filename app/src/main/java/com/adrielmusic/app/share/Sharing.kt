package com.adrielmusic.app.share

import android.content.ClipData
import android.content.ComponentName
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.annotation.RequiresApi
import androidx.core.content.FileProvider
import java.io.File
import java.io.IOException
import java.io.OutputStream

/** Entrega o cartão a outros apps. Quem publica é sempre o usuário, na tela do outro app. */
class Sharing(private val context: Context) {
    private fun send(packageName: String? = null, type: String = IMAGE) = Intent(Intent.ACTION_SEND).setType(type).setPackage(packageName)
    private fun typeOf(card: Uri) = if (card.path.orEmpty().endsWith(".mp4")) VIDEO else IMAGE

    /** A tela dos Stories do Instagram, se o app estiver instalado e a oferecer. */
    private fun stories(type: String): ComponentName? = context.packageManager.queryIntentActivities(send(INSTAGRAM, type), 0)
        .firstOrNull { it.activityInfo.name.contains("story", ignoreCase = true) }?.activityInfo?.let { ComponentName(it.packageName, it.name) }
    val hasStories = stories(IMAGE) != null
    val hasInstagram = opens(INSTAGRAM)
    val hasWhatsApp = opens(WHATSAPP)
    val canSave = Build.VERSION.SDK_INT >= 29

    private fun opens(packageName: String) = context.packageManager.queryIntentActivities(send(packageName), 0).isNotEmpty()

    /** Sem uma tela própria para vídeos, o Instagram pergunta onde publicar. */
    fun toStories(card: Uri) = stories(typeOf(card)).let { if (it == null) toInstagram(card) else context.startActivity(send(type = typeOf(card)).setComponent(it).with(card)) }
    fun toInstagram(card: Uri) = context.startActivity(send(INSTAGRAM, typeOf(card)).with(card))
    fun toWhatsApp(card: Uri, caption: String) = context.startActivity(send(WHATSAPP, typeOf(card)).with(card).putExtra(Intent.EXTRA_TEXT, caption))
    fun toOthers(card: Uri, caption: String) =
        context.startActivity(Intent.createChooser(send(type = typeOf(card)).with(card).putExtra(Intent.EXTRA_TEXT, caption), "Compartilhar"))

    private fun Intent.with(image: Uri) = apply {
        putExtra(Intent.EXTRA_STREAM, image)
        clipData = ClipData.newRawUri(null, image)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }

    /** Arquivo temporário: só os cartões ficam visíveis para o app escolhido, e os antigos são apagados. */
    fun temporaryFile(card: Bitmap): Uri = address(newFile("png").also { file -> file.outputStream().use { card.compress(Bitmap.CompressFormat.PNG, 100, it) } })

    fun address(file: File): Uri = FileProvider.getUriForFile(context, "${context.packageName}.cartoes", file)

    fun newFile(extension: String): File {
        val folder = File(context.cacheDir, "cartoes").apply { mkdirs() }
        val dayAgo = System.currentTimeMillis() - 86_400_000
        folder.listFiles()?.filter { it.lastModified() < dayAgo }?.forEach { it.delete() }
        return File(folder, "adrielmusic-${System.currentTimeMillis()}.$extension")
    }

    @RequiresApi(29)
    fun saveToGallery(card: Bitmap) =
        save(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, "png", IMAGE, Environment.DIRECTORY_PICTURES) { if (!card.compress(Bitmap.CompressFormat.PNG, 100, it)) throw IOException() }

    @RequiresApi(29)
    fun saveToGallery(video: File) =
        save(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, "mp4", VIDEO, Environment.DIRECTORY_MOVIES) { out -> video.inputStream().use { it.copyTo(out) } }

    @RequiresApi(29)
    private fun save(collection: Uri, extension: String, type: String, folder: String, write: (OutputStream) -> Unit) {
        val resolver = context.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, "AdrielMusic ${System.currentTimeMillis()}.$extension")
            put(MediaStore.MediaColumns.MIME_TYPE, type)
            put(MediaStore.MediaColumns.RELATIVE_PATH, "$folder/AdrielMusic")
        }
        val uri = resolver.insert(collection, values) ?: throw IOException()
        try {
            resolver.openOutputStream(uri)!!.use(write)
        } catch (e: Exception) {
            resolver.delete(uri, null, null)
            throw e
        }
    }

    private companion object {
        const val INSTAGRAM = "com.instagram.android"
        const val WHATSAPP = "com.whatsapp"
        const val IMAGE = "image/png"
        const val VIDEO = "video/mp4"
    }
}
