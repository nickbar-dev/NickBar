package com.example.nickbar

import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.ExperimentalFoundationApi
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.withFrameNanos
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.animation.Crossfade
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.selected as semanticsSelected
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import kotlin.math.roundToInt

fun fmtTime(ms: Long): String {
    val s = ms / 1000
    return "%d:%02d".format(s / 60, s % 60)
}

private val OnAccent: Color get() = OnAccentColor

/** Um destino aberto a partir de uma aba: artista, álbum, gênero ou playlist. */
class Detail(
    val title: String,
    val subtitle: String,
    val tracks: List<Track>,
    val playlistId: String? = null,
    val mostPlayed: Boolean = false,
)

@Composable
fun Hint(text: String) {
    Text(text, color = TextDim, modifier = Modifier.padding(16.dp))
}

// ---------------------------------------------------------------- visualizador

@UnstableApi
@Composable
fun Visualizer(vm: PlayerViewModel, modifier: Modifier = Modifier) {
    val shape = RoundedCornerShape(20.dp)
    when (vm.visualizer) {
        Viz.BARS -> SpectrumBars(
            vm.spectrum,
            modifier.background(
                Brush.verticalGradient(listOf(PanelHi.copy(alpha = 0.30f), Color.Transparent)),
                shape,
            ),
        )
        Viz.SPECTROGRAM -> Spectrogram(
            vm.spectrum, modifier.clip(shape).background(Bg), onClick = vm::toggleLogScale,
        )
    }
}

// ---------------------------------------------------------------- listas de músicas

/** One clock per visible library list; lazy rows do not restart an animation when scrolled. */
@Composable
internal fun rememberLibraryEntrance(ready: Boolean = true): State<Float> {
    val clock = remember { Animatable(0f) }
    LaunchedEffect(ready) {
        clock.snapTo(0f)
        if (ready) clock.animateTo(1f, tween(560, easing = LinearEasing))
    }
    return clock.asState()
}

internal fun Modifier.libraryEntrance(progress: State<Float>, index: Int): Modifier = graphicsLayer {
    val delay = index.coerceIn(0, 8) * .065f
    val t = ((progress.value - delay) / (1f - delay)).coerceIn(0f, 1f)
    val remaining = 1f - t
    alpha = 1f - remaining * remaining * remaining
    translationY = 14.dp.toPx() * (1f - alpha)
}

@Composable
internal fun TrackSelectionIndicator(checked: Boolean) {
    Box(Modifier.size(28.dp).semantics { semanticsSelected = checked }
        .clip(CircleShape)
        .background(if (checked) Accent else Color.Transparent)
        .border(1.5.dp, if (checked) Accent else TextDim, CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        if (checked) PlayerIcon(Ico.CHECK, OnAccentColor, Modifier.size(17.dp))
    }
    Spacer(Modifier.width(12.dp))
}

private fun shareSelectedTracks(context: Context, tracks: List<Track>) {
    val uris = ArrayList(tracks.map { it.uri }.distinct())
    if (uris.isEmpty() || tracks.any { it.isOnline || it.uri.scheme != "content" }) {
        Toast.makeText(context, ui(R.string.nb_selection_share_unavailable), Toast.LENGTH_SHORT).show()
        return
    }
    try {
        val send = Intent(if (uris.size == 1) Intent.ACTION_SEND else Intent.ACTION_SEND_MULTIPLE).apply {
            type = "audio/*"
            if (uris.size == 1) putExtra(Intent.EXTRA_STREAM, uris.first())
            else putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
            clipData = ClipData.newUri(context.contentResolver, "NickBar", uris.first()).apply {
                uris.drop(1).forEach { addItem(ClipData.Item(it)) }
            }
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(send, ui(R.string.nb_selection_share)))
    } catch (_: RuntimeException) {
        Toast.makeText(context, ui(R.string.nb_selection_share_unavailable), Toast.LENGTH_SHORT).show()
    }
}

@Composable
private fun SelectionActionBar(
    count: Int, allSelected: Boolean, onCancel: () -> Unit, onSelectAll: () -> Unit,
    onShare: () -> Unit, onAdd: () -> Unit, onDelete: () -> Unit,
) {
    BoxWithConstraints(Modifier.fillMaxWidth().background(Panel).padding(horizontal = 12.dp, vertical = 8.dp)) {
        val actions = listOf(
            Triple(ui(R.string.nb_cancelar), onCancel, true),
            Triple(ui(if (allSelected) R.string.nb_selection_clear_all else R.string.nb_selection_select_all), onSelectAll, true),
            Triple(ui(R.string.nb_selection_add), onAdd, count > 0),
            Triple(ui(R.string.nb_selection_share), onShare, count > 0),
            Triple(ui(R.string.nb_excluir), onDelete, count > 0),
        )
        val rows = if (maxWidth >= 580.dp) listOf(actions) else listOf(actions.take(2), actions.drop(2))
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(ui(R.string.nb_queue_selected, count), color = TextDim, fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold, modifier = Modifier.align(Alignment.CenterHorizontally))
            rows.forEach { row ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    row.forEach { (label, action, enabled) ->
                        NbOutlinedButton(onClick = action, modifier = Modifier.weight(1f),
                            enabled = enabled,
                            contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 4.dp, vertical = 6.dp)) {
                            Text(label, fontSize = 12.sp, textAlign = TextAlign.Center)
                        }
                    }
                }
            }
        }
    }
}

