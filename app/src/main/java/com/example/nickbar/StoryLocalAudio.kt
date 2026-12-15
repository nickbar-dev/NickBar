package com.example.nickbar

import android.content.Context
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.OpenableColumns
import android.util.Base64
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.transformer.Composition
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.Transformer
import java.io.File
import java.util.Locale
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.math.roundToLong
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import org.json.JSONObject

internal data class StoryLocalAudio(
    val uri: Uri,
    val title: String,
    val artist: String,
    val totalMs: Long,
    val startMs: Long = 0,
    val durationMs: Long = 15_000,
) {
    fun json() = JSONObject().put("uri", uri.toString()).put("title", title).put("artist", artist)
        .put("total", totalMs).put("start", startMs).put("duration", durationMs)

    fun item() = MediaItem.Builder().setUri(uri).setClippingConfiguration(
        MediaItem.ClippingConfiguration.Builder()
            .setStartPositionMs(startMs).setEndPositionMs(startMs + durationMs).build(),
    ).build()

    companion object {
        fun fromJson(value: JSONObject): StoryLocalAudio {
            val total = value.getLong("total")
            val duration = value.getLong("duration").coerceIn(15_000, minOf(total, 30_000))
            return StoryLocalAudio(
                Uri.parse(value.getString("uri")), value.getString("title").take(160),
                value.optString("artist").take(160), total,
                value.getLong("start").coerceIn(0, total - duration), duration,
            )
        }
    }
}

internal data class StoryAudioUpload(val selection: StoryLocalAudio, val encoded: String) {
    fun json() = JSONObject().put("title", selection.title).put("artist", selection.artist)
        .put("durationMs", selection.durationMs).put("data", encoded)
}

internal suspend fun inspectStoryAudio(context: Context, uri: Uri): StoryLocalAudio =
    withContext(Dispatchers.IO) {
        val retriever = MediaMetadataRetriever()
        try {
            retriever.setDataSource(context, uri)
            val total = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0
            require(total >= 15_000 && retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_AUDIO) == "yes")
            val filename = context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                ?.use { if (it.moveToFirst()) it.getString(0)?.substringBeforeLast('.') else null }
            val title = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE)?.trim()
                ?.takeIf { it.isNotEmpty() } ?: filename?.takeIf { it.isNotBlank() }
                ?: context.getString(R.string.nb_story_audio)
            val artist = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST)?.trim().orEmpty()
            StoryLocalAudio(uri, title.take(160), artist.take(160), total)
        } finally {
            retriever.release()
        }
    }

@androidx.annotation.OptIn(UnstableApi::class)
internal suspend fun exportStoryAudio(context: Context, selection: StoryLocalAudio): StoryAudioUpload {
    val output = withContext(Dispatchers.IO) { File.createTempFile("story_audio", ".mp4", context.cacheDir) }
    try {
        withContext(Dispatchers.Main.immediate) {
            suspendCancellableCoroutine<Unit> { continuation ->
                val transformer = Transformer.Builder(context).setAudioMimeType(MimeTypes.AUDIO_AAC)
                    .addListener(object : Transformer.Listener {
                        override fun onCompleted(composition: Composition, exportResult: ExportResult) {
                            if (continuation.isActive) continuation.resume(Unit)
                        }

                        override fun onError(composition: Composition, exportResult: ExportResult, exportException: ExportException) {
                            if (continuation.isActive) continuation.resumeWithException(exportException)
                        }
                    }).build()
                val handler = Handler(Looper.getMainLooper())
                continuation.invokeOnCancellation {
                    handler.post {
                        transformer.cancel()
                        output.delete()
                    }
                }
                if (continuation.isActive) {
                    transformer.start(EditedMediaItem.Builder(selection.item()).setRemoveVideo(true).build(), output.path)
                }
            }
        }
        return withContext(Dispatchers.IO) {
            require(output.length() in 1..810_000)
            StoryAudioUpload(selection, Base64.encodeToString(output.readBytes(), Base64.NO_WRAP))
        }
    } finally {
        output.delete()
    }
}

