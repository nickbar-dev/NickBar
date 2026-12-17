package com.example.nickbar

import android.app.Application
import android.content.ComponentName
import android.os.Bundle
import android.net.Uri
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext

enum class Viz { BARS, SPECTROGRAM }
enum class SortMode { ARTIST, ALBUM, TITLE }

internal fun alphabeticalKey(track: Track, mode: SortMode): String = fold(
    when (mode) {
        SortMode.ARTIST -> track.artist
        SortMode.ALBUM -> track.album
        SortMode.TITLE -> track.title
    },
)

/** Item da fila com título, artista, capa e os dados técnicos (usados na notificação e no Discord). */
@UnstableApi
internal fun Track.toMediaItem(): MediaItem = MediaItem.Builder()
    .setUri(uri)
    .setMediaId(mediaId)
    .setMediaMetadata(
        MediaMetadata.Builder()
            .setTitle(title)
            .setArtist(artist)
            .setAlbumTitle(album)
            .setArtworkUri(artworkUri ?: uri.takeUnless { isOnline })
            .setDurationMs(durationMs)
            .setExtras(Bundle().apply {
                putString("format", format)
                putInt("bitrate", bitrateKbps)
                onlineSourceUrl?.let { putString("onlineSourceUrl", it) }
            })
            .build()
    )
    .build()

@UnstableApi
class PlayerViewModel(app: Application) : AndroidViewModel(app) {

    val spectrum = PlayerHolder.spectrum
    val player: ExoPlayer = PlayerHolder.player(app)
    internal val playbackSettings = PlayerHolder.playbackPreferences
    internal var mixEditorSession by mutableStateOf<MixEditorSession?>(null)
        private set

    internal fun openMixEditor(playlistId: String, from: Track, to: Track) {
        mixEditorSession = MixEditorSession(playlistId, from, to,
            playbackSettings.playlistMix(playlistId, from.id, to.id),
            playbackSettings.playlistTransition(playlistId, from.id, to.id)
                .takeIf { it >= 0 } ?: playbackSettings.crossfadeSeconds.intValue)
    }

    internal fun closeMixEditor() { mixEditorSession = null }

    internal fun saveMixEditor(plan: MixPlan?) {
        val session = mixEditorSession ?: return
        playbackSettings.setPlaylistMix(session.playlistId, session.from.id, session.to.id, plan)
        closeMixEditor()
    }
    private var pendingResume = if (player.mediaItemCount == 0) playbackSettings.restore() else null

    // Conectar um controller é o que "acorda" o PlaybackService (notificação e segundo plano)
    private val controllerFuture = MediaController.Builder(
        app, SessionToken(app, ComponentName(app, PlaybackService::class.java))
    ).buildAsync()

    private val playlistStore = PlaylistStore(app)
    private val folderStore = MusicFolders(app)
    var musicFolders by mutableStateOf(folderStore.saved()); private set
    internal var lyricsFolder by mutableStateOf(folderStore.savedLyricsFolder())
        private set
    var libraryLoading by mutableStateOf(false); private set
    var libraryError by mutableStateOf<String?>(null); private set
    private val librarySnapshot = LibrarySnapshot(app)
    private var libraryLoad: Job? = null
    private var librarySource: Pair<Boolean, List<Uri>>? = null

    private val playbackPrefs = app.getSharedPreferences("nickbar_playback", android.content.Context.MODE_PRIVATE)
    var speedStep by mutableIntStateOf(20); private set
    var pitchFollowsSpeed by mutableStateOf(playbackPrefs.getBoolean("pitch_follows_speed", false))
        private set

    private val tagPrefs = app.getSharedPreferences("nickbar_tags", android.content.Context.MODE_PRIVATE)
    var deleteTargets by mutableStateOf<List<Track>>(emptyList())
    var deleting by mutableStateOf(false)
    fun cancelDeletion() { deleteTargets = emptyList(); deleting = false }
    fun finishDeletion(ids: Set<Long>, granted: Boolean) {
        if (ids.isNotEmpty()) {
            for (i in queue.indices.reversed()) if (queue[i].id in ids) removeFromQueue(i)
            tracks = tracks.filterNot { it.id in ids }
            savePlaylists(playlists.map { p -> p.copy(trackIds = p.trackIds.filterNot { it in ids }) })
            load(granted, refresh = true)
        }
        cancelDeletion()
    }

    var tagTarget by mutableStateOf<Track?>(null)
    var tagError by mutableStateOf<String?>(null)
    var savingTags by mutableStateOf(false); private set

    fun closeTagEditor() {
        tagTarget = null
        tagError = null
    }

