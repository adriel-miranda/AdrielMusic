package com.adrielmusic.app

import android.app.Application
import android.os.PowerManager
import androidx.room.Room
import com.adrielmusic.app.data.MusicDatabase
import com.adrielmusic.app.data.MusicRepository
import com.adrielmusic.app.data.SettingsStore
import com.adrielmusic.app.data.MIGRATION_1_2
import com.adrielmusic.app.data.MIGRATION_2_3
import com.adrielmusic.app.data.MIGRATION_3_4
import com.adrielmusic.app.data.MIGRATION_4_5
import com.adrielmusic.app.data.MIGRATION_5_6
import com.adrielmusic.app.data.MIGRATION_6_7
import com.adrielmusic.app.data.MIGRATION_7_8
import com.adrielmusic.app.data.MIGRATION_8_9
import com.adrielmusic.app.data.MIGRATION_10_11
import com.adrielmusic.app.data.MIGRATION_11_12
import com.adrielmusic.app.data.MIGRATION_12_13
import com.adrielmusic.app.data.MIGRATION_13_14
import com.adrielmusic.app.data.RhythmFinder
import com.adrielmusic.app.playback.SongRhythm
import com.adrielmusic.app.playback.SongShrinker
import com.adrielmusic.app.data.MIGRATION_9_10
import com.adrielmusic.app.data.AutoBackup
import com.adrielmusic.app.data.PickedFolder
import com.adrielmusic.app.drive.DriveAccess
import com.adrielmusic.app.drive.DriveApi
import com.adrielmusic.app.drive.DriveSongs
import androidx.core.net.toUri
import com.adrielmusic.app.data.artistClues
import com.adrielmusic.app.data.songsWithArtist
import com.adrielmusic.app.online.OriginFinder
import kotlinx.coroutines.flow.map
import com.adrielmusic.app.data.GenreFinder
import com.adrielmusic.app.data.LanguageFinder
import com.adrielmusic.app.data.Lyrics
import com.adrielmusic.app.data.LyricsFinder
import com.adrielmusic.app.playback.PhoneLyricsWriter
import kotlinx.coroutines.sync.Mutex
import com.adrielmusic.app.online.DeezerGenres
import com.adrielmusic.app.online.GenreSearch
import com.adrielmusic.app.online.Downloader
import com.adrielmusic.app.online.ArtistInfoSearch
import com.adrielmusic.app.online.ArtistPhotoSearch
import com.adrielmusic.app.online.LyricsTranslation
import com.adrielmusic.app.online.LyricsTranslator
import com.adrielmusic.app.online.SongLyrics
import com.adrielmusic.app.online.SpeechPacks
import com.adrielmusic.app.pc.Computers
import com.adrielmusic.app.playback.Karaoke
import com.adrielmusic.app.playback.VerseListener
import com.adrielmusic.app.playback.VerseTiming
import com.adrielmusic.app.playback.SleepTimer
import com.adrielmusic.app.playback.SongGenre
import com.adrielmusic.app.playback.SongLanguage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import java.io.File

class AdrielMusicApp : Application() {
    /** Vive enquanto o processo existir. Usado pela importação e pelas gravações do player. */
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    val sleepTimer = SleepTimer()
    /** Se o app está aberto na tela agora. */
    val onScreen = MutableStateFlow(false)
    val settings by lazy { SettingsStore(this) }
    val repository by lazy {
        val db = Room.databaseBuilder(this, MusicDatabase::class.java, "music.db").addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6, MIGRATION_6_7, MIGRATION_7_8, MIGRATION_8_9, MIGRATION_9_10, MIGRATION_10_11, MIGRATION_11_12, MIGRATION_12_13, MIGRATION_13_14).build()
        MusicRepository(this, db.dao(), scope)
    }
    val driveAccess by lazy { DriveAccess(this) }
    val drive by lazy { DriveSongs(this, repository, DriveApi(driveAccess::token), { settings.settings.value }, SongShrinker(this)::shrink, ::isRested) }
    val autoBackup by lazy { AutoBackup(settings, { repository.saveBackup(it, settings.export(), withAudio = false) {} }, { PickedFolder(this, it.toUri()) }) }
    val genres by lazy { GenreFinder(repository.dao, repository::readGenre, GenreSearch::ofArtists, { settings.settings.value.findGenres }, { settings.settings.value.hearGenres }, { SongGenre(this) }, DeezerGenres(GenreSearch::ofArtists)::of) }
    private val translator by lazy { LyricsTranslator(this) }
    val lyrics by lazy { SongLyrics(repository.dao, translator) }
    private val speech by lazy { SpeechPacks(this) }
    /** Os modelos de fala são grandes: só um na memória por vez. */
    private val speaking = Mutex()
    val verseTiming by lazy { VerseTiming(repository.dao, speech, { translator.languageOf(it) }, scope, lyrics::archivedTimes, speaking, VerseListener(this, speech)::times) }
    val lyricsFinder by lazy {
        LyricsFinder(
            repository.dao, { song -> lyrics.of(song).getOrThrow().let { it != null && it.rule != Lyrics.AI } }, { settings.settings.value.findLyrics },
            PhoneLyricsWriter(this, speech, speaking) { settings.settings.value.writeLyrics }, { settings.settings.value.findLanguages },
        )
    }
    val languages by lazy { LanguageFinder(repository.dao, { lyrics.of(it).getOrThrow()?.text.orEmpty() }, { translator.languageOf(it) }, { settings.settings.value.findLanguages }, { settings.settings.value.hearLanguages && !getSystemService(PowerManager::class.java).isPowerSaveMode }, { SongLanguage(this) }) }
    val artists by lazy {
        ArtistInfoSearch(File(filesDir, "artists"), { text ->
            // Uma linha por vez, para os parágrafos continuarem separados.
            val lines = (translator.translateText(text, false) as? LyricsTranslation.Ready)?.verses
            lines?.let { text.lines().joinToString("\n") { line -> it[line.trim()] ?: line } }
        })
    }
    /** O que gasta bateria sem ninguém pedir espera a economia de bateria acabar. */
    private fun isRested() = !getSystemService(PowerManager::class.java).isPowerSaveMode
    val rhythms by lazy { RhythmFinder(repository.dao, SongRhythm(this), { settings.settings.value.findRhythm && isRested() }) }
    val origins by lazy {
        OriginFinder(repository.dao, settings.settings.map { it.findCountries }, { name -> repository.dao.allSongs().let { songs -> artists.of(name, artistClues(songs, name), songsWithArtist(songs, name).map { it.title }) } })
    }
    val photos by lazy { ArtistPhotoSearch(File(filesDir, "artist-photos"), artists::of) }
    val computers by lazy { Computers(this) }
    val karaoke by lazy { Karaoke(this, settings, scope) }
    val downloader by lazy {
        Downloader(repository, scope)
    }
}
