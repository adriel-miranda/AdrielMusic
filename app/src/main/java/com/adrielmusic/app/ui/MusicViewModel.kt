package com.adrielmusic.app.ui

import kotlinx.coroutines.withContext
import com.adrielmusic.app.BuildConfig
import com.adrielmusic.app.data.artistClues
import com.adrielmusic.app.data.songsWithArtist
import kotlinx.coroutines.flow.drop
import com.adrielmusic.app.data.AVATAR_STAGES
import com.adrielmusic.app.data.Genre
import com.adrielmusic.app.data.GenreState
import com.adrielmusic.app.data.Language
import com.adrielmusic.app.data.LanguageState
import com.adrielmusic.app.data.languageName
import kotlinx.coroutines.flow.onEach
import com.adrielmusic.app.playback.RingtoneMaker
import com.adrielmusic.app.data.SongEdit
import com.adrielmusic.app.data.RestoredBackup
import com.adrielmusic.app.data.goals
import com.adrielmusic.app.data.Goals
import com.adrielmusic.app.data.BackupException
import androidx.annotation.RequiresApi
import com.adrielmusic.app.online.LyricsTranslation
import com.adrielmusic.app.pc.ComputerService
import android.app.Application
import android.app.PendingIntent
import android.content.Intent
import com.adrielmusic.app.data.ArtistOrigin
import com.adrielmusic.app.data.BandMember
import com.adrielmusic.app.data.AutoBackupJob
import com.adrielmusic.app.data.WorldArtists
import com.adrielmusic.app.data.comparable
import com.adrielmusic.app.data.countryName
import com.adrielmusic.app.data.worldArtists
import kotlinx.coroutines.flow.conflate
import com.adrielmusic.app.data.LyricsIndex
import com.adrielmusic.app.data.Mix
import com.adrielmusic.app.data.PickedFolder
import com.adrielmusic.app.data.TidyNames
import com.adrielmusic.app.data.TidySuggestion
import com.adrielmusic.app.data.mixes
import com.adrielmusic.app.data.similarTo
import com.adrielmusic.app.drive.DriveException
import com.adrielmusic.app.drive.DriveProblem
import com.adrielmusic.app.drive.FreePlan
import com.adrielmusic.app.drive.Kept
import com.adrielmusic.app.drive.isAway
import com.adrielmusic.app.drive.lacksOriginal
import com.adrielmusic.app.drive.DriveCache
import com.adrielmusic.app.drive.mayErase
import com.adrielmusic.app.drive.DriveJob
import com.adrielmusic.app.data.KeptOffline
import com.adrielmusic.app.data.Pace
import com.adrielmusic.app.data.Rhythm
import com.adrielmusic.app.data.workout
import com.adrielmusic.app.online.downloadBytes
import com.adrielmusic.app.playback.CarLibrary
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.first
import java.io.IOException
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.adrielmusic.app.AdrielMusicApp
import com.adrielmusic.app.data.Album
import com.adrielmusic.app.data.Artist
import com.adrielmusic.app.data.IgnoredFile
import com.adrielmusic.app.data.ImportResult
import com.adrielmusic.app.data.ListEntry
import com.adrielmusic.app.data.ListeningHistory
import com.adrielmusic.app.data.ArtistFound
import com.adrielmusic.app.data.mainArtist
import com.adrielmusic.app.data.Lyrics
import com.adrielmusic.app.data.Playlist
import com.adrielmusic.app.data.Settings
import com.adrielmusic.app.data.Song
import com.adrielmusic.app.data.SongList
import com.adrielmusic.app.data.SongSort
import com.adrielmusic.app.data.TopSong
import com.adrielmusic.app.data.albumKey
import com.adrielmusic.app.data.listeningHistory
import com.adrielmusic.app.data.pickGenre
import com.adrielmusic.app.data.pickLanguage
import com.adrielmusic.app.online.DownloadRequest
import com.adrielmusic.app.online.OnlineSearch
import com.adrielmusic.app.playback.PlayerConnection
import com.adrielmusic.app.online.Spotify
import com.adrielmusic.app.online.SpotifyException
import com.adrielmusic.app.online.OnlineTrack
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.text.Collator
import java.text.Normalizer
import java.util.Locale

/** Tudo o que as telas mostram sobre a biblioteca. */
data class Library(
    val songs: List<Song> = emptyList(),
    val artists: List<Artist> = emptyList(),
    val albums: List<Album> = emptyList(),
    val favorites: List<Song> = emptyList(),
    val recentlyPlayed: List<Song> = emptyList(),
    val recentlyAdded: List<Song> = emptyList(),
    /** Álbuns ouvidos por último, para os atalhos do início. */
    val recentAlbums: List<Album> = emptyList(),
    /** Do que tem mais músicas ao que tem menos; as músicas sem gênero ficam no fim. */
    val genres: List<Genre> = emptyList(),
    val languages: List<Language> = emptyList(),
    val byId: Map<Long, Song> = emptyMap(),
    val loaded: Boolean = false,
)

class MusicViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application as AdrielMusicApp
    private val repository = app.repository
    private val messageChannel = Channel<String>(Channel.BUFFERED)
    val messages = messageChannel.receiveAsFlow()

    val settings = app.settings.settings
    val importProgress = repository.importProgress
    val missing = repository.missing
    private var lastSync = 0L

    val library: StateFlow<Library> =
        combine(repository.dao.observeSongs(), settings.map { it.sort }) { songs, sort -> buildLibrary(songs, sort) }
            .flowOn(Dispatchers.Default)
            .stateIn(viewModelScope, SharingStarted.Eagerly, Library())

    val playlists = repository.dao.observePlaylists()
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    val player = PlayerConnection(application) { id ->
        val song = library.value.byId[id]
        val title = song?.title
        say(if (song?.isAway == true) "“$title” está no Google Drive e não pôde ser baixada agora. Confira a internet."
            else if (title != null) "Não foi possível tocar “$title”. O arquivo pode ter sido movido ou apagado."
            else "Não foi possível tocar esta música.")
    }

    /** Músicas das listas importadas que ainda não estão no celular, por playlist. */
    val missingEntries: StateFlow<Map<Long, List<ListEntry>>> = repository.dao.observeMissingEntries()
        .map { all -> all.groupBy { it.playlistId } }.stateIn(viewModelScope, SharingStarted.Eagerly, emptyMap())

    init {
        classifySongs()
        findLanguages()
        app.origins.watch(app.scope)
        findLyrics()
        watchDrive()
        app.rhythms.watch(app.scope)
        viewModelScope.launch { settings.map { it.findRhythm }.distinctUntilChanged().drop(1).collect { if (it) app.scope.launch { app.rhythms.run() } } }
        // Sempre que a biblioteca muda, as listas incompletas são conferidas de novo.
        viewModelScope.launch {
            library.filter { it.loaded }.map { lib -> lib.songs.mapTo(HashSet()) { Triple(it.id, it.title, it.artist) } }
                .distinctUntilChanged().collectLatest {
                    delay(700)
                    val added = repository.completeLists()
                    if (added.isNotEmpty()) {
                        val total = added.values.sum()
                        val where = added.keys.singleOrNull()?.let { id -> playlists.value.firstOrNull { it.id == id }?.name }
                        say((if (total == 1) "1 música da lista entrou" else "$total músicas da lista entraram") + if (where != null) " em “$where”." else " nas playlists.")
                    }
                }
        }
    }

    /** Dá um gênero a cada música que entra na biblioteca. */
    private fun classifySongs() {
        app.genres.watch(app.scope)
        viewModelScope.launch {
            settings.map { it.findGenres to it.hearGenres }.distinctUntilChanged().drop(1).collect { (find, hear) -> if (find || hear) app.genres.run() }
        }
        viewModelScope.launch {
            app.genres.results.collect { (found, unknown, waiting, guessed) ->
                say(
                    (if (found == 0) "" else "Gênero definido em ${songCount(found)}. ") +
                        (if (guessed == 0) "" else "A IA deu um palpite em ${songCount(guessed)}. ") +
                        (if (unknown == 0) "" else if (guessed == 0 && settings.value.hearGenres) "A IA vai ouvir ${songCount(unknown)} sem gênero. " else "${songCount(unknown)} sem gênero: escolha em Biblioteca, Gêneros. ") +
                        if (waiting == 0) "" else "O app continua procurando para ${songCount(waiting)}.",
                )
            }
        }
    }

    /** Separa as músicas pelo idioma em que são cantadas. */
    private fun findLanguages() {
        app.languages.watch(app.scope)
        viewModelScope.launch { settings.map { it.findLanguages to it.hearLanguages }.distinctUntilChanged().drop(1).collect { (find, hear) -> if (find || hear) app.languages.run() } }
        viewModelScope.launch {
            app.languages.results.collect { (found, unknown, heard) ->
                say(
                    (if (found == 0) "" else "Idioma definido em ${songCount(found)}. ") + (if (heard == 0) "" else "A IA reconheceu o idioma de ${songCount(heard)}. ") +
                        if (unknown == 0) "" else if (found > 0 && heard == 0 && settings.value.hearLanguages) "A IA vai ouvir ${songCount(unknown)} sem letra." else "${songCount(unknown)} sem idioma: escolha em Biblioteca, Idiomas.",
                )
            }
        }
    }

    /** Coloca a letra em todas, sem ninguém pedir. */
    private fun findLyrics() {
        app.lyricsFinder.watch(app.scope)
        viewModelScope.launch { settings.map { it.findLyrics to it.writeLyrics }.distinctUntilChanged().drop(1).collect { app.lyricsFinder.check() } }
        viewModelScope.launch { app.lyricsFinder.state.map { it.need }.distinctUntilChanged().collect { app.verseTiming.countBytes() } }
        viewModelScope.launch {
            app.lyricsFinder.results.collect { (found, written) -> say(if (found > 0) "Letra encontrada em ${songCount(found)}." else "A IA escreveu a letra de ${songCount(written)}.") }
        }
    }

    fun readSongList(uri: Uri, onRead: (SongList) -> Unit) {
        viewModelScope.launch {
            val list = repository.readSongList(uri)
            when {
                list == null -> say("Não foi possível ler esse arquivo.")
                list.songs.isEmpty() -> say("Não encontrei músicas nesse arquivo. Ele precisa ter as colunas Música e Artista, ou uma “Artista - Música” por linha.")
                else -> onRead(list)
            }
        }
    }

    fun createFromList(name: String, list: SongList, open: (Long) -> Unit) {
        viewModelScope.launch {
            open(repository.createFromList(name, list.songs, list.coverUrl?.let { Spotify.cover(it) }))
            if (list.partial) say("O Spotify só mostra as ${list.songs.size} primeiras músicas. Para a playlist inteira, importe um CSV.")
        }
    }

    val readingSpotify = MutableStateFlow(false)

    fun readSpotify(link: String, onRead: (SongList) -> Unit) {
        if (!readingSpotify.compareAndSet(expect = false, update = true)) return
        viewModelScope.launch {
            try {
                onRead(Spotify.read(link))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                say((e as? SpotifyException)?.message ?: "Sem conexão com o Spotify. Confira a internet e tente de novo.")
            } finally {
                readingSpotify.value = false
            }
        }
    }

    /** Trecho oficial de uma música que falta na lista. */
    fun togglePreview(entry: ListEntry) {
        val url = entry.previewUrl ?: return
        online.togglePreview(OnlineTrack(url, entry.title, entry.artist, "", entry.durationMs, null, ""), ::say)
    }

    suspend fun lyrics(song: Song): Result<Lyrics?> = app.lyrics.of(song)

    suspend fun writeLyrics(song: Song, text: String): Lyrics? = app.lyrics.write(song, text)
    suspend fun deleteLyrics(song: Song) = app.lyrics.delete(song)

    fun savedLyrics(song: Song): Flow<Lyrics?> = repository.dao.observeLyrics(song.fileKey)

    /** Nome da televisão em uso. */
    val tvName = MutableStateFlow<String?>(null)

    suspend fun translateLyrics(song: Song, lyrics: Lyrics, allowDownload: Boolean): LyricsTranslation = app.lyrics.translate(song, lyrics, allowDownload)

    /** Fica só a cópia escolhida, que herda playlists, favorito e audições das outras. */
    /** De cada grupo, fica a primeira e saem as outras. */
    fun keepOnly(groups: List<Pair<Song, List<Song>>>) {
        val copies = groups.flatMap { it.second }
        player.forget(copies.map { it.id }.toSet())
        app.scope.launch {
            groups.forEach { (keep, others) -> repository.dao.mergeInto(keep, others) }
            forgetKaraoke(copies)
            repository.removeSongs(copies)
            say(if (copies.size == 1) "Uma cópia saiu da biblioteca e não volta nas buscas." else "${copies.size} cópias saíram da biblioteca e não voltam nas buscas.")
        }
    }

    val sleepTimer get() = app.sleepTimer
    val karaoke get() = app.karaoke
    val verseTiming get() = app.verseTiming
    val lyricsFinder get() = app.lyricsFinder
    val computers get() = app.computers

    fun listenOnComputer(on: Boolean) {
        app.computers.setEnabled(on)
        ComputerService.update(app, on)
    }

    fun setLyricsOffset(song: Song, offsetMs: Long) {
        viewModelScope.launch { repository.dao.setLyricsOffset(song.fileKey, offsetMs) }
    }

    fun forgetList(playlistId: Long) {
        viewModelScope.launch { repository.dao.forgetList(playlistId) }
    }

    fun playlistSongs(id: Long): Flow<List<Song>> = repository.dao.observePlaylistSongs(id)
    fun playlistsWith(songs: List<Song>): Flow<Set<Long>> = repository.dao.observePlaylistsWith(songs.map { it.id }).map { it.toSet() }

    fun say(text: String) {
        messageChannel.trySend(text)
    }

    // ---- Internet -----------------------------------------------------------------------------

    val downloads = app.downloader.active
    val online = OnlineSearch(application, viewModelScope)

    fun download(request: DownloadRequest) {
        say("Baixando “${request.label}”…")
        app.downloader.start(request, ::say)
    }

    fun cancelDownloads() = app.downloader.cancelAll()

    fun updateSettings(change: (Settings) -> Settings) = app.settings.update(change)

    // ---- Biblioteca ---------------------------------------------------------------------------

    fun importFiles(uris: List<Uri>) {
        if (uris.isNotEmpty()) repository.importFiles(uris) { say(it.describe("Nenhum arquivo de áudio encontrado.")) }
    }

    fun scanDevice() = repository.scanDevice {
        app.scope.launch { drive.sync(asked = true) }
        say(it.describe("Nenhuma música encontrada. Se ela estiver em outra pasta, use “Escolher arquivos”."))
    }

    /** Ao abrir o app: traz os arquivos novos e confere os que sumiram. */
    fun sync() {
        val now = System.currentTimeMillis()
        if (now - lastSync < 15_000) return
        lastSync = now
        app.scope.launch {
            val removed = repository.removeWhatsAppAudios()
            if (removed > 0) say(if (removed == 1) "1 áudio do WhatsApp saiu da biblioteca." else "$removed áudios do WhatsApp saíram da biblioteca.")
            val recordings = repository.removeRecordings()
            if (recordings > 0) say(if (recordings == 1) "1 gravação de voz saiu da biblioteca." else "$recordings gravações de voz saíram da biblioteca.")
            val added = repository.sync(addNew = settings.value.autoScan)
            AutoBackupJob.update(app, settings.value.autoBackupFolder.isNotEmpty())
            launch { if (app.autoBackup.runIfDue() == false) say("A cópia automática não conseguiu gravar na pasta. Veja em Configurações, Cópia de segurança.") }
            launch { syncDrive() }
            if (added > 0) say(if (added == 1) "1 música nova encontrada no celular." else "$added músicas novas encontradas no celular.")
            // As que ficaram esperando por falta de internet.
            launch { app.languages.run() }
            launch { app.rhythms.run() }
            app.genres.run()
        }
    }

    fun findMissing(onResult: (List<Song>) -> Unit) {
        viewModelScope.launch {
            repository.refreshAvailability()
            val gone = library.value.songs.filter { it.id in missing.value }
            if (gone.isEmpty()) say("Tudo certo: todos os arquivos estão no lugar.") else onResult(gone)
        }
    }

    // ---- Editar, cortar e cópia de segurança -----------------------------------------------------

    fun editSong(song: Song, edit: SongEdit, others: List<Song>) {
        app.scope.launch {
            val saved = try {
                repository.editSong(song, edit, others)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                return@launch say("Não foi possível salvar as mudanças.")
            }
            if (saved == null) return@launch say("Não foi possível usar essa imagem.")
            app.lyrics.searchAgain(song.fileKey)
            player.refresh(saved)
            say(if (saved.size == 1) "Informações salvas." else "Informações salvas em ${saved.size} músicas.")
        }
    }

    /** As pistas da biblioteca que dizem quem é o artista. */
    private suspend fun cluesOf(name: String) =
        withContext(Dispatchers.Default) { library.value.songs.let { songs -> artistClues(songs, name) to songsWithArtist(songs, name).map { it.title } } }

    /** Se o nome que está na música leva à página do artista, como no player. */
    suspend fun findArtist(artist: String): ArtistFound {
        val name = mainArtist(artist) { known -> library.value.artists.any { it.name.equals(known, ignoreCase = true) } }
        return ArtistFound(artistPhoto(name) is PhotoState.Found, artistPage(name) is ArtistPage.Found)
    }

    suspend fun artistPage(name: String): ArtistPage = try {
        cluesOf(name).let { (clues, titles) -> app.artists.of(name, clues, titles) }?.let { ArtistPage.Found(it) } ?: ArtistPage.NotFound
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        ArtistPage.Offline
    }

    suspend fun artistPhoto(name: String): PhotoState = try {
        cluesOf(name).let { (clues, titles) -> app.photos.of(name, clues, titles) }?.let { PhotoState.Found(it) } ?: PhotoState.NotFound
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        PhotoState.Offline
    }

    /** Quantas destas músicas ainda esperam o gênero vir da internet. */
    fun waitingGenre(songs: List<Song>) = if (settings.value.findGenres) songs.count { it.genreState < GenreState.AUTO } else 0

    fun setGenre(songs: List<Song>, genre: String) {
        viewModelScope.launch {
            val others = repository.dao.pickGenre(songs.map { it.id }, genre)
            say(
                when {
                    genre.isEmpty() -> if (songs.size == 1) "“${songs[0].title}” ficou sem gênero." else "${songs.size} músicas ficaram sem gênero."
                    songs.size == 1 -> "“${songs[0].title}” agora é $genre."
                    else -> "${songs.size} músicas agora são $genre."
                } + if (others.isEmpty()) "" else " Também em ${songCount(others.size)} do mesmo artista, sem gênero até agora.",
            )
        }
    }

    /** Quantas destas músicas ainda esperam a letra vir da internet. */
    fun waitingLanguage(songs: List<Song>) = settings.value.let { on ->
        songs.count { it.languageState == LanguageState.NEW && on.findLanguages || it.languageState == LanguageState.UNKNOWN && on.hearLanguages }
    }

    fun setLanguage(songs: List<Song>, tag: String) {
        viewModelScope.launch {
            val others = repository.dao.pickLanguage(songs.map { it.id }, tag)
            say(
                (if (songs.size == 1) "“${songs[0].title}”" else songCount(songs.size)) + (if (tag.isEmpty()) ": sem idioma." else ": ${languageName(tag)}.") +
                    if (others.isEmpty()) "" else " Também em ${songCount(others.size)} que estavam sem idioma.",
            )
        }
    }

    /** Zero nos dois volta à música inteira. */
    fun trim(song: Song, startMs: Long, endMs: Long) {
        app.scope.launch {
            repository.dao.setTrim(song.id, startMs, endMs, System.currentTimeMillis())
            player.refresh(listOf(song))
            say(if (startMs == 0L && endMs == 0L) "A música voltou a tocar inteira." else "Corte salvo. O arquivo original não mudou.")
        }
    }

    val creatingRingtone = MutableStateFlow(false)

    @RequiresApi(29)
    fun createRingtone(song: Song, startMs: Long, endMs: Long, onDone: () -> Unit) {
        if (!creatingRingtone.compareAndSet(expect = false, update = true)) return
        viewModelScope.launch {
            try {
                RingtoneMaker(app).create(song, startMs, endMs)
                onDone()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                say("Não foi possível criar o toque desta música.")
            } finally {
                creatingRingtone.value = false
            }
        }
    }

    // ---- Cópia automática ------------------------------------------------------------------------

    fun chooseBackupFolder(folder: Uri) {
        try {
            PickedFolder.keepAccess(app, folder)
        } catch (_: SecurityException) {
            return say("Essa pasta não deixa o app gravar depois. Escolha outra.")
        }
        val before = settings.value.autoBackupFolder
        if (before.isNotEmpty() && before != folder.toString()) PickedFolder.dropAccess(app, Uri.parse(before))
        updateSettings { it.copy(autoBackupFolder = folder.toString(), autoBackupAt = 0, autoBackupFailed = false) }
        AutoBackupJob.update(app, on = true)
        autoBackupNow()
    }

    fun stopAutoBackup() {
        settings.value.autoBackupFolder.takeIf { it.isNotEmpty() }?.let { PickedFolder.dropAccess(app, Uri.parse(it)) }
        updateSettings { it.copy(autoBackupFolder = "", autoBackupFailed = false) }
        AutoBackupJob.update(app, on = false)
    }

    fun autoBackupNow() {
        app.scope.launch {
            when (app.autoBackup.run()) {
                true -> say("Cópia de segurança salva na pasta.")
                false -> say("Não foi possível gravar na pasta. Veja se há espaço ou escolha outra.")
                null -> say("Já há uma cópia em andamento.")
            }
        }
    }

    // ---- Google Drive ----------------------------------------------------------------------------

    val drive get() = app.drive
    val driveFiles = repository.dao.observeDriveFiles().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    /** Por que não deu para entrar; nulo se deu ou se ninguém tentou. */
    val driveDenied = MutableStateFlow<DriveProblem?>(null)
    val connectingDrive = MutableStateFlow(false)

    /** [openGoogle] mostra a tela em que o Google pede a autorização. */
    fun connectDrive(openGoogle: (PendingIntent) -> Unit) = driveStep {
        val screen = withContext(Dispatchers.IO) { app.driveAccess.ask() }
        if (screen != null) openGoogle(screen) else enterDrive()
    }

    fun driveAnswered(data: Intent?) = driveStep { if (app.driveAccess.answered(data)) enterDrive() }

    private fun driveStep(work: suspend () -> Unit) {
        if (!connectingDrive.compareAndSet(expect = false, update = true)) return
        driveDenied.value = null
        viewModelScope.launch {
            try {
                work()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                driveDenied.value = (e as? DriveException)?.problem ?: DriveProblem.OFFLINE
            } finally {
                connectingDrive.value = false
            }
        }
    }

    private suspend fun enterDrive() {
        val account = drive.connected(BuildConfig.DRIVE_ACCOUNT) ?: run {
            driveDenied.value = drive.state.value.problem
            // A chave de outra conta não pode continuar valendo.
            if (driveDenied.value == DriveProblem.WRONG_ACCOUNT) app.driveAccess.forget()
            return
        }
        updateSettings { it.copy(driveAccount = account) }
        app.scope.launch { syncDrive() }
    }

    private suspend fun syncDrive() {
        if (settings.value.driveAccount.isEmpty()) return
        val added = drive.sync()
        if (added > 0) say("${songCount(added)} do Google Drive ${if (added == 1) "entrou" else "entraram"} na biblioteca.")
        // As que ficaram prontas com o app fechado; depois, as de agora.
        autoFree()
        drive.chores()
        autoFree()
    }

    /** O pedido ao Android para apagar das pastas do celular o que já está no Drive. */
    val autoErase = MutableStateFlow<PendingIntent?>(null)
    private var askedToErase = false

    private suspend fun autoFree() {
        val ask = drive.autoFree() ?: return
        // Sem a permissão, o Android pergunta toda vez: uma por abertura do app já basta.
        if (!app.onScreen.value || (!mayErase(app) && askedToErase)) return
        askedToErase = true
        autoErase.value = ask
    }

    /** Tudo sozinho: manda para o Drive, compacta e tira a original do celular. */
    fun driveAlone(on: Boolean) {
        updateSettings { if (on) it.copy(driveAuto = true, driveUpload = true, driveSmall = true, autoScan = true) else it.copy(driveAuto = false) }
        if (on) { askedToErase = false; app.scope.launch { syncDrive() } }
    }

    fun uploadToDrive(on: Boolean) {
        updateSettings { it.copy(driveUpload = on, driveAuto = it.driveAuto && on) }
        if (on) app.scope.launch { drive.chores() }
    }

    val freePlan = MutableStateFlow<FreePlan?>(null)

    fun planToFree() {
        viewModelScope.launch {
            val plan = drive.planToFree() ?: return@launch
            if (plan.songs.isEmpty()) say(if (plan.unready > 0) "As versões menores ainda não estão prontas. Espere um pouco." else if (plan.kept > 0) "As que restam estão marcadas para ficar offline." else "Nenhuma música do Drive ocupa o celular.") else freePlan.value = plan
        }
    }

    /** As mais ouvidas ganham uma cópia antes de o arquivo sair. */
    fun freeSpace(plan: FreePlan, confirm: (PendingIntent) -> Unit) {
        freePlan.value = null
        app.scope.launch {
            drive.keepFavorites(plan.songs)
            drive.free(plan.songs)
            plan.confirm?.let(confirm) ?: say("Espaço liberado.")
        }
    }

    /** O Android respondeu se apagou os arquivos; o que não existe mais passa a tocar do Drive. */
    fun filesErased(done: Boolean) {
        app.scope.launch {
            repository.refreshAvailability()
            say(if (done) "Espaço liberado. As músicas agora tocam do Google Drive." else "Os arquivos das pastas do celular continuam nele.")
        }
    }

    /** As versões compactadas; desligar apaga as que existem. */
    fun smallCopies(on: Boolean) {
        updateSettings { it.copy(driveSmall = on, driveAuto = it.driveAuto && on) }
        app.scope.launch { if (on) drive.chores() else withContext(Dispatchers.IO) { DriveCache.clearSmall() } }
    }

    /** O que está marcado para ficar offline; ver [KeptOffline]. */
    val keptItems: StateFlow<Set<String>> = repository.dao.observeKept().map { it.toSet() }.stateIn(viewModelScope, SharingStarted.Eagerly, emptySet())
    val keptSongs = repository.dao.observeKeptSongs().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    fun keepOffline(item: String, name: String, on: Boolean) {
        viewModelScope.launch {
            if (on) repository.dao.keepOffline(KeptOffline(item)) else repository.dao.stopKeeping(item)
            say(if (on) "$name fica no celular, com a qualidade original. O que faltar baixa no Wi-Fi." else "$name não fica mais guardada de propósito.")
        }
    }

    /** A que só está no Drive volta para o celular na hora, com a qualidade original. */
    fun keepOffline(song: Song, on: Boolean) {
        val name = "“${song.title}”"
        if (!on) return keepOffline(KeptOffline.song(song.fileKey), name, false)
        app.scope.launch {
            repository.dao.keepOffline(KeptOffline(KeptOffline.song(song.fileKey)))
            if (song.lacksOriginal) say("Baixando a original de $name do Google Drive…")
            say(when (drive.keepNow(song)) {
                Kept.HERE -> "$name já está no celular, com a qualidade original, e agora fica nele."
                Kept.DOWNLOADED -> "$name voltou para o celular, com a qualidade original."
                Kept.WAITS_WIFI -> "$name ficou marcada. A original baixa sozinha quando houver Wi-Fi."
                Kept.NO_INTERNET -> "$name ficou marcada. Não consegui baixar agora: a original vem quando houver Wi-Fi."
                Kept.NO_SPACE -> "Não há espaço no celular para a original de $name. Libere espaço e ela baixa no Wi-Fi."
                Kept.GONE -> "O arquivo de $name não está mais no Google Drive."
            })
        }
    }

    /** O que ficou marcado muda também com as playlists e as favoritas. */
    private fun watchDrive() {
        viewModelScope.launch {
            repository.dao.observeKeptSongs().map { songs -> songs.mapTo(HashSet()) { it.fileKey } }.distinctUntilChanged().drop(1).collectLatest {
                delay(1_500)
                app.scope.launch { drive.chores() }
            }
        }
        viewModelScope.launch {
            combine(settings, keptItems) { s, kept -> s.driveAccount.isNotEmpty() && (s.driveUpload || s.driveSmall || kept.isNotEmpty()) }.distinctUntilChanged().collect { DriveJob.update(app, it) }
        }
    }

    fun bringDriveBack() {
        updateSettings { it.copy(driveUpload = false, driveSmall = false, driveAuto = false) }
        app.scope.launch { say(if (drive.bringBack()) "As músicas voltaram para o celular." else "Nem todas voltaram. Veja a internet e o espaço livre e tente de novo.") }
    }

    fun leaveDrive() {
        app.driveAccess.forget()
        updateSettings { it.copy(driveAccount = "", driveUpload = false, driveSmall = false, driveAuto = false) }
        viewModelScope.launch {
            repository.dao.forgetDriveFiles()
            withContext(Dispatchers.IO) { DriveCache.clearSmall() }
        }
    }

    // ---- Arrumar nomes e capas --------------------------------------------------------------------

    /** [found] chega aos poucos; [checked] de [total] já foram conferidas. */
    data class Tidying(val checked: Int = 0, val total: Int = 0, val found: List<TidySuggestion> = emptyList(), val offline: Boolean = false, /** Quantas já foram mudadas. */ val applied: Int? = null) {
        val checking get() = checked < total
    }

    val tidying = MutableStateFlow<Tidying?>(null)
    private val tidyNames = TidyNames()
    private var tidyJob: Job? = null

    fun lookForMessyNames() {
        if (tidyJob?.isActive == true) return
        tidyJob = viewModelScope.launch {
            library.first { it.loaded }
            val songs = withContext(Dispatchers.Default) { library.value.songs.filter(tidyNames::needs) }
            tidying.value = Tidying(0, songs.size)
            var failures = 0
            for (song in songs) {
                val suggestion = try {
                    if (failures < 3) tidyNames.suggest(song).also { failures = 0 } else tidyNames.offline(song)
                } catch (e: IOException) {
                    failures++
                    tidyNames.offline(song)
                }
                tidying.value = tidying.value?.let { it.copy(checked = it.checked + 1, found = it.found + listOfNotNull(suggestion), offline = failures > 0) }
            }
        }
    }

    fun tidy(chosen: List<TidySuggestion>) {
        if (chosen.isEmpty() || tidying.value?.applied != null) return
        tidying.value = tidying.value?.copy(applied = 0)
        app.scope.launch {
            val saved = try {
                repository.tidy(chosen, ::downloadBytes) { done -> tidying.value = tidying.value?.copy(applied = done) }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                emptyList()
            }
            saved.forEach { app.lyrics.searchAgain(it.fileKey) }
            player.refresh(saved)
            val done = saved.mapTo(HashSet()) { it.id }
            tidying.value = tidying.value?.let { it.copy(found = it.found.filter { s -> s.song.id !in done }, applied = null) }
            say(if (saved.isEmpty()) "Não foi possível salvar as mudanças." else if (saved.size == 1) "1 música arrumada." else "${saved.size} músicas arrumadas.")
        }
    }

    // ---- Mixes e pesquisa pela letra ----------------------------------------------------------------

    /** As playlists que o app monta sozinho; sem as que não estão no celular. */
    val mixes: StateFlow<List<Mix>> = combine(library.filter { it.loaded }, repository.dao.observeListens(), missing) { lib, listens, gone -> mixes(lib.songs.filter { it.id !in gone }, listens) }
        .flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /** Os artistas em seus países, para o mapa. */
    val world: StateFlow<WorldArtists> = combine(library.filter { it.loaded }, repository.dao.observeOrigins().conflate()) { lib, origins -> worldArtists(lib.songs, origins) }
        .flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), WorldArtists())

    /** Os integrantes de cada grupo, pelo nome dele em [comparable]. */
    val bandMembers: StateFlow<Map<String, List<BandMember>>> = repository.dao.observeBandMembers().conflate().map { all -> all.groupBy { it.band } }
        .flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyMap())

    fun chooseCountry(artist: String, code: String) {
        viewModelScope.launch {
            repository.dao.saveOrigins(listOf(ArtistOrigin(comparable(artist), code, "", ArtistOrigin.CHOSEN, System.currentTimeMillis())))
            say("$artist agora está em ${countryName(code)}.")
        }
    }

    suspend fun similar(song: Song): List<Song> = withContext(Dispatchers.Default) {
        val gone = missing.value
        similarTo(song, library.value.songs.filter { it.id !in gone }, repository.dao.allListens())
    }

    /** O ritmo de cada música, pela chave do arquivo. */
    val rhythms: StateFlow<Map<String, Rhythm>> = repository.dao.observeRhythms().conflate().map { all -> all.associate { it.fileKey to Rhythm(it.bpm, it.energy) } }
        .flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyMap())

    suspend fun workoutSongs(pace: Pace, minutes: Int): List<Song> = withContext(Dispatchers.Default) {
        val gone = missing.value
        val plays = repository.dao.allListens().groupingBy { it.fileKey }.eachCount()
        workout(library.value.songs.filter { it.id !in gone && drive.canPlayNow(it) }, repository.dao.rhythms().associate { it.fileKey to Rhythm(it.bpm, it.energy) }, pace, minutes, plays)
    }

    suspend fun lyricsIndex(): LyricsIndex = withContext(Dispatchers.Default) { LyricsIndex(repository.dao.allLyrics()) }

    /** Um pedido feito ao assistente: "toque Numb no AdrielMusic". */
    fun playRequest(text: String) {
        viewModelScope.launch {
            library.first { it.loaded }
            val choice = CarLibrary(repository).let { car -> if (text.isBlank()) car.anything().songs else car.request(text)?.songs.orEmpty() }
            if (choice.isEmpty()) say("Não encontrei “$text” na sua biblioteca.") else playAll(choice, shuffle = false)
        }
    }

    /** O que está sendo feito, com o andamento de 0 a 1 quando dá para saber. */
    data class BackupWork(val label: String, val progress: Float?)

    val backupWork = MutableStateFlow<BackupWork?>(null)
    val restored = MutableStateFlow<RestoredBackup?>(null)

    suspend fun songsInsideApp() = repository.songsInsideApp()

    fun saveBackup(target: Uri, withAudio: Boolean) = backup("Salvando a cópia…", "Não foi possível salvar a cópia. Veja se há espaço livre.") { progress ->
        repository.saveBackup(target, app.settings.export(), withAudio, progress)
        updateSettings { it.copy(lastBackupAt = System.currentTimeMillis()) }
        say("Cópia de segurança salva.")
    }

    fun restoreBackup(source: Uri) = backup("Restaurando a cópia…", "Não foi possível ler esta cópia. Nada foi mudado no app.") { progress ->
        val result = repository.restoreBackup(source, progress)
        app.settings.import(result.settings)
        restored.value = result
    }

    private fun backup(label: String, error: String, work: suspend ((Float?) -> Unit) -> Unit) {
        if (!backupWork.compareAndSet(null, BackupWork(label, null))) return
        app.scope.launch {
            try {
                work { backupWork.value = BackupWork(label, it) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                say((e as? BackupException)?.message ?: error)
            } finally {
                backupWork.value = null
            }
        }
    }

    // ---- Estatísticas ---------------------------------------------------------------------------

    /** O gênero de cada música, para as estatísticas. */
    private val genreOf = library.filter { it.loaded }.map { lib -> lib.songs.filter { it.genre.isNotEmpty() }.associate { it.fileKey to it.genre } }.distinctUntilChanged()

    /** Nulo enquanto carrega. */
    val listening: StateFlow<ListeningHistory?> = combine(repository.dao.observeListens(), genreOf) { listens, genres -> listeningHistory(listens, genres = genres) }
        .flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /** Metas e conquistas; nulo enquanto carrega. */
    val goals: StateFlow<Goals?> = combine(repository.dao.observeListens(), genreOf) { listens, genres -> goals(listens, genres = genres) }
        .flowOn(Dispatchers.Default).onEach(::celebrate).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    private var lastGoals: Goals? = null

    /** Avisa na hora em que uma audição completa uma conquista ou a meta; restaurar uma cópia não conta. */
    private fun celebrate(now: Goals) {
        val before = lastGoals
        lastGoals = now
        if (before == null || now.listens - before.listens !in 0..1) return
        val goal = settings.value.monthGoal
        val reached = goal > 0 && goal in before.monthMinutes + 1..now.monthMinutes
        val won = now.achievements.zip(before.achievements).filter { (a, b) -> a.unlocked && !b.unlocked }.map { it.first.name }
        if (reached) say("Você bateu a meta do mês: $goal minutos!")
        val evolved = if (now.level > before.level) " Seu personagem evoluiu: ${AVATAR_STAGES[now.level].name}!" else ""
        if (won.isNotEmpty()) say((if (won.size == 1) "Conquista: ${won[0]}!" else "Conquistas: ${won.joinToString(", ")}!") + evolved)
    }

    /** As músicas do ranking que ainda estão na biblioteca, na mesma ordem. */
    fun songsOf(top: List<TopSong>): List<Song> {
        val byKey = library.value.songs.associateBy { it.fileKey }
        return top.mapNotNull { byKey[it.fileKey] }
    }

    fun clearListening() {
        viewModelScope.launch { repository.dao.clearListens() }
    }

    // ---- Reprodução -----------------------------------------------------------------------------

    /** Toca a partir de [index], pulando o que não está no aparelho. Falso se a escolhida sumiu. */
    fun play(songs: List<Song>, index: Int): Boolean {
        val gone = missing.value
        val chosen = songs[index]
        if (chosen.id in gone) return false
        val available = songs.filter { it.id !in gone }
        player.play(available, available.indexOf(chosen))
        return true
    }

    fun playAll(songs: List<Song>, shuffle: Boolean) {
        val available = songs.filter { it.id !in missing.value }
        when {
            available.isEmpty() -> say("Nenhuma dessas músicas está no celular.")
            shuffle -> player.playShuffled(available)
            else -> player.playInOrder(available)
        }
    }

    /** As músicas que não voltam nas buscas. */
    val removedFiles = repository.removedFiles.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    fun bringBack(files: List<IgnoredFile>) {
        app.scope.launch {
            val back = repository.bringBack(files)
            val lost = files.size - back
            say(
                when {
                    lost == 0 -> if (back == 1) "“${files[0].displayTitle}” voltou para a biblioteca." else "$back músicas voltaram para a biblioteca."
                    back == 0 -> "Não achei o arquivo no celular. Se ele estiver em outra pasta, use “Escolher arquivos”."
                    else -> "${if (back == 1) "1 música voltou" else "$back músicas voltaram"}. De $lost não achei o arquivo no celular."
                },
            )
        }
    }

    /** Recomeçar do zero: a próxima busca pedida traz estas de novo, mas não as que já tinham sido retiradas. */
    fun clearLibrary(songs: List<Song>) = removeSongs(songs, keepOut = false)

    fun removeSongs(songs: List<Song>, keepOut: Boolean = true) {
        player.forget(songs.map { it.id }.toSet())
        app.scope.launch {
            forgetKaraoke(songs)
            repository.removeSongs(songs, keepOut)
            say(if (songs.size == 1) "“${songs[0].title}” saiu da biblioteca." else "${songs.size} músicas saíram da biblioteca.")
        }
    }

    private fun forgetKaraoke(songs: List<Song>) {
        songs.forEach { karaoke.cancel(it.id) }
        karaoke.delete(songs.map { it.fileKey })
    }

    fun toggleFavorite(song: Song) {
        viewModelScope.launch { repository.toggleFavorite(song) }
    }

    fun playNext(song: Song) {
        player.playNext(listOf(song))
        say("“${song.title}” vai tocar a seguir.")
    }

    fun addToQueue(song: Song) {
        player.addToQueue(listOf(song))
        say("“${song.title}” entrou na fila.")
    }

    // ---- Playlists ----------------------------------------------------------------------------

    /** Criada vazia, a playlist é aberta em seguida por [open]; criada com músicas, só avisa. */
    fun createPlaylist(name: String, songs: List<Song>, open: (Long) -> Unit) {
        viewModelScope.launch {
            val id = repository.dao.insertPlaylist(Playlist(name = name.trim(), createdAt = System.currentTimeMillis()))
            repository.dao.addToPlaylist(id, songs.map { it.id })
            if (songs.isEmpty()) open(id) else say("Playlist “${name.trim()}” criada com ${songCount(songs.size)}.")
        }
    }

    fun addToPlaylist(playlistId: Long, playlistName: String, songs: List<Song>) {
        viewModelScope.launch {
            val added = repository.dao.addToPlaylist(playlistId, songs.map { it.id })
            say(
                when {
                    added == 0 && songs.size == 1 -> "Essa música já está em “$playlistName”."
                    added == 1 -> "1 música adicionada a “$playlistName”."
                    else -> "$added músicas adicionadas a “$playlistName”."
                },
            )
        }
    }

    /** [newCover] é a imagem recém-escolhida; [removeCover] volta para a capa automática. */
    fun editPlaylist(id: Long, name: String, newCover: Uri?, removeCover: Boolean) {
        viewModelScope.launch {
            val current = repository.dao.playlistCover(id)
            val cover = when {
                newCover != null -> repository.saveCover(newCover) ?: current.also { say("Não foi possível usar essa imagem.") }
                removeCover -> null
                else -> current
            }
            repository.dao.editPlaylist(id, name.trim(), cover)
        }
    }

    fun deletePlaylist(id: Long, name: String) {
        viewModelScope.launch {
            repository.dao.deletePlaylist(id)
            repository.dao.stopKeeping(KeptOffline.playlist(id))
            say("Playlist “$name” excluída.")
        }
    }

    fun removeFromPlaylist(playlistId: Long, song: Song) {
        viewModelScope.launch { repository.dao.removeFromPlaylist(playlistId, song.id) }
    }

    fun reorderPlaylist(playlistId: Long, songIds: List<Long>) {
        viewModelScope.launch { repository.dao.reorderPlaylist(playlistId, songIds) }
    }

    override fun onCleared() {
        player.disconnect()
        online.release()
    }
}

