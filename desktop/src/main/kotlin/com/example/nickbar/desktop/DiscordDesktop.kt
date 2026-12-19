package com.example.nickbar.desktop

import com.sun.jna.Native
import com.sun.jna.Pointer
import com.sun.jna.WString
import com.sun.jna.ptr.IntByReference
import com.sun.jna.win32.StdCallLibrary
import org.json.JSONObject
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.UUID
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.Future
import kotlin.math.abs

// Public application ID shared with the Android client; no Discord credentials.
private const val APP_ID = "1575477229939458138"
private const val MAX_PAYLOAD = 65_536
private const val OFFICIAL_SITE = "https://nickbar-dev.github.io/"
private const val DEFAULT_ARTWORK = "https://nickbar-dev.github.io/images/nickbar-player.png"

/** Native Windows pipe calls. Peek before reading to keep the IPC worker responsive. */
internal interface DiscordWinPipe : StdCallLibrary {
    fun CreateFileW(name:WString,access:Int,share:Int,security:Pointer?,creation:Int,flags:Int,template:Pointer?):Pointer?
    fun PeekNamedPipe(handle:Pointer,buffer:Pointer?,size:Int,read:IntByReference?,available:IntByReference?,left:IntByReference?):Boolean
    fun ReadFile(handle:Pointer,buffer:ByteArray,size:Int,read:IntByReference,overlapped:Pointer?):Boolean
    fun WriteFile(handle:Pointer,buffer:ByteArray,size:Int,written:IntByReference,overlapped:Pointer?):Boolean
    fun CloseHandle(handle:Pointer):Boolean
}

internal object DiscordFrames {
    fun encode(op:Int,body:ByteArray):ByteArray {
        require(body.size<=MAX_PAYLOAD)
        return ByteBuffer.allocate(8+body.size).order(ByteOrder.LITTLE_ENDIAN)
            .putInt(op).putInt(body.size).put(body).array()
    }
    class Decoder {
        private var buffer=ByteArray(0)
        fun append(bytes:ByteArray,consume:(Int,ByteArray)->Unit){
            buffer+=bytes
            var offset=0
            while(buffer.size-offset>=8){
                val h=ByteBuffer.wrap(buffer,offset,8).order(ByteOrder.LITTLE_ENDIAN)
                val op=h.int;val size=h.int
                if(size !in 0..MAX_PAYLOAD)throw IOException("Quadro IPC inválido")
                if(buffer.size-offset<8+size)break
                val body=buffer.copyOfRange(offset+8,offset+8+size)
                offset+=8+size
                consume(op,body)
            }
            if(offset>0)buffer=buffer.copyOfRange(offset,buffer.size)
            if(buffer.size>MAX_PAYLOAD+8)throw IOException("Buffer IPC excedido")
        }
    }
}

/** Windows local IPC only; all native calls and protocol state stay on one worker. */
internal class DiscordDesktop : AutoCloseable {
    private data class Desired(val enabled:Boolean=false,val track:LocalTrack?=null,val position:Long=0,val playing:Boolean=false,val measuredAt:Long=0,val onlineCover:Boolean=true,val rate:Float=1f)
    private data class ActivityKey(val path:String?,val start:Long=0,val duration:Long=0,val metadata:String="",val artwork:String?=null)
    private data class Pending(val nonce:String,val key:ActivityKey,val sentAt:Long)
    private val executor=Executors.newSingleThreadScheduledExecutor { r->Thread(r,"nickbar-presence").apply{isDaemon=true} }
    private val windows=System.getProperty("os.name").startsWith("Windows",true)
    private val api:DiscordWinPipe by lazy { Native.load("kernel32",DiscordWinPipe::class.java) }
    @Volatile private var desired=Desired()
    @Volatile private var closing=false
    @Volatile var status="Desativado";private set
    private var handle:Pointer?=null
    private var decoder=DiscordFrames.Decoder()
    private var ready=false
    private var openedAt=0L
    private var retryAt=0L
    private var pending:Pending?=null
    private var confirmed:ActivityKey?=null
    private val coverExecutor=Executors.newSingleThreadExecutor { r->Thread(r,"nickbar-discord-cover").apply{isDaemon=true} }
    private data class CachedCover(val cover:DiscordCover?,val expiresAt:Long)
    private val coverCache=LinkedHashMap<DiscordCoverKey,CachedCover>(96,.75f,true)
    private var coverJob:Future<*>?=null
    private var coverKey:DiscordCoverKey?=null
    private var coverGeneration=0L
    private var cover:DiscordCover?=null
    private val rejectedImages=LinkedHashSet<String>()
    private var rejectedKey:ActivityKey?=null
    private var lastSendAt=0L

