package com.adrielmusic.app.ui.screens

import androidx.compose.runtime.derivedStateOf
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.foundation.layout.height
import com.adrielmusic.app.data.Goals
import com.adrielmusic.app.ui.SheetAction
import com.adrielmusic.app.ui.Sheet
import com.adrielmusic.app.online.spotifyLink
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.runtime.DisposableEffect
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.rounded.PlaylistAddCheck
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.automirrored.rounded.Sort
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CloudDownload
import androidx.compose.material.icons.rounded.DragHandle
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.adrielmusic.app.data.Album
import com.adrielmusic.app.data.Artist
import com.adrielmusic.app.data.ListEntry
import com.adrielmusic.app.data.ListeningHistory
import com.adrielmusic.app.data.Span
import com.adrielmusic.app.data.PlaylistSummary
import com.adrielmusic.app.data.Song
import com.adrielmusic.app.data.TopSong
import com.adrielmusic.app.data.SongSort
import com.adrielmusic.app.playback.PlayerState
import com.adrielmusic.app.ui.Artwork
import com.adrielmusic.app.ui.EmptyState
import com.adrielmusic.app.ui.Library
import com.adrielmusic.app.ui.ScreenBar
import com.adrielmusic.app.ui.SongRow
import com.adrielmusic.app.ui.Wordmark
import com.adrielmusic.app.ui.albumKeyOrTitle
import com.adrielmusic.app.ui.searchable
import com.adrielmusic.app.data.Genre
import com.adrielmusic.app.data.LyricsIndex
import com.adrielmusic.app.data.Mix
import com.adrielmusic.app.data.WORKOUT_MIN
import com.adrielmusic.app.data.WorldArtists
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.runtime.produceState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import com.adrielmusic.app.data.Language
import com.adrielmusic.app.data.genreWords
import com.adrielmusic.app.data.languageName
import androidx.compose.material.icons.rounded.Category
import com.adrielmusic.app.ui.formatTime
import com.adrielmusic.app.ui.songCount
import sh.calvin.reorderable.ReorderableItem
import sh.calvin.reorderable.rememberReorderableLazyListState
import java.time.LocalDate

/** O que uma lista de músicas precisa saber e poder fazer. */
class SongActions(
    val player: PlayerState,
    /** Músicas cujo arquivo não está no aparelho. */
    val missing: Set<Long>,
    val play: (songs: List<Song>, index: Int) -> Unit,
    val playAll: (songs: List<Song>, shuffle: Boolean) -> Unit,
    val menu: (Song) -> Unit,
)

@Composable
internal fun SongItem(
    songs: List<Song>, index: Int, actions: SongActions, modifier: Modifier = Modifier, handle: (@Composable () -> Unit)? = null,
) {
    val song = songs[index]
    val current = song.id == actions.player.songId
    SongRow(
        song, current, current && actions.player.isPlaying, { actions.play(songs, index) }, { actions.menu(song) }, modifier,
        available = song.id !in actions.missing, handle = handle,
    )
}

// ---- Início -------------------------------------------------------------------------------------

