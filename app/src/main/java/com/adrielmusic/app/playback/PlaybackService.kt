package com.adrielmusic.app.playback

import android.app.PendingIntent
import android.content.Intent
import android.os.Bundle
import android.os.SystemClock
import androidx.annotation.OptIn
import androidx.core.net.toUri
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.session.MediaSession
import androidx.media3.session.LibraryResult
import androidx.media3.session.MediaLibraryService
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionError
import androidx.media3.session.SessionResult
import com.adrielmusic.app.AdrielMusicApp
import com.adrielmusic.app.MainActivity
import com.adrielmusic.app.data.Listen
import com.adrielmusic.app.data.SavedQueue
import com.adrielmusic.app.data.Song
import com.adrielmusic.app.data.continuation
import com.adrielmusic.app.drive.isInDrive
import com.adrielmusic.app.floating.FloatingPlayer
import com.adrielmusic.app.widget.PlayerWidget
import com.google.common.collect.ImmutableList
import com.google.common.util.concurrent.ListenableFuture
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.guava.future
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Mantém a música tocando com o app fechado. A notificação e os controles da tela de bloqueio
 * são criados pelo Media3 a partir da [MediaSession]; a tela do carro, a partir da [CarLibrary].
 */
@OptIn(UnstableApi::class)
@kotlin.OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class PlaybackService : MediaLibraryService() {
    private val app get() = application as AdrielMusicApp
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private lateinit var player: ExoPlayer
    private var session: MediaLibrarySession? = null
    private val car by lazy { CarLibrary(app.repository) }
    private var consecutiveErrors = 0
    private var lastMarkedId: String? = null
    private val listens = ListenTracker(SystemClock::elapsedRealtime, System::currentTimeMillis) { songId, startedAt, listenedMs ->
        app.scope.launch {
            val dao = app.repository.dao
            dao.songsByIds(listOf(songId)).firstOrNull()?.let {
                dao.saveListen(Listen(startedAt, it.fileKey, it.title, it.artist, it.artworkPath, listenedMs))
            }
        }
    }
    private val eq = EqState()
    private lateinit var mixer: Mixer
    private val loudness by lazy { Loudness(this, app.repository.dao) }
    private var levelJob: Job? = null
    private lateinit var floating: FloatingPlayer
    private val durationMs get() = player.duration.coerceAtLeast(0)

    override fun onCreate() {
        super.onCreate()
        player = ExoPlayer.Builder(this, equalizedRenderers(this, eq, app.karaoke.voice, main = true))
            .setMediaSourceFactory(DefaultMediaSourceFactory(DriveSource.Factory(this, app.drive), seekableExtractors()))
            .setAudioAttributes(
                AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MUSIC).build(),
                /* handleAudioFocus = */ true,
            )
            .setWakeMode(C.WAKE_MODE_LOCAL)
            .build()
        player.addListener(listener)
        mixer = Mixer(this, player, eq, app.karaoke.voice, app.sleepTimer, scope)
        player.addListener(mixer)
        floating = FloatingPlayer(this, player, scope)
        scope.launch { app.sleepTimer.state.collect { player.pauseAtEndOfMediaItems = it == SleepTimer.EndOfSong } }
        scope.launch { app.settings.settings.map { it.evenVolume }.distinctUntilChanged().collect { updateLevel() } }

        scope.launch { combine(app.karaoke.mode, app.karaoke.ready) { mode, ready -> mode to ready.keys }.distinctUntilChanged().collect { updateVoice() } }

        val openApp = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java).putExtra(MainActivity.EXTRA_OPEN_PLAYER, true),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        session = MediaLibrarySession.Builder(this, player, callback).setSessionActivity(openApp).build()

        scope.launch {
            app.settings.settings.collect {
                player.setPlaybackSpeed(it.speed)
                player.skipSilenceEnabled = it.skipSilence
                player.setHandleAudioBecomingNoisy(it.pauseOnDisconnect)
                mixer.crossfadeMs = it.crossfade * 1000L
            }
        }
        // Acompanha a música e também o gênero dela, que pode ser descoberto ou corrigido enquanto toca.
        scope.launch {
            combine(app.settings.settings, playing.flatMapLatest { id -> id?.let(app.repository.dao::watchSong) ?: flowOf(null) }) { settings, song -> settings.gainsFor(song) }
                .distinctUntilChanged().collect { eq.gains = it }
        }
        scope.launch {
            restoreQueue()
            queueRestored = true
            updateWidget()
        }
        scope.launch {
            while (true) {
                delay(5_000)
                if (player.isPlaying) {
                    savePosition()
                    listens.tick(durationMs)
                    // Quem limpou a fila só recebe outras perto do fim da música.
                    if (durationMs > 0 && durationMs - player.currentPosition < 25_000) keepPlaying(0)
                }
            }
        }
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo) = session

    override fun onDestroy() {
        savePosition()
        listens.onPlaying(false, durationMs)
        floating.release()
        scope.cancel()
        mixer.release()
        updateWidget(stopped = true)
        session?.release()
        session = null
        player.removeListener(listener)
        player.release()
        super.onDestroy()
    }

    private suspend fun restoreQueue() {
        val saved = app.settings.loadQueue() ?: return
        val queue = restoredQueue(saved) ?: return
        // Se o usuário já escolheu uma música enquanto carregava, a escolha dele vale.
        if (player.mediaItemCount == 0) {
            player.repeatMode = saved.repeatMode
            player.shuffleModeEnabled = saved.shuffle
            player.setMediaItems(queue.mediaItems, queue.startIndex, queue.startPositionMs)
            if (saved.shuffle) player.setPlayOrder(saved.order.takeIf { queue.mediaItems.size == saved.songIds.size })
            player.prepare()
        }
    }

    private var queueRestored = false

    /** Antes de a fila salva voltar, um tocador vazio não quer dizer que não há música. */
    private fun updateWidget(stopped: Boolean = false) {
        val empty = player.mediaItemCount == 0
        if (empty && !queueRestored) return
        val playing = !stopped && player.playWhenReady && player.playbackState != Player.STATE_ENDED
        PlayerWidget.show(this, player.mediaMetadata.takeIf { !empty }, playing)
    }

    private suspend fun restoredQueue(saved: SavedQueue): MediaSession.MediaItemsWithStartPosition? {
        val songs = app.repository.songsInOrder(saved.songIds)
        if (songs.isEmpty()) return null
        // Pela posição na fila, e não só pelo id: a mesma música pode aparecer mais de uma vez.
        val index = if (songs.size == saved.songIds.size) saved.index
            else songs.indexOfFirst { it.id == saved.songIds.getOrNull(saved.index) }
        val valid = index in songs.indices
        return MediaSession.MediaItemsWithStartPosition(
            songs.map { it.toPlayingItem() }, if (valid) index else 0, if (valid) saved.positionMs else 0,
        )
    }

    /** A música atual, para o equalizador automático. */
    private val playing = MutableStateFlow<Long?>(null)

    /** Volume da música atual e, já adiantada, a medição da próxima. */
    private fun updateLevel() {
        levelJob?.cancel()
        if (!app.settings.settings.value.evenVolume) return mixer.setLevel(1f, smooth = true)
        val current = player.currentMediaItem?.mediaId?.toLongOrNull() ?: return
        val known = levels[current]
        if (known != null) mixer.setLevel(known, smooth = false)
        levelJob = scope.launch {
            suspend fun level(id: Long) = levels[id]
                ?: app.repository.dao.songsByIds(listOf(id)).firstOrNull()?.let { Loudness.gain(loudness.of(it)) }?.also { levels[id] = it }
            if (known == null) level(current)?.let { mixer.setLevel(it, smooth = true) }
            val next = player.nextMediaItemIndex.takeIf { it != C.INDEX_UNSET }?.let { player.getMediaItemAt(it).mediaId.toLongOrNull() }
            if (next != null) level(next)
        }
    }

    private val levels = HashMap<Long, Float>()
    private var nextJob: Job? = null

    /** A que está no Google Drive é baixada enquanto a anterior toca. */
    private fun prepareNext() {
        nextJob?.cancel()
        val next = player.nextMediaItemIndex.takeIf { it != C.INDEX_UNSET }?.let { player.getMediaItemAt(it).mediaId.toLongOrNull() } ?: return
        nextJob = scope.launch {
            // Quem está pulando músicas não precisa baixar todas.
            delay(4_000)
            app.repository.songsInOrder(listOf(next)).firstOrNull()?.takeIf { it.isInDrive }?.let { app.drive.prepare(it.uri) }
        }
    }

    private var moreJob: Job? = null

    /** Na última da fila, põe músicas parecidas depois dela. */
    private fun keepPlaying(afterMs: Long) {
        fun isEnding() = app.settings.settings.value.keepPlaying && player.mediaItemCount > 0 && player.repeatMode == Player.REPEAT_MODE_OFF &&
            player.nextMediaItemIndex == C.INDEX_UNSET && app.sleepTimer.state.value != SleepTimer.EndOfSong
        if (moreJob?.isActive == true && afterMs == 0L) return
        moreJob?.cancel()
        if (!isEnding()) return
        moreJob = scope.launch {
            delay(afterMs)
            val id = player.currentMediaItem?.mediaId?.toLongOrNull() ?: return@launch
            val queue = (0 until player.mediaItemCount).mapNotNull { player.getMediaItemAt(it).mediaId.toLongOrNull() }
            val more = withContext(Dispatchers.Default) {
                val songs = app.repository.dao.allSongs()
                val last = songs.firstOrNull { it.id == id } ?: return@withContext emptyList()
                val missing = app.repository.missing.value
                continuation(last, queue, songs.filter { it.id !in missing && app.drive.canPlayNow(it) }, app.repository.dao.allListens())
            }
            if (isEnding() && player.currentMediaItem?.mediaId == id.toString()) player.addToQueue(more.map { it.toPlayingItem() }, next = false)
        }
    }

    /** A versão que deve tocar agora: a do karaokê, se houver uma preparada, ou a original. */
    private fun Song.toPlayingItem(): MediaItem = toMediaItem().let { item ->
        app.karaoke.file(fileKey)?.let { item.buildUpon().setUri(it.toUri()).build() } ?: item
    }

    private val MediaItem.isKaraoke get() = app.karaoke.owns(localConfiguration?.uri?.path)
    private var changingVoice = false

    /** Troca na fila as músicas preparadas, no mesmo ponto; nas outras, a voz é reduzida na hora. */
    private suspend fun updateVoice() {
        val items = (0 until player.mediaItemCount).map(player::getMediaItemAt)
        if (app.karaoke.ready.value.isNotEmpty() || items.any { it.isKaraoke }) {
            refresh(app.repository.songsInOrder(items.mapNotNull { it.mediaId.toLongOrNull() }.distinct()))
        }
        reduceVoice()
    }

    private fun refresh(songs: List<Song>) {
        changingVoice = true
        player.refreshQueue(songs.map { it.toPlayingItem() })
        changingVoice = false
        reduceVoice()
    }

    private fun reduceVoice() {
        app.karaoke.voice.amount = if (player.currentMediaItem?.isKaraoke == true) 0f else app.karaoke.mode.value.cut
    }

    private fun saveQueue() {
        if (!app.settings.settings.value.rememberQueue) return
        app.settings.saveQueue(
            (0 until player.mediaItemCount).map { player.getMediaItemAt(it).mediaId.toLongOrNull() ?: -1 },
            if (player.shuffleModeEnabled) player.playOrder() else emptyList(),
        )
        savePosition()
    }

    private fun savePosition() {
        if (!app.settings.settings.value.rememberQueue || player.mediaItemCount == 0) return
        app.settings.savePosition(
            player.currentMediaItemIndex, player.currentPosition, player.shuffleModeEnabled, player.repeatMode,
        )
    }

    private val listener = object : Player.Listener {
        /** Ao ligar o aleatório, a música atual vira a primeira: assim nenhuma fica sem tocar. */
        override fun onShuffleModeEnabledChanged(enabled: Boolean) {
            if (enabled) player.setPlayOrder(null)
        }

        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            // Trocar a versão da mesma música não é começar outra audição.
            if (changingVoice) return
            listens.onSongChanged(mediaItem?.mediaId?.toLongOrNull())
            playing.value = mediaItem?.mediaId?.toLongOrNull()
            updateLevel()
            prepareNext()
            keepPlaying(3_000)
            app.karaoke.voice.songChanged()
            reduceVoice()
        }

        override fun onIsPlayingChanged(isPlaying: Boolean) = listens.onPlaying(isPlaying, durationMs)

        override fun onEvents(p: Player, events: Player.Events) {
            if (events.containsAny(Player.EVENT_TIMELINE_CHANGED, Player.EVENT_SHUFFLE_MODE_ENABLED_CHANGED)) {
                saveQueue()
            } else if (events.containsAny(
                    Player.EVENT_MEDIA_ITEM_TRANSITION, Player.EVENT_IS_PLAYING_CHANGED,
                    Player.EVENT_POSITION_DISCONTINUITY, Player.EVENT_REPEAT_MODE_CHANGED,
                )
            ) {
                savePosition()
            }
            if (events.containsAny(Player.EVENT_MEDIA_METADATA_CHANGED, Player.EVENT_PLAY_WHEN_READY_CHANGED, Player.EVENT_PLAYBACK_STATE_CHANGED, Player.EVENT_TIMELINE_CHANGED)) {
                updateWidget()
            }
            val id = p.currentMediaItem?.mediaId
            if (p.isPlaying) {
                consecutiveErrors = 0
                if (id != null && id != lastMarkedId) {
                    lastMarkedId = id
                    id.toLongOrNull()?.let { app.scope.launch { app.repository.dao.markPlayed(it, System.currentTimeMillis()) } }
                }
            }
        }

        /** Arquivo apagado ou corrompido: pula para o próximo, sem entrar em ciclo infinito. */
        override fun onPlayerError(error: PlaybackException) {
            val item = player.currentMediaItem
            if (item?.isKaraoke == true) {
                // A versão preparada se perdeu: volta à original, que toca do mesmo ponto.
                scope.launch {
                    val song = app.repository.songsInOrder(listOfNotNull(item.mediaId.toLongOrNull())).firstOrNull() ?: return@launch
                    app.karaoke.delete(listOf(song.fileKey))
                    refresh(listOf(song))
                    player.prepare()
                }
                return
            }
            consecutiveErrors++
            scope.launch {
                // O arquivo pode ter saído do celular depois de entrar na fila: ela passa a usar o endereço novo, do mesmo ponto.
                app.repository.refreshAvailability()
                val queue = (0 until player.mediaItemCount).map(player::getMediaItemAt)
                val songs = app.repository.songsInOrder(queue.mapNotNull { it.mediaId.toLongOrNull() }.distinct())
                val moved = item != null && songs.any { it.id.toString() == item.mediaId && it.uri != item.localConfiguration?.uri.toString() }
                if (player.playerError == null || player.currentMediaItem?.mediaId != item?.mediaId) return@launch
                if (moved) {
                    refresh(songs)
                    player.prepare()
                } else if (player.hasNextMediaItem() && consecutiveErrors < player.mediaItemCount) {
                    player.seekToNextMediaItem()
                    player.prepare()
                }
            }
        }
    }

    private val callback = object : MediaLibrarySession.Callback {
        override fun onConnect(session: MediaSession, controller: MediaSession.ControllerInfo): MediaSession.ConnectionResult {
            val default = super.onConnect(session, controller)
            // Os comandos de fila são só para a interface do próprio app.
            if (!default.isAccepted || controller.packageName != packageName) return default
            return MediaSession.ConnectionResult.AcceptedResultBuilder(session)
                .setAvailableSessionCommands(default.availableSessionCommands.buildUpon().addSessionCommands(QueueCommand.all).build())
                .setAvailablePlayerCommands(default.availablePlayerCommands)
                .build()
        }

        override fun onCustomCommand(
            session: MediaSession, controller: MediaSession.ControllerInfo, command: SessionCommand, args: Bundle,
        ): ListenableFuture<SessionResult> = scope.future {
            suspend fun songs() = app.repository.songsInOrder(args.getLongArray("ids")?.toList().orEmpty())
            suspend fun items() = songs().map { it.toPlayingItem() }
            when (command.customAction) {
                QueueCommand.PLAY -> player.playQueue(
                    items(), args.getInt("index"), if (args.containsKey("shuffle")) args.getBoolean("shuffle") else player.shuffleModeEnabled,
                )
                QueueCommand.ADD -> player.addToQueue(items(), next = args.getBoolean("next"))
                QueueCommand.MOVE -> player.moveInQueue(args.getInt("from"), args.getInt("to"))
                QueueCommand.CLEAR -> player.clearQueue()
                QueueCommand.REFRESH -> refresh(songs())
                else -> return@future SessionResult(SessionError.ERROR_NOT_SUPPORTED)
            }
            SessionResult(SessionResult.RESULT_SUCCESS)
        }

        /** Só toca músicas da biblioteca: o endereço do arquivo vem do banco, nunca de quem pediu. */
        override fun onAddMediaItems(
            mediaSession: MediaSession, controller: MediaSession.ControllerInfo, mediaItems: List<MediaItem>,
        ): ListenableFuture<List<MediaItem>> = scope.future {
            app.repository.songsInOrder(mediaItems.mapNotNull { it.mediaId.toLongOrNull() }).map { it.toPlayingItem() }
        }

        /** Escolher uma música no carro toca a lista em que ela está; um pedido falado vira uma busca na biblioteca. */
        override fun onSetMediaItems(
            mediaSession: MediaSession, controller: MediaSession.ControllerInfo, mediaItems: List<MediaItem>, startIndex: Int, startPositionMs: Long,
        ): ListenableFuture<MediaSession.MediaItemsWithStartPosition> {
            val asked = mediaItems.singleOrNull() ?: return super.onSetMediaItems(mediaSession, controller, mediaItems, startIndex, startPositionMs)
            val words = asked.requestMetadata.searchQuery
            if (words == null && asked.mediaId.toLongOrNull() != null) return super.onSetMediaItems(mediaSession, controller, mediaItems, startIndex, startPositionMs)
            return scope.future {
                val choice = when {
                    words.isNullOrBlank() -> car.choose(asked.mediaId) ?: car.anything()
                    else -> car.request(words)?.let { CarChoice(it.songs, 0) }
                }
                if (choice == null || choice.songs.isEmpty()) throw UnsupportedOperationException("Nada na biblioteca")
                if (choice.shuffle) player.shuffleModeEnabled = true else if (words != null) player.shuffleModeEnabled = false
                MediaSession.MediaItemsWithStartPosition(choice.songs.map { it.toPlayingItem() }, choice.index, C.TIME_UNSET)
            }
        }

        // ---- A tela do carro -------------------------------------------------------------------------

        private fun canBrowse(who: MediaSession.ControllerInfo) = who.packageName == packageName || who.isTrusted || who.packageName in CarLibrary.GUESTS

        override fun onGetLibraryRoot(session: MediaLibrarySession, browser: MediaSession.ControllerInfo, params: LibraryParams?): ListenableFuture<LibraryResult<MediaItem>> = scope.future {
            when {
                !canBrowse(browser) -> LibraryResult.ofError(SessionError.ERROR_PERMISSION_DENIED)
                params?.isRecent == true -> LibraryResult.ofItem(car.root().buildUpon().setMediaId(CarLibrary.RECENT).build(), params)
                else -> LibraryResult.ofItem(car.root(), params)
            }
        }

        override fun onGetItem(session: MediaLibrarySession, browser: MediaSession.ControllerInfo, mediaId: String): ListenableFuture<LibraryResult<MediaItem>> = scope.future {
            if (!canBrowse(browser)) LibraryResult.ofError(SessionError.ERROR_PERMISSION_DENIED)
            else car.item(mediaId)?.let { LibraryResult.ofItem(it, null) } ?: LibraryResult.ofError(SessionError.ERROR_BAD_VALUE)
        }

        override fun onGetChildren(
            session: MediaLibrarySession, browser: MediaSession.ControllerInfo, parentId: String, page: Int, pageSize: Int, params: LibraryParams?,
        ): ListenableFuture<LibraryResult<ImmutableList<MediaItem>>> = scope.future {
            if (!canBrowse(browser)) return@future LibraryResult.ofError(SessionError.ERROR_PERMISSION_DENIED)
            val items = if (parentId == CarLibrary.RECENT) car.last(app.settings.loadQueue()?.let { it.songIds.getOrNull(it.index) }) else car.children(parentId)
            if (items == null) LibraryResult.ofError(SessionError.ERROR_BAD_VALUE) else LibraryResult.ofItemList(items.page(page, pageSize), params)
        }

        override fun onSearch(session: MediaLibrarySession, browser: MediaSession.ControllerInfo, query: String, params: LibraryParams?): ListenableFuture<LibraryResult<Void>> = scope.future {
            if (!canBrowse(browser)) return@future LibraryResult.ofError(SessionError.ERROR_PERMISSION_DENIED)
            session.notifySearchResultChanged(browser, query, car.search(query).size, params)
            LibraryResult.ofVoid()
        }

        override fun onGetSearchResult(
            session: MediaLibrarySession, browser: MediaSession.ControllerInfo, query: String, page: Int, pageSize: Int, params: LibraryParams?,
        ): ListenableFuture<LibraryResult<ImmutableList<MediaItem>>> = scope.future {
            if (!canBrowse(browser)) LibraryResult.ofError(SessionError.ERROR_PERMISSION_DENIED) else LibraryResult.ofItemList(car.search(query).page(page, pageSize), params)
        }

        private fun List<MediaItem>.page(page: Int, size: Int) = drop((page.toLong() * size).coerceAtMost(Int.MAX_VALUE.toLong()).toInt()).take(size)

        /** Botão "play" do fone ou do sistema com o app fechado: retoma de onde parou. */
        override fun onPlaybackResumption(
            mediaSession: MediaSession, controller: MediaSession.ControllerInfo,
        ): ListenableFuture<MediaSession.MediaItemsWithStartPosition> = scope.future {
            app.settings.loadQueue()?.let { restoredQueue(it) } ?: throw UnsupportedOperationException("Nenhuma fila salva")
        }
    }
}

fun Song.toMediaItem(): MediaItem = MediaItem.Builder()
    .setMediaId(id.toString())
    .setUri(uri)
    .setClippingConfiguration(
        MediaItem.ClippingConfiguration.Builder().setStartPositionMs(trimStartMs).setEndPositionMs(if (trimEndMs > 0) trimEndMs else C.TIME_END_OF_SOURCE).build(),
    )
    .setMediaMetadata(
        MediaMetadata.Builder()
            .setTitle(title)
            .setArtist(displayArtist)
            .setAlbumTitle(album.ifBlank { null })
            .setArtworkUri(artworkPath?.let { File(it).toUri() })
            .setIsPlayable(true)
            .setIsBrowsable(false)
            .setMediaType(MediaMetadata.MEDIA_TYPE_MUSIC)
            .build(),
    )
    .build()
