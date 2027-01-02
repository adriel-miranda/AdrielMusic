package com.adrielmusic.app.online

import com.adrielmusic.app.data.Lyrics
import com.adrielmusic.app.data.LyricsTry
import com.adrielmusic.app.data.MusicDao
import com.adrielmusic.app.data.OwnLyrics
import com.adrielmusic.app.data.Song
import com.adrielmusic.app.data.askedLyrics
import com.adrielmusic.app.data.parseLrc
import kotlinx.coroutines.CancellationException
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap

/** A letra e a tradução de cada música, para as telas do app e para o computador. */
class SongLyrics(
    private val dao: MusicDao, private val translator: LyricsTranslator, private val find: suspend (Song) -> FoundLyrics? = ::searchEverywhere, private val now: () -> Long = System::currentTimeMillis,
) {
    /** Letra guardada ou, na primeira vez, procurada na internet. Falha quando não há conexão. */
    suspend fun of(song: Song): Result<Lyrics?> {
        val saved = dao.lyrics(song.fileKey)
        // Quem já ajustou o tempo à mão fica com a letra que tem.
        val byAi = saved?.rule == Lyrics.AI
        if (saved?.synced != null && !byAi && (saved.rule >= Lyrics.RULE || saved.offsetMs != 0L)) return Result.success(saved)
        // O acervo não tinha: pergunta de novo só de tempos em tempos, porque letras novas entram todo dia.
        val tried = dao.lyricsTry(song.fileKey)?.takeIf { it.asked == song.askedLyrics }
        if ((saved == null || byAi) && tried != null && !tried.isOld(now())) return Result.success(saved)
        return try {
            val found = find(song)
            val lyrics = when {
                // A letra de verdade, mesmo sem os tempos, vale mais do que a escrita pela IA.
                byAi -> found?.let { Lyrics(song.fileKey, it.text, it.synced.orEmpty(), rule = Lyrics.RULE) }
                found == null || (found.synced == null && !saved?.synced.isNullOrEmpty()) -> saved?.copy(synced = saved.synced.orEmpty(), rule = Lyrics.RULE)
                // A tradução é por verso e continua valendo se os versos forem os mesmos.
                else -> Lyrics(song.fileKey, found.text, found.synced.orEmpty(), rule = Lyrics.RULE)
                    .let { new -> if (saved != null && new.verseTexts() == saved.verseTexts()) new.copy(translation = saved.translation) else new }
            }
            if (lyrics != null) dao.saveLyrics(lyrics) else dao.saveLyricsTry(LyricsTry(song.fileKey, song.askedLyrics, now(), tried?.heard ?: false))
            Result.success(lyrics ?: saved)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (saved != null) Result.success(saved) else Result.failure(e)
        }
    }

    /** Músicas em que o acervo não tem tempos para emprestar à letra colada. */
    private val withoutTimes = ConcurrentHashMap.newKeySet<String>()

    /** Só os tempos que o acervo tem, para a letra que a pessoa colou; a letra dela não muda. */
    suspend fun archivedTimes(song: Song): String? {
        if (song.fileKey in withoutTimes) return null
        return find(song)?.synced.also { if (it == null) withoutTimes += song.fileKey }
    }

    /** Guarda a letra que a pessoa colou ou corrigiu; nulo quando não há versos nela. */
    suspend fun write(song: Song, text: String): Lyrics? {
        val new = OwnLyrics.from(song.fileKey, text, dao.lyrics(song.fileKey)) ?: return null
        dao.saveLyrics(new)
        return new
    }

    /** Apaga a letra guardada; a próxima consulta volta a procurar no acervo. */
    suspend fun delete(song: Song) { dao.deleteLyrics(song.fileKey); dao.deleteLyricsTry(song.fileKey); searchAgain(song.fileKey) }

    /** As informações mudaram: vale procurar de novo. */
    fun searchAgain(fileKey: String) { withoutTimes -= fileKey }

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

/** Primeiro com o nome que está no arquivo; se o acervo não o reconhece, com o nome que a música tem nas lojas. */
private suspend fun searchEverywhere(song: Song): FoundLyrics? {
    val parts = song.title.split(" - ", limit = 2)
    val (artist, title) = if (song.artist.isBlank() && parts.size == 2) parts[0] to parts[1] else song.artist to song.title
    (if (artist.isBlank()) LyricsSearch.findByTitle(title, song.durationMs) else LyricsSearch.find(title, artist, song.durationMs))?.let { return it }
    // Sem resposta da Deezer, vale o que o acervo de letras já disse.
    val names = try { officialNames.of(title, artist, song.durationMs) } catch (_: IOException) { emptyList() }
    return names.firstNotNullOfOrNull { LyricsSearch.findOfficial(it.title, it.artist, song.durationMs) }
}

private val officialNames = OfficialNames()
