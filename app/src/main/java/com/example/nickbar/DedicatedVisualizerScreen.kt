package com.example.nickbar

import androidx.activity.compose.BackHandler
import androidx.compose.animation.Crossfade
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.Image
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.common.util.UnstableApi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/** Expansion lives in its own side rail; no drawing or gesture area is covered. */
@UnstableApi
@Composable
internal fun ExpandableVisualizer(vm: PlayerViewModel, modifier: Modifier, onExpand: () -> Unit) {
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.Top) {
        Visualizer(vm, Modifier.weight(1f).fillMaxHeight())
        val label = ui(R.string.nb_visualizer_fullscreen)
        Box(
            Modifier.size(44.dp).clip(NickDesign.control)
                .background(Panel.copy(alpha = 0.9f)).clickable(role = Role.Button, onClick = onExpand)
                .semantics { contentDescription = label },
            contentAlignment = Alignment.Center,
        ) {
            Canvas(Modifier.size(16.dp)) {
                val a = size.width * 0.15f
                val b = size.width * 0.85f
                val length = size.width * 0.27f
                for (x in listOf(a, b)) for (y in listOf(a, b)) {
                    val dx = if (x == a) length else -length
                    val dy = if (y == a) length else -length
                    drawLine(TextMain, Offset(x, y), Offset(x + dx, y), 1.8.dp.toPx(), StrokeCap.Round)
                    drawLine(TextMain, Offset(x, y), Offset(x, y + dy), 1.8.dp.toPx(), StrokeCap.Round)
                }
            }
        }
    }
}

