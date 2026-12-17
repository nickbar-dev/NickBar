package com.example.nickbar

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

enum class Ico {
    PLAY, PAUSE, PREV, NEXT, SHUFFLE, REPEAT, QUEUE, SOUND, SOUND_OFF,
    SETTINGS, SEARCH, CLOSE, MORE, BACK, DOWN,
    NOTE, PERSON, DISC, GRID, PLUS, CHECK, HANDLE, DISCOVER, STUDIO, FILTER, DUPLICATES, HEART, HEART_FILLED, STORY_TEXT, STORY_BACKGROUND, STORY_IMAGE, DOWNLOAD,
}

/** Ícone desenhado direto no Canvas, numa grade de 24x24. Leve e sempre da cor certa. */
@Composable
fun PlayerIcon(kind: Ico, color: Color, modifier: Modifier = Modifier.size(24.dp)) {
    Canvas(modifier) {
        val s = size.minDimension / 24f
        fun p(x: Float, y: Float) = Offset(x * s, y * s)
        val sw = 2f * s
        val line = Stroke(width = sw, cap = StrokeCap.Round, join = StrokeJoin.Round)

        fun tri(x1: Float, y1: Float, x2: Float, y2: Float, x3: Float, y3: Float) {
            val path = Path().apply {
                moveTo(x1 * s, y1 * s); lineTo(x2 * s, y2 * s); lineTo(x3 * s, y3 * s); close()
            }
            drawPath(path, color)
        }

        when (kind) {
            Ico.STORY_TEXT -> {
                drawLine(color, p(5f, 6f), p(19f, 6f), sw, StrokeCap.Round)
                drawLine(color, p(12f, 6f), p(12f, 18f), sw, StrokeCap.Round)
                drawLine(color, p(9f, 18f), p(15f, 18f), sw, StrokeCap.Round)
            }
            Ico.STORY_BACKGROUND, Ico.STORY_IMAGE -> {
                drawRoundRect(color, p(3f, 4f), Size(18f * s, 16f * s), CornerRadius(3f * s), style = line)
                drawCircle(color, 1.5f * s, p(8f, 9f))
                drawLine(color, p(4f, 17f), p(9f, 12f), sw, StrokeCap.Round)
                drawLine(color, p(9f, 12f), p(13f, 16f), sw, StrokeCap.Round)
                if (kind == Ico.STORY_IMAGE) {
                    drawLine(color, p(15f, 10f), p(19f, 10f), sw, StrokeCap.Round)
                    drawLine(color, p(17f, 8f), p(17f, 12f), sw, StrokeCap.Round)
                } else {
                    drawLine(color, p(13f, 16f), p(17f, 11f), sw, StrokeCap.Round)
                    drawLine(color, p(17f, 11f), p(20f, 14f), sw, StrokeCap.Round)
                }
            }
            Ico.HEART, Ico.HEART_FILLED -> {
                val heart = Path().apply {
                    moveTo(12 * s, 20 * s)
                    cubicTo(8 * s, 17 * s, 3 * s, 13 * s, 3 * s, 8 * s)
                    cubicTo(3 * s, 3 * s, 9 * s, 2 * s, 12 * s, 7 * s)
                    cubicTo(15 * s, 2 * s, 21 * s, 3 * s, 21 * s, 8 * s)
                    cubicTo(21 * s, 13 * s, 16 * s, 17 * s, 12 * s, 20 * s)
                    close()
                }
                if (kind == Ico.HEART_FILLED) drawPath(heart, color) else drawPath(heart, color, style = line)
            }
            Ico.DUPLICATES -> {
                val backPage = Path().apply {
                    moveTo(5f * s, 16f * s)
                    quadraticBezierTo(3f * s, 16f * s, 3f * s, 14f * s)
                    lineTo(3f * s, 5f * s)
                    quadraticBezierTo(3f * s, 3f * s, 5f * s, 3f * s)
                    lineTo(14f * s, 3f * s)
                    quadraticBezierTo(16f * s, 3f * s, 16f * s, 5f * s)
                }
                drawPath(backPage, color, style = line)
                drawRoundRect(color, p(8f, 8f), Size(13f * s, 13f * s), CornerRadius(2f * s), style = line)
            }
            Ico.STUDIO -> {
                drawLine(color, p(5f, 13f), p(5f, 19f), sw, StrokeCap.Round)
                drawLine(color, p(5f, 5f), p(5f, 9f), sw, StrokeCap.Round)
                drawLine(color, p(2.5f, 11f), p(7.5f, 11f), sw, StrokeCap.Round)
                drawLine(color, p(12f, 5f), p(12f, 13f), sw, StrokeCap.Round)
                drawLine(color, p(12f, 17f), p(12f, 19f), sw, StrokeCap.Round)
                drawLine(color, p(9.5f, 15f), p(14.5f, 15f), sw, StrokeCap.Round)
                drawLine(color, p(19f, 5f), p(19f, 7f), sw, StrokeCap.Round)
                drawLine(color, p(19f, 11f), p(19f, 19f), sw, StrokeCap.Round)
                drawLine(color, p(16.5f, 9f), p(21.5f, 9f), sw, StrokeCap.Round)
            }
            Ico.FILTER -> {
                drawLine(color, p(4f, 6f), p(20f, 6f), sw, StrokeCap.Round)
                drawLine(color, p(7f, 12f), p(17f, 12f), sw, StrokeCap.Round)
                drawLine(color, p(10f, 18f), p(14f, 18f), sw, StrokeCap.Round)
            }
            Ico.DISCOVER -> {
                drawCircle(color, radius = 9f * s, center = p(12f, 12f), style = line)
                val needle = Path().apply {
                    moveTo(16f * s, 8f * s)
                    lineTo(14f * s, 14f * s)
                    lineTo(8f * s, 16f * s)
                    lineTo(10f * s, 10f * s)
                    close()
                }
                drawPath(needle, color)
            }
            Ico.PLUS -> {
                drawLine(color, p(5f, 12f), p(19f, 12f), sw, StrokeCap.Round)
                drawLine(color, p(12f, 5f), p(12f, 19f), sw, StrokeCap.Round)
            }
            Ico.CHECK -> {
                drawLine(color, p(5f, 12f), p(10f, 17f), sw, StrokeCap.Round)
                drawLine(color, p(10f, 17f), p(19f, 7f), sw, StrokeCap.Round)
            }
            Ico.HANDLE -> {
                for (y in listOf(7f, 12f, 17f)) {
                    drawLine(color, p(6f, y), p(18f, y), sw, StrokeCap.Round)
                }
            }
            Ico.PLAY -> tri(8f, 5f, 19f, 12f, 8f, 19f)
            Ico.PAUSE -> {
                drawRoundRect(color, p(6f, 5f), Size(4f * s, 14f * s), CornerRadius(1f * s))
                drawRoundRect(color, p(14f, 5f), Size(4f * s, 14f * s), CornerRadius(1f * s))
            }
            Ico.SOUND, Ico.SOUND_OFF -> {
                val speaker = Path().apply {
                    moveTo(4f * s, 9f * s)
                    lineTo(8f * s, 9f * s)
                    lineTo(13f * s, 5f * s)
                    lineTo(13f * s, 19f * s)
                    lineTo(8f * s, 15f * s)
                    lineTo(4f * s, 15f * s)
                    close()
                }
                drawPath(speaker, color, style = line)
                if (kind == Ico.SOUND_OFF) {
                    drawLine(color, p(17f, 10f), p(21f, 14f), sw, StrokeCap.Round)
                    drawLine(color, p(21f, 10f), p(17f, 14f), sw, StrokeCap.Round)
                } else {
                    val wave = Path().apply {
                        moveTo(17f * s, 8f * s)
                        quadraticBezierTo(21f * s, 12f * s, 17f * s, 16f * s)
                    }
                    drawPath(wave, color, style = line)
                }
            }
            Ico.PREV -> {
                drawRoundRect(color, p(5f, 5f), Size(2f * s, 14f * s), CornerRadius(1f * s))
                tri(19f, 5f, 8.5f, 12f, 19f, 19f)
            }
            Ico.NEXT -> {
                drawRoundRect(color, p(17f, 5f), Size(2f * s, 14f * s), CornerRadius(1f * s))
                tri(5f, 5f, 15.5f, 12f, 5f, 19f)
            }
            Ico.SHUFFLE -> {
                val a = Path().apply {
                    moveTo(3f * s, 7f * s); lineTo(7f * s, 7f * s)
                    cubicTo(12f * s, 7f * s, 12f * s, 17f * s, 17f * s, 17f * s)
                    lineTo(19f * s, 17f * s)
                }
                val b = Path().apply {
                    moveTo(3f * s, 17f * s); lineTo(7f * s, 17f * s)
                    cubicTo(12f * s, 17f * s, 12f * s, 7f * s, 17f * s, 7f * s)
                    lineTo(19f * s, 7f * s)
                }
                drawPath(a, color, style = line)
                drawPath(b, color, style = line)
                tri(18f, 4.5f, 22f, 7f, 18f, 9.5f)
                tri(18f, 14.5f, 22f, 17f, 18f, 19.5f)
            }
            Ico.REPEAT -> {
                val a = Path().apply {
                    moveTo(5f * s, 12f * s); lineTo(5f * s, 10f * s)
                    quadraticBezierTo(5f * s, 7f * s, 8f * s, 7f * s)
                    lineTo(17f * s, 7f * s)
                }
                val b = Path().apply {
                    moveTo(19f * s, 12f * s); lineTo(19f * s, 14f * s)
                    quadraticBezierTo(19f * s, 17f * s, 16f * s, 17f * s)
                    lineTo(7f * s, 17f * s)
                }
                drawPath(a, color, style = line)
                drawPath(b, color, style = line)
                tri(16f, 4f, 21f, 7f, 16f, 10f)
                tri(8f, 14f, 3f, 17f, 8f, 20f)
            }
            Ico.QUEUE -> {
                drawLine(color, p(4f, 6f), p(15f, 6f), sw, StrokeCap.Round)
                drawLine(color, p(4f, 11f), p(15f, 11f), sw, StrokeCap.Round)
                drawLine(color, p(4f, 16f), p(10f, 16f), sw, StrokeCap.Round)
                tri(15f, 13f, 21f, 16.5f, 15f, 20f)
            }
            Ico.SETTINGS -> {
                val center = p(12f, 12f)
                drawCircle(color, 7f * s, center, style = line)
                drawCircle(color, 2.7f * s, center, style = line)
                for (tooth in 0 until 8) {
                    val angle = tooth * kotlin.math.PI / 4.0
                    val x = kotlin.math.cos(angle).toFloat()
                    val y = kotlin.math.sin(angle).toFloat()
                    drawLine(color, p(12f + 7f * x, 12f + 7f * y),
                        p(12f + 9.5f * x, 12f + 9.5f * y), sw, StrokeCap.Round)
                }
            }
            Ico.SEARCH -> {
                drawCircle(color, 6f * s, p(10f, 10f), style = Stroke(width = sw))
                drawLine(color, p(14.5f, 14.5f), p(20f, 20f), sw, StrokeCap.Round)
            }
            Ico.CLOSE -> {
                drawLine(color, p(6f, 6f), p(18f, 18f), sw, StrokeCap.Round)
                drawLine(color, p(18f, 6f), p(6f, 18f), sw, StrokeCap.Round)
            }
            Ico.MORE -> {
                drawCircle(color, 1.9f * s, p(12f, 5f))
                drawCircle(color, 1.9f * s, p(12f, 12f))
                drawCircle(color, 1.9f * s, p(12f, 19f))
            }
            Ico.BACK -> {
                drawLine(color, p(19f, 12f), p(5f, 12f), sw, StrokeCap.Round)
                val head = Path().apply {
                    moveTo(11f * s, 6f * s); lineTo(5f * s, 12f * s); lineTo(11f * s, 18f * s)
                }
                drawPath(head, color, style = line)
            }
            Ico.DOWNLOAD -> {
                drawLine(color, p(12f, 4f), p(12f, 15f), sw, StrokeCap.Round)
                drawLine(color, p(8f, 11f), p(12f, 15f), sw, StrokeCap.Round)
                drawLine(color, p(12f, 15f), p(16f, 11f), sw, StrokeCap.Round)
                drawLine(color, p(5f, 19f), p(19f, 19f), sw, StrokeCap.Round)
            }
            Ico.DOWN -> {
                val chevron = Path().apply {
                    moveTo(5f * s, 9f * s); lineTo(12f * s, 16f * s); lineTo(19f * s, 9f * s)
                }
                drawPath(chevron, color, style = line)
            }
            Ico.NOTE -> {
                drawCircle(color, 3.2f * s, p(8f, 18f))
                drawRect(color, p(10.2f, 4f), Size(2f * s, 14f * s))
                val flag = Path().apply {
                    moveTo(12.2f * s, 4f * s)
                    quadraticBezierTo(18f * s, 5f * s, 17.5f * s, 11f * s)
                    lineTo(15.5f * s, 11f * s)
                    quadraticBezierTo(15.5f * s, 8f * s, 12.2f * s, 7.5f * s)
                    close()
                }
                drawPath(flag, color)
            }
            Ico.PERSON -> {
                drawCircle(color, 4f * s, p(12f, 8f))
                val body = Path().apply {
                    moveTo(4f * s, 20f * s); lineTo(4f * s, 18f * s)
                    quadraticBezierTo(4f * s, 14f * s, 12f * s, 14f * s)
                    quadraticBezierTo(20f * s, 14f * s, 20f * s, 18f * s)
                    lineTo(20f * s, 20f * s); close()
                }
                drawPath(body, color)
            }
            Ico.DISC -> {
                drawCircle(color, 8.5f * s, p(12f, 12f), style = Stroke(width = sw))
                drawCircle(color, 2.6f * s, p(12f, 12f))
            }
            Ico.GRID -> {
                val r = CornerRadius(1.5f * s)
                drawRoundRect(color, p(4f, 4f), Size(6f * s, 6f * s), r)
                drawRoundRect(color, p(14f, 4f), Size(6f * s, 6f * s), r)
                drawRoundRect(color, p(4f, 14f), Size(6f * s, 6f * s), r)
                drawRoundRect(color, p(14f, 14f), Size(6f * s, 6f * s), r)
            }
        }
    }
}

/** Botão redondo com ícone. */
@Composable
fun IconBtn(
    kind: Ico,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    tint: Color = TextMain,
    iconSize: Dp = 24.dp,
    boxSize: Dp = NickDesign.touch,
) {
    Box(
        modifier.size(boxSize).clip(CircleShape).clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { PlayerIcon(kind, tint, Modifier.size(iconSize)) }
}
