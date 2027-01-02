package com.adrielmusic.app.floating

import androidx.media3.common.Player
import com.adrielmusic.app.AdrielMusicApp
import com.adrielmusic.app.data.LyricLine
import com.adrielmusic.app.data.lineAt
import com.adrielmusic.app.data.parseLrc
import com.adrielmusic.app.online.LyricsTranslation
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/** O verso de agora e, com a tradução ligada, o português dele. */
data class CapsuleVerse(val text: String, val translation: String?)

/** Numa parte sem canto, o último verso não fica parado na tela. */
private const val LONGEST_VERSE_MS = 10_000

internal fun verseNow(lines: List<LyricLine>, translations: Map<String, String>, positionMs: Long): CapsuleVerse? {
    val line = lines.getOrNull(lines.lineAt(positionMs)) ?: return null
    if (line.text.isBlank() || positionMs - line.timeMs > LONGEST_VERSE_MS) return null
    return CapsuleVerse(line.text, translations[line.text.trim()]?.takeIf { it.isNotBlank() && !it.equals(line.text, ignoreCase = true) })
}

/** Acompanha a música e diz o verso de cada momento. Roda enquanto o cartão está aberto. */
@kotlin.OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
internal suspend fun followLyrics(app: AdrielMusicApp, player: Player, songId: kotlinx.coroutines.flow.Flow<Long?>, show: (CapsuleVerse?) -> Unit) {
    val dao = app.repository.dao
    val wanted = app.settings.settings.map { Triple(it.capsuleLyrics, it.translateLyrics, it.liveLyrics) }.distinctUntilChanged()
    val song = songId.distinctUntilChanged().flatMapLatest { id -> id?.let(dao::watchSong) ?: flowOf(null) }.distinctUntilChanged { a, b -> a?.id == b?.id && a?.trimStartMs == b?.trimStartMs && a?.title == b?.title }
    combine(song, wanted) { s, w -> s to w }.collectLatest { (current, want) ->
        val (on, translate, search) = want
        show(null)
        if (current == null || !on) return@collectLatest
        coroutineScope {
            // A letra encontrada é guardada no celular, e a linha abaixo a recebe.
            if (search) launch { app.lyrics.of(current) }
            dao.observeLyrics(current.fileKey).distinctUntilChanged { a, b -> a?.synced == b?.synced && a?.offsetMs == b?.offsetMs }.collectLatest { lyrics ->
                show(null)
                val lines = parseLrc(lyrics?.synced.orEmpty())
                if (lyrics == null || lines.isEmpty()) awaitCancellation()
                coroutineScope {
                    var translations = emptyMap<String, String>()
                    // Sem baixar o tradutor: isso só acontece com o aceite da pessoa, dentro do app.
                    if (translate) launch { (app.lyrics.translate(current, lyrics, allowDownload = false) as? LyricsTranslation.Ready)?.let { translations = it.verses } }
                    while (true) {
                        // Em uma música cortada, o player conta a partir do corte.
                        show(verseNow(lines, translations, player.currentPosition + current.trimStartMs - lyrics.offsetMs))
                        delay(200)
                    }
                }
            }
        }
    }
}
