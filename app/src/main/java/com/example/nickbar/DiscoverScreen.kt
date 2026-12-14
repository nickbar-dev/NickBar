package com.example.nickbar

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.common.util.UnstableApi
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.Normalizer
import java.util.Locale

internal class CatalogSearchState {
    var term by mutableStateOf("")
    var nextOffset by mutableStateOf<Int?>(null)
    var nextCursor by mutableStateOf<String?>(null)
    var searchJob: Job? = null
    var searching by mutableStateOf(false)
    var results by mutableStateOf(emptyList<CatalogTrack>())
    var notice by mutableStateOf<Int?>(null)
}

// Search results and active downloads outlive the tab's enter/exit animation.
internal class DiscoverSession(val scope: CoroutineScope) {
    val audiusSearch = CatalogSearchState()
    val soundCloudSearches = SoundCloudSearchType.entries.associateWith { CatalogSearchState() }
    val availableTypes = mutableStateOf(listOf(SoundCloudSearchType.TRACKS))
    val downloads = mutableStateOf(emptyList<Track>())
    val notice = mutableStateOf<Int?>(null)
    val openingId = mutableStateOf<String?>(null)
    val playJob = mutableStateOf<Job?>(null)
    val downloadJob = mutableStateOf<Job?>(null)
    val downloading = mutableStateOf<CatalogTrack?>(null)
    val progress = mutableStateOf<Int?>(null)

    fun cancelOpening() {
        playJob.value?.cancel()
    }
}

