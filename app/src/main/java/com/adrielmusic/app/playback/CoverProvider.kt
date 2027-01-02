package com.adrielmusic.app.playback

import android.content.ContentProvider
import android.content.ContentValues
import android.net.Uri
import android.os.ParcelFileDescriptor
import com.adrielmusic.app.BuildConfig
import java.io.File
import java.io.FileNotFoundException

/**
 * As capas, para a tela do carro: o Android Auto só mostra imagens de um endereço "content://". Só leitura, e só imagens das
 * pastas de capas, cujo nome é uma soma que não dá para adivinhar.
 */
class CoverProvider : ContentProvider() {
    override fun onCreate() = true

    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
        val path = uri.pathSegments
        if (mode != "r" || path.size != 2 || path[0] !in FOLDERS || !NAME.matches(path[1])) throw FileNotFoundException()
        return ParcelFileDescriptor.open(File(File(context!!.filesDir, path[0]), path[1]), ParcelFileDescriptor.MODE_READ_ONLY)
    }

    override fun getType(uri: Uri) = "image/jpeg"
    override fun query(uri: Uri, projection: Array<out String>?, selection: String?, args: Array<out String>?, order: String?) = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun update(uri: Uri, values: ContentValues?, selection: String?, args: Array<out String>?) = 0
    override fun delete(uri: Uri, selection: String?, args: Array<out String>?) = 0

    companion object {
        private val FOLDERS = setOf("artwork", "covers")
        private val NAME = Regex("[0-9a-f]{16,64}\\.jpg")

        fun uriOf(path: String?): Uri? = path?.let(::File)?.takeIf { it.parentFile?.name in FOLDERS && NAME.matches(it.name) }
            ?.let { Uri.parse("content://${BuildConfig.APPLICATION_ID}.capas/${it.parentFile!!.name}/${it.name}") }
    }
}