/** A separate view over the same ExoPlayer, without additional playback or FFT instances. */
@UnstableApi
@Composable
internal fun DedicatedVisualizerScreen(vm: PlayerViewModel, onClose: () -> Unit) {
    var mode by rememberSaveable { mutableStateOf(vm.visualizer) }
    var settings by remember { mutableStateOf(false) }
    var controlsVisible by remember { mutableStateOf(true) }
    var interaction by remember { mutableIntStateOf(0) }
    fun revealControls() {
        controlsVisible = true
        interaction++
    }
    val currentReveal by rememberUpdatedState<() -> Unit> { revealControls() }
    val currentVisibility by rememberUpdatedState(controlsVisible)
    LaunchedEffect(interaction, settings) {
        if (settings) controlsVisible = true
        else {
            delay(3000)
            controlsVisible = false
        }
    }
    val spectrum = vm.spectrum
    val track = vm.current

    // The inline graph is not composed while this screen is visible: only one consumer
    // drains the timestamped FFT queues. Restore the user's inline mode on departure.
    DisposableEffect(spectrum, mode) {
        spectrum.columns.clear()
        spectrum.barFrames.clear()
        spectrum.wantBars = mode == Viz.BARS
        spectrum.wantSpectrogram = mode == Viz.SPECTROGRAM
        PlayerHolder.visualizerShown = true
        spectrum.enabled = PlayerHolder.uiActive
        onDispose {
            spectrum.enabled = false
            PlayerHolder.visualizerShown = false
            spectrum.wantBars = vm.visualizerEnabled && vm.visualizer == Viz.BARS
            spectrum.wantSpectrogram = vm.visualizerEnabled && vm.visualizer == Viz.SPECTROGRAM
            spectrum.columns.clear()
            spectrum.barFrames.clear()
        }
    }
    BackHandler { if (settings) settings = false else onClose() }

    Box(Modifier.fillMaxSize().background(Bg)) {
        if (vm.dedicatedVisualizerArtwork && track != null) VisualizerBackdrop(track)
        Column(
            Modifier.fillMaxSize().safeDrawingPadding().padding(horizontal = 12.dp, vertical = 4.dp)
                .pointerInput(Unit) {
                    // Observe touches on controls without consuming their gestures.
                    awaitEachGesture {
                        awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                        if (currentVisibility) currentReveal()
                    }
                },
        ) {
            AnimatedVisibility(controlsVisible,
                enter = fadeIn(tween(180)) + expandVertically(tween(260)),
                exit = fadeOut(tween(160)) + shrinkVertically(tween(260))) {
                Column {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    val closeLabel = ui(R.string.nb_visualizer_back_player)
                    IconBtn(Ico.BACK, onClose, modifier = Modifier.semantics { contentDescription = closeLabel })
                    Text(
                        ui(R.string.nb_visualizador), Modifier.weight(1f).padding(start = 4.dp),
                        color = TextMain, fontSize = 18.sp, fontWeight = FontWeight.SemiBold,
                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                    Box {
                        val configLabel = ui(R.string.nb_configuracoes)
                        IconBtn(Ico.SETTINGS, { settings = true }, modifier = Modifier.semantics {
                            contentDescription = configLabel
                        })
                        NickBarMenu(expanded = settings, onDismissRequest = { settings = false }) {
                            DropdownMenuItem(
                                text = { Text(ui(R.string.nb_visualizer_artwork)) },
                                onClick = { vm.changeDedicatedVisualizerArtwork(!vm.dedicatedVisualizerArtwork) },
                                trailingIcon = {
                                    Switch(checked = vm.dedicatedVisualizerArtwork,
                                        onCheckedChange = vm::changeDedicatedVisualizerArtwork)
                                },
                            )
                            if (mode == Viz.SPECTROGRAM) DropdownMenuItem(
                                text = {
                                    Text(ui(R.string.nb_escala_do_espectrograma) + ": " +
                                        ui(if (vm.logScale) R.string.nb_logaritmica else R.string.nb_visualizer_full_linear))
                                },
                                onClick = { vm.toggleLogScale(); settings = false },
                            )
                        }
                    }
                }
                Row(
                    Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    for (choice in Viz.entries) {
                        FilterChip(
                            selected = mode == choice,
                            onClick = { mode = choice },
                            label = { Text(ui(if (choice == Viz.BARS) R.string.nb_barras else R.string.nb_espectrograma)) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = PanelHi, containerColor = Panel.copy(alpha = 0.76f),
                                selectedLabelColor = TextMain, labelColor = TextDim,
                            ),
                        )
                    }
                    Spacer(Modifier.weight(1f))
                    if (mode == Viz.BARS) Text("dBFS", color = TextDim, fontSize = 11.sp)
                }
                }
            }
            Box(
                Modifier.fillMaxWidth().weight(1f).padding(top = 2.dp, bottom = 6.dp)
                    .clip(RoundedCornerShape(14.dp)).background(Bg.copy(alpha = 0.28f)),
            ) {
                // Do not crossfade live graph composables: both would consume the same queues.
                if (mode == Viz.BARS) {
                    SpectrumBars(spectrum, Modifier.fillMaxSize(), technical = true,
                        immersive = !controlsVisible, onInteraction = ::revealControls)
                } else {
                    key(vm.logScale) {
                        Spectrogram(
                            spectrum,
                            Modifier.fillMaxSize().graphicsLayer {
                                alpha = if (vm.dedicatedVisualizerArtwork) 0.83f else 1f
                            },
                            onClick = {
                                if (controlsVisible) vm.toggleLogScale()
                                revealControls()
                            },
                        )
                    }
                }
            }
            AnimatedVisibility(controlsVisible,
                enter = fadeIn(tween(180)) + expandVertically(tween(260)),
                exit = fadeOut(tween(160)) + shrinkVertically(tween(260))) {
                BoxWithConstraints(Modifier.fillMaxWidth()) {
                    if (maxWidth >= 520.dp) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            Column(Modifier.weight(1f)) {
                                VisualizerTrackInfo(track)
                                VisualizerSeek(vm)
                            }
                            VisualizerTransport(vm)
                        }
                    } else {
                        Column {
                            VisualizerTrackInfo(track)
                            VisualizerSeek(vm)
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
                                VisualizerTransport(vm)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun VisualizerBackdrop(track: Track) {
    val context = LocalContext.current
    val revision = CoverLoader.revision(track.uri)
    val image by key(track.uri, track.artworkUri, revision) {
        produceState<ImageBitmap?>(null) {
            value = withContext(Dispatchers.IO) {
                runCatching {
                    val bitmap = if (track.artworkUri != null) CoverLoader.loadOnline(track.artworkUri, 720)
                    else if (!track.isOnline) CoverLoader.load(context, track, 720, revision)
                    else null
                    bitmap?.asImageBitmap()
                }.getOrNull()
            }
        }
    }
    Crossfade(image, animationSpec = tween(220), label = "visualizerArtwork") { artwork ->
        Box(Modifier.fillMaxSize()) {
            if (artwork != null) {
                Image(artwork, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                Box(Modifier.fillMaxSize().background(
                    Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.77f),
                        Color.Black.copy(alpha = 0.54f), Color.Black.copy(alpha = 0.85f))),
                ))
            }
        }
    }
}

@Composable
private fun VisualizerTrackInfo(track: Track?) {
    Text(track?.title ?: "—", color = TextMain, fontWeight = FontWeight.SemiBold,
        fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
    if (track != null) Text(track.artist, color = TextDim, fontSize = 12.sp,
        maxLines = 1, overflow = TextOverflow.Ellipsis)
}

@UnstableApi
@Composable
private fun VisualizerSeek(vm: PlayerViewModel) {
    val duration = (vm.onlineDurationMs.takeIf { it > 0 } ?: vm.current?.durationMs ?: 0L)
    if (duration > 0L) {
        SeekBar(vm.positionMs.toFloat() / duration, { vm.seekTo((it * duration).toLong()) }, playing = vm.isPlaying)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(fmtTime(vm.positionMs), fontSize = 11.sp, color = TextDim)
            Text(fmtTime(duration), fontSize = 11.sp, color = TextDim)
        }
    }
}

@UnstableApi
@Composable
private fun VisualizerTransport(vm: PlayerViewModel) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        val prev = ui(R.string.nb_visualizer_prev)
        val next = ui(R.string.nb_visualizer_next)
        val playing = vm.isPlaying || vm.buffering
        val action = ui(if (playing) R.string.nb_visualizer_pause else R.string.nb_visualizer_play)
        IconBtn(Ico.PREV, vm::previous, modifier = Modifier.semantics { contentDescription = prev })
        IconBtn(
            if (playing) Ico.PAUSE else Ico.PLAY, vm::togglePlay,
            modifier = Modifier.clip(CircleShape).background(Accent).semantics { contentDescription = action },
            tint = OnAccentColor, boxSize = 48.dp, iconSize = 25.dp,
        )
        IconBtn(Ico.NEXT, vm::next, modifier = Modifier.semantics { contentDescription = next })
    }
}