    private fun applyTags(t: Track): Track {
        val key = "track/${t.id}"
        val originalKey = t.uri.toString()
        fun tag(field: String, fallback: String): String =
            tagPrefs.getString("$key/$field", null)
                ?: tagPrefs.getString("$originalKey/$field", fallback)
                ?: fallback
        return t.copy(
            title = tag("title", t.title),
            artist = tag("artist", t.artist),
            album = tag("album", t.album),
            genre = tag("genre", t.genre),
        )
    }

    internal fun saveTags(track: Track, edit: AudioTagEdit, writeUri: android.net.Uri = track.uri) {
        if (savingTags) return
        savingTags = true
        tagError = null
        viewModelScope.launch {
            val context = getApplication<Application>()
            val editingCurrent = player.currentMediaItem?.mediaId == track.id.toString()
            val shouldResume = editingCurrent && player.playWhenReady
            if (editingCurrent) player.stop()
            try {
                val size = withContext(Dispatchers.IO) { AudioTagWriter.save(context, track, edit, writeUri) }
                val updated = track.copy(
                    title = edit.title,
                    artist = edit.artist.ifBlank { "Artista desconhecido" },
                    album = edit.album.ifBlank { "Álbum desconhecido" },
                    genre = edit.genre.ifBlank { "Sem gênero" },
                    trackNumber = edit.extraTags[ExtraAudioTag.TRACK]?.let { it.toIntOrNull() ?: 0 }
                        ?: track.trackNumber,
                    year = edit.extraTags[ExtraAudioTag.YEAR]?.let { it.toIntOrNull() ?: 0 }
                        ?: track.year,
                    sizeBytes = size,
                )
                val oldLyrics = LyricsRepository.getManual(context, track)
                if (oldLyrics.isNotBlank() && LyricsRepository.getManual(context, updated).isBlank()) {
                    LyricsRepository.saveManual(context, updated, oldLyrics)
                }
                val preferences = tagPrefs.edit()
                for (field in listOf("title", "artist", "album", "genre")) {
                    preferences.remove("track/${track.id}/$field").remove("${track.uri}/$field")
                }
                preferences.apply()
                fun update(list: List<Track>) = list.map { if (it.id == track.id) updated else it }
                tracks = sortLibrary(update(tracks))
                queue = update(queue)
                PlayerHolder.originalOrder = update(PlayerHolder.originalOrder)
                CoverLoader.invalidate(track.uri)
                for (index in 0 until player.mediaItemCount) {
                    val item = player.getMediaItemAt(index)
                    if (item.mediaId != track.id.toString()) continue
                    val metadata = item.mediaMetadata.buildUpon()
                        .setTitle(updated.title).setArtist(updated.artist).setAlbumTitle(updated.album)
                    edit.extraTags[ExtraAudioTag.BPM]?.let { value ->
                        val extras = item.mediaMetadata.extras?.let { Bundle(it) } ?: Bundle()
                        extras.putString(EDITED_TEMPO, value)
                        metadata.setExtras(extras)
                    }
                    player.replaceMediaItem(index, item.buildUpon().setMediaMetadata(metadata.build()).build())
                }
                closeTagEditor()
            } catch (error: CancellationException) {
                throw error
            } catch (error: AudioTagRecoveryException) {
                tagError = ui(R.string.nb_tag_recovery, error.backup.absolutePath)
            } catch (_: AudioTagSelectionException) {
                tagError = ui(R.string.nb_tag_selection_mismatch)
            } catch (error: AudioTagStageException) {
                android.util.Log.w("NickBarTags", "Falha na etapa ${error.stage}", error)
                val message = when (error.stage) {
                    "read" -> R.string.nb_tag_stage_read
                    "metadata" -> R.string.nb_tag_stage_metadata
                    "verify" -> R.string.nb_tag_stage_verify
                    "selection" -> R.string.nb_tag_selection_mismatch
                    else -> R.string.nb_tag_stage_write
                }
                tagError = ui(message)
            } catch (_: SecurityException) {
                tagError = ui(R.string.nb_tag_no_access)
            } catch (error: Exception) {
                android.util.Log.w("NickBarTags", "Falha ao editar arquivo", error)
                tagError = ui(R.string.nb_tag_save_failed)
            } finally {
                if (editingCurrent && player.currentMediaItem?.mediaId == track.id.toString() &&
                    player.playbackState == Player.STATE_IDLE) {
                    player.prepare()
                    if (shouldResume) player.play()
                }
                savingTags = false
            }
        }
    }

