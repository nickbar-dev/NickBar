package com.example.nickbar.desktop

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONObject
import java.awt.Desktop
import java.net.*
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import java.util.UUID
import java.util.concurrent.atomic.AtomicReference
import javax.net.ssl.HttpsURLConnection

internal class DesktopRankingAccount(private val scope:CoroutineScope){
    private val auth=Services.origin("nickbarRankingAuthUrl")
    private val base=Services.origin("nickbarRankingUrl")
    private val key=Services.origin("nickbarRankingAuthKey")
    val configured=auth.isNotBlank()&&base.isNotBlank()&&key.startsWith("sb_publishable_")
    private class Session(var access:String,var refresh:String,var expiry:Long)
    private var session:Session?=null
    private val lock=Mutex()
    private var attempt:Job?=null
    var name by mutableStateOf("");private set
    var username by mutableStateOf("");private set
    var avatarUrl by mutableStateOf("");private set
    val canParticipate get()=signedIn&&!deletionPending
    var busy by mutableStateOf(false);private set
    var status by mutableStateOf("");private set
    var enabled by mutableStateOf(false);private set
    var signedIn by mutableStateOf(false);private set
    private var deletionPending=false
    private var participation=Any()
    fun mark():Any?=participation.takeIf{enabled&&signedIn}
    fun participate(value:Boolean){enabled=value&&signedIn&&!deletionPending;participation=Any()}
    fun cancel(){attempt?.cancel()}
    fun login(){
        if(!configured||busy||signedIn)return
        busy=true;status=tr("Aguardando autorização no navegador…")
        attempt=scope.launch{
            try{
                val result=authorize()
                val next=Session(result.getString("access_token"),result.getString("refresh_token"),System.currentTimeMillis()+1000L*result.optLong("expires_in",3600))
                val account=request(base+"/api/account","GET",token=next.access)
                val metadata=result.optJSONObject("user")?.optJSONObject("user_metadata")
                name=metadata?.optString("full_name").orEmpty().ifBlank{metadata?.optString("name").orEmpty()}.ifBlank{tr("Conta Discord")}
                username=metadata?.optString("preferred_username").orEmpty().ifBlank{metadata?.optString("user_name").orEmpty()}
                avatarUrl=metadata?.optString("avatar_url").orEmpty().ifBlank{metadata?.optString("picture").orEmpty()}
                deletionPending=account.optBoolean("deletionPending")
                session=next;signedIn=true;participate(false)
                status=if(deletionPending)tr("Conta com exclusão pendente.") else tr("Conectado. O envio ao ranking online é opcional.")
                val provider=result.optString("provider_token").takeUnless{it.isBlank()||it=="null"}
                if(provider!=null)scope.launch{
                    try{
                        val profile=request("https://discord.com/api/v10/users/@me","GET",token=provider)
                        if(session===next){
                            username=profile.optString("username").takeUnless{it=="null"}.orEmpty()
                            name=profile.optString("global_name").takeUnless{it.isBlank()||it=="null"}?:username.ifBlank{name}
                            val id=profile.optString("id")
                            val avatar=profile.optString("avatar")
                            if(id.matches(Regex("[0-9]{15,22}"))&&avatar.matches(Regex("(a_)?[a-f0-9]{32}")))avatarUrl="https://cdn.discordapp.com/avatars/$id/$avatar.png?size=128"
                        }
                    }catch(e:CancellationException){throw e}catch(_:Exception){}
                }
            }catch(e:CancellationException){status=tr("Login cancelado.");throw e}
            catch(e:Exception){status=if(e is HttpFailure)tr("Não foi possível conectar (HTTP {0}).", (e.code)) else tr("Login não concluído. Verifique a autorização e o endereço de retorno.")}
            finally{busy=false}
        }
    }
    fun logout(){
        val old=session
        session=null;signedIn=false;participate(false);name="";username="";avatarUrl="";status=tr("Sessão encerrada.")
        if(old!=null)scope.launch{runCatching{request(auth+"/auth/v1/logout?scope=local","POST",token=old.access,apiKey=key)}}
    }
    fun submit(captured:Any?,track:LocalTrack){
        val current=session?:return
        if(captured==null||captured!==mark()||track.artist.isBlank()||track.artist=="Artista desconhecido")return
        scope.launch{
            try{lock.withLock{
                if(session!==current||captured!==mark())return@withLock
                if(System.currentTimeMillis()+60_000>=current.expiry){
                    val refreshed=request(auth+"/auth/v1/token?grant_type=refresh_token","POST",JSONObject().put("refresh_token",current.refresh),apiKey=key)
                    current.access=refreshed.getString("access_token");current.refresh=refreshed.getString("refresh_token");current.expiry=System.currentTimeMillis()+1000L*refreshed.optLong("expires_in",3600)
                }
                if(session!==current||captured!==mark())return@withLock
                val body=JSONObject().put("eventId",UUID.randomUUID().toString()).put("title",track.title).put("artist",track.artist)
                if(track.album.isNotBlank()&&track.album!="Álbum desconhecido")body.put("album",track.album)
                request(base+"/api/plays","POST",body,token=current.access)
            }}catch(e:CancellationException){throw e}catch(e:Exception){if(e is HttpFailure&&e.code==401&&session===current)logout()}
        }
    }
    private fun random(n:Int)=Base64.getUrlEncoder().withoutPadding().encodeToString(ByteArray(n).also{SecureRandom().nextBytes(it)})
    private fun encode(s:String)=URLEncoder.encode(s,Charsets.UTF_8)
    private suspend fun authorize():JSONObject=withContext(Dispatchers.IO){
        val verifier=random(48)
        val challenge=Base64.getUrlEncoder().withoutPadding().encodeToString(MessageDigest.getInstance("SHA-256").digest(verifier.toByteArray(Charsets.US_ASCII)))
        val path="/ranking-auth/callback/"+random(24)
        val redirect="http://127.0.0.1:43821"+path
        val result=AtomicReference<String?>(null)
        val server=HttpServer.create(InetSocketAddress("127.0.0.1",43821),0)
        try{
            server.createContext(path){exchange->
                try{
                    val valid=exchange.requestMethod=="GET"&&exchange.requestURI.path==path
                    val code=if(valid)exchange.requestURI.rawQuery.orEmpty().split('&').firstOrNull{it.startsWith("code=")}?.substringAfter('=')?.let{URLDecoder.decode(it,Charsets.UTF_8)}?.takeIf{it.isNotBlank()&&it.length<=512}else null
                    val success=code!=null&&result.compareAndSet(null,code)
                    val message=if(success)tr("Autorização recebida. Volte ao NickBar.") else tr("Retorno inválido.")
                    val bytes=message.toByteArray(Charsets.UTF_8)
                    exchange.responseHeaders.set("Content-Type","text/plain; charset=UTF-8");exchange.responseHeaders.set("Cache-Control","no-store")
                    exchange.sendResponseHeaders(if(success)200 else 400,bytes.size.toLong());exchange.responseBody.use{it.write(bytes)}
                }finally{exchange.close()}
            }
            server.start()
            Desktop.getDesktop().browse(URI(auth+"/auth/v1/authorize?provider=discord&redirect_to="+encode(redirect)+"&code_challenge="+encode(challenge)+"&code_challenge_method=s256"))
            val code=withTimeoutOrNull(300_000){while(result.get()==null)delay(200);result.get()}?:error("Timeout")
            request(auth+"/auth/v1/token?grant_type=pkce","POST",JSONObject().put("auth_code",code).put("code_verifier",verifier),apiKey=key)
        }finally{server.stop(0)}
    }
    private class HttpFailure(val code:Int):Exception()
    private suspend fun request(url:String,method:String,body:JSONObject?=null,token:String?=null,apiKey:String?=null):JSONObject=withContext(Dispatchers.IO){
        val uri=URI(url)
        require(uri.scheme=="https"&&uri.host!=null&&uri.userInfo==null)
        val c=uri.toURL().openConnection() as HttpsURLConnection
        try{
            c.instanceFollowRedirects=false;c.connectTimeout=8000;c.readTimeout=10000;c.requestMethod=method;c.setRequestProperty("Accept","application/json")
            token?.let{c.setRequestProperty("Authorization","Bearer $it")};apiKey?.let{c.setRequestProperty("apikey",it)}
            if(body!=null){val bytes=body.toString().toByteArray(Charsets.UTF_8);c.doOutput=true;c.setRequestProperty("Content-Type","application/json");c.setFixedLengthStreamingMode(bytes.size);c.outputStream.use{it.write(bytes)}}
            if(c.responseCode !in 200..299)throw HttpFailure(c.responseCode)
            val bytes=c.inputStream.use{it.readNBytes(65537)};require(bytes.size<=65536)
            if(bytes.isEmpty())JSONObject() else JSONObject(bytes.toString(Charsets.UTF_8))
        }finally{c.disconnect()}
    }
}
@Composable internal fun RankingAccountControls(account:DesktopRankingAccount){
    Column(verticalArrangement=Arrangement.spacedBy(6.dp)){
        if(account.signedIn){
            Text(account.name)
            SettingToggle(tr("Participar do ranking online"),tr("Envia título, artista e álbum das escutas qualificadas após ativar."),account.enabled){account.participate(it)}
            OutlinedButton(onClick=account::logout){Text(tr("Sair da conta"))}
        }else if(account.busy)OutlinedButton(onClick=account::cancel){Text(tr("Cancelar login"))}
        else OutlinedButton(onClick=account::login,enabled=account.configured){Text(tr("Entrar com Discord"))}
        if(!account.configured)Text(tr("Login não configurado nesta compilação."),fontSize=12.sp)
        if(account.status.isNotBlank())Text(trMessage(account.status),fontSize=12.sp)
    }
}
@Composable internal fun RankingPanel(tracks:List<LocalTrack>,data:DesktopData,account:DesktopRankingAccount,onPlay:(LocalTrack)->Unit,modifier:Modifier=Modifier,onAccount:()->Unit){
    var online by remember{mutableStateOf(false)}
    Column(modifier,verticalArrangement=Arrangement.spacedBy(10.dp)){
        Row(horizontalArrangement=Arrangement.spacedBy(8.dp)){
            if(!online)Button(onClick={online=false}){Text(tr("Local"))}else OutlinedButton(onClick={online=false}){Text(tr("Local"))}
            if(online)Button(onClick={online=true}){Text(tr("Online"))}else OutlinedButton(onClick={online=true}){Text(tr("Online"))}
        }
        if(online){
            OutlinedButton(onClick=onAccount){Text(if(account.signedIn) tr("Conta · {0}", (account.name)) else tr("Entrar com Discord"))}
            if(account.signedIn)Text(if(account.enabled)tr("Participação online ativada") else tr("Participação online desativada"),fontSize=12.sp)
            OnlinePanel("Ranking",Modifier.weight(1f).fillMaxWidth())
        }else{
            val rows=remember(tracks,data.counts){tracks.filter{(data.counts[it.path.toString()]?:0)>0}.sortedWith(compareByDescending<LocalTrack>{data.counts[it.path.toString()]?:0}.thenBy{it.title.lowercase()})}
            Text(tr("Suas músicas mais ouvidas · neste PC"),fontSize=14.sp)
            Text(tr("A escuta conta após 30 segundos ou metade da faixa, se for mais curta. Nenhum dado local é enviado automaticamente."),fontSize=12.sp,color=MaterialTheme.colorScheme.onSurfaceVariant)
            if(rows.isEmpty())Text(tr("Nenhuma escuta contabilizada ainda."))
            val scroll=androidx.compose.foundation.lazy.rememberLazyListState()
            LazyColumn(Modifier.weight(1f).smoothWheel(scroll),state=scroll,verticalArrangement=Arrangement.spacedBy(6.dp)){
                items(rows,key={it.path.toString()}){track->Card(Modifier.fillMaxWidth(),colors=CardDefaults.cardColors(containerColor=MaterialTheme.colorScheme.surface.copy(alpha=.65f))){
                    Row(Modifier.fillMaxWidth().padding(10.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)){
                        Cover(track.path,40)
                        Column(Modifier.weight(1f)){Text(track.title);Text(displayUnknownMetadata(track.artist),fontSize=12.sp)}
                        Text(tr("{0} escutas", (data.counts[track.path.toString()])),fontSize=12.sp)
                        OutlinedButton(onClick={onPlay(track)}){Text(tr("Tocar"))}
                    }
                }}
            }
        }
    }
}
