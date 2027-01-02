package com.adrielmusic.app.ui

import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.result.IntentSenderRequest
import androidx.activity.compose.rememberLauncherForActivityResult
import android.app.Activity
import androidx.compose.material.icons.rounded.Category
import androidx.compose.material.icons.rounded.Language
import com.adrielmusic.app.data.Genre
import com.adrielmusic.app.data.Language
import com.adrielmusic.app.ui.screens.TrimScreen
import com.adrielmusic.app.ui.screens.GoalsScreen
import com.adrielmusic.app.ui.screens.RestoredDialog
import com.adrielmusic.app.ui.screens.BackupProgress
import com.adrielmusic.app.ui.screens.BackupScreen
import com.adrielmusic.app.ui.screens.ComputerScreen
import android.os.Build
import com.adrielmusic.app.share.ShareContent
import com.adrielmusic.app.share.SongShare
import com.adrielmusic.app.ui.screens.DuplicatesScreen
import com.adrielmusic.app.ui.screens.RemovedScreen
import androidx.compose.material3.AlertDialog
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.BarChart
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.adrielmusic.app.R
import com.adrielmusic.app.data.ImportProgress
import com.adrielmusic.app.data.Song
import com.adrielmusic.app.data.SongList
import com.adrielmusic.app.online.spotifyLink
import com.adrielmusic.app.data.TopSong
import com.adrielmusic.app.data.albumKey
import com.adrielmusic.app.online.ActiveDownload
import com.adrielmusic.app.playback.KaraokeWork
import com.adrielmusic.app.ui.screens.DetailScreen
import com.adrielmusic.app.ui.screens.HomeScreen
import com.adrielmusic.app.ui.screens.LibraryFilter
import com.adrielmusic.app.ui.screens.LibraryScreen
import com.adrielmusic.app.ui.screens.MiniPlayer
import com.adrielmusic.app.ui.screens.OnlineScreen
import com.adrielmusic.app.ui.screens.PickSongsScreen
import com.adrielmusic.app.ui.screens.PlayerLinks
import com.adrielmusic.app.ui.screens.PlayerScreen
import com.adrielmusic.app.ui.screens.PlaylistsScreen
import com.adrielmusic.app.ui.screens.RetrospectiveScreen
import com.adrielmusic.app.ui.screens.SearchScreen
import com.adrielmusic.app.ui.screens.SettingsScreen
import com.adrielmusic.app.ui.screens.SongActions
import com.adrielmusic.app.ui.screens.PeriodScreen
import com.adrielmusic.app.ui.screens.StatsActions
import com.adrielmusic.app.ui.screens.StatsDetail
import com.adrielmusic.app.ui.screens.StatsDetailScreen
import com.adrielmusic.app.ui.screens.StatsScreen
import com.adrielmusic.app.data.Mix
import com.adrielmusic.app.data.KeptOffline
import com.adrielmusic.app.drive.lacksOriginal
import com.adrielmusic.app.ui.screens.WorkoutScreen
import com.adrielmusic.app.data.Span
import com.adrielmusic.app.data.comparable
import com.adrielmusic.app.ui.screens.BandMembers
import com.adrielmusic.app.ui.screens.CountryScreen
import com.adrielmusic.app.ui.screens.DriveScreen
import com.adrielmusic.app.ui.screens.MixScreen
import com.adrielmusic.app.ui.screens.TidyScreen
import androidx.compose.runtime.produceState
import com.adrielmusic.app.data.mainArtist
import com.adrielmusic.app.data.songsWithArtist
import java.time.LocalDate
import com.adrielmusic.app.ui.screens.WaitingSongsScreen
import com.adrielmusic.app.ui.screens.WebScreen
import kotlinx.coroutines.delay

private enum class Tab(val route: String, val label: String, val icon: ImageVector) {
    HOME("home", "Início", Icons.Rounded.Home),
    LIBRARY("library", "Biblioteca", Icons.Rounded.LibraryMusic),
    PLAYLISTS("playlists", "Playlists", Icons.AutoMirrored.Rounded.QueueMusic),
    STATS("stats", "Estatísticas", Icons.Rounded.BarChart),
}