@OptIn(ExperimentalLayoutApi::class)
@UnstableApi
@Composable
internal fun DiscoverScreen(
    active: Boolean,
    vm: PlayerViewModel,
    session: DiscoverSession,
    onLibraryChanged: () -> Unit,
    onOpenPlayer: () -> Unit,
) {
    val context = LocalContext.current
    val focus = LocalFocusManager.current
    val scope = session.scope
    val audiusScroll = rememberLazyListState()
    val soundCloudScroll = rememberLazyListState()
    val downloadsScroll = rememberLazyListState()
    var audiusQuery by rememberSaveable { mutableStateOf("") }
    var soundCloudQuery by rememberSaveable { mutableStateOf("") }
    var soundCloudSelected by rememberSaveable { mutableStateOf(false) }
    val soundCloud = SoundCloudCatalog.enabled && soundCloudSelected
    var showDownloads by rememberSaveable { mutableStateOf(false) }
    var downloadableOnly by rememberSaveable { mutableStateOf(false) }
    var filtersOpen by remember { mutableStateOf(false) }
    val audiusSearch = session.audiusSearch
    var chosenType by rememberSaveable { mutableStateOf(SoundCloudSearchType.TRACKS) }
    var availableTypes by session.availableTypes
    val soundCloudType = chosenType.takeIf { it in availableTypes } ?: SoundCloudSearchType.TRACKS
    var soundCloudTitleOnly by rememberSaveable { mutableStateOf(false) }
    val soundCloudSearches = session.soundCloudSearches
    val catalog = if (soundCloud) soundCloudSearches.getValue(soundCloudType) else audiusSearch
    val resultsScroll = if (soundCloud) soundCloudScroll else audiusScroll
    val query = if (soundCloud) soundCloudQuery else audiusQuery
    val provider = if (soundCloud) "SoundCloud" else "Audius"
    var downloads by session.downloads
    var notice by session.notice
    var openingId by session.openingId
    var playJob by session.playJob
    var downloadJob by session.downloadJob
    var downloading by session.downloading
    var progress by session.progress

    suspend fun refreshDownloads() {
        downloads = withContext(Dispatchers.IO) { MusicRepository.queryDownloads(context) }
    }

    LaunchedEffect(active, showDownloads) {
        if (active) {
            try {
                refreshDownloads()
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                notice = R.string.nb_discover_files_error
            }
        } else {
            filtersOpen = false
            playJob?.cancel()
        }
    }

    LaunchedEffect(active, soundCloud, showDownloads) {
        if (active && soundCloud && !showDownloads) {
            availableTypes = SoundCloudCatalog.searchTypes()
        }
    }

    fun search(more: Boolean = false, type: SoundCloudSearchType = soundCloudType) {
        val target = if (soundCloud) soundCloudSearches.getValue(type) else audiusSearch
        val term = if (more) target.term else query.trim()
        val offset = if (!soundCloud && more) target.nextOffset ?: return else 0
        val cursor = if (soundCloud && more) target.nextCursor ?: return else null
        if (!active || term.isBlank() || (target.searching && (more || term == target.term))) return
        focus.clearFocus()
        notice = null
        target.notice = null
        if (!more) {
            target.searchJob?.cancel()
            target.results = emptyList()
            target.term = term
            target.nextOffset = null
            target.nextCursor = null
            resultsScroll.requestScrollToItem(0)
        }
        target.searching = true
        target.searchJob = scope.launch {
            try {
                val previous = target.results
                if (soundCloud) {
                    val page = SoundCloudCatalog.search(term, type, cursor)
                    target.results = (previous + page.items).distinctBy(CatalogTrack::id)
                    target.nextCursor = page.nextCursor
                } else {
                    val page = AudiusCatalog.search(term, offset)
                    target.results = (previous + page.tracks).distinctBy(CatalogTrack::id)
                    target.nextOffset = page.nextOffset?.takeIf { offset == 0 || target.results.size > previous.size }
                }
            } catch (error: CancellationException) {
                throw error
            } catch (_: UnsupportedSoundCloudSearch) {
                availableTypes = listOf(SoundCloudSearchType.TRACKS)
                chosenType = SoundCloudSearchType.TRACKS
            } catch (_: Exception) {
                target.notice = if (soundCloud) R.string.nb_discover_soundcloud_error else R.string.nb_discover_search_error
            } finally {
                if (isActive) target.searching = false
            }
        }
    }

    fun play(item: CatalogTrack) {
        if (!active || openingId != null) return
        if ((vm.current?.soundCloudUrn ?: vm.current?.audiusId) == item.id && !vm.onlinePlaybackError) {
            onOpenPlayer()
            return
        }
        notice = null
        openingId = item.id
        playJob = scope.launch {
            try {
                val stream = if (soundCloud) SoundCloudCatalog.streamUrl(item.id) else AudiusCatalog.streamUrl(item.id)
                vm.playCatalogTrack(item, stream, soundCloud)
                onOpenPlayer()
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                notice = R.string.nb_discover_play_error
            } finally {
                openingId = null
            }
        }
    }

    fun download(item: CatalogTrack) {
        if (!active || downloading != null) return
        downloading = item
        progress = null
        notice = null
        downloadJob = scope.launch {
            try {
                AudiusCatalog.download(context, item) { percentage ->
                    withContext(Dispatchers.Main) { progress = percentage }
                }
                onLibraryChanged()
                refreshDownloads()
                notice = R.string.nb_discover_saved
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                notice = R.string.nb_discover_download_error
            } finally {
                downloading = null
                progress = null
            }
        }
    }

    fun selectCatalog(useSoundCloud: Boolean) {
        if (useSoundCloud != soundCloud || showDownloads) {
            playJob?.cancel()
            filtersOpen = false
            notice = null
        }
        soundCloudSelected = useSoundCloud
        showDownloads = false
    }

    val soundCloudLinks = soundCloud && soundCloudType != SoundCloudSearchType.TRACKS
    val titleFilter = soundCloud && !soundCloudLinks && soundCloudTitleOnly
    val shown = when {
        titleFilter -> {
            val words = soundCloudSearchText(catalog.term).split(' ').filter(String::isNotBlank)
            catalog.results.filter { item ->
                val title = soundCloudSearchText(item.title)
                words.all { word -> word in title }
            }
        }
        !soundCloud && downloadableOnly -> catalog.results.filter(CatalogTrack::canDownload)
        else -> catalog.results
    }
    Column(Modifier.fillMaxSize()) {
        AnimatedNickBarTitle(
            modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
            title = if (showDownloads) ui(R.string.nb_discover_downloaded) else provider,
        )
        FlowRow(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(9.dp, Alignment.CenterHorizontally),
        ) {
            DiscoverChip(if (SoundCloudCatalog.enabled) "Audius" else ui(R.string.nb_discover_online),
                !showDownloads && !soundCloud) { selectCatalog(false) }
            if (SoundCloudCatalog.enabled) {
                DiscoverChip("SoundCloud", !showDownloads && soundCloud) { selectCatalog(true) }
            }
            DiscoverChip(ui(R.string.nb_discover_downloaded), showDownloads) { showDownloads = true }
        }
        if (!showDownloads) {
            val searchLabel = ui(R.string.nb_buscar)
            val filterLabel = ui(R.string.nb_discover_filters)
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                OutlinedTextField(
                    value = query,
                    onValueChange = { value ->
                        if (soundCloud) soundCloudQuery = value.take(120) else audiusQuery = value.take(120)
                    },
                    label = { Text(ui(R.string.nb_discover_search_provider, provider), maxLines = 1) },
                    placeholder = { Text(ui(R.string.nb_discover_query)) },
                    modifier = Modifier.weight(1f),
                    singleLine = true,
                    shape = RoundedCornerShape(16.dp),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { search() }),
                    trailingIcon = {
                        IconBtn(Ico.SEARCH, { search() },
                            tint = if (query.isNotBlank() && !catalog.searching) Accent else TextDim,
                            modifier = Modifier.semantics { contentDescription = searchLabel })
                    },
                )
                if (!soundCloud) Box {
                    IconBtn(Ico.FILTER, { filtersOpen = true },
                        tint = if (downloadableOnly) Accent else TextDim,
                        modifier = Modifier.semantics { contentDescription = filterLabel })
                    DropdownMenu(expanded = filtersOpen, onDismissRequest = { filtersOpen = false }) {
                        DropdownMenuItem(
                            text = { Text(ui(R.string.nb_discover_download_filter)) },
                            leadingIcon = { Checkbox(checked = downloadableOnly, onCheckedChange = null) },
                            onClick = {
                                downloadableOnly = !downloadableOnly
                                filtersOpen = false
                            },
                        )
                    }
                }
            }
            if (soundCloud) {
                FlowRow(
                    Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                ) {
                    availableTypes.takeIf { it.size > 1 }.orEmpty().forEach { type ->
                        DiscoverChip(ui(type.label), soundCloudType == type) {
                            if (soundCloudType != type) {
                                chosenType = type
                                resultsScroll.requestScrollToItem(0)
                                val selected = soundCloudSearches.getValue(type)
                                if (selected.term != query.trim() || selected.notice != null) search(type = type)
                            }
                        }
                    }
                    if (!soundCloudLinks) {
                        DiscoverChip(ui(R.string.nb_discover_soundcloud_title), soundCloudTitleOnly) {
                            soundCloudTitleOnly = !soundCloudTitleOnly
                            resultsScroll.requestScrollToItem(0)
                        }
                    }
                }
            }
        }

        val listState = if (showDownloads) downloadsScroll else resultsScroll
        Row(Modifier.weight(1f).fillMaxWidth()) {
            LazyColumn(
                modifier = Modifier.weight(1f).fillMaxSize(),
                state = listState,
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                downloading?.let { track ->
                    item(key = "download-progress") {
                        DiscoverCard {
                            Text(ui(R.string.nb_discover_downloading, track.title), color = TextMain)
                            val percent = progress
                            if (percent == null) LinearProgressIndicator(Modifier.fillMaxWidth(), color = Accent)
                            else LinearProgressIndicator(progress = { percent / 100f }, modifier = Modifier.fillMaxWidth(), color = Accent)
                            TextButton(onClick = { downloadJob?.cancel() }) {
                                Text(ui(R.string.nb_cancelar), color = Accent)
                            }
                        }
                    }
                }
                notice?.let { id ->
                    item(key = "notice") { Text(ui(id), color = TextDim, fontSize = 13.sp) }
                }

                if (showDownloads) {
                    item(key = "download-folder") {
                        Text(ui(R.string.nb_discover_folder, AUDIUS_DOWNLOAD_FOLDER.trimEnd('/')), color = TextDim, fontSize = 13.sp)
                    }
                    if (downloads.isEmpty()) {
                        item(key = "downloads-empty") { Text(ui(R.string.nb_discover_downloads_empty), color = TextDim) }
                    }
                    items(downloads, key = { "local-${it.id}" }) { track ->
                        DiscoverCard {
                            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                                Cover(track, 56.dp)
                                Column(Modifier.weight(1f)) {
                                    DiscoverTrackTitle(track.title, track.artist)
                                }
                            }
                            DiscoverListenButton(onClick = {
                                vm.playFrom(downloads, track)
                                onOpenPlayer()
                            })
                        }
                    }
                } else {
                    catalog.notice?.let { id ->
                        item(key = "catalog-notice") { Text(ui(id), color = TextDim, fontSize = 13.sp) }
                    }
                    if (catalog.term.isNotEmpty() && shown.isEmpty() && !catalog.searching &&
                        catalog.notice == null && (!titleFilter || catalog.nextCursor == null)) {
                        item(key = "search-empty") {
                            val message = if (!soundCloud && downloadableOnly && catalog.results.isNotEmpty())
                                R.string.nb_discover_no_download_results else R.string.nb_discover_no_results
                            Text(ui(message), color = TextDim)
                        }
                    }
                    items(shown, key = CatalogTrack::id) { item ->
                        val saved = if (soundCloud) null else downloads.firstOrNull {
                            it.fileName.substringBeforeLast('.').endsWith(" [${item.id}]")
                        }
                        CatalogTrackCard(
                            track = item,
                            soundCloud = soundCloud,
                            sourceOnly = soundCloudLinks,
                            opening = item.id == openingId,
                            playAvailable = openingId == null,
                            saved = saved != null,
                            downloadAvailable = downloading == null,
                            onPlay = {
                                if (saved == null) play(item)
                                else {
                                    vm.playFrom(downloads, saved)
                                    onOpenPlayer()
                                }
                            },
                            onDownload = { download(item) },
                            onSource = {
                                try {
                                    context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(item.source)))
                                } catch (_: ActivityNotFoundException) {
                                    notice = R.string.nb_nenhum_navegador_disponivel
                                }
                            },
                        )
                    }
                    if (catalog.searching) {
                        item(key = "search-loading") {
                            Box(Modifier.fillMaxWidth().padding(12.dp), contentAlignment = Alignment.Center) {
                                CircularProgressIndicator(color = Accent)
                            }
                        }
                    } else if (catalog.nextOffset != null || catalog.nextCursor != null) {
                        item(key = "search-more") {
                            TextButton(onClick = { search(more = true) }) {
                                Text(ui(R.string.nb_discover_load_more), color = Accent)
                            }
                        }
                    }
                }
            }
            val count = listState.layoutInfo.totalItemsCount
            if (soundCloud && !showDownloads && shown.isNotEmpty() && count > 1 &&
                (listState.canScrollForward || listState.canScrollBackward)
            ) {
                TrackScrollbar(listState, count)
            }
        }
    }
}

