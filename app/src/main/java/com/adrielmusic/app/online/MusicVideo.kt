package com.adrielmusic.app.online

import android.net.Uri
import com.adrielmusic.app.data.Song
import com.adrielmusic.app.data.TitleKey

/** O vídeo de onde a música veio ou, para as outras, a pesquisa do clipe dela no YouTube. */
fun videoAddress(song: Song): String {
    val source = song.fileKey.substringAfter("download|", "")
    if (Regex("https://(www\\.|m\\.|music\\.)?(youtube\\.com/watch|youtu\\.be/).*").matches(source)) return source
    val words = listOf(song.artist, TitleKey(song.title).display, "clipe").filter { it.isNotBlank() }.joinToString(" ")
    return "https://www.youtube.com/results?search_query=" + Uri.encode(words)
}