    init { executor.scheduleWithFixedDelay({tickSafely()},0,200,TimeUnit.MILLISECONDS) }

    private fun report(message:String){
        if(status!=message){status=message;System.err.println("NickBar / Discord: "+message)}
    }

    private fun closePipe(){
        val h=handle;handle=null
        if(h!=null)runCatching{api.CloseHandle(h)}
        ready=false;pending=null;confirmed=null;rejectedKey=null;rejectedImages.clear()
        decoder=DiscordFrames.Decoder()
    }

    private fun send(op:Int,bytes:ByteArray){
        val h=handle?:throw IOException("IPC fechado")
        val packet=DiscordFrames.encode(op,bytes)
        val written=IntByReference()
        if(!api.WriteFile(h,packet,packet.size,written,null)||written.value!=packet.size)
            throw IOException("WriteFile: "+Native.getLastError())
    }

    private fun sendJson(op:Int,json:JSONObject)=send(op,json.toString().toByteArray(Charsets.UTF_8))

    private fun connect(now:Long){
        if(!windows){report("Rich Presence disponível no Windows");return}
        if(now<retryAt)return
        retryAt=now+4000
        for(i in 0..9){
            val h=api.CreateFileW(WString("\\\\?\\pipe\\discord-ipc-$i"),0xC0000000.toInt(),0,null,3,0,null)
            if(h==null||Pointer.nativeValue(h)==-1L||Pointer.nativeValue(h)==0L)continue
            handle=h;openedAt=now;rejectedImages.clear()
            report("Conectando ao Discord…")
            sendJson(0,JSONObject().put("v",1).put("client_id",APP_ID))
            return
        }
        report("Discord local não encontrado. Abra o aplicativo do Discord.")
    }

    private fun readAvailable(){
        val h=handle?:return
        repeat(8){
            val available=IntByReference()
            if(!api.PeekNamedPipe(h,null,0,null,available,null))throw IOException("IPC desconectado")
            if(available.value<=0)return
            val bytes=ByteArray(minOf(8192,available.value))
            val read=IntByReference()
            if(!api.ReadFile(h,bytes,bytes.size,read,null)||read.value<=0)throw IOException("IPC desconectado")
            decoder.append(bytes.copyOf(read.value),::onFrame)
        }
    }

