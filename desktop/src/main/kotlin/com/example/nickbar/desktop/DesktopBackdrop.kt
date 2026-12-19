package com.example.nickbar.desktop

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

private const val FULL_TURN = 6.2831855f
private data class BackdropParticle(val x:Float,val y:Float,val phase:Float,val radius:Float)
// Same seeded positions, radii and orbital motion as NickBar Android.
// Add a few particles on larger monitors without increasing their size.
private val desktopParticles=Random(73).let{random->
    List(50){BackdropParticle(random.nextFloat(),random.nextFloat(),random.nextFloat()*FULL_TURN,1f+random.nextFloat()*2.6f)}
}

@Composable
internal fun Modifier.desktopBackdrop(accent:Color,animated:Boolean,visible:Boolean=true):Modifier {
    if(!visible)return this
    val phase=if(animated){
        val transition=rememberInfiniteTransition(label=tr("NickBar wallpaper"))
        transition.animateFloat(0f,FULL_TURN,infiniteRepeatable(tween(18000,easing=LinearEasing)),label=tr("Wallpaper orbit"))
    }else remember{mutableFloatStateOf(0f)}
    return drawWithCache {
        val glow=Brush.radialGradient(listOf(accent.copy(alpha=.16f),Color.Transparent),
            center=Offset(size.width*.79f,size.height*.14f),radius=(size.maxDimension*.73f).coerceAtLeast(1f))
        val lowerGlow=Brush.radialGradient(listOf(accent.copy(alpha=.09f),Color.Transparent),
            center=Offset(size.width*.06f,size.height*.86f),radius=(size.maxDimension*.50f).coerceAtLeast(1f))
        val stroke=Stroke(width=density*.75f)
        val radiusScale=density
        val count=(25*size.width/(density*1000f)).toInt().coerceIn(25,desktopParticles.size)
        onDrawBehind {
            drawRect(glow)
            drawRect(lowerGlow)
            // Observe phase in the draw pass only, without recomposing the library on every frame.
            val angle=phase.value
            for(i in 0 until count){
                val particle=desktopParticles[i]
                val orbit=angle+particle.phase
                val center=Offset((particle.x+.016f*cos(orbit))*size.width,(particle.y+.026f*sin(orbit))*size.height)
                val radius=particle.radius*radiusScale
                val opacity=.15f+.05f*cos(orbit)
                if(i%4==0)drawCircle(accent.copy(alpha=opacity+.06f),radius,center,style=stroke)
                else drawCircle(accent.copy(alpha=opacity),radius,center)
            }
        }
    }
}
