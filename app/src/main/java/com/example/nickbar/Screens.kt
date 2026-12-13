package com.example.nickbar

import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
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
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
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
            .clip(RoundedCornerShape(16.dp))
            .background(rowBackground)
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .padding(start = 12.dp, top = 6.dp, bottom = 6.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (selected != null) androidx.compose.material3.Checkbox(selected, onCheckedChange = null)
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
) {
    val playingId = vm.current?.id
    val listState = rememberLazyListState()
    var selected by remember(playlistId) { mutableStateOf(emptySet<Long>()) }
    fun toggle(id: Long) { selected = if (id in selected) selected - id else selected + id }
    androidx.activity.compose.BackHandler(selected.isNotEmpty()) { selected = emptySet() }
    Column(modifier) {
        AnimatedVisibility(selected.isNotEmpty()) {
            Row {
                TextButton(onClick = { selected = emptySet() }) { Text(ui(R.string.nb_cancelar)) }
                TextButton(enabled = selected.isNotEmpty(), onClick = {
                    vm.deleteTargets = list.filter { it.id in selected }
                    selected = emptySet()
                }) {
                    Text(ui(R.string.nb_excluir))
                    Text(" (${selected.size})")
                }
            }
        }
        Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
            LazyColumn(Modifier.weight(1f).fillMaxSize(), state = listState) {
                items(list, key = { it.id }) { t ->
                    TrackRow(
                        track = t,
                        active = t.id == playingId,
                        modifier = Modifier.animateItem(),
                        onClick = { if (selected.isEmpty()) vm.playFrom(list, t, playlistId) else toggle(t.id) },
                        onLongClick = { toggle(t.id) },
                        selected = if (selected.isEmpty()) null else t.id in selected,
                    ) { dismiss ->
                        TrackActions(vm, t, onAddToPlaylist, dismiss)
                        if (playlistId != null && vm.playlists.none { it.id == playlistId && it.smartRules != null }) {
                            DropdownMenuItem(
                                text = { Text(ui(R.string.nb_remover_desta_playlist)) },
                                onClick = { dismiss(); vm.removeFromPlaylist(playlistId, t) },
                            )
                        }
                    }
                }
            }
            if (showScrollbar && list.isNotEmpty() && (listState.canScrollForward || listState.canScrollBackward)) {
                TrackScrollbar(listState, list.size)
            }
        }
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
    LazyColumn(Modifier.fillMaxSize()) {
        items(groups, key = { it.key }) { g ->
            Row(
                Modifier.animateItem()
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
    if (editing && playlist?.smartRules != null) {
        SmartPlaylistEditor(playlist, { editing = false }) { name, rules -> vm.saveSmartPlaylist(playlist.id, name, rules) }
    } else if (editing && playlist != null) {
        PlaylistEditor(playlist, dismiss = { editing = false }) { name, description, cover ->
            vm.editPlaylist(playlist.id, name, description, cover)
        }
    }
    val selectedSmartTracks = playlist?.takeIf { it.smartRules != null }?.let(vm::playlistTracks)
    val tracks = remember(d, vm.playlists, vm.tracks, selectedSmartTracks) {
        if (d.playlistId != null) {
            selectedSmartTracks ?: playlist?.let(vm::playlistTracks).orEmpty()
        } else d.tracks.mapNotNull { old -> vm.tracks.firstOrNull { it.id == old.id } }
    }
    var mixing by rememberSaveable { mutableStateOf(false) }
    if (mixing && playlist != null) {
        PlaylistTransitions(playlist, tracks, vm.playbackSettings) { mixing = false }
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
                TextButton(onClick = { vm.playFrom(tracks, tracks.first(), d.playlistId) }) {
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
                Column {
                    TextButton(onClick = { editing = true }) { Text(ui(R.string.nb_editar_playlist)) }
                    if (playlist.smartRules == null && playlist.id != FAVORITES_ID && tracks.size >= 2) {
                        TextButton(onClick = { mixing = true }) { Text(ui(R.string.nb_transicoes)) }
                    }
                }
            }
        }
        if (tracks.isEmpty()) {
            Hint(ui(R.string.nb_nenhuma_musica_aqui_ainda))
        } else {
            TrackListView(vm, tracks, Modifier.fillMaxSize(), onAdd, d.playlistId)
        }
    }
}

// ---------------------------------------------------------------- playlists

@Composable
fun NameDialog(title: String, onDismiss: () -> Unit, onConfirm: (String) -> Unit) {
    var name by remember { mutableStateOf("") }
    NickBarDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                singleLine = true,
                placeholder = { Text(ui(R.string.nb_nome_da_playlist)) },
            )
        },
        confirmButton = {
            TextButton(onClick = { if (name.isNotBlank()) onConfirm(name.trim()) }) { Text(ui(R.string.nb_criar)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(ui(R.string.nb_cancelar)) } },
        containerColor = PanelHi,
    )
}

