package com.example.nickbar

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.util.Locale

private fun colorHex(c: Color) = String.format(Locale.ROOT, "#%06X", c.toArgb() and 0xFFFFFF)
private fun fromHex(s: String): Color? {
    val digits = s.trim().removePrefix("#")
    if (digits.length != 6 || !digits.all { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' }) return null
    return Color(digits.toLong(16).toInt() or 0xFF000000.toInt())
}
private fun hsv(c: Color): FloatArray = FloatArray(3).also { android.graphics.Color.colorToHSV(c.toArgb(), it) }
private fun hsvColor(h: Float, s: Float, v: Float) =
    Color(android.graphics.Color.HSVToColor(floatArrayOf(h.coerceIn(0f,359.99f), s.coerceIn(0f,1f), v.coerceIn(0f,1f))))

@Composable
internal fun ThemeColorPicker() {
    val context = LocalContext.current
    val current = RawAccent
    var hue by rememberSaveable(current.toArgb()) { mutableFloatStateOf(hsv(current)[0]) }
    var saturation by rememberSaveable(current.toArgb()) { mutableFloatStateOf(hsv(current)[1]) }
    var value by rememberSaveable(current.toArgb()) { mutableFloatStateOf(hsv(current)[2]) }
    var hex by rememberSaveable(current.toArgb()) { mutableStateOf(colorHex(current)) }
    val draft = fromHex(hex) ?: hsvColor(hue, saturation, value)
    fun update(h: Float, s: Float, v: Float) {
        hue = h; saturation = s; value = v
        hex = colorHex(hsvColor(h, s, v))
    }
    val usable = readableAccent(draft)
    val foreground = accentForeground(usable)
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(NickDesign.gap)) {
        Text(ui(R.string.nb_theme_custom_color), fontWeight = FontWeight.SemiBold, color = TextMain, fontSize = 18.sp)
        Text(ui(R.string.nb_theme_custom_help), color = TextDim, fontSize = 14.sp, lineHeight = 20.sp)
        val areaLabel = ui(R.string.nb_theme_color_area)
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val squareHeight = (maxWidth * 0.63f).coerceIn(155.dp, 245.dp)
            val change by rememberUpdatedState<(Float, Float) -> Unit>({ x,y -> update(hue, x, 1f-y) })
            Canvas(Modifier.fillMaxWidth().height(squareHeight).clip(NickDesign.control)
                .pointerInput(Unit) {
                    awaitEachGesture {
                        val down = awaitFirstDown()
                        down.consume()
                        fun select(p: Offset) = change((p.x / size.width).coerceIn(0f,1f),
                            (p.y / size.height).coerceIn(0f,1f))
                        select(down.position)
                        while (true) {
                            val point = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                            if (!point.pressed) break
                            point.consume()
                            select(point.position)
                        }
                    }
                }.semantics { contentDescription = areaLabel }
            ) {
                drawRect(Brush.horizontalGradient(listOf(Color.White, hsvColor(hue, 1f, 1f))))
                drawRect(Brush.verticalGradient(listOf(Color.Transparent, Color.Black)))
                val p = Offset((saturation*size.width).coerceIn(8.dp.toPx(), size.width-8.dp.toPx()),
                    ((1f-value)*size.height).coerceIn(8.dp.toPx(), size.height-8.dp.toPx()))
                drawCircle(Color.Black, 9.dp.toPx(), p)
                drawCircle(Color.White, 7.dp.toPx(), p)
                drawCircle(draft, 5.dp.toPx(), p)
            }
        }
        val hueLabel = ui(R.string.nb_theme_hue)
        val changeHue by rememberUpdatedState<(Float) -> Unit>({ x -> update(x*359.99f, saturation, value) })
        Canvas(Modifier.fillMaxWidth().height(48.dp).pointerInput(Unit) {
            awaitEachGesture {
                val down = awaitFirstDown(); down.consume()
                fun select(p: Offset) = changeHue((p.x / size.width).coerceIn(0f,1f))
                select(down.position)
                while (true) {
                    val point = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                    if (!point.pressed) break
                    point.consume()
                    select(point.position)
                }
            }
        }.semantics { contentDescription = hueLabel }) {
            val top = size.height*.28f
            drawRoundRect(Brush.horizontalGradient((0..6).map { hsvColor((it*60f)%360f,1f,1f) }),
                topLeft = Offset(0f, top), size = androidx.compose.ui.geometry.Size(size.width, size.height-2*top),
                cornerRadius = androidx.compose.ui.geometry.CornerRadius(10.dp.toPx()))
            val x = (hue/360f*size.width).coerceIn(10.dp.toPx(), size.width-10.dp.toPx())
            drawCircle(Color.Black, 11.dp.toPx(), Offset(x, size.height/2))
            drawCircle(Color.White, 9.dp.toPx(), Offset(x, size.height/2))
            drawCircle(hsvColor(hue,1f,1f), 7.dp.toPx(), Offset(x, size.height/2))
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Box(Modifier.size(48.dp).clip(CircleShape).background(draft).border(1.dp, TextDim, CircleShape))
            NbField(value = hex, onValueChange = { next ->
                hex = next.take(7)
                fromHex(hex)?.let { c -> val a = hsv(c); hue = a[0]; saturation = a[1]; value = a[2] }
            }, label = { Text("HEX") }, singleLine = true, modifier = Modifier.weight(1f), isError = fromHex(hex) == null,
                shape = NickDesign.control)
            Box(Modifier.size(48.dp).clip(CircleShape).background(usable), contentAlignment = Alignment.Center) {
                Text("N", color = foreground, fontSize = 22.sp, fontWeight = FontWeight.Bold)
            }
        }
        if (usable.toArgb() != draft.toArgb()) Text(ui(R.string.nb_theme_contrast_help), color = TextDim, fontSize = 12.sp)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            NbTonalButton(onClick = { NickThemeStore.choose(context, NickTheme.PURPLE); val a=hsv(NickTheme.PURPLE.accent); update(a[0],a[1],a[2]) },
                modifier = Modifier.weight(1f)) { Text(ui(R.string.nb_theme_reset_purple)) }
            NbButton(onClick = { NickThemeStore.chooseCustom(context, draft) }, enabled = fromHex(hex) != null,
                modifier = Modifier.weight(1f)) { Text(ui(R.string.nb_aplicar)) }
        }
    }
}