@Composable
fun HomeScreen(
    library: Library, playlists: List<PlaylistSummary>, listening: ListeningHistory?, goals: Goals?, monthGoal: Int, onGoals: () -> Unit, actions: SongActions,
    onScan: () -> Unit, onPickFiles: () -> Unit, onImport: () -> Unit, onStats: () -> Unit, onTopSongs: (LocalDate) -> Unit, onYear: (Int) -> Unit, onPlayTop: (List<TopSong>, Int) -> Unit,
    onSearch: () -> Unit, onSettings: () -> Unit, onResume: () -> Unit, onFavorites: () -> Unit, onLibrary: (LibraryFilter) -> Unit,
    onPlaylists: () -> Unit, onPlaylist: (Long) -> Unit, onArtist: (Artist) -> Unit, onAlbum: (Album) -> Unit,
    mixes: List<Mix> = emptyList(), onMix: (Mix) -> Unit = {}, onWorkout: () -> Unit = {},
) {
    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier.fillMaxWidth().statusBarsPadding().padding(start = 20.dp, end = 8.dp, top = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Wordmark(27.sp, Modifier.weight(1f))
            IconButton(onSearch) { Icon(Icons.Rounded.Search, "Pesquisar") }
            IconButton(onImport) { Icon(Icons.Rounded.Add, "Adicionar músicas") }
            IconButton(onSettings) { Icon(Icons.Rounded.Settings, "Configurações") }
        }
        if (!library.loaded) return
        if (library.songs.isEmpty()) {
            NoSongs(onScan, onPickFiles)
            return
        }
        LazyColumn(contentPadding = PaddingValues(top = 10.dp, bottom = 24.dp)) {
            item { QuickAccess(library, playlists, actions, onFavorites, onPlaylist, onAlbum) }
            val current = actions.player.songId?.let(library.byId::get)
            if (current != null && !actions.player.isPlaying) {
                item { ResumeCard(current, onResume) }
            }
            if (library.recentlyPlayed.isNotEmpty()) {
                item { SectionTitle("Tocadas recentemente") }
                item {
                    Shelf(library.recentlyPlayed, { it.id }) { song ->
                        Cover(song.artworkPath, song.albumKeyOrTitle(), song.title, song.displayArtist, Modifier.width(138.dp)) {
                            actions.play(library.recentlyPlayed, library.recentlyPlayed.indexOf(song))
                        }
                    }
                }
            }
            if (mixes.isNotEmpty()) {
                item { SectionTitle("Feitas para você") }
                item {
                    Shelf(mixes, { it.id }) { m -> Cover(m.artworkPath, m.name, m.name, songCount(m.songs.size), Modifier.width(138.dp), Icons.Rounded.AutoAwesome) { onMix(m) } }
                }
            }
            if (library.songs.size >= WORKOUT_MIN) item { WorkoutCard(onWorkout) }
            // Em dezembro e janeiro, a retrospectiva do ano ganha destaque.
            val today = LocalDate.now()
            val retrospective = when (today.monthValue) { 12 -> today.year; 1 -> today.year - 1; else -> null }
            if (listening != null && retrospective != null && listening[Span.YEAR, LocalDate.of(retrospective, 1, 1)].plays > 0) {
                item { RetrospectiveCard(retrospective, Modifier.padding(start = 20.dp, end = 20.dp, top = 20.dp)) { onYear(retrospective) } }
            }
            if (listening != null) {
                val month = Span.MONTH.start(today)
                val top = listening[Span.MONTH, month].songs.take(10)
                item { WeekCard(listening, Modifier.padding(start = 20.dp, end = 20.dp, top = 20.dp), onStats) }
                item { SectionTitle("Mais ouvidas de ${month.monthName}") { onTopSongs(month) } }
                item {
                    if (top.isEmpty()) {
                        Text(
                            "Aparecem aqui conforme você ouve suas músicas.", Modifier.padding(horizontal = 20.dp),
                            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    } else {
                        Shelf(top, { it.fileKey }) { s ->
                            Cover(s.artworkPath, s.title, s.title, plays(s.plays), Modifier.width(138.dp)) { onPlayTop(top, top.indexOf(s)) }
                        }
                    }
                }
            }
            if (goals != null) item { GoalsCard(goals, monthGoal, Modifier.padding(start = 20.dp, end = 20.dp, top = 20.dp), onGoals) }
            if (playlists.isNotEmpty()) {
                item { SectionTitle("Suas playlists", onPlaylists) }
                item {
                    Shelf(playlists, { it.id }) { p ->
                        Cover(p.artworkPath, p.name, p.name, songCount(p.songCount), Modifier.width(138.dp), Icons.AutoMirrored.Rounded.QueueMusic) { onPlaylist(p.id) }
                    }
                }
            }
            if (library.favorites.isNotEmpty()) {
                item { SectionTitle("Favoritas", onFavorites) }
                item {
                    val favorites = library.favorites.take(15)
                    Shelf(favorites, { it.id }) { song ->
                        Cover(song.artworkPath, song.albumKeyOrTitle(), song.title, song.displayArtist, Modifier.width(112.dp)) {
                            actions.play(library.favorites, library.favorites.indexOf(song))
                        }
                    }
                }
            }
            item { SectionTitle("Adicionadas recentemente") }
            val added = library.recentlyAdded.take(5)
            itemsIndexed(added, key = { _, s -> s.id }) { i, _ -> SongItem(library.recentlyAdded, i, actions) }
            val albums = library.albums.filter { it.key.isNotEmpty() }
            if (albums.isNotEmpty()) {
                item { SectionTitle("Álbuns") { onLibrary(LibraryFilter.ALBUMS) } }
                item {
                    Shelf(albums.take(15), { it.key }) { a ->
                        Cover(a.artworkPath, a.name, a.displayName, a.displayArtist, Modifier.width(138.dp)) { onAlbum(a) }
                    }
                }
            }
            val artists = library.artists.filter { it.name.isNotBlank() }
            if (artists.isNotEmpty()) {
                item { SectionTitle("Artistas") { onLibrary(LibraryFilter.ARTISTS) } }
                item {
                    Shelf(artists.take(15), { it.name.lowercase() }) { a ->
                        Cover(
                            a.artworkPath, a.name, a.displayName, songCount(a.songs.size), Modifier.width(118.dp),
                            Icons.Rounded.Person, CircleShape, centered = true,
                        ) { onArtist(a) }
                    }
                }
            }
        }
    }
}

@Composable
private fun NoSongs(onScan: () -> Unit, onPickFiles: () -> Unit) = EmptyState(
    Icons.Rounded.LibraryMusic, "Traga suas músicas",
    "O AdrielMusic encontra as músicas que você já baixou no celular e toca tudo sem internet.",
    actionLabel = "Encontrar minhas músicas", onAction = onScan, secondLabel = "Escolher arquivos", onSecond = onPickFiles,
)