@UnstableApi
@Composable
fun PlaylistsScreen(vm: PlayerViewModel, onOpenMostPlayed: () -> Unit, onOpen: (Playlist) -> Unit) {
    var editId by rememberSaveable { mutableStateOf<String?>(null) }
    val editing = vm.playlists.firstOrNull { it.id == editId }
    if (editing?.smartRules != null) {
        SmartPlaylistEditor(editing, { editId = null }) { name, rules -> vm.saveSmartPlaylist(editing.id, name, rules) }
    } else if (editing != null) {
        PlaylistEditor(editing, dismiss = { editId = null }) { name, description, cover ->
            vm.editPlaylist(editing.id, name, description, cover)
        }
    }
    var creating by remember { mutableStateOf(false) }
    var creatingSmart by rememberSaveable { mutableStateOf(false) }
    if (creatingSmart) {
        SmartPlaylistEditor(null, { creatingSmart = false }) { name, rules -> vm.saveSmartPlaylist(null, name, rules) }
    }
    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier.fillMaxWidth().clickable { creating = true }.padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier.size(56.dp).clip(RoundedCornerShape(16.dp)).background(PanelHi),
                contentAlignment = Alignment.Center,
            ) { Text("+", fontSize = 30.sp, color = Accent) }
            Spacer(Modifier.width(12.dp))
            Text(ui(R.string.nb_nova_playlist), color = Accent, fontWeight = FontWeight.SemiBold)
        }
        TextButton(onClick = { creatingSmart = true }, modifier = Modifier.padding(horizontal = 12.dp)) {
            Text(ui(R.string.nb_smart_new))
        }
        if (vm.playlists.isEmpty()) {
            Hint(ui(R.string.nb_nenhuma_playlist_ainda_crie_uma_acima_ou_use_o_menu_de_uma_musica_adic))
        }
        LazyColumn(Modifier.fillMaxSize()) {
            item(key = "most-played") {
                Row(
                    Modifier.fillMaxWidth().clickable(onClick = onOpenMostPlayed)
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
            items(vm.playlists, key = { it.id }) { p ->
                var menu by remember(p.id) { mutableStateOf(false) }
                Row(
                    Modifier.animateItem().fillMaxWidth().clickable { onOpen(p) }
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
        NameDialog(ui(R.string.nb_nova_playlist), { creating = false }) { name ->
            vm.createPlaylist(name)
            creating = false
        }
    }
}

@Composable
fun AddToPlaylistDialog(vm: PlayerViewModel, track: Track, onDismiss: () -> Unit) {
    var creating by remember { mutableStateOf(false) }
    if (creating) {
        NameDialog(ui(R.string.nb_nova_playlist), onDismiss) { name ->
            vm.createPlaylist(name, track)
            onDismiss()
        }
        return
    }
    NickBarDialog(
        onDismissRequest = onDismiss,
        title = { Text(ui(R.string.nb_adicionar_a_playlist)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                TextButton(onClick = { creating = true }) { Text(ui(R.string.nb_nova_playlist_plus), color = Accent) }
                vm.playlists.filter { it.smartRules == null }.forEach { p ->
                    TextButton(onClick = { vm.addToPlaylist(p.id, track); onDismiss() }) {
                        Text(p.name, color = TextMain)
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text(ui(R.string.nb_fechar)) } },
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
fun SeekBar(progress: Float, onSeek: (Float) -> Unit, modifier: Modifier = Modifier) {
    var drag by remember { mutableStateOf<Float?>(null) }
    val shown = (drag ?: progress).coerceIn(0f, 1f)
    Canvas(
        modifier
            .fillMaxWidth()
            .height(32.dp)
            .pointerInput(Unit) {
                detectTapGestures { o -> onSeek((o.x / size.width).coerceIn(0f, 1f)) }
            }
            .pointerInput(Unit) {
                detectHorizontalDragGestures(
                    onDragStart = { o -> drag = (o.x / size.width).coerceIn(0f, 1f) },
                    onDragEnd = {
                        drag?.let { onSeek(it) }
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
        drawRoundRect(Accent, Offset(0f, cy - h / 2f), Size(size.width * shown, h), CornerRadius(h / 2f))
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
    Column(
        Modifier
            .fillMaxSize()
            .background(Bg)
            .themeBackdrop(visible = !showLyrics)
            .pointerInput(Unit) { detectTapGestures { } }   // não deixa toques passarem pra lista de trás
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(horizontal = 20.dp),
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
            if (maxWidth > maxHeight && maxWidth >= 520.dp) {
                val artworkSize = (maxHeight - 105.dp).coerceIn(88.dp, 320.dp)
                val graphHeight = (maxHeight - 154.dp).coerceIn(64.dp, 320.dp)
                Row(
                    Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(20.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                        PlayerArtwork(vm, t, artworkSize)
                        PlayerTrackDetails(vm, t)
                    }
                    Column(Modifier.weight(1.45f)) {
                        if (showVisualizer) Visualizer(vm, Modifier.fillMaxWidth().height(graphHeight))
                        PlayerTransport(vm, dur) { showSpeed = true }
                    }
                }
            } else {
                Column(Modifier.fillMaxSize()) {
                    if (showVisualizer) Visualizer(vm, Modifier.fillMaxWidth().height(visualizerHeight))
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
private fun PlayerTrackDetails(vm: PlayerViewModel, t: Track?) {
    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        Text(
            t?.title ?: "—",
            color = TextMain, fontSize = 22.sp, fontWeight = FontWeight.Bold,
            textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(horizontal = 44.dp),
            maxLines = 2, overflow = TextOverflow.Ellipsis,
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
            color = TextDim, fontSize = 14.sp,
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
            key(t.uri) { PlayerAudioInfo(vm, t) }
        }
    }
}

@UnstableApi
@Composable
private fun PlayerAudioInfo(vm: PlayerViewModel, track: Track) {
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
        color = Accent, fontSize = 12.sp,
        textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
    )
}

@UnstableApi
@Composable
private fun PlayerTransport(vm: PlayerViewModel, dur: Long, onSpeed: () -> Unit) {
    Spacer(Modifier.height(8.dp))
    SeekBar(
        progress = vm.positionMs.toFloat() / dur,
        onSeek = { vm.seekTo((it * dur).toLong()) },
        modifier = Modifier.padding(horizontal = 8.dp),
    )
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(fmtTime(vm.positionMs), color = TextDim, fontSize = 12.sp, modifier = Modifier.weight(1f))
        TextButton(
            onClick = onSpeed,
            modifier = Modifier.semantics { contentDescription = ui(R.string.nb_velocidade_da_reproducao) },
        ) { Text(speedLabel(vm.speedStep), color = Accent, fontSize = 13.sp) }
        Text(
            fmtTime(dur), color = TextDim, fontSize = 12.sp,
            modifier = Modifier.weight(1f), textAlign = TextAlign.End,
        )
    }

    Row(
        Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 20.dp),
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
        IconBtn(Ico.PREV, vm::previous, iconSize = 30.dp, boxSize = 52.dp)
        Box(
            Modifier.size(68.dp).clip(CircleShape).background(Accent).clickable(onClick = vm::togglePlay),
            contentAlignment = Alignment.Center,
        ) {
            Crossfade(targetState = vm.isPlaying || vm.buffering, animationSpec = tween(140), label = "playPause") { playing ->
                PlayerIcon(if (playing) Ico.PAUSE else Ico.PLAY, OnAccent, Modifier.size(32.dp))
            }
        }
        IconBtn(Ico.NEXT, vm::next, iconSize = 30.dp, boxSize = 52.dp)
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
                    TextButton(enabled = speed > 10, onClick = { speed-- }) { Text("−0,05") }
                    Text(speedLabel(speed), color = Accent, fontWeight = FontWeight.Bold)
                    TextButton(enabled = speed < 40, onClick = { speed++ }) { Text("+0,05") }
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
                TextButton(onClick = { speed = 20 }) { Text(ui(R.string.nb_voltar_a_1)) }
            }
        },
        confirmButton = { TextButton(onClick = { onApply(speed, followPitch) }) { Text(ui(R.string.nb_aplicar)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(ui(R.string.nb_cancelar)) } },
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
