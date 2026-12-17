package com.example.nickbar

import androidx.compose.runtime.DisposableEffect
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.imePadding
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi

@UnstableApi
@Composable
fun LyricsScreen(
    vm: PlayerViewModel,
    isVisible: Boolean,
    onClose: () -> Unit,
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val view = LocalView.current
    DisposableEffect(view, isVisible) {
        val previouslyKeptOn = view.keepScreenOn
        if (isVisible) view.keepScreenOn = true
        onDispose { if (isVisible) view.keepScreenOn = previouslyKeptOn }
    }
    val track = vm.current
    var lines by remember(track?.id) { mutableStateOf<List<LyricLine>>(emptyList()) }
    var loading by remember(track?.id) { mutableStateOf(track != null) }
    var offsetMs by remember(track?.id) {
        mutableLongStateOf(track?.let { LyricsRepository.getOffsetMs(context, it.id) } ?: 0L)
    }
    val listState = rememberLazyListState()
    var plain by remember(track?.id) { mutableStateOf("") }
    var isFromLrclib by remember(track?.id) { mutableStateOf(false) }
    var message by remember(track?.id) { mutableStateOf("") }
    var query by remember(track?.id) { mutableStateOf("") }
    var retry by remember(track?.id) { mutableStateOf(0) }

    var editing by remember(track?.id) { mutableStateOf(false) }
    var draft by remember(track?.id) { mutableStateOf("") }
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    var importId by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf<Long?>(null) }
    val picker = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.OpenDocument()
    ) { uri ->
        val target = track
        if (uri != null && target != null && target.id == importId) scope.launch {
            val text = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                runCatching { context.contentResolver.openInputStream(uri)?.use(::readLrc) }.getOrNull()
            }
            if (vm.current?.id == target.id && !text.isNullOrBlank()) {
                draft = text
                editing = true
            } else if (text.isNullOrBlank()) android.widget.Toast.makeText(context,
                ui(R.string.nb_lrc_error), android.widget.Toast.LENGTH_SHORT).show()
        }
    }
    fun editLyrics() {
        if (track != null) {
            draft = LyricsRepository.getManual(context, track).ifBlank {
                plain.ifBlank { lines.joinToString("\n") { line ->
                    val ms = line.timeMs
                    val stamp = java.lang.String.format(java.util.Locale.ROOT, "[%02d:%02d.%03d]", ms / 60000, (ms / 1000) % 60, ms % 1000)
                    stamp + if (line.parts.isEmpty()) line.text else line.parts.joinToString("") { part ->
                        val pt = part.timeMs
                        java.lang.String.format(java.util.Locale.ROOT, "<%02d:%02d.%03d>", pt / 60000, (pt / 1000) % 60, pt % 1000) + part.text
                    }
                } }
            }
            editing = true
        }
    }
    fun google() {
        if (track == null) return
        val url = android.net.Uri.parse("https://www.google.com/search").buildUpon()
            .appendQueryParameter("q", query.ifBlank { "${track.artist} ${track.title}" } + " lyrics").build()
        try {
            context.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, url))
        } catch (_: android.content.ActivityNotFoundException) {
            android.widget.Toast.makeText(context, ui(R.string.nb_nenhum_navegador_disponivel), android.widget.Toast.LENGTH_SHORT).show()
        }
    }
    var embedded by remember(track?.id) { mutableStateOf<String?>(null) }
    DisposableEffect(vm.player, track?.id) {
        fun update() {
            embedded = if (vm.player.currentMediaItem?.mediaId == track?.mediaId)
                embeddedLyrics(vm.player.currentTracks) else null
        }
        val listener = object : Player.Listener {
            override fun onTracksChanged(tracks: androidx.media3.common.Tracks) = update()
        }
        vm.player.addListener(listener)
        update()
        onDispose { vm.player.removeListener(listener) }
    }
    if (editing && track != null) {
        NickBarDialog(
            onDismissRequest = { editing = false },
            title = { Text(ui(R.string.nb_letra_manual)) },
            text = { Column(Modifier.imePadding().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(ui(R.string.nb_cole_ou_escreva_sua_letra_aceita_lrc_enhanced_lrc_lyricsfile_e_ttml), color = TextDim, fontSize = 13.sp)
                NbTextButton(onClick = { importId = track.id; picker.launch(arrayOf("*/*")) }) { Text(ui(R.string.nb_import_lrc)) }
                NbField(value = draft, onValueChange = { draft = it }, modifier = Modifier.fillMaxWidth().height(220.dp), label = { Text(ui(R.string.nb_letra)) })
                NbTextButton(onClick = { LyricsRepository.saveManual(context, track, ""); editing = false; retry++ }) { Text(ui(R.string.nb_remover_letra_manual)) }
            } },
            confirmButton = { NbTextButton(enabled = draft.isNotBlank(), onClick = {
                LyricsRepository.saveManual(context, track, draft)
                editing = false
                retry++
            }) { Text(ui(R.string.nb_salvar)) } },
            dismissButton = { NbTextButton(onClick = { editing = false }) { Text(ui(R.string.nb_cancelar)) } }
        )
    }

    LaunchedEffect(track?.id, retry, embedded, vm.lyricsFolder) {
        lines = emptyList()
        plain = ""
        isFromLrclib = false
        loading = track != null
        if (track != null) {
            val result = LyricsRepository.load(context, track, embedded, vm.lyricsFolder)
            lines = result.lines
            plain = result.plainText
            isFromLrclib = result.isFromLrclib
            message = result.message
        }
        loading = false
    }

    var lyricPosition by remember(track?.id) { mutableLongStateOf(vm.player.currentPosition) }
    val hasTimedLyrics = lines.isNotEmpty()
    if (hasTimedLyrics) {
        DisposableEffect(vm.player, track?.id) {
            val listener = object : Player.Listener {
                override fun onPositionDiscontinuity(
                    oldPosition: Player.PositionInfo,
                    newPosition: Player.PositionInfo,
                    reason: Int,
                ) {
                    lyricPosition = newPosition.positionMs
                }
            }
            vm.player.addListener(listener)
            onDispose { vm.player.removeListener(listener) }
        }
        LaunchedEffect(vm.player, track?.id, vm.isPlaying) {
            lyricPosition = vm.player.currentPosition
            if (vm.isPlaying) {
                while (true) {
                    withFrameNanos { lyricPosition = vm.player.currentPosition }
                }
            }
        }
    }
    val active by remember(lines, offsetMs, track?.id) {
        derivedStateOf {
            lines.indexOfLast { it.timeMs <= lyricPosition + offsetMs }
        }
    }

    var controlsVisible by remember { mutableStateOf(true) }
    var interaction by remember { mutableStateOf(0) }
    val canHideControls = (lines.isNotEmpty() || plain.isNotBlank()) && !editing
    LaunchedEffect(canHideControls, interaction, track?.id) {
        if (canHideControls) {
            delay(5000)
            controlsVisible = false
        } else {
            controlsVisible = true
        }
    }
    fun revealControls() {
        controlsVisible = true
        interaction++
    }
    BackHandler(enabled = isVisible, onBack = onClose)

    Box(
        Modifier
            .fillMaxSize()
            .background(Bg)
            .themeBackdrop(visible = isVisible)
            .pointerInput(Unit) { detectTapGestures(onTap = { revealControls() }) }
            .statusBarsPadding()
            .navigationBarsPadding()
            .imePadding(),
    ) {
        Column(Modifier.fillMaxSize()) {
            AnimatedVisibility(controlsVisible, enter = fadeIn(), exit = fadeOut()) {
                Column {
                    Box(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp)) {
                        Text(
                            ui(R.string.nb_letra),
                            color = TextMain,
                            fontSize = 22.sp,
                            fontWeight = FontWeight.Bold,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.align(Alignment.Center),
                        )
                        NbTextButton(onClick = onClose, modifier = Modifier.align(Alignment.CenterStart)) {
                            Text(ui(R.string.nb_voltar_back), color = TextMain, fontSize = 15.sp)
                        }
                    }
                    if (track != null) {
                        Row(
                            Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
                            horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            NbTextButton(
                                onClick = {
                                    revealControls()
                                    offsetMs = (offsetMs - 100L).coerceIn(-30_000L, 30_000L)
                                    LyricsRepository.saveOffsetMs(context, track.id, offsetMs)
                                },
                            ) { Text("−0,1s", color = Accent) }
                            Text(
                                "${if (offsetMs >= 0) "+" else ""}${offsetMs / 1000.0}s",
                                color = TextMain,
                                fontSize = 17.sp,
                                fontWeight = FontWeight.SemiBold,
                                textAlign = TextAlign.Center,
                            )
                            NbTextButton(
                                onClick = {
                                    revealControls()
                                    offsetMs = (offsetMs + 100L).coerceIn(-30_000L, 30_000L)
                                    LyricsRepository.saveOffsetMs(context, track.id, offsetMs)
                                },
                            ) { Text("+0,1s", color = Accent) }
                        }

                        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            NbTextButton(onClick = { google() }, modifier = Modifier.weight(1f)) { Text(ui(R.string.nb_pesquisar_no_google), color = Accent, textAlign = TextAlign.Center) }
                            NbTextButton(onClick = { editLyrics() }, modifier = Modifier.weight(1f)) { Text(ui(R.string.nb_editar_letra), color = Accent, textAlign = TextAlign.Center) }
                        }
                    }
                }
            }
            if (track == null) {
                Text(ui(R.string.nb_nenhuma_musica_tocando), color = TextDim, modifier = Modifier.padding(24.dp))
            } else if (loading) {
                Text(
                    ui(R.string.nb_buscando_letra),
                    color = TextDim,
                    modifier = Modifier.fillMaxWidth().padding(32.dp),
                )
            } else if (plain.isNotBlank()) {
                LazyColumn(Modifier.weight(1f).fillMaxWidth().padding(20.dp)) {
                    item { Text(ui(R.string.nb_letra_sem_sincronizacao), color = TextDim, fontSize = 14.sp, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth()) }
                    itemsIndexed(plain.lines()) { _, line ->
                        Text(
                            line, color = TextMain, fontSize = 23.sp, textAlign = TextAlign.Center,
                            modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
                        )
                    }
                }
            } else if (lines.isEmpty()) {
                Column(
                    Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(message.ifBlank { ui(R.string.nb_letra_nao_encontrada) }, color = TextMain, fontSize = 18.sp)
                    Spacer(Modifier.height(8.dp))
                    Text(
                        ui(R.string.nb_coloque_um_lrc_com_o_mesmo_nome_da_musica_na_pasta_ou_adicione_a_letra),
                        color = TextDim,
                        fontSize = 13.sp,
                    )
                    NbField(value = query, onValueChange = { query = it }, label = { Text(ui(R.string.nb_artista_e_titulo)) }, singleLine = true)
                    NbTextButton(onClick = { google() }) { Text(ui(R.string.nb_pesquisar_no_google), color = Accent) }
                }
            } else {
                BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
                    val verticalPadding = maxHeight / 2
                    val viewport = with(LocalDensity.current) { maxHeight.roundToPx() }
                    LaunchedEffect(active, lines, viewport) {
                        if (active !in lines.indices || viewport <= 0) return@LaunchedEffect
                        listState.animateScrollToItem(active)
                        val item = snapshotFlow {
                            listState.layoutInfo.visibleItemsInfo.firstOrNull { it.index == active }
                        }.first { it != null } ?: return@LaunchedEffect
                        val info = listState.layoutInfo
                        val center = (info.viewportStartOffset + info.viewportEndOffset) / 2f
                        listState.animateScrollBy(item.offset + item.size / 2f - center)
                    }
                    LazyColumn(
                        state = listState,
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = androidx.compose.foundation.layout.PaddingValues(
                            vertical = verticalPadding, horizontal = 20.dp,
                        ),
                    ) {
                        itemsIndexed(lines) { index, line ->
                            val isCurrent = index == active
                            val alpha = if (index < active) 0.55f else 0.42f

                            Column(
                                Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        if (controlsVisible) vm.seekTo((line.timeMs - offsetMs).coerceAtLeast(0L))
                                        revealControls()
                                    }
                                    .padding(vertical = 10.dp),
                            ) {
                                if (isCurrent) {
                                    val next = lines.getOrNull(index + 1)?.timeMs ?: line.timeMs + 4000L
                                    GlowingLyricLine(line, next) { lyricPosition + offsetMs }
                                } else {
                                    Text(
                                        line.text,
                                        color = TextMain.copy(alpha = alpha),
                                        fontSize = 20.sp,
                                        lineHeight = 29.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        textAlign = TextAlign.Center,
                                        modifier = Modifier.fillMaxWidth(),
                                    )
                                }
                            }
                        }
                    }
                }
            }
            if (!loading && isFromLrclib) {
                Text(
                    ui(R.string.nb_lyrics_lrclib_credit),
                    color = TextDim,
                    fontSize = 11.sp,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                )
            }
        }
    }
}