@Composable
fun AppRoot(
    vm: MusicViewModel, sharedLink: String?, onSharedLinkSeen: () -> Unit,
    showPlayer: Boolean, setShowPlayer: (Boolean) -> Unit, splashDone: Boolean, onSplashDone: () -> Unit,
) {
    val library by vm.library.collectAsStateWithLifecycle()
    val playlists by vm.playlists.collectAsStateWithLifecycle()
    val settings by vm.settings.collectAsStateWithLifecycle()
    val playerState by vm.player.state.collectAsStateWithLifecycle()
    val progress by vm.importProgress.collectAsStateWithLifecycle()
    val downloads by vm.downloads.collectAsStateWithLifecycle()
    val karaokeWork by vm.karaoke.work.collectAsStateWithLifecycle()
    val speechBytes by vm.verseTiming.bytes.collectAsStateWithLifecycle()
    val karaokeReady by vm.karaoke.ready.collectAsStateWithLifecycle()
    val computersOn by vm.computers.enabled.collectAsStateWithLifecycle()
    val missingIds by vm.missing.collectAsStateWithLifecycle()
    val listening by vm.listening.collectAsStateWithLifecycle()
    val nav = rememberNavController()
    val snackbar = remember { SnackbarHostState() }
    var listToCreate by remember { mutableStateOf<SongList?>(null) }
    var forgetting by remember { mutableStateOf<Long?>(null) }
    val waiting by vm.missingEntries.collectAsStateWithLifecycle()
    val importActions = rememberImportActions(vm) { listToCreate = it }

    val removedFiles by vm.removedFiles.collectAsStateWithLifecycle()
    var showImport by remember { mutableStateOf(false) }
    var spotifyAddress by rememberSaveable { mutableStateOf<String?>(null) }
    val readingSpotify by vm.readingSpotify.collectAsStateWithLifecycle()
    val onlineState by vm.online.state.collectAsStateWithLifecycle()
    LaunchedEffect(sharedLink) {
        if (sharedLink != null) {
            // Outro texto também abre a caixa, que explica quais links servem.
            spotifyAddress = spotifyLink(sharedLink) ?: sharedLink
            setShowPlayer(false)
            onSharedLinkSeen()
        }
    }
    var menu by remember { mutableStateOf<MenuTarget?>(null) }
    var choosePlaylistFor by remember { mutableStateOf<List<Song>?>(null) }
    var newPlaylistWith by remember { mutableStateOf<List<Song>?>(null) }
    var editing by remember { mutableStateOf<Long?>(null) }
    var unavailable by remember { mutableStateOf<Song?>(null) }
    var libraryFilter by rememberSaveable { mutableStateOf(LibraryFilter.SONGS) }
    var deleting by remember { mutableStateOf<Pair<Long, String>?>(null) }
    var removing by remember { mutableStateOf<List<Song>?>(null) }
    var sharing by remember { mutableStateOf<ShareContent?>(null) }
    var showSleep by rememberSaveable { mutableStateOf(false) }
    var showEqualizer by rememberSaveable { mutableStateOf(false) }
    var missing by remember { mutableStateOf<List<Song>?>(null) }
    var editingSong by rememberSaveable { mutableStateOf<Long?>(null) }
    var choosingGenre by remember { mutableStateOf<List<Song>?>(null) }
    var choosingLanguage by remember { mutableStateOf<List<Song>?>(null) }
    var showTv by rememberSaveable { mutableStateOf(false) }
    val tvName by vm.tvName.collectAsStateWithLifecycle()
    val bandMembers by vm.bandMembers.collectAsStateWithLifecycle()
    val world by vm.world.collectAsStateWithLifecycle()
    val mixes by vm.mixes.collectAsStateWithLifecycle()
    val keptItems by vm.keptItems.collectAsStateWithLifecycle()
    val erase = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { vm.filesErased(it.resultCode == Activity.RESULT_OK) }
    val autoErase by vm.autoErase.collectAsStateWithLifecycle()
    LaunchedEffect(autoErase) {
        val ask = autoErase ?: return@LaunchedEffect
        vm.autoErase.value = null
        runCatching { erase.launch(IntentSenderRequest.Builder(ask.intentSender).build()) }
    }
    /** Só há o que manter offline quando as músicas podem sair do celular. */
    fun offlineMenu(item: String, name: String) = if (settings.driveAccount.isEmpty()) emptyList() else (item in keptItems).let { on -> listOf((if (on) "Não manter mais offline" else "Manter offline") to { vm.keepOffline(item, name, !on) }) }
    fun offlineText(item: String, songs: List<Song>) = if (settings.driveAccount.isEmpty() || item !in keptItems) "" else songs.count { it.lacksOriginal }.let { away -> if (away == 0) "\nOffline, com a qualidade original" else "\nOriginais no celular: ${songs.size - away} de ${songs.size}" }
    val goals by vm.goals.collectAsStateWithLifecycle()
    val backupWork by vm.backupWork.collectAsStateWithLifecycle()
    val restored by vm.restored.collectAsStateWithLifecycle()
    val creatingRingtone by vm.creatingRingtone.collectAsStateWithLifecycle()

    LaunchedEffect(Unit) {
        vm.messages.collect {
            snackbar.currentSnackbarData?.dismiss()
            snackbar.showSnackbar(it)
        }
    }

    fun share(song: Song) { sharing = SongShare(song.title, song.displayArtist, song.artworkPath) }
    fun openArtist(name: String) = nav.navigate("artist?name=${Uri.encode(name)}")
    fun openArtistOf(song: Song) = openArtist(mainArtist(song.artist) { name -> library.artists.any { it.name.equals(name, ignoreCase = true) } })
    fun openAlbum(key: String) = nav.navigate("album?key=${Uri.encode(key)}")
    fun openLanguage(tag: String) = nav.navigate("language?tag=${Uri.encode(tag)}")
    fun openGenre(name: String) = nav.navigate("genre?name=${Uri.encode(name)}")
    fun openOnline(query: String) = nav.navigate("online?q=${Uri.encode(query)}")
    fun openWeb(query: String) = nav.navigate("web?q=${Uri.encode(query)}")
    fun openLibrary(filter: LibraryFilter) { libraryFilter = filter; nav.openTab(Tab.LIBRARY) }
    fun actions(playlist: PlaylistContext? = null) = SongActions(
        playerState, missingIds, { songs, i -> if (!vm.play(songs, i)) unavailable = songs[i] }, vm::playAll, { menu = MenuTarget(it, playlist) },
    )

    fun playTop(top: List<TopSong>, index: Int) {
        val songs = vm.songsOf(top)
        val at = songs.indexOfFirst { it.fileKey == top[index].fileKey }
        when {
            songs.isEmpty() || (index > 0 && at < 0) -> vm.say("Essa música não está mais na biblioteca.")
            !vm.play(songs, at.coerceAtLeast(0)) -> unavailable = songs[at.coerceAtLeast(0)]
        }
    }

    fun openStats(span: Span, start: LocalDate, detail: StatsDetail?) = nav.navigate("stats/$span/$start" + if (detail == null) "" else "?detail=$detail")
    val stats = StatsActions(
        ::playTop, { name -> if (library.artists.any { it.name.equals(name, ignoreCase = true) }) openArtist(name) else vm.say("Não há mais músicas de $name na biblioteca.") },
        ::openGenre, { sharing = it }, { nav.navigate("year/$it") }, ::openStats,
    )
    val current = playerState.songId?.let(library.byId::get)

    Box(Modifier.fillMaxSize()) {
        Scaffold(
            containerColor = MaterialTheme.colorScheme.background,
            contentWindowInsets = WindowInsets(0, 0, 0, 0),
            snackbarHost = { SnackbarHost(snackbar) },
            bottomBar = {
                Column(Modifier.background(MaterialTheme.colorScheme.surfaceContainerLow)) {
                    progress?.let { ImportBar(it) }
                    karaokeWork.firstOrNull()?.let { KaraokeBar(it, karaokeWork.size) { karaokeWork.forEach { w -> vm.karaoke.cancel(w.songId) } } }
                    if (downloads.isNotEmpty()) DownloadBar(downloads.values.toList(), vm::cancelDownloads)
                    if (current != null) MiniPlayer(current, playerState, vm.player) { setShowPlayer(true) }
                    BottomBar(nav)
                }
            },
        ) { padding ->
            NavHost(
                nav, Tab.HOME.route, Modifier.padding(padding).consumeWindowInsets(padding),
                enterTransition = { fadeIn(tween(180)) }, exitTransition = { fadeOut(tween(120)) },
            ) {
                composable(Tab.HOME.route) {
                    HomeScreen(
                        library, playlists, listening, goals, settings.monthGoal, { nav.navigate("goals") }, actions(), importActions.scanDevice, importActions.pickFiles, { showImport = true },
                        { nav.openTab(Tab.STATS) }, { openStats(Span.MONTH, it, StatsDetail.SONGS) }, { nav.navigate("year/$it") }, ::playTop, { nav.navigate("search") }, { nav.navigate("settings") }, vm.player::togglePlay, { nav.navigate("favorites") },
                        ::openLibrary, { nav.openTab(Tab.PLAYLISTS) }, { nav.navigate("playlist/$it") }, { openArtist(it.name) }, { openAlbum(it.key) },
                        mixes, { nav.navigate("mix?id=${Uri.encode(it.id)}") }, { nav.navigate("workout") },
                    )
                }
                composable("mix?id={id}", listOf(navArgument("id") { type = NavType.StringType; defaultValue = "" })) { entry ->
                    val id = entry.arguments?.getString("id").orEmpty()
                    // À meia-noite, ou ao ouvir uma esquecida, a lista muda; a aberta continua como estava.
                    var mix by remember(id) { mutableStateOf<Mix?>(null) }
                    if (mix == null) mix = mixes.firstOrNull { it.id == id }
                    mix?.let { MixScreen(it, library, actions(), nav::navigateUp) { name, songs -> vm.createPlaylist(name, songs) {} } }
                }
                composable("similar/{id}", listOf(navArgument("id") { type = NavType.LongType })) { entry ->
                    library.byId[entry.arguments?.getLong("id")]?.let { song ->
                        val mix by produceState<Mix?>(null, song.id) { value = Mix("", "Parecidas com “${song.title}”", "Pelo gênero, artista, idioma e o que você ouve junto", vm.similar(song)) }
                        mix?.let { MixScreen(it, library, actions(), nav::navigateUp) { name, songs -> vm.createPlaylist(name, songs) {} } }
                    }
                }
                composable("workout") {
                    val rhythms by vm.rhythms.collectAsStateWithLifecycle()
                    WorkoutScreen(library, rhythms, settings.findRhythm, actions(), vm::workoutSongs, nav::navigateUp, { on -> vm.updateSettings { it.copy(findRhythm = on) } }) { name, songs -> vm.createPlaylist(name, songs) {} }
                }
                composable("tidy") {
                    val tidying by vm.tidying.collectAsStateWithLifecycle()
                    LaunchedEffect(Unit) { vm.lookForMessyNames() }
                    TidyScreen(tidying, nav::navigateUp, vm::tidy)
                }
                composable("country?code={code}", listOf(navArgument("code") { type = NavType.StringType; defaultValue = "" })) { entry ->
                    CountryScreen(entry.arguments?.getString("code").orEmpty(), world, bandMembers, nav::navigateUp, ::openArtist, vm::artistPage, vm::artistPhoto, vm::chooseCountry)
                }
                composable("drive") { DriveScreen(vm, library, settings, nav::navigateUp) }
                composable(Tab.LIBRARY.route) {
                    LibraryScreen(
                        library, playlists, libraryFilter, settings.sort, actions(), { libraryFilter = it }, { s -> vm.updateSettings { it.copy(sort = s) } },
                        importActions.scanDevice, importActions.pickFiles, { showImport = true }, { nav.navigate("search") },
                        { newPlaylistWith = emptyList() }, { nav.navigate("playlist/$it") }, { openArtist(it.name) }, { openAlbum(it.key) }, { openGenre(it.name) }, { openLanguage(it.tag) },
                        world, settings.findCountries, { nav.navigate("country?code=$it") },
                    )
                }
                composable(Tab.PLAYLISTS.route) {
                    PlaylistsScreen(
                        playlists, library.favorites.size, { nav.navigate("favorites") }, { nav.navigate("playlist/$it") },
                        { newPlaylistWith = emptyList() }, importActions.pickList,
                    )
                }
                composable(Tab.STATS.route) { StatsScreen(listening, stats) }
                composable("stats/{span}/{start}?detail={detail}", listOf(navArgument("detail") { type = NavType.StringType; nullable = true })) { entry ->
                    val span = Span.valueOf(entry.arguments?.getString("span")!!)
                    val start = LocalDate.parse(entry.arguments?.getString("start"))
                    val detail = entry.arguments?.getString("detail")?.let(StatsDetail::valueOf)
                    listening?.let {
                        if (detail == null) PeriodScreen(it, span, start, stats, nav::navigateUp) else StatsDetailScreen(it, span, start, detail, stats, nav::navigateUp)
                    }
                }
                composable("year/{year}", listOf(navArgument("year") { type = NavType.IntType })) { entry ->
                    val year = entry.arguments?.getInt("year") ?: 0
                    listening?.let { history ->
                        val top = history[Span.YEAR, LocalDate.of(year, 1, 1)].songs.take(50)
                        // Fica vazia se o histórico for apagado.
                        if (top.isNotEmpty()) RetrospectiveScreen(year, history, nav::navigateUp, { vm.playAll(vm.songsOf(top), false) }, { sharing = it }) {
                            vm.createPlaylist("Mais ouvidas de $year", vm.songsOf(top)) {}
                        }
                    }
                }
                composable("settings") {
                    SettingsScreen(
                        settings, library.songs.size, library.songs.count { it.isOnlyCopy }, vm::updateSettings, importActions.pickFiles,
                        importActions.scanDevice, { vm.findMissing { missing = it } }, { vm.clearLibrary(library.songs) }, vm::clearListening,
                        { showEqualizer = true }, { nav.navigate("duplicates") }, removedFiles.size, { nav.navigate("removed") }, { nav.navigate("backup") }, { nav.navigate("tidy") }, { nav.navigate("drive") }, { showTv = true }, computersOn, { nav.navigate("computer") }, karaokeReady.size, karaokeReady.values.sum(), vm.karaoke::deleteAll, speechBytes, vm.verseTiming::deletePacks, { vm.say("Este celular não permite janelas sobre outros apps.") }, nav::navigateUp,
                    )
                }
                composable("backup") {
                    BackupScreen(settings.lastBackupAt, vm::songsInsideApp, vm::say, nav::navigateUp, vm::saveBackup, vm::restoreBackup, settings, vm::chooseBackupFolder, vm::stopAutoBackup, vm::autoBackupNow)
                }
                composable("computer") {
                    ComputerScreen(vm.computers, vm::listenOnComputer, nav::navigateUp)
                }
                composable("goals") {
                    goals?.let { GoalsScreen(it, settings.monthGoal, settings.visualEffects, { v -> vm.updateSettings { it.copy(monthGoal = v) } }, ::openGenre, nav::navigateUp) }
                }
                composable("trim/{id}", listOf(navArgument("id") { type = NavType.LongType })) { entry ->
                    library.byId[entry.arguments?.getLong("id")]?.let { song ->
                        TrimScreen(song, creatingRingtone, vm::say, nav::navigateUp, { start, end -> vm.trim(song, start, end) }) { start, end, onDone ->
                            if (Build.VERSION.SDK_INT >= 29) vm.createRingtone(song, start, end, onDone)
                        }
                    }
                }
                composable("duplicates") {
                    DuplicatesScreen(library.songs, missingIds, nav::navigateUp, { vm.playAll(listOf(it), false) }, vm::keepOnly, vm::findArtist)
                }
                composable("removed") { RemovedScreen(removedFiles, nav::navigateUp, vm::bringBack) }
                composable("search") {
                    SearchScreen(library, actions(), nav::navigateUp, { openArtist(it.name) }, { openAlbum(it.key) }, { openGenre(it.name) }, { openLanguage(it.tag) }, ::openOnline, ::openWeb, { spotifyAddress = it }, vm::lyricsIndex)
                }
                composable("online?q={q}", listOf(navArgument("q") { type = NavType.StringType; defaultValue = "" })) { entry ->
                    OnlineScreen(entry.arguments?.getString("q").orEmpty(), vm, library, downloads, nav::navigateUp, ::openWeb)
                }
                composable("web?q={q}", listOf(navArgument("q") { type = NavType.StringType; defaultValue = "" })) { entry ->
                    WebScreen(entry.arguments?.getString("q").orEmpty(), vm::download, vm::say, nav::navigateUp)
                }
                composable("playlist/{id}/waiting", listOf(navArgument("id") { type = NavType.LongType })) { entry ->
                    val id = entry.arguments?.getLong("id") ?: 0
                    WaitingSongsScreen(
                        playlists.firstOrNull { it.id == id }?.name.orEmpty(), waiting[id].orEmpty(), nav::navigateUp, importActions.scanDevice,
                        { forgetting = id }, onlineState.previewUrl, vm::togglePreview, vm.online::stopPreview, ::openOnline, vm::say,
                    )
                }
                composable("playlist/{id}/add", listOf(navArgument("id") { type = NavType.LongType })) { entry ->
                    val id = entry.arguments?.getLong("id") ?: 0
                    val songs by remember(id) { vm.playlistSongs(id) }.collectAsStateWithLifecycle(null)
                    val name = playlists.firstOrNull { it.id == id }?.name.orEmpty()
                    songs?.let { inside ->
                        PickSongsScreen(name, library.songs, remember(inside) { inside.mapTo(HashSet()) { it.id } }, nav::navigateUp) {
                            nav.navigateUp()
                            vm.addToPlaylist(id, name, it)
                        }
                    }
                }
                composable("favorites") {
                    DetailScreen(
                        "Favoritas", songCount(library.favorites.size) + offlineText(KeptOffline.FAVORITES, library.favorites), null, Icons.Rounded.Favorite, library.favorites, actions(),
                        nav::navigateUp, emptyText = "Toque no coração de uma música para guardá-la aqui.", menuItems = offlineMenu(KeptOffline.FAVORITES, "Tudo nas favoritas"),
                    )
                }
                composable("artist?name={name}", listOf(navArgument("name") { type = NavType.StringType; defaultValue = "" })) { entry ->
                    val name = entry.arguments?.getString("name").orEmpty()
                    val artist = library.artists.firstOrNull { it.name.equals(name, ignoreCase = true) }
                    val own = artist?.songs.orEmpty()
                    // As que ele divide com outros artistas ficam no fim.
                    val shared = remember(library.songs, name) { songsWithArtist(library.songs, name) - own.toSet() }
                    val songs = own + shared
                    var page by remember(name) { mutableStateOf<ArtistPage>(ArtistPage.Loading) }
                    var tries by remember(name) { mutableIntStateOf(0) }
                    val online = rememberOnline()
                    var photo by remember(name) { mutableStateOf<PhotoState>(PhotoState.Loading) }
                    LaunchedEffect(name, tries, online) {
                        if (name.isBlank()) return@LaunchedEffect
                        if (page !is ArtistPage.Found) page = vm.artistPage(name)
                        if (photo !is PhotoState.Found) photo = vm.artistPhoto(name)
                    }
                    val cover = artist?.artworkPath ?: songs.firstNotNullOfOrNull { it.artworkPath }
                    DetailScreen(
                        artist?.displayName ?: name, songCount(songs.size) + if (shared.isNotEmpty() && own.isNotEmpty()) "\n${shared.size} com outros artistas" else "",
                        cover, Icons.Rounded.Person, songs, actions(), nav::navigateUp, roundArt = true,
                        photo = if (name.isBlank()) null else ({ ArtistPicture(artist?.displayName ?: name, photo, online, cover, it) }), photoCredit = (photo as? PhotoState.Found)?.photo?.credit.orEmpty(),
                        about = if (name.isBlank()) null else ({ Column { ArtistAbout(name, page) { page = ArtistPage.Loading; tries++ }; BandMembers(bandMembers[comparable(name)].orEmpty()) } }),
                    )
                }
                composable("genre?name={name}", listOf(navArgument("name") { type = NavType.StringType; defaultValue = "" })) { entry ->
                    val name = entry.arguments?.getString("name").orEmpty()
                    val genre = library.genres.firstOrNull { it.name == name } ?: Genre(name, emptyList())
                    DetailScreen(
                        genre.displayName, songCount(genre.songs.size) + vm.waitingGenre(genre.songs).let { if (it == 0) "" else "\nO app ainda procura o gênero de $it" }, genre.artworkPath, Icons.Rounded.Category, genre.songs, actions(), nav::navigateUp,
                        emptyText = if (name.isEmpty()) "Todas as suas músicas têm gênero." else "Nenhuma música deste gênero.",
                        menuItems = if (genre.songs.isEmpty()) emptyList() else listOf((if (name.isEmpty()) "Escolher o gênero de todas" else "Trocar o gênero de todas") to { choosingGenre = genre.songs }),
                        onAddSongs = if (name.isEmpty()) null else ({ nav.navigate("genre/add?name=${Uri.encode(name)}") }),
                    )
                }
                composable("language?tag={tag}", listOf(navArgument("tag") { type = NavType.StringType; defaultValue = "" })) { entry ->
                    val tag = entry.arguments?.getString("tag").orEmpty()
                    val language = library.languages.firstOrNull { it.tag == tag } ?: Language(tag, emptyList())
                    DetailScreen(
                        language.name, songCount(language.songs.size) + vm.waitingLanguage(language.songs).let { if (it == 0) "" else "\nO app ainda procura o idioma de $it" }, language.artworkPath, Icons.Rounded.Language, language.songs, actions(), nav::navigateUp,
                        emptyText = if (tag.isEmpty()) "Todas as suas músicas têm idioma." else "Nenhuma música neste idioma.",
                        menuItems = if (language.songs.isEmpty()) emptyList() else listOf((if (tag.isEmpty()) "Escolher o idioma de todas" else "Trocar o idioma de todas") to { choosingLanguage = language.songs }),
                    )
                }
                composable("genre/add?name={name}", listOf(navArgument("name") { type = NavType.StringType; defaultValue = "" })) { entry ->
                    val name = entry.arguments?.getString("name").orEmpty()
                    PickSongsScreen(name, library.songs, remember(library.genres) { library.genres.firstOrNull { it.name == name }?.songs.orEmpty().mapTo(HashSet()) { it.id } }, nav::navigateUp) {
                        nav.navigateUp()
                        vm.setGenre(it, name)
                    }
                }
                composable("album?key={key}", listOf(navArgument("key") { type = NavType.StringType; defaultValue = "" })) { entry ->
                    val key = entry.arguments?.getString("key").orEmpty()
                    val album = library.albums.firstOrNull { it.key == key }
                    DetailScreen(
                        album?.displayName ?: key.substringBefore('\u001F'),
                        listOfNotNull(album?.takeIf { it.key.isNotEmpty() }?.displayArtist, songCount(album?.songs?.size ?: 0)).joinToString("\n"),
                        album?.artworkPath, Icons.Rounded.Album, album?.songs.orEmpty(), actions(), nav::navigateUp,
                    )
                }
                composable("playlist/{id}", listOf(navArgument("id") { type = NavType.LongType })) { entry ->
                    val id = entry.arguments?.getLong("id") ?: 0
                    val songs by remember(id) { vm.playlistSongs(id) }.collectAsStateWithLifecycle(emptyList())
                    val summary = playlists.firstOrNull { it.id == id }
                    val name = summary?.name.orEmpty()
                    DetailScreen(
                        name, songCount(songs.size) + if (songs.isEmpty()) "" else " · " + formatDuration(songs.sumOf { it.playMs }) + offlineText(KeptOffline.playlist(id), songs), summary?.artworkPath, Icons.AutoMirrored.Rounded.QueueMusic, songs,
                        actions(PlaylistContext(id)), nav::navigateUp,
                        emptyText = if (id in waiting) "Nenhuma música desta lista está no celular ainda." else "Esta playlist ainda está vazia.",
                        menuItems = offlineMenu(KeptOffline.playlist(id), "“$name”") + listOf("Editar nome e capa" to { editing = id }, "Excluir playlist" to { deleting = id to name }),
                        onAddSongs = { nav.navigate("playlist/$id/add") }, onReorder = { vm.reorderPlaylist(id, it) },
                        waiting = waiting[id]?.size ?: 0, onWaiting = { nav.navigate("playlist/$id/waiting") },
                    )
                }
            }
        }

        // Permanece com a última música durante a animação de fechar.
        var lastSong by remember { mutableStateOf<Song?>(null) }
        if (current != null) lastSong = current
        AnimatedVisibility(
            showPlayer && current != null,
            enter = slideInVertically(tween(320)) { it } + fadeIn(tween(200)), exit = slideOutVertically(tween(260)) { it } + fadeOut(tween(260)),
        ) {
            BackHandler { setShowPlayer(false) }
            lastSong?.let { PlayerTheme(it.artworkPath) {
                PlayerScreen(
                    it, library.byId, playerState, vm.player, settings.visualEffects, { setShowPlayer(false) }, { song -> setShowPlayer(false); openArtistOf(song) }, vm::toggleFavorite,
                    { song -> choosePlaylistFor = listOf(song) },
                    { song -> menu = MenuTarget(song, fromPlayer = true) }, vm::lyrics, vm::setLyricsOffset, settings.liveLyrics,
                    settings.translateLyrics, { on -> vm.updateSettings { it.copy(translateLyrics = on) } }, vm::translateLyrics, ::share, { sharing = it }, vm.karaoke, vm::say,
                    PlayerLinks(
                        library, vm::artistPage, vm::artistPhoto, { name -> setShowPlayer(false); openArtist(name) }, { key -> setShowPlayer(false); openAlbum(key) },
                        { name -> setShowPlayer(false); openGenre(name) }, { tag -> setShowPlayer(false); openLanguage(tag) }, { showTv = true }, vm.verseTiming, vm::writeLyrics, vm::deleteLyrics, vm.lyricsFinder,
                    ),
                )
            } }
        }
        AnimatedVisibility(!splashDone, enter = fadeIn(tween(0)), exit = fadeOut(tween(350))) { Splash(onSplashDone) }
    }

    if (showImport) ImportSheet(importActions, { openOnline("") }, { spotifyAddress = "" }) { showImport = false }
    spotifyAddress?.let { link -> key(link) { SpotifyDialog(link, { spotifyAddress = null }) { text -> vm.readSpotify(text) { listToCreate = it } } } }
    if (readingSpotify) AlertDialog({}, title = { Text("Lendo a lista no Spotify…") }, text = { LinearProgressIndicator(Modifier.fillMaxWidth()) }, confirmButton = {})
    menu?.let { target ->
        // Usa a versão atual da música, para o coração refletir o estado real.
        SongMenu(
            target.copy(song = library.byId[target.song.id] ?: target.song), vm, { menu = null }, { choosePlaylistFor = listOf(it) },
            { setShowPlayer(false); openArtistOf(it) }, { setShowPlayer(false); openAlbum(it.albumKey) }, { removing = listOf(it) },
            ::share, { showSleep = true }, { showEqualizer = true }, { editingSong = it.id }, { choosingGenre = listOf(it) }, { choosingLanguage = listOf(it) },
            { if (it.id in missingIds) unavailable = it else { setShowPlayer(false); nav.navigate("trim/${it.id}") } }, { showTv = true }, { setShowPlayer(false); nav.navigate("similar/${it.id}") },
        )
    }
    sharing?.let {
        ShareSheet(it, vm::say, { name -> (vm.artistPhoto(mainArtist(name) { known -> library.artists.any { a -> a.name.equals(known, ignoreCase = true) } }) as? PhotoState.Found)?.photo }) { sharing = null }
    }
    if (showSleep) SleepSheet(vm.sleepTimer, vm::say) { showSleep = false }
    if (showEqualizer) EqualizerSheet(settings, current, vm::updateSettings) { showEqualizer = false }
    choosePlaylistFor?.let { songs ->
        val inside by remember(songs) { vm.playlistsWith(songs) }.collectAsStateWithLifecycle(null)
        AddToPlaylistSheet(
            playlists, inside, { choosePlaylistFor = null }, { choosePlaylistFor = null; newPlaylistWith = songs },
        ) { vm.addToPlaylist(it.id, it.name, songs); choosePlaylistFor = null }
    }
    newPlaylistWith?.let { songs -> NameDialog("Nova playlist", "Criar", onDismiss = { newPlaylistWith = null }) { vm.createPlaylist(it, songs) { id -> nav.navigate("playlist/$id") } } }
    listToCreate?.let { list ->
        NameDialog("Playlist com ${songCount(list.songs.size)}", "Criar", list.name, { listToCreate = null }) { name ->
            vm.createFromList(name, list) { id -> nav.navigate("playlist/$id") }
        }
    }
    forgetting?.let { id ->
        ConfirmDialog(
            "Esquecer as que faltam?", "A playlist fica só com as músicas que já estão nela e não será mais completada sozinha.",
            "Esquecer", { forgetting = null },
        ) { vm.forgetList(id); nav.navigateUp() }
    }
    editingSong?.let(library.byId::get)?.let { song ->
        val others = remember(song.id, library) { if (song.album.isBlank()) emptyList() else library.songs.filter { it.id != song.id && it.albumKey == song.albumKey } }
        EditSongDialog(song, others, { editingSong = null }) { edit, more -> vm.editSong(song, edit, more) }
    }
    choosingLanguage?.let { songs -> LanguageDialog(songs, library.languages.map { it.tag }, { choosingLanguage = null }) { vm.setLanguage(songs, it) } }
    choosingGenre?.let { songs -> GenreDialog(songs, library.genres.map { it.name }, { choosingGenre = null }) { vm.setGenre(songs, it) } }
    if (showTv) TvSheet(tvName, settings.tvLayout, { on -> vm.updateSettings { it.copy(tvLayout = on) } }, vm::say) { showTv = false }
    backupWork?.let { BackupProgress(it.label, it.progress) }
    restored?.let { RestoredDialog(it, importActions.scanDevice) { vm.restored.value = null } }
    editing?.let { id ->
        playlists.firstOrNull { it.id == id }?.let { p ->
            EditPlaylistDialog(p, { editing = null }) { name, cover, remove -> vm.editPlaylist(id, name, cover, remove) }
        }
    }
    unavailable?.let { song ->
        ConfirmDialog(
            "Arquivo não encontrado",
            "“${song.title}” foi apagada, movida ou está em um cartão de memória removido. Se o arquivo voltar, ela toca normalmente; se você remover, ela não volta nas buscas.",
            "Remover da biblioteca", { unavailable = null },
        ) { vm.removeSongs(listOf(song)) }
    }
    deleting?.let { (id, name) ->
        ConfirmDialog("Excluir “$name”?", "As músicas continuam na sua biblioteca.", "Excluir", { deleting = null }) {
            nav.popBackStack(); vm.deletePlaylist(id, name)
        }
    }
    removing?.let { songs ->
        ConfirmDialog(
            "Remover da biblioteca?",
            if (songs.first().isOnlyCopy) "“${songs.first().title}” foi baixada por dentro do app e será apagada de vez."
            else "“${songs.first().title}” sai do app e das playlists e não volta nas próximas buscas. O arquivo original não é apagado do celular. Para desfazer: Configurações > Músicas retiradas.",
            "Remover", { removing = null },
        ) { vm.removeSongs(songs) }
    }
    missing?.let { songs ->
        ConfirmDialog(
            "${songCount(songs.size)} sem arquivo",
            "O arquivo foi apagado, movido ou está em um cartão de memória removido. Se for o cartão, coloque-o de volta em vez de remover: as removidas não voltam nas buscas.\n\n" +
                songs.take(5).joinToString("\n") { "• ${it.title}" } + if (songs.size > 5) "\n• e mais ${songs.size - 5}" else "",
            "Remover da biblioteca", { missing = null },
        ) { vm.removeSongs(songs) }
    }
}

