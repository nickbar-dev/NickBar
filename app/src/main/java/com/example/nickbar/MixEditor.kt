package com.example.nickbar

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleEventObserver
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.graphics.Color
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.sp
import androidx.activity.compose.BackHandler
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import kotlinx.coroutines.delay
import kotlin.math.roundToLong

internal fun mixTime(ms: Long) = "${fmtTime(ms)}.${(ms / 100) % 10}"

/**
 * An in-progress editor is owned by the activity ViewModel, not a Dialog or a
 * lazy list item. Rotation rebuilds the view but keeps the same draft.
 * Preview is deliberately view-local: it stops when the old activity leaves.
 */
internal class MixEditorSession(
    val playlistId: String, val from: Track, val to: Track,
    saved: MixPlan?, legacySeconds: Int,
) {
    val outDuration = from.durationMs.coerceAtLeast(1L)
    val inDuration = to.durationMs.coerceAtLeast(1L)
    val maxLength = minOf(60_000L, outDuration, (inDuration - 1).coerceAtLeast(1L))
    val minLength = minOf(500L, maxLength)
    val length = mutableLongStateOf((saved?.overlapMs ?: (legacySeconds * 1000L)).coerceIn(minLength, maxLength))
    val end = mutableLongStateOf((saved?.endMs ?: outDuration).coerceIn(length.longValue, outDuration))
    val cue = mutableLongStateOf((saved?.incomingMs ?: 0L).coerceIn(0L, (inDuration - length.longValue - 1).coerceAtLeast(0L)))
    val curve = mutableStateOf(saved?.curve ?: MixCurve.EQUAL_POWER)
    val eq = mutableStateOf(saved?.eq ?: MixEq.NONE)
    val filter = mutableStateOf(saved?.filter ?: MixFilter.NONE)
    val tab = mutableIntStateOf(0)
    val suggestedPlan = mutableStateOf<MixPlan?>(null)
    val suggestedWithGrid = mutableStateOf(false)
    val showFine = mutableStateOf(false)
    val showOverview = mutableStateOf(false)
    val snap = mutableStateOf(false)
    val octaveA = mutableIntStateOf(saved?.outOctave?.coerceIn(-1, 1) ?: 0)
    val octaveB = mutableIntStateOf(saved?.inOctave?.coerceIn(-1, 1) ?: 0)
}

