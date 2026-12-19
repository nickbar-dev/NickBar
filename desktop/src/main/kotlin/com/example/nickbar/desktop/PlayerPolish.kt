package com.example.nickbar.desktop

import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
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
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import javax.imageio.ImageIO
import kotlin.math.*

internal enum class ImmersiveMode(val sourceLabel:String) { Player("Capa"), Lyrics("Letras"), Spectrum("Visualizador"), Equalizer("Equalizador"), Studio("Estúdio"), LyricsSpectrum("Letras e visualizador"), StudioSpectrum("Estúdio e visualizador"); val label:String get()=tr(sourceLabel) }

internal val standardImmersiveModes=listOf(ImmersiveMode.Player,ImmersiveMode.Lyrics,ImmersiveMode.Spectrum,ImmersiveMode.Equalizer,ImmersiveMode.Studio)

internal fun nextImmersiveMode(current:ImmersiveMode,selected:ImmersiveMode):ImmersiveMode=when{
    current==ImmersiveMode.StudioSpectrum&&selected==ImmersiveMode.Studio->ImmersiveMode.Spectrum
    current==ImmersiveMode.StudioSpectrum&&selected==ImmersiveMode.Spectrum->ImmersiveMode.Studio
    (current==ImmersiveMode.Studio&&selected==ImmersiveMode.Spectrum)||(current==ImmersiveMode.Spectrum&&selected==ImmersiveMode.Studio)->ImmersiveMode.StudioSpectrum
    current==ImmersiveMode.LyricsSpectrum&&selected==ImmersiveMode.Lyrics->ImmersiveMode.Spectrum
    current==ImmersiveMode.LyricsSpectrum&&selected==ImmersiveMode.Spectrum->ImmersiveMode.Lyrics
    (current==ImmersiveMode.Lyrics&&selected==ImmersiveMode.Spectrum)||(current==ImmersiveMode.Spectrum&&selected==ImmersiveMode.Lyrics)->ImmersiveMode.LyricsSpectrum
    else->selected
}

internal data class PresentationPrefs(
    val motion:Boolean=true, val wave:Boolean=true, val autoHide:Boolean=true,
    val hideSeconds:Int=3, val artworkColors:Boolean=true,
    val defaultMode:ImmersiveMode=ImmersiveMode.Player, val zoom:Int=100,
    val backdropAnimated:Boolean=true, val peakMarkers:Boolean=true, val spectrumExpanded:Boolean=false, val artworkTheme:Boolean=false
){
    fun save(){
        settings.putBoolean("uiMotion",motion);settings.putBoolean("uiWave",wave)
        settings.putBoolean("immersiveHide",autoHide);settings.putInt("immersiveDelay",hideSeconds)
        settings.putBoolean("immersiveArtColors",artworkColors);settings.put("immersiveDefault",defaultMode.name);settings.putInt("uiZoom",zoom);settings.putBoolean("backdropAnimated",backdropAnimated);settings.putBoolean("peakMarkers",peakMarkers);settings.putBoolean("spectrumExpanded",spectrumExpanded);settings.putBoolean("immersiveArtTheme",artworkTheme)
    }
    companion object{
        fun load()=PresentationPrefs(settings.getBoolean("uiMotion",true),settings.getBoolean("uiWave",true),
            settings.getBoolean("immersiveHide",true),settings.getInt("immersiveDelay",3).coerceIn(2,10),
            settings.getBoolean("immersiveArtColors",true),
            runCatching{ImmersiveMode.valueOf(settings.get("immersiveDefault","Player"))}.getOrDefault(ImmersiveMode.Player).takeIf{it in standardImmersiveModes}?:ImmersiveMode.Player,settings.getInt("uiZoom",100).coerceIn(70,140),
            settings.getBoolean("backdropAnimated",true),settings.getBoolean("peakMarkers",true),settings.getBoolean("spectrumExpanded",false),settings.getBoolean("immersiveArtTheme",false))
    }
}
internal fun readableOn(c:Color):Color=if(c.luminance()>.179f)Color.Black else Color.White