    /** Biblioteca inteira. */
    var tracks by mutableStateOf<List<Track>>(emptyList()); private set
    /** Fila que está tocando agora (na ordem em que vai tocar). */
    var queue by mutableStateOf<List<Track>>(emptyList()); private set
    var currentIndex by mutableIntStateOf(-1); private set
    var isPlaying by mutableStateOf(false); private set
    var positionMs by mutableLongStateOf(0L); private set
    var audioInfo by mutableStateOf(""); private set
    var shuffle by mutableStateOf(PlayerHolder.shuffleOn); private set
    var repeatMode by mutableIntStateOf(player.repeatMode); private set

    var query by mutableStateOf("")
    var sort by mutableStateOf(
        SortMode.entries.firstOrNull { it.name == playbackPrefs.getString("sort_mode", null) } ?: SortMode.ARTIST,
    )
        private set

    var descending by mutableStateOf(playbackPrefs.getBoolean("sort_descending", false))
        private set

    internal fun setLibrarySort(mode: SortMode, descending: Boolean) {
        sort = mode
        this.descending = descending
        playbackPrefs.edit()
            .putString("sort_mode", mode.name)
            .putBoolean("sort_descending", descending)
            .apply()
    }
    var visualizerEnabled by mutableStateOf(playbackPrefs.getBoolean("visualizer_enabled", true))
        private set
    var visualizer by mutableStateOf(
        Viz.entries.firstOrNull { it.name == playbackPrefs.getString("visualizer_mode", null) } ?: Viz.BARS,
    )
        private set
    var logScale by mutableStateOf(playbackPrefs.getBoolean("visualizer_log_scale", spectrum.logScale))
        private set
    var dedicatedVisualizerArtwork by mutableStateOf(playbackPrefs.getBoolean("dedicated_visualizer_artwork", false))
        private set
    var vizDelayMs by mutableIntStateOf(spectrum.delayMs); private set
    var bluetoothOutput by mutableStateOf(false); private set

    var playlists by mutableStateOf(playlistStore.current()); private set

    /** Músicas da aba "Músicas": biblioteca com busca e ordenação aplicadas. */
    val visible: List<Track> by derivedStateOf {
        val base = when (sort) {
            SortMode.ARTIST -> tracks   // já vem ordenada por artista, álbum, faixa
            SortMode.ALBUM -> tracks.sortedWith(
                compareBy<Track> { fold(it.album) }.thenBy { fold(it.artist) }.thenBy { fold(it.title) }
            )
            SortMode.TITLE -> tracks.sortedBy { fold(it.title) }
        }
        val mode = sort
        val ordered = if (descending) base.sortedByDescending { alphabeticalKey(it, mode) } else base
        val q = fold(query.trim())
        if (q.isEmpty()) ordered else ordered.filter { it.searchKey.contains(q) }
    }

    val artists: List<Group> by derivedStateOf { artistGroups(tracks) }
    val albums: List<Group> by derivedStateOf { albumGroups(tracks) }
    val genres: List<Group> by derivedStateOf { genreGroups(tracks) }

    val current: Track? get() = queue.getOrNull(currentIndex)
    private val history = PlayerHolder.listeningHistory
    internal val mostPlayed by derivedStateOf { history.mostPlayed(tracks) }
    private var libraryClock by mutableLongStateOf(System.currentTimeMillis())
    val smartTracks by derivedStateOf {
        val now = libraryClock
        val favorites = playlists.firstOrNull { it.id == FAVORITES_ID }?.trackIds.orEmpty().toSet()
        playlists.mapNotNull { playlist ->
            playlist.smartRules?.let { playlist.id to history.match(it, tracks, favorites, now) }
        }.toMap()
    }

    internal var onlinePlaybackError by mutableStateOf(false)
        private set
    internal var buffering by mutableStateOf(false)
        private set
    internal var onlineDurationMs by mutableLongStateOf(0L)
        private set

    internal fun syncPlayer() {
        libraryClock = System.currentTimeMillis()
        syncQueue()
    }