@OptIn(ExperimentalLayoutApi::class)
@UnstableApi
@Composable
internal fun MixEditor(
    session: MixEditorSession,
    pauseMain: () -> Unit, onSave: (MixPlan?) -> Unit, close: () -> Unit,
) {
    BackHandler(onBack = close)
    val context = LocalContext.current
    val from = session.from
    val to = session.to
    val outDuration = session.outDuration
    val inDuration = session.inDuration
    val maxLength = session.maxLength
    val minLength = session.minLength
    var length by session.length
    var end by session.end
    var cue by session.cue
    var curve by session.curve
    var eq by session.eq
    var filter by session.filter
    var tab by session.tab
    var suggestedPlan by session.suggestedPlan
    var suggestedWithGrid by session.suggestedWithGrid
    var showFine by session.showFine
    var showOverview by session.showOverview
    var snap by session.snap
    var octaveA by session.octaveA
    var octaveB by session.octaveB
    val plan = MixPlan(length, end, cue, curve, eq, filter, octaveA, octaveB)
    LaunchedEffect(plan) { if (suggestedPlan != null && suggestedPlan != plan) suggestedPlan = null }
    val valid = !from.isOnline && !to.isOnline && maxLength >= 500L && plan.bounds(outDuration, inDuration, 1f) != null
    val analysisA by produceState<MixAnalysis?>(null, from) {
        value = analyzeMixTrack(context, from) ?: MixAnalysis(FloatArray(0), FloatArray(0), FloatArray(0), FloatArray(0), null)
    }
    val analysisB by produceState<MixAnalysis?>(null, to) {
        value = analyzeMixTrack(context, to) ?: MixAnalysis(FloatArray(0), FloatArray(0), FloatArray(0), FloatArray(0), null)
    }
    fun adjusted(grid: MixBeatGrid?, octave: Int) = grid?.let { it.copy(bpm = it.bpm * when (octave) { -1 -> .5f; 1 -> 2f; else -> 1f }) }
    val gridA = adjusted(analysisA?.grid, octaveA)
    val gridB = adjusted(analysisB?.grid, octaveB)
    fun setEnd(value: Long) {
        val start = value - length
        end = ((if (snap) gridA?.snapWithin(start, 0L, outDuration - length) ?: start else start) + length).coerceIn(length, outDuration)
    }
    fun setCue(value: Long) {
        cue = (if (snap) gridB?.snapWithin(value, 0L, (inDuration - length - 1).coerceAtLeast(0L)) ?: value else value).coerceIn(0, (inDuration - length - 1).coerceAtLeast(0L))
    }
    fun setLength(value: Long) {
        length = value.coerceIn(minLength, maxLength)
        setEnd(end)
        setCue(cue)
    }
    var preview by remember { mutableStateOf(false) }
    var previewProgress by remember { mutableStateOf<Float?>(null) }
    var previewError by remember { mutableStateOf(false) }
    DisposableEffect(context) {
        val lifecycle = (context as? LifecycleOwner)?.lifecycle
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) preview = false
        }
        lifecycle?.addObserver(observer)
        onDispose { lifecycle?.removeObserver(observer) }
    }
    LaunchedEffect(preview) {
        if (!preview) { previewProgress = null; return@LaunchedEffect }
        pauseMain()
        previewError = false
        val range = plan.bounds(outDuration, inDuration, 1f) ?: run { preview = false; return@LaunchedEffect }
        val previewTone = MixAudioProcessor()
        val p = ExoPlayer.Builder(context.applicationContext, mixRenderers(context.applicationContext, previewTone)).build()
        val mixing = Crossfade(context.applicationContext, p, { _, _ -> plan }, { false }, { true },
            attachEqualizer = false, primaryTone = previewTone)
        try {
            p.setAudioAttributes(AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).build(), true)
            p.setMediaItems(listOf(from.toMediaItem(), to.toMediaItem()), 0, (range.start - 1500).coerceAtLeast(0L))
            p.prepare()
            p.play()
            val deadline = android.os.SystemClock.elapsedRealtime() + range.length + 15_000L
            while (p.playWhenReady && p.playerError == null && p.playbackState != Player.STATE_ENDED &&
                android.os.SystemClock.elapsedRealtime() < deadline &&
                (p.currentMediaItemIndex == 0 || p.currentPosition < range.cue + range.length + 1500L)) {
                previewProgress = if (p.currentMediaItemIndex == 0) range.fraction(p.currentPosition) else 1f
                delay(30L)
            }
            previewError = p.playerError != null || p.currentMediaItemIndex == 0 && p.playWhenReady
        } finally {
            mixing.release()
            p.release()
            preview = false
            previewProgress = null
        }
    }
    val editable = valid && !preview
    val range = plan.bounds(outDuration, inDuration, 1f)
    val timeline: @Composable ColumnScope.(androidx.compose.ui.unit.Dp) -> Unit = { regionHeight ->
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            MixTrack(from, ui(R.string.nb_mix_outgoing), gridA, Modifier.weight(1f))
            MixTrack(to, ui(R.string.nb_mix_incoming), gridB, Modifier.weight(1f))
        }
        MixCurveLegend(tab) { tab = it }
        if (range != null) {
            MixRegion(analysisA?.copy(grid = gridA), analysisB?.copy(grid = gridB), outDuration, inDuration, range, previewProgress, tab, editable, regionHeight,
                onMove = { incoming, target -> if (incoming) setCue(target) else setEnd(target) })
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(mixTime(range.start) + " – " + mixTime(range.end), color = TextDim, fontSize = 11.sp)
                Text(mixTime(range.cue) + " – " + mixTime(range.cue + range.length), color = TextDim, fontSize = 11.sp)
            }
        }
        MixDurationPicker(length, gridA, minLength, maxLength, editable) {
            setLength(it)
            suggestedPlan = null
        }
        NbTextButton(onClick = { showOverview = !showOverview }, modifier = Modifier.fillMaxWidth()) {
            Text(ui(if (showOverview) R.string.nb_mix_hide_overview else R.string.nb_mix_show_overview),
                textAlign = TextAlign.Center)
        }
        AnimatedVisibility(showOverview, enter = fadeIn(), exit = fadeOut()) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(ui(R.string.nb_mix_outgoing), color = TextDim, fontSize = 11.sp)
                MixOverview(analysisA?.peak, outDuration, end - length, end, editable, ::setEnd)
                Text(ui(R.string.nb_mix_incoming), color = TextDim, fontSize = 11.sp)
                MixOverview(analysisB?.peak, inDuration, cue, cue + length, editable, ::setCue)
            }
        }
        if (analysisA == null || analysisB == null)
            Text(ui(R.string.nb_mix_loading), color = TextDim, fontSize = 11.sp)
        if (gridA != null && gridB != null && kotlin.math.abs(gridA.bpm - gridB.bpm) > 1f)
            Text(ui(R.string.nb_mix_tempo_note), color = TextDim, fontSize = 11.sp)
    }
    val controls: @Composable ColumnScope.() -> Unit = {
        Text(ui(R.string.nb_mix_presets), color = TextMain, fontWeight = FontWeight.SemiBold)
        val analyzing = analysisA == null || analysisB == null
        NbButton(
            onClick = {
                val compatible = gridA != null && gridB != null &&
                    kotlin.math.abs(gridA.bpm - gridB.bpm) / gridA.bpm <= .025f
                val suggested = if (compatible) gridA?.barLength(8) ?: 5000L else 5000L
                length = suggested.coerceIn(minLength, maxLength)
                snap = compatible
                setEnd(outDuration)
                setCue(0L)
                curve = MixCurve.EQUAL_POWER
                eq = if (compatible) MixEq.BASS_CENTER else MixEq.NONE
                filter = MixFilter.NONE
                tab = 0
                suggestedWithGrid = compatible
                suggestedPlan = MixPlan(length, end, cue, curve, eq, filter, octaveA, octaveB)
            },
            modifier = Modifier.fillMaxWidth(),
            enabled = editable && !analyzing,
        ) { Text(ui(if (analyzing) R.string.nb_mix_loading else R.string.nb_mix_suggest)) }
        if (suggestedPlan == plan) {
            Column(Modifier.fillMaxWidth().clip(NickDesign.control).background(PanelHi).padding(10.dp)
                .semantics { liveRegion = LiveRegionMode.Polite }, verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(ui(R.string.nb_mix_suggest_applied, mixTime(length)), color = Accent, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                Text(ui(if (suggestedWithGrid && snap) R.string.nb_mix_suggest_grid else R.string.nb_mix_suggest_standard),
                    color = TextDim, fontSize = 12.sp)
                Text(ui(curveLabel(curve)) + " · " + ui(eqLabel(eq)) + " · " + ui(filterLabel(filter)),
                    color = TextMain, fontSize = 12.sp)
            }
        }
        val presets = listOf(
            R.string.nb_mix_preset_blend to Triple(MixCurve.EQUAL_POWER, MixEq.BASS_CENTER, MixFilter.NONE),
            R.string.nb_mix_preset_rise to Triple(MixCurve.FADE_IN_CUT, MixEq.BASS_END, MixFilter.HIGH_PASS_OUT),
            R.string.nb_mix_preset_melt to Triple(MixCurve.SMOOTH, MixEq.THREE_BAND, MixFilter.NONE),
            R.string.nb_mix_preset_cut to Triple(MixCurve.CENTER_CUT, MixEq.BASS_CENTER, MixFilter.NONE),
        )
        for (pair in presets.chunked(2)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                for ((label, option) in pair) {
                    MixChoice(ui(label), Triple(curve, eq, filter) == option, editable, Modifier.weight(1f)) {
                        suggestedPlan = null
                        curve = option.first; eq = option.second; filter = option.third
                    }
                }
            }
        }
        Column(Modifier.fillMaxWidth().clip(NickDesign.control).background(PanelHi.copy(alpha = .5f)).padding(8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)) {
            MixSetting(ui(R.string.nb_mix_volume_short), 0, tab, MixCurve.entries.toList(), curve, editable, ::curveLabel,
                { tab = 0 }) { curve = it; suggestedPlan = null }
            MixSetting(ui(R.string.nb_mix_eq), 1, tab, MixEq.entries.toList(), eq, editable, ::eqLabel,
                { tab = 1 }) { eq = it; suggestedPlan = null }
            MixSetting(ui(R.string.nb_mix_filter), 2, tab, MixFilter.entries.toList(), filter, editable, ::filterLabel,
                { tab = 2 }) { filter = it; suggestedPlan = null }
        }
        if (gridA != null) Text(ui(R.string.nb_mix_meter_note), color = TextDim, fontSize = 11.sp)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(ui(R.string.nb_mix_snap), color = TextMain, modifier = Modifier.weight(1f))
            androidx.compose.material3.Switch(checked = snap, enabled = editable && gridA != null && gridB != null,
                onCheckedChange = { suggestedPlan = null; snap = it; if (it) { setEnd(end); setCue(cue) } })
        }
        NbTextButton({ showFine = !showFine }) {
            Text(ui(if (showFine) R.string.nb_mix_hide_fine else R.string.nb_mix_show_fine))
        }
        if (showFine) {
            if (gridA != null || gridB != null) {
                Text(ui(R.string.nb_mix_octave_note), color = TextDim, fontSize = 11.sp)
                if (gridA != null) MixOctave(ui(R.string.nb_mix_outgoing), octaveA, editable) {
                    octaveA = it
                    if (snap) snap = false
                }
                if (gridB != null) MixOctave(ui(R.string.nb_mix_incoming), octaveB, editable) {
                    octaveB = it
                    if (snap) snap = false
                }
            }
            MixPosition(ui(R.string.nb_mix_exit), end, length, outDuration, editable) { end = it }
            MixPosition(ui(R.string.nb_mix_entry), cue, 0, (inDuration - length - 1).coerceAtLeast(0L), editable) { cue = it }
            MixPosition(ui(R.string.nb_mix_overlap), length, minLength, maxLength, editable) { setLength(it) }
            NbTextButton(onClick = { onSave(null) }, enabled = !preview) { Text(ui(R.string.nb_usar_ajuste_global)) }
            NbTextButton(onClick = { onSave(MixPlan(0L, outDuration)) }, enabled = !preview) { Text(ui(R.string.nb_mix_no_mix)) }
        }
        if (!valid) Text(ui(R.string.nb_mix_unavailable), color = TextDim)
        if (previewError) Text(ui(R.string.nb_mix_preview_error), color = TextDim)
    }
    // Render at the activity root, outside Scaffold and all Dialog windows. This
    // fixes devices that dispatch zero/stale navigation insets to dialogs.
    val view = LocalView.current
    val density = LocalDensity.current
    val direction = LocalLayoutDirection.current
    val compose = WindowInsets.safeDrawing.union(WindowInsets.systemGestures).asPaddingValues()
    val rootInsets = ViewCompat.getRootWindowInsets(view)
    val native = rootInsets?.getInsetsIgnoringVisibility(
        WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
    val nav = rootInsets?.getInsetsIgnoringVisibility(WindowInsetsCompat.Type.navigationBars())
    val composeNav = WindowInsets.navigationBars.asPaddingValues()
    val safe = with(density) {
        val ltr = direction == androidx.compose.ui.unit.LayoutDirection.Ltr
        val start = maxOf(compose.calculateStartPadding(direction),
            (if (ltr) native?.left else native?.right)?.toDp() ?: 0.dp)
        val endPadding = maxOf(compose.calculateEndPadding(direction),
            (if (ltr) native?.right else native?.left)?.toDp() ?: 0.dp)
        // Reserve a full three-button navigation bar even when an OEM reports 0.
        // If the navigation bar is on the side, the side inset already protects it.
        val sideNav = maxOf(composeNav.calculateStartPadding(direction),
            composeNav.calculateEndPadding(direction), (nav?.left ?: 0).toDp(), (nav?.right ?: 0).toDp()) >= 32.dp
        val minBottom = if (sideNav) 16.dp else 48.dp
        PaddingValues(
            start = start, end = endPadding,
            top = maxOf(compose.calculateTopPadding(), native?.top?.toDp() ?: 0.dp, 24.dp),
            bottom = maxOf(compose.calculateBottomPadding(), native?.bottom?.toDp() ?: 0.dp, minBottom),
        )
    }
    Column(Modifier.fillMaxSize().background(Bg).padding(safe).padding(horizontal = 10.dp, vertical = 8.dp)
        .clip(NickDesign.dialog).background(Panel).padding(10.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(ui(R.string.nb_mix_editor), color = TextMain, fontSize = 20.sp,
                fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
            NbTextButton(onClick = close) { Text(ui(R.string.nb_fechar)) }
        }
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
            val wide = maxWidth >= 560.dp && maxWidth > maxHeight
            val graphHeight = if (wide) (maxHeight - 76.dp).coerceIn(200.dp, 440.dp)
                else (maxHeight * .56f).coerceIn(270.dp, 460.dp)
            if (wide) {
                Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    Column(Modifier.weight(1.15f).verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            timeline(graphHeight)
                        }
                    Column(Modifier.weight(1f).verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(8.dp), content = controls)
                }
            } else Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)) { timeline(graphHeight); controls() }
        }
        // Fixed footer: never part of the scrolling content.
        Row(Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            NbOutlinedButton({ preview = !preview }, Modifier.weight(1f), valid) {
                Text(ui(if (preview) R.string.nb_mix_stop else R.string.nb_mix_preview), textAlign = TextAlign.Center)
            }
            NbButton({ onSave(plan) }, Modifier.weight(1f), editable) { Text(ui(R.string.nb_salvar), textAlign = TextAlign.Center) }
        }
    }
}

