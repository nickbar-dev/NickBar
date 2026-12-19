package com.example.nickbar.desktop

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.gestures.ScrollableState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Job
import androidx.compose.ui.focus.onFocusChanged
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.exp

// Retarget the accumulated wheel distance every frame, rather than launching
// a new animation for every notch. Normal drag, selection and scrollbar stay native.
@Composable internal fun Modifier.smoothWheel(state:ScrollableState,motion:Boolean=LocalDialogMotion.current):Modifier {
    if(!motion)return this
    val frameScope=rememberCoroutineScope()
    return pointerInput(state,frameScope){
            var pending=0f
            var wheelJob:Job?=null
            try{awaitPointerEventScope {
                while(true){
                    val event=awaitPointerEvent(PointerEventPass.Initial)
                    if(event.type==PointerEventType.Press){
                        wheelJob?.cancel();wheelJob=null;pending=0f
                    }
                    if(event.type==PointerEventType.Scroll&&!event.changes.any{it.isConsumed}){
                        val dy=event.changes.sumOf{it.scrollDelta.y.toDouble()}.toFloat()
                        if(dy!=0f&&(if(dy>0)state.canScrollForward else state.canScrollBackward)){
                            val limit=size.height.toFloat().coerceAtLeast(1f)*2
                            pending=(pending+dy*42.dp.toPx()).coerceIn(-limit,limit)
                            event.changes.forEach{it.consume()}
                            if(wheelJob?.isActive!=true)wheelJob=frameScope.launch{
                                try{
                                    state.scroll{
                                        var last=0L
                                        while(abs(pending)>.4f){
                                            val now=withFrameNanos{it}
                                            val dt=if(last==0L)1f/60f else ((now-last)/1e9).toFloat().coerceIn(.001f,.05f)
                                            last=now
                                            val step=pending*(1f-exp(-dt/.065f))
                                            val consumed=scrollBy(step)
                                            pending-=step
                                            if(abs(consumed)<.1f&&abs(step)>1f){pending=0f;break}
                                        }
                                    }
                                }finally{if(wheelJob===currentCoroutineContext()[Job])pending=0f}
                            }
                        }
                    }
                }
            }}finally{wheelJob?.cancel()}
    }
}

@Composable internal fun Modifier.smoothVerticalScroll(state:ScrollState):Modifier =
    smoothWheel(state).verticalScroll(state)


internal class TextEntryFocus {
    private val fields=mutableSetOf<Any>()
    val active get()=fields.isNotEmpty()
    fun update(key:Any,focused:Boolean){if(focused)fields.add(key)else fields.remove(key)}
}
internal val LocalTextEntryFocus=staticCompositionLocalOf{TextEntryFocus()}
@Composable internal fun Modifier.playerTextEntry():Modifier{
    val tracker=LocalTextEntryFocus.current
    val key=remember{Any()}
    DisposableEffect(tracker,key){onDispose{tracker.update(key,false)}}
    return onFocusChanged{tracker.update(key,it.hasFocus)}
}
