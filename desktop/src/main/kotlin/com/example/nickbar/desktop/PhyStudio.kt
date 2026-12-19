package com.example.nickbar.desktop

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.Crossfade
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.VerticalScrollbar
import androidx.compose.foundation.rememberScrollbarAdapter
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.*
import java.nio.file.Files
import java.nio.file.Path
import javax.swing.JFileChooser
import javax.swing.filechooser.FileNameExtensionFilter
import kotlin.math.*

internal data class PhyControls(
    val speed:Float=1f,val pitch:Float=0f,val vinyl:Boolean=true,
    val wet:Float=0f,val decay:Float=3.5f,val tone:Float=5000f,val bass:Float=0f,val gain:Float=100f
){
    fun hasAdditionalEffects()=pitch!=0f||wet!=0f||bass!=0f||gain!=100f
    fun native()=StudioEffects(speed.toDouble(),pitch.toDouble(),vinyl,wet.toDouble(),decay.toDouble(),tone.toDouble(),bass.toDouble(),gain.toDouble())
}
private val phyPresets=listOf(
    "Normal" to PhyControls(),
    "Slowed + Reverb" to PhyControls(speed=.85f,wet=35f,decay=4f,tone=4500f,bass=4f),
    "Sped up" to PhyControls(speed=1.2f,wet=12f,decay=2.5f,tone=7000f,bass=2f),
    "Vaporwave" to PhyControls(speed=.75f,pitch=-1f,wet=45f,decay=5.5f,tone=3500f,bass=5f)
)
private val studioShape=RoundedCornerShape(20.dp)
private fun studioTime(ms:Long):String {
    val seconds=ms.coerceAtLeast(0)/1000
    return "%d:%02d".format(seconds/60,seconds%60)
}