    private fun syncQueue(preferLibrary: Boolean = false, timelineChanged: Boolean = false) {
        val count = player.mediaItemCount
        val selected = player.currentMediaItemIndex
        if (preferLibrary || queue.size != count ||
            (count > 0 && queue.getOrNull(selected)?.mediaId != player.currentMediaItem?.mediaId) ||
            (timelineChanged && queue.indices.any { queue[it].mediaId != player.getMediaItemAt(it).mediaId })) {
            val known = (PlayerHolder.originalOrder + queue + tracks).associateBy(Track::mediaId)
            val restored = (0 until count).map { index ->
                val item = player.getMediaItemAt(index)
                val metadata = item.mediaMetadata
                known[item.mediaId] ?: Track(
                    id = item.mediaId.toLongOrNull() ?: item.mediaId.hashCode().toLong(),
                    uri = item.localConfiguration?.uri ?: metadata.artworkUri ?: Uri.EMPTY,
                    title = metadata.title?.toString().orEmpty(),
                    artist = metadata.artist?.toString().orEmpty(),
                    album = metadata.albumTitle?.toString().orEmpty(),
                    durationMs = metadata.durationMs ?: 0L,
                    trackNumber = 0, year = 0, sizeBytes = 0L,
                    fileName = metadata.extras?.getString("format")?.let { "track.$it" }.orEmpty(),
                    bitrateKbps = metadata.extras?.getInt("bitrate") ?: 0,
                    audiusId = item.mediaId.takeIf { it.startsWith("audius:") }?.substringAfter(':'),
                    artworkUri = metadata.artworkUri?.takeIf {
                        item.mediaId.startsWith("audius:") || item.mediaId.startsWith("soundcloud:tracks:")
                    },
                    soundCloudUrn = item.mediaId.takeIf { it.startsWith("soundcloud:tracks:") },
                    onlineSourceUrl = metadata.extras?.getString("onlineSourceUrl"),
                )
            }
            if (queue != restored) queue = restored
            if (PlayerHolder.originalOrder.isEmpty()) PlayerHolder.originalOrder = queue
        }
        currentIndex = if (count == 0) -1 else player.currentMediaItemIndex
        positionMs = if (count == 0) 0L else player.currentPosition.coerceAtLeast(0L)
        isPlaying = player.isPlaying
        val online = current?.isOnline == true
        buffering = online && player.playWhenReady && player.playbackState == Player.STATE_BUFFERING
        onlineDurationMs = if (online) player.duration.coerceAtLeast(0L) else 0L
        onlinePlaybackError = online && player.playerError != null
    }

    private val listener = object : Player.Listener {
        override fun onPlayerError(error: PlaybackException) {
            onlinePlaybackError = current?.isOnline == true
        }
        override fun onIsPlayingChanged(playing: Boolean) { isPlaying = playing }
        override fun onRepeatModeChanged(mode: Int) { repeatMode = mode }
        override fun onEvents(player: Player, events: Player.Events) {
            if (events.containsAny(Player.EVENT_TIMELINE_CHANGED, Player.EVENT_MEDIA_ITEM_TRANSITION,
                    Player.EVENT_POSITION_DISCONTINUITY, Player.EVENT_IS_PLAYING_CHANGED,
                    Player.EVENT_PLAYBACK_STATE_CHANGED, Player.EVENT_PLAY_WHEN_READY_CHANGED, Player.EVENT_PLAYER_ERROR)) {
                syncQueue(timelineChanged = events.contains(Player.EVENT_TIMELINE_CHANGED))
            }
        }
    }

    init {
        applyVisualizerMode()
        spectrum.logScale = logScale
        changeSpeed(playbackPrefs.getInt("speed_step", 20))
        isPlaying = player.isPlaying
        player.addListener(listener)
        syncQueue()
        viewModelScope.launch {
            while (true) {
                if (PlayerHolder.uiActive) {
                    refreshVisualizerRoute()
                    positionMs = player.currentPosition
                    val f = player.audioFormat
                    audioInfo = if (f != null && f.sampleRate > 0) {
                        val ch = when (f.channelCount) {
                            1 -> "Mono"
                            2 -> "Estéreo"
                            else -> "${f.channelCount} canais"
                        }
                        "%.1f kHz  |  %s".format(f.sampleRate / 1000f, ch)
                    } else ""
                    delay(250)
                } else {
                    delay(1000)   // app em segundo plano: quase não acorda a CPU
                }
            }
        }
    }

    internal fun setLyricsFolder(uri: Uri?): Boolean = try {
        lyricsFolder = folderStore.setLyricsFolder(uri)
        true
    } catch (_: SecurityException) {
        false
    } catch (_: IllegalArgumentException) {
        false
    }

    internal fun addMusicFolder(uri: Uri): Boolean = try {
        musicFolders = folderStore.add(musicFolders, uri)
        true
    } catch (_: SecurityException) {
        false
    }

    internal fun removeMusicFolder(uri: Uri) {
        musicFolders = folderStore.remove(musicFolders, uri)
    }

