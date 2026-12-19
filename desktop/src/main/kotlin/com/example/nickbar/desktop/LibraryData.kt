package com.example.nickbar.desktop

import org.jaudiotagger.audio.AudioFileIO
import org.jaudiotagger.tag.FieldKey
import java.nio.file.Path
import java.util.logging.Level
import java.util.logging.Logger

internal data class LocalTrack(
    val path: Path, val title: String, val artist: String, val album: String,
    val durationMs: Long, val format: String, val genre: String = "Gênero desconhecido", val sampleRate:Int=0, val bitrateKbps:Long=0, val channels:String=""
)

internal fun readTrack(path: Path): LocalTrack {
    val filename = path.fileName.toString()
    val fallback = LocalTrack(path, filename.substringBeforeLast('.'), "Artista desconhecido",
        "Álbum desconhecido", 0, filename.substringAfterLast('.', "").uppercase())
    return runCatching {
        val audio = AudioFileIO.read(path.toFile())
        val tag = audio.tag
        fun field(key: FieldKey, default: String): String =
            runCatching { tag?.getFirst(key)?.trim().orEmpty() }.getOrDefault("").ifBlank { default }
        fallback.copy(title = field(FieldKey.TITLE, fallback.title), artist = field(FieldKey.ARTIST, fallback.artist),
            album = field(FieldKey.ALBUM, fallback.album), genre = field(FieldKey.GENRE, fallback.genre), durationMs = audio.audioHeader.trackLength.coerceAtLeast(0).toLong() * 1000, sampleRate=runCatching{audio.audioHeader.sampleRateAsNumber}.getOrDefault(0), bitrateKbps=runCatching{audio.audioHeader.bitRateAsNumber.toLong()}.getOrDefault(0L), channels=runCatching{audio.audioHeader.channels.orEmpty()}.getOrDefault(""))
    }.getOrDefault(fallback)
}

internal fun quietTagLogging() {
    Logger.getLogger("org.jaudiotagger").level = Level.WARNING
    org.jaudiotagger.tag.TagOptionSingleton.getInstance().setAndroid(false)
}

internal fun readCover(path: Path): ByteArray? = runCatching {
    AudioFileIO.read(path.toFile()).tag?.firstArtwork?.binaryData?.takeIf { it.size in 1..8_000_000 }
}.getOrNull()

internal fun formatSampleRate(hz:Int):String=java.lang.String.format(desktopLocale(),if(hz%1000==0)"%.0f kHz" else "%.1f kHz",hz/1000.0)

internal fun LocalTrack.audioInfo(separator:String=" · "):String=listOfNotNull(format.takeIf{it.isNotBlank()},sampleRate.takeIf{it>0}?.let{formatSampleRate(it)},bitrateKbps.takeIf{it>0}?.let{"$it kbps"},channels.takeIf{it.isNotBlank()}?.let{when(it.trim().lowercase()){ "1","mono"->tr("Mono");"2","stereo","joint stereo"->tr("Estéreo");else->it}}).joinToString(separator)
