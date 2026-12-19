package com.example.nickbar.desktop

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.*
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.Base64
import javax.imageio.ImageIO

private data class DesktopStory(val id:String,val author:String,val count:Int,val expiresNanos:Long)
private data class DesktopStoryCard(val text:String,val image:String?)
private fun readStoryBitmap(encoded:String?):ImageBitmap?=runCatching{
    if(encoded.isNullOrBlank()||encoded.length>175_000)return@runCatching null
    val raw=Base64.getDecoder().decode(encoded)
    ImageIO.createImageInputStream(ByteArrayInputStream(raw)).use{stream->
        val reader=ImageIO.getImageReaders(stream).asSequence().firstOrNull()?:return@use null
        try{
            reader.input=stream
            require(reader.getWidth(0) in 1..2048&&reader.getHeight(0) in 1..2048)
            val png=ByteArrayOutputStream().also{ImageIO.write(reader.read(0),"png",it)}.toByteArray()
            org.jetbrains.skia.Image.makeFromEncoded(png).toComposeImageBitmap()
        }finally{reader.dispose()}
    }
}.getOrNull()

@Composable internal fun DesktopStoriesPanel(modifier:Modifier=Modifier,motion:Boolean=true){
    val base=Services.origin("nickbarStoriesUrl")
    var list by remember{mutableStateOf<List<DesktopStory>>(emptyList())}
    var status by remember{mutableStateOf("")}
    var selected by remember{mutableStateOf<DesktopStory?>(null)}
    var busy by remember{mutableStateOf(false)}
    val scope=rememberCoroutineScope()
    fun refresh(){
        if(busy)return
        busy=true
        scope.launch{
            try{
                list=withContext(Dispatchers.IO){
                    require(base.isNotBlank())
                    val json=Services.get("$base/api/stories",65536)
                    val now=json.getLong("serverTime")
                    val entries=json.getJSONArray("stories")
                    val received=System.nanoTime()
                    (0 until entries.length().coerceAtMost(35)).mapNotNull{i->
                        val item=entries.optJSONObject(i)?:return@mapNotNull null
                        val id=item.optString("id")
                        val remaining=item.optLong("expiresAt")-now
                        if(!id.matches(Regex("[a-f0-9-]{36}"))||remaining !in 1L..86_400_000L)null
                        else DesktopStory(id,item.optString("authorName","NickBar").take(96),item.optInt("cardCount",1).coerceIn(1,4),received+remaining*1_000_000)
                    }
                }
                status=if(list.isEmpty())tr("Nenhum story disponível.") else ""
            }catch(e:CancellationException){throw e}catch(_:Exception){status=tr("Não foi possível carregar os Stories.")}finally{busy=false}
        }
    }
    LaunchedEffect(Unit){refresh();while(true){delay(60_000);refresh()}}
    LaunchedEffect(list){val expiry=list.minOfOrNull{it.expiresNanos}?:return@LaunchedEffect;delay(((expiry-System.nanoTime())/1_000_000).coerceAtLeast(1));list=list.filter{it.expiresNanos>System.nanoTime()}}
    Column(modifier,verticalArrangement=Arrangement.spacedBy(12.dp)){
        Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)){
            Text(tr("Somente visualização no PC."),Modifier.weight(1f),fontSize=13.sp,color=MaterialTheme.colorScheme.onSurfaceVariant)
            OutlinedButton(onClick=::refresh,enabled=!busy){Text(tr("Atualizar"))}
        }
        if(busy)LinearProgressIndicator(Modifier.fillMaxWidth())
        if(status.isNotBlank())Text(trMessage(status))
        val scroll=rememberLazyListState()
        LazyColumn(Modifier.weight(1f).smoothWheel(scroll),state=scroll,verticalArrangement=Arrangement.spacedBy(8.dp)){
            items(list,key={it.id}){story->
                Card(Modifier.fillMaxWidth(),colors=CardDefaults.cardColors(containerColor=MaterialTheme.colorScheme.surface.copy(alpha=.65f))){
                    Row(Modifier.fillMaxWidth().padding(14.dp),verticalAlignment=Alignment.CenterVertically){
                        Column(Modifier.weight(1f)){Text(story.author,fontWeight=FontWeight.SemiBold);Text("${story.count} ${if(story.count==1)tr("cartão") else tr("cartões")}",fontSize=12.sp)}
                        OutlinedButton(onClick={selected=story}){Text(tr("Ver story"))}
                    }
                }
            }
        }
    }
    selected?.let{story->key(story.id){DesktopStoryViewer(story,base,motion){selected=null}}}
}

@Composable private fun DesktopStoryViewer(story:DesktopStory,base:String,motion:Boolean,onClose:()->Unit){
    var cards by remember{mutableStateOf<List<DesktopStoryCard>>(emptyList())}
    var index by remember{mutableIntStateOf(0)}
    var status by remember{mutableStateOf(tr("Carregando story…"))}
    LaunchedEffect(story.id){
        try{
            cards=withContext(Dispatchers.IO){
                val json=Services.get("$base/api/stories/${story.id}",720000).getJSONObject("story").getJSONArray("cards")
                require(json.length() in 1..4)
                (0 until json.length()).map{i->val item=json.getJSONObject(i);DesktopStoryCard(item.optString("text").take(280),item.optString("image").takeUnless{it.isBlank()||it=="null"||it.length>175000})}
            }
            status=""
        }catch(e:CancellationException){throw e}catch(_:Exception){status=tr("Story indisponível.")}
    }
    LaunchedEffect(story.expiresNanos){delay(((story.expiresNanos-System.nanoTime())/1_000_000).coerceAtLeast(0));onClose()}
    NickDialog(onDismissRequest=onClose,title={Text(story.author)},text={
        Column(Modifier.fillMaxWidth().heightIn(max=500.dp),verticalArrangement=Arrangement.spacedBy(10.dp)){
            if(status.isNotBlank())Text(trMessage(status))
            if(cards.isNotEmpty()){
                Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(4.dp)){
                    cards.indices.forEach{i->Box(Modifier.weight(1f).height(4.dp).clip(RoundedCornerShape(4.dp)).background(if(i<=index)MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline))}
                }
                Crossfade(cards[index],Modifier.fillMaxWidth().weight(1f,fill=false),animationSpec=tween(if(motion)280 else 0),label="story-card"){card->
                    val bitmap by produceState<ImageBitmap?>(null,card.image){value=withContext(Dispatchers.IO){readStoryBitmap(card.image)}}
                    Column(Modifier.fillMaxWidth(),horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(10.dp)){
                        bitmap?.let{Image(it,tr("Imagem do story"),Modifier.fillMaxWidth().heightIn(max=340.dp).clip(RoundedCornerShape(16.dp)),contentScale=ContentScale.Fit)}
                        if(card.text.isNotBlank())Text(card.text,textAlign=TextAlign.Center,fontSize=18.sp,modifier=Modifier.fillMaxWidth())
                    }
                }
                Text("${index+1} / ${cards.size}",fontSize=12.sp)
            }
        }
    },confirmButton={Button(onClick={if(index<cards.lastIndex)index++ else onClose()}){Text(if(index<cards.lastIndex)tr("Próximo") else tr("Fechar"))}},dismissButton={OutlinedButton(onClick={index--},enabled=index>0){Text(tr("Anterior"))}},wide=true)
}