// Port of NickBar's own Android wordmark: the light travels across individual letters.
@Composable internal fun NickBarWordmark(title:String,accent:Color,motion:Boolean,modifier:Modifier=Modifier){
    val progress=remember{Animatable(0f)}
    LaunchedEffect(title,motion){
        progress.snapTo(0f)
        if(motion){delay(5500);while(true){progress.snapTo(0f);progress.animateTo(1f,tween(1400,easing=LinearEasing));delay(5100)}}
    }
    val measurer=rememberTextMeasurer()
    val style=TextStyle(fontSize=28.sp,fontWeight=FontWeight.Bold,fontFamily=androidx.compose.ui.text.font.FontFamily.SansSerif)
    val letters=remember(measurer,title,style){title.map{measurer.measure(it.toString(),style)}}
    val width=letters.sumOf{it.size.width}
    Canvas(modifier.height(48.dp).semantics{contentDescription=title}){
        val wave=28.dp.toPx()
        val shine=progress.value*(width+2*wave)-wave
        val fit=min(1f,size.width/width.coerceAtLeast(1))
        scale(fit,fit,pivot=Offset(0f,center.y)){
            var x=0f
            letters.forEach{letter->
                val d=x+letter.size.width/2f-shine
                val intensity=if(motion)(1f-abs(d)/wave).coerceIn(0f,1f) else 0f
                val bounce=sin(d/wave*PI).toFloat()*intensity*3.dp.toPx()
                drawText(letter,color=lerp(accent,Color.White,intensity*.78f),
                    topLeft=Offset(x,(size.height-letter.size.height)/2f+bounce))
                x+=letter.size.width
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable internal fun WaveSeek(value:Float,playing:Boolean,enabled:Boolean,onValue:(Float)->Unit,onFinish:()->Unit,
    modifier:Modifier=Modifier,wave:Boolean=true,motion:Boolean=true,label:String=tr("Posição da música"),showRemaining:Boolean=false,steps:Int=0){
    val color=MaterialTheme.colorScheme.primary
    val visibleValue by animateFloatAsState(value.coerceIn(0f,1f),tween(if(motion)100 else 0,easing=LinearOutSlowInEasing),label="slider-position")
    var phase by remember{mutableFloatStateOf(0f)}
    val amplitude by animateFloatAsState(if(playing&&wave&&motion)3.2f else 0f,tween(if(motion)350 else 0))
    LaunchedEffect(playing,wave,motion){
        if(playing&&wave&&motion)while(true){withFrameNanos{phase=(it%1_400_000_000L)/1_400_000_000f*2f*PI.toFloat()}}
    }
    Slider(value=value.coerceIn(0f,1f),onValueChange=onValue,onValueChangeFinished=onFinish,enabled=enabled,steps=steps,
        modifier=modifier.height(30.dp).semantics{contentDescription=label},
        thumb={Box(Modifier.size(12.dp))},
        track={ _ ->
            Canvas(Modifier.fillMaxWidth().height(16.dp)){
                val y=size.height/2f
                val end=size.width*visibleValue.coerceIn(0f,1f)
                val tint=if(enabled)color else color.copy(alpha=.4f)
                if(showRemaining)drawLine(tint.copy(alpha=.22f),Offset(0f,y),Offset(size.width,y),strokeWidth=2.5.dp.toPx(),cap=StrokeCap.Round)
                if(end>0f){
                    val path=Path().apply{
                        moveTo(0f,y)
                        val wavelength=22.dp.toPx()
                        val step=2.dp.toPx().coerceAtLeast(1f)
                        var x=step
                        while(x<end){
                            val edge=min(1f,min(x,end-x)/10.dp.toPx())
                            lineTo(x,y+sin(x/wavelength*2f*PI.toFloat()-phase)*amplitude.dp.toPx()*edge)
                            x+=step
                        }
                        lineTo(end,y)
                    }
                    drawPath(path,tint,style=Stroke(2.5.dp.toPx(),cap=StrokeCap.Round))
                }
                drawCircle(tint,6.dp.toPx(),Offset(end,y))
            }
        })
}

internal enum class RepeatMode { Off, All, One }

internal data class PlayerControls(
    val playing:Boolean,val shuffle:Boolean,val repeat:Boolean,val repeatOne:Boolean,val canPlay:Boolean,val canPrev:Boolean,val canNext:Boolean,val canStop:Boolean,
    val toggleShuffle:()->Unit,val toggleRepeat:()->Unit,val previous:()->Unit,val next:()->Unit,val togglePlay:()->Unit,val stop:()->Unit,
    val volume:Float,val onVolume:(Float)->Unit,val onVolumeFinish:()->Unit,val rate:Float,val pitchFollowsRate:Boolean,val onRate:(Float,Boolean)->Unit,val liveFx:PhyControls,val onLiveFx:(PhyControls)->Unit,
    val progress:Float,val position:Long,val duration:Long,val onSeek:(Float)->Unit,val onSeekFinish:()->Unit
)

@Composable private fun Transport(c:PlayerControls){
    val scheme=MaterialTheme.colorScheme
    Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(4.dp)){
        RoundToggle(c.shuffle,c.toggleShuffle,Icons.Default.Shuffle,tr("Embaralhar (Ctrl+Shift+S)"))
        IconButton(c.previous,Modifier.size(36.dp),enabled=c.canPrev){Icon(Icons.Default.SkipPrevious,tr("Anterior"))}
        FilledIconButton(c.togglePlay,Modifier.size(44.dp),enabled=c.canPlay,shape=CircleShape){Icon(if(c.playing)Icons.Default.Pause else Icons.Default.PlayArrow,if(c.playing)tr("Pausar") else tr("Reproduzir"),Modifier.size(26.dp))}
        IconButton(c.next,Modifier.size(36.dp),enabled=c.canNext){Icon(Icons.Default.SkipNext,tr("Próxima"))}
        RoundToggle(c.repeat,c.toggleRepeat,if(c.repeatOne)Icons.Default.RepeatOne else Icons.Default.Repeat,if(c.repeatOne)tr("Repetir faixa (Ctrl+Shift+R)") else tr("Repetir fila (Ctrl+Shift+R)"))
    }
}

// Keep the play button centered; place playback speed beside the transport.
@Composable private fun TransportWithSpeed(c:PlayerControls,motion:Boolean,onSpeedOpen:(Boolean)->Unit={}){
    BoxWithConstraints(Modifier.fillMaxWidth(),contentAlignment=Alignment.Center){
        if(maxWidth>=370.dp){
            Transport(c)
            SpeedButton(c.rate,c.pitchFollowsRate,c.onRate,motion,Modifier.align(Alignment.CenterEnd),onSpeedOpen)
        }else{
            Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(6.dp)){
                Transport(c)
                SpeedButton(c.rate,c.pitchFollowsRate,c.onRate,motion,onOpenChange=onSpeedOpen)
            }
        }
    }
}

@Composable private fun RoundToggle(active:Boolean,onClick:()->Unit,icon:androidx.compose.ui.graphics.vector.ImageVector,label:String){
    val scheme=MaterialTheme.colorScheme
    val background by animateColorAsState(if(active)scheme.primary.copy(alpha=.17f) else scheme.surface.copy(alpha=.40f),tween(180))
    IconButton(onClick,Modifier.size(36.dp).clip(CircleShape).background(background)){
        Icon(icon,label,Modifier.size(19.dp),tint=if(active)scheme.primary else scheme.onSurfaceVariant)
    }
}
@Composable private fun Timeline(c:PlayerControls,p:PresentationPrefs,modifier:Modifier=Modifier){
    val soft=MaterialTheme.colorScheme.onSurfaceVariant
    val shownSeconds by animateFloatAsState(c.position/1000f,tween(if(p.motion)110 else 0,easing=LinearEasing),label="elapsed-time")
    Row(modifier,verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)){
        Text(formatTime((shownSeconds*1000).toLong()),fontSize=11.sp,color=soft,modifier=Modifier.width(44.dp))
        WaveSeek(c.progress,c.playing,c.duration>0,c.onSeek,c.onSeekFinish,Modifier.weight(1f),p.wave,p.motion)
        Text(formatTime(c.duration),fontSize=11.sp,color=soft,modifier=Modifier.width(44.dp),textAlign=androidx.compose.ui.text.style.TextAlign.End)
    }
}

@Composable private fun Volume(c:PlayerControls,modifier:Modifier=Modifier,motion:Boolean=true){
    val shownPercent by animateFloatAsState(c.volume*100f,tween(if(motion)140 else 0,easing=LinearOutSlowInEasing),label="volume-percent")
    Row(modifier,verticalAlignment=Alignment.CenterVertically){
        var unmuted by remember{mutableFloatStateOf(.75f)}
        IconButton(onClick={if(c.volume>0f){unmuted=c.volume;c.onVolume(0f)}else c.onVolume(unmuted.coerceAtLeast(.1f));c.onVolumeFinish()},modifier=Modifier.size(34.dp)){
            Icon(if(c.volume==0f)Icons.Default.VolumeOff else Icons.Default.VolumeUp,tr("Alternar mudo"),Modifier.size(20.dp))
        }
        WaveSeek(c.volume,false,true,c.onVolume,c.onVolumeFinish,Modifier.weight(1f),wave=false,motion=motion,label=tr("Volume"))
        Text("${shownPercent.roundToInt()}%",fontSize=11.sp,modifier=Modifier.padding(start=5.dp).width(36.dp),textAlign=androidx.compose.ui.text.style.TextAlign.End)
    }
}

@Composable private fun TrackIdentity(track:LocalTrack?,modifier:Modifier=Modifier,cover:Boolean=true,motion:Boolean=true,showAudioInfo:Boolean=true){
    Crossfade(track,modifier,animationSpec=tween(if(motion)220 else 0),label="track-identity"){shown->
    Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)){
        if(cover)shown?.let{Cover(it.path,48)}
        Column(Modifier.weight(1f)){
            Text(shown?.title?:tr("Nenhuma música selecionada"),fontWeight=FontWeight.SemiBold,maxLines=1,overflow=TextOverflow.Ellipsis)
            Text(shown?.artist?.let(::displayUnknownMetadata)?:tr("Escolha uma faixa da biblioteca"),fontSize=12.sp,color=MaterialTheme.colorScheme.onSurfaceVariant,maxLines=1,overflow=TextOverflow.Ellipsis)
            shown?.let{item->FadeControls(showAudioInfo,duration=if(motion)220 else 0,collapse=true){Text(item.audioInfo(),fontSize=10.sp,color=MaterialTheme.colorScheme.primary,maxLines=1,overflow=TextOverflow.Ellipsis)}}
        }
    }
    }
}

