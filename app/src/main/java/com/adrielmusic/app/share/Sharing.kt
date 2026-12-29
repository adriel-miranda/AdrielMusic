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

/** Entrega o cartão a outros apps. Quem publica é sempre o usuário, na tela do outro app. */
class Sharing(private val context: Context) {
    private fun send(packageName: String? = null) = Intent(Intent.ACTION_SEND).setType("image/png").setPackage(packageName)

    /** A tela dos Stories do Instagram, se o app estiver instalado e a oferecer. */
    private val stories: ComponentName? = context.packageManager.queryIntentActivities(send(INSTAGRAM), 0)
        .firstOrNull { it.activityInfo.name.contains("story", ignoreCase = true) }?.activityInfo?.let { ComponentName(it.packageName, it.name) }
    val hasStories get() = stories != null
    val hasInstagram = opens(INSTAGRAM)
    val hasWhatsApp = opens(WHATSAPP)
    val canSave = Build.VERSION.SDK_INT >= 29

    private fun opens(packageName: String) = context.packageManager.queryIntentActivities(send(packageName), 0).isNotEmpty()

    fun toStories(image: Uri) = context.startActivity(send().setComponent(stories).with(image))
    fun toInstagram(image: Uri) = context.startActivity(send(INSTAGRAM).with(image))
    fun toWhatsApp(image: Uri, caption: String) = context.startActivity(send(WHATSAPP).with(image).putExtra(Intent.EXTRA_TEXT, caption))
    fun toOthers(image: Uri, caption: String) =
        context.startActivity(Intent.createChooser(send().with(image).putExtra(Intent.EXTRA_TEXT, caption), "Compartilhar"))

    private fun Intent.with(image: Uri) = apply {
        putExtra(Intent.EXTRA_STREAM, image)
        clipData = ClipData.newRawUri(null, image)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }

    /** Arquivo temporário: só os cartões ficam visíveis para o app escolhido, e os antigos são apagados. */
    fun temporaryFile(card: Bitmap): Uri {
        val folder = File(context.cacheDir, "cartoes").apply { mkdirs() }
        val dayAgo = System.currentTimeMillis() - 86_400_000
        folder.listFiles()?.filter { it.lastModified() < dayAgo }?.forEach { it.delete() }
        val file = File(folder, "adrielmusic-${System.currentTimeMillis()}.png")
        file.outputStream().use { card.compress(Bitmap.CompressFormat.PNG, 100, it) }
        return FileProvider.getUriForFile(context, "${context.packageName}.cartoes", file)
    }

    @RequiresApi(29)
    fun saveToGallery(card: Bitmap) {
        val resolver = context.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, "AdrielMusic ${System.currentTimeMillis()}.png")
            put(MediaStore.Images.Media.MIME_TYPE, "image/png")
            put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/AdrielMusic")
        }
        val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values) ?: throw IOException()
        try {
            resolver.openOutputStream(uri)!!.use { if (!card.compress(Bitmap.CompressFormat.PNG, 100, it)) throw IOException() }
        } catch (e: Exception) {
            resolver.delete(uri, null, null)
            throw e
        }
    }

    private companion object {
        const val INSTAGRAM = "com.instagram.android"
        const val WHATSAPP = "com.whatsapp"
    }
}
