package com.example.nickbar

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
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
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.common.util.UnstableApi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Locale
import kotlin.math.roundToLong

@Composable
internal fun SmartPlaylistEditor(playlist: Playlist?, close: () -> Unit, save: (String, SmartRules) -> Unit) {
    val old = playlist?.smartRules
    var name by rememberSaveable(playlist?.id) { mutableStateOf(playlist?.name.orEmpty()) }
    var format by rememberSaveable(playlist?.id) { mutableStateOf(old?.format.orEmpty()) }
    var favorites by rememberSaveable(playlist?.id) { mutableStateOf(old?.favoritesOnly == true) }
    var added by rememberSaveable(playlist?.id) { mutableStateOf(old?.addedDays?.takeIf { it > 0 }?.toString().orEmpty()) }
    var unplayed by rememberSaveable(playlist?.id) { mutableStateOf(old?.unplayedDays?.takeIf { it > 0 }?.toString().orEmpty()) }
    val addedDays = added.toIntOrNull() ?: 0
    val unplayedDays = unplayed.toIntOrNull() ?: 0

    NickBarDialog(
        onDismissRequest = close,
        title = { Text(ui(R.string.nb_smart_playlist)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(ui(R.string.nb_smart_rule_help))
                OutlinedTextField(name, { name = it.take(120) }, label = { Text(ui(R.string.nb_nome_da_playlist)) },
                    singleLine = true)
                OutlinedTextField(format, { format = it.filter(Char::isLetterOrDigit).take(12) },
                    label = { Text(ui(R.string.nb_smart_format)) }, singleLine = true)
                OutlinedTextField(added, { added = it.filter { c -> c in '0'..'9' }.take(3) },
                    label = { Text(ui(R.string.nb_smart_added_days)) }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), isError = addedDays > 365)
                OutlinedTextField(unplayed, { unplayed = it.filter { c -> c in '0'..'9' }.take(3) },
                    label = { Text(ui(R.string.nb_smart_unplayed_days)) }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), isError = unplayedDays > 365)
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(ui(R.string.nb_smart_favorites), Modifier.weight(1f))
                    Switch(checked = favorites, onCheckedChange = { favorites = it })
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                save(name.trim(), SmartRules(format.uppercase(Locale.ROOT), addedDays, favorites, unplayedDays))
                close()
            }, enabled = name.isNotBlank() && addedDays <= 365 && unplayedDays <= 365) {
                Text(ui(R.string.nb_salvar))
            }
        },
        dismissButton = { TextButton(onClick = close) { Text(ui(R.string.nb_cancelar)) } },
        containerColor = PanelHi,
    )
}

private fun sortLabel(mode: SortMode) = ui(when (mode) {
    SortMode.ARTIST -> R.string.nb_artista
    SortMode.ALBUM -> R.string.nb_album
    SortMode.TITLE -> R.string.nb_titulo
})

private fun sortDirection(descending: Boolean) = if (descending) "Z–A" else "A–Z"

@UnstableApi
@Composable
internal fun LibrarySortButton(vm: PlayerViewModel) {
    var open by rememberSaveable { mutableStateOf(false) }
    OutlinedButton(
        onClick = { open = true },
        modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
        shape = RoundedCornerShape(12.dp),
        border = BorderStroke(1.dp, Accent.copy(alpha = 0.42f)),
        colors = ButtonDefaults.outlinedButtonColors(containerColor = Panel, contentColor = TextMain),
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
    ) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            PlayerIcon(Ico.FILTER, Accent, Modifier.size(18.dp))
            Text(ui(R.string.nb_library_order), fontWeight = FontWeight.SemiBold)
            Text("${sortLabel(vm.sort)} · ${sortDirection(vm.descending)}", color = Accent, fontSize = 12.sp)
        }
    }
    if (open) LibrarySortDialog(vm) { open = false }
}