@Composable internal fun PlayerFooter(track:LocalTrack?,c:PlayerControls,p:PresentationPrefs,dock:ListeningPanel?,onDock:(ListeningPanel)->Unit,onExpand:()->Unit,onTool:(ImmersiveMode)->Unit){
    val scheme=MaterialTheme.colorScheme
    BoxWithConstraints(Modifier.fillMaxWidth().background(scheme.surface).padding(horizontal=16.dp,vertical=8.dp)){
        val wide=maxWidth>=1050.dp
        val centerWidth=minOf(maxWidth*.46f,560.dp)
        if(wide){
            Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(16.dp)){
                TrackIdentity(track,Modifier.weight(1f),motion=p.motion)
                Column(Modifier.width(centerWidth),horizontalAlignment=Alignment.CenterHorizontally){
                    Box(Modifier.fillMaxWidth().height(46.dp),contentAlignment=Alignment.Center){TransportWithSpeed(c,p.motion)}
                    Timeline(c,p,Modifier.fillMaxWidth().height(30.dp))
                }
                Column(Modifier.weight(1f),horizontalAlignment=Alignment.End){
                    Row(Modifier.height(46.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(6.dp)){
                        OutlinedIconButton(c.stop,Modifier.size(32.dp),enabled=c.canStop,shape=CircleShape){Icon(Icons.Default.Stop,tr("Parar"),Modifier.size(16.dp))}
                        DockActions(dock,onDock)
                        PlayerTools(onTool,c.liveFx.hasAdditionalEffects())
                        OutlinedIconButton(onExpand,Modifier.size(36.dp),shape=CircleShape){Icon(Icons.Default.Fullscreen,tr("Player em tela cheia (F11)"),Modifier.size(20.dp))}
                    }
                    Volume(c,Modifier.widthIn(max=230.dp).fillMaxWidth().height(30.dp),p.motion)
                }
            }
        }else{
            Column(Modifier.fillMaxWidth(),horizontalAlignment=Alignment.CenterHorizontally){
                Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(6.dp)){
                    TrackIdentity(track,Modifier.weight(1f),motion=p.motion)
                    OutlinedIconButton(c.stop,Modifier.size(32.dp),enabled=c.canStop,shape=CircleShape){Icon(Icons.Default.Stop,tr("Parar"),Modifier.size(16.dp))}
                    Volume(c,Modifier.widthIn(max=140.dp).weight(.55f),p.motion)
                    OutlinedIconButton(onExpand,Modifier.size(36.dp),shape=CircleShape){Icon(Icons.Default.Fullscreen,tr("Player em tela cheia (F11)"))}
                }
                Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.Center){
                    Transport(c)
                    SpeedButton(c.rate,c.pitchFollowsRate,c.onRate,p.motion)
                    Spacer(Modifier.width(12.dp))
                    DockActions(dock,onDock)
                    PlayerTools(onTool,c.liveFx.hasAdditionalEffects())
                }
                Timeline(c,p,Modifier.fillMaxWidth().height(30.dp))
            }
        }
    }
}

