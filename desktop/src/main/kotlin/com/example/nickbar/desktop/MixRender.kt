package com.example.nickbar.desktop

import com.example.nickbar.*
import java.nio.file.Path
import java.nio.file.Files
import java.util.Locale
import kotlin.math.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.ensureActive

private const val RATE = 44100
internal fun ffSeconds(ms: Long) = String.format(Locale.ROOT, "%.3f", ms / 1000.0)
private fun ffRate(rate: Float) = String.format(Locale.ROOT, "%.5f", rate)
internal fun decodePcm(engine: AudioEngine, path: Path, start: Long, length: Long, rate: Float = 1f, preserve: Boolean = true): ByteArray {
    require(length in 1..65_000)
    val cmd = mutableListOf(engine.decoder(), "-nostdin", "-v", "error", "-protocol_whitelist", "file,pipe", "-ss", ffSeconds(start), "-i", path.toAbsolutePath().toString(), "-map", "0:a:0", "-vn", "-sn", "-dn")
    if (rate != 1f) cmd += listOf("-af", if (preserve) "atempo=${ffRate(rate)}" else "aresample=44100,asetrate=${(RATE*rate).roundToInt()},aresample=44100")
    cmd += listOf("-t", ffSeconds(length), "-ac", "2", "-ar", RATE.toString(), "-f", "s16le", "pipe:1")
    val process = ProcessBuilder(cmd).redirectError(ProcessBuilder.Redirect.INHERIT).start()
    try {
        val cap = ((length * RATE / 1000 + 2048) * 4).toInt()
        val result = process.inputStream.use { it.readNBytes(cap) }
        require(result.size < cap && process.waitFor() == 0 && result.size >= 4) { tr("Não foi possível decodificar o trecho") }
        return result
    } finally { process.destroyForcibly() }
}
private fun sample(bytes: ByteArray, frame: Int, channel: Int): Float {
    val i = frame * 4 + channel * 2
    if (i < 0 || i + 1 >= bytes.size) return 0f
    return ((bytes[i].toInt() and 255) or (bytes[i+1].toInt() shl 8)).toShort() / 32768f
}
internal data class Wave(val duration:Long,val peak:FloatArray,val bass:FloatArray,val mid:FloatArray,val treble:FloatArray,val grid:MixBeatGrid?) {
    fun index(ms:Double):Int=(ms/duration*peak.size).toInt().coerceIn(0,peak.lastIndex)
}
private data class WaveKey(val path:Path,val size:Long,val modified:Long,val duration:Long)
private val waveCache=object:LinkedHashMap<WaveKey,Wave>(8,.75f,true){
    override fun removeEldestEntry(eldest:MutableMap.MutableEntry<WaveKey,Wave>?)=size>6
}
internal suspend fun analyze(engine:AudioEngine,track:LocalTrack):Wave=withContext(Dispatchers.IO){
    require(track.durationMs>0)
    val key=WaveKey(track.path,Files.size(track.path),Files.getLastModifiedTime(track.path).toMillis(),track.durationMs)
    synchronized(waveCache){waveCache[key]}?.let{return@withContext it}
    val rate=22050
    val bins=(track.durationMs/10+1).coerceIn(4096,120000).toInt()
    val peak=FloatArray(bins);val bass=FloatArray(bins);val mid=FloatArray(bins);val treble=FloatArray(bins)
    // Android estimates BPM from the first six minutes. The waveform still covers the full file.
    val pulse=FloatArray((track.durationMs/10+1).coerceIn(1,36000).toInt())
    val cmd=listOf(engine.decoder(),"-nostdin","-v","error","-protocol_whitelist","file,pipe","-i",track.path.toAbsolutePath().toString(),"-map","0:a:0","-vn","-sn","-dn","-ac","1","-ar",rate.toString(),"-f","s16le","pipe:1")
    val process=ProcessBuilder(cmd).redirectError(ProcessBuilder.Redirect.INHERIT).start()
    try {
        var frame=0L;var lo=0f;var upper=0f
        val lowC=(1-exp(-2*PI*180/rate)).toFloat();val highC=(1-exp(-2*PI*2500/rate)).toFloat()
        process.inputStream.buffered().use{input->
            val buf=ByteArray(16384)
            while(true){
                kotlinx.coroutines.currentCoroutineContext().ensureActive()
                val n=input.readNBytes(buf,0,buf.size);if(n<2)break
                for(i in 0 until n-1 step 2){
                    val v=((buf[i].toInt() and 255) or (buf[i+1].toInt() shl 8)).toShort()/32768f
                    lo+=lowC*(v-lo);upper+=highC*(v-upper)
                    val m=upper-lo;val h=v-upper
                    val k=(frame*bins*1000.0/(rate*track.durationMs.toDouble())).toInt().coerceIn(0,bins-1)
                    peak[k]=maxOf(peak[k],abs(v));bass[k]=maxOf(bass[k],abs(lo));mid[k]=maxOf(mid[k],abs(m));treble[k]=maxOf(treble[k],abs(h))
                    val j=frame*100/rate
                    if(j<pulse.size)pulse[j.toInt()]=maxOf(pulse[j.toInt()],abs(lo)+abs(m)*.28f+abs(h)*.12f)
                    frame++
                }
            }
        }
        require(process.waitFor()==0&&frame>0){tr("Não foi possível analisar o áudio")}
        val max=maxOf(bass.maxOrNull()?:0f,mid.maxOrNull()?:0f,treble.maxOrNull()?:0f,.04f)
        for(i in bass.indices){bass[i]/=max;mid[i]/=max;treble[i]/=max}
        Wave(track.durationMs,peak,bass,mid,treble,estimateBeatGrid(pulse)).also{synchronized(waveCache){waveCache[key]=it}}
    }finally{process.destroyForcibly()}
}