    fun changeSpeed(step: Int, followPitch: Boolean = pitchFollowsSpeed) {
        speedStep = step.coerceIn(10, 40)
        pitchFollowsSpeed = followPitch
        val speed = speedStep / 20f
        player.playbackParameters = PlaybackParameters(speed, if (followPitch) speed else 1f)
        playbackPrefs.edit()
            .putInt("speed_step", speedStep)
            .putBoolean("pitch_follows_speed", followPitch)
            .apply()
    }

    fun load(hasAudioPermission: Boolean, refresh: Boolean = false) {
        val folders = musicFolders.toList()
        val source = hasAudioPermission to folders
        if (!refresh && librarySource == source) return
        if (librarySource != source) tracks = emptyList()
        librarySource = source
        libraryLoad?.cancel()
        libraryLoading = tracks.isEmpty() && (hasAudioPermission || folders.isNotEmpty())
        libraryError = null
        libraryLoad = viewModelScope.launch {
            try {
                val context = getApplication<Application>()
                val cached = if (tracks.isEmpty()) withContext(Dispatchers.IO) {
                    val grants = context.contentResolver.persistedUriPermissions
                    if (folders.all { folder -> grants.any { it.uri == folder && it.isReadPermission } }) {
                        librarySnapshot.read(source)?.let(::sortLibrary)
                    } else null
                } else null
                if (!cached.isNullOrEmpty()) {
                    tracks = cached
                    syncQueue(preferLibrary = true)
                    val resume = pendingResume
                    if (player.mediaItemCount == 0 && playbackSettings.resumeEnabled.value && resume != null) {
                        val cachedIds = cached.map(Track::id).toSet()
                        if (resume.ids.all { it in cachedIds } && restoreQueue(resume, cached)) pendingResume = null
                    }
                    libraryLoading = false
                }

                val scanned = withContext(Dispatchers.IO) {
                    val downloaded = try {
                        MusicRepository.queryDownloads(context)
                    } catch (_: SecurityException) {
                        emptyList()
                    }
                    val studioExports = try {
                        MusicRepository.queryStudioExports(context)
                    } catch (_: SecurityException) {
                        emptyList()
                    }
                    val nickBarFiles = downloaded + studioExports
                    val indexed = if (hasAudioPermission) MusicRepository.query(context) else nickBarFiles
                    val selected = if (folders.isEmpty()) indexed else folderStore.query(folders, indexed)
                    (selected + nickBarFiles).distinctBy(Track::id)
                }
                val found = withContext(Dispatchers.IO) { sortLibrary(scanned) }
                tracks = found
                libraryClock = System.currentTimeMillis()
                history.markLibrary(found, libraryClock)
                if (player.mediaItemCount > 0) {
                    syncQueue(preferLibrary = true)
                    pendingResume = null
                } else if (found.isNotEmpty()) {
                    val resume = pendingResume
                    pendingResume = null
                    if (!playbackSettings.resumeEnabled.value || resume == null || !restoreQueue(resume, found)) {
                        setQueue(visible.ifEmpty { found }, 0, autoplay = false)
                    }
                }
                if (hasAudioPermission || folders.isNotEmpty()) {
                    withContext(Dispatchers.IO) {
                        runCatching { librarySnapshot.write(source, scanned) }
                    }
                }
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                librarySource = null
                if (tracks.isEmpty()) {
                    libraryError = "Não foi possível ler a biblioteca. Confira as permissões das pastas."
                }
            } finally {
                if (currentCoroutineContext().isActive) libraryLoading = false
            }
        }
    }

    private fun sortLibrary(library: List<Track>): List<Track> =
        library.map(::applyTags).sortedWith(compareBy<Track> { fold(it.artist) }
            .thenBy { fold(it.album) }.thenBy { it.trackNumber })

    private fun restoreQueue(snapshot: QueueSnapshot, library: List<Track>): Boolean {
        val byId = library.associateBy(Track::id)
        val restored = snapshot.ids.mapIndexedNotNull { index, id -> byId[id]?.let { index to it } }
        if (restored.isEmpty()) return false
        val target = restored.indexOfFirst { it.first >= snapshot.index }.takeIf { it >= 0 } ?: restored.lastIndex
        val track = restored[target].second
        val position = if (restored[target].first == snapshot.index) {
            snapshot.positionMs.coerceIn(0L, track.durationMs.coerceAtLeast(0L))
        } else 0L
        queue = restored.map { it.second }
        val original = snapshot.originalIds.mapNotNull(byId::get)
        PlayerHolder.originalOrder = original.ifEmpty { queue }
        shuffle = snapshot.shuffle
        PlayerHolder.shuffleOn = shuffle
        currentIndex = target
        positionMs = position
        player.pause()
        playbackSettings.usePlaylistMix(snapshot.playlistId?.takeIf { id -> playlists.any { it.id == id } })
        player.setMediaItems(queue.map { it.toMediaItem() }, target, position)
        player.repeatMode = snapshot.repeat.coerceIn(Player.REPEAT_MODE_OFF, Player.REPEAT_MODE_ALL)
        player.prepare()
        return true
    }

