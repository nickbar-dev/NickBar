package com.example.nickbar.desktop

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

internal enum class ListeningPanel(val sourceLabel:String) { Lyrics("Letras"), Queue("Fila"); val label:String get()=tr(sourceLabel) }

@Composable internal fun ListeningDock(panel:ListeningPanel?,motion:Boolean,modifier:Modifier=Modifier,overlayBelow:Dp=1250.dp,
    dock:@Composable (ListeningPanel)->Unit, body:@Composable ()->Unit){
    BoxWithConstraints(modifier.clipToBounds()){
        val available=maxWidth
        val target=minOf(340.dp,available*.72f)
        val overlay=available<overlayBelow
        val width by animateDpAsState(if(panel==null)0.dp else target,tween(if(motion)280 else 0),label="dock-width")
        var last by remember{mutableStateOf(panel?:ListeningPanel.Queue)}
        LaunchedEffect(panel){if(panel!=null)last=panel}
        val current=panel?:last
        val dockView:@Composable ()->Unit={
            Box(Modifier.width(width).fillMaxHeight().clipToBounds()){
                // Keep the inner layout at its final width while sliding it into view.
                Box(Modifier.requiredWidth(target).fillMaxHeight().align(Alignment.CenterStart).padding(6.dp)
                    .clip(RoundedCornerShape(18.dp)).background(MaterialTheme.colorScheme.surface)
                    .border(1.dp,MaterialTheme.colorScheme.outline,RoundedCornerShape(18.dp))){
                    Crossfade(current,Modifier.fillMaxSize(),animationSpec=tween(if(motion)180 else 0),label="dock-content"){dock(it)}
                }
            }
        }
        Row(Modifier.fillMaxSize()){
            Box(Modifier.weight(1f).fillMaxHeight()){body()}
            if(!overlay&&width>0.dp)dockView()
        }
        if(overlay&&width>0.dp)Box(Modifier.align(Alignment.CenterEnd)){dockView()}
    }
}

@Composable internal fun QueueContents(queue:List<LocalTrack>,activeIndex:Int,onPlay:(Int)->Unit,onRemove:(Int)->Unit,modifier:Modifier=Modifier){
    val scheme=MaterialTheme.colorScheme
    if(queue.isEmpty()){
        Box(modifier.fillMaxSize().padding(12.dp),contentAlignment=Alignment.Center){
            Text(tr("A fila está vazia. Adicione faixas pelo menu da biblioteca."),color=scheme.onSurfaceVariant)
        }
        return
    }
    Column(modifier.fillMaxSize(),verticalArrangement=Arrangement.spacedBy(8.dp)){
        queue.getOrNull(activeIndex)?.let{track->
            Text(tr("Tocando agora"),color=scheme.primary,fontSize=12.sp,fontWeight=FontWeight.SemiBold)
            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(scheme.primary.copy(alpha=.12f)).padding(8.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)){
                Cover(track.path,40)
                Column(Modifier.weight(1f)){
                    Text(track.title,maxLines=1,overflow=TextOverflow.Ellipsis,fontWeight=FontWeight.SemiBold)
                    Text(displayUnknownMetadata(track.artist),color=scheme.onSurfaceVariant,fontSize=11.sp,maxLines=1,overflow=TextOverflow.Ellipsis)
                }
                Icon(Icons.Default.GraphicEq,null,tint=scheme.primary)
            }
        }
        val next=(activeIndex+1).coerceAtLeast(0)
        Text(tr("A seguir · {0}", ((queue.size-next).coerceAtLeast(0))),color=scheme.onSurfaceVariant,fontSize=12.sp)
        val scroll=androidx.compose.foundation.lazy.rememberLazyListState()
        LazyColumn(Modifier.weight(1f).fillMaxWidth().smoothWheel(scroll),state=scroll,verticalArrangement=Arrangement.spacedBy(5.dp)){
            itemsIndexed(queue.drop(next),key={i,t->"${next+i}:${t.path}"}){index,t->
                Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(scheme.background.copy(alpha=.55f))
                    .clickable{onPlay(next+index)}.padding(start=8.dp,top=6.dp,bottom=6.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)){
                    Cover(t.path,34)
                    Column(Modifier.weight(1f)){
                        Text(t.title,maxLines=1,overflow=TextOverflow.Ellipsis,fontWeight=FontWeight.Medium,fontSize=13.sp)
                        Text(displayUnknownMetadata(t.artist),color=scheme.onSurfaceVariant,maxLines=1,overflow=TextOverflow.Ellipsis,fontSize=11.sp)
                    }
                    IconButton(onClick={onRemove(next+index)},modifier=Modifier.size(32.dp)){Icon(Icons.Default.Close,tr("Remover da fila"),Modifier.size(16.dp))}
                }
            }
        }
    }
}

@Composable internal fun DockFrame(title:String,onClose:()->Unit,modifier:Modifier=Modifier,onExpand:(()->Unit)?=null,content:@Composable ()->Unit){
    Column(modifier.fillMaxSize().padding(12.dp),verticalArrangement=Arrangement.spacedBy(10.dp)){
        Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(6.dp)){
            Text(title,Modifier.weight(1f),fontWeight=FontWeight.Bold,fontSize=19.sp)
            onExpand?.let{OutlinedIconButton(it,Modifier.size(32.dp),shape=CircleShape){Icon(Icons.Default.Fullscreen,tr("Expandir"),Modifier.size(17.dp))}}
            OutlinedIconButton(onClose,Modifier.size(32.dp),shape=CircleShape){Icon(Icons.Default.Close,tr("Fechar painel"),Modifier.size(17.dp))}
        }
        Box(Modifier.weight(1f).fillMaxWidth()){content()}
    }
}
