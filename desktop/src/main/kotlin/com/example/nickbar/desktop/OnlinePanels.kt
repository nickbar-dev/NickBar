package com.example.nickbar.desktop

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.*
import java.awt.Desktop
import java.net.URI
import java.net.URLEncoder
import java.net.HttpURLConnection
import java.util.Properties
import org.json.JSONObject

internal object Services {
    private val config=Properties().apply{Services::class.java.getResourceAsStream("/desktop-services.properties")?.use{load(it)}}
    fun origin(key:String)=config.getProperty(key,"")
    fun get(url:String,limit:Int=2_000_000,headers:Map<String,String> = emptyMap()):JSONObject {
        val uri=URI(url);require(uri.scheme=="https"&&uri.host!=null&&uri.userInfo==null)
        val c=uri.toURL().openConnection() as HttpURLConnection
        try{c.connectTimeout=8000;c.readTimeout=12000;c.instanceFollowRedirects=false;c.setRequestProperty("User-Agent","NickBar-Desktop (https://github.com/nickbar-dev/NickBar)");headers.forEach{(key,value)->c.setRequestProperty(key,value)}
            require(c.responseCode==200){tr("Serviço retornou HTTP {0}", (c.responseCode))}
            val bytes=c.inputStream.use{it.readNBytes(limit+1)};require(bytes.size<=limit)
            return JSONObject(bytes.toString(Charsets.UTF_8))
        }finally{c.disconnect()}
    }
}
internal fun openPage(url:String){runCatching{val uri=URI(url);if(uri.scheme=="https"&&uri.host in setOf("soundcloud.com","www.soundcloud.com","audius.co","www.audius.co","github.com","lrclib.net")&&uri.userInfo==null)Desktop.getDesktop().browse(uri)}}
private fun enc(s:String)=URLEncoder.encode(s,Charsets.UTF_8)
internal data class OnlineItem(val title:String,val subtitle:String,val link:String="")
@Composable internal fun OnlinePanel(kind:String,modifier:Modifier=Modifier){
    var query by remember{mutableStateOf("")};var service by remember{mutableStateOf("SoundCloud")};var period by remember{mutableStateOf("30")}
    var rows by remember(kind){mutableStateOf<List<OnlineItem>>(emptyList())};var status by remember(kind){mutableStateOf("")};var busy by remember{mutableStateOf(false)}
    val scope=rememberCoroutineScope()
    fun request(){if(busy)return;busy=true;status=tr("Consultando…")
        scope.launch {try{
            rows=withContext(Dispatchers.IO){
                val json=when(kind){
                    "Descobrir"->if(service=="SoundCloud"){val base=Services.origin("nickbarSoundCloudUrl");require(base.isNotBlank()){tr("SoundCloud não configurado.")};Services.get("$base/search?q=${enc(query)}&type=tracks")}
                        else Services.get("https://api.audius.co/v1/tracks/search?query=${enc(query)}")
                    "Ranking"->{val base=Services.origin("nickbarRankingUrl");require(base.isNotBlank()){tr("Ranking não configurado.")};Services.get("$base/api/ranking?period=$period")}
                    else->{val base=Services.origin("nickbarStoriesUrl");require(base.isNotBlank()){tr("Stories não configurados.")};Services.get("$base/api/stories")}
                }
                val list=json.optJSONArray(if(kind=="Stories")"stories" else if(kind=="Descobrir"&&service=="Audius")"data" else "tracks")?:org.json.JSONArray()
                (0 until list.length().coerceAtMost(if(kind=="Stories")12 else 50)).mapNotNull{i->
                    val item=list.optJSONObject(i)?:return@mapNotNull null
                    when(kind){
                        "Descobrir"->{
                            val title=item.optString("title");val artist=item.optString("artist").ifBlank{item.optJSONObject("user")?.optString("name").orEmpty()}
                            val link=if(service=="SoundCloud")item.optString("source") else "https://audius.co"+item.optString("permalink")
                            if(title.isBlank())null else OnlineItem(title,artist,link)
                        }
                        "Ranking"->OnlineItem(item.optString("displayTitle",item.optString("title")),item.optString("displayArtist",item.optString("artist"))+" · "+item.optLong("plays",item.optLong("play_count"))+tr(" reproduções"))
                        else->{val id=item.optString("id");if(!id.matches(Regex("[a-f0-9-]{36}")))null else{
                            val detail=Services.get(Services.origin("nickbarStoriesUrl")+"/api/stories/"+id,720000).optJSONObject("story")
                            val cards=detail?.optJSONArray("cards");val text=(0 until (cards?.length()?:0).coerceAtMost(4)).joinToString("\n"){cards?.optJSONObject(it)?.optString("text").orEmpty()}
                            OnlineItem(item.optString("authorName","NickBar"),text.ifBlank{tr("Story publicado")})
                        }}
                    }
                }
            };status=if(rows.isEmpty())tr("Nenhum resultado.") else tr("{0} resultados", (rows.size))
        }catch(e:CancellationException){throw e}catch(e:Exception){status=e.message?:tr("Serviço indisponível");rows=emptyList()}finally{busy=false}}
    }
    LaunchedEffect(kind){if(kind=="Stories")request()}
    Column(modifier,verticalArrangement=Arrangement.spacedBy(12.dp)){
        if(kind=="Descobrir"){
            Choice(tr("Catálogo"),service,listOf("SoundCloud","Audius"),{it}){service=it}
            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(10.dp),verticalAlignment=Alignment.CenterVertically){
                OutlinedTextField(query,{query=it},modifier=Modifier.weight(1f).playerTextEntry(),label={Text(tr("Pesquisar músicas"))},singleLine=true)
                Button(onClick={request()},enabled=query.isNotBlank()&&!busy){Text(tr("Pesquisar"))}
            }
            Text(tr("Os resultados abrem no serviço original."),fontSize=12.sp)
        }else{
            if(kind=="Stories")Text(tr("Somente visualização de Stories nesta versão para PC."),fontSize=12.sp)
            if(kind=="Ranking")Choice(tr("Período"),period,listOf("24h","7","30"),{if(it=="24h")tr("24 horas") else tr("{0} dias", (it))}){period=it}
            OutlinedButton(onClick={request()},enabled=!busy){Text(tr("Atualizar"))}
        }
        if(busy)LinearProgressIndicator(Modifier.fillMaxWidth())
        Text(trMessage(status),color=MaterialTheme.colorScheme.onSurfaceVariant)
        val scroll=androidx.compose.foundation.lazy.rememberLazyListState()
        LazyColumn(Modifier.weight(1f).smoothWheel(scroll),state=scroll,verticalArrangement=Arrangement.spacedBy(8.dp)){
            items(rows){item->Card(Modifier.fillMaxWidth(),colors=CardDefaults.cardColors(containerColor=MaterialTheme.colorScheme.surface.copy(alpha=.65f))){Row(Modifier.fillMaxWidth().padding(12.dp),verticalAlignment=Alignment.CenterVertically){
                Column(Modifier.weight(1f)){Text(item.title);Text(item.subtitle,color=MaterialTheme.colorScheme.onSurfaceVariant)}
                if(item.link.isNotBlank())OutlinedButton(onClick={openPage(item.link)}){Text(tr("Abrir"))}
            }}}
        }
    }
}