    // ---------- fila ----------

    private fun setQueue(list: List<Track>, start: Int, autoplay: Boolean, playlistId: String? = null) {
        playbackSettings.clearLoop()
        playbackSettings.usePlaylistMix(playlistId?.takeUnless { it == FAVORITES_ID })
        PlayerHolder.originalOrder = list
        val ordered: List<Track>
        val startIdx: Int
        if (shuffle && list.isNotEmpty()) {
            ordered = listOf(list[start]) + list.filterIndexed { i, _ -> i != start }.shuffled()
            startIdx = 0
        } else {
            ordered = list
            startIdx = start
        }
        queue = ordered
        player.setMediaItems(ordered.map { it.toMediaItem() }, startIdx, 0L)
        player.prepare()
        currentIndex = startIdx
        if (autoplay) player.play()
    }

    internal fun playCatalogTrack(item: CatalogTrack, stream: Uri, soundCloud: Boolean) {
        if (current?.isOnline != true) playbackSettings.save()
        val track = Track(
            id = item.id.hashCode().toLong(),
            uri = stream,
            title = item.title,
            artist = item.artist,
            album = item.album,
            durationMs = item.durationMs,
            trackNumber = 0,
            year = 0,
            sizeBytes = 0L,
            fileName = "",
            bitrateKbps = 0,
            audiusId = item.id.takeUnless { soundCloud },
            soundCloudUrn = item.id.takeIf { soundCloud },
            onlineSourceUrl = item.source,
            artworkUri = item.artwork,
        )
        setQueue(listOf(track), 0, autoplay = true)
    }

    /** Toca [track] usando [list] como fila (próxima/anterior seguem essa lista). */
    fun playFrom(list: List<Track>, track: Track, playlistId: String? = null) {
        val idx = list.indexOfFirst { it.id == track.id }
        if (idx < 0) return
        if (list === PlayerHolder.originalOrder && playlistId == null) {
            val qi = queue.indexOfFirst { it.id == track.id }
            if (qi >= 0) {
                player.seekTo(qi, 0)
                currentIndex = qi
                player.play()
                return
            }
        }
        setQueue(list, idx, autoplay = true, playlistId = playlistId)
    }

    fun playQueueIndex(i: Int) {
        if (i !in queue.indices) return
        player.seekTo(i, 0)
        currentIndex = i
        player.play()
    }

    fun playNext(track: Track) {
        if (queue.isEmpty()) {
            setQueue(listOf(track), 0, autoplay = true)
            return
        }
        val at = (currentIndex + 1).coerceIn(0, queue.size)
        queue = queue.toMutableList().apply { add(at, track) }
        val orig = PlayerHolder.originalOrder.toMutableList()
        val ci = orig.indexOfFirst { it.id == current?.id }
        orig.add(if (ci >= 0) ci + 1 else orig.size, track)
        PlayerHolder.originalOrder = orig
        player.addMediaItem(at, track.toMediaItem())
    }

    fun addToQueue(track: Track) = addToQueue(listOf(track))

    internal fun addToQueue(tracks: List<Track>) {
        if (tracks.isEmpty()) return
        if (queue.isEmpty()) {
            setQueue(tracks, 0, autoplay = true)
            return
        }
        queue = queue + tracks
        PlayerHolder.originalOrder = PlayerHolder.originalOrder + tracks
        player.addMediaItems(tracks.map { it.toMediaItem() })
    }

    fun removeFromQueue(index: Int) {
        if (index !in queue.indices) return
        val t = queue[index]
        queue = queue.toMutableList().apply { removeAt(index) }
        val orig = PlayerHolder.originalOrder.toMutableList()
        val oi = orig.indexOfFirst { it.id == t.id }
        if (oi >= 0) orig.removeAt(oi)
        PlayerHolder.originalOrder = orig
        player.removeMediaItem(index)
        currentIndex = if (queue.isEmpty()) -1 else player.currentMediaItemIndex
    }

    /** Põe o item [index] da fila logo depois da música atual. */
    fun moveToNext(index: Int) {
        val cur = currentIndex
        if (index !in queue.indices || cur < 0 || index == cur) return
        val target = if (index < cur) cur else cur + 1
        moveQueueItem(index, target)
    }