/** Abre sempre a tela principal da aba, e não uma pesquisa ou álbum que ficou aberto antes. */
private fun NavHostController.openTab(tab: Tab) = navigate(tab.route) {
    popUpTo(graph.findStartDestination().id)
    launchSingleTop = true
}

@Composable
private fun BottomBar(nav: NavHostController) {
    val entry by nav.currentBackStackEntryAsState()
    // Telas internas (artista, busca...) mantêm marcada a aba de onde o usuário veio.
    var selected by rememberSaveable { mutableStateOf(Tab.HOME) }
    Tab.entries.firstOrNull { it.route == entry?.destination?.route }?.let { if (it != selected) selected = it }
    NavigationBar(containerColor = Color.Transparent) {
        Tab.entries.forEach { tab ->
            NavigationBarItem(
                tab == selected,
                {
                    if (tab == selected) {
                        nav.popBackStack(tab.route, inclusive = false)
                    } else {
                        nav.openTab(tab)
                    }
                },
                { Icon(tab.icon, null) }, label = { Text(tab.label, maxLines = 1) },
            )
        }
    }
}

@Composable
private fun ImportBar(progress: ImportProgress) = Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp)) {
    Text("Adicionando músicas: ${progress.done + 1} de ${progress.total}", style = MaterialTheme.typography.bodyMedium)
    LinearProgressIndicator({ progress.done / progress.total.toFloat() }, Modifier.fillMaxWidth().padding(top = 6.dp))
}

