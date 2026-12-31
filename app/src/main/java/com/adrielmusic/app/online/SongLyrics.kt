package com.adrielmusic.app.online

import com.adrielmusic.app.data.Lyrics
import com.adrielmusic.app.data.MusicDao
import com.adrielmusic.app.data.OwnLyrics
import com.adrielmusic.app.data.Song
import com.adrielmusic.app.data.parseLrc
import kotlinx.coroutines.CancellationException
import java.util.concurrent.ConcurrentHashMap

/** A letra e a tradução de cada música, para as telas do app e para o computador. */
class SongLyrics(private val dao: MusicDao, private val translator: LyricsTranslator) {
    /** Músicas sem letra no acervo, para não perguntar de novo a cada vez que tocam. */
    private val without = ConcurrentHashMap.newKeySet<String>()

    /** Letra guardada ou, na primeira vez, procurada na internet. Falha quando não há conexão. */
    suspend fun of(song: Song): Result<Lyrics?> {
        val saved = dao.lyrics(song.fileKey)
        // Quem já ajustou o tempo à mão fica com a letra que tem.
        if (saved?.synced != null && (saved.rule >= Lyrics.RULE || saved.offsetMs != 0L)) return Result.success(saved)
        if (saved == null && song.fileKey in without) return Result.success(null)
        return try {
            val found = search(song)
            val lyrics = when {
                found == null || (found.synced == null && !saved?.synced.isNullOrEmpty()) -> saved?.copy(synced = saved.synced.orEmpty(), rule = Lyrics.RULE)
                // A tradução é por verso e continua valendo se os versos forem os mesmos.
                else -> Lyrics(song.fileKey, found.text, found.synced.orEmpty(), rule = Lyrics.RULE)
                    .let { new -> if (saved != null && new.verseTexts() == saved.verseTexts()) new.copy(translation = saved.translation) else new }
            }
            if (lyrics != null) dao.saveLyrics(lyrics) else without += song.fileKey
            Result.success(lyrics)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (saved != null) Result.success(saved) else Result.failure(e)
        }
    }

    private suspend fun search(song: Song): FoundLyrics? {
        val parts = song.title.split(" - ", limit = 2)
        val (artist, title) = if (song.artist.isBlank() && parts.size == 2) parts[0] to parts[1] else song.artist to song.title
        return if (artist.isBlank()) null else LyricsSearch.find(title, artist, song.durationMs)
    }

    /** Músicas em que o acervo não tem tempos para emprestar à letra colada. */
    private val withoutTimes = ConcurrentHashMap.newKeySet<String>()

    /** Só os tempos que o acervo tem, para a letra que a pessoa colou; a letra dela não muda. */
    suspend fun archivedTimes(song: Song): String? {
        if (song.fileKey in withoutTimes) return null
        return search(song)?.synced.also { if (it == null) withoutTimes += song.fileKey }
    }

    /** Guarda a letra que a pessoa colou ou corrigiu; nulo quando não há versos nela. */
    suspend fun write(song: Song, text: String): Lyrics? {
        val new = OwnLyrics.from(song.fileKey, text, dao.lyrics(song.fileKey)) ?: return null
        dao.saveLyrics(new)
        return new
    }

    /** Apaga a letra guardada; a próxima consulta volta a procurar no acervo. */
    suspend fun delete(song: Song) { dao.deleteLyrics(song.fileKey); searchAgain(song.fileKey) }

    /** As informações mudaram: vale procurar de novo. */
    fun searchAgain(fileKey: String) { without -= fileKey; withoutTimes -= fileKey }

    private fun Lyrics.verseTexts() = parseLrc(synced.orEmpty()).map { it.text }.ifEmpty { text.lines() }

    /** Tradução guardada ou feita agora no aparelho. */
    suspend fun translate(song: Song, lyrics: Lyrics, allowDownload: Boolean): LyricsTranslation {
        lyrics.translation?.takeIf { !isOldTranslation(it) }?.let { return LyricsTranslation.Ready(unpackVerses(it)) }
        return try {
            // Pela letra com tempo, quando existe: é ela que aparece na tela.
            val verses = parseLrc(lyrics.synced.orEmpty()).joinToString("\n") { it.text }.ifBlank { lyrics.text }
            translator.translate(verses, allowDownload).also {
                if (it is LyricsTranslation.Ready) dao.saveTranslation(song.fileKey, it.verses.packed())
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            LyricsTranslation.Failed
        }
    }
}