private fun ImportResult.describe(whenEmpty: String): String {
    fun count(n: Int, one: String, many: String) = if (n == 1) "1 $one" else "$n $many"
    val parts = buildList {
        if (added > 0) add(count(added, "música adicionada", "músicas adicionadas"))
        if (duplicates > 0) add(count(duplicates, "já estava na biblioteca", "já estavam na biblioteca"))
        if (removed > 0) add(count(removed, "retirada por você ficou de fora", "retiradas por você ficaram de fora"))
        if (failed > 0) add(count(failed, "arquivo não pôde ser lido", "arquivos não puderam ser lidos"))
    }
    return if (parts.isEmpty()) whenEmpty else parts.joinToString(", ") + "."
}

internal fun buildLibrary(songs: List<Song>, sort: SongSort): Library {
    val collator = Collator.getInstance(Locale.forLanguageTag("pt-BR")).apply { strength = Collator.PRIMARY }
    // Nomes desconhecidos (vazios) vão para o fim da lista.
    val names = Comparator<String> { a, b ->
        when {
            a.isBlank() != b.isBlank() -> if (a.isBlank()) 1 else -1
            else -> collator.compare(a, b)
        }
    }
    fun by(selector: (Song) -> String) = Comparator<Song> { a, b -> names.compare(selector(a), selector(b)) }
    val byTitle = by { it.title }
    val order: Comparator<Song> = when (sort) {
        SongSort.TITLE -> byTitle
        SongSort.ARTIST -> by { it.artist }.then(byTitle)
        SongSort.ALBUM -> by { it.album }.thenBy { it.trackNumber }.then(byTitle)
        SongSort.RECENT -> compareByDescending<Song> { it.addedAt }.then(byTitle)
        SongSort.DURATION -> compareBy<Song> { it.playMs }.then(byTitle)
    }
    val albums = songs.groupBy { it.albumKey }
        .map { (key, list) ->
            val first = list.first()
            val artist = if (key.isEmpty()) "" else first.albumArtist.ifBlank { first.artist }
            Album(key, first.album, artist, list.sortedWith(compareBy<Song> { it.trackNumber }.then(byTitle)))
        }
        .sortedWith { a, b -> names.compare(a.name, b.name) }
    return Library(
        songs = songs.sortedWith(order),
        artists = songs.groupBy { it.artist.lowercase() }.values
            .map { Artist(it.first().artist, it.sortedWith(byTitle)) }
            .sortedWith { a, b -> names.compare(a.name, b.name) },
        albums = albums,
        favorites = songs.filter { it.isFavorite }.sortedByDescending { it.favoritedAt },
        recentlyPlayed = songs.filter { it.lastPlayedAt > 0 }.sortedByDescending { it.lastPlayedAt }.take(20),
        recentlyAdded = songs.sortedByDescending { it.addedAt }.take(20),
        genres = songs.groupBy { it.genre }.map { (name, list) -> Genre(name, list.sortedWith(byTitle)) }
            .sortedWith(compareBy<Genre> { it.name.isEmpty() }.thenByDescending { it.songs.size }.thenBy(collator) { it.name }),
        languages = songs.groupBy { it.language }.map { (tag, list) -> Language(tag, list.sortedWith(byTitle)) }
            .sortedWith(compareBy<Language> { it.tag.isEmpty() }.thenByDescending { it.songs.size }.thenBy(collator) { it.name }),
        recentAlbums = albums.filter { a -> a.key.isNotEmpty() && a.songs.any { it.lastPlayedAt > 0 } }
            .sortedByDescending { a -> a.songs.maxOf { it.lastPlayedAt } }.take(6),
        byId = songs.associateBy { it.id },
        loaded = true,
    )
}

/** Para a pesquisa ignorar acentos e maiúsculas: "coracao" encontra "Coração". */
internal fun String.searchable(): String =
    Normalizer.normalize(this, Normalizer.Form.NFD).replace(Regex("\\p{Mn}+"), "").lowercase()

fun formatTime(ms: Long): String {
    val s = ms / 1000
    return if (s >= 3600) "%d:%02d:%02d".format(s / 3600, s / 60 % 60, s % 60) else "%d:%02d".format(s / 60, s % 60)
}

fun songCount(n: Int) = if (n == 1) "1 música" else "$n músicas"

/** "48 min" ou "1 h 05 min". */
fun formatDuration(ms: Long): String {
    val minutes = (ms / 60_000).coerceAtLeast(1)
    return if (minutes < 60) "$minutes min" else "%d h %02d min".format(minutes / 60, minutes % 60)
}