@UnstableApi
@Composable
@OptIn(ExperimentalFoundationApi::class)
fun TrackRow(
    track: Track,
    active: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    onLongClick: (() -> Unit)? = null,
    selected: Boolean? = null,
    extraInfo: String? = null,
    menu: @Composable (() -> Unit) -> Unit,
) {
    val rowBackground by animateColorAsState(if (active) PanelHi else Color.Transparent, tween(220), label = "trackBackground")
    Row(
        modifier
            .fillMaxWidth()
            .padding(horizontal = 4.dp)
            .clip(NickDesign.control)
            .background(rowBackground)
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .padding(start = 12.dp, top = 6.dp, bottom = 6.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (selected != null) TrackSelectionIndicator(selected)
        Cover(track, 52.dp)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(
                track.title,
                color = if (active) Accent else TextMain,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            Text(
                listOfNotNull(extraInfo, fmtTime(track.durationMs), track.artist.takeIf(String::isNotBlank))
                    .joinToString("  ·  "),
                color = if (active) Accent else TextDim,
                fontSize = 13.sp,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
        if (active) PlayerIcon(Ico.NOTE, Accent, Modifier.size(20.dp))
        if (selected == null) TrackMenuButton(menu = menu)
    }
}

@Composable
private fun TrackMenuButton(menu: @Composable (() -> Unit) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        IconBtn(
            Ico.MORE, { open = true },
            modifier = Modifier.semantics { contentDescription = ui(R.string.nb_opcoes_da_musica) },
            tint = TextDim, iconSize = 22.dp, boxSize = 40.dp,
        )
        NickBarMenu(expanded = open, onDismissRequest = { open = false }) {
            menu { open = false }
        }
    }
}

@UnstableApi
@Composable
internal fun TrackActions(
    vm: PlayerViewModel,
    track: Track,
    onAddToPlaylist: (Track) -> Unit,
    dismiss: () -> Unit,
) {
    if (track.isOnline) return
    DropdownMenuItem(text = { Text(ui(R.string.nb_excluir_do_dispositivo)) }, onClick = { dismiss(); vm.deleteTargets = listOf(track) })
    DropdownMenuItem(
        text = { Text(ui(R.string.nb_tocar_a_seguir)) },
        onClick = { dismiss(); vm.playNext(track) },
    )
    DropdownMenuItem(
        text = { Text(ui(R.string.nb_adicionar_a_fila)) },
        onClick = { dismiss(); vm.addToQueue(track) },
    )
    DropdownMenuItem(
        text = { Text(ui(R.string.nb_adicionar_a_playlist)) },
        onClick = { dismiss(); onAddToPlaylist(track) },
    )
    DropdownMenuItem(
        text = { Text(ui(R.string.nb_editar_etiquetas)) },
        onClick = { dismiss(); vm.tagTarget = track },
    )
}

@UnstableApi
@Composable
fun TrackListView(
    vm: PlayerViewModel,
    list: List<Track>,
    modifier: Modifier = Modifier,
    onAddToPlaylist: (Track) -> Unit,
    playlistId: String? = null,
    showScrollbar: Boolean = false,
    onEditTransition: ((Track, Track) -> Unit)? = null,
) {
    val playingId = vm.current?.id
    val mixRevision = vm.playbackSettings.mixRevision.intValue
    val transitions = remember(playlistId, list, mixRevision, onEditTransition != null) {
        if (playlistId != null && onEditTransition != null) {
            list.zipWithNext().mapNotNull { (from, to) ->
                vm.playbackSettings.savedPlaylistMix(playlistId, from.id, to.id)?.let { from.id to it }
            }.toMap()
        } else emptyMap()
    }
    val listState = rememberLazyListState()
    val context = LocalContext.current
    val focusManager = LocalFocusManager.current
    val entrance = rememberLibraryEntrance(list.isNotEmpty())
    var selecting by remember(playlistId) { mutableStateOf(false) }
    var selected by remember(playlistId) { mutableStateOf(emptySet<Long>()) }
    var batchAdd by remember(playlistId) { mutableStateOf<List<Track>>(emptyList()) }
    val visibleIds = remember(list) { list.mapTo(mutableSetOf()) { it.id } }
    val selectedTracks = remember(list, selected) { list.filter { it.id in selected } }
    LaunchedEffect(visibleIds) { selected = selected.intersect(visibleIds) }
    if (batchAdd.isNotEmpty()) {
        AddTracksToPlaylistDialog(vm, batchAdd, onDismiss = { batchAdd = emptyList() })
    }
    fun toggle(id: Long) {
        if (!selecting) {
            focusManager.clearFocus()
            selecting = true
        }
        selected = if (id in selected) selected - id else selected + id
    }
    fun cancelSelection() { selecting = false; selected = emptySet() }
    androidx.activity.compose.BackHandler(selecting) { cancelSelection() }
    Column(modifier) {
        if (vm.shuffle && transitions.values.any { it.overlapMs > 0L }) {
            Text(ui(R.string.nb_mix_shuffle_note), color = TextDim, fontSize = 12.sp,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp))
        }
        Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
            LazyColumn(Modifier.weight(1f).fillMaxSize(), state = listState) {
                itemsIndexed(list, key = { _, track -> track.id }) { index, t ->
                    Column(Modifier.animateItem().libraryEntrance(entrance, index)) {
                        TrackRow(
                            track = t,
                            active = t.id == playingId,
                            onClick = { if (!selecting) vm.playFrom(list, t, playlistId) else toggle(t.id) },
                            onLongClick = { toggle(t.id) },
                            selected = if (!selecting) null else t.id in selected,
                        ) { dismiss ->
                            TrackActions(vm, t, onAddToPlaylist, dismiss)
                            if (playlistId != null && vm.playlists.none { it.id == playlistId && it.smartRules != null }) {
                                DropdownMenuItem(
                                    text = { Text(ui(R.string.nb_remover_desta_playlist)) },
                                    onClick = { dismiss(); vm.removeFromPlaylist(playlistId, t) },
                                )
                            }
                        }
                        val next = list.getOrNull(index + 1)
                        val mix = transitions[t.id]
                        if (mix != null && next != null && !selecting && onEditTransition != null) {
                            // This belongs to the ordered pair, never to the audio file.
                            Row(Modifier.fillMaxWidth().padding(start = 24.dp, end = 12.dp, bottom = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Box(Modifier.width(2.dp).height(30.dp).background(Accent.copy(alpha = .55f), NickDesign.control))
                                NbOutlinedButton(
                                    onClick = { onEditTransition(t, next) },
                                    modifier = Modifier.weight(1f, fill = false),
                                    contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                                ) {
                                    Text(if (mix.overlapMs == 0L) ui(R.string.nb_mix_no_mix)
                                         else ui(R.string.nb_mix_custom, mixTime(mix.overlapMs)),
                                         fontSize = 12.sp, color = if (mix.overlapMs > 0) Accent else TextDim)
                                    Spacer(Modifier.width(8.dp))
                                    Text("›", color = Accent, fontSize = 16.sp)
                                }
                            }
                        }
                    }
                }
            }
            if (showScrollbar && list.isNotEmpty() && (listState.canScrollForward || listState.canScrollBackward)) {
                TrackScrollbar(listState, list.size)
            }
        }
        AnimatedVisibility(
            visible = selecting,
            enter = slideInVertically(tween(250)) { it } + expandVertically(tween(250), expandFrom = Alignment.Bottom) + fadeIn(tween(180)),
            exit = slideOutVertically(tween(180)) { it } + shrinkVertically(tween(180), shrinkTowards = Alignment.Bottom) + fadeOut(tween(150)),
        ) {
            SelectionActionBar(
                count = selectedTracks.size,
                allSelected = selectedTracks.size == list.size,
                onCancel = { cancelSelection() },
                onSelectAll = { selected = if (selectedTracks.size == list.size) emptySet() else visibleIds },
                onShare = { shareSelectedTracks(context, selectedTracks) },
                onAdd = { batchAdd = selectedTracks },
                onDelete = { vm.deleteTargets = selectedTracks; cancelSelection() },
            )
        }
    }
}

@Composable
private fun ScrollableLibraryList(modifier: Modifier, content: LazyListScope.() -> Unit) {
    val state = rememberLazyListState()
    Row(modifier) {
        LazyColumn(Modifier.weight(1f).fillMaxSize(), state = state, content = content)
        TrackScrollbar(state, state.layoutInfo.totalItemsCount)
    }
}

// ---------------------------------------------------------------- artistas, álbuns, gêneros

@UnstableApi
@Composable
fun GroupList(groups: List<Group>, onOpen: (Group) -> Unit) {
    if (groups.isEmpty()) {
        Hint(ui(R.string.nb_nada_encontrado))
        return
    }
    val entrance = rememberLibraryEntrance()
    ScrollableLibraryList(Modifier.fillMaxSize()) {
        itemsIndexed(groups, key = { _, g -> g.key }) { index, g ->
            Row(
                Modifier.animateItem().libraryEntrance(entrance, index)
                    .fillMaxWidth()
                    .clickable { onOpen(g) }
                    .padding(horizontal = 12.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Cover(g.tracks.firstOrNull(), 56.dp)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        g.title,
                        color = TextMain, fontWeight = FontWeight.SemiBold,
                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        g.subtitle,
                        color = TextDim, fontSize = 13.sp,
                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                }
                Text("›", color = TextDim, fontSize = 22.sp, modifier = Modifier.padding(end = 8.dp))
            }
        }
    }
}

/** Tela de dentro de um artista/álbum/gênero/playlist. */
@UnstableApi
@Composable
fun DetailScreen(vm: PlayerViewModel, d: Detail, onBack: () -> Unit, onAdd: (Track) -> Unit) {
    if (d.mostPlayed) {
        MostPlayedScreen(vm, onBack, onAdd)
        return
    }
    val playlist = vm.playlists.firstOrNull { it.id == d.playlistId }
    var editing by remember(d) { mutableStateOf(false) }
    if (editing && playlist != null) {
        PlaylistEditor(vm, playlist, dismiss = { editing = false })
    }
    val selectedSmartTracks = playlist?.takeIf { it.smartRules != null }?.let(vm::playlistTracks)
    val tracks = remember(d, vm.playlists, vm.tracks, selectedSmartTracks) {
        if (d.playlistId != null) {
            selectedSmartTracks ?: playlist?.let(vm::playlistTracks).orEmpty()
        } else d.tracks.mapNotNull { old -> vm.tracks.firstOrNull { it.id == old.id } }
    }
    var mixing by rememberSaveable { mutableStateOf(false) }
    if (mixing && playlist != null) {
        PlaylistTransitions(playlist, tracks, vm.playbackSettings,
            onEdit = { from, to ->
                mixing = false
                vm.openMixEditor(playlist.id, from, to)
            },
            close = { mixing = false },
        )
    }
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(start = 4.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            IconBtn(Ico.BACK, onBack)
            Column(Modifier.weight(1f).padding(start = 4.dp)) {
                Text(
                    playlist?.name ?: d.title,
                    color = TextMain, fontSize = 18.sp, fontWeight = FontWeight.SemiBold,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
                Text(
                    listOf(d.subtitle, ui(R.string.nb_1_s_musicas, tracks.size)).filter { it.isNotBlank() }.joinToString(" · "),
                    color = TextDim, fontSize = 12.sp,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
            if (tracks.isNotEmpty()) {
                NbTextButton(onClick = { vm.playFrom(tracks, tracks.first(), d.playlistId) }) {
                    Text(ui(R.string.nb_tocar_tudo), color = Accent)
                }
            }
        }
        if (playlist != null) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                PlaylistCover(playlist, tracks.firstOrNull(), 68.dp)
                if (playlist.description.isNotBlank()) {
                    Text(playlist.description, color = TextDim, maxLines = 3,
                        overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f).padding(horizontal = 12.dp))
                } else {
                    Spacer(Modifier.weight(1f))
                }
            }
            Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                NbTextButton(onClick = { editing = true }, modifier = Modifier.weight(1f)) {
                    Text(ui(R.string.nb_editar_playlist), textAlign = TextAlign.Center)
                }
                if (playlist.smartRules == null && playlist.id != FAVORITES_ID && tracks.size >= 2) {
                    NbTextButton(onClick = { mixing = true }, modifier = Modifier.weight(1f)) {
                        Text(ui(R.string.nb_transicoes), textAlign = TextAlign.Center)
                    }
                }
            }
        }
        if (tracks.isEmpty()) {
            Hint(ui(R.string.nb_nenhuma_musica_aqui_ainda))
        } else {
            val editTransition: ((Track, Track) -> Unit)? =
                if (playlist != null && playlist.smartRules == null && playlist.id != FAVORITES_ID) {
                    { from, to -> vm.openMixEditor(playlist.id, from, to) }
                } else null
            TrackListView(vm, tracks, Modifier.fillMaxSize(), onAdd, d.playlistId,
                onEditTransition = editTransition)
        }
    }
}