    private fun onFrame(op:Int,body:ByteArray){
        when(op){
            2 -> {
                val reason=runCatching{JSONObject(String(body,Charsets.UTF_8)).optString("message")}.getOrDefault("")
                report("Discord encerrou a conexão"+if(reason.isNotBlank())": "+reason.take(120) else "")
                throw IOException("Discord encerrou a conexão"+if(reason.isNotBlank())": "+reason.take(100) else "")
            }
            3 -> send(4,body)
            1 -> {
                val json=JSONObject(String(body,Charsets.UTF_8))
                when(json.optString("evt")){
                    "READY" -> {ready=true;report("Conectado ao Discord")}
                    "ERROR" -> {
                        val request=pending
                        if(request!=null && json.optString("nonce")==request.nonce){
                            pending=null
                            val data=json.optJSONObject("data")
                            val reason=data?.optString("message").orEmpty().take(120)
                            if(request.key.artwork!=null&&request.key.path!=null){
                                rejectedImages.add(request.key.artwork)
                                if(rejectedImages.size>96)rejectedImages.remove(rejectedImages.first())
                                confirmed=null
                                report("Discord recusou a imagem; usando fallback")
                            }else{
                                rejectedKey=request.key
                                report("Discord recusou a atividade"+if(reason.isNotBlank())": "+reason else "")
                            }
                        }else report("Discord informou um erro de RPC")
                    }
                    else -> if(json.optString("cmd")=="SET_ACTIVITY"){
                        val request=pending
                        if(request!=null && json.optString("nonce")==request.nonce){
                            pending=null;confirmed=request.key;rejectedKey=null
                            report(when(request.key.artwork){
                                null->if(request.key.path==null)"Conectado · aguardando reprodução" else "Atividade confirmada · sem imagem"
                                DEFAULT_ARTWORK->if(coverJob?.isDone==false)"Atividade confirmada · buscando capa online…" else "Atividade confirmada · logo do NickBar"
                                else->"Atividade confirmada · capa online"
                            })
                        }
                    }
                }
            }
        }
    }

    private fun lookupKey(d:Desired):DiscordCoverKey? {
        if(!d.enabled||!d.onlineCover||!d.playing)return null
        val track=d.track?:return null
        val title=track.title.trim().takeIf{it.isNotBlank()&&it.length<=160}?:return null
        val artist=track.artist.trim().takeIf{it.isNotBlank()&&it.length<=160&&!it.startsWith("Artista desconhecido",true)}?:return null
        val album=track.album.trim().takeIf{it.isNotBlank()&&it.length<=160&&!it.startsWith("Álbum desconhecido",true)}
        return DiscordCoverKey(title,artist,album)
    }

    // Only accessed by the IPC worker; catalog requests run separately so timestamps
    // and connection handling never wait for network I/O.
    private fun updateCover(next:DiscordCoverKey?){
        if(next==coverKey)return
        val generation=++coverGeneration
        coverJob?.cancel(true);coverJob=null;coverKey=next;cover=null
        if(next==null)return
        val cached=coverCache[next]
        if(cached!=null&&cached.expiresAt>System.currentTimeMillis()){
            cover=cached.cover;return
        }
        coverJob=coverExecutor.submit {
            val result=try{DiscordCoverLookup.find(next)}catch(_:InterruptedException){return@submit}
                catch(_:Exception){null}
            if(Thread.currentThread().isInterrupted||closing)return@submit
            runCatching{executor.execute{
                if(closing||generation!=coverGeneration)return@execute
                if(lookupKey(desired)!=next){updateCover(null);return@execute}
                val ttl=if(result==null)TimeUnit.MINUTES.toMillis(5)else TimeUnit.HOURS.toMillis(12)
                coverCache[next]=CachedCover(result,System.currentTimeMillis()+ttl)
                if(coverCache.size>96)coverCache.remove(coverCache.keys.first())
                cover=result
                if(result==null&&confirmed?.artwork==DEFAULT_ARTWORK&&pending==null)report("Atividade confirmada · capa online não encontrada")
            }}
        }
    }

    private fun key(d:Desired,now:Long):ActivityKey{
        val track=d.track
        if(!d.enabled||!d.playing||track==null)return ActivityKey(null)
        val elapsed=(now-d.measuredAt).coerceIn(0,2500)
        val rate=d.rate.coerceIn(.5f,2f).toDouble()
        val position=((d.position/rate)+elapsed).toLong().coerceAtLeast(0)
        val image=cover?.image?.takeIf{lookupKey(d)==coverKey&&it !in rejectedImages}
            ?:DEFAULT_ARTWORK.takeUnless{it in rejectedImages}
        return ActivityKey(track.path.toString(),(now-position)/1000,(track.durationMs.coerceAtLeast(0)/rate).toLong(),
            listOf(track.title,track.artist,track.album,track.audioInfo(" | "),d.rate.toString()).joinToString("|"),image)
    }