@Composable private fun PhyCard(modifier:Modifier=Modifier,content:@Composable ColumnScope.()->Unit){
    val scheme=MaterialTheme.colorScheme
    Column(modifier.clip(studioShape).background(scheme.surface.copy(alpha=.75f))
        .border(1.dp,scheme.outline.copy(alpha=.8f),studioShape).padding(18.dp),verticalArrangement=Arrangement.spacedBy(12.dp),content=content)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable internal fun StudioPanel(track:LocalTrack?,engine:AudioEngine,modifier:Modifier=Modifier,motion:Boolean=true,active:Boolean=true,masterVolume:Float=.75f,registerBindings:((KeyEvent)->Boolean,()->Unit)->Unit={_,_->}){
    // A dedicated audition engine: no queue changes, tag edits, ranking, or Discord submissions.
    val preview=remember{AudioEngine()}
    DisposableEffect(preview){onDispose{preview.close();registerBindings({false},{})}}
    var state by remember{mutableStateOf(preview.snapshot())}
    var playlist by remember { mutableStateOf(track?.let{listOf(it)}?:emptyList()) }
    var selectedPath by remember { mutableStateOf(track?.path) }
    var cuePosition by remember{mutableLongStateOf(if(engine.snapshot().path()==track?.path)engine.snapshot().positionMs() else 0L)}
    val source=playlist.firstOrNull{it.path==selectedPath}
    var fx by remember{mutableStateOf(PhyControls())}
    var shuffle by remember{mutableStateOf(false)}
    var repeat by remember{mutableStateOf(RepeatMode.Off)}
    var a by remember{mutableStateOf<Long?>(null)}
    var b by remember{mutableStateOf<Long?>(null)}
    var seekDraft by remember{mutableStateOf<Float?>(null)}
    var status by remember{mutableStateOf("")}
    var exportBusy by remember{mutableStateOf(false)}
    var importBusy by remember{mutableStateOf(false)}
    var exportJob by remember{mutableStateOf<Job?>(null)}
    val scope=rememberCoroutineScope()
    val duration=source?.durationMs?.coerceAtLeast(0L)?:0L
    val position=(seekDraft?.let{(duration*it).toLong()}?:state.positionMs().takeIf{state.path()==source?.path&&(state.playing()||state.ended())}?:cuePosition).coerceIn(0,duration)
    fun pauseMain(){
        val main=engine.snapshot()
        if(main.playing()&&!main.paused()) engine.togglePause()
    }
    fun start(t:LocalTrack,ms:Long=0){
        if(!active)return
        pauseMain()
        preview.setVolume(masterVolume)
        preview.setStudioEffects(fx.native())
        preview.playFrom(t.path,ms.coerceIn(0,(t.durationMs-100).coerceAtLeast(0)))
        state=preview.snapshot()
    }
    fun select(t:LocalTrack,play:Boolean=false){
        if(selectedPath!=t.path){
            preview.stop();state=preview.snapshot();selectedPath=t.path;a=null;b=null;seekDraft=null;cuePosition=0L
        }
        if(play)start(t)
    }
    fun addCurrent(){
        val t=track?:return
        if(playlist.none{it.path==t.path})playlist=playlist+t
        select(t)
        preview.stop();state=preview.snapshot()
        cuePosition=engine.snapshot().positionMs().coerceAtLeast(0)
    }
    LaunchedEffect(track?.path){if(selectedPath==null&&playlist.isEmpty()&&track!=null){playlist=listOf(track);selectedPath=track.path;cuePosition=engine.snapshot().positionMs()}}
    LaunchedEffect(masterVolume){preview.setVolume(masterVolume)}
    LaunchedEffect(active){if(!active){preview.stop();state=preview.snapshot()}}
    // Wait briefly for slider movement to settle. Restart only the audition stream
    // at its audible SOURCE position, so preview and export share the same DSP.
    LaunchedEffect(fx,active){if(active){delay(220);preview.setStudioEffects(fx.native())}}
    fun step(delta:Int,automatic:Boolean=false){
        val index=playlist.indexOfFirst{it.path==selectedPath}
        if(index<0||playlist.isEmpty())return
        val next=when{
            automatic&&repeat==RepeatMode.One->index
            shuffle&&playlist.size>1->playlist.indices.filter{it!=index}.random()
            index+delta in playlist.indices->index+delta
            repeat==RepeatMode.All->(index+delta+playlist.size)%playlist.size
            else->return
        }
        select(playlist[next],true)
    }
    // In addition to explicit pausing, stop the preview if the user presses the
    // main player's transport while the Studio is open.
    val latestStep by rememberUpdatedState<(Int,Boolean)->Unit>({delta,auto->step(delta,auto)})
    LaunchedEffect(preview,active){
        var handled=-1L
        while(active){
            var now=preview.snapshot()
            val main=engine.snapshot()
            if(now.playing()&&!now.paused()&&main.playing()&&!main.paused()){
                preview.stop();now=preview.snapshot()
            }
            val pointA=a;val pointB=b
            if(now.playing()&&!now.paused()&&pointA!=null&&pointB!=null&&pointB-pointA>=100&&now.positionMs()>=pointB){
                preview.seek(pointA);now=preview.snapshot()
            }else if(now.ended()&&preview.playbackId()!=handled){
                handled=preview.playbackId();latestStep(1,true);now=preview.snapshot()
            }
            state=now
            delay(35)
        }
    }
    fun toggle(){
        val t=source?:return
        val now=preview.snapshot()
        if(now.path()==t.path&&now.playing()){
            if(now.paused())pauseMain()
            preview.togglePause();state=preview.snapshot()
        }else start(t,position.takeIf{it<duration}?:0L)
    }
    fun seek(fraction:Float){
        val t=source?:return
        if(duration<=0)return
        val ms=(duration*fraction).toLong().coerceIn(0,(duration-100).coerceAtLeast(0))
        val now=preview.snapshot()
        if(now.path()==t.path&&now.playing())preview.seek(ms)
        else{
            preview.setStudioEffects(fx.native())
            preview.restorePaused(t.path,ms)
        }
        state=preview.snapshot();seekDraft=null
    }
    fun mark(first:Boolean){
        if(duration<=0)return
        if(first)a=position else b=position
        val x=a;val y=b;if(x!=null&&y!=null&&x>y){a=y;b=x}
    }
    var previousGain by remember{mutableFloatStateOf(100f)}
    SideEffect{
        registerBindings({event->
            if(!active||event.isAltPressed||event.isMetaPressed||event.isCtrlPressed)false else when(event.key){
                Key.Spacebar->{toggle();true}
                Key.DirectionLeft->{if(duration>0)seek((position-5000L).coerceAtLeast(0).toFloat()/duration);true}
                Key.DirectionRight->{if(duration>0)seek((position+5000L).coerceAtMost(duration).toFloat()/duration);true}
                Key.DirectionUp->{fx=fx.copy(gain=(fx.gain+5).coerceAtMost(150f));true}
                Key.DirectionDown->{fx=fx.copy(gain=(fx.gain-5).coerceAtLeast(0f));true}
                Key.N->{step(1);true}
                Key.P->{step(-1);true}
                Key.S->{shuffle=!shuffle;true}
                Key.L->{repeat=RepeatMode.entries[(repeat.ordinal+1)%RepeatMode.entries.size];true}
                Key.M->{if(fx.gain>0){previousGain=fx.gain;fx=fx.copy(gain=0f)}else fx=fx.copy(gain=previousGain);true}
                else->false
            }
        },{if(preview.snapshot().playing()){preview.stop();state=preview.snapshot()}})
    }
    fun pickFiles(){
        val picker=JFileChooser().apply{
            isMultiSelectionEnabled=true
            fileFilter=FileNameExtensionFilter(tr("Arquivos de áudio"),"mp3","wav","flac","ogg","m4a","aac","opus","aiff","wma")
        }
        if(picker.showOpenDialog(null)!=JFileChooser.APPROVE_OPTION)return
        val files=picker.selectedFiles.map{it.toPath()}
        importBusy=true
        scope.launch{
            try{
                val imported=withContext(Dispatchers.IO){files.filter{Files.isRegularFile(it)}.map{readTrack(it)}}
                playlist=(playlist+imported).distinctBy{it.path}
                if(source==null)playlist.firstOrNull()?.let{select(it)}
            }finally{importBusy=false}
        }
    }
    fun export(){
        val t=source?:return
        val profile=fx.native()
        val picker=JFileChooser().apply{selectedFile=java.io.File(t.title.replace(Regex("[^\\p{L}\\p{N} _-]"),"_").take(90)+" - Studio.wav")}
        if(picker.showSaveDialog(null)!=JFileChooser.APPROVE_OPTION)return
        val dest=picker.selectedFile.toPath().let{if(it.toString().endsWith(".wav",true))it else Path.of(it.toString()+".wav")}
        if(Files.exists(dest)){status=tr("Escolha um arquivo novo para evitar sobrescrever.");return}
        exportBusy=true;status=tr("Aplicando efeitos…")
        exportJob=scope.launch{
            try{
                runInterruptible(Dispatchers.IO){
                    val tmp=Files.createTempFile(dest.toAbsolutePath().parent,"nickbar-studio-",".wav")
                    try{
                        val process=ProcessBuilder(engine.decoder(),"-nostdin","-v","error","-protocol_whitelist","file,pipe","-i",t.path.toAbsolutePath().toString(),
                            "-map","0:a:0","-vn","-sn","-dn","-af",profile.filter(),"-c:a","pcm_s16le","-ar","44100","-ac","2","-y",tmp.toString()).inheritIO().start()
                        try{require(process.waitFor()==0){tr("Falha na exportação")}}finally{process.destroyForcibly()}
                        Files.move(tmp,dest)
                    }finally{Files.deleteIfExists(tmp)}
                }
                status=tr("Exportado: ")+dest.fileName
            }catch(e:CancellationException){status=tr("Exportação cancelada.");throw e}
            catch(e:Exception){status=e.message?:tr("Falha na exportação.")}
            finally{exportBusy=false;exportJob=null}
        }
    }
    val analysis by produceState<FloatArray?>(null,source?.path){
        value=null
        val t=source
        if(t!=null){
            value=try{runInterruptible(Dispatchers.IO){StudioEffects.waveform(engine.decoder(),t.path)}}catch(e:CancellationException){throw e}catch(e:Exception){FloatArray(0)}
        }
    }
    val playing=state.path()==source?.path&&state.playing()&&!state.paused()
    val art by produceState<ImageBitmap?>(null,source?.path){
        value=null
        val t=source
        if(t!=null)value=withContext(Dispatchers.IO){runCatching{readCover(t.path)?.let{org.jetbrains.skia.Image.makeFromEncoded(it).toComposeImageBitmap()}}.getOrNull()}
    }
    val scheme=MaterialTheme.colorScheme
    val player:@Composable (Modifier)->Unit={m->
        PhyCard(m){
            Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)){
                Box(Modifier.size(74.dp).clip(RoundedCornerShape(12.dp)).background(scheme.surfaceVariant),contentAlignment=Alignment.Center){
                    Crossfade(art,animationSpec=tween(if(motion)230 else 0),label="studio-cover"){bitmap->
                        if(bitmap!=null)Image(bitmap,null,Modifier.fillMaxSize(),contentScale=ContentScale.Crop)
                        else Box(Modifier.fillMaxSize(),contentAlignment=Alignment.Center){Icon(Icons.Default.MusicNote,null,tint=scheme.primary,modifier=Modifier.size(28.dp))}
                    }
                }
                Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(4.dp)){
                    Text(source?.title?:tr("Selecione uma música"),fontWeight=FontWeight.SemiBold,fontSize=19.sp,maxLines=2,overflow=TextOverflow.Ellipsis)
                    source?.let{Text(displayUnknownMetadata(it.artist)+" · "+displayUnknownMetadata(it.album),fontSize=12.sp,color=scheme.onSurfaceVariant,maxLines=2,overflow=TextOverflow.Ellipsis)
                        Text(it.audioInfo(),fontSize=12.sp,color=scheme.primary,maxLines=2,overflow=TextOverflow.Ellipsis)}
                }
            }
            PhyWave(analysis,if(duration>0)position.toFloat()/duration else 0f,a,b,duration,motion,{seekDraft=it},::seek)
            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween){Text(studioTime(position),fontSize=12.sp);Text(studioTime(duration),fontSize=12.sp)}
            if(source!=null&&analysis==null)LinearProgressIndicator(Modifier.fillMaxWidth())
            if(analysis?.isEmpty()==true)Text(tr("Waveform indisponível para este arquivo."),color=scheme.onSurfaceVariant,fontSize=12.sp)
            FlowRow(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(5.dp,Alignment.CenterHorizontally),verticalArrangement=Arrangement.spacedBy(6.dp)){
                OutlinedIconButton(onClick={shuffle=!shuffle},enabled=playlist.size>1,modifier=Modifier.size(40.dp)){Icon(Icons.Default.Shuffle,tr("Aleatório"),tint=if(shuffle)scheme.primary else scheme.onSurface)}
                OutlinedIconButton(onClick={step(-1)},enabled=playlist.size>1,modifier=Modifier.size(40.dp)){Icon(Icons.Default.SkipPrevious,tr("Anterior"))}
                Box(Modifier.size(54.dp).clip(CircleShape).background(scheme.primary).clickable(enabled=source!=null,onClick=::toggle),contentAlignment=Alignment.Center){
                    Icon(if(playing)Icons.Default.Pause else Icons.Default.PlayArrow,if(playing)tr("Pausar prévia") else tr("Ouvir prévia"),tint=scheme.onPrimary,modifier=Modifier.size(30.dp))
                }
                OutlinedIconButton(onClick={step(1)},enabled=playlist.size>1,modifier=Modifier.size(40.dp)){Icon(Icons.Default.SkipNext,tr("Próxima"))}
                OutlinedIconButton(onClick={repeat=RepeatMode.entries[(repeat.ordinal+1)%RepeatMode.entries.size]},enabled=source!=null,modifier=Modifier.size(40.dp)){Icon(if(repeat==RepeatMode.One)Icons.Default.RepeatOne else Icons.Default.Repeat,tr("Repetição"),tint=if(repeat!=RepeatMode.Off)scheme.primary else scheme.onSurface)}
            }
            Text(tr("Loop A–B"),fontWeight=FontWeight.Medium,fontSize=13.sp)
            FlowRow(horizontalArrangement=Arrangement.spacedBy(6.dp),verticalArrangement=Arrangement.spacedBy(6.dp)){
                OutlinedButton(onClick={mark(true)},enabled=duration>0){Text("A "+(a?.let{studioTime(it)}?:"–"))}
                OutlinedButton(onClick={mark(false)},enabled=duration>0){Text("B "+(b?.let{studioTime(it)}?:"–"))}
                OutlinedButton(onClick={a=null;b=null},enabled=a!=null||b!=null){Text(tr("Limpar"))}
            }
            Button(onClick=::export,enabled=source!=null&&!exportBusy,modifier=Modifier.fillMaxWidth()){Icon(Icons.Default.FileDownload,null,Modifier.size(18.dp));Spacer(Modifier.width(8.dp));Text(tr("Exportar com efeitos (WAV)"))}
            if(exportBusy){LinearProgressIndicator(Modifier.fillMaxWidth());OutlinedButton(onClick={exportJob?.cancel()}){Text(tr("Cancelar exportação"))}}
            if(status.isNotBlank())Text(trMessage(status),fontSize=12.sp)
            state.error()?.let{Text(trMessage(it),color=scheme.error,fontSize=12.sp)}
            HorizontalDivider(color=scheme.outline.copy(alpha=.65f))
            Row(verticalAlignment=Alignment.CenterVertically){Text(tr("Fila do Estúdio"),modifier=Modifier.weight(1f),fontWeight=FontWeight.Medium);OutlinedButton(onClick={preview.stop();state=preview.snapshot();playlist=emptyList();selectedPath=null;a=null;b=null;cuePosition=0},enabled=playlist.isNotEmpty()){Text(tr("Limpar"))}}
            if(playlist.isEmpty())Text(tr("Use a faixa atual ou adicione arquivos."),fontSize=12.sp,color=scheme.onSurfaceVariant)
            if(playlist.isNotEmpty()){
            val listScroll=rememberLazyListState()
            Box(Modifier.fillMaxWidth().height((playlist.size.coerceAtMost(5)*54).coerceAtMost(245).dp)){
            LazyColumn(Modifier.fillMaxWidth().padding(end=10.dp).heightIn(max=245.dp).smoothWheel(listScroll),state=listScroll,verticalArrangement=Arrangement.spacedBy(3.dp)){
            itemsIndexed(playlist,key={_,t->t.path.toString()}){i,t->
                val chosen=t.path==selectedPath
                val rowColor by animateColorAsState(if(chosen)scheme.primary.copy(alpha=.12f) else Color.Transparent,tween(if(motion)180 else 0),label="studio-row")
                Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(rowColor).clickable{select(t,true)}.padding(start=8.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)){
                    Text("${i+1}",fontSize=12.sp,color=scheme.onSurfaceVariant)
                    Column(Modifier.weight(1f)){Text(t.title,maxLines=1,overflow=TextOverflow.Ellipsis);Text(displayUnknownMetadata(t.artist),fontSize=11.sp,color=scheme.onSurfaceVariant,maxLines=1,overflow=TextOverflow.Ellipsis)}
                    Text(studioTime(t.durationMs),fontSize=11.sp)
                    IconButton(onClick={if(chosen){preview.stop();state=preview.snapshot();selectedPath=null;a=null;b=null;cuePosition=0};playlist=playlist.filterNot{it.path==t.path};if(selectedPath==null)playlist.firstOrNull()?.let{select(it)}}){Icon(Icons.Default.Close,tr("Remover da fila"),Modifier.size(16.dp))}
                }
            }
            }
            VerticalScrollbar(rememberScrollbarAdapter(listScroll),Modifier.align(Alignment.CenterEnd).fillMaxHeight().width(8.dp))
            }
            }
        }
    }
    val adjustments:@Composable (Modifier)->Unit={m->
        PhyCard(m){PhyAdjustments(fx,{fx=it},motion)}
    }
    Column(modifier.padding(bottom=10.dp),verticalArrangement=Arrangement.spacedBy(14.dp)){
        FlowRow(horizontalArrangement=Arrangement.spacedBy(8.dp),verticalArrangement=Arrangement.spacedBy(6.dp)){
            Button(onClick=::addCurrent,enabled=track!=null){Icon(Icons.Default.MusicNote,null,Modifier.size(18.dp));Spacer(Modifier.width(8.dp));Text(tr("Usar música atual"))}
            OutlinedButton(onClick=::pickFiles,enabled=!importBusy){Icon(Icons.Default.Add,null,Modifier.size(18.dp));Spacer(Modifier.width(6.dp));Text(tr("Adicionar músicas"))}
        }
        Text(tr("Prévia independente · arquivo original preservado"),fontSize=12.sp,color=scheme.onSurfaceVariant)
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()){
            if(maxWidth>=720.dp){
                val leftScroll=rememberScrollState()
                val rightScroll=rememberScrollState()
                Row(Modifier.fillMaxSize(),horizontalArrangement=Arrangement.spacedBy(14.dp),verticalAlignment=Alignment.Top){
                    Box(Modifier.weight(1.25f).fillMaxHeight()){
                        player(Modifier.fillMaxWidth().padding(end=10.dp).smoothVerticalScroll(leftScroll))
                        VerticalScrollbar(rememberScrollbarAdapter(leftScroll),Modifier.align(Alignment.CenterEnd).fillMaxHeight().width(8.dp))
                    }
                    Box(Modifier.weight(1f).fillMaxHeight()){
                        adjustments(Modifier.fillMaxWidth().padding(end=10.dp).smoothVerticalScroll(rightScroll))
                        VerticalScrollbar(rememberScrollbarAdapter(rightScroll),Modifier.align(Alignment.CenterEnd).fillMaxHeight().width(8.dp))
                    }
                }
            }else Column(Modifier.fillMaxSize().smoothVerticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(14.dp)){
                player(Modifier.fillMaxWidth());adjustments(Modifier.fillMaxWidth())
            }
        }
        Text(tr("Fornecido por PHY"),fontSize=12.sp,color=scheme.onSurfaceVariant,modifier=Modifier.align(Alignment.CenterHorizontally))
    }
}

