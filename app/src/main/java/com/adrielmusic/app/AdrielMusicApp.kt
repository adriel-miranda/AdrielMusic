package com.adrielmusic.app

import android.app.Application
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
import com.adrielmusic.app.data.GenreFinder
import com.adrielmusic.app.online.GenreSearch
import com.adrielmusic.app.online.Downloader
import com.adrielmusic.app.online.LyricsTranslator
import com.adrielmusic.app.online.SongLyrics
import com.adrielmusic.app.pc.Computers
import com.adrielmusic.app.playback.Karaoke
import com.adrielmusic.app.playback.SleepTimer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

class AdrielMusicApp : Application() {
    /** Vive enquanto o processo existir. Usado pela importação e pelas gravações do player. */
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    val sleepTimer = SleepTimer()
    val settings by lazy { SettingsStore(this) }
    val repository by lazy {
        val db = Room.databaseBuilder(this, MusicDatabase::class.java, "music.db").addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6, MIGRATION_6_7, MIGRATION_7_8, MIGRATION_8_9).build()
        MusicRepository(this, db.dao(), scope)
    }
    val genres by lazy { GenreFinder(repository.dao, repository::readGenre, GenreSearch::ofArtists, { settings.settings.value.findGenres }) }
    val lyrics by lazy { SongLyrics(repository.dao, LyricsTranslator(this)) }
    val computers by lazy { Computers(this) }
    val karaoke by lazy { Karaoke(this, settings, scope) }
    val downloader by lazy {
        Downloader(repository, scope)
    }
}