/** Atalhos de um toque: tocar tudo, favoritas, playlists e os álbuns ouvidos por último. */
@Composable
private fun QuickAccess(
    library: Library, playlists: List<PlaylistSummary>, actions: SongActions, onFavorites: () -> Unit,
    onPlaylist: (Long) -> Unit, onAlbum: (Album) -> Unit,
) {
    class Tile(val title: String, val art: String?, val icon: ImageVector, val onClick: () -> Unit)
    val tiles = buildList {
        add(Tile("Favoritas", null, Icons.Rounded.Favorite, onFavorites))
        add(Tile("Tocar tudo no aleatório", null, Icons.Rounded.Shuffle) { actions.playAll(library.songs, true) })
        playlists.take(4).forEach { add(Tile(it.name, it.artworkPath, Icons.AutoMirrored.Rounded.QueueMusic) { onPlaylist(it.id) }) }
        library.recentAlbums.forEach { add(Tile(it.displayName, it.artworkPath, Icons.Rounded.Album) { onAlbum(it) }) }
    }.take(8).let { if (it.size % 2 == 0) it else it.dropLast(1) }
    Column(Modifier.padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        tiles.chunked(2).forEach { pair ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                pair.forEach { tile ->
                    Surface(tile.onClick, Modifier.weight(1f), shape = RoundedCornerShape(10.dp), color = MaterialTheme.colorScheme.surfaceContainerHigh) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Artwork(tile.art, tile.title, Modifier.size(56.dp), RoundedCornerShape(0.dp), tile.icon)
                            Text(
                                tile.title, Modifier.padding(horizontal = 10.dp), maxLines = 2, overflow = TextOverflow.Ellipsis,
                                style = MaterialTheme.typography.titleMedium.copy(fontSize = 13.sp, lineHeight = 17.sp),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ResumeCard(song: Song, onResume: () -> Unit) {
    Surface(
        onResume, Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 16.dp), shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.primaryContainer, contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
    ) {
        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Artwork(song.artworkPath, song.albumKeyOrTitle(), Modifier.size(58.dp))
            Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
                Text("Continuar ouvindo", style = MaterialTheme.typography.bodyMedium)
                Text(song.title, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleMedium)
                Text(song.displayArtist, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium)
            }
            Icon(Icons.Rounded.PlayArrow, null, Modifier.size(36.dp))
        }
    }
}

@Composable
private fun <T> Shelf(items: List<T>, key: (T) -> Any, cell: @Composable (T) -> Unit) = LazyRow(
    contentPadding = PaddingValues(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(14.dp),
) { items(items, key = key) { cell(it) } }

@Composable
private fun SectionTitle(text: String, onSeeAll: (() -> Unit)? = null) = Row(
    Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp, top = 16.dp, bottom = 4.dp).heightIn(min = 44.dp),
    verticalAlignment = Alignment.CenterVertically,
) {
    Text(text, Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
    if (onSeeAll != null) TextButton(onSeeAll) { Text("Ver tudo") }
}

@Composable
private fun Cover(
    path: String?, seed: String, title: String, subtitle: String, modifier: Modifier = Modifier,
    icon: ImageVector = Icons.Rounded.Album, shape: Shape = RoundedCornerShape(12.dp), centered: Boolean = false,
    onClick: () -> Unit,
) {
    Column(
        modifier.clip(RoundedCornerShape(12.dp)).clickable(onClick = onClick),
        horizontalAlignment = if (centered) Alignment.CenterHorizontally else Alignment.Start,
    ) {
        Artwork(path, seed, Modifier.fillMaxWidth().aspectRatio(1f), shape, icon, 40.dp)
        val align = if (centered) TextAlign.Center else TextAlign.Start
        Text(
            title, Modifier.padding(top = 8.dp), maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = align,
            style = MaterialTheme.typography.titleMedium,
        )
        Text(
            subtitle, Modifier.padding(bottom = 6.dp), maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = align,
            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

// ---- Biblioteca ---------------------------------------------------------------------------------

enum class LibraryFilter(val label: String) {
    SONGS("Músicas"), PLAYLISTS("Playlists"), ARTISTS("Artistas"), ALBUMS("Álbuns"), GENRES("Gêneros"), LANGUAGES("Idiomas"), COUNTRIES("Países"), FAVORITES("Favoritas"), RECENT("Recentes")
}

@Composable
fun LibraryScreen(
    library: Library, playlists: List<PlaylistSummary>, filter: LibraryFilter, sort: SongSort, actions: SongActions,
    onFilter: (LibraryFilter) -> Unit, onSort: (SongSort) -> Unit, onScan: () -> Unit, onPickFiles: () -> Unit, onImport: () -> Unit,
    onSearch: () -> Unit, onCreatePlaylist: () -> Unit, onPlaylist: (Long) -> Unit, onArtist: (Artist) -> Unit, onAlbum: (Album) -> Unit, onGenre: (Genre) -> Unit, onLanguage: (Language) -> Unit,
    world: WorldArtists = WorldArtists(), findsCountries: Boolean = true, onCountry: (String) -> Unit = {},
) {
    Column(Modifier.fillMaxSize()) {
        ScreenBar("Biblioteca") {
            IconButton(onSearch) { Icon(Icons.Rounded.Search, "Pesquisar") }
            IconButton(onImport) { Icon(Icons.Rounded.Add, "Adicionar músicas") }
        }
        if (!library.loaded) return
        if (library.songs.isEmpty()) {
            NoSongs(onScan, onPickFiles)
            return
        }
        Row(
            Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 20.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) { LibraryFilter.entries.forEach { FilterChip(it == filter, { onFilter(it) }, { Text(it.label) }) } }
        when (filter) {
            LibraryFilter.SONGS -> SongList(library.songs, actions) { SortButton(sort, onSort) }
            LibraryFilter.RECENT -> SongList(library.recentlyAdded, actions) { ListInfo("Últimas adicionadas") }
            LibraryFilter.FAVORITES ->
                if (library.favorites.isEmpty()) {
                    EmptyState(Icons.Rounded.Favorite, "Nenhuma favorita ainda", "Toque no coração de uma música para guardá-la aqui.")
                } else {
                    SongList(library.favorites, actions) { ListInfo(songCount(library.favorites.size)) }
                }
            LibraryFilter.PLAYLISTS -> PlaylistList(playlists, library.favorites.size, { onFilter(LibraryFilter.FAVORITES) }, onPlaylist, onCreatePlaylist)
            LibraryFilter.ARTISTS -> CoverGrid(library.artists, { it.name.lowercase() }) {
                Cover(it.artworkPath, it.name, it.displayName, songCount(it.songs.size), icon = Icons.Rounded.Person, shape = CircleShape, centered = true) { onArtist(it) }
            }
            LibraryFilter.ALBUMS -> CoverGrid(library.albums, { it.key }) {
                Cover(it.artworkPath, it.name, it.displayName, if (it.key.isEmpty()) songCount(it.songs.size) else it.displayArtist) { onAlbum(it) }
            }
            LibraryFilter.GENRES -> CoverGrid(library.genres, { it.name }) {
                Cover(it.artworkPath, it.displayName, it.displayName, songCount(it.songs.size), icon = Icons.Rounded.Category) { onGenre(it) }
            }
            LibraryFilter.COUNTRIES -> CountriesPane(world, findsCountries, onCountry)
            LibraryFilter.LANGUAGES -> CoverGrid(library.languages, { it.tag }) {
                Cover(it.artworkPath, it.name, it.name, songCount(it.songs.size), icon = Icons.Rounded.Language) { onLanguage(it) }
            }
        }
    }
}

/** Lista com informação à esquerda e os botões de tocar à direita. */
@Composable
private fun SongList(songs: List<Song>, actions: SongActions, start: @Composable () -> Unit) {
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
        item(key = "topo") {
            Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 16.dp, top = 4.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f)) { start() }
                IconButton({ actions.playAll(songs, true) }) { Icon(Icons.Rounded.Shuffle, "Tocar no aleatório", tint = MaterialTheme.colorScheme.primary) }
                FilledIconButton({ actions.playAll(songs, false) }) { Icon(Icons.Rounded.PlayArrow, "Tocar em ordem") }
            }
        }
        itemsIndexed(songs, key = { _, s -> s.id }) { i, _ -> SongItem(songs, i, actions, Modifier.animateItem()) }
    }
}

@Composable
private fun ListInfo(text: String) =
    Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)

@Composable
private fun SortButton(sort: SongSort, onSort: (SongSort) -> Unit) {
    var open by remember { mutableStateOf(false) }
    TextButton({ open = true }, contentPadding = PaddingValues(vertical = 8.dp)) {
        Icon(Icons.AutoMirrored.Rounded.Sort, "Ordenar por", Modifier.size(20.dp)); Spacer(Modifier.width(8.dp)); Text(sort.label)
    }
    DropdownMenu(open, { open = false }) {
        SongSort.entries.forEach {
            DropdownMenuItem(
                { Text(it.label) }, { onSort(it); open = false },
                trailingIcon = { if (it == sort) Icon(Icons.Rounded.Check, "Selecionado") },
            )
        }
    }
}

@Composable
private fun PlayButtons(songs: List<Song>, actions: SongActions, modifier: Modifier = Modifier) {
    Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Button({ actions.playAll(songs, false) }, Modifier.weight(1f)) {
            Icon(Icons.Rounded.PlayArrow, null, Modifier.size(20.dp)); Spacer(Modifier.width(6.dp)); Text("Tocar")
        }
        OutlinedButton({ actions.playAll(songs, true) }, Modifier.weight(1f)) {
            Icon(Icons.Rounded.Shuffle, null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp)); Text("Aleatório")
        }
    }
}