// ---------------------------------------------------------------- playlists

@UnstableApi
@Composable
fun PlaylistsScreen(vm: PlayerViewModel, onOpenMostPlayed: () -> Unit, onOpen: (Playlist) -> Unit) {
    val entrance = rememberLibraryEntrance()
    var editId by rememberSaveable { mutableStateOf<String?>(null) }
    val editing = vm.playlists.firstOrNull { it.id == editId }
    if (editing != null) {
        PlaylistEditor(vm, editing, dismiss = { editId = null })
    }
    var creating by rememberSaveable { mutableStateOf(false) }
    var creatingSmart by rememberSaveable { mutableStateOf(false) }
    if (creatingSmart) {
        PlaylistEditor(vm, smart = true, dismiss = { creatingSmart = false })
    }
    Column(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)) {
            NbButton(onClick = { creating = true }, modifier = Modifier.fillMaxWidth()) {
                PlayerIcon(Ico.PLUS, OnAccent, Modifier.size(20.dp))
                Spacer(Modifier.width(8.dp))
                Text(ui(R.string.nb_nova_playlist), fontWeight = FontWeight.SemiBold)
            }
            NbTextButton(onClick = { creatingSmart = true }, modifier = Modifier.fillMaxWidth()) {
                Text(ui(R.string.nb_smart_new))
            }
        }
        if (vm.playlists.isEmpty()) {
            Hint(ui(R.string.nb_nenhuma_playlist_ainda_crie_uma_acima_ou_use_o_menu_de_uma_musica_adic))
        }
        ScrollableLibraryList(Modifier.weight(1f).fillMaxWidth()) {
            item(key = "most-played") {
                Row(
                    Modifier.libraryEntrance(entrance, 0).fillMaxWidth().clickable(onClick = onOpenMostPlayed)
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Cover(vm.mostPlayed.firstOrNull()?.track, 56.dp, cornerRadius = 16.dp)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(ui(R.string.nb_most_played), color = TextMain, fontWeight = FontWeight.SemiBold)
                        Text(ui(R.string.nb_1_s_musicas, vm.mostPlayed.size), color = TextDim, fontSize = 13.sp)
                    }
                    Text("›", color = Accent, fontSize = 24.sp, modifier = Modifier.padding(horizontal = 8.dp))
                }
            }
            itemsIndexed(vm.playlists, key = { _, p -> p.id }) { index, p ->
                var menu by remember(p.id) { mutableStateOf(false) }
                Row(
                    Modifier.animateItem().libraryEntrance(entrance, index + 1).fillMaxWidth().clickable { onOpen(p) }
                        .padding(start = 12.dp, top = 6.dp, bottom = 6.dp, end = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    PlaylistCover(p, vm.playlistTracks(p).firstOrNull(), 56.dp)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(
                            p.name,
                            color = TextMain, fontWeight = FontWeight.SemiBold,
                            maxLines = 1, overflow = TextOverflow.Ellipsis,
                        )
                        val count = if (p.smartRules == null) p.trackIds.size else vm.playlistTracks(p).size
                        val subtitle = ui(R.string.nb_1_s_musicas, count)
                        Text(if (p.smartRules == null) subtitle else "${ui(R.string.nb_smart_playlist)} · $subtitle",
                            color = TextDim, fontSize = 13.sp)
                        if (p.description.isNotBlank()) {
                            Text(p.description, color = TextDim, fontSize = 12.sp, maxLines = 1,
                                overflow = TextOverflow.Ellipsis)
                        }
                    }
                    Box {
                        IconBtn(Ico.MORE, { menu = true }, tint = TextDim, iconSize = 22.dp, boxSize = 40.dp)
                        NickBarMenu(expanded = menu, onDismissRequest = { menu = false }) {
                            DropdownMenuItem(
                                text = { Text(ui(R.string.nb_editar_playlist)) },
                                onClick = { menu = false; editId = p.id },
                            )
                            if (p.id != FAVORITES_ID) {
                                DropdownMenuItem(
                                    text = { Text(ui(R.string.nb_excluir_playlist)) },
                                    onClick = { menu = false; vm.deletePlaylist(p.id) },
                                )
                            }
                        }
                    }
                }
            }
        }
    }
    if (creating) {
        PlaylistEditor(vm, dismiss = { creating = false })
    }
}

