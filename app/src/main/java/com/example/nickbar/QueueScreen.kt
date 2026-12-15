package com.example.nickbar

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.common.util.UnstableApi
import kotlin.math.abs

/** A fila fica sobre o player e pode ser fechada arrastando o painel para baixo. */
@OptIn(ExperimentalMaterial3Api::class)
@UnstableApi
@Composable
fun QueueScreen(vm: PlayerViewModel, onClose: () -> Unit) {
    val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val height = LocalConfiguration.current.screenHeightDp
    var adding by rememberSaveable { mutableStateOf(false) }
    ModalBottomSheet(
        onDismissRequest = onClose,
        sheetState = sheet,
        shape = RoundedCornerShape(topStart = 26.dp, topEnd = 26.dp),
        containerColor = Panel,
        contentColor = TextMain,
        dragHandle = { BottomSheetDefaults.DragHandle(color = TextDim.copy(alpha = 0.68f)) },
    ) {
        BackHandler(enabled = adding) { adding = false }
        Column(
            Modifier.fillMaxWidth().height((height * if (height < 480) 0.79f else 0.66f).dp)
                .themeBackdrop()
                .padding(horizontal = 12.dp),
        ) {
            if (adding) QueuePicker(vm.tracks, onBack = { adding = false }) {
                vm.addToQueue(it)
                adding = false
            } else QueueContents(vm, add = { adding = true }, onClose = onClose)
        }
    }
}