@Composable
private fun <T> CoverGrid(items: List<T>, key: (T) -> Any, cell: @Composable (T) -> Unit) = LazyVerticalGrid(
    GridCells.Adaptive(142.dp), Modifier.fillMaxSize(), contentPadding = PaddingValues(20.dp, 8.dp, 20.dp, 24.dp),
    horizontalArrangement = Arrangement.spacedBy(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp),
) { items(items, key = key) { cell(it) } }

// ---- Playlists ----------------------------------------------------------------------------------

@Composable
fun PlaylistsScreen(
    playlists: List<PlaylistSummary>, favoriteCount: Int, onFavorites: () -> Unit, onOpen: (Long) -> Unit, onCreate: () -> Unit, onImportList: () -> Unit,
) {
    Column(Modifier.fillMaxSize()) {
        ScreenBar("Playlists") {
            IconButton(onImportList) { Icon(Icons.AutoMirrored.Rounded.PlaylistAddCheck, "Importar lista") }
            IconButton(onCreate) { Icon(Icons.Rounded.Add, "Nova playlist") }
        }
        PlaylistList(playlists, favoriteCount, onFavorites, onOpen, onCreate)
    }
}

@Composable
private fun PlaylistList(
    playlists: List<PlaylistSummary>, favoriteCount: Int, onFavorites: () -> Unit, onOpen: (Long) -> Unit, onCreate: () -> Unit,
) {
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(top = 4.dp, bottom = 24.dp)) {
        item { PlaylistRow(null, "Favoritas", "Playlist automática · ${songCount(favoriteCount)}", Icons.Rounded.Favorite, onFavorites) }
        items(playlists, key = { it.id }) {
            PlaylistRow(it.artworkPath, it.name, songCount(it.songCount), Icons.AutoMirrored.Rounded.QueueMusic, Modifier.animateItem()) { onOpen(it.id) }
        }
        if (playlists.isEmpty()) {
            item {
                EmptyState(
                    Icons.AutoMirrored.Rounded.QueueMusic, "Crie sua primeira playlist",
                    "Junte as músicas do treino, da viagem ou do que você quiser.",
                    Modifier.fillParentMaxHeight(0.7f), "Nova playlist", onCreate,
                )
            }
        }
    }
}

@Composable
private fun PlaylistRow(path: String?, name: String, detail: String, icon: ImageVector, onClick: () -> Unit) =
    PlaylistRow(path, name, detail, icon, Modifier, onClick)