    internal fun moveQueueItem(from: Int, to: Int) {
        if (from !in queue.indices || to !in queue.indices || from == to) return
        queue = queue.toMutableList().apply { add(to, removeAt(from)) }
        if (!shuffle) PlayerHolder.originalOrder = queue
        player.moveMediaItem(from, to)
        currentIndex = player.currentMediaItemIndex
        playbackSettings.save(queueChanged = true)
    }

    fun clearUpcoming() {
        val ci = currentIndex
        if (ci < 0 || ci + 1 >= queue.size) return
        val end = queue.size
        queue = queue.take(ci + 1)
        player.removeMediaItems(ci + 1, end)
        val ids = queue.map { it.id }.toSet()
        PlayerHolder.originalOrder = PlayerHolder.originalOrder.filter { it.id in ids }
    }

    // ---------- aleatório e repetir ----------

    fun toggleShuffle() {
        val cur = current
        val turningOn = !shuffle
        shuffle = turningOn
        PlayerHolder.shuffleOn = turningOn
        if (cur == null || queue.isEmpty()) {
            playbackSettings.save()
            return
        }

        val newOrder: List<Track> = if (turningOn) {
            listOf(cur) + queue.filterIndexed { i, _ -> i != currentIndex }.shuffled()
        } else {
            val ids = queue.map { it.id }.toSet()
            val orig = PlayerHolder.originalOrder
            orig.filter { it.id in ids } + queue.filter { q -> orig.none { it.id == q.id } }
        }
        reorderAround(cur, newOrder)
        playbackSettings.save(queueChanged = true)
    }

    /** Troca a ordem da fila sem interromper a música atual. */
    private fun reorderAround(cur: Track, newOrder: List<Track>) {
        val ci = newOrder.indexOfFirst { it.id == cur.id }
        if (ci < 0) return
        val at = player.currentMediaItemIndex
        if (at + 1 < player.mediaItemCount) player.removeMediaItems(at + 1, player.mediaItemCount)
        if (at > 0) player.removeMediaItems(0, at)
        // agora só a música atual está na lista: reconstrói em volta dela
        player.addMediaItems(0, newOrder.subList(0, ci).map { it.toMediaItem() })
        player.addMediaItems(newOrder.subList(ci + 1, newOrder.size).map { it.toMediaItem() })
        queue = newOrder
        currentIndex = ci
    }

    fun cycleRepeat() {
        player.repeatMode = when (player.repeatMode) {
            Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ALL
            Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE
            else -> Player.REPEAT_MODE_OFF
        }
    }

    // ---------- playlists ----------

    private fun savePlaylists(newList: List<Playlist>) {
        playlists = newList
        playlistStore.save(newList)
    }

    internal fun savePlaylist(
        id: String?,
        name: String,
        description: String,
        cover: String?,
        smartRules: SmartRules?,
        initialTracks: List<Long> = emptyList(),
    ) {
        if (id == null) {
            val playlist = Playlist(java.util.UUID.randomUUID().toString(), name.trim(), initialTracks.distinct(),
                description.trim(), cover, smartRules)
            savePlaylists(playlists + playlist)
            return
        }
        if (playlists.none { it.id == id }) {
            PlaylistArtwork.delete(getApplication(), cover)
            return
        }
        savePlaylists(playlists.map {
            if (it.id == id) it.copy(
                name = if (id == FAVORITES_ID) it.name else name.trim(),
                description = description.trim(),
                cover = cover,
                smartRules = smartRules,
            ) else it
        })
    }

    fun deletePlaylist(id: String) {
        if (id != FAVORITES_ID) savePlaylists(playlists.filter { it.id != id })
    }

    fun isFavorite(track: Track): Boolean =
        playlists.firstOrNull { it.id == FAVORITES_ID }?.trackIds?.contains(track.id) == true

    fun toggleFavorite(track: Track) {
        val favorites = playlists.firstOrNull { it.id == FAVORITES_ID }
        when {
            favorites == null -> savePlaylists(listOf(Playlist(FAVORITES_ID, "Favoritos", listOf(track.id))) + playlists)
            track.id in favorites.trackIds -> removeFromPlaylist(FAVORITES_ID, track)
            else -> addToPlaylist(FAVORITES_ID, track)
        }
    }

    internal fun mergePlaylists(imported: List<Playlist>) {
        val merged = playlists.associateBy { it.id }.toMutableMap()
        for (playlist in imported) {
            val current = merged[playlist.id]
            merged[playlist.id] = current?.copy(trackIds = (current.trackIds + playlist.trackIds).distinct()) ?: playlist
        }
        savePlaylists(merged.values.sortedBy { it.id != FAVORITES_ID })
    }