private class ToneState {
    private val low=FloatArray(2);private val high=FloatArray(2);private val hp=FloatArray(2);private val lp=FloatArray(2)
    private val echo=FloatArray(RATE*2);private var at=0
    private fun coef(hz: Float)= (1-exp(-2*PI*hz.coerceIn(10f,20000f)/RATE)).toFloat()
    fun apply(x: Float, ch: Int, t: MixTone, frame: Int): Float {
        low[ch]+=coef(180f)*(x-low[ch]); high[ch]+=coef(3000f)*(x-high[ch])
        var y=low[ch]*t.low+(high[ch]-low[ch])*t.mid+(x-high[ch])*t.high
        if(t.hp>20){hp[ch]+=coef(t.hp)*(y-hp[ch]);y-=hp[ch]}
        if(t.lp<19500){lp[ch]+=coef(t.lp)*(y-lp[ch]);y=lp[ch]}
        if(t.echoWet>0){val d=(t.echoDelayMs*RATE/1000*2).toInt().coerceIn(2,echo.size-2);val v=echo[(at-d+echo.size)%echo.size];echo[at]=y+v*.32f;y=y*(1-t.echoWet)+v*t.echoWet}
        else echo[at]=y
        at=(at+1)%echo.size
        if(t.pulseDepth>0){val period=(t.pulsePeriodMs*RATE/1000).coerceAtLeast(1);val phase=(frame%period).toFloat()/period;y*=1-t.pulseDepth*(1-abs(phase*2-1))}
        return y
    }
}
internal suspend fun renderMix(engine: AudioEngine, first: LocalTrack, second: LocalTrack, plan: MixPlan): AudioEngine.Transition = withContext(Dispatchers.IO) {
    val b = plan.bounds(first.durationMs, second.durationMs, 1f) ?: error(tr("Selecione faixas com duração conhecida."))
    require(b.optionsFit && b.playbackLengthMs in 100..45_000) { tr("A duração não comporta essa configuração.") }
    val length=b.playbackLengthMs
    val out=decodePcm(engine, first.path, b.start, length, b.outRate,b.preservePitch)
    val incoming=decodePcm(engine, second.path, b.cue, length, b.inRate,b.preservePitch)
    val frames=(length*RATE/1000).toInt()
    val loopFrames=(b.loopMs / b.inRate * RATE / 1000).toInt()
    val bytes=ByteArray(frames*4);val aTone=ToneState();val bTone=ToneState()
    var a=b.tone(0f,false);var c=b.tone(0f,true);var ga=b.gain(0f,false);var gb=b.gain(0f,true)
    for(i in 0 until frames){
        if(i%4096==0)kotlinx.coroutines.currentCoroutineContext().ensureActive()
        if(i%128==0){val t=i.toFloat()/frames;a=b.tone(t,false);c=b.tone(t,true);ga=b.gain(t,false);gb=b.gain(t,true)}
        val j=if(loopFrames>0 && i>=loopFrames) i-loopFrames else i
        for(ch in 0..1){
            val x=aTone.apply(sample(out,i,ch),ch,a,i)*ga+bTone.apply(sample(incoming,j,ch),ch,c,i)*gb
            val v=(x.coerceIn(-1f,1f)*32767).roundToInt();val k=i*4+ch*2
            bytes[k]=v.toByte();bytes[k+1]=(v shr 8).toByte()
        }
    }
    AudioEngine.Transition(first.path,second.path,b.start,b.incomingPosition(b.end),bytes)
}
internal fun writeWave(bytes: ByteArray, dest: Path) {
    val f=javax.sound.sampled.AudioFormat(44100f,16,2,true,false)
    javax.sound.sampled.AudioInputStream(bytes.inputStream(),f,(bytes.size/4).toLong()).use {
        javax.sound.sampled.AudioSystem.write(it,javax.sound.sampled.AudioFileFormat.Type.WAVE,dest.toFile())
    }
}