@Composable
private fun KaraokeBar(work: KaraokeWork, total: Int, onCancel: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text("Preparando karaokê: “${work.title}”" + if (total > 1) " e mais ${total - 1}" else "", maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium)
            LinearProgressIndicator({ work.progress ?: 0f }, Modifier.fillMaxWidth().padding(top = 6.dp))
        }
        TextButton(onCancel) { Text("Cancelar") }
    }
}

@Composable
private fun DownloadBar(downloads: List<ActiveDownload>, onCancel: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(
                if (downloads.size == 1) "Baixando “${downloads[0].label}”" else "Baixando ${downloads.size} músicas",
                maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium,
            )
            val known = downloads.mapNotNull { it.progress }
            val bar = Modifier.fillMaxWidth().padding(top = 6.dp)
            if (known.size == downloads.size) LinearProgressIndicator({ known.average().toFloat() }, bar) else LinearProgressIndicator(bar)
        }
        TextButton(onCancel) { Text("Cancelar") }
    }
}

/** Abertura com a identidade da marca. */
@Composable
private fun Splash(onDone: () -> Unit) {
    var shown by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { shown = true; delay(1300); onDone() }
    Box(
        Modifier.fillMaxSize().background(Brand.Black).background(Brush.radialGradient(listOf(Color(0xFF2C0A63), Color.Transparent))),
        contentAlignment = Alignment.Center,
    ) {
        AnimatedVisibility(shown, enter = fadeIn(tween(450)) + slideInVertically(tween(450)) { it / 12 }) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Image(painterResource(R.drawable.logo_mark), null, Modifier.width(230.dp))
                Wordmark(42.sp, Modifier.padding(top = 18.dp), first = Color.White)
                Text("Suas músicas, sempre com você!", Modifier.padding(top = 4.dp), color = Color.White, style = MaterialTheme.typography.bodyLarge)
                Equalizer(true, Modifier.padding(top = 30.dp).width(230.dp).height(40.dp), bars = 26)
            }
        }
    }
}