internal fun speedLabel(rate:Float):String=java.lang.String.format(java.util.Locale.ROOT,"%.2f",rate).trimEnd('0').trimEnd('.')+"×"

@OptIn(ExperimentalLayoutApi::class)
@Composable internal fun SpeedButton(rate:Float,pitchFollowsRate:Boolean,onRate:(Float,Boolean)->Unit,motion:Boolean,modifier:Modifier=Modifier,onOpenChange:(Boolean)->Unit={}){
    var open by remember{mutableStateOf(false)}
    var draft by remember{mutableFloatStateOf(rate)}
    var draftPitch by remember{mutableStateOf(pitchFollowsRate)}
    fun dismiss(){open=false;onOpenChange(false)}
    Box(modifier){
        OutlinedButton(onClick={draft=rate;draftPitch=pitchFollowsRate;open=true;onOpenChange(true)},contentPadding=PaddingValues(horizontal=9.dp),
            modifier=Modifier.height(36.dp).semantics{contentDescription=tr("Velocidade de reprodução: ")+speedLabel(rate)}){
            Icon(Icons.Default.Speed,null,Modifier.size(15.dp))
            Spacer(Modifier.width(4.dp))
            Text(speedLabel(rate),fontWeight=FontWeight.SemiBold,color=if(rate==1f)MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.primary)
        }
        DropdownMenu(open,{dismiss()},modifier=Modifier.width(284.dp)){
            Column(Modifier.padding(12.dp),verticalArrangement=Arrangement.spacedBy(8.dp)){
                Text(tr("Velocidade · ")+speedLabel(draft),fontWeight=FontWeight.SemiBold)
                WaveSeek((draft-.5f)/1.5f,false,true,
                    {draft=((.5f+it*1.5f)*20).roundToInt()/20f},{},
                    Modifier.fillMaxWidth(),wave=false,motion=motion,label=tr("Velocidade de reprodução"),
                    showRemaining=true,steps=29)
                FlowRow(horizontalArrangement=Arrangement.spacedBy(4.dp)){
                    listOf(.5f,.75f,1f,1.25f,1.5f,2f).forEach{v->FilterChip(selected=abs(v-draft)<.001f,onClick={draft=v},label={Text(speedLabel(v))})}
                }
                Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)){
                    Text(tr("Pitch acompanha a velocidade"),Modifier.weight(1f),fontSize=13.sp)
                    Switch(checked=draftPitch,onCheckedChange={draftPitch=it})
                }
                Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween){
                    TextButton(onClick={draft=1f}){Text(tr("Restaurar"))}
                    Button(onClick={onRate(draft,draftPitch);dismiss()}){Text(tr("Aplicar"))}
                }
            }
        }
    }
}

@Composable private fun PlayerTools(onTool:(ImmersiveMode)->Unit,hasEffects:Boolean){
    var open by remember{mutableStateOf(false)}
    Box{
        OutlinedIconButton(onClick={open=true},modifier=Modifier.size(32.dp),shape=CircleShape){Icon(Icons.Default.Tune,tr("Ferramentas de áudio"),Modifier.size(18.dp),tint=if(hasEffects)MaterialTheme.colorScheme.primary else LocalContentColor.current)}
        DropdownMenu(open,{open=false}){
            DropdownMenuItem(text={Text(tr("Visualizador"))},onClick={open=false;onTool(ImmersiveMode.Spectrum)},leadingIcon={Icon(Icons.Default.GraphicEq,null)})
            DropdownMenuItem(text={Text(tr("Equalizador"))},onClick={open=false;onTool(ImmersiveMode.Equalizer)},leadingIcon={Icon(Icons.Default.Equalizer,null)})
            DropdownMenuItem(text={Text(if(hasEffects)tr("Estúdio · efeitos ativos") else tr("Estúdio"))},onClick={open=false;onTool(ImmersiveMode.Studio)},leadingIcon={Icon(Icons.Default.Tune,null)})
        }
    }
}

@Composable private fun DockActions(active:ListeningPanel?,onDock:(ListeningPanel)->Unit){
    ListeningPanel.entries.forEach{panel->
        val icon=if(panel==ListeningPanel.Lyrics)Icons.Default.Lyrics else Icons.Default.QueueMusic
        if(active==panel)FilledTonalIconButton(onClick={onDock(panel)},modifier=Modifier.size(32.dp),shape=CircleShape){
            Icon(icon,panel.label,Modifier.size(18.dp),tint=MaterialTheme.colorScheme.primary)
        }else OutlinedIconButton(onClick={onDock(panel)},modifier=Modifier.size(32.dp),shape=CircleShape){
            Icon(icon,panel.label,Modifier.size(18.dp))
        }
    }
}

private data class FullArtwork(val bitmap:ImageBitmap,val color:Color,val palette:ArtworkPalette?)
private fun loadFullArtwork(track:LocalTrack):FullArtwork?=runCatching{
    val bytes=readCover(track.path)?:return@runCatching null
    ImageIO.createImageInputStream(ByteArrayInputStream(bytes)).use{stream->
        val reader=ImageIO.getImageReaders(stream).asSequence().firstOrNull()?:return@use null
        try{
            reader.input=stream
            val w=reader.getWidth(0);val h=reader.getHeight(0)
            if(w !in 1..20000||h !in 1..20000)return@use null
            val step=((max(w,h)+999)/1000).coerceAtLeast(1)
            val params=reader.defaultReadParam.apply{setSourceSubsampling(step,step,0,0)}
            val img=reader.read(0,params)
            var r=0L;var g=0L;var b=0L;var n=0L
            for(y in 0 until img.height step (img.height/24).coerceAtLeast(1))
                for(x in 0 until img.width step (img.width/24).coerceAtLeast(1)){
                    val rgb=img.getRGB(x,y)
                    if((rgb ushr 24)>128){r+=(rgb shr 16 and 255);g+=(rgb shr 8 and 255);b+=(rgb and 255);n++}
                }
            val color=if(n>0)Color((r/n).toInt(),(g/n).toInt(),(b/n).toInt()) else Color(0xFFB57BFF)
            val png=ByteArrayOutputStream().also{ImageIO.write(img,"png",it)}.toByteArray()
            FullArtwork(org.jetbrains.skia.Image.makeFromEncoded(png).toComposeImageBitmap(),color,ArtworkPalette.from(img))
        }finally{reader.dispose()}
    }
}.getOrNull()

