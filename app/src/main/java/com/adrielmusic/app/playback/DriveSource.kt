package com.adrielmusic.app.playback

import android.content.Context
import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.PlaybackException
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSourceException
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.DefaultDataSource
import com.adrielmusic.app.drive.AUTHORITY
import com.adrielmusic.app.drive.DriveCache
import com.adrielmusic.app.drive.DriveSongs
import java.io.IOException

/**
 * Lê as músicas para tocar. Nas do Drive, escolhe entre a original e a versão compactada uma só vez por reprodução: trocar de
 * arquivo no meio, ao avançar ou voltar, estragaria o som. Com [waits] falso, usa o que já está no celular.
 */
@OptIn(UnstableApi::class)
class DriveSource(private val drive: DriveSongs, private val waits: Boolean, private val inner: DataSource) : DataSource by inner {
    private var small: Boolean? = null

    override fun open(spec: DataSpec): Long {
        if (spec.uri.authority != AUTHORITY) return inner.open(spec)
        val id = DriveCache.idOf(spec.uri.toString())
        val file = try {
            drive.toPlay(id, small, waits)
        } catch (e: IOException) {
            throw DataSourceException(e, PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND)
        }
        small = DriveCache.isSmall(file)
        return inner.open(spec.withUri(Uri.fromFile(file)))
    }

    // A delegação não cobre os métodos com corpo na interface.
    override fun getResponseHeaders(): Map<String, List<String>> = inner.responseHeaders

    class Factory(context: Context, private val drive: DriveSongs, private val waits: Boolean = true) : DataSource.Factory {
        private val inner = DefaultDataSource.Factory(context)
        override fun createDataSource() = DriveSource(drive, waits, inner.createDataSource())
    }
}
