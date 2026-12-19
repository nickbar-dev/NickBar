package com.example.nickbar.desktop

import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path as DrawPath
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.nickbar.*
import kotlinx.coroutines.*
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import javax.swing.JFileChooser
import org.jaudiotagger.audio.AudioFileIO
import org.jaudiotagger.tag.FieldKey
import kotlin.math.*

@Composable internal fun AnimatedHeading(value: String, color: Color, modifier: Modifier = Modifier) {
    val fade = remember { Animatable(0f) }
    LaunchedEffect(value) { fade.snapTo(0f); fade.animateTo(1f, tween(330)) }
    Text(value, modifier, color = color.copy(alpha = .55f + .45f*fade.value), fontSize = 26.sp, fontWeight = FontWeight.Bold, maxLines = 1)
}

@Composable internal fun SpectrumPanel(engine: AudioEngine, modifier: Modifier = Modifier, spectrogram: Boolean = false,showHeader:Boolean=true,showPeaks:Boolean=true,motion:Boolean=true) {
    val accent=MaterialTheme.colorScheme.primary
    val surface=MaterialTheme.colorScheme.surface
    val soft=MaterialTheme.colorScheme.onSurfaceVariant
    val count=SpectrumAnalyzer.BANDS
    val columns=96
    val values=remember{FloatArray(count)}
    val peaks=remember{FloatArray(count)}
    val history=remember{Array(columns){FloatArray(count)}}
    val zero=remember{FloatArray(count)}
    var head by remember{mutableIntStateOf(0)}
    var tick by remember{mutableIntStateOf(0)}
    val foreground=LocalDesktopForeground.current
    DisposableEffect(engine,foreground){
        if(foreground)engine.acquireSpectrum()
        onDispose{if(foreground)engine.releaseSpectrum()}
    }
    LaunchedEffect(engine,spectrogram,foreground){
        if(!foreground)return@LaunchedEffect
        var last=0L;var nextHistory=0L
        history.forEach{it.fill(0f)};head=0
        while(true){
            // Once the paused visualization has decayed to silence, don't request frames.
            if(engine.snapshot().let{!it.playing()||it.paused()}&&peaks.all{it<.001f}&&values.all{it<.001f}){
                if(spectrogram&&history.any{row->row.any{it>.001f}}){
                    history.forEach{it.fill(0f)};head=0;tick++
                }
                delay(150);last=0L;continue
            }
            withFrameNanos{now->
                val dt=if(last==0L)1f/60f else ((now-last)/1e9).toFloat().coerceIn(.001f,.10f)
                last=now
                val active=engine.snapshot().let{it.playing()&&!it.paused()}
                val target=if(active)engine.spectrum() else zero
                for(i in values.indices){
                    val goal=target.getOrElse(i){0f}
                    val tau=if(goal>values[i]) .045f else .16f
                    values[i]+=(goal-values[i])*(1f-exp(-dt/tau))
                    // Match the Android peak markers: fast rise, slower independent fall.
                    peaks[i]=max(values[i],peaks[i]-dt*.35f).coerceIn(0f,1f)
                }
                if(spectrogram&&now>=nextHistory){
                    target.copyInto(history[head],endIndex=count);head=(head+1)%columns
                    nextHistory=now+35_000_000L
                }
                tick++
            }
        }
    }
    Column(modifier,verticalArrangement=Arrangement.spacedBy(6.dp)){
        androidx.compose.animation.AnimatedVisibility(showHeader,
            enter=androidx.compose.animation.fadeIn(tween(if(motion)360 else 0))+androidx.compose.animation.expandVertically(tween(if(motion)360 else 0)),
            exit=androidx.compose.animation.fadeOut(tween(if(motion)360 else 0))+androidx.compose.animation.shrinkVertically(tween(if(motion)360 else 0))){
        Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
            Text(if(spectrogram)tr("Espectrograma") else tr("Espectro de frequências"),Modifier.weight(1f),fontWeight=FontWeight.SemiBold)
            Text("PCM ${formatSampleRate(AudioEngine.OUTPUT_SAMPLE_RATE)}",color=soft,fontSize=11.sp)
        }}
        Row(Modifier.weight(1f).fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
            Column(Modifier.fillMaxHeight().width(43.dp),verticalArrangement=Arrangement.SpaceBetween,horizontalAlignment=Alignment.End){
                (if(spectrogram)listOf("20k","4,2k","890","190","40 Hz")else listOf("0 dB","−18","−36","−54","−72")).forEach{Text(it,color=soft,fontSize=10.sp,modifier=Modifier.padding(end=5.dp))}
            }
            Canvas(Modifier.weight(1f).fillMaxHeight().background(surface.copy(alpha=.65f),RoundedCornerShape(12.dp))){
                // Observe only the draw phase, not the whole composable tree.
                val frame=tick
                if(frame<0)return@Canvas
                if(spectrogram){
                    val cw=size.width/columns;val h=size.height/count
                    for(x in 0 until columns){
                        val row=history[(head+x)%columns]
                        for(y in 0 until count){
                            val v=row[y].coerceIn(0f,1f)
                            if(v>.015f)drawRect(accent.copy(alpha=v*v),Offset(x*cw,size.height-(y+1)*h),androidx.compose.ui.geometry.Size(cw+.5f,h+.5f))
                        }
                    }
                }else{
                    val w=size.width/count;val gap=min(3.dp.toPx(),w*.22f)
                    for(i in 0..4)drawLine(Color.White.copy(alpha=.075f),Offset(0f,size.height*i/4),Offset(size.width,size.height*i/4))
                    values.forEachIndexed{i,v->
                        val markerH=2.dp.toPx()
                        val separation=2.dp.toPx()
                        val graphHeight=(size.height-markerH-separation).coerceAtLeast(0f)
                        val h=graphHeight*v.coerceIn(0f,1f)
                        if(h>0)drawRoundRect(accent.copy(alpha=.45f+.55f*v),Offset(i*w+gap/2,size.height-h),
                            androidx.compose.ui.geometry.Size((w-gap).coerceAtLeast(.5f),h),androidx.compose.ui.geometry.CornerRadius(min(w*.22f,4.dp.toPx())))
                        if(showPeaks&&peaks[i]>.02f){
                            val y=(size.height-graphHeight*peaks[i]-markerH-separation).coerceAtLeast(0f)
                            drawRect(Color.White.copy(alpha=.94f),Offset(i*w+gap/2,y),androidx.compose.ui.geometry.Size((w-gap).coerceAtLeast(.5f),markerH))
                        }
                    }
                }
            }
        }
        if(spectrogram)Row(Modifier.fillMaxWidth().padding(start=43.dp),horizontalArrangement=Arrangement.SpaceBetween){
            Text("−3,4 s",color=soft,fontSize=10.sp);Text(tr("Agora"),color=soft,fontSize=10.sp)
        }else BoxWithConstraints(Modifier.fillMaxWidth().padding(start=43.dp).height(20.dp)){
            val width=maxWidth
            listOf(40 to "40 Hz",100 to "100",1000 to "1 kHz",5000 to "5 kHz",20000 to "20 kHz").forEach{(hz,label)->
                val t=(ln(hz/SpectrumAnalyzer.MIN_HZ)/ln(SpectrumAnalyzer.MAX_HZ/SpectrumAnalyzer.MIN_HZ)).toFloat()
                Text(label,color=soft,fontSize=10.sp,modifier=Modifier.offset(x=(width*t-18.dp).coerceIn(0.dp,(width-42.dp).coerceAtLeast(0.dp))))
            }
        }
    }
}