@Composable
private fun FadeControls(visible:Boolean,modifier:Modifier=Modifier,duration:Int,collapse:Boolean=false,content:@Composable AnimatedVisibilityScope.()->Unit){
    val enter=fadeIn(tween(duration)) + (if(collapse)expandVertically(tween(duration),expandFrom=Alignment.Top) else EnterTransition.None)
    val exit=fadeOut(tween(duration)) + (if(collapse)shrinkVertically(tween(duration),shrinkTowards=Alignment.Top) else ExitTransition.None)
    AnimatedVisibility(visible,modifier,enter=enter,exit=exit,content=content)
}

@Composable private fun ArtworkCard(art:FullArtwork?,accent:Color,modifier:Modifier=Modifier,themed:Boolean=false){
    BoxWithConstraints(modifier,contentAlignment=Alignment.Center){
        val w=maxWidth;val h=maxHeight
        val ratio=art?.bitmap?.let{it.width.toFloat()/it.height.coerceAtLeast(1)}?.coerceIn(.1f,10f)?:1f
        val imageWidth=minOf(w,h*ratio)
        val imageHeight=imageWidth/ratio
        Box(Modifier.size(imageWidth,imageHeight).clip(RoundedCornerShape(20.dp)).background(if(themed)MaterialTheme.colorScheme.surfaceVariant else Color(0xFF282134)),contentAlignment=Alignment.Center){
            if(art!=null)Image(art.bitmap,tr("Capa do álbum"),Modifier.fillMaxSize(),contentScale=ContentScale.Fit)
            else Icon(Icons.Default.MusicNote,tr("Sem capa"),Modifier.size(64.dp),tint=accent)
        }
    }
}

