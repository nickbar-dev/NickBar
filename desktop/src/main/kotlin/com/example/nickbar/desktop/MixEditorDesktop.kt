package com.example.nickbar.desktop

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.VerticalScrollbar
import androidx.compose.foundation.rememberScrollbarAdapter
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.Path as DrawPath
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.nickbar.*
import kotlinx.coroutines.*
import org.jaudiotagger.audio.AudioFileIO
import org.jaudiotagger.tag.FieldKey
import java.nio.file.Files
import java.nio.file.Path
import java.util.Locale
import kotlin.math.*

private val beatColor=Color(0xFF61D9A4)
private val eqColor=Color(0xFFFFCB6B)
private val filterColor=Color(0xFF66C7FF)
private fun mixTime(ms:Long)=String.format(Locale.ROOT,"%02d:%02d.%01d",ms/60000,ms/1000%60,ms/100%10)
private fun bpmValue(s:String)=s.replace(',','.').toDoubleOrNull()?.takeIf{it in 30.0..300.0}
private fun beatMs(s:String)=bpmValue(s)?.let{(60000/it).roundToLong()}?:0L
private fun bpmText(bpm:Double)=String.format(Locale.ROOT,"%.2f",bpm).trimEnd('0').trimEnd('.')
private fun maxMixDuration(a:LocalTrack,b:LocalTrack,p:MixPlan)=minOf(45_000L,(45_000*p.outRate).toLong(),a.durationMs,mixMaxOutgoing(b.durationMs-1,p.outRate,p.inRate)).coerceAtLeast(0)
private fun gridFor(wave:Wave?,bpm:String,manual:String):MixBeatGrid?{
    val v=bpmValue(bpm)?:return null
    val phase=(if(manual.isBlank())wave?.grid?.phaseMs else manual.toLongOrNull())?:return null
    return MixBeatGrid(v.toFloat(),phase,wave?.grid?.confidence?:0f)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable internal fun MixDialog(first:LocalTrack,second:LocalTrack,initial:SavedMix?,engine:AudioEngine,onDismiss:()->Unit,onSave:(MixPlan,Long?,Long?)->Unit) {
    var p by remember(first.path,second.path){mutableStateOf(initial?.plan?.let{it.copy(endMs=it.endMs?:first.durationMs)}?:MixPlan(8000,first.durationMs))}
    var waveA by remember{mutableStateOf<Wave?>(null)}
    var waveB by remember{mutableStateOf<Wave?>(null)}
    var bpmA by remember{mutableStateOf(if(p.outBeatMs>0)bpmText(60000.0/p.outBeatMs)else "")}
    var bpmB by remember{mutableStateOf(if(p.inBeatMs>0)bpmText(60000.0/p.inBeatMs)else "")}
    var phaseA by remember{mutableStateOf(initial?.outPhaseMs?.toString().orEmpty())}
    var phaseB by remember{mutableStateOf(initial?.inPhaseMs?.toString().orEmpty())}
    var snap by remember{mutableStateOf(false)}
    var showOverview by remember{mutableStateOf(false)}
    var status by remember{mutableStateOf(tr("Analisando faixas…"))}
    var working by remember{mutableStateOf(false)}
    val scope=rememberCoroutineScope()
    val preview=remember{AudioEngine()}
    var previewFile by remember{mutableStateOf<Path?>(null)}
    DisposableEffect(Unit){onDispose{preview.close();previewFile?.let{runCatching{Files.deleteIfExists(it)}}}}
    val plan=p.copy(outBeatMs=beatMs(bpmA),inBeatMs=beatMs(bpmB))
    val bounds=plan.bounds(first.durationMs,second.durationMs,1f)
    val gA=gridFor(waveA,bpmA,phaseA);val gB=gridFor(waveB,bpmB,phaseB)
    val maxLength=maxMixDuration(first,second,p)
    val valid=bounds?.let{it.optionsFit&&it.length==plan.overlapMs&&it.playbackLengthMs in 100..45_000}==true
    fun adjust(next:MixPlan,desiredStart:Long?=null,desiredCue:Long?=null,align:Boolean=false){
        val limit=maxMixDuration(first,second,next)
        if(limit<100)return
        val length=next.overlapMs.coerceIn(100L,limit)
        val maxStart=(first.durationMs-length).coerceAtLeast(0L)
        val maxCue=(second.durationMs-mixIncomingSpan(length,next.outRate,next.inRate)-1).coerceAtLeast(0L)
        val start=(desiredStart?:((next.endMs?:first.durationMs)-length)).coerceIn(0,maxStart)
        val cue=(desiredCue?:next.incomingMs).coerceIn(0,maxCue)
        val a=if(align&&desiredStart!=null&&snap)gA?.snapWithin(start,0,maxStart)?:start else start
        val b=if(align&&desiredCue!=null&&snap)gB?.snapWithin(cue,0,maxCue)?:cue else cue
        p=next.copy(overlapMs=length,endMs=a+length,incomingMs=b)
    }
    val rates=if(gA!=null&&gB!=null&&bounds!=null)BeatTimeline.syncRates(gA.bpm.toDouble(),gB.bpm.toDouble(),p.outRate)else null
    fun alignBeats(){
        val pair=rates?:return
        val start=(p.endMs?:first.durationMs)-p.overlapMs
        snap=true
        adjust(p.copy(outRate=pair.outgoing(),inRate=pair.incoming()),desiredStart=start,desiredCue=p.incomingMs,align=true)
        status=tr("Ajuste de BPM e encaixe aplicados; confira os marcadores na grade estimada.")
    }
    fun resizeOverlap(length:Long){
        val next=p.copy(overlapMs=length)
        if(snap)adjust(next,desiredStart=(p.endMs?:first.durationMs)-length,desiredCue=p.incomingMs,align=true)
        else adjust(next)
    }
    LaunchedEffect(first.path,second.path){
        adjust(p)
        suspend fun load(track:LocalTrack):Pair<Wave?,Double?>{
            val wave=try{analyze(engine,track)}catch(e:CancellationException){throw e}catch(_:Exception){null}
            val tagged=withContext(Dispatchers.IO){runCatching{AudioFileIO.read(track.path.toFile()).tag?.getFirst(FieldKey.BPM)?.let(::bpmValue)}.getOrNull()}
            return wave to tagged
        }
        val (a,b)=coroutineScope{val x=async{load(first)};val y=async{load(second)};x.await() to y.await()}
        waveA=a.first;waveB=b.first
        if(bpmA.isBlank())bpmA=(a.first?.grid?.bpm?.toDouble()?:a.second)?.let(::bpmText).orEmpty()
        if(bpmB.isBlank())bpmB=(b.first?.grid?.bpm?.toDouble()?:b.second)?.let(::bpmText).orEmpty()
        status=if(a.first?.grid==null||b.first?.grid==null)tr("Grade parcial ou indisponível; ajuste BPM e fase manualmente.") else tr("BPM e fase estimados; ajuste manualmente quando necessário.")
    }
    fun preset(curve:MixCurve){p=p.copy(curve=curve,eq=MixEq.NONE,filter=MixFilter.NONE,effect=MixEffect.NONE,loop=MixLoop.NONE)}
    NickDialog(onDismissRequest=onDismiss,wide=true,maxDialogWidth=1350.dp,title={Text(tr("Editar transição"))},text={
        BoxWithConstraints(Modifier.fillMaxWidth().heightIn(max=700.dp)){
            // Measure the actual dialog content after removing the platform width cap.
            val compact=maxWidth<690.dp
            val laneHeight=if(compact)124.dp else (maxHeight*.20f).coerceIn(96.dp,150.dp)
            val timeline:@Composable (Modifier)->Unit={m->
                Column(m,verticalArrangement=Arrangement.spacedBy(10.dp)){
                    val aStart=bounds?.start?:0L
                    val outSpan=bounds?.length?:p.overlapMs
                    val cue=bounds?.cue?:p.incomingMs
                    val inSpan=bounds?.virtualIncomingLength?:mixIncomingSpan(outSpan,p.outRate,p.inRate)
                    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(12.dp)){
                        MixTrackSummary(first,tr("SAÍDA"),gA,p.outRate,aStart,aStart+outSpan,Modifier.weight(1f))
                        MixTrackSummary(second,tr("ENTRADA"),gB,p.inRate,cue,bounds?.let{it.incomingPosition(it.end)}?:cue+inSpan,Modifier.weight(1f))
                    }
                    if(bounds!=null){
                        MixOverlap(waveA,waveB,gA,gB,bounds,laneHeight,
                            onMove={incoming,at->if(incoming)adjust(p,desiredCue=at)else adjust(p,desiredStart=at)},
                            onRelease={incoming->if(incoming)adjust(p,desiredCue=p.incomingMs,align=true)
                                else adjust(p,desiredStart=(p.endMs?:first.durationMs)-p.overlapMs,align=true)})
                    }else Text(tr("Trecho indisponível"),color=MaterialTheme.colorScheme.onSurfaceVariant)
                    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp),verticalAlignment=Alignment.CenterVertically){
                        Button(onClick=::alignBeats,enabled=rates!=null,modifier=Modifier.weight(1f)){Text(tr("Alinhar batidas"))}
                        OutlinedButton(onClick={showOverview=!showOverview},modifier=Modifier.weight(1f)){Text(if(showOverview)tr("Ocultar faixas completas")else tr("Mostrar faixas completas"))}
                    }
                    if(showOverview){
                        MixOverview(first,waveA,aStart,outSpan,
                            {at->adjust(p,desiredStart=at,align=true)},{at->adjust(p,desiredStart=at)},{adjust(p,desiredStart=(p.endMs?:first.durationMs)-p.overlapMs,align=true)})
                        MixOverview(second,waveB,cue,bounds?.incomingLength?:inSpan,
                            {at->adjust(p,desiredCue=at,align=true)},{at->adjust(p,desiredCue=at)},{adjust(p,desiredCue=p.incomingMs,align=true)})
                    }
                    if(rates==null&&bounds!=null)Text(if(gA==null||gB==null)tr("É necessário conhecer o BPM e a fase de ambas as faixas.")else tr("BPMs distantes demais para a faixa de velocidade disponível. Ajuste a interpretação do BPM (½× ou 2×), se necessário."),fontSize=11.sp,color=MaterialTheme.colorScheme.onSurfaceVariant)
                    val bars=if(gA!=null)gA.intervalMs*4 else beatMs(bpmA)*4.0
                    Text(tr("Compassos · 4 batidas (4/4 presumido)"),fontSize=12.sp,color=MaterialTheme.colorScheme.onSurfaceVariant)
                    FlowRow(horizontalArrangement=Arrangement.spacedBy(6.dp)){
                        listOf(1,2,4,8,16).forEach{n->
                            val length=(bars*n).roundToLong()
                            FilterChip(selected=bars>0&&abs(p.overlapMs-length)<30,onClick={resizeOverlap(length)},
                                enabled=bars>0&&length in 100..maxLength,label={Text("$n")})
                        }
                    }
                    if(bars>0)Text(tr("Duração selecionada: {0} compassos", (String.format(Locale.ROOT,"%.2f",p.overlapMs/bars))),fontSize=12.sp,color=MaterialTheme.colorScheme.onSurfaceVariant)
                    FlowRow(horizontalArrangement=Arrangement.spacedBy(12.dp),verticalArrangement=Arrangement.spacedBy(4.dp)){
                        Text("● Volume",color=MaterialTheme.colorScheme.primary,fontSize=12.sp)
                        Text("● EQ",color=eqColor,fontSize=12.sp)
                        Text("● Filtro",color=filterColor,fontSize=12.sp)
                        Text("│ Batidas",color=beatColor,fontSize=12.sp)
                        Text("│ Alinhadas",color=Color(0xFF92FFD0),fontSize=12.sp)
                    }
                    Text(tr("Arraste o trecho para deslocar o ponto; clique ou arraste na visão geral para localizar outra região."),fontSize=12.sp,color=MaterialTheme.colorScheme.onSurfaceVariant)
                    Row(verticalAlignment=Alignment.CenterVertically){Switch(snap,{enabled->
                        snap=enabled
                        if(enabled)adjust(p,desiredStart=(p.endMs?:first.durationMs)-p.overlapMs,desiredCue=p.incomingMs,align=true)
                    },enabled=gA!=null||gB!=null);Spacer(Modifier.width(8.dp));Text(tr("Encaixar na grade de batidas"))}
                    Text(trMessage(status),fontSize=12.sp,color=MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            val controls:@Composable (Modifier)->Unit={m->
                Column(m,verticalArrangement=Arrangement.spacedBy(10.dp)){
                    Text(tr("Predefinições"),fontWeight=FontWeight.Bold)
                    FlowRow(horizontalArrangement=Arrangement.spacedBy(6.dp)){
                        listOf(MixCurve.LINEAR to "Crossfade",MixCurve.EQUAL_POWER to tr("Potência igual"),MixCurve.SMOOTH to tr("Suave"),MixCurve.FADE_IN_CUT to tr("Corte na saída")).forEach{(curve,label)->
                            FilterChip(selected=p.curve==curve&&p.eq==MixEq.NONE&&p.filter==MixFilter.NONE&&p.effect==MixEffect.NONE&&p.loop==MixLoop.NONE,onClick={preset(curve)},label={Text(label)})
                        }
                    }
                    MixOption("Volume",p.curve,MixCurve.entries,::curveLabel){p=p.copy(curve=it)}
                    MixOption("Equalização",p.eq,MixEq.entries,{enumLabel(it)}){p=p.copy(eq=it)}
                    MixOption("Filtro",p.filter,MixFilter.entries,{enumLabel(it)}){p=p.copy(filter=it)}
                    MixOption("Efeito",p.effect,MixEffect.entries,{enumLabel(it)}){p=p.copy(effect=it)}
                    MixOption("Loop",p.loop,MixLoop.entries,{enumLabel(it)}){p=p.copy(loop=it)}
                    HorizontalDivider()
                    Text(tr("Duração da transição"),fontWeight=FontWeight.Bold)
                    Text(tr("Transição: {0}", (mixTime(bounds?.playbackLengthMs?:0))),fontSize=14.sp)
                    val cap=maxLength.coerceAtLeast(101L)
                    Slider(p.overlapMs.toFloat().coerceIn(100f,cap.toFloat()),{resizeOverlap(it.roundToLong())},enabled=maxLength>=100,valueRange=100f..cap.toFloat())
                    HorizontalDivider()
                    Text(tr("Ritmo e sincronização"),fontWeight=FontWeight.Bold)
                    Row(horizontalArrangement=Arrangement.spacedBy(8.dp)){
                        OutlinedTextField(bpmA,{bpmA=it.take(7)},label={Text(tr("BPM saída"))},modifier=Modifier.weight(1f).playerTextEntry(),singleLine=true)
                        OutlinedTextField(bpmB,{bpmB=it.take(7)},label={Text(tr("BPM entrada"))},modifier=Modifier.weight(1f).playerTextEntry(),singleLine=true)
                    }
                    Row(horizontalArrangement=Arrangement.spacedBy(8.dp)){
                        OutlinedTextField(phaseA,{phaseA=it.take(9)},label={Text(tr("Fase saída (ms)"))},placeholder={Text(waveA?.grid?.phaseMs?.toString()?:tr("Sem fase"))},modifier=Modifier.weight(1f).playerTextEntry(),singleLine=true)
                        OutlinedTextField(phaseB,{phaseB=it.take(9)},label={Text(tr("Fase entrada (ms)"))},placeholder={Text(waveB?.grid?.phaseMs?.toString()?:tr("Sem fase"))},modifier=Modifier.weight(1f).playerTextEntry(),singleLine=true)
                    }
                    Text(tr("Fase = posição de referência da grade, não necessariamente o início de um compasso."),fontSize=11.sp,color=MaterialTheme.colorScheme.onSurfaceVariant)
                    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)){
                        MixBpmOctave(tr("BPM saída"),bpmA,Modifier.weight(1f)){bpmA=it;snap=false}
                        MixBpmOctave(tr("BPM entrada"),bpmB,Modifier.weight(1f)){bpmB=it;snap=false}
                    }
                    OutlinedButton(enabled=rates!=null,onClick=::alignBeats,modifier=Modifier.fillMaxWidth()){Text(tr("Sincronizar BPM e batidas"))}
                    val effectiveA=bpmValue(bpmA)?.times(p.outRate)
                    val effectiveB=bpmValue(bpmB)?.times(p.inRate)
                    Text(tr("Saída {0}× · {1} BPM", ("%.2f".format(p.outRate)), (effectiveA?.let(::bpmText)?:"—")))
                    Slider(p.outRate,{adjust(p.copy(outRate=it))},valueRange=.8f..1.25f)
                    Text(tr("Entrada {0}× · {1} BPM", ("%.2f".format(p.inRate)), (effectiveB?.let(::bpmText)?:"—")))
                    Slider(p.inRate,{adjust(p.copy(inRate=it))},valueRange=.8f..1.25f)
                    Row(verticalAlignment=Alignment.CenterVertically){Switch(p.preservePitch,{p=p.copy(preservePitch=it)});Spacer(Modifier.width(8.dp));Text(tr("Preservar tonalidade"))}
                    if(!valid)Text(tr("Ajuste duração, pontos ou opções para continuar."),color=MaterialTheme.colorScheme.error)
                }
            }
            if(compact)Column(Modifier.fillMaxWidth().smoothVerticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(20.dp)){
                timeline(Modifier.fillMaxWidth());controls(Modifier.fillMaxWidth())
            }else Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(16.dp)){
                MixEditorPane(Modifier.weight(1.5f),timeline)
                MixEditorPane(Modifier.weight(1f),controls)
            }
        }
    },confirmButton={Button(onClick={onSave(plan,gA?.phaseMs,gB?.phaseMs)},enabled=valid&&!working){Text(tr("Salvar"))}},dismissButton={
        OutlinedButton(onClick={preview.stop();status=tr("Prévia interrompida.")},enabled=!working){Text(tr("Parar"))}
        OutlinedButton(enabled=!working&&valid,onClick={
            working=true;status=tr("Preparando prévia…");engine.stop();preview.stop()
            scope.launch{try{
                val result=renderMix(engine,first,second,plan)
                val file=withContext(Dispatchers.IO){Files.createTempFile("nickbar-preview-", ".wav").also{writeWave(result.pcm(),it)}}
                previewFile?.let{runCatching{Files.deleteIfExists(it)}};previewFile=file
                preview.play(file);status=tr("Reproduzindo prévia.")
            }catch(e:CancellationException){throw e}catch(e:Exception){status=e.message?:tr("Falha na prévia")}finally{working=false}}
        }){Text(tr("Ouvir prévia"))}
        OutlinedButton(onClick=onDismiss){Text(tr("Fechar"))}
    })
}

