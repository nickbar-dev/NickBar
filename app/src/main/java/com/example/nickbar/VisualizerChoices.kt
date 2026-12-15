package com.example.nickbar

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin

private const val DEMO_BANDS = 20
private const val DEMO_FRAMES = 120

@Composable
internal fun VisualizerChoices(selected: Viz, onSelect: (Viz) -> Unit) {
    val transition = rememberInfiniteTransition(label = "Visualizer preview")
    val phase = transition.animateFloat(
        0f, DEMO_FRAMES.toFloat(), infiniteRepeatable(tween(4800, easing = LinearEasing)),
        label = "Spectrum demo frame",
    )
    val frames = remember {
        Array(DEMO_FRAMES) { frame ->
            val time = frame * 2.0 * PI / DEMO_FRAMES
            FloatArray(DEMO_BANDS) { band ->
                val frequency = band.toDouble() / (DEMO_BANDS - 1)
                val low = 0.15 + 0.54 * (0.5 + 0.5 * sin(3 * time))
                val mid = 0.15 + 0.55 * (0.5 + 0.5 * sin(2 * time + frequency * 5))
                val moving = frequency - (0.66 + 0.19 * sin(time))
                val shimmer = 0.08 * (0.5 + 0.5 * sin(7 * time + band))
                (0.06 + low * exp(-50 * frequency * frequency)
                    + mid * exp(-40 * (frequency - 0.39) * (frequency - 0.39))
                    + 0.55 * exp(-85 * moving * moving) + shimmer).toFloat().coerceAtMost(1f)
            }
        }
    }
    val fontScale = LocalDensity.current.fontScale
    BoxWithConstraints(Modifier.fillMaxWidth().selectableGroup()) {
        if (maxWidth >= 280.dp && fontScale <= 1.3f) {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                for (mode in Viz.entries) {
                    VisualizerChoice(mode, selected == mode, phase, frames, Modifier.weight(1f)) { onSelect(mode) }
                }
            }
        } else {
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                for (mode in Viz.entries) {
                    VisualizerChoice(mode, selected == mode, phase, frames, Modifier.fillMaxWidth()) { onSelect(mode) }
                }
            }
        }
    }
}

@Composable
private fun VisualizerChoice(
    mode: Viz,
    selected: Boolean,
    phase: State<Float>,
    frames: Array<FloatArray>,
    modifier: Modifier,
    onSelect: () -> Unit,
) {
    val shape = RoundedCornerShape(16.dp)
    val bars = mode == Viz.BARS
    val title = ui(if (bars) R.string.nb_barras else R.string.nb_espectrograma)
    val help = ui(if (bars) R.string.nb_settings_bars_help else R.string.nb_settings_spectrogram_help)
    val accent = Accent
    val floor = Bg
    val highlight = TextMain
    Column(
        modifier.clip(shape).background(if (selected) PanelHi else Panel)
            .border(1.dp, if (selected) accent else PanelHi, shape)
            .selectable(selected, role = Role.RadioButton, onClick = onSelect)
            .padding(9.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold,
            color = TextMain, textAlign = TextAlign.Center)
        Canvas(Modifier.fillMaxWidth().height(79.dp).clip(RoundedCornerShape(9.dp)).background(floor)) {
            val time = phase.value
            val now = time.toInt() % DEMO_FRAMES
            val row = size.height / DEMO_BANDS
            if (bars) {
                val bandWidth = size.width / DEMO_BANDS
                for (band in 0 until DEMO_BANDS) {
                    val current = frames[now][band]
                    val next = frames[(now + 1) % DEMO_FRAMES][band]
                    val amount = current + (next - current) * (time - time.toInt())
                    val height = amount * size.height * 0.88f
                    drawRoundRect(
                        lerp(accent, highlight, amount * 0.4f),
                        topLeft = Offset(bandWidth * (band + 0.21f), size.height - height),
                        size = Size(bandWidth * 0.59f, height),
                        cornerRadius = CornerRadius(bandWidth * 0.3f),
                    )
                }
            } else {
                val columns = 36
                val step = size.width / columns
                for (column in 0 until columns) {
                    val levels = frames[(now + DEMO_FRAMES + column - columns + 1) % DEMO_FRAMES]
                    for (band in 0 until DEMO_BANDS) {
                        val energy = levels[band]
                        val tone = if (energy < 0.67f) lerp(floor, accent, energy / 0.67f)
                        else lerp(accent, highlight, (energy - 0.67f) / 0.33f)
                        drawRect(tone, topLeft = Offset(step * column, row * (DEMO_BANDS - band - 1)),
                            size = Size(step + 0.35f, row + 0.35f))
                    }
                }
            }
        }
        RadioButton(selected = selected, onClick = null)
        Text(help, style = MaterialTheme.typography.bodySmall, color = TextDim, textAlign = TextAlign.Center)
    }
}