@Composable internal fun <T> Choice(label:String,value:T,items:List<T>,display:(T)->String,onChange:(T)->Unit) {
    var expanded by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)){
        Text(label,Modifier.weight(1f),color=MaterialTheme.colorScheme.onSurface)
        Box {
            OutlinedButton(onClick={expanded=true}) { Text(display(value)) }
            DropdownMenu(expanded,{expanded=false}) { items.forEach { item -> DropdownMenuItem(text={Text(display(item))},onClick={onChange(item);expanded=false}) } }
        }
    }
}

internal fun enumLabel(value:Enum<*>):String= when(value){
    MixEq.NONE,MixFilter.NONE,MixEffect.NONE,MixLoop.NONE->tr("Nenhum")
    MixEq.BASS_START->tr("Troca de graves no início");MixEq.BASS_CENTER->tr("Troca de graves central");MixEq.BASS_END->tr("Troca de graves no fim");MixEq.THREE_BAND->tr("Três bandas")
    MixFilter.LOW_PASS_OUT->tr("Passa-baixa na saída");MixFilter.HIGH_PASS_OUT->tr("Passa-alta na saída");MixFilter.LOW_PASS_IN->tr("Passa-baixa na entrada");MixFilter.HIGH_PASS_IN->tr("Passa-alta na entrada");MixFilter.LOW_PASS_BOTH->tr("Passa-baixa em ambas");MixFilter.HIGH_PASS_BOTH->tr("Passa-alta em ambas")
    MixEffect.ECHO_OUT->tr("Eco na saída");MixEffect.ECHO_IN->tr("Eco na entrada");MixEffect.PULSE_OUT->tr("Pulsação na saída");MixEffect.PULSE_IN->tr("Pulsação na entrada")
    MixLoop.ONE_BEAT->"1 batida";MixLoop.TWO_BEATS->"2 batidas";MixLoop.ONE_BAR->"1 compasso";MixLoop.ONE_SECOND->"1 segundo";MixLoop.TWO_SECONDS->"2 segundos"
    else->value.name
}
internal fun curveLabel(v:MixCurve):String=when(v){
    MixCurve.LINEAR->tr("Crossfade linear");MixCurve.EQUAL_POWER->tr("Potência constante");MixCurve.SMOOTH->tr("Suave")
    MixCurve.FADE_IN_CUT->tr("Fade in + corte");MixCurve.CUT_IN_FADE->tr("Corte + fade out");MixCurve.CENTER_CUT->tr("Corte central")
    MixCurve.OVERLAP->tr("Sobreposição");MixCurve.FAST_OUT->tr("Saída rápida");MixCurve.BAR_FADE_CUT->tr("Fade de 1 compasso");MixCurve.BAR_OVERLAP_CUT->tr("Sobreposição de 1 compasso")
}