private val soundCloudMarks = Regex("\\p{M}+")
private val soundCloudWordSeparators = Regex("[^\\p{L}\\p{N}]+")

private fun soundCloudSearchText(value: String): String =
    Normalizer.normalize(value, Normalizer.Form.NFKD).lowercase(Locale.ROOT)
        .replace(soundCloudMarks, "").replace(soundCloudWordSeparators, " ").trim()

@Composable
private fun DiscoverChip(label: String, selected: Boolean, onClick: () -> Unit) {
    FilterChip(
        selected = selected,
        onClick = onClick,
        label = { Text(label) },
        colors = FilterChipDefaults.filterChipColors(
            containerColor = Panel, labelColor = TextDim,
            selectedContainerColor = PanelHi, selectedLabelColor = Accent,
        ),
    )
}

@Composable
private fun DiscoverCard(content: @Composable () -> Unit) {
    Surface(
        modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp),
        color = Panel, border = BorderStroke(1.dp, PanelHi),
    ) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
            content()
        }
    }
}

@Composable
private fun DiscoverTrackTitle(title: String, artist: String) {
    Text(title, color = TextMain, fontSize = 16.sp, fontWeight = FontWeight.SemiBold,
        maxLines = 2, overflow = TextOverflow.Ellipsis)
    if (artist.isNotBlank()) {
        Text(artist, color = TextDim, fontSize = 13.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CatalogTrackCard(
    track: CatalogTrack,
    soundCloud: Boolean,
    sourceOnly: Boolean,
    opening: Boolean,
    playAvailable: Boolean,
    saved: Boolean,
    downloadAvailable: Boolean,
    onPlay: () -> Unit,
    onDownload: () -> Unit,
    onSource: () -> Unit,
) {
    DiscoverCard {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Cover(null, 64.dp, artwork = track.artwork)
            Column(Modifier.weight(1f)) {
                DiscoverTrackTitle(track.title, track.artist)
                val details = listOfNotNull(
                    track.album.takeIf(String::isNotBlank),
                    track.durationMs.takeIf { it > 0 }?.let(::fmtTime),
                ).joinToString(" · ")
                if (details.isNotBlank()) {
                    Text(details, color = TextDim, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            if (track.canStream || saved) DiscoverListenButton(onPlay, playAvailable, opening)
            if (track.canDownload && !saved) {
                DiscoverOutlineButton(onDownload, enabled = downloadAvailable) { Text(ui(R.string.nb_discover_download)) }
            }
            DiscoverOutlineButton(onSource) {
                if (soundCloud) SoundCloudLogo(Modifier.padding(end = 6.dp), decorative = true)
                Text(ui(R.string.nb_discover_open_provider, if (soundCloud) "SoundCloud" else "Audius"))
            }
        }
        if (!sourceOnly && !track.canStream && !saved) Text(ui(R.string.nb_discover_stream_unavailable), color = TextDim, fontSize = 12.sp)
        if (saved) Text(ui(R.string.nb_discover_already_saved), color = TextDim, fontSize = 12.sp)
    }
}

@Composable
private fun DiscoverListenButton(onClick: () -> Unit, enabled: Boolean = true, opening: Boolean = false) {
    Button(
        onClick = onClick,
        enabled = enabled,
        modifier = Modifier.heightIn(min = 48.dp),
        colors = ButtonDefaults.buttonColors(containerColor = Accent, contentColor = Color(0xFF241536)),
    ) {
        Text(ui(if (opening) R.string.nb_discover_buffering else R.string.nb_discover_listen))
    }
}

@Composable
private fun DiscoverOutlineButton(
    onClick: () -> Unit,
    enabled: Boolean = true,
    content: @Composable () -> Unit,
) {
    OutlinedButton(
        onClick = onClick,
        enabled = enabled,
        modifier = Modifier.heightIn(min = 48.dp),
        border = BorderStroke(1.dp, if (enabled) Accent.copy(alpha = .65f) else PanelHi),
        colors = ButtonDefaults.outlinedButtonColors(contentColor = TextMain, disabledContentColor = TextDim),
    ) {
        content()
    }
}

@Composable
internal fun SoundCloudLink(onClick: () -> Unit, modifier: Modifier = Modifier) {
    TextButton(onClick = onClick, modifier = modifier) { SoundCloudLogo() }
}

@Composable
private fun SoundCloudLogo(modifier: Modifier = Modifier, decorative: Boolean = false) {
    Image(
        painterResource(R.drawable.soundcloud_logo),
        contentDescription = if (decorative) null else "SoundCloud",
        modifier = modifier.background(Color.Black, RoundedCornerShape(4.dp))
            .padding(horizontal = 5.dp, vertical = 4.dp).size(width = 64.dp, height = 8.dp),
    )
}