// The export editor and the live player share the same controls, not the audio session.
@OptIn(ExperimentalLayoutApi::class)
@Composable internal fun PhyAdjustments(fx:PhyControls,onFx:(PhyControls)->Unit,motion:Boolean,live:Boolean=false){
    Column(Modifier.fillMaxWidth(),verticalArrangement=Arrangement.spacedBy(10.dp)){
        Text(tr("Predefinições"),fontWeight=FontWeight.SemiBold)
        FlowRow(horizontalArrangement=Arrangement.spacedBy(8.dp),verticalArrangement=Arrangement.spacedBy(6.dp)){
            phyPresets.forEach{(label,preset)->
                val target=preset.copy(vinyl=fx.vinyl,gain=fx.gain)
                if(fx==target)Button(onClick={onFx(target)}){Text(tr(label))}
                else OutlinedButton(onClick={onFx(target)}){Text(tr(label))}
            }
        }
        PhySection(tr("Tempo e tom"))
        PhySlider(tr("Velocidade"),"×",fx.speed,.5f..(if(live)2f else 1.5f),1f,.01f,2,motion){onFx(fx.copy(speed=it))}
        PhySlider(tr("Pitch"),"st",fx.pitch,-12f..12f,0f,.5f,1,motion){onFx(fx.copy(pitch=it))}
        Row(verticalAlignment=Alignment.CenterVertically){Checkbox(fx.vinyl,{onFx(fx.copy(vinyl=it))});Text(tr("Tom acompanha a velocidade (vinil)"),fontSize=13.sp)}
        PhySection(tr("Espaço"))
        PhySlider(tr("Reverb"),"%",fx.wet,0f..100f,0f,1f,0,motion){onFx(fx.copy(wet=it))}
        PhySlider(tr("Tamanho"),"s",fx.decay,1f..8f,3.5f,.5f,1,motion){onFx(fx.copy(decay=it))}
        PhySlider(tr("Brilho"),"kHz",fx.tone/1000f,1.5f..12f,5f,.1f,1,motion){onFx(fx.copy(tone=it*1000f))}
        PhySection(tr("Graves"))
        PhySlider(tr("Bass boost"),"dB",fx.bass,0f..15f,0f,.5f,1,motion){onFx(fx.copy(bass=it))}
        PhySection(tr("Volume"))
        PhySlider(tr("Volume da faixa"),"%",fx.gain,0f..150f,100f,1f,0,motion){onFx(fx.copy(gain=it))}
        OutlinedButton(onClick={onFx(PhyControls(vinyl=!live))},modifier=Modifier.fillMaxWidth()){Text(tr("Restaurar efeitos"))}
        if(live)Text(tr("Fornecido por PHY"),fontSize=11.sp,color=MaterialTheme.colorScheme.onSurfaceVariant,modifier=Modifier.align(Alignment.CenterHorizontally))
    }
}