    private fun equivalent(a:ActivityKey?,b:ActivityKey):Boolean =
        a!=null&&a.path==b.path&&a.duration==b.duration&&a.metadata==b.metadata&&a.artwork==b.artwork&&(a.path==null||abs(a.start-b.start)<=2)

    private fun setActivity(d:Desired,key:ActivityKey,now:Long){
        val activity=if(key.path==null)JSONObject.NULL else {
            val track=requireNotNull(d.track)
            JSONObject().put("type",2)
                .put("details",track.title.ifBlank{tr("Faixa desconhecida")}.take(128))
                .put("state",listOf(track.artist,track.album.takeUnless{it.startsWith("Álbum desconhecido")}.orEmpty(),if(key.artwork!=null)"" else track.audioInfo(" | ")).filter{it.isNotBlank()}.joinToString(" | ").take(128))
                .apply{
                    key.artwork?.let{image->
                        put("assets",JSONObject().put("large_image",image)
                            .put("large_text",track.audioInfo(" | ").take(128))
                            .put("large_url",OFFICIAL_SITE))

                    }
                    put("timestamps",JSONObject().put("start",key.start).apply{
                        if(key.duration>0)put("end",key.start+(key.duration+999)/1000)
                    })
                }
        }
        val nonce=UUID.randomUUID().toString()
        sendJson(1,JSONObject().put("cmd","SET_ACTIVITY").put("nonce",nonce)
            .put("args",JSONObject().put("pid",ProcessHandle.current().pid()).put("activity",activity)))
        pending=Pending(nonce,key,now);lastSendAt=now
        report(if(key.path==null)"Limpando atividade…" else "Enviando atividade ao Discord…")
    }

    private fun tickSafely(){
        if(closing)return
        try{tick()}catch(e:Exception){closePipe();retryAt=System.currentTimeMillis()+4000;report("Conexão IPC interrompida: "+(e.message?:"erro de conexão").take(120))}
        catch(e:LinkageError){closePipe();retryAt=System.currentTimeMillis()+10000;report("Biblioteca nativa IPC indisponível: "+e.javaClass.simpleName)}
    }

    private fun tick(){
        val now=System.currentTimeMillis()
        val d=desired
        if(!d.enabled||!d.playing||!d.onlineCover||lookupKey(d)!=coverKey)updateCover(null)
        if(!d.enabled&&handle==null){report("Desativado");return}
        if(handle==null){if(d.enabled)connect(now);return}
        readAvailable()
        if(!ready){
            if(!d.enabled){closePipe();report("Desativado")}
            else if(now-openedAt>6000)throw IOException("Discord não confirmou o handshake")
            return
        }
        updateCover(lookupKey(d))
        val target=key(d,now)
        if(!equivalent(rejectedKey,target))rejectedKey=null
        if(pending!=null){
            if(now-pending!!.sentAt>6000)throw IOException("Discord não confirmou a atividade")
            return
        }
        if(!d.enabled&&confirmed?.path==null){closePipe();report("Desativado");return}
        if(equivalent(confirmed,target)||equivalent(rejectedKey,target))return
        // Coalesce updates and avoid sending a new timestamp on every playback poll.
        if(now-lastSendAt<1000)return
        setActivity(d,target,now)
    }

    fun update(enabled:Boolean,track:LocalTrack?,position:Long,playing:Boolean,onlineCover:Boolean=true,rate:Float=1f){
        if(!closing)desired=Desired(enabled,track,position,playing,System.currentTimeMillis(),onlineCover,rate)
    }

    override fun close(){
        if(closing)return
        closing=true
        coverExecutor.shutdownNow()
        executor.execute{
            try{if(ready&&handle!=null)setActivity(Desired(),ActivityKey(null),System.currentTimeMillis())}
            catch(_:Exception){}finally{closePipe();report("Desativado")}
        }
        executor.shutdown()
    }
}