internal fun lyricPath(track:LocalTrack):Path=track.path.resolveSibling(track.path.fileName.toString().substringBeforeLast('.')+".lrc")
private fun sourcePath(track:LocalTrack)=lyricPath(track).resolveSibling(lyricPath(track).fileName.toString()+".nickbar-source")
private fun lyricsHash(raw:String)=java.util.Base64.getEncoder().encodeToString(java.security.MessageDigest.getInstance("SHA-256").digest(raw.toByteArray(Charsets.UTF_8)))
internal data class LyricsDocument(val raw:String="",val lrclib:Boolean=false)
internal fun loadLyricDocument(track:LocalTrack):LyricsDocument=runCatching{
    val side=lyricPath(track)
    if(Files.isRegularFile(side)&&Files.size(side)<1_000_000){
        val raw=Files.readString(side)
        LyricsDocument(raw,runCatching{Files.size(sourcePath(track))<100&&Files.readString(sourcePath(track))==lyricsHash(raw)}.getOrDefault(false))
    }else {
        val base=side.fileName.toString().substringBeforeLast('.')
        val alternate=listOf("ttml","yaml","yml").map{side.resolveSibling("$base.$it")}.firstOrNull{Files.isRegularFile(it)&&Files.size(it)<1_000_000}
        LyricsDocument(alternate?.let{Files.readString(it)}?:AudioFileIO.read(track.path.toFile()).tag?.getFirst(FieldKey.LYRICS).orEmpty())
    }
}.getOrDefault(LyricsDocument())
internal fun saveLyricDocument(track:LocalTrack,doc:LyricsDocument){
    require(doc.raw.toByteArray(Charsets.UTF_8).size<1_000_000)
    val path=lyricPath(track)
    val tmp=Files.createTempFile(path.parent,"nickbar-lyrics-",".tmp")
    try{
        Files.writeString(tmp,doc.raw)
        Files.move(tmp,path,StandardCopyOption.REPLACE_EXISTING)
        if(doc.lrclib)Files.writeString(sourcePath(track),lyricsHash(doc.raw))else Files.deleteIfExists(sourcePath(track))
    }finally{Files.deleteIfExists(tmp)}
}
@OptIn(ExperimentalLayoutApi::class)
@Composable internal fun LyricsPanel(track:LocalTrack?,position:Long,modifier:Modifier=Modifier,onSeek:(Long)->Unit={},motion:Boolean=true,initialEditing:Boolean=false) {
    var field by remember(track){mutableStateOf(androidx.compose.ui.text.input.TextFieldValue(""))}
    var lrclib by remember(track){mutableStateOf(false)}
    var loading by remember(track){mutableStateOf(false)}
    var editing by remember(track){mutableStateOf(initialEditing)}
    var status by remember(track){mutableStateOf("")}
    val scope=rememberCoroutineScope()
    val raw=field.text
    LaunchedEffect(track?.path,lyricsRevision){val doc=track?.let{withContext(Dispatchers.IO){loadLyricDocument(it)}}?:LyricsDocument();field=androidx.compose.ui.text.input.TextFieldValue(doc.raw);lrclib=doc.lrclib}
    val label=remember(raw, DesktopLanguage.selection){lyricsSyncLabel(raw)}
    Column(modifier,verticalArrangement=Arrangement.spacedBy(8.dp)){
        Text(track?.title?:tr("Selecione uma música"),fontWeight=FontWeight.Bold,maxLines=2)
        FlowRow(Modifier.fillMaxWidth(),verticalArrangement=Arrangement.spacedBy(4.dp),horizontalArrangement=Arrangement.spacedBy(6.dp)){
            OutlinedButton(enabled=track!=null,onClick={editing=!editing}){Text(if(editing)tr("Visualizar") else tr("Editar letra"))}
            OutlinedButton(enabled=track!=null&&!loading,onClick={val t=track?:return@OutlinedButton;loading=true;status=tr("Consultando LRCLIB…");scope.launch{
                try {val result=withContext(Dispatchers.IO){
                    fun enc(x:String)=java.net.URLEncoder.encode(x,Charsets.UTF_8)
                    Services.get("https://lrclib.net/api/get?track_name=${enc(t.title)}&artist_name=${enc(t.artist)}&album_name=${enc(t.album)}&duration=${t.durationMs/1000}",1_000_000)
                };val found=result.optString("syncedLyrics").takeUnless{it=="null"||it.isBlank()}?:result.optString("plainLyrics").takeUnless{it=="null"}.orEmpty()
                    if(found.isNotBlank()){field=androidx.compose.ui.text.input.TextFieldValue(found);lrclib=true;editing=true;status=tr("Letra encontrada. Salve para usar também em tela cheia.")}else status=tr("Não foi encontrada uma letra.")
                }catch(e:CancellationException){throw e}catch(e:Exception){status=tr("Não foi possível obter a letra.")}finally{loading=false}
            }}){Text(tr("Buscar online"))}
        }
        if(raw.isNotBlank())Text(label,fontSize=11.sp,color=MaterialTheme.colorScheme.onSurfaceVariant)
        if(editing){
            OutlinedTextField(field,{if(it.text!=field.text)lrclib=false;field=it},(if(initialEditing)Modifier.height(310.dp) else Modifier.weight(1f)).fillMaxWidth().playerTextEntry(),label={Text(tr("Letra, LRC, TTML ou YAML"))},textStyle=MaterialTheme.typography.bodyLarge.copy(fontFamily=androidx.compose.ui.text.font.FontFamily.Monospace),minLines=if(initialEditing)4 else 1)
            if(!raw.trimStart().startsWith("<")&&!raw.contains("start_ms:")){
                val offsetPattern=Regex("(?i)\\[offset:([+-]?\\d+)\\]")
                val offset=offsetPattern.find(raw)?.groupValues?.get(1)?.toLongOrNull()?:0L
                fun shift(delta:Long){
                    val next=(offset+delta).coerceIn(-600_000L,600_000L)
                    val changed="[offset:$next]\n"+raw.replace(offsetPattern,"").trimStart('\r','\n')
                    field=androidx.compose.ui.text.input.TextFieldValue(changed);lrclib=false
                }
                FlowRow(horizontalArrangement=Arrangement.spacedBy(8.dp),verticalArrangement=Arrangement.spacedBy(4.dp)){
                    OutlinedButton(onClick={shift(-100)}){Text("−0,1 s")}
                    Text(String.format(desktopLocale(),"%+.1f s",offset/1000.0),fontSize=16.sp,modifier=Modifier.padding(top=12.dp))
                    OutlinedButton(onClick={shift(100)}){Text("+0,1 s")}
                }
                OutlinedButton(onClick={
                    val cursor=field.selection.start.coerceIn(0,raw.length)
                    val start=raw.lastIndexOf('\n',cursor-1).let{it+1}
                    val end=raw.indexOf('\n',cursor).let{if(it<0)raw.length else it}
                    val body=raw.substring(start,end).replace(Regex("^\\[\\d+:\\d+(?:[.,]\\d+)?\\]"),"")
                    val t=(position-offset).coerceAtLeast(0)
                    val tag=String.format(java.util.Locale.ROOT,"[%02d:%02d.%02d]",t/60000,t/1000%60,t/10%100)
                    val changed=raw.replaceRange(start,end,tag+body)
                    field=androidx.compose.ui.text.input.TextFieldValue(changed,androidx.compose.ui.text.TextRange((start+tag.length+body.length+1).coerceAtMost(changed.length)));lrclib=false
                },enabled=track!=null){Text(tr("Marcar linha no tempo atual"))}
            }
            Button(onClick={val t=track?:return@Button;val doc=LyricsDocument(raw,lrclib);scope.launch{try{withContext(Dispatchers.IO){saveLyricDocument(t,doc)};lyricsRevision++;status=tr("Letra salva.")}catch(e:CancellationException){throw e}catch(e:Exception){status=tr("Não foi possível salvar a letra.")}}},enabled=track!=null){Text(tr("Salvar letra"))}
        }
        else if(raw.isBlank())Text(tr("Nenhuma letra local encontrada."))
        else SyncedLyrics(raw,position,(if(initialEditing)Modifier.height(340.dp) else Modifier.weight(1f)).fillMaxWidth(),motion,onSeek)
        if(lrclib)LyricsCredit()
        if(status.isNotBlank())Text(trMessage(status),fontSize=12.sp)
    }
}
@Composable internal fun EqualizerPanel(engine:AudioEngine,modifier:Modifier=Modifier,motion:Boolean=true,showHeader:Boolean=true,showPeaks:Boolean=true){
    var bass by remember{mutableFloatStateOf(settings.getFloat("eqBass",0f))}
    var mid by remember{mutableFloatStateOf(settings.getFloat("eqMid",0f))}
    var treble by remember{mutableFloatStateOf(settings.getFloat("eqTreble",0f))}
    fun apply(){engine.setEq(bass,mid,treble);settings.putFloat("eqBass",bass);settings.putFloat("eqMid",mid);settings.putFloat("eqTreble",treble)}
    Column(modifier,verticalArrangement=Arrangement.spacedBy(16.dp)){
        androidx.compose.animation.AnimatedVisibility(showHeader,enter=androidx.compose.animation.fadeIn(tween(if(motion)360 else 0))+androidx.compose.animation.expandVertically(tween(if(motion)360 else 0)),exit=androidx.compose.animation.fadeOut(tween(if(motion)360 else 0))+androidx.compose.animation.shrinkVertically(tween(if(motion)360 else 0))){Text(tr("Equalizador de três bandas"),fontSize=20.sp)}
        Text(tr("Graves · {0} dB", (bass.roundToInt())));Slider(bass,{bass=it;engine.setEq(bass,mid,treble)},onValueChangeFinished={apply()},valueRange=-12f..12f)
        Text(tr("Médios · {0} dB", (mid.roundToInt())));Slider(mid,{mid=it;engine.setEq(bass,mid,treble)},onValueChangeFinished={apply()},valueRange=-12f..12f)
        Text(tr("Agudos · {0} dB", (treble.roundToInt())));Slider(treble,{treble=it;engine.setEq(bass,mid,treble)},onValueChangeFinished={apply()},valueRange=-12f..12f)
        OutlinedButton(onClick={bass=0f;mid=0f;treble=0f;apply()}){Text(tr("Restaurar"))}
        SpectrumPanel(engine,Modifier.weight(1f).fillMaxWidth(),showHeader=showHeader,showPeaks=showPeaks,motion=motion)
    }
}