@Composable
fun AddToPlaylistDialog(vm: PlayerViewModel, track: Track, onDismiss: () -> Unit) {
    AddTracksToPlaylistDialog(vm, listOf(track), onDismiss)
}

@Composable
private fun AddTracksToPlaylistDialog(vm: PlayerViewModel, tracks: List<Track>, onDismiss: () -> Unit) {
    var creating by rememberSaveable { mutableStateOf(false) }
    if (creating) {
        PlaylistEditor(vm, initialTracks = tracks.map(Track::id), dismiss = onDismiss)
        return
    }
    NickBarDialog(
        onDismissRequest = onDismiss,
        title = { Text(ui(R.string.nb_adicionar_a_playlist)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                NbTextButton(onClick = { creating = true }, modifier = Modifier.fillMaxWidth()) { Text(ui(R.string.nb_nova_playlist_plus), color = Accent) }
                vm.playlists.filter { it.smartRules == null }.forEach { p ->
                    NbTextButton(onClick = { vm.addToPlaylist(p.id, tracks); onDismiss() }, modifier = Modifier.fillMaxWidth()) {
                        Text(p.name, color = TextMain)
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = { NbTextButton(onClick = onDismiss) { Text(ui(R.string.nb_fechar)) } },
        containerColor = PanelHi,
    )
}

// ---------------------------------------------------------------- player

@UnstableApi
@Composable
fun MiniPlayer(vm: PlayerViewModel, onOpen: () -> Unit) {
    val t = vm.current ?: return
    val dur = (vm.onlineDurationMs.takeIf { it > 0 } ?: t.durationMs).coerceAtLeast(1L)
    val shape = RoundedCornerShape(20.dp)
    Column(
        Modifier.fillMaxWidth()
            .padding(horizontal = 8.dp, vertical = 5.dp)
            .clip(shape)
            .background(Brush.verticalGradient(listOf(PanelHi.copy(alpha = 0.76f), Panel.copy(alpha = 0.72f))))
            .border(1.dp, Accent.copy(alpha = 0.20f), shape)
            .clickable(onClick = onOpen),
    ) {
        LinearProgressIndicator(
            progress = { (vm.positionMs.toFloat() / dur).coerceIn(0f, 1f) },
            modifier = Modifier.fillMaxWidth().padding(horizontal = 13.dp).height(2.dp),
            color = Accent,
            trackColor = Color.Transparent,
        )
        Row(
            Modifier.fillMaxWidth().padding(start = 12.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Cover(t, 44.dp)
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    t.title,
                    color = TextMain, fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
                Text(
                    t.artist,
                    color = TextDim, fontSize = 12.sp,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
            IconBtn(Ico.PREV, vm::previous, iconSize = 22.dp, boxSize = 40.dp)
            IconBtn(
                if (vm.isPlaying || vm.buffering) Ico.PAUSE else Ico.PLAY, vm::togglePlay,
                tint = Accent, iconSize = 28.dp, boxSize = 44.dp,
            )
            IconBtn(Ico.NEXT, vm::next, iconSize = 22.dp, boxSize = 40.dp)
        }
    }
}

/** Barra de progresso própria: só pede o pulo quando o dedo solta (não engasga o áudio). */
@Composable
fun SeekBar(progress: Float, onSeek: (Float) -> Unit, modifier: Modifier = Modifier, playing: Boolean = false) {
    val currentSeek by rememberUpdatedState(onSeek)
    val amplitude by animateFloatAsState(if (playing) 1f else 0f, tween(550), label = "seekWave")
    var phase by remember { mutableStateOf(0f) }
    val moving = playing || amplitude > 0.001f
    LaunchedEffect(moving) {
        if (!moving) return@LaunchedEffect
        var previous = withFrameNanos { it }
        while (true) {
            withFrameNanos { now ->
                val seconds = ((now - previous) / 1_000_000_000f).coerceIn(0f, 0.05f)
                phase = (phase + seconds * 7f * amplitude) % (2f * Math.PI.toFloat())
                previous = now
            }
        }
    }
    var drag by remember { mutableStateOf<Float?>(null) }
    val shown = (drag ?: progress).coerceIn(0f, 1f)
    Canvas(
        modifier
            .fillMaxWidth()
            .height(32.dp)
            .pointerInput(Unit) {
                detectTapGestures { o -> currentSeek((o.x / size.width).coerceIn(0f, 1f)) }
            }
            .pointerInput(Unit) {
                detectHorizontalDragGestures(
                    onDragStart = { o -> drag = (o.x / size.width).coerceIn(0f, 1f) },
                    onDragEnd = {
                        drag?.let { currentSeek(it) }
                        drag = null
                    },
                    onDragCancel = { drag = null },
                ) { change, _ ->
                    change.consume()
                    drag = (change.position.x / size.width).coerceIn(0f, 1f)
                }
            },
    ) {
        val h = 4.dp.toPx()
        val cy = size.height / 2f
        drawRoundRect(PanelHi, Offset(0f, cy - h / 2f), Size(size.width, h), CornerRadius(h / 2f))
        val end = size.width * shown
        if (end > 0f) {
            val wave = Path()
            val wavelength = 32.dp.toPx()
            val step = 2.dp.toPx()
            fun y(x: Float): Float {
                val edge = minOf(1f, x / 10.dp.toPx(), (end - x) / 10.dp.toPx()).coerceAtLeast(0f)
                return cy + kotlin.math.sin(x / wavelength * 2f * Math.PI.toFloat() - phase) *
                    3.dp.toPx() * amplitude * edge
            }
            wave.moveTo(0f, cy)
            var x = step
            while (x < end) { wave.lineTo(x, y(x)); x += step }
            wave.lineTo(end, cy)
            drawPath(wave, Accent, style = Stroke(width = h, cap = StrokeCap.Round))
        }
        drawCircle(Accent, 7.dp.toPx(), Offset(size.width * shown, cy))
    }
}

/** Tela cheia ui(R.string.nb_tocando_agora). */
@UnstableApi
@Composable
fun NowPlayingScreen(
    vm: PlayerViewModel,
    onClose: () -> Unit,
    onQueue: () -> Unit,
    onAddToPlaylist: (Track) -> Unit,
) {
    var showDedicatedVisualizer by rememberSaveable { mutableStateOf(false) }
    var displayedDedicated by remember { mutableStateOf(showDedicatedVisualizer) }
    val opacity = remember { Animatable(1f) }
    LaunchedEffect(showDedicatedVisualizer) {
        // Fade out, swap, fade in: only one graph consumes the FFT queues.
        if (displayedDedicated != showDedicatedVisualizer) {
            opacity.animateTo(0f, tween(110))
            displayedDedicated = showDedicatedVisualizer
        }
        opacity.animateTo(1f, tween(200))
    }
    Box(Modifier.fillMaxSize().background(Bg)) {
        Box(Modifier.fillMaxSize().graphicsLayer {
            alpha = opacity.value
            scaleX = .985f + .015f * opacity.value
            scaleY = .985f + .015f * opacity.value
        }) {
            if (displayedDedicated) {
                DedicatedVisualizerScreen(vm, onClose = { showDedicatedVisualizer = false })
            } else {
                NowPlayingContent(vm, onClose, onQueue, onAddToPlaylist,
                    onExpandVisualizer = { showDedicatedVisualizer = true })
            }
        }
    }
}

@UnstableApi
@Composable
private fun NowPlayingContent(
    vm: PlayerViewModel, onClose: () -> Unit, onQueue: () -> Unit,
    onAddToPlaylist: (Track) -> Unit, onExpandVisualizer: () -> Unit,
) {
    var showLyrics by rememberSaveable { mutableStateOf(false) }
    var showEqualizer by rememberSaveable { mutableStateOf(false) }
    var showSpeed by remember { mutableStateOf(false) }
    var showLoop by rememberSaveable { mutableStateOf(false) }

    // o visualizador só gasta CPU enquanto esta tela está aberta
    val showVisualizer = vm.visualizerEnabled && !showLyrics
    DisposableEffect(showVisualizer) {
        PlayerHolder.visualizerShown = showVisualizer
        PlayerHolder.spectrum.enabled = PlayerHolder.uiActive && showVisualizer
        onDispose {
            PlayerHolder.visualizerShown = false
            PlayerHolder.spectrum.enabled = false
        }
    }

    val t = vm.current
    val dur = (vm.onlineDurationMs.takeIf { it > 0 } ?: t?.durationMs ?: 0L).coerceAtLeast(1L)
    val landscape = androidx.compose.ui.platform.LocalConfiguration.current.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE
    Column(
        Modifier
            .fillMaxSize()
            .background(Bg)
            .themeBackdrop(visible = !showLyrics)
            .pointerInput(Unit) { detectTapGestures { } }   // não deixa toques passarem pra lista de trás
            .safeDrawingPadding()
            .padding(horizontal = if (landscape) 12.dp else 20.dp),
    ) {
        Row(Modifier.fillMaxWidth().padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconBtn(Ico.DOWN, onClose)
            Text(
                ui(R.string.nb_tocando_agora),
                color = TextDim,
                textAlign = TextAlign.Center,
                modifier = Modifier.weight(1f),
            )
            IconBtn(
                Ico.NOTE,
                { showLyrics = true },
                tint = if (showLyrics) Accent else TextDim,
                iconSize = 22.dp,
            )
            IconBtn(Ico.QUEUE, onQueue)
            if (t != null) {
                TrackMenuButton { dismiss ->
                    DropdownMenuItem(
                        text = { Text(ui(R.string.nb_visualizer_fullscreen)) },
                        onClick = { dismiss(); onExpandVisualizer() },
                    )
                    DropdownMenuItem(
                        text = { Text(ui(R.string.nb_equalizador)) },
                        onClick = { dismiss(); showEqualizer = true },
                    )
                    DropdownMenuItem(
                        text = { Text(ui(R.string.nb_loop_title)) },
                        onClick = { dismiss(); showLoop = true },
                    )
                    TrackActions(vm, t, onAddToPlaylist, dismiss)
                }
            }
        }

        val visualizerHeight = if (vm.visualizer == Viz.SPECTROGRAM) 118.dp else 100.dp
        BoxWithConstraints(Modifier.fillMaxWidth().weight(1f)) {
            if (maxWidth > maxHeight && maxWidth >= 480.dp) {
                // Measure fixed controls first, then give the cover and spectrum the
                // remaining height. No page-level vertical scrolling in landscape.
                Row(Modifier.fillMaxSize().padding(bottom = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f).fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
                        BoxWithConstraints(Modifier.fillMaxWidth().weight(1f),
                            contentAlignment = Alignment.Center) {
                            val side = minOf(maxWidth, maxHeight, 320.dp)
                            if (side > 0.dp) PlayerArtwork(vm, t, side)
                        }
                        PlayerTrackDetails(vm, t, compact = true)
                    }
                    Column(Modifier.weight(1.35f).fillMaxSize(), verticalArrangement = Arrangement.Center) {
                        if (showVisualizer) {
                            BoxWithConstraints(Modifier.fillMaxWidth().weight(1f)) {
                                if (maxHeight >= 44.dp) {
                                    ExpandableVisualizer(vm, Modifier.fillMaxSize()) { onExpandVisualizer() }
                                }
                            }
                        }
                        PlayerTransport(vm, dur, compact = true) { showSpeed = true }
                    }
                }
            } else {
                Column(Modifier.fillMaxSize()) {
                    if (showVisualizer) ExpandableVisualizer(vm, Modifier.fillMaxWidth().height(visualizerHeight)) {
                        onExpandVisualizer()
                    }
                    BoxWithConstraints(
                        Modifier.fillMaxWidth().weight(1f).padding(vertical = 8.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        val side = minOf(maxWidth, maxHeight, 340.dp)
                        if (side > 0.dp) PlayerArtwork(vm, t, side)
                    }
                    PlayerTrackDetails(vm, t)
                    PlayerTransport(vm, dur) { showSpeed = true }
                }
            }
        }
    }

    if (showLoop && t != null) SegmentLoopDialog(vm) { showLoop = false }

    if (showEqualizer) {
        EqualizerPanel(PlayerHolder.equalizer) { showEqualizer = false }
    }

    if (showSpeed) {
        SpeedDialog(
            initial = vm.speedStep,
            initialFollowPitch = vm.pitchFollowsSpeed,
            onDismiss = { showSpeed = false },
        ) { speed, followPitch ->
            vm.changeSpeed(speed, followPitch)
            showSpeed = false
        }
    }

    AnimatedVisibility(
        visible = showLyrics,
        enter = overlayEnter,
        exit = overlayExit,
    ) {
        LyricsScreen(vm, isVisible = showLyrics, onClose = { showLyrics = false })
    }
}

@UnstableApi
@Composable
private fun PlayerArtwork(vm: PlayerViewModel, t: Track?, side: androidx.compose.ui.unit.Dp) {
    val swipe = if (t == null) Modifier else Modifier.pointerInput(vm, vm.currentIndex, t.id) {
        val threshold = 48.dp.toPx()
        var distance = 0f
        detectHorizontalDragGestures(
            onDragStart = { distance = 0f },
            onDragEnd = {
                when {
                    distance <= -threshold -> vm.next()
                    distance >= threshold && vm.player.hasPreviousMediaItem() ->
                        vm.player.seekToPreviousMediaItem()
                    else -> Unit
                }
            },
            onHorizontalDrag = { change, amount ->
                change.consume()
                distance += amount
            },
        )
    }
    Box(Modifier.size(side).then(swipe), contentAlignment = Alignment.Center) {
        Crossfade(targetState = t, animationSpec = tween(220), label = "cover") { track ->
            Cover(track, side, cornerRadius = 24.dp, animatePlaceholder = true)
        }
    }
}

@UnstableApi
@Composable
private fun PlayerTrackDetails(vm: PlayerViewModel, t: Track?, compact: Boolean = false) {
    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        Text(
            t?.title ?: "—",
            color = TextMain, fontSize = if (compact) 17.sp else 22.sp, fontWeight = FontWeight.Bold,
            textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(horizontal = if (t != null && !t.isOnline) 44.dp else 4.dp),
            maxLines = if (compact) 1 else 2, overflow = TextOverflow.Ellipsis,
        )
        if (t != null && !t.isOnline) {
            val favorite = vm.isFavorite(t)
            Box(
                Modifier.align(Alignment.CenterEnd).size(44.dp).clip(CircleShape)
                    .semantics {
                        contentDescription = if (favorite) ui(R.string.nb_remover_dos_favoritos) else ui(R.string.nb_adicionar_aos_favoritos)
                    }
                    .clickable(role = Role.Button) { vm.toggleFavorite(t) },
                contentAlignment = Alignment.Center,
            ) {
                Text(if (favorite) "♥" else "♡", color = if (favorite) Accent else TextDim, fontSize = 27.sp)
            }
        }
    }
    if (t != null) {
        Text(
            t.artist + if (t.album.isNotBlank()) "  ·  ${t.album}" else "",
            color = TextDim, fontSize = if (compact) 12.sp else 14.sp,
            textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(top = 2.dp),
            maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
        if (t.isOnline) {
            val status = when {
                vm.onlinePlaybackError -> ui(R.string.nb_discover_play_error)
                vm.buffering -> ui(R.string.nb_discover_buffering)
                t.soundCloudUrn != null -> "SoundCloud"
                else -> "Audius"
            }
            Text(status, color = Accent, fontSize = 12.sp, textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth().padding(top = 6.dp))
            val source = t.onlineSourceUrl?.let(android.net.Uri::parse)
            if (t.soundCloudUrn != null && source != null && SoundCloudCatalog.isTrackPage(source)) {
                val context = androidx.compose.ui.platform.LocalContext.current
                Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                    SoundCloudLink({
                        runCatching {
                            context.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, source))
                        }
                    })
                }
            }
        } else {
            key(t.uri) { PlayerAudioInfo(vm, t, compact) }
        }
    }
}

@UnstableApi
@Composable
private fun PlayerAudioInfo(vm: PlayerViewModel, track: Track, compact: Boolean = false) {
    val measuredKbps by rememberPlaybackBitrate(vm, track)
    val baseTempo by rememberPlaybackTempo(vm.player, track)
    val locale = androidx.compose.ui.platform.LocalConfiguration.current.locales[0]
    val tempoFormat = remember(locale) {
        java.text.NumberFormat.getNumberInstance(locale).apply { maximumFractionDigits = 1 }
    }
    val tempoLabel = baseTempo?.let { "${tempoFormat.format(it)}\u00a0BPM" } ?: "BPM\u00a0—"
    val bitrate = measuredKbps ?: track.bitrateKbps
    val line = listOfNotNull(
        track.format.ifEmpty { null },
        if (bitrate > 0) "$bitrate kbps" else null,
        vm.audioInfo.ifEmpty { null },
        tempoLabel,
    ).joinToString("  |  ")
    Text(
        line,
        color = Accent, fontSize = if (compact) 11.sp else 12.sp,
        textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(top = if (compact) 2.dp else 6.dp),
    )
}

@UnstableApi
@Composable
private fun PlayerTransport(vm: PlayerViewModel, dur: Long, compact: Boolean = false, onSpeed: () -> Unit) {
    Spacer(Modifier.height(if (compact) 0.dp else 8.dp))
    SeekBar(
        progress = vm.positionMs.toFloat() / dur,
        onSeek = { vm.seekTo((it * dur).toLong()) },
        playing = vm.isPlaying,
        modifier = Modifier.padding(horizontal = 8.dp),
    )
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(fmtTime(vm.positionMs), color = TextDim, fontSize = 12.sp, modifier = Modifier.weight(1f))
        NbTextButton(
            onClick = onSpeed,
            modifier = Modifier.semantics { contentDescription = ui(R.string.nb_velocidade_da_reproducao) },
        ) { Text(speedLabel(vm.speedStep), color = Accent, fontSize = 13.sp) }
        Text(
            fmtTime(dur), color = TextDim, fontSize = 12.sp,
            modifier = Modifier.weight(1f), textAlign = TextAlign.End,
        )
    }

    Row(
        Modifier.fillMaxWidth().padding(top = if (compact) 2.dp else 8.dp, bottom = if (compact) 2.dp else 20.dp),
        horizontalArrangement = Arrangement.SpaceEvenly,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        PlaybackModeButton(
            icon = Ico.SHUFFLE,
            label = ui(R.string.nb_reproducao_aleatoria),
            active = vm.shuffle,
            state = if (vm.shuffle) ui(R.string.nb_ligada) else ui(R.string.nb_desligada),
            onClick = vm::toggleShuffle,
        )
        IconBtn(Ico.PREV, vm::previous, iconSize = 30.dp, boxSize = if (compact) 48.dp else 52.dp)
        Box(
            Modifier.size(if (compact) 52.dp else 68.dp).clip(CircleShape).background(Accent).clickable(onClick = vm::togglePlay),
            contentAlignment = Alignment.Center,
        ) {
            Crossfade(targetState = vm.isPlaying || vm.buffering, animationSpec = tween(140), label = "playPause") { playing ->
                PlayerIcon(if (playing) Ico.PAUSE else Ico.PLAY, OnAccent, Modifier.size(32.dp))
            }
        }
        IconBtn(Ico.NEXT, vm::next, iconSize = 30.dp, boxSize = if (compact) 48.dp else 52.dp)
        PlaybackModeButton(
            icon = Ico.REPEAT,
            label = ui(R.string.nb_repeticao),
            active = vm.repeatMode != Player.REPEAT_MODE_OFF,
            state = when (vm.repeatMode) {
                Player.REPEAT_MODE_ONE -> ui(R.string.nb_uma_musica)
                Player.REPEAT_MODE_ALL -> ui(R.string.nb_fila_inteira)
                else -> ui(R.string.nb_desligada)
            },
            singleTrack = vm.repeatMode == Player.REPEAT_MODE_ONE,
            onClick = vm::cycleRepeat,
        )
    }
}

private fun speedLabel(step: Int): String =
    "%.2f×".format(java.util.Locale.forLanguageTag("pt-BR"), step / 20f)

@Composable
private fun SpeedDialog(
    initial: Int,
    initialFollowPitch: Boolean,
    onDismiss: () -> Unit,
    onApply: (Int, Boolean) -> Unit,
) {
    var speed by rememberSaveable { mutableIntStateOf(initial) }
    var followPitch by rememberSaveable { mutableStateOf(initialFollowPitch) }
    NickBarDialog(
        onDismissRequest = onDismiss,
        title = { Text(ui(R.string.nb_velocidade_da_reproducao)) },
        text = {
            Column {
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    NbTextButton(enabled = speed > 10, onClick = { speed-- }) { Text("−0,05") }
                    Text(speedLabel(speed), color = Accent, fontWeight = FontWeight.Bold)
                    NbTextButton(enabled = speed < 40, onClick = { speed++ }) { Text("+0,05") }
                }
                Slider(
                    value = speed.toFloat(),
                    onValueChange = { speed = it.roundToInt() },
                    valueRange = 10f..40f,
                    steps = 29,
                )
                Row(
                    Modifier.fillMaxWidth().padding(top = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(ui(R.string.nb_pitch_follows_speed), Modifier.weight(1f).padding(end = 12.dp))
                    Switch(
                        checked = followPitch,
                        onCheckedChange = { followPitch = it },
                        modifier = Modifier.semantics {
                            contentDescription = ui(R.string.nb_pitch_follows_speed)
                        },
                    )
                }
                NbTextButton(onClick = { speed = 20 }) { Text(ui(R.string.nb_voltar_a_1)) }
            }
        },
        confirmButton = { NbTextButton(onClick = { onApply(speed, followPitch) }) { Text(ui(R.string.nb_aplicar)) } },
        dismissButton = { NbTextButton(onClick = onDismiss) { Text(ui(R.string.nb_cancelar)) } },
    )
}

@Composable
private fun PlaybackModeButton(
    icon: Ico,
    label: String,
    active: Boolean,
    state: String,
    onClick: () -> Unit,
    singleTrack: Boolean = false,
) {
    val background by animateColorAsState(
        if (active) Accent else PanelHi, label = "playbackModeBackground",
    )
    val tint by animateColorAsState(
        if (active) OnAccent else TextDim, label = "playbackModeIcon",
    )
    Box(
        Modifier.size(48.dp)
            .clip(CircleShape)
            .background(background)
            .semantics {
                contentDescription = label
                stateDescription = state
            }
            .clickable(role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        PlayerIcon(icon, tint, Modifier.size(24.dp))
        if (singleTrack) {
            Text("1", color = tint, fontSize = 9.sp, fontWeight = FontWeight.Bold)
        }
    }
}