@Composable internal fun ImmersivePlayer(mode:ImmersiveMode,track:LocalTrack?,c:PlayerControls,engine:AudioEngine,
    spectrogram:Boolean,onSpectrum:()->Unit,p:PresentationPrefs,expand:(ImmersiveMode?)->Unit,queueOpen:Boolean,onQueue:()->Unit,queueContent:@Composable ()->Unit,onTags:()->Unit,onEditLyrics:()->Unit,onAddPlaylist:()->Unit,onFavorite:()->Unit,isFavorite:Boolean,onLyricSeek:(Long)->Unit,canHide:Boolean=true,keyActivity:Long=0L){
    var activity by remember{mutableLongStateOf(System.nanoTime())}
    var visible by remember{mutableStateOf(true)}
    var pointerDown by remember{mutableStateOf(false)}
    val dual=mode==ImmersiveMode.LyricsSpectrum||mode==ImmersiveMode.StudioSpectrum
    val studioMode=mode==ImmersiveMode.Studio||mode==ImmersiveMode.StudioSpectrum
    LaunchedEffect(studioMode,queueOpen){if(studioMode&&queueOpen)onQueue()}
    var lyricsLeft by remember{mutableStateOf(true)}
    var studioLeft by remember{mutableStateOf(true)}
    var lastMode by remember{mutableStateOf(mode)}
    var panelOnly by remember{mutableStateOf(mode==ImmersiveMode.Equalizer||mode==ImmersiveMode.Studio||mode==ImmersiveMode.Spectrum&&p.spectrumExpanded)}
    var menu by remember{mutableStateOf(false)}
    var speedMenu by remember{mutableStateOf(false)}
    val textFocus=LocalTextEntryFocus.current
    val foreground=LocalDesktopForeground.current
    LaunchedEffect(activity,keyActivity,p.autoHide,p.hideSeconds,mode,panelOnly,queueOpen,menu,speedMenu,canHide,pointerDown){
        visible=true
        if(p.autoHide&&canHide&&!menu&&!speedMenu&&!queueOpen&&!pointerDown){
            delay(p.hideSeconds*1000L)
            if(!textFocus.active)visible=false
        }
    }
    LaunchedEffect(canHide){if(!canHide)pointerDown=false}
    LaunchedEffect(mode){
        panelOnly=mode==ImmersiveMode.Equalizer||mode==ImmersiveMode.Studio||
            (mode==ImmersiveMode.Spectrum&&p.spectrumExpanded)||
            ((lastMode==ImmersiveMode.LyricsSpectrum||lastMode==ImmersiveMode.StudioSpectrum)&&(mode==ImmersiveMode.Lyrics||mode==ImmersiveMode.Spectrum))
        lastMode=mode
    }
    val transparentPointer=remember{
        runCatching{
            val toolkit=java.awt.Toolkit.getDefaultToolkit()
            val size=toolkit.getBestCursorSize(16,16)
            if(size.width<=0||size.height<=0)PointerIcon.Default
            else PointerIcon(toolkit.createCustomCursor(
                java.awt.image.BufferedImage(size.width,size.height,java.awt.image.BufferedImage.TYPE_INT_ARGB),
                java.awt.Point(0,0),"NickBar invisible cursor"))
        }.getOrDefault(PointerIcon.Default)
    }
    val hidePointer=!visible&&canHide&&p.autoHide&&!menu&&!speedMenu&&!queueOpen
    val art by produceState<FullArtwork?>(null,track?.path,coverRevision){
        value=track?.let{withContext(Dispatchers.IO){loadFullArtwork(it)}}
    }
    val baseScheme=MaterialTheme.colorScheme
    val palette=if(p.artworkTheme)art?.palette else null
    val scheme=animatedArtworkScheme(baseScheme,palette,p.motion)
    val accent=scheme.primary
    val tint=if(p.artworkColors)art?.color?:baseScheme.primary else baseScheme.primary
    val top by animateColorAsState(lerp(Color(0xFF15101F),tint,.31f),tween(if(p.motion)500 else 0))
    val backdrop=Brush.linearGradient(if(palette!=null)listOf(scheme.surface,scheme.background,lerp(scheme.background,scheme.secondary,.045f)) else listOf(top,Color(0xFF171321),Color(0xFF0D0B13)))
    val speed=if(p.motion)360 else 0
    var lastPanel by remember{mutableStateOf(if(mode==ImmersiveMode.Player||dual)ImmersiveMode.Lyrics else mode)}
    LaunchedEffect(mode){if(mode!=ImmersiveMode.Player&&!dual)lastPanel=mode}
    val fraction by animateFloatAsState(if(mode==ImmersiveMode.Player)0f else if(panelOnly||dual)1f else if(visible).53f else .62f,tween(speed,easing=FastOutSlowInEasing))
    MaterialTheme(colorScheme=scheme){
    CompositionLocalProvider(LocalContentColor provides scheme.onSurface){
    BoxWithConstraints(Modifier.fillMaxSize().background(backdrop).desktopBackdrop(accent,p.motion&&p.backdropAnimated&&foreground)
        .pointerHoverIcon(if(hidePointer)transparentPointer else PointerIcon.Default,overrideDescendants=hidePointer)
        .pointerInput(Unit){
        awaitPointerEventScope{
            var previousMouseAt:Offset?=null
            while(true){
                val e=awaitPointerEvent(PointerEventPass.Initial)
                val pressed=e.type!=PointerEventType.Exit&&e.changes.any{it.pressed}
                if(pointerDown!=pressed)pointerDown=pressed
                val position=e.changes.firstOrNull()?.position
                val movement=e.type==PointerEventType.Move&&position!=null&&position!=previousMouseAt
                previousMouseAt=if(e.type==PointerEventType.Exit)null else position
                if(movement||e.type==PointerEventType.Enter||e.type==PointerEventType.Press||
                    e.type==PointerEventType.Release||e.type==PointerEventType.Scroll){
                    visible=true
                    activity=System.nanoTime()
                }
            }
        }
    }){
        val availableWidth=maxWidth
        val horizontal=availableWidth>=760.dp
        val topHeight by animateDpAsState(if(visible)50.dp else 0.dp,tween(speed,easing=FastOutSlowInEasing),label="immersive-header-height")
        val bottomHeight by animateDpAsState(if(visible){if(horizontal)92.dp else 126.dp}else 54.dp,tween(speed,easing=FastOutSlowInEasing),label="immersive-footer-height")
        val outerPad by animateDpAsState(if(visible)20.dp else 12.dp,tween(speed,easing=FastOutSlowInEasing),label="immersive-outer-padding")
        Column(Modifier.fillMaxSize().padding(horizontal=outerPad,vertical=10.dp)){
            Box(Modifier.fillMaxWidth().height(topHeight).clipToBounds()){
                FadeControls(visible,duration=speed){
                    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(6.dp),verticalAlignment=Alignment.CenterVertically){
                        Text("NickBar",fontWeight=FontWeight.Bold,color=accent,modifier=Modifier.weight(1f),maxLines=1)
                        standardImmersiveModes.forEach{item->
                            val action:()->Unit={
                                val next=nextImmersiveMode(mode,item)
                                if((next==ImmersiveMode.LyricsSpectrum||next==ImmersiveMode.StudioSpectrum||next==ImmersiveMode.Studio)&&queueOpen)onQueue()
                                expand(next);activity=System.nanoTime()
                            }
                            val icon=when(item){ImmersiveMode.Player->Icons.Default.Album;ImmersiveMode.Lyrics->Icons.Default.Lyrics;ImmersiveMode.Spectrum->Icons.Default.GraphicEq;ImmersiveMode.Equalizer->Icons.Default.Equalizer;ImmersiveMode.Studio->Icons.Default.Tune;ImmersiveMode.LyricsSpectrum,ImmersiveMode.StudioSpectrum->Icons.Default.SwapHoriz}
                            if(item==mode||dual&&(item==ImmersiveMode.Spectrum||item==(if(studioMode)ImmersiveMode.Studio else ImmersiveMode.Lyrics)))FilledTonalIconButton(onClick=action,modifier=Modifier.size(38.dp),shape=CircleShape){Icon(icon,item.label,tint=accent)}
                            else OutlinedIconButton(onClick=action,modifier=Modifier.size(38.dp),shape=CircleShape){Icon(icon,item.label)}
                        }
                        if(dual)OutlinedIconButton(onClick={if(studioMode)studioLeft=!studioLeft else lyricsLeft=!lyricsLeft;activity=System.nanoTime()},modifier=Modifier.size(38.dp),shape=CircleShape){
                            Icon(if(horizontal)Icons.Default.SwapHoriz else Icons.Default.SwapVert,if(studioMode)tr("Trocar posição do Estúdio e visualizador") else tr("Trocar posição de letras e visualizador"))
                        }
                        if(queueOpen)FilledTonalIconButton(onClick=onQueue,modifier=Modifier.size(38.dp),shape=CircleShape){Icon(Icons.Default.QueueMusic,tr("Fechar fila"),tint=accent)}
                        else OutlinedIconButton(onClick=onQueue,enabled=!studioMode,modifier=Modifier.size(38.dp),shape=CircleShape){Icon(Icons.Default.QueueMusic,tr("Abrir fila"))}
                        Box{
                            OutlinedIconButton(onClick={menu=true},enabled=track!=null,modifier=Modifier.size(38.dp),shape=CircleShape){Icon(Icons.Default.MoreVert,tr("Opções da música"))}
                            DropdownMenu(menu,{menu=false}){
                                DropdownMenuItem(text={Text(tr("Editar etiquetas"))},onClick={menu=false;onTags()})
                                DropdownMenuItem(text={Text(tr("Editar letra"))},onClick={menu=false;onEditLyrics()})
                                DropdownMenuItem(text={Text(tr("Adicionar à playlist"))},onClick={menu=false;onAddPlaylist()})
                                DropdownMenuItem(text={Text(if(isFavorite)tr("Remover dos favoritos") else tr("Adicionar aos favoritos"))},onClick={menu=false;onFavorite()})
                            }
                        }
                        OutlinedIconButton(onClick={expand(null)},modifier=Modifier.size(38.dp),shape=CircleShape){Icon(Icons.Default.FullscreenExit,tr("Sair da tela cheia (Esc)"))}
                    }
                }
            }
            ListeningDock(if(queueOpen&&!studioMode)ListeningPanel.Queue else null,p.motion,Modifier.weight(1f).fillMaxWidth(),overlayBelow=1050.dp,dock={queueContent()}){
            Crossfade(if(dual)mode else null,Modifier.fillMaxSize(),animationSpec=tween(speed),label="immersive-dual"){
            paired->
            if(paired!=null)DualListeningView(track,c,engine,spectrogram,onSpectrum,p,visible,if(paired==ImmersiveMode.StudioSpectrum)studioLeft else lyricsLeft,onLyricSeek,paired==ImmersiveMode.StudioSpectrum)
            else BoxWithConstraints(Modifier.fillMaxSize()){
                val contentWidth=maxWidth
                val contentHeight=maxHeight
                val horizontal=contentWidth>=680.dp
                val artwork:@Composable (Modifier)->Unit={m->
                    Box(m,contentAlignment=Alignment.Center){
                        Crossfade(art,Modifier.widthIn(max=650.dp).heightIn(max=650.dp).fillMaxSize(.84f),animationSpec=tween(if(p.motion)350 else 0),label="artwork"){image->
                            ArtworkCard(image,accent,Modifier.fillMaxSize(),p.artworkTheme)
                        }
                    }
                }
                val panel:@Composable (Modifier)->Unit={m->
                    Column(m.clip(RoundedCornerShape(20.dp)).background((if(p.artworkTheme)MaterialTheme.colorScheme.surface else Color(0xFF211B2B)).copy(alpha=if(p.artworkTheme).90f else .72f)).padding(14.dp)){
                        FadeControls(visible,duration=speed,collapse=true){
                            Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(6.dp)){
                                Text(lastPanel.label,Modifier.weight(1f),fontWeight=FontWeight.SemiBold,maxLines=1)
                                if(lastPanel==ImmersiveMode.Spectrum)OutlinedButton(onClick=onSpectrum){Text(if(spectrogram)tr("Barras") else tr("Espectrograma"))}
                                if(lastPanel!=ImmersiveMode.Studio)OutlinedIconButton(onClick={panelOnly=!panelOnly;activity=System.nanoTime()},modifier=Modifier.size(36.dp),shape=CircleShape){
                                    Icon(if(panelOnly)Icons.Default.FullscreenExit else Icons.Default.Fullscreen,if(panelOnly)tr("Mostrar capa ao lado") else tr("Expandir painel"))
                                }
                            }
                        }
                        Crossfade(lastPanel,modifier=Modifier.weight(1f).fillMaxWidth(),animationSpec=tween(speed),label="panel-content"){current->
                            if(current==ImmersiveMode.Lyrics)Crossfade(track,Modifier.fillMaxSize(),animationSpec=tween(speed),label="lyrics-track"){shown->
                                ImmersiveLyrics(shown,if(shown?.path==track?.path)c.position else 0L,Modifier.fillMaxSize(),p.motion,{ms->if(shown?.path==track?.path)onLyricSeek(ms)},visible)
                            }
                            else if(current==ImmersiveMode.Studio)LiveStudioPanel(c,p.motion,Modifier.fillMaxSize())
                            else if(current==ImmersiveMode.Equalizer)EqualizerPanel(engine,Modifier.fillMaxSize(),motion=p.motion,showHeader=visible,showPeaks=p.peakMarkers)
                            else SpectrumPanel(engine,Modifier.fillMaxSize(),spectrogram,showHeader=visible,showPeaks=p.peakMarkers,motion=p.motion)
                        }
                    }
                }
                if(horizontal){
                    Row(Modifier.fillMaxSize(),verticalAlignment=Alignment.CenterVertically){
                        if(fraction<.999f)artwork(Modifier.width(contentWidth*(1f-fraction)).fillMaxHeight())
                        if(fraction>.015f)Box(Modifier.width(contentWidth*fraction).fillMaxHeight().clip(RoundedCornerShape(20.dp))){
                            if(fraction>.16f)panel(Modifier.fillMaxSize().alpha(((fraction-.16f)/.22f).coerceIn(0f,1f)))
                        }
                    }
                }else{
                    Column(Modifier.fillMaxSize(),horizontalAlignment=Alignment.CenterHorizontally){
                        if(fraction<.999f)artwork(Modifier.fillMaxWidth().height(contentHeight*(1f-fraction)))
                        if(fraction>.16f)panel(Modifier.fillMaxWidth().height(contentHeight*fraction).alpha(((fraction-.16f)/.22f).coerceIn(0f,1f)))
                    }
                }
            }
            }
            }
            // Same alignment and sizing as the library player, without replacing the session.
            if(horizontal){
                Row(Modifier.fillMaxWidth().height(bottomHeight).clipToBounds(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)){
                    TrackIdentity(track,Modifier.weight(1f),cover=false,motion=p.motion,showAudioInfo=visible)
                    Box(Modifier.width(minOf(availableWidth*.44f,560.dp)),contentAlignment=Alignment.Center){
                        FadeControls(visible,duration=speed){
                            Column(Modifier.fillMaxWidth(),horizontalAlignment=Alignment.CenterHorizontally){TransportWithSpeed(c,p.motion){speedMenu=it;activity=System.nanoTime()};Timeline(c,p,Modifier.fillMaxWidth())}
                        }
                    }
                    Box(Modifier.weight(1f),contentAlignment=Alignment.CenterEnd){
                        FadeControls(visible,duration=speed){
                            Volume(c,Modifier.widthIn(max=200.dp).fillMaxWidth(),p.motion)
                        }
                    }
                }
            }else{
                Column(Modifier.fillMaxWidth().height(bottomHeight).clipToBounds()){
                    TrackIdentity(track,Modifier.fillMaxWidth(),cover=false,motion=p.motion,showAudioInfo=visible)
                    FadeControls(visible,duration=speed){
                        Column(Modifier.fillMaxWidth(),horizontalAlignment=Alignment.CenterHorizontally){TransportWithSpeed(c,p.motion){speedMenu=it;activity=System.nanoTime()};Timeline(c,p,Modifier.fillMaxWidth())}
                    }
                }
            }
        }
    }
}

}
}

