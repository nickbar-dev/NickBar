package com.example.nickbar

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

@Composable
internal fun CenteredNickBarHeader(
    title: String = "NickBar",
    sideSpace: Dp = 52.dp,
    start: @Composable () -> Unit,
    end: @Composable () -> Unit = {},
) {
    Box(Modifier.fillMaxWidth().heightIn(min = 52.dp), contentAlignment = Alignment.Center) {
        AnimatedNickBarTitle(Modifier.fillMaxWidth().padding(horizontal = sideSpace), title = title)
        Box(Modifier.align(Alignment.CenterStart)) { start() }
        Box(Modifier.align(Alignment.CenterEnd)) { end() }
    }
}

@Composable
internal fun AnimatedNickBarTitle(modifier: Modifier = Modifier, title: String = "NickBar") {
    val progress = remember { Animatable(0f) }

    LaunchedEffect(title) {
        progress.snapTo(0f)
        delay(5500L)
        while (true) {
            progress.snapTo(0f)
            progress.animateTo(1f, tween(durationMillis = 1400, easing = LinearEasing))
            delay(5100L)
        }
    }

    NickBarTitle(progress.asState(), 26.sp, 44.dp, modifier, title)
}

@Composable
internal fun NickBarTitle(
    progress: State<Float>,
    fontSize: TextUnit,
    lineHeight: Dp,
    modifier: Modifier = Modifier,
    title: String = "NickBar",
) {
    val style = TextStyle(fontSize = fontSize, fontWeight = FontWeight.Bold)
    val measurer = rememberTextMeasurer()
    val letters = remember(measurer, style, title) { title.map { measurer.measure(it.toString(), style) } }
    val totalWidth = letters.sumOf { it.size.width }
    val accent = Accent
    Canvas(modifier.height(lineHeight).semantics { contentDescription = title }) {
        val phase = progress.value
        val waveWidth = 27.dp.toPx() * (fontSize.value / 26f)
        val shineX = phase * (totalWidth + 2 * waveWidth) - waveWidth
        val fit = (size.width / totalWidth.coerceAtLeast(1)).coerceIn(0f, 1f)
        scale(fit, fit, pivot = center) {
            var x = 0f
            for (letter in letters) {
                val distance = x + letter.size.width / 2f - shineX
                val intensity = (1f - abs(distance) / waveWidth).coerceIn(0f, 1f)
                val bob = sin(distance / waveWidth * PI).toFloat() * intensity * 2.5.dp.toPx()
                drawText(
                    letter,
                    color = lerp(accent, Color.White, intensity * 0.7f),
                    topLeft = Offset((size.width - totalWidth) / 2f + x, (size.height - letter.size.height) / 2f + bob),
                )
                x += letter.size.width
            }
        }
    }
}