@UnstableApi
@Composable
private fun LibrarySortDialog(vm: PlayerViewModel, close: () -> Unit) {
    var mode by rememberSaveable { mutableStateOf(vm.sort) }
    var descending by rememberSaveable { mutableStateOf(vm.descending) }
    NickBarDialog(
        onDismissRequest = close,
        title = { Text(ui(R.string.nb_library_order_by)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Column(Modifier.selectableGroup()) {
                    for (option in SortMode.entries) {
                        SortOption(sortLabel(option), selected = mode == option) { mode = option }
                    }
                }
                Text(
                    ui(R.string.nb_library_direction),
                    color = Accent,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(top = 12.dp, bottom = 2.dp),
                )
                Column(Modifier.selectableGroup()) {
                    SortOption(sortDirection(false), selected = !descending) { descending = false }
                    SortOption(sortDirection(true), selected = descending) { descending = true }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                vm.setLibrarySort(mode, descending)
                close()
            }) { Text(ui(R.string.nb_aplicar), color = Accent) }
        },
        dismissButton = { TextButton(onClick = close) { Text(ui(R.string.nb_cancelar), color = TextMain) } },
        containerColor = PanelHi,
    )
}

@Composable
private fun SortOption(label: String, selected: Boolean, onSelect: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 46.dp)
            .selectable(selected = selected, role = Role.RadioButton, onClick = onSelect)
            .padding(horizontal = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(
            selected = selected,
            onClick = null,
            colors = RadioButtonDefaults.colors(selectedColor = Accent, unselectedColor = TextMain.copy(alpha = 0.75f)),
        )
        Text(label, color = TextMain, fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal)
    }
}

@Composable
internal fun DuplicateCheckConfirmation(onVerify: () -> Unit, onClose: () -> Unit) {
    NickBarDialog(
        onDismissRequest = onClose,
        title = { Text(ui(R.string.nb_duplicates)) },
        text = { Text(ui(R.string.nb_duplicates_confirm), color = TextMain) },
        confirmButton = {
            TextButton(onClick = onVerify) { Text(ui(R.string.nb_duplicates_verify), color = Accent) }
        },
        dismissButton = {
            TextButton(onClick = onClose) { Text(ui(R.string.nb_cancelar), color = TextMain) }
        },
        containerColor = PanelHi,
    )
}