@Composable private fun DualListeningView(track:LocalTrack?,c:PlayerControls,engine:AudioEngine,
    spectrogram:Boolean,onSpectrum:()->Unit,p:PresentationPrefs,showChrome:Boolean,lyricsLeft:Boolean,onLyricSeek:(Long)->Unit,studio:Boolean=false){
    val speed=if(p.motion)360 else 0
    BoxWithConstraints(Modifier.fillMaxSize().clipToBounds()){
        val wide=maxWidth>=680.dp
        val gap=12.dp
        val slotWidth=if(wide)((maxWidth-gap)/2).coerceAtLeast(0.dp) else maxWidth
        val slotHeight=if(wide)maxHeight else ((maxHeight-gap)/2).coerceAtLeast(0.dp)
        val order=animateFloatAsState(if(lyricsLeft)0f else 1f,tween(speed,easing=FastOutSlowInEasing),label="dual-panel-order")
        // Both composables retain their identity and animation state during the swap.
        // Moving them rather than replacing their content keeps lyrics and peaks alive.
        // Offset reads the animation in the placement phase, not in composition.
        // The spectrum keeps its independent render cadence.
        val axis=if(wide)slotWidth+gap else slotHeight+gap
        fun Modifier.panelOffset(lyrics:Boolean)=offset{
            val position=if(lyrics)order.value else 1f-order.value
            val distance=(axis*position).roundToPx()
            if(wide)IntOffset(distance,0)else IntOffset(0,distance)
        }
        val panelPadding by animateDpAsState(if(showChrome)14.dp else 10.dp,tween(speed),label="dual-panel-padding")
        val panelColor=(if(p.artworkTheme)MaterialTheme.colorScheme.surface else Color(0xFF211B2B)).copy(alpha=if(p.artworkTheme).90f else .72f)
        Column(Modifier.panelOffset(true).size(slotWidth,slotHeight).clip(RoundedCornerShape(20.dp))
            .background(panelColor).padding(panelPadding)){
            FadeControls(showChrome,duration=speed,collapse=true){
                Text(if(studio)tr("Estúdio") else tr("Letras"),fontWeight=FontWeight.SemiBold,modifier=Modifier.padding(bottom=6.dp))
            }
            if(studio)LiveStudioPanel(c,p.motion,Modifier.weight(1f).fillMaxWidth())
            else Crossfade(track,Modifier.weight(1f).fillMaxWidth(),animationSpec=tween(speed),label="dual-lyrics-track"){shown->
                ImmersiveLyrics(shown,if(shown?.path==track?.path)c.position else 0L,Modifier.fillMaxSize(),p.motion,
                    {ms->if(shown?.path==track?.path)onLyricSeek(ms)},showChrome)
            }
        }
        Column(Modifier.panelOffset(false).size(slotWidth,slotHeight).clip(RoundedCornerShape(20.dp))
            .background(panelColor).padding(panelPadding)){
            FadeControls(showChrome,duration=speed,collapse=true){
                Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(6.dp)){
                    Text(tr("Visualizador"),Modifier.weight(1f),fontWeight=FontWeight.SemiBold,maxLines=1)
                    OutlinedButton(onClick=onSpectrum){Text(if(spectrogram)tr("Barras") else tr("Espectrograma"))}
                }
            }
            SpectrumPanel(engine,Modifier.weight(1f).fillMaxWidth(),spectrogram,showHeader=showChrome,showPeaks=p.peakMarkers,motion=p.motion)
        }
    }
}