@androidx.annotation.OptIn(UnstableApi::class)
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun StoryAudioEditor(
    initial: StoryLocalAudio,
    onDone: (StoryLocalAudio) -> Unit,
    onRemove: () -> Unit,
    onClose: () -> Unit,
) {
    var selection by remember(initial) { mutableStateOf(initial) }
    val context = LocalContext.current
    var waveform by remember(initial.uri) { mutableStateOf<FloatArray?>(null) }
    LaunchedEffect(initial.uri, initial.totalMs) {
        waveform = readStoryWaveform(context, initial)
    }
    var player by remember { mutableStateOf<ExoPlayer?>(null) }
    DisposableEffect(context) {
        val preview = ExoPlayer.Builder(context).build().apply {
            setAudioAttributes(AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).build(), true)
        }
        player = preview
        onDispose { preview.release() }
    }

    val maxDuration = minOf(selection.totalMs, 30_000)
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(selection.title, maxLines = 2, overflow = TextOverflow.Ellipsis) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                if (selection.artist.isNotBlank()) {
                    Text(selection.artist, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                val start = selection.startMs
                val duration = selection.durationMs
                val interval = ui(R.string.nb_story_audio_interval, storyAudioClock(start), storyAudioClock(start + duration))
                Text(interval, style = MaterialTheme.typography.titleSmall)
                StoryAudioTimeline(selection, interval, waveform) {
                    player?.pause()
                    selection = selection.copy(startMs = it)
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("0:00", style = MaterialTheme.typography.labelSmall)
                    Text(storyAudioClock(selection.totalMs), style = MaterialTheme.typography.labelSmall)
                }
                Text(ui(R.string.nb_story_audio_duration, storyAudioClock(duration)))
                Slider(value = duration.toFloat(), valueRange = 15_000f..maxOf(15_001L, maxDuration).toFloat(),
                    enabled = maxDuration > 15_000, onValueChange = { value ->
                        player?.pause()
                        val nextDuration = (value / 100f).roundToLong().times(100).coerceIn(15_000, maxDuration)
                        selection = selection.copy(
                            durationMs = nextDuration,
                            startMs = selection.startMs.coerceAtMost(selection.totalMs - nextDuration),
                        )
                    }, modifier = Modifier.fillMaxWidth())
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    FilledTonalButton(onClick = {
                        player?.apply {
                            setMediaItem(selection.item())
                            prepare()
                            play()
                        }
                    }) { Text(ui(R.string.nb_story_audio_preview)) }
                    OutlinedButton(onClick = { player?.pause() }) { Text(ui(R.string.nb_story_audio_pause)) }
                }
                TextButton(onClick = onRemove) { Text(ui(R.string.nb_story_audio_remove)) }
            }
        },
        confirmButton = { FilledTonalButton(onClick = { onDone(selection) }) { Text(ui(R.string.nb_story_done_text)) } },
        dismissButton = { TextButton(onClick = onClose) { Text(ui(R.string.nb_cancelar)) } },
    )
}

private fun storyAudioClock(ms: Long) =
    String.format(Locale.ROOT, "%d:%02d.%d", ms / 60_000, ms / 1000 % 60, ms / 100 % 10)

@Composable
private fun StoryAudioTimeline(
    selection: StoryLocalAudio,
    interval: String,
    waveform: FloatArray?,
    onSeek: (Long) -> Unit,
) {
    val start by rememberUpdatedState(selection.startMs)
    val seek by rememberUpdatedState(onSeek)
    val total = selection.totalMs
    val duration = selection.durationMs
    val maxStart = total - duration
    val accent = Accent
    val trackColor = PanelHi
    val tickColor = TextMain.copy(alpha = 0.5f)

    fun seekTo(ms: Double) {
        val position = when {
            ms <= 0 -> 0L
            ms >= maxStart -> maxStart
            else -> ((ms / 100).roundToLong() * 100).coerceAtMost(maxStart)
        }
        seek(position)
    }
    val timeline = Modifier.fillMaxWidth().height(52.dp)
    val interactive = if (maxStart <= 0) Modifier else Modifier
        .semantics {
            stateDescription = interval
            progressBarRangeInfo = ProgressBarRangeInfo(start.toFloat(), 0f..maxStart.toFloat())
            setProgress { seekTo(it.toDouble()); true }
        }
        .pointerInput(total, duration) {
            detectTapGestures { point ->
                seekTo(point.x / size.width.coerceAtLeast(1).toDouble() * total - duration / 2.0)
            }
        }
        .pointerInput(total, duration) {
            var grabOffset = 0.0
            detectHorizontalDragGestures(
                onDragStart = { point ->
                    val time = point.x / size.width.coerceAtLeast(1).toDouble() * total
                    grabOffset = if (time in start.toDouble()..(start + duration).toDouble()) time - start else duration / 2.0
                    seekTo(time - grabOffset)
                },
            ) { change, _ ->
                val time = change.position.x / size.width.coerceAtLeast(1).toDouble() * total
                seekTo(time - grabOffset)
            }
        }
    Canvas(timeline.then(interactive)) {
        val left = size.width * (selection.startMs.toDouble() / total).toFloat()
        val right = size.width * ((selection.startMs + duration).toDouble() / total).toFloat()
        drawRoundRect(trackColor, cornerRadius = CornerRadius(10.dp.toPx()))
        drawRoundRect(accent.copy(alpha = 0.24f), topLeft = Offset(left, 0f),
            size = Size(right - left, size.height), cornerRadius = CornerRadius(5.dp.toPx()))
        if (waveform == null) {
            drawLine(tickColor, Offset(0f, center.y), Offset(size.width, center.y), 1.dp.toPx())
        } else {
            val divisions = (size.width / 3.dp.toPx()).toInt().coerceIn(1, waveform.size)
            for (index in 0 until divisions) {
                val x = size.width * (index + 0.5f) / divisions
                val start = index * waveform.size / divisions
                val end = (index + 1) * waveform.size / divisions
                var peak = 0f
                for (sample in start until end) peak = maxOf(peak, waveform[sample])
                val bar = 1.dp.toPx() + peak * (center.y - 5.dp.toPx()).coerceAtLeast(0f)
                drawLine(if (x in left..right) accent else tickColor,
                    Offset(x, center.y - bar), Offset(x, center.y + bar), 2.dp.toPx(), StrokeCap.Round)
            }
        }
        val handleInset = 2.dp.toPx().coerceAtMost(size.width / 2)
        for (edge in listOf(left, right)) {
            val x = edge.coerceIn(handleInset, size.width - handleInset)
            drawLine(accent, Offset(x, 7.dp.toPx()), Offset(x, size.height - 7.dp.toPx()),
                3.dp.toPx(), StrokeCap.Round)
        }
    }
}