// Stable automation colors are independent of the user's accent. Stroke patterns
// keep coincident paths distinguishable, including for neutral EQ/filter values.
private val MixVolumeColor = Color(0xffbf96ff)
private val MixEqColor = Color(0xffffd55c)
private val MixFilterColor = Color(0xff65c9ff)
private fun mixLineColor(index: Int) = when (index) {
    1 -> MixEqColor
    2 -> MixFilterColor
    else -> MixVolumeColor
}

@Composable
private fun MixTrack(track: Track, label: String, grid: MixBeatGrid?, modifier: Modifier = Modifier) {
    Column(modifier) {
        Text(label, color = TextDim, fontSize = 10.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(track.title, color = TextMain, fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
            maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(listOfNotNull(track.artist.takeIf { it.isNotBlank() },
            grid?.let { "${kotlin.math.round(it.bpm).toInt()} BPM" }).joinToString(" · "),
            color = TextDim, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun MixCurveLegend(active: Int, focus: (Int) -> Unit) {
    val labels = listOf(R.string.nb_mix_volume_short, R.string.nb_mix_eq, R.string.nb_mix_filter)
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        labels.forEachIndexed { index, id ->
            val color = mixLineColor(index)
            Row(Modifier.weight(1f).clip(NickDesign.control)
                .background(if (active == index) PanelHi else Color.Transparent)
                .border(1.dp, color.copy(alpha = if (active == index) .75f else .28f), NickDesign.control)
                .clickable { focus(index) }.padding(horizontal = 4.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
                Canvas(Modifier.size(width = 16.dp, height = 8.dp)) {
                    val effect = when (index) {
                        1 -> PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 2.dp.toPx()))
                        2 -> PathEffect.dashPathEffect(floatArrayOf(1.5.dp.toPx(), 2.5.dp.toPx()))
                        else -> null
                    }
                    drawLine(color, Offset(0f, size.height / 2), Offset(size.width, size.height / 2),
                        strokeWidth = 2.dp.toPx(), pathEffect = effect)
                }
                Spacer(Modifier.width(4.dp))
                Text(ui(id), color = color, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@Composable
private fun MixDurationPicker(length: Long, grid: MixBeatGrid?, min: Long, max: Long,
                              enabled: Boolean, change: (Long) -> Unit) {
    var open by remember { mutableStateOf(false) }
    val options = if (grid != null) listOf(2, 4, 8, 16).map { bars ->
        ui(R.string.nb_mix_bars, bars) to grid.barLength(bars)
    } else listOf(2L, 5L, 10L, 15L, 20L).map { seconds -> mixTime(seconds * 1000L) to seconds * 1000L }
    val selected = options.firstOrNull { kotlin.math.abs(it.second - length) < 100L && it.second in min..max }
    val label = if (selected != null && grid != null) "${selected.first} · ${mixTime(length)}" else mixTime(length)
    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        NbOutlinedButton(onClick = { open = true }, enabled = enabled,
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)) {
            Text(ui(R.string.nb_mix_overlap) + " · " + label, color = TextMain, fontSize = 12.sp, textAlign = TextAlign.Center)
            Spacer(Modifier.width(6.dp))
            Text("⌄", color = Accent)
        }
        NickBarMenu(open, { open = false }) {
            options.forEach { (text, ms) ->
                DropdownMenuItem(
                    text = { Text(if (grid != null) "$text · ${mixTime(ms)}" else text,
                        color = if (kotlin.math.abs(ms - length) < 100L) Accent else TextMain) },
                    enabled = enabled && ms in min..max,
                    onClick = { open = false; change(ms) },
                )
            }
        }
    }
}

@Composable
private fun MixPosition(label: String, value: Long, min: Long, max: Long, enabled: Boolean, change: (Long) -> Unit) {
    val active = enabled && max > min
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(label, color = TextMain, modifier = Modifier.weight(1f), fontSize = 13.sp)
        NbTextButton({ change((value - 100L).coerceAtLeast(min)) }, enabled = active && value > min) { Text("−") }
        Text(mixTime(value), color = Accent, fontWeight = FontWeight.SemiBold)
        NbTextButton({ change((value + 100L).coerceAtMost(max)) }, enabled = active && value < max) { Text("+") }
    }
    if (max > min) Slider(value = value.toFloat().coerceIn(min.toFloat(), max.toFloat()),
        onValueChange = { change(((it / 100f).roundToLong() * 100).coerceIn(min, max)) },
        valueRange = min.toFloat()..max.toFloat(), enabled = active)
}

@Composable
private fun MixOverview(wave: FloatArray?, duration: Long, start: Long, end: Long, enabled: Boolean, seek: (Long) -> Unit) {
    val change by rememberUpdatedState(seek)
    val gestures = if (enabled) Modifier
        .pointerInput(duration) {
            detectTapGestures { pos -> change((pos.x / size.width * duration).roundToLong()) }
        }
        .pointerInput(duration) {
            detectHorizontalDragGestures { event, _ ->
                event.consume()
                change((event.position.x / size.width * duration).roundToLong())
            }
        } else Modifier
    val accent = Accent; val dim = TextDim; val panel = PanelHi
    Box(Modifier.fillMaxWidth().height(36.dp).clip(NickDesign.control).background(panel).then(gestures), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val left = size.width * start / duration
            val right = size.width * end / duration
            drawRect(accent.copy(alpha = .18f), Offset(left, 0f), Size((right - left).coerceAtLeast(0f), size.height))
            if (wave != null && wave.isNotEmpty()) {
                val count = size.width.toInt().coerceIn(1, 600)
                for (i in 0 until count) {
                    val first = i * wave.size / count
                    val last = ((i + 1) * wave.size / count).coerceIn(first + 1, wave.size)
                    var peak = 0f
                    for (j in first until last) peak = maxOf(peak, wave[j])
                    val x = size.width * i / count
                    val h = peak * size.height * .43f
                    drawLine(if (x in left..right) accent else dim.copy(alpha = .65f),
                        Offset(x, size.height / 2 - h), Offset(x, size.height / 2 + h), 1.2f)
                }
            }
            drawLine(accent, Offset(left, 0f), Offset(left, size.height), 2f)
            drawLine(accent, Offset(right, 0f), Offset(right, size.height), 2f)
        }
        if (wave == null || wave.isEmpty()) Text(ui(if (wave == null) R.string.nb_mix_loading else R.string.nb_mix_wave_error),
            color = TextMain, fontSize = 11.sp)
    }
}

@Composable
private fun MixRegion(a: MixAnalysis?, b: MixAnalysis?, da: Long, db: Long, range: MixBounds, progress: Float?,
                      tab: Int, enabled: Boolean, regionHeight: androidx.compose.ui.unit.Dp, onMove: (Boolean, Long) -> Unit) {
    val dim = TextDim; val panel = PanelHi; val main = TextMain
    // Muted measured waveforms leave enough contrast for the automation colors.
    val bassColor = Color(0xff786caa)
    val midColor = Color(0xff6994b2)
    val trebleColor = Color(0xffb6a68b)
    val change by rememberUpdatedState(onMove)
    val currentRange by rememberUpdatedState(range)
    val gesture = if (enabled) Modifier.pointerInput(range.length) {
        var incoming = false
        var origin = 0L
        var offset = 0f
        detectHorizontalDragGestures(onDragStart = {
            incoming = it.y > size.height / 2f
            origin = if (incoming) currentRange.cue else currentRange.end
            offset = 0f
        }) { event, amount ->
            event.consume()
            offset += amount
            change(incoming, origin + (-offset / size.width * range.length).roundToLong())
        }
    } else Modifier
    Canvas(Modifier.fillMaxWidth().height(regionHeight).clip(NickDesign.control).background(panel).then(gesture)) {
        val lane = size.height / 2
        drawLine(dim.copy(alpha = .4f), Offset(0f, lane), Offset(size.width, lane))
        for (incoming in listOf(false, true)) {
            val wave = if (incoming) b else a
            val duration = if (incoming) db else da
            val start = if (incoming) range.cue else range.start
            val top = if (incoming) lane else 0f
            val grid = wave?.grid
            if (grid != null) {
                var beat = kotlin.math.ceil((start - grid.phaseMs) / grid.intervalMs).toLong()
                var time = grid.phaseMs + beat * grid.intervalMs
                while (time <= start + range.length) {
                    val x = ((time - start) / range.length * size.width).toFloat()
                    drawLine(dim.copy(alpha = .20f), Offset(x, top), Offset(x, top + lane))
                    beat++
                    time = grid.phaseMs + beat * grid.intervalMs
                }
            }
            val paths = List(3) { Path() }
            val count = size.width.toInt().coerceIn(100, 440)
            for (i in 0..count) {
                val t = i.toFloat() / count
                val x = t * size.width
                if (wave != null && wave.peak.isNotEmpty()) {
                    val idx = ((start + range.length * t) / duration * wave.peak.size).toInt().coerceIn(wave.peak.indices)
                    val center = top + lane / 2
                    val hLow = wave.bass[idx] * lane * .40f
                    val hMid = wave.mid[idx] * lane * .40f
                    val hHigh = wave.treble[idx] * lane * .40f
                    drawLine(bassColor.copy(alpha = .55f), Offset(x, center - hLow), Offset(x, center + hLow), 2f)
                    drawLine(midColor.copy(alpha = .55f), Offset(x, center - hMid), Offset(x, center + hMid), 2f)
                    drawLine(trebleColor.copy(alpha = .55f), Offset(x, center - hHigh), Offset(x, center + hHigh), 2f)
                }
                val tone = range.tone(t, incoming)
                val openness = if (tone.hp > 20f) 1f - kotlin.math.log10(tone.hp / 20f) / kotlin.math.log10(200f)
                    else 1f + kotlin.math.log10(tone.lp / 20_000f) / kotlin.math.log10(40f)
                // Volume and EQ use actual gain; filter line visualizes normalized
                // cutoff openness (1 = open / no filtering, 0 = strongest cutoff).
                for (index in 0..2) {
                    val value = when (index) {
                        0 -> range.gain(t, incoming)
                        1 -> tone.low
                        else -> openness
                    }.coerceIn(0f, 1f)
                    val y = top + lane * (.92f - value * .84f)
                    if (i == 0) paths[index].moveTo(x, y) else paths[index].lineTo(x, y)
                }
            }
            // Layer solid, dashed, then dotted. Nested stroke widths preserve all
            // three colors when two or three automations overlap exactly.
            for (index in 0..2) {
                val effect = when (index) {
                    1 -> PathEffect.dashPathEffect(floatArrayOf(8.dp.toPx(), 5.dp.toPx()))
                    2 -> PathEffect.dashPathEffect(floatArrayOf(2.dp.toPx(), 4.dp.toPx()))
                    else -> null
                }
                val width = when (index) { 0 -> 4.dp; 1 -> 2.8.dp; else -> 1.8.dp }
                drawPath(paths[index], mixLineColor(index).copy(alpha = if (tab == index) 1f else .85f),
                    style = Stroke(width = width.toPx(), pathEffect = effect))
            }
        }
        if (progress != null) {
            val x = progress * size.width
            drawLine(main, Offset(x, 0f), Offset(x, size.height), 2.dp.toPx())
        }
    }
}

@Composable
private fun MixOctave(label: String, octave: Int, enabled: Boolean, select: (Int) -> Unit) {
    Text(label, color = TextDim, fontSize = 11.sp)
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        for ((number, text) in listOf(-1 to "½×", 0 to "1×", 1 to "2×")) {
            MixChoice(text, octave == number, enabled, Modifier.weight(1f)) { select(number) }
        }
    }
}

@Composable
private fun MixChoice(label: String, selected: Boolean, enabled: Boolean, modifier: Modifier = Modifier, click: () -> Unit) {
    val padding = PaddingValues(horizontal = 8.dp, vertical = 6.dp)
    if (selected) NbButton(click, modifier, enabled, contentPadding = padding) { Text(label, fontSize = 12.sp, textAlign = TextAlign.Center) }
    else NbOutlinedButton(click, modifier, enabled, contentPadding = padding) { Text(label, fontSize = 12.sp, textAlign = TextAlign.Center) }
}

@Composable
private fun <T> MixSetting(title: String, index: Int, active: Int, options: List<T>, selected: T,
    enabled: Boolean, label: (T) -> Int, focus: () -> Unit, choose: (T) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box(Modifier.fillMaxWidth()) {
        NbOutlinedButton(onClick = { focus(); open = true }, modifier = Modifier.fillMaxWidth(),
            enabled = enabled, contentPadding = PaddingValues(horizontal = 9.dp, vertical = 7.dp),
            border = androidx.compose.foundation.BorderStroke(1.dp, if (index == active) mixLineColor(index) else TextDim.copy(alpha = .32f))) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(title, color = mixLineColor(index), fontSize = 11.sp)
                Text(ui(label(selected)), color = TextMain, fontSize = 13.sp)
            }
            Text("⌄", color = Accent, fontSize = 18.sp)
        }
        NickBarMenu(open, { open = false }) {
            options.forEach { option ->
                DropdownMenuItem(text = { Text(ui(label(option)), color = if (option == selected) Accent else TextMain) },
                    onClick = { open = false; choose(option) })
            }
        }
    }
}

private fun curveLabel(value: MixCurve): Int = when (value) {
    MixCurve.LINEAR -> R.string.nb_mix_linear
    MixCurve.EQUAL_POWER -> R.string.nb_mix_power
    MixCurve.SMOOTH -> R.string.nb_mix_smooth
    MixCurve.FADE_IN_CUT -> R.string.nb_mix_fade_cut
    MixCurve.CUT_IN_FADE -> R.string.nb_mix_cut_fade
    MixCurve.CENTER_CUT -> R.string.nb_mix_center_cut
    MixCurve.OVERLAP -> R.string.nb_mix_full_overlap
}
private fun eqLabel(value: MixEq): Int = when (value) {
    MixEq.NONE -> R.string.nb_mix_none
    MixEq.BASS_START -> R.string.nb_mix_bass_start
    MixEq.BASS_CENTER -> R.string.nb_mix_bass_center
    MixEq.BASS_END -> R.string.nb_mix_bass_end
    MixEq.THREE_BAND -> R.string.nb_mix_three_band
}
private fun filterLabel(value: MixFilter): Int = when (value) {
    MixFilter.NONE -> R.string.nb_mix_none
    MixFilter.LOW_PASS_OUT -> R.string.nb_mix_lp_out
    MixFilter.HIGH_PASS_OUT -> R.string.nb_mix_hp_out
    MixFilter.LOW_PASS_IN -> R.string.nb_mix_lp_in
    MixFilter.HIGH_PASS_IN -> R.string.nb_mix_hp_in
    MixFilter.LOW_PASS_BOTH -> R.string.nb_mix_lp_both
    MixFilter.HIGH_PASS_BOTH -> R.string.nb_mix_hp_both
}