@Composable private fun LiveStudioPanel(c:PlayerControls,motion:Boolean,modifier:Modifier=Modifier){
    val scroll=androidx.compose.foundation.rememberScrollState()
    Box(modifier,contentAlignment=Alignment.TopCenter){
        Column(Modifier.widthIn(max=900.dp).fillMaxWidth().fillMaxHeight().smoothVerticalScroll(scroll).padding(horizontal=12.dp,vertical=4.dp)){
            PhyAdjustments(c.liveFx,c.onLiveFx,motion,live=true)
        }
    }
}

@Composable private fun ImmersiveLyrics(track:LocalTrack?,position:Long,modifier:Modifier,motion:Boolean,onSeek:(Long)->Unit,showChrome:Boolean){
    val doc by produceState(LyricsDocument(),track?.path,lyricsRevision){value=LyricsDocument();value=track?.let{withContext(Dispatchers.IO){loadLyricDocument(it)}}?:LyricsDocument()}
    Column(modifier){
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()){
            val inset=(maxHeight*.18f).coerceIn(20.dp,120.dp)
            SyncedLyrics(doc.raw,position,Modifier.fillMaxSize(),motion,onSeek,large=true,topInset=inset)
        }
        FadeControls(doc.lrclib&&showChrome,duration=if(motion)360 else 0,collapse=true){LyricsCredit()}
    }
}