@Composable
private fun PlaylistRow(path: String?, name: String, detail: String, icon: ImageVector, modifier: Modifier, onClick: () -> Unit) {
    Row(
        modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 20.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Artwork(path, name, Modifier.size(60.dp), RoundedCornerShape(10.dp), icon, 26.dp)
        Column(Modifier.padding(start = 16.dp)) {
            Text(name, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleMedium)
            Text(detail, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

// ---- Artista, álbum, playlist e favoritas -------------------------------------------------------

@Composable
fun DetailScreen(
    title: String, subtitle: String, artworkPath: String?, icon: ImageVector, songs: List<Song>, actions: SongActions,
    onBack: () -> Unit, roundArt: Boolean = false, emptyText: String = "Nenhuma música por aqui.",
    menuItems: List<Pair<String, () -> Unit>> = emptyList(), onAddSongs: (() -> Unit)? = null,
    /** Quando presente, as músicas podem ser arrastadas para outra posição. */
    onReorder: ((List<Long>) -> Unit)? = null,
    /** Músicas da lista importada que ainda não estão no celular. */
    waiting: Int = 0, onWaiting: () -> Unit = {},
    /** Entre o título e as músicas. */
    about: (@Composable () -> Unit)? = null,
    /** Ocupa todo o alto da tela, com o título embaixo, à esquerda. */
    photo: (@Composable (Modifier) -> Unit)? = null, photoCredit: String = "",
) {
    var menuOpen by remember { mutableStateOf(false) }
    // Cópia local para a lista acompanhar o dedo enquanto arrasta.
    var shown by remember(songs) { mutableStateOf(songs) }
    val list = rememberLazyListState()
    val reorder = rememberReorderableLazyListState(list) { from, to ->
        shown = shown.toMutableList().apply {
            val a = indexOfFirst { it.id == from.key }
            val b = indexOfFirst { it.id == to.key }
            if (a >= 0 && b >= 0) add(b, removeAt(a))
        }
    }
    if (photo != null) {
        // Depois que a foto passa, o nome continua à vista no alto.
        val passed by remember { derivedStateOf { list.firstVisibleItemIndex > 0 } }
        Box(Modifier.fillMaxSize()) {
            LazyColumn(state = list, contentPadding = PaddingValues(bottom = 24.dp)) {
                item(key = "foto") { PhotoHeader(title, subtitle, photoCredit, photo) }
                if (about != null) item(key = "sobre") { about() }
                item {
                    if (songs.isNotEmpty()) PlayButtons(songs, actions, Modifier.padding(20.dp, 20.dp, 20.dp, 10.dp))
                    else Text(emptyText, Modifier.fillMaxWidth().padding(40.dp), textAlign = TextAlign.Center, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                itemsIndexed(songs, key = { _, s -> s.id }) { i, _ -> SongItem(songs, i, actions, Modifier.animateItem()) }
            }
            Row(
                Modifier.fillMaxWidth().background(if (passed) MaterialTheme.colorScheme.background else Color.Transparent).statusBarsPadding().height(64.dp).padding(horizontal = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onBack, Modifier.background(if (passed) Color.Transparent else Color.Black.copy(alpha = 0.45f), CircleShape)) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Voltar", tint = if (passed) MaterialTheme.colorScheme.onBackground else Color.White) }
                if (passed) Text(title, Modifier.padding(start = 12.dp, end = 16.dp), maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleLarge)
            }
        }
        return
    }
    Column(Modifier.fillMaxSize()) {
        ScreenBar("", onBack) {
            if (onAddSongs != null) IconButton(onAddSongs) { Icon(Icons.Rounded.Add, "Adicionar músicas") }
            if (menuItems.isNotEmpty()) {
                Box {
                    IconButton({ menuOpen = true }) { Icon(Icons.Rounded.MoreVert, "Opções") }
                    DropdownMenu(menuOpen, { menuOpen = false }) {
                        menuItems.forEach { (label, action) -> DropdownMenuItem({ Text(label) }, { menuOpen = false; action() }) }
                    }
                }
            }
        }
        LazyColumn(state = list, contentPadding = PaddingValues(bottom = 24.dp)) {
            item {
                Row(Modifier.padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically) {
                    Artwork(artworkPath, title, Modifier.size(116.dp), if (roundArt) CircleShape else RoundedCornerShape(14.dp), icon, 44.dp)
                    Column(Modifier.padding(start = 18.dp)) {
                        Text(title, maxLines = 3, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.headlineSmall)
                        Text(
                            subtitle, Modifier.padding(top = 4.dp), style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
            if (about != null) item(key = "sobre") { about() }
            if (waiting > 0) {
                item(key = "faltam") {
                    Surface(
                        onWaiting, Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 18.dp), shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    ) {
                        Row(Modifier.padding(start = 16.dp, end = 8.dp, top = 12.dp, bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(if (waiting == 1) "Falta 1 música da lista" else "Faltam ${songCount(waiting)} da lista", style = MaterialTheme.typography.titleMedium)
                                Text(
                                    "Entram sozinhas quando chegarem ao celular", style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, "Ver as que faltam")
                        }
                    }
                }
            }
            if (songs.isEmpty()) {
                item {
                    Text(
                        emptyText, Modifier.fillMaxWidth().padding(40.dp), textAlign = TextAlign.Center,
                        style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (onAddSongs != null) {
                        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) { Button(onAddSongs) { Text("Adicionar músicas") } }
                    }
                }
            } else {
                item { PlayButtons(songs, actions, Modifier.padding(20.dp, 20.dp, 20.dp, 10.dp)) }
                itemsIndexed(shown, key = { _, s -> s.id }) { i, song ->
                    if (onReorder == null) {
                        SongItem(shown, i, actions, Modifier.animateItem())
                    } else {
                        ReorderableItem(reorder, key = song.id) {
                            SongItem(shown, i, actions, Modifier.background(MaterialTheme.colorScheme.background)) {
                                Icon(
                                    Icons.Rounded.DragHandle, "Arrastar ${song.title}",
                                    Modifier.draggableHandle(onDragStopped = { onReorder(shown.map { it.id }) }).padding(12.dp),
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

/** A foto vai até o alto da tela, atrás da hora e da bateria, e se desfaz no fundo do app. */
@Composable
private fun PhotoHeader(title: String, subtitle: String, credit: String, photo: @Composable (Modifier) -> Unit) {
    val screen = LocalConfiguration.current
    val back = MaterialTheme.colorScheme.background
    val front = MaterialTheme.colorScheme.onBackground
    Box(Modifier.fillMaxWidth().height(minOf(screen.screenWidthDp.toFloat(), screen.screenHeightDp * 0.55f).dp)) {
        photo(Modifier.fillMaxSize())
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0f to Color.Black.copy(alpha = 0.5f), 0.25f to Color.Transparent, 0.5f to Color.Transparent, 0.82f to back.copy(alpha = 0.8f), 1f to back)))
        Column(Modifier.align(Alignment.BottomStart).padding(horizontal = 20.dp)) {
            Text(title, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.headlineLarge, color = front)
            Text(subtitle, Modifier.padding(top = 2.dp), style = MaterialTheme.typography.bodyMedium, color = front.copy(alpha = 0.8f))
            if (credit.isNotEmpty()) Text(credit, Modifier.padding(top = 2.dp), maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelSmall, color = front.copy(alpha = 0.65f))
        }
    }
}

/** As músicas da lista importada que ainda não estão no celular, na ordem da lista. */
@Composable
fun WaitingSongsScreen(playlistName: String, entries: List<ListEntry>, onBack: () -> Unit, onScan: () -> Unit, onForget: () -> Unit,
    playingPreview: String?, onPreview: (ListEntry) -> Unit, onStopPreview: () -> Unit, onFree: (String) -> Unit, onSay: (String) -> Unit,
) {
    var chosen by remember { mutableStateOf<ListEntry?>(null) }
    DisposableEffect(Unit) { onDispose(onStopPreview) }
    chosen?.let { WaitingSongSheet(it, onFree, onSay) { chosen = null } }
    var query by rememberSaveable { mutableStateOf("") }
    val words = query.searchable().split(' ').filter { it.isNotBlank() }
    val visible = remember(entries, query) { entries.filter { e -> "${e.title} ${e.artist}".searchable().let { t -> words.all { it in t } } } }
    Column(Modifier.fillMaxSize().imePadding()) {
        ScreenBar("Faltam na lista", onBack) { if (entries.isNotEmpty()) TextButton(onForget) { Text("Esquecer") } }
        if (entries.isEmpty()) {
            EmptyState(Icons.Rounded.Check, "Lista completa", "Todas as músicas de “$playlistName” estão no celular.")
            return
        }
        SearchField(query, { query = it }, "Procurar entre ${songCount(entries.size)}")
        LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(top = 8.dp, bottom = 24.dp)) {
            item {
                Text(
                    "Copie os arquivos para o celular e toque em Buscar. O app reconhece cada música pelo título, artista e duração.",
                    Modifier.padding(horizontal = 20.dp, vertical = 6.dp), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                TextButton(onScan, Modifier.padding(horizontal = 8.dp)) { Text("Buscar no celular") }
            }
            items(visible, key = { it.position }) { e ->
                Row(Modifier.fillMaxWidth().clickable(onClickLabel = "Opções") { chosen = e }.padding(horizontal = 20.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(e.title, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleMedium)
                        Text(
                            e.artist.ifBlank { "Artista desconhecido" }, maxLines = 1, overflow = TextOverflow.Ellipsis,
                            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    if (e.durationMs > 0) Text(formatTime(e.durationMs), Modifier.padding(start = 12.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    if (e.previewUrl != null) {
                        val on = playingPreview == e.previewUrl
                        IconButton({ onPreview(e) }) { Icon(if (on) Icons.Rounded.Stop else Icons.Rounded.PlayArrow, if (on) "Parar prévia" else "Ouvir prévia de ${e.title}") }
                    }
                }
            }
        }
    }
}

@Composable
private fun WaitingSongSheet(entry: ListEntry, onFree: (String) -> Unit, onSay: (String) -> Unit, onDismiss: () -> Unit) = Sheet(onDismiss) {
    val links = LocalUriHandler.current
    val words = "${entry.artist} ${entry.title}".trim()
    Text(entry.title, Modifier.padding(horizontal = 24.dp), style = MaterialTheme.typography.titleLarge)
    Text(
        entry.artist.ifBlank { "Artista desconhecido" }, Modifier.padding(start = 24.dp, end = 24.dp, bottom = 8.dp),
        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    SheetAction(Icons.AutoMirrored.Rounded.OpenInNew, "Abrir no Spotify", "Para ouvir por lá") {
        onDismiss()
        runCatching { links.openUri(entry.spotifyId?.let { "https://open.spotify.com/track/$it" } ?: "https://open.spotify.com/search/${Uri.encode(words)}") }
            .onFailure { onSay("Não há um app para abrir esse link.") }
    }
    SheetAction(Icons.Rounded.CloudDownload, "Procurar versão gratuita", "Nos catálogos de música livre") { onDismiss(); onFree(words) }
}

/** Escolha de várias músicas de uma vez para uma playlist. */
@Composable
fun PickSongsScreen(playlistName: String, songs: List<Song>, already: Set<Long>, onBack: () -> Unit, onAdd: (List<Song>) -> Unit) {
    var query by rememberSaveable { mutableStateOf("") }
    var picked by rememberSaveable { mutableStateOf(listOf<Long>()) }
    val words = query.searchable().split(' ').filter { it.isNotBlank() }
    val visible = remember(songs, already, query) {
        songs.filter { s -> s.id !in already && "${s.title} ${s.artist} ${s.album} ${genreWords(s.genre)}".searchable().let { t -> words.all { it in t } } }
    }
    Column(Modifier.fillMaxSize().imePadding()) {
        ScreenBar("Adicionar músicas", onBack)
        SearchField(query, { query = it }, "Procurar na biblioteca")
        if (visible.isEmpty()) {
            Text(
                if (words.isEmpty()) "Todas as suas músicas já estão em “$playlistName”." else "Nenhum resultado para “${query.trim()}”.",
                Modifier.weight(1f).padding(20.dp), color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        LazyColumn(if (visible.isEmpty()) Modifier else Modifier.weight(1f), contentPadding = PaddingValues(vertical = 8.dp)) {
            items(visible, key = { it.id }) { song ->
                val on = song.id in picked
                Row(
                    Modifier.fillMaxWidth().toggleable(on, role = Role.Checkbox) { picked = if (on) picked - song.id else picked + song.id }
                        .padding(start = 20.dp, end = 12.dp, top = 6.dp, bottom = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Artwork(song.artworkPath, song.albumKeyOrTitle(), Modifier.size(46.dp))
                    Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
                        Text(song.title, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleMedium)
                        Text(
                            song.displayArtist, maxLines = 1, overflow = TextOverflow.Ellipsis,
                            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Checkbox(on, null, Modifier.padding(8.dp))
                }
            }
        }
        Button(
            { val byId = songs.associateBy { it.id }; onAdd(picked.mapNotNull(byId::get)) },
            Modifier.fillMaxWidth().padding(20.dp, 10.dp), enabled = picked.isNotEmpty(),
        ) { Text(if (picked.isEmpty()) "Escolha as músicas" else "Adicionar ${songCount(picked.size)}") }
    }
}

@Composable
private fun SearchField(query: String, onChange: (String) -> Unit, hint: String, modifier: Modifier = Modifier) {
    val keyboard = LocalSoftwareKeyboardController.current
    TextField(
        query, onChange, modifier.fillMaxWidth().padding(horizontal = 20.dp),
        placeholder = { Text(hint, maxLines = 1, overflow = TextOverflow.Ellipsis) }, singleLine = true, shape = RoundedCornerShape(14.dp),
        leadingIcon = { Icon(Icons.Rounded.Search, null) },
        trailingIcon = { if (query.isNotEmpty()) IconButton({ onChange("") }) { Icon(Icons.Rounded.Close, "Limpar") } },
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions { keyboard?.hide() },
        colors = TextFieldDefaults.colors(focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent),
    )
}

// ---- Pesquisa -----------------------------------------------------------------------------------

private enum class SearchFilter(val label: String) { ALL("Tudo"), SONGS("Músicas"), ARTISTS("Artistas"), ALBUMS("Álbuns"), GENRES("Gêneros"), LANGUAGES("Idiomas"), LYRICS("Letras") }

@Composable
fun SearchScreen(
    library: Library, actions: SongActions, onBack: () -> Unit, onArtist: (Artist) -> Unit, onAlbum: (Album) -> Unit, onGenre: (Genre) -> Unit, onLanguage: (Language) -> Unit,
    onOnline: (String) -> Unit, onWeb: (String) -> Unit, onSpotify: (String) -> Unit,
    lyricsIndex: suspend () -> LyricsIndex? = { null },
) {
    var query by rememberSaveable { mutableStateOf("") }
    var filter by rememberSaveable { mutableStateOf(SearchFilter.ALL) }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { if (query.isEmpty()) focus.requestFocus() }

    val index = remember(library.songs) { library.songs.map { it to "${it.title} ${it.artist} ${it.album} ${genreWords(it.genre)} ${if (it.language.isEmpty()) "" else languageName(it.language)}".searchable() } }
    val words = query.searchable().split(' ').filter { it.isNotBlank() }
    fun matches(text: String) = words.all { it in text }
    val songs = remember(index, query) { if (words.isEmpty()) emptyList() else index.filter { matches(it.second) }.map { it.first } }
    val artists = remember(library.artists, query) { if (words.isEmpty()) emptyList() else library.artists.filter { matches(it.name.searchable()) } }
    val albums = remember(library.albums, query) { if (words.isEmpty()) emptyList() else library.albums.filter { matches("${it.name} ${it.artist}".searchable()) } }
    val genres = remember(library.genres, query) { if (words.isEmpty()) emptyList() else library.genres.filter { it.name.isNotEmpty() && matches(genreWords(it.name).searchable()) } }
    val languages = remember(library.languages, query) { if (words.isEmpty()) emptyList() else library.languages.filter { it.tag.isNotEmpty() && matches(it.name.searchable()) } }
    val lyrics by produceState<LyricsIndex?>(null) { value = lyricsIndex() }
    val byKey = remember(library.songs) { library.songs.associateBy { it.fileKey } }
    // Procurar em todas as letras leva um instante: espera a pessoa parar de digitar.
    val verses by produceState(emptyList<Pair<Song, String>>(), lyrics, byKey, query) {
        delay(250)
        value = withContext(Dispatchers.Default) { lyrics?.find(query)?.mapNotNull { hit -> byKey[hit.fileKey]?.let { it to hit.verse } }?.take(30).orEmpty() }
    }
    val showLyrics = filter == SearchFilter.ALL || filter == SearchFilter.LYRICS
    val showLanguages = filter == SearchFilter.ALL || filter == SearchFilter.LANGUAGES
    val showGenres = filter == SearchFilter.ALL || filter == SearchFilter.GENRES
    val showArtists = filter == SearchFilter.ALL || filter == SearchFilter.ARTISTS
    val showAlbums = filter == SearchFilter.ALL || filter == SearchFilter.ALBUMS
    val showSongs = filter == SearchFilter.ALL || filter == SearchFilter.SONGS

    Column(Modifier.fillMaxSize().imePadding()) {
        ScreenBar("Pesquisar", onBack)
        SearchField(query, { query = it }, "Música, artista ou um trecho da letra", Modifier.focusRequester(focus))
        Row(
            Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) { SearchFilter.entries.forEach { FilterChip(it == filter, { filter = it }, { Text(it.label) }) } }

        val nothing = (!showSongs || songs.isEmpty()) && (!showArtists || artists.isEmpty()) && (!showAlbums || albums.isEmpty()) && (!showGenres || genres.isEmpty()) && (!showLanguages || languages.isEmpty()) && (!showLyrics || verses.isEmpty())
        when {
            words.isEmpty() -> Column {
                Text(
                    "Digite para procurar entre ${songCount(library.songs.size)}, ou busque na internet.", Modifier.padding(20.dp),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                InternetOptions("", onOnline, onWeb, onSpotify)
            }
            nothing -> Column(Modifier.verticalScroll(rememberScrollState())) {
                Text(
                    "Nenhum resultado para “${query.trim()}” na sua biblioteca.", Modifier.padding(20.dp),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                InternetOptions(query.trim(), onOnline, onWeb, onSpotify)
            }
            else -> LazyColumn(contentPadding = PaddingValues(bottom = 24.dp)) {
                if (showGenres && genres.isNotEmpty()) {
                    item { SectionTitle("Gêneros") }
                    items(genres, key = { "ge" + it.name }) {
                        PlaylistRow(it.artworkPath, it.name, songCount(it.songs.size), Icons.Rounded.Category) { onGenre(it) }
                    }
                }
                if (showLanguages && languages.isNotEmpty()) {
                    item { SectionTitle("Idiomas") }
                    items(languages, key = { "id" + it.tag }) {
                        PlaylistRow(it.artworkPath, it.name, songCount(it.songs.size), Icons.Rounded.Language) { onLanguage(it) }
                    }
                }
                if (showArtists && artists.isNotEmpty()) {
                    item { SectionTitle("Artistas") }
                    items(artists, key = { "ar" + it.name.lowercase() }) {
                        PlaylistRow(it.artworkPath, it.displayName, songCount(it.songs.size), Icons.Rounded.Person) { onArtist(it) }
                    }
                }
                if (showAlbums && albums.isNotEmpty()) {
                    item { SectionTitle("Álbuns") }
                    items(albums, key = { "al" + it.key }) {
                        PlaylistRow(it.artworkPath, it.displayName, it.displayArtist, Icons.Rounded.Album) { onAlbum(it) }
                    }
                }
                if (showSongs && songs.isNotEmpty()) {
                    item { SectionTitle("Músicas") }
                    itemsIndexed(songs, key = { _, s -> s.id }) { i, _ -> SongItem(songs, i, actions) }
                }
                if (showLyrics && verses.isNotEmpty()) {
                    item { SectionTitle("Na letra") }
                    val found = verses.map { it.first }
                    itemsIndexed(verses, key = { _, v -> "le" + v.first.id }) { i, (song, verse) -> VerseRow(song, verse, { actions.play(found, i) }) { actions.menu(song) } }
                }
                item { SectionTitle("Na internet") }
                item { InternetOptions(query.trim(), onOnline, onWeb, onSpotify) }
            }
        }
    }
}

@Composable
private fun VerseRow(song: Song, verse: String, onPlay: () -> Unit, onMenu: () -> Unit) = Row(
    Modifier.fillMaxWidth().clickable(onClick = onPlay).padding(start = 20.dp, end = 4.dp, top = 7.dp, bottom = 7.dp), verticalAlignment = Alignment.CenterVertically,
) {
    Artwork(song.artworkPath, song.albumKeyOrTitle(), Modifier.size(50.dp))
    Column(Modifier.weight(1f).padding(start = 14.dp)) {
        Text("“$verse”", maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleMedium)
        Text("${song.title} · ${song.displayArtist}", maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    IconButton(onMenu) { Icon(Icons.Rounded.MoreVert, "Opções de ${song.title}", tint = MaterialTheme.colorScheme.onSurfaceVariant) }
}

@Composable
private fun InternetOptions(query: String, onOnline: (String) -> Unit, onWeb: (String) -> Unit, onSpotify: (String) -> Unit) = Column {
    PlaylistRow(null, "Músicas gratuitas", "Ouça e baixe com um toque", Icons.Rounded.CloudDownload) { onOnline(query) }
    PlaylistRow(null, "Pesquisar na web", "Abre o Google aqui no app", Icons.Rounded.Language) { onWeb(query) }
    PlaylistRow(null, "Link do Spotify", "Monta a playlist com o que você já tem", Icons.Rounded.Link) { onSpotify(spotifyLink(query).orEmpty()) }
}
