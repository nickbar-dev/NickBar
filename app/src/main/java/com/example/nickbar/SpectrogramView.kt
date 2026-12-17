package com.example.nickbar

import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.media3.common.util.UnstableApi

private const val HISTORY_COLS = 600
// One extra real column allows the previous frame to slide out smoothly.
private const val RING_COLS = HISTORY_COLS + 1

/** Timestamped measured FFT columns, rendered as smooth subpixel scrolling. */
@UnstableApi
@Composable
fun Spectrogram(
    processor: SpectrumAudioProcessor,
    modifier: Modifier = Modifier,
    onClick: () -> Unit = {},
) {
    val rows = SpectrumAudioProcessor.ROWS
    val bitmap = remember {
        Bitmap.createBitmap(RING_COLS, rows, Bitmap.Config.ARGB_8888)
            .also { it.eraseColor(SpectrumAudioProcessor.PALETTE[0]) }
    }
    val image = remember { bitmap.asImageBitmap() }
    var writePos by remember { mutableIntStateOf(0) }
    var tick by remember { mutableIntStateOf(0) }
    var phase by remember { mutableFloatStateOf(0f) }

    LaunchedEffect(processor) {
        var nextAt = 0L
        var lastShift = 0L
        var interval = 23_220_000L
        while (true) {
            val now = withFrameNanos { System.nanoTime() }
            val limit = now - processor.delayMs * 1_000_000L
            // If the UI was suspended, skip obsolete history rather than
            // replaying a long backlog and drifting away from the audio.
            while (true) {
                val pending = processor.columns.peek() ?: break
                if (pending.t >= limit - 350_000_000L) break
                processor.columns.poll()
            }
            val ready = processor.columns.peek()?.let { it.t <= limit } == true
            if (ready && (nextAt == 0L || now - nextAt > interval * 3)) nextAt = now
            var advanced = 0
            while (ready && now >= nextAt && advanced < 3) {
                val pending = processor.columns.peek() ?: break
                if (pending.t > limit) break
                val column = processor.columns.poll() ?: break
                bitmap.setPixels(column.pixels, 0, 1, writePos, 0, 1, rows)
                writePos = (writePos + 1) % RING_COLS
                interval = column.intervalNs.coerceIn(10_000_000L, 150_000_000L)
                lastShift = nextAt
                nextAt += interval
                advanced++
            }
            if (advanced > 0) tick++
            // Only interpolate movement of a measured column. No fabricated
            // spectral values, and no scrolling when the audio data stops.
            val fraction = if (lastShift == 0L) 0f else
                (1f - (now - lastShift).coerceAtLeast(0L).toFloat() / interval).coerceIn(0f, 1f)
            if (phase != fraction) phase = fraction
            if (!ready && now - nextAt > interval * 2) nextAt = 0L
        }
    }

    Canvas(modifier.clickable(onClick = onClick)) {
        @Suppress("UNUSED_VARIABLE") val redraw = tick
        if (size.width <= 0f || size.height <= 0f) return@Canvas
        val oldCols = RING_COLS - writePos
        // Use exact source-pixel coordinates, then one floating-point transform.
        // This avoids integer rounding/seams at the circular buffer wrap.
        clipRect {
            scale(size.width / HISTORY_COLS, size.height / rows, pivot = Offset.Zero) {
                translate(left = phase - 1f) {
                    drawImage(
                        image,
                        srcOffset = IntOffset(writePos, 0),
                        srcSize = IntSize(oldCols, rows),
                        dstOffset = IntOffset.Zero,
                        dstSize = IntSize(oldCols, rows),
                        filterQuality = FilterQuality.None,
                    )
                    if (writePos > 0) {
                        drawImage(
                            image,
                            srcOffset = IntOffset.Zero,
                            srcSize = IntSize(writePos, rows),
                            dstOffset = IntOffset(oldCols, 0),
                            dstSize = IntSize(writePos, rows),
                            filterQuality = FilterQuality.None,
                        )
                    }
                }
            }
        }
    }
}