@Composable private fun PhySection(title:String){
    HorizontalDivider(color=MaterialTheme.colorScheme.outline.copy(alpha=.65f))
    Text(title,fontSize=13.sp,color=MaterialTheme.colorScheme.onSurfaceVariant,fontWeight=FontWeight.SemiBold)
}

@Composable private fun PhySlider(label:String,unit:String,value:Float,range:ClosedFloatingPointRange<Float>,default:Float,step:Float,decimals:Int,motion:Boolean,onValue:(Float)->Unit){
    fun formatted(v:Float)=java.lang.String.format(desktopLocale(),"%.${decimals}f",v)
    fun precise(v:Float):Float{val factor=10.0.pow(decimals).toFloat();return ((v*factor).roundToInt()/factor).coerceIn(range.start,range.endInclusive)}
    fun quantized(v:Float)=precise((v/step).roundToInt()*step)
    var editing by remember{mutableStateOf(false)}
    var draft by remember{mutableStateOf("")}
    val parsed=draft.replace(',','.').toFloatOrNull()?.takeIf{it.isFinite()&&it in range}
    val focus=remember{androidx.compose.ui.focus.FocusRequester()}
    fun commit(){parsed?.let{v->
        onValue(precise(v));editing=false
    }}
    Column(verticalArrangement=Arrangement.spacedBy(2.dp)){
        Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
            Text(label,modifier=Modifier.weight(1f),fontSize=13.sp)
            IconButton(onClick={onValue(precise(value-step));editing=false},enabled=value>range.start,modifier=Modifier.size(30.dp)){Icon(Icons.Default.Remove,tr("Diminuir ")+label,Modifier.size(16.dp))}
            Text(formatted(value)+" "+unit,fontSize=13.sp,color=MaterialTheme.colorScheme.primary,fontWeight=FontWeight.SemiBold,
                modifier=Modifier.clip(RoundedCornerShape(8.dp)).clickable{draft=formatted(value);editing=true}.padding(6.dp).semantics{contentDescription=tr("Editar ")+label})
            IconButton(onClick={onValue(precise(value+step));editing=false},enabled=value<range.endInclusive,modifier=Modifier.size(30.dp)){Icon(Icons.Default.Add,tr("Aumentar ")+label,Modifier.size(16.dp))}
            IconButton(onClick={onValue(default);editing=false},modifier=Modifier.size(30.dp)){Icon(Icons.Default.Refresh,tr("Restaurar ")+label,Modifier.size(16.dp))}
        }
        if(editing){
            Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(4.dp)){
                OutlinedTextField(draft,{draft=it.take(12)},singleLine=true,isError=parsed==null,
                    label={Text(label+" ("+unit+")")},modifier=Modifier.weight(1f).focusRequester(focus).playerTextEntry().onPreviewKeyEvent{e->
                        if(e.type==KeyEventType.KeyDown&&e.key==Key.Enter){commit();true}
                        else if(e.type==KeyEventType.KeyDown&&e.key==Key.Escape){editing=false;true}else false
                    },textStyle=androidx.compose.ui.text.TextStyle(fontSize=13.sp))
                LaunchedEffect(Unit){focus.requestFocus()}
                IconButton(onClick={commit()},enabled=parsed!=null,modifier=Modifier.size(32.dp)){Icon(Icons.Default.Check,tr("Confirmar ")+label,Modifier.size(18.dp))}
                IconButton(onClick={editing=false},modifier=Modifier.size(32.dp)){Icon(Icons.Default.Close,tr("Cancelar edição"),Modifier.size(18.dp))}
            }
        }
        WaveSeek((value-range.start)/(range.endInclusive-range.start),false,true,
            {onValue(quantized(range.start+it*(range.endInclusive-range.start)))},{},Modifier.fillMaxWidth(),wave=false,motion=motion,label=label,showRemaining=true)
    }
}