@Composable private fun MixTrackSummary(track:LocalTrack,label:String,grid:MixBeatGrid?,rate:Float,start:Long,end:Long,modifier:Modifier){
    Column(modifier,verticalArrangement=Arrangement.spacedBy(3.dp)){
        Text(label,color=MaterialTheme.colorScheme.primary,fontSize=11.sp,fontWeight=FontWeight.Bold)
        Text(track.title,fontWeight=FontWeight.SemiBold,maxLines=1,overflow=TextOverflow.Ellipsis)
        Text("${mixTime(start)} – ${mixTime(end.coerceAtMost(track.durationMs))}",fontSize=12.sp)
        Text(grid?.let{tr("{0} BPM efetivos", (bpmText(it.bpm.toDouble()*rate)))}?:tr("Grade desconhecida"),fontSize=11.sp,color=MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable private fun MixBpmOctave(label:String,value:String,modifier:Modifier,onChange:(String)->Unit){
    Column(modifier){
        Text(label,fontSize=11.sp)
        Row(horizontalArrangement=Arrangement.spacedBy(4.dp)){
            listOf(.5 to "½×",2.0 to "2×").forEach{(factor,title)->
                val adjusted=bpmValue(value)?.times(factor)
                OutlinedButton(onClick={adjusted?.let{onChange(bpmText(it))}},enabled=adjusted!=null&&adjusted in 30.0..300.0,
                    modifier=Modifier.weight(1f),contentPadding=PaddingValues(horizontal=4.dp)){Text(title)}
            }
        }
    }
}

@Composable private fun MixOverlap(a:Wave?,b:Wave?,gridA:MixBeatGrid?,gridB:MixBeatGrid?,range:MixBounds,laneHeight:Dp,
    onMove:(Boolean,Long)->Unit,onRelease:(Boolean)->Unit){
    val accent=MaterialTheme.colorScheme.primary
    val surface=MaterialTheme.colorScheme.surface
    val current by rememberUpdatedState(range)
    val move by rememberUpdatedState(onMove)
    val release by rememberUpdatedState(onRelease)
    val beatsA=remember(gridA,range.start,range.length){
        if(gridA==null)doubleArrayOf()else BeatTimeline.beats(gridA.bpm.toDouble(),gridA.phaseMs,range.start,range.length,1.0,0L)
    }
    val beatsB=remember(gridB,range.cue,range.length,range.ratio,range.loopMs){
        if(gridB==null)doubleArrayOf()else BeatTimeline.beats(gridB.bpm.toDouble(),gridB.phaseMs,range.cue,range.length,range.ratio,range.loopMs)
    }
    val tolerance=minOf(35.0*range.outRate,(gridA?.intervalMs?:0.0)*.12,(gridB?.intervalMs?:0.0)/range.ratio*.12)
    Canvas(Modifier.fillMaxWidth().height(laneHeight*2f+34.dp).clip(RoundedCornerShape(12.dp)).background(surface)
        .pointerInput(Unit){
            var incoming=false
            var anchor=0.0
            var span=0.0
            detectDragGestures(onDragStart={point->
                incoming=point.y>size.height/2f
                anchor=(if(incoming)current.cue else current.start).toDouble()
                span=current.length*(if(incoming)current.ratio else 1.0)
            },onDragEnd={release(incoming)},onDragCancel={release(incoming)}){change,delta->
                change.consume()
                anchor-=delta.x/size.width.coerceAtLeast(1)*span
                move(incoming,anchor.roundToLong())
            }
        }){
        val band=34.dp.toPx().coerceAtMost(size.height*.25f)
        val lane=(size.height-band)/2f
        val middle=size.height/2f
        fun beatX(time:Double)=(time/range.length*size.width).toFloat().coerceIn(0f,size.width)
        for(incoming in listOf(false,true)){
            val wave=if(incoming)b else a
            val beats=if(incoming)beatsB else beatsA
            val top=if(incoming)lane+band else 0f
            val center=top+lane/2f
            for(time in beats){
                val x=beatX(time)
                drawLine(Color.White.copy(alpha=.13f),Offset(x,top),Offset(x,top+lane))
            }
            if(incoming&&range.loopMs>0){
                val x1=beatX(range.loopMs/range.ratio)
                val x2=beatX(2.0*range.loopMs/range.ratio)
                drawRect(eqColor.copy(alpha=.08f),Offset(0f,top),Size(x2,lane))
                drawLine(eqColor.copy(alpha=.8f),Offset(x1,top),Offset(x1,top+lane),2.dp.toPx(),pathEffect=PathEffect.dashPathEffect(floatArrayOf(5.dp.toPx(),4.dp.toPx())))
            }
            val count=size.width.toInt().coerceIn(1,720)
            val w=size.width/count
            if(wave!=null)for(i in 0 until count){
                val fraction=(i+.5)/count
                val source=if(incoming)range.cue+range.incomingOffset(range.length*range.ratio*fraction)else range.start+range.length*fraction
                val k=wave.index(source)
                val x=(i+.5f)*w
                listOf(wave.treble[k] to Color(0xFFB6A68B),wave.mid[k] to Color(0xFF6994B2),wave.bass[k] to Color(0xFF786CAA)).forEach{(v,c)->
                    val h=v.coerceIn(0f,1f)*lane*.44f
                    drawLine(c.copy(alpha=.65f),Offset(x,center-h),Offset(x,center+h),strokeWidth=w.coerceAtLeast(1f))
                }
            }
            val colors=listOf(accent,eqColor,filterColor)
            for(kind in 0..2){
                val path=DrawPath()
                for(i in 0..100){
                    val t=i/100f;val tone=range.tone(t,incoming)
                    val value=when(kind){0->range.gain(t,incoming);1->tone.low;else->if(tone.hp>20f)1f-log10(tone.hp/20f)/log10(200f)else 1f+log10(tone.lp/20000f)/log10(40f)}
                    val x=t*size.width;val y=top+lane*(.94f-.88f*value.coerceIn(0f,1f))
                    if(i==0)path.moveTo(x,y)else path.lineTo(x,y)
                }
                val dash=when(kind){1->PathEffect.dashPathEffect(floatArrayOf(8.dp.toPx(),5.dp.toPx()));2->PathEffect.dashPathEffect(floatArrayOf(2.dp.toPx(),4.dp.toPx()));else->null}
                drawPath(path,colors[kind],style=Stroke(width=if(kind==0)3.dp.toPx()else 1.5.dp.toPx(),pathEffect=dash))
            }
        }
        // Both rows share exactly the same overlap time axis as their waveforms.
        val matched=Color(0xFF92FFD0)
        drawRect(Color(0xFF18221F),Offset(0f,lane),Size(size.width,band))
        drawLine(beatColor.copy(alpha=.22f),Offset(0f,middle),Offset(size.width,middle),.8.dp.toPx())
        val gap=minOf(2.5.dp.toPx(),band*.10f)
        val edge=minOf(4.dp.toPx(),band*.12f)
        fun markerWidth(grid:MixBeatGrid?,ratio:Double):Float{
            val spacing=((grid?.intervalMs?:range.length.toDouble())/ratio/range.length*size.width).toFloat()
            return minOf(2.5.dp.toPx(),(spacing*.36f).coerceAtLeast(.75f))
        }
        val widthA=markerWidth(gridA,1.0)
        val widthB=markerWidth(gridB,range.ratio)
        for(time in beatsA){
            val other=BeatTimeline.nearest(beatsB,time)
            val aligned=other.isFinite()&&abs(other-time)<=tolerance
            val x=beatX(time)
            drawLine(if(aligned)matched else beatColor,Offset(x,lane+edge),Offset(x,middle-gap),widthA,cap=StrokeCap.Round)
            if(aligned)drawLine(matched,Offset(x,middle-gap),Offset(beatX(other),middle+gap),minOf(widthA,widthB),cap=StrokeCap.Round)
        }
        for(time in beatsB){
            val other=BeatTimeline.nearest(beatsA,time)
            val aligned=other.isFinite()&&abs(other-time)<=tolerance
            val x=beatX(time)
            drawLine(if(aligned)matched else beatColor,Offset(x,middle+gap),Offset(x,lane+band-edge),widthB,cap=StrokeCap.Round)
        }
    }
}

@Composable private fun MixOverview(track:LocalTrack,wave:Wave?,start:Long,span:Long,onOverview:(Long)->Unit,onDrag:(Long)->Unit,onRelease:()->Unit){
    val accent=MaterialTheme.colorScheme.primary
    val surface=MaterialTheme.colorScheme.surface
    val currentSpan by rememberUpdatedState(span)
    val move by rememberUpdatedState(onDrag)
    val jump by rememberUpdatedState(onOverview)
    val release by rememberUpdatedState(onRelease)
    val duration=track.durationMs.coerceAtLeast(1)
    Column(Modifier.fillMaxWidth(),verticalArrangement=Arrangement.spacedBy(5.dp)){
        Text(track.title,fontSize=12.sp,maxLines=1,overflow=TextOverflow.Ellipsis)
        Canvas(Modifier.fillMaxWidth().height(34.dp).clip(RoundedCornerShape(8.dp)).background(surface)
            .pointerInput(track.path){detectTapGestures{point->jump((point.x/size.width.coerceAtLeast(1)*duration-currentSpan/2).toLong())}}
            .pointerInput(track.path){detectDragGestures(onDragEnd={release()},onDragCancel={release()}){change,_->
                change.consume();move((change.position.x/size.width.coerceAtLeast(1)*duration-currentSpan/2).toLong())
            }}){
            val n=size.width.toInt().coerceIn(1,600)
            if(wave!=null)for(i in 0 until n){
                val lo=i*wave.peak.size/n;val hi=((i+1)*wave.peak.size/n).coerceAtLeast(lo+1).coerceAtMost(wave.peak.size)
                var peak=0f;for(k in lo until hi)peak=maxOf(peak,wave.peak[k])
                val x=i.toFloat()/n*size.width;val h=peak*size.height*.46f
                drawLine(accent.copy(alpha=.42f),Offset(x,size.height/2-h),Offset(x,size.height/2+h),size.width/n)
            }
            val a=(start.toDouble()/duration*size.width).toFloat().coerceIn(0f,size.width)
            val b=((start+span).toDouble()/duration*size.width).toFloat().coerceIn(a,size.width)
            drawRect(accent.copy(alpha=.22f),Offset(a,0f),Size(b-a,size.height))
            drawRect(accent,Offset(a,0f),Size((b-a).coerceAtLeast(1f),size.height),style=Stroke(1.5.dp.toPx()))
        }
        Text(tr("Visão geral · {0}", (mixTime(duration))),fontSize=11.sp,color=MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable private fun <T> MixOption(label:String,value:T,items:List<T>,display:(T)->String,onChange:(T)->Unit){
    var open by remember{mutableStateOf(false)}
    Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)){
        val marker=when(label){"Volume"->MaterialTheme.colorScheme.primary;"Equalização"->eqColor;"Filtro"->filterColor;else->MaterialTheme.colorScheme.onSurfaceVariant}
        Box(Modifier.size(4.dp,22.dp).clip(RoundedCornerShape(2.dp)).background(marker))
        Text(tr(label),modifier=Modifier.weight(.85f),fontSize=13.sp,fontWeight=FontWeight.Medium)
        Box(Modifier.weight(1.65f)){
            OutlinedButton(onClick={open=true},modifier=Modifier.fillMaxWidth(),contentPadding=PaddingValues(horizontal=10.dp,vertical=4.dp)){
                Text(display(value),Modifier.weight(1f),fontSize=12.sp,maxLines=2,overflow=TextOverflow.Ellipsis)
                Icon(Icons.Default.ExpandMore,contentDescription=null,modifier=Modifier.size(18.dp))
            }
            DropdownMenu(open,{open=false}){items.forEach{item->DropdownMenuItem(text={Text(display(item))},onClick={onChange(item);open=false})}}
        }
    }
}

// Each column has its own scroll position. The waveform stays in view while
// auditioning presets or reaching the advanced tempo controls on the right.
@Composable private fun MixEditorPane(modifier:Modifier,content:@Composable (Modifier)->Unit){
    val scroll=rememberScrollState()
    Surface(modifier,shape=RoundedCornerShape(18.dp),color=MaterialTheme.colorScheme.surface.copy(alpha=.55f)){
        Box(Modifier.fillMaxWidth().padding(12.dp)){
            content(Modifier.fillMaxWidth().padding(end=10.dp).smoothVerticalScroll(scroll))
            if(scroll.maxValue>0)VerticalScrollbar(
                adapter=rememberScrollbarAdapter(scroll),
                modifier=Modifier.align(Alignment.CenterEnd).fillMaxHeight().width(6.dp)
            )
        }
    }
}
