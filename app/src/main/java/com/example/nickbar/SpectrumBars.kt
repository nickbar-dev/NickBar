package com.example.nickbar

import android.graphics.Paint
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.sp
import kotlin.math.roundToInt
import androidx.compose.ui.unit.dp
import androidx.media3.common.util.UnstableApi
import kotlin.math.max

/** Analisador de espectro em barras, com "picos" que caem devagar. */
@UnstableApi
@Composable
fun SpectrumBars(
    processor: SpectrumAudioProcessor, modifier: Modifier = Modifier, technical: Boolean = false,
    immersive: Boolean = false, onInteraction: () -> Unit = {},
) {
    val currentInteraction by rememberUpdatedState(onInteraction)
    // Immersive mode removes player UI, not the measurement scales.
    val drawTechnical = technical
    val n = SpectrumAudioProcessor.BARS
    val levels = remember { FloatArray(n) }
    val peaks = remember { FloatArray(n) }
    var tick by remember { mutableIntStateOf(0) }
    var selectedBar by remember { mutableIntStateOf(-1) }
    var displayedFrame by remember(processor) { mutableStateOf<TimedBars?>(null) }
    var showingLevels by remember { mutableStateOf(false) }
    val textPaint = remember {
        Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }
    }

    LaunchedEffect(processor, technical) {
        var last = 0L
        var lastFrameNs = 0L
        while (true) {
            val now = withFrameNanos { it }
            val dt = if (last == 0L) 0.016f else ((now - last) / 1e9f).coerceAtMost(0.1f)
            last = now

            // sem áudio novo há 150 ms (pausado) = barras descem até zero
            val nowNs = System.nanoTime()
            val limit = nowNs - processor.delayMs * 1_000_000L
            while (true) {
                val f = processor.barFrames.peek() ?: break
                if (f.t > limit) break   // ainda não é hora de mostrar (sincronia com o som)
                processor.barFrames.poll()
                displayedFrame = f
                lastFrameNs = nowNs
            }
            val fresh = nowNs - lastFrameNs < 150_000_000L
            showingLevels = fresh
            val frame = displayedFrame
            val target = frame?.levels
            var changed = false
            for (i in 0 until n) {
                val t = if (!fresh) 0f else if (technical) {
                    // Uncompensated FFT magnitude, so the plotted height matches the dBFS axis.
                    ((frame?.peakDbfs?.get(i) ?: -90f) / 90f + 1f).coerceIn(0f, 1f)
                } else target?.get(i) ?: 0f
                if (levels[i] > 0f || peaks[i] > 0f || t > 0f) changed = true
                levels[i] = if (t > levels[i]) t else max(t, levels[i] - dt * 1.4f)
                peaks[i] = if (levels[i] >= peaks[i]) levels[i] else max(0f, peaks[i] - dt * 0.35f)
            }
            if (changed) tick++
        }
    }

    fun barAt(x: Float, width: Int, inset: Float): Int =
        if (width > inset) ((x - inset) / (width - inset) * n).toInt().coerceIn(0, n - 1) else -1

    Canvas(
        modifier
            .pointerInput(n, technical, immersive) {
                detectTapGestures { point ->
                    if (!immersive) {
                        val bar = barAt(point.x, size.width, if (drawTechnical) 40.dp.toPx() else 0f)
                        selectedBar = if (selectedBar == bar) -1 else bar
                    }
                    currentInteraction()
                }
            }
            .pointerInput(n, technical, immersive) {
                detectDragGestures(
                    onDragStart = { point ->
                        if (!immersive) selectedBar = barAt(point.x, size.width, if (drawTechnical) 40.dp.toPx() else 0f)
                        currentInteraction()
                    },
                ) { change, _ ->
                    change.consume()
                    if (!immersive) selectedBar = barAt(change.position.x, size.width, if (drawTechnical) 40.dp.toPx() else 0f)
                    currentInteraction()
                }
            },
    ) {
        @Suppress("UNUSED_VARIABLE") val redraw = tick
        val graphLeft = if (technical) 40.dp.toPx() else 0f
        val plotWidth = size.width - graphLeft
        val slot = plotWidth / n
        val barW = slot * if (technical) 0.78f else 0.7f
        textPaint.textSize = 10.sp.toPx()
        val lineHeight = textPaint.descent() - textPaint.ascent()
        val axisHeight = max(18.dp.toPx(), lineHeight + 6.dp.toPx())
        val margin = 3.dp.toPx()
        val graphTop = if (selectedBar >= 0 || technical) axisHeight else margin
        val graphBottom = (size.height - axisHeight).coerceAtLeast(graphTop)
        val graphHeight = graphBottom - graphTop
        if (graphHeight <= 0f || slot <= 0f) return@Canvas
        val brush = Brush.verticalGradient(
            colors = listOf(TextMain, Accent, PanelHi),
            startY = graphTop,
            endY = graphBottom,
        )
        val peakH = 2.dp.toPx()
        if (drawTechnical) {
            val canvas = drawContext.canvas.nativeCanvas
            val grid = TextDim.copy(alpha = 0.25f)
            textPaint.color = TextDim.toArgb()
            // Keep measurement units visible even after the outer header hides.
            canvas.drawText("dBFS", graphLeft / 2f, 2.dp.toPx() - textPaint.ascent(), textPaint)
            for (db in 0 downTo -90 step 15) {
                val y = graphTop + (-db / 90f) * graphHeight
                drawLine(grid, Offset(graphLeft, y), Offset(size.width, y), strokeWidth = 1.dp.toPx())
                canvas.drawText(db.toString(), graphLeft / 2f, y - (textPaint.ascent() + textPaint.descent()) / 2f, textPaint)
            }
            for (band in 0..n step 4) {
                val x = graphLeft + slot * band
                drawLine(grid, Offset(x, graphTop), Offset(x, graphBottom), strokeWidth = 0.6.dp.toPx())
            }
        }
        if (!immersive && selectedBar in 0 until n) {
            drawRect(
                Accent.copy(alpha = 0.18f),
                topLeft = Offset(graphLeft + selectedBar * slot, graphTop),
                size = Size(slot, graphHeight),
            )
        }
        for (i in 0 until n) {
            val x = graphLeft + i * slot + (slot - barW) / 2f
            val h = levels[i] * graphHeight
            if (h > 0f) {
                drawRect(brush, topLeft = Offset(x, graphBottom - h), size = Size(barW, h))
            }
            if (peaks[i] > 0.02f) {
                val y = (graphBottom - peaks[i] * graphHeight - peakH - 2.dp.toPx()).coerceAtLeast(graphTop)
                drawRect(TextMain, topLeft = Offset(x, y), size = Size(barW, peakH))
            }
        }
        val frame = displayedFrame
        drawLine(TextDim.copy(alpha = 0.35f), Offset(graphLeft, graphBottom), Offset(size.width, graphBottom))
        if (frame != null) {
            textPaint.color = TextMain.toArgb()
            val axis = drawContext.canvas.nativeCanvas
            val edge = graphLeft + 6.dp.toPx()
            val rightEdge = 6.dp.toPx()
            val labelGap = 6.dp.toPx()
            val baseline = graphBottom + (axisHeight - textPaint.ascent() - textPaint.descent()) / 2f
            val lastLabel = "${SpectrumAudioProcessor.barFrequency(n - 0.5f, frame.sampleRate).roundToInt()} Hz"
            val lastLabelStart = size.width - rightEdge - textPaint.measureText(lastLabel)
            val labelCount = if (technical) (plotWidth / 64.dp.toPx()).toInt().coerceIn(2, 9)
                else (size.width / 56.dp.toPx()).toInt().coerceIn(2, 8)
            var previousRight = edge - labelGap
            for (index in 0 until labelCount - 1) {
                val bar = index * (n - 1) / (labelCount - 1)
                val frequency = SpectrumAudioProcessor.barFrequency(bar + 0.5f, frame.sampleRate)
                val label = "${frequency.roundToInt()} Hz"
                val halfText = textPaint.measureText(label) / 2f
                val x = (graphLeft + (bar + 0.5f) * slot).coerceAtLeast(edge + halfText)
                val right = x + halfText
                if (right > size.width - rightEdge) continue
                if ((technical || index != 0) && (x - halfText < previousRight + labelGap || right + labelGap > lastLabelStart)) continue
                axis.drawText(label, x, baseline, textPaint)
                previousRight = right
            }
            if (lastLabelStart >= previousRight + labelGap) {
                axis.drawText(lastLabel, (lastLabelStart + size.width - rightEdge) / 2f, baseline, textPaint)
            }

            if (!immersive && selectedBar in 0 until n) {
                val binHz = frame.sampleRate.toFloat() / SpectrumAudioProcessor.FFT_SIZE
                val lastBin = SpectrumAudioProcessor.FFT_SIZE / 2 - 1
                val lowHz = SpectrumAudioProcessor.barFrequency(selectedBar.toFloat(), frame.sampleRate)
                val highHz = SpectrumAudioProcessor.barFrequency(selectedBar + 1f, frame.sampleRate)
                val from = ((lowHz / binHz).toInt().coerceIn(1, lastBin) * binHz).roundToInt()
                val to = ((highHz / binHz).toInt().coerceIn(1, lastBin) * binHz).roundToInt()
                val band = if (from == to) "$from Hz" else "$from–$to Hz"
                val dbfs = frame.peakDbfs[selectedBar]
                val reading = if (showingLevels && dbfs > -90f) {
                    val peakHz = (frame.peakBins[selectedBar] * binHz).roundToInt()
                    "$peakHz Hz  ·  ${dbfs.roundToInt()} dBFS"
                } else {
                    "—"
                }
                val readingBaseline = (axisHeight - textPaint.ascent() - textPaint.descent()) / 2f
                axis.drawText("$band  |  $reading", size.width / 2f, readingBaseline, textPaint)
            }
        }
    }
}
