package com.example.nickbar

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

@Composable
internal fun TrackScrollbar(state: LazyListState, count: Int) {
    if (count < 2 || (!state.canScrollForward && !state.canScrollBackward)) return
    val label = ui(R.string.nb_scrollbar)
    val scope = rememberCoroutineScope()
    val railColor = PanelHi
    val thumbColor = Accent.copy(alpha = 0.8f)

    Canvas(
        Modifier.width(24.dp).fillMaxHeight().padding(vertical = 4.dp)
            .semantics {
                contentDescription = label
                progressBarRangeInfo = ProgressBarRangeInfo(scrollGeometry(state, count).fraction, 0f..1f)
                setProgress { fraction ->
                    scope.launch { state.scrollToItem((fraction.coerceIn(0f, 1f) * (count - 1)).roundToInt()) }
                    true
                }
            }
            .pointerInput(state, count) {
                var scrollJob: Job? = null
                awaitEachGesture {
                    val down = awaitFirstDown()
                    val height = size.height.toFloat()
                    val geometry = scrollGeometry(state, count)
                    val thumb = (height * geometry.visibleFraction).coerceIn(minOf(28.dp.toPx(), height), height)
                    val travel = height - thumb
                    if (travel <= 0f) return@awaitEachGesture
                    val top = travel * geometry.fraction
                    val grab = (down.position.y - top).takeIf { it in 0f..thumb } ?: thumb / 2f
                    var lastTarget = -1

                    fun jump(y: Float) {
                        val fraction = ((y - grab) / travel).coerceIn(0f, 1f)
                        val target = (fraction * geometry.lastStart).roundToInt().coerceIn(0, count - 1)
                        val index = if (fraction >= 1f) count - 1 else target
                        if (index != lastTarget) {
                            lastTarget = index
                            scrollJob?.cancel()
                            scrollJob = scope.launch { state.scrollToItem(index) }
                        }
                    }

                    down.consume()
                    if (down.position.y < top || down.position.y > top + thumb) jump(down.position.y)
                    while (true) {
                        val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                        if (!change.pressed) break
                        jump(change.position.y)
                        change.consume()
                    }
                }
            },
    ) {
        val geometry = scrollGeometry(state, count)
        val thumb = (size.height * geometry.visibleFraction)
            .coerceIn(minOf(28.dp.toPx(), size.height), size.height)
        val width = 4.dp.toPx()
        val x = (size.width - width) / 2f
        val corner = CornerRadius(width / 2f)
        drawRoundRect(railColor, Offset(x, 0f), Size(width, size.height), corner)
        drawRoundRect(thumbColor, Offset(x, (size.height - thumb) * geometry.fraction), Size(width, thumb), corner)
    }
}

private data class ScrollGeometry(val fraction: Float, val visibleFraction: Float, val lastStart: Float)

private fun scrollGeometry(state: LazyListState, count: Int): ScrollGeometry {
    val layout = state.layoutInfo
    val items = layout.visibleItemsInfo
    val viewport = (layout.viewportEndOffset - layout.viewportStartOffset).coerceAtLeast(1)
    val average = items.map { it.size }.average().takeIf { it.isFinite() && it > 0.0 }?.toFloat() ?: viewport.toFloat()
    val visible = (viewport / average).coerceIn(1f, count.coerceAtLeast(1).toFloat())
    val lastStart = (count - visible).coerceAtLeast(0f)
    val first = state.firstVisibleItemIndex + state.firstVisibleItemScrollOffset / average
    val fraction = when {
        !state.canScrollForward -> 1f
        lastStart == 0f -> 0f
        else -> (first / lastStart).coerceIn(0f, 1f)
    }
    return ScrollGeometry(fraction, visible / count.coerceAtLeast(1), lastStart)
}
