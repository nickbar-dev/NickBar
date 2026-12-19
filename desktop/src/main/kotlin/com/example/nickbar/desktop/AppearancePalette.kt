package com.example.nickbar.desktop

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.roundToInt

@Composable internal fun SettingToggle(title:String,description:String,checked:Boolean,onChecked:(Boolean)->Unit){
    Row(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surface.copy(alpha=.65f),RoundedCornerShape(12.dp)).padding(12.dp),
        verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)){
        Column(Modifier.weight(1f)){
            Text(title);Text(description,color=MaterialTheme.colorScheme.onSurfaceVariant,fontSize=12.sp)
        }
        Switch(checked,onChecked)
    }
}

@Composable internal fun AccentPalette(accent:Color,onAccent:(Color)->Unit){
    val initial=remember{java.awt.Color.RGBtoHSB((accent.red*255).roundToInt(),(accent.green*255).roundToInt(),(accent.blue*255).roundToInt(),null)}
    var hue by remember{mutableFloatStateOf(initial[0])}
    var saturation by remember{mutableFloatStateOf(initial[1])}
    var value by remember{mutableFloatStateOf(initial[2])}
    var lastSent by remember{mutableStateOf(accent)}
    LaunchedEffect(accent){
        if(accent!=lastSent){
            val hsb=java.awt.Color.RGBtoHSB((accent.red*255).roundToInt(),(accent.green*255).roundToInt(),(accent.blue*255).roundToInt(),null)
            hue=hsb[0];saturation=hsb[1];value=hsb[2];lastSent=accent
        }
    }
    val latestCallback by rememberUpdatedState(onAccent)
    fun apply(){
        val rgb=java.awt.Color.getHSBColor(hue,saturation,value)
        val c=Color(rgb.red,rgb.green,rgb.blue);lastSent=c;latestCallback(c)
    }
    fun sv(x:Float,y:Float){saturation=x.coerceIn(0f,1f);value=(1f-y).coerceIn(0f,1f);apply()}
    fun setHue(x:Float){hue=x.coerceIn(0f,1f);apply()}
    val fullHue=Color.hsv(hue*360f,1f,1f)
    val shape=RoundedCornerShape(12.dp)
    val hex="#%02X%02X%02X".format((accent.red*255).roundToInt(),(accent.green*255).roundToInt(),(accent.blue*255).roundToInt())
    var hexText by remember(accent){mutableStateOf(hex)}
    Column(Modifier.widthIn(max=620.dp).fillMaxWidth(),verticalArrangement=Arrangement.spacedBy(10.dp)){
        Text(tr("Cor de destaque"),fontSize=15.sp)
        Canvas(Modifier.fillMaxWidth().height(180.dp).clip(shape).semantics{contentDescription=tr("Paleta de saturação e brilho")}
            .pointerInput(Unit){detectTapGestures{sv(it.x/size.width,it.y/size.height)}}
            .pointerInput(Unit){detectDragGestures(onDragStart={sv(it.x/size.width,it.y/size.height)}){change,_->change.consume();sv(change.position.x/size.width,change.position.y/size.height)}}){
            drawRect(Brush.horizontalGradient(listOf(Color.White,fullHue)))
            drawRect(Brush.verticalGradient(listOf(Color.Transparent,Color.Black)))
            val point=Offset((saturation*size.width).coerceIn(8.dp.toPx(),size.width-8.dp.toPx()),((1f-value)*size.height).coerceIn(8.dp.toPx(),size.height-8.dp.toPx()))
            drawCircle(Color.Black,8.dp.toPx(),point,style=Stroke(3.dp.toPx()))
            drawCircle(Color.White,7.dp.toPx(),point,style=Stroke(2.dp.toPx()))
        }
        Text(tr("Matiz"),fontSize=13.sp)
        Canvas(Modifier.fillMaxWidth().height(24.dp).clip(shape).semantics{contentDescription=tr("Escolher matiz")}
            .pointerInput(Unit){detectTapGestures{setHue(it.x/size.width)}}
            .pointerInput(Unit){detectDragGestures(onDragStart={setHue(it.x/size.width)}){change,_->change.consume();setHue(change.position.x/size.width)}}){
            drawRect(Brush.horizontalGradient(listOf(Color.Red,Color.Yellow,Color.Green,Color.Cyan,Color.Blue,Color.Magenta,Color.Red)))
            val x=(hue*size.width).coerceIn(9.dp.toPx(),size.width-9.dp.toPx())
            drawCircle(Color.Black,9.dp.toPx(),Offset(x,center.y),style=Stroke(3.dp.toPx()))
            drawCircle(Color.White,8.dp.toPx(),Offset(x,center.y),style=Stroke(2.dp.toPx()))
        }
        Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)){
            Box(Modifier.size(45.dp).clip(shape).background(accent).border(1.dp,MaterialTheme.colorScheme.outline,shape))
            OutlinedTextField(hexText,{hexText=it.take(7)},label={Text("HEX")},singleLine=true,modifier=Modifier.weight(1f).playerTextEntry())
            OutlinedButton(enabled=hexText.matches(Regex("#?[0-9a-fA-F]{6}")),onClick={
                val rgb=hexText.removePrefix("#").toInt(16)
                val hsb=java.awt.Color.RGBtoHSB(rgb shr 16 and 255,rgb shr 8 and 255,rgb and 255,null)
                hue=hsb[0];saturation=hsb[1];value=hsb[2];apply()
            }){Text(tr("Aplicar"))}
        }
        // Accessible alternatives to direct pointer interaction.
        Text(tr("Saturação · {0}%", ((saturation*100).roundToInt())),fontSize=12.sp)
        WaveSeek(saturation,false,true,{saturation=it;apply()},{},Modifier.fillMaxWidth(),false,false,tr("Saturação"))
        Text(tr("Brilho · {0}%", ((value*100).roundToInt())),fontSize=12.sp)
        WaveSeek(value,false,true,{value=it;apply()},{},Modifier.fillMaxWidth(),false,false,tr("Brilho"))
        Text(tr("Matiz · {0}°", ((hue*360).roundToInt())),fontSize=12.sp)
        WaveSeek(hue,false,true,{setHue(it)},{},Modifier.fillMaxWidth(),false,false,tr("Matiz"))
    }
}