@UnstableApi
@Composable
internal fun DuplicatesDialog(vm: PlayerViewModel, close: () -> Unit) {
    val library = remember { vm.tracks }
    val groupScroll = rememberLazyListState()
    var selectedId by rememberSaveable { mutableStateOf<Long?>(null) }
    var results by remember { mutableStateOf<List<List<Track>>?>(null) }
    LaunchedEffect(library) {
        results = withContext(Dispatchers.Default) {
            findDuplicateGroups(library)
                .map { group -> group.sortedWith(compareBy<Track> { fold(it.fileName) }.thenBy(Track::id)) }
                .sortedWith(compareBy<List<Track>> { fold(it.first().title) }
                    .thenBy { fold(it.first().artist) }.thenBy { it.minOf(Track::durationMs) }
                    .thenBy { it.first().id })
        }
    }
    val matches = results
    val group = matches?.firstOrNull { it.first().id == selectedId }
    val back: () -> Unit = { if (group == null) close() else selectedId = null }
    NickBarDialog(
        onDismissRequest = back,
        title = {
            Text(
                group?.first()?.title ?: ui(R.string.nb_duplicates),
                color = TextMain,
                fontWeight = FontWeight.Bold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        },
        text = {
            when {
                matches == null -> DuplicateScanStatus(ui(R.string.nb_duplicates_searching), loading = true)
                matches.isEmpty() -> DuplicateScanStatus(ui(R.string.nb_duplicates_empty))
                group == null -> {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(ui(R.string.nb_duplicates_groups, matches.size), color = TextMain)
                        LazyColumn(
                            Modifier.fillMaxWidth().heightIn(max = 360.dp),
                            state = groupScroll,
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            items(matches, key = { it.first().id }) { tracks ->
                                DuplicateGroupRow(tracks) { selectedId = tracks.first().id }
                            }
                        }
                    }
                }
                else -> {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(
                            "${group.first().artist} · ${ui(R.string.nb_duplicates_versions, group.size)}",
                            color = TextMain,
                        )
                        LazyColumn(
                            Modifier.fillMaxWidth().heightIn(max = 360.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            items(group, key = Track::id) { track ->
                                DuplicateFileCard(track) { vm.playFrom(group, track) }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = back) {
                Text(ui(if (group != null) R.string.nb_voltar else R.string.nb_fechar), color = Accent)
            }
        },
        containerColor = PanelHi,
    )
}

@Composable
private fun DuplicateScanStatus(message: String, loading: Boolean = false) {
    Column(
        Modifier.fillMaxWidth().padding(vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        if (loading) CircularProgressIndicator(Modifier.size(28.dp), color = Accent, strokeWidth = 3.dp)
        Text(message, color = TextMain, textAlign = TextAlign.Center, fontSize = 15.sp)
    }
}

@Composable
private fun DuplicateGroupRow(tracks: List<Track>, onOpen: () -> Unit) {
    val first = tracks.first()
    Surface(onClick = onOpen, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(14.dp), color = Panel) {
        Row(
            Modifier.padding(10.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Cover(first, 42.dp)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(first.title, color = TextMain, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(first.artist, color = TextMain.copy(alpha = 0.84f), fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            DuplicateBadge(ui(R.string.nb_duplicates_versions, tracks.size))
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DuplicateFileCard(track: Track, onPlay: () -> Unit) {
    Surface(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(14.dp), color = Panel) {
        Column(
            Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(9.dp),
        ) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Cover(track, 50.dp)
                Column(Modifier.weight(1f)) {
                    Text(track.title, color = TextMain, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text(track.album, color = TextMain.copy(alpha = 0.84f), fontSize = 13.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
                val playLabel = ui(R.string.nb_discover_listen)
                IconBtn(Ico.PLAY, onPlay, modifier = Modifier.semantics { contentDescription = playLabel }, tint = Accent)
            }
            if (track.fileName.isNotBlank()) {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(ui(R.string.nb_duplicates_file), color = Accent, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                    Text(track.fileName, color = TextMain, fontSize = 13.sp)
                }
            }
            val bitrate = when {
                track.bitrateKbps > 0 -> "${track.bitrateKbps} kbps"
                track.sizeBytes > 0 && track.durationMs > 0 ->
                    "≈ ${(track.sizeBytes * 8.0 / track.durationMs).roundToLong()} kbps"
                else -> "— kbps"
            }
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                if (track.format.isNotBlank()) DuplicateBadge(track.format)
                DuplicateBadge(bitrate)
                DuplicateBadge(fmtTime(track.durationMs))
            }
        }
    }
}

@Composable
private fun DuplicateBadge(label: String) {
    Box(Modifier.background(PanelHi, RoundedCornerShape(8.dp)).padding(horizontal = 7.dp, vertical = 4.dp)) {
        Text(label, color = Accent, fontSize = 12.sp, fontWeight = FontWeight.Medium)
    }
}

@UnstableApi
@Composable
internal fun SegmentLoopDialog(vm: PlayerViewModel, close: () -> Unit) {
    val playback = vm.playbackSettings
    val loop = playback.loop.value
    var error by rememberSaveable { mutableStateOf(false) }
    var scrub by remember { mutableStateOf<Float?>(null) }
    NickBarDialog(
        onDismissRequest = close,
        title = { Text(ui(R.string.nb_loop_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(ui(R.string.nb_loop_help))
                val duration = (vm.current?.durationMs ?: 0L).coerceAtLeast(1L).toFloat()
                Slider(
                    value = (scrub ?: vm.positionMs.toFloat()).coerceIn(0f, duration),
                    onValueChange = { scrub = it },
                    onValueChangeFinished = { scrub?.let { vm.seekTo(it.toLong()) }; scrub = null },
                    valueRange = 0f..duration,
                    enabled = loop?.end == null && duration > 1f,
                )
                val start = loop?.start?.let(::fmtTime) ?: "—"
                val end = loop?.end?.let(::fmtTime) ?: "—"
                Text("A  $start     B  $end", color = Accent)
                TextButton(onClick = { playback.setLoopStart(); error = false }) {
                    Text(ui(R.string.nb_loop_start, fmtTime(vm.positionMs)))
                }
                TextButton(enabled = loop != null, onClick = { error = !playback.setLoopEnd() }) {
                    Text(ui(R.string.nb_loop_end, fmtTime(vm.positionMs)))
                }
                if (error) Text(ui(R.string.nb_loop_invalid))
            }
        },
        confirmButton = { TextButton(onClick = close) { Text(ui(R.string.nb_concluir)) } },
        dismissButton = {
            if (loop != null) TextButton(onClick = { playback.clearLoop(); error = false }) {
                Text(ui(R.string.nb_loop_clear))
            }
        },
        containerColor = PanelHi,
    )
}