@UnstableApi
@Composable
private fun ColumnScope.QueueContents(vm: PlayerViewModel, add: () -> Unit, onClose: () -> Unit) {
    val queue = vm.queue
    val current = vm.currentIndex
    val localIds = remember(queue) { queue.filterNot(Track::isOnline).map(Track::id).distinct() }
    var playlistSnapshot by rememberSaveable { mutableStateOf<LongArray?>(null) }
    var skippedOnline by rememberSaveable { mutableStateOf(false) }
    playlistSnapshot?.let { snapshot ->
        PlaylistEditor(vm, initialTracks = snapshot.toList(), fromQueue = true, skippedOnline = skippedOnline,
            dismiss = { playlistSnapshot = null })
    }
    val listState = rememberLazyListState(initialFirstVisibleItemIndex = current.coerceAtLeast(0))
    val keys = remember(queue) {
        val occurrences = mutableMapOf<Long, Int>()
        queue.map {
            val count = occurrences.getOrDefault(it.id, 0)
            occurrences[it.id] = count + 1
            "${it.id}/$count"
        }
    }
    var selecting by rememberSaveable { mutableStateOf(false) }
    var selected by remember(queue) { mutableStateOf(emptySet<Int>()) }
    var dragTarget by remember(queue) { mutableStateOf<Int?>(null) }
    fun doneSelecting() {
        selecting = false
        selected = emptySet()
    }
    BackHandler(enabled = selecting, onBack = ::doneSelecting)
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(start = 4.dp)) {
            Text(ui(R.string.nb_fila_de_reproducao), fontSize = 19.sp, fontWeight = FontWeight.Bold)
            val summary = when {
                selecting -> ui(R.string.nb_queue_selected, selected.size)
                current in queue.indices -> ui(R.string.nb_queue_position, current + 1, queue.size)
                else -> ui(R.string.nb_1_s_musicas, queue.size)
            }
            Text(summary, color = TextDim, fontSize = 12.sp)
        }
        if (selecting) {
            TextButton(enabled = selected.isNotEmpty(), onClick = {
                selected.sortedDescending().forEach(vm::removeFromQueue)
                doneSelecting()
            }) { Text(ui(R.string.nb_remover)) }
            QueueIcon(Ico.CLOSE, ui(R.string.nb_cancelar), ::doneSelecting)
        } else {
            QueueIcon(Ico.PLUS, ui(R.string.nb_adicionar_a_fila), add)
            if (queue.isNotEmpty()) QueueIcon(Ico.CHECK, ui(R.string.nb_queue_select)) { selecting = true }
            QueueMenuButton { dismiss ->
                DropdownMenuItem(
                    text = { Text(ui(R.string.nb_queue_save_playlist)) },
                    enabled = localIds.isNotEmpty(),
                    onClick = {
                        skippedOnline = queue.any(Track::isOnline)
                        playlistSnapshot = localIds.toLongArray()
                        dismiss()
                    },
                )
                DropdownMenuItem(
                    text = { Text(ui(R.string.nb_limpar_proximas)) },
                    enabled = current >= 0 && current < queue.lastIndex,
                    onClick = { dismiss(); vm.clearUpcoming() },
                )
            }
        }
    }
    HorizontalDivider(Modifier.padding(top = 8.dp, bottom = 5.dp), color = PanelHi)
    if (queue.isEmpty()) {
        Hint(ui(R.string.nb_a_fila_esta_vazia))
        return
    }
    LazyColumn(Modifier.weight(1f), state = listState, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        itemsIndexed(queue, key = { index, _ -> keys[index] }) { index, track ->
            val active = index == current
            val upcoming = index > current && current >= 0
            val tint = if (active) Accent else TextMain
            Row(
                Modifier.animateItem().fillMaxWidth().heightIn(min = 64.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(if (active || dragTarget == index) PanelHi else Panel)
                    .clickable {
                        if (selecting) selected = if (index in selected) selected - index else selected + index
                        else if (active) vm.togglePlay() else vm.playQueueIndex(index)
                    }
                    .padding(start = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (selecting) Checkbox(checked = index in selected, onCheckedChange = null,
                    modifier = Modifier.padding(end = 8.dp))
                Cover(track, 48.dp, cornerRadius = 10.dp)
                Column(Modifier.weight(1f).padding(horizontal = 9.dp, vertical = 6.dp)) {
                    Text(track.title, color = tint, fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(
                        if (active) ui(R.string.nb_tocando_agora)
                        else "${fmtTime(track.durationMs)} · ${track.artist}",
                        color = if (active) Accent else TextDim, fontSize = 12.sp,
                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                }
                if (!selecting) {
                    if (active) PlayerIcon(if (vm.isPlaying) Ico.PAUSE else Ico.PLAY, Accent, Modifier.size(19.dp))
                    else QueueIcon(Ico.CLOSE, ui(R.string.nb_remover_da_fila)) { vm.removeFromQueue(index) }
                    val handle = if (upcoming) Modifier.pointerInput(keys[index], queue, current) {
                        var distance = 0f
                        var middle = 0f
                        detectDragGestures(
                            onDragStart = {
                                distance = 0f
                                val item = listState.layoutInfo.visibleItemsInfo.firstOrNull { it.index == index }
                                middle = item?.let { it.offset + it.size / 2f } ?: 0f
                                dragTarget = index
                            },
                            onDragEnd = {
                                val target = dragTarget
                                dragTarget = null
                                if (target != null && vm.queue == queue && vm.currentIndex == current) {
                                    vm.moveQueueItem(index, target)
                                }
                            },
                            onDragCancel = { dragTarget = null },
                        ) { change, amount ->
                            change.consume()
                            distance += amount.y
                            dragTarget = listState.layoutInfo.visibleItemsInfo
                                .filter { it.index > current }
                                .minByOrNull { abs(it.offset + it.size / 2f - middle - distance) }?.index
                        }
                    } else Modifier
                    QueueMenuButton(
                        icon = if (upcoming) Ico.HANDLE else Ico.MORE,
                        label = ui(if (upcoming) R.string.nb_queue_reorder else R.string.nb_opcoes_da_musica),
                        modifier = handle,
                    ) { dismiss ->
                        if (!active) DropdownMenuItem(text = { Text(ui(R.string.nb_tocar_a_seguir)) },
                            onClick = { dismiss(); vm.moveToNext(index) })
                        if (upcoming && index > current + 1) DropdownMenuItem(text = { Text(ui(R.string.nb_queue_up)) },
                            onClick = { dismiss(); vm.moveQueueItem(index, index - 1) })
                        if (upcoming && index < queue.lastIndex) DropdownMenuItem(text = { Text(ui(R.string.nb_queue_down)) },
                            onClick = { dismiss(); vm.moveQueueItem(index, index + 1) })
                        DropdownMenuItem(text = { Text(ui(R.string.nb_editar_etiquetas)) },
                            onClick = { dismiss(); onClose(); vm.tagTarget = track })
                        DropdownMenuItem(text = { Text(ui(R.string.nb_excluir_do_dispositivo)) },
                            onClick = { dismiss(); onClose(); vm.deleteTargets = listOf(track) })
                        DropdownMenuItem(text = { Text(ui(R.string.nb_remover_da_fila)) },
                            onClick = { dismiss(); vm.removeFromQueue(index) })
                    }
                }
            }
        }
    }
}

@Composable
private fun ColumnScope.QueuePicker(library: List<Track>, onBack: () -> Unit, onAdd: (List<Track>) -> Unit) {
    var query by rememberSaveable { mutableStateOf("") }
    var selected by remember { mutableStateOf(emptyList<Long>()) }
    val visible = remember(library, query) {
        val term = fold(query.trim())
        if (term.isBlank()) library else library.filter { term in it.searchKey }
    }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        QueueIcon(Ico.BACK, ui(R.string.nb_voltar), onBack)
        Text(ui(R.string.nb_adicionar_a_fila), modifier = Modifier.weight(1f), fontWeight = FontWeight.Bold)
        TextButton(enabled = selected.isNotEmpty(), onClick = {
            val byId = library.associateBy(Track::id)
            onAdd(selected.mapNotNull(byId::get))
        }) { Text(ui(R.string.nb_queue_add_selected, selected.size)) }
    }
    OutlinedTextField(query, { query = it }, modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
        singleLine = true, label = { Text(ui(R.string.nb_buscar)) })
    if (visible.isEmpty()) Hint(ui(R.string.nb_nada_encontrado))
    LazyColumn(Modifier.weight(1f)) {
        items(visible, key = Track::id) { track ->
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).clickable {
                    selected = if (track.id in selected) selected - track.id else selected + track.id
                }.padding(horizontal = 8.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Cover(track, 42.dp)
                Column(Modifier.weight(1f).padding(horizontal = 10.dp)) {
                    Text(track.title, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(track.artist, color = TextDim, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Checkbox(checked = track.id in selected, onCheckedChange = null)
            }
        }
    }
}

@Composable
private fun QueueIcon(icon: Ico, label: String, onClick: () -> Unit) {
    IconBtn(icon, onClick, Modifier.semantics { contentDescription = label }, tint = Accent, boxSize = 48.dp, iconSize = 20.dp)
}

@Composable
private fun QueueMenuButton(
    icon: Ico = Ico.MORE,
    label: String = ui(R.string.nb_opcoes_da_musica),
    modifier: Modifier = Modifier,
    content: @Composable (() -> Unit) -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    Box(modifier) {
        QueueIcon(icon, label) { open = true }
        NickBarMenu(expanded = open, onDismissRequest = { open = false }) {
            content { open = false }
        }
    }
}