@Composable private fun PhyWave(peaks:FloatArray?,progress:Float,a:Long?,b:Long?,duration:Long,motion:Boolean,onDrag:(Float)->Unit,onSeek:(Float)->Unit){
    val scheme=MaterialTheme.colorScheme
    val pos by animateFloatAsState(progress.coerceIn(0f,1f),tween(if(motion)65 else 0),label="studio-wave-position")
    val latestDrag by rememberUpdatedState(onDrag)
    val latestSeek by rememberUpdatedState(onSeek)
    var draft by remember{mutableFloatStateOf(0f)}
    Canvas(Modifier.fillMaxWidth().height(146.dp).clip(RoundedCornerShape(12.dp))
        .background(Brush.verticalGradient(listOf(scheme.primary.copy(alpha=.10f),Color.Transparent)))
        .border(1.dp,scheme.outline.copy(alpha=.65f),RoundedCornerShape(12.dp))
        .semantics{contentDescription=tr("Forma de onda da música; clique ou arraste para navegar")}
        .pointerInput(duration){if(duration>0)detectTapGestures{latestSeek((it.x/size.width).coerceIn(0f,1f))}}
        .pointerInput(duration){if(duration>0)detectDragGestures(onDragStart={draft=(it.x/size.width).coerceIn(0f,1f);latestDrag(draft)},onDragEnd={latestSeek(draft)},onDragCancel={latestSeek(draft)}){change,_->
            change.consume();draft=(change.position.x/size.width).coerceIn(0f,1f);latestDrag(draft)
        }}){
        val mid=size.height/2
        if(duration>0&&a!=null&&b!=null){
            val left=(a.toFloat()/duration).coerceIn(0f,1f)*size.width
            val right=(b.toFloat()/duration).coerceIn(0f,1f)*size.width
            drawRect(scheme.primary.copy(alpha=.12f),Offset(left,0f),Size((right-left).coerceAtLeast(0f),size.height))
        }
        val waveform=peaks
        if(waveform==null||waveform.isEmpty())drawLine(scheme.outline,Offset(0f,mid),Offset(size.width,mid),1.dp.toPx())
        else{
            val count=(size.width/4.dp.toPx()).toInt().coerceIn(1,waveform.size)
            val step=size.width/count
            for(i in 0 until count){
                val fraction=(i+.5f)/count
                val amplitude=waveform[(i*waveform.size/count).coerceAtMost(waveform.lastIndex)]
                val height=(amplitude*size.height*.89f).coerceAtLeast(2.dp.toPx())
                drawRoundRect(if(fraction<=pos)scheme.primary else scheme.onSurfaceVariant.copy(alpha=.32f),Offset(i*step,mid-height/2),Size((step*.62f).coerceAtLeast(1f),height),CornerRadius(2.dp.toPx()))
            }
        }
        if(duration>0)listOfNotNull(a,b).forEach{mark->
            val x=(mark.toFloat()/duration).coerceIn(0f,1f)*size.width
            drawLine(scheme.primary,Offset(x,0f),Offset(x,size.height),2.dp.toPx())
        }
        if(pos>0f)drawLine(scheme.primary,Offset(size.width*pos,0f),Offset(size.width*pos,size.height),1.dp.toPx())
    }
}