    internal fun refreshImportedTags() {
        tracks = tracks.map(::applyTags).sortedWith(compareBy<Track> { fold(it.artist) }
            .thenBy { fold(it.album) }.thenBy { it.trackNumber })
        queue = queue.map(::applyTags)
        PlayerHolder.originalOrder = PlayerHolder.originalOrder.map(::applyTags)
        for (index in queue.indices) {
            val track = queue[index]
            if (index >= player.mediaItemCount) break
            val item = player.getMediaItemAt(index)
            val metadata = item.mediaMetadata
            if (metadata.title != track.title || metadata.artist != track.artist || metadata.albumTitle != track.album) {
                player.replaceMediaItem(index, item.buildUpon().setMediaMetadata(
                    metadata.buildUpon().setTitle(track.title).setArtist(track.artist).setAlbumTitle(track.album).build(),
                ).build())
            }
        }
    }

    fun addToPlaylist(id: String, track: Track) = addToPlaylist(id, listOf(track))

    fun addToPlaylist(id: String, tracks: List<Track>) = savePlaylists(
        playlists.map { p ->
            if (p.id == id && p.smartRules == null)
                p.copy(trackIds = (p.trackIds + tracks.map(Track::id)).distinct()) else p
        }
    )

    fun removeFromPlaylist(id: String, track: Track) = savePlaylists(
        playlists.map { p ->
            if (p.id == id) p.copy(trackIds = p.trackIds.filter { it != track.id }) else p
        }
    )

    fun playlistTracks(p: Playlist): List<Track> {
        if (p.smartRules != null) return smartTracks[p.id].orEmpty()
        val byId = tracks.associateBy { it.id }
        return p.trackIds.mapNotNull { byId[it] }
    }

    // ---------- visualizador ----------

    fun changeDedicatedVisualizerArtwork(value: Boolean) {
        dedicatedVisualizerArtwork = value
        playbackPrefs.edit().putBoolean("dedicated_visualizer_artwork", value).apply()
    }

    fun changeVisualizerEnabled(enabled: Boolean) {
        visualizerEnabled = enabled
        playbackPrefs.edit().putBoolean("visualizer_enabled", enabled).apply()
        applyVisualizerMode()
    }

    fun changeVisualizer(v: Viz) {
        visualizer = v
        playbackPrefs.edit().putString("visualizer_mode", v.name).apply()
        applyVisualizerMode()
    }

    private fun applyVisualizerMode() {
        spectrum.wantBars = visualizerEnabled && visualizer == Viz.BARS
        spectrum.wantSpectrogram = visualizerEnabled && visualizer == Viz.SPECTROGRAM
    }

    fun changeLogScale(value: Boolean) {
        logScale = value
        spectrum.logScale = value
        playbackPrefs.edit().putBoolean("visualizer_log_scale", value).apply()
    }
    fun toggleLogScale() = changeLogScale(!logScale)

    /**
     * O atraso do visualizador é automático:
     * saída normal do aparelho = 300 ms
     * saída Bluetooth (A2DP/SCO/LE) = 700 ms
     *
     * É verificado enquanto a tela está ativa, então conectar/desconectar
     * um fone Bluetooth muda o atraso sem precisar abrir as configurações.
     */
    private fun refreshVisualizerRoute() {
        PlayerHolder.equalizer.refreshOutput()
        val bt = PlayerHolder.equalizer.output.value == OutputProfile.BLUETOOTH
        val delay = if (bt) 700 else 300
        bluetoothOutput = bt
        if (vizDelayMs != delay) {
            vizDelayMs = delay
            spectrum.delayMs = delay
        }
    }

    // ---------- controles ----------

    internal fun pauseForStudio() { player.pause() }

    fun togglePlay() {
        if (player.mediaItemCount == 0) return
        when {
            player.playbackState == Player.STATE_ENDED -> {
                player.seekToDefaultPosition()
                player.play()
            }
            player.isPlaying || buffering -> player.pause()
            else -> {
                if (player.playbackState == Player.STATE_IDLE) player.prepare()
                player.play()
            }
        }
    }
    fun next() { if (player.hasNextMediaItem()) player.seekToNextMediaItem() }
    fun previous() {
        if (player.currentPosition > 3000 || !player.hasPreviousMediaItem()) player.seekTo(0)
        else player.seekToPreviousMediaItem()
    }
    fun seekTo(ms: Long) { player.seekTo(ms); positionMs = ms }

    override fun onCleared() {
        // NÃO libera o player: ele continua tocando pelo serviço
        player.removeListener(listener)
        MediaController.releaseFuture(controllerFuture)
    }
}
