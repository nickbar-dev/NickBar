package com.example.nickbar

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.provider.MediaStore
import java.io.BufferedInputStream
import java.io.IOException
import java.net.URL
import javax.net.ssl.HttpsURLConnection
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.json.JSONObject

internal const val NICKBAR_DOWNLOAD_FOLDER = "Music/NickBar/"

internal data class CatalogTrack(
    val id: String,
    val title: String,
    val artist: String,
    val source: String,
    val canStream: Boolean,
    val canDownload: Boolean,
    val artwork: Uri?,
    val album: String,
    val durationMs: Long,
)

internal data class CatalogPage(val tracks: List<CatalogTrack>, val nextOffset: Int?)

internal object AudiusCatalog {
    private const val API = "https://api.audius.co/v1/tracks"
    private const val MAX_DOWNLOAD_BYTES = 250L * 1024 * 1024
    private const val AUDIO_HEADER_BYTES = 27 + 255 + 8
    private val trackId = Regex("[A-Za-z0-9]{1,32}")

    suspend fun search(query: String, offset: Int = 0): CatalogPage = withContext(Dispatchers.IO) {
        val pageSize = 30
        val url = Uri.parse("$API/search").buildUpon()
            .appendQueryParameter("query", query)
            .appendQueryParameter("limit", pageSize.toString())
            .appendQueryParameter("offset", offset.toString())
            .appendQueryParameter("app_name", "NickBar")
            .build()
        val results = json(url).getJSONArray("data")
        val tracks = (0 until results.length()).mapNotNull { index ->
            val item = results.optJSONObject(index) ?: return@mapNotNull null
            val id = item.text("id")
            val title = item.text("title")
            val artist = item.optJSONObject("user")?.text("name").orEmpty()
            if (!trackId.matches(id) || title.isBlank() || artist.isBlank() ||
                item.optBoolean("is_unlisted") || !item.optBoolean("is_available", true)
            ) return@mapNotNull null
            val permalink = item.text("permalink").takeIf { it.startsWith("/") && !it.startsWith("//") }
            CatalogTrack(
                id, title, artist, "https://audius.co" + permalink.orEmpty(),
                canStream = item.allowsPublicStream(),
                canDownload = item.publicDownload() != null,
                artwork = item.optJSONObject("artwork")?.let { art ->
                    sequenceOf("480x480", "150x150", "1000x1000")
                        .mapNotNull { size -> httpsUrl(art.text(size).ifBlank { art.text("_$size") }) }
                        .firstOrNull()
                }?.let { Uri.parse(it.toString()) },
                album = item.text("album_name"),
                durationMs = item.optLong("duration").coerceIn(0, 86_400) * 1000L,
            )
        }.distinctBy(CatalogTrack::id)
        CatalogPage(tracks, (offset + results.length()).takeIf { results.length() == pageSize })
    }

    suspend fun streamUrl(id: String): Uri = withContext(Dispatchers.IO) {
        val data = track(id)
        if (!data.allowsPublicStream()) throw IOException("Audius stream unavailable")
        val url = httpsUrl(data.optJSONObject("stream")?.text("url"))
        Uri.parse(url?.toString() ?: "$API/$id/stream?app_name=NickBar")
    }

    fun artworkBytes(uri: Uri): ByteArray? {
        val url = httpsUrl(uri.toString()) ?: return null
        val connection = open(url)
        return try {
            val type = connection.contentType.orEmpty()
            val image = type.startsWith("image/", ignoreCase = true) ||
                type.substringBefore(';').equals("application/octet-stream", ignoreCase = true)
            if (image) connection.inputStream.use { it.readLimited(3_000_000) } else null
        } finally {
            connection.disconnect()
        }
    }

    suspend fun download(
        context: Context,
        item: CatalogTrack,
        onProgress: suspend (Int?) -> Unit,
    ) = withContext(Dispatchers.IO) {
        val data = track(item.id)
        val url = data.publicDownload() ?: throw IOException("Audius download unavailable")
        val originalExtension = data.text("orig_filename").substringAfterLast('.', "").lowercase()
        val connection = open(url)
        val resolver = context.contentResolver
        var pending: Uri? = null
        try {
            val size = connection.contentLengthLong
            val encoding = connection.contentEncoding
            if (size == 0L || size > MAX_DOWNLOAD_BYTES || encoding?.equals("identity", true) == false) {
                throw IOException("Invalid Audius download")
            }
            connection.inputStream.buffered().use { input ->
                val format = detectAudio(input, originalExtension) ?: throw IOException("Unsupported audio format")
                val name = "${item.artist} - ${item.title}"
                    .replace(Regex("[\\p{Cntrl}/\\\\:*?\"<>|]"), "_")
                    .trim().take(48).trimEnd { it == '.' || it == ' ' || it.isHighSurrogate() }
                val values = ContentValues().apply {
                    put(MediaStore.MediaColumns.DISPLAY_NAME, "$name [${item.id}].${format.second}")
                    put(MediaStore.MediaColumns.MIME_TYPE, format.first)
                    put(MediaStore.MediaColumns.RELATIVE_PATH, NICKBAR_DOWNLOAD_FOLDER)
                    put(MediaStore.MediaColumns.TITLE, item.title)
                    put(MediaStore.Audio.AudioColumns.ARTIST, item.artist)
                    put(MediaStore.Audio.AudioColumns.IS_MUSIC, 1)
                    put(MediaStore.MediaColumns.IS_PENDING, 1)
                }
                val collection = MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
                val destination = resolver.insert(collection, values) ?: throw IOException("Cannot create audio")
                pending = destination
                val output = resolver.openOutputStream(destination) ?: throw IOException("Cannot write audio")
                output.use {
                    val buffer = ByteArray(64 * 1024)
                    var total = 0L
                    var lastProgress: Int? = null
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val count = input.read(buffer)
                        if (count == -1) break
                        total += count
                        if (total > MAX_DOWNLOAD_BYTES) throw IOException("Audius download too large")
                        it.write(buffer, 0, count)
                        val progress = if (size > 0) (total * 100 / size).toInt().coerceAtMost(99) else null
                        if (progress != lastProgress) {
                            lastProgress = progress
                            onProgress(progress)
                        }
                    }
                    if (total == 0L || (size > 0 && total != size)) throw IOException("Incomplete audio")
                }
                currentCoroutineContext().ensureActive()
                val published = ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }
                if (resolver.update(destination, published, null, null) != 1) throw IOException("Cannot publish audio")
                pending = null
            }
        } finally {
            connection.disconnect()
            pending?.let { uri -> runCatching { resolver.delete(uri, null, null) } }
        }
    }

    private fun track(id: String): JSONObject {
        require(trackId.matches(id))
        return json(Uri.parse("$API/$id?app_name=NickBar")).getJSONObject("data")
            .also { if (it.text("id") != id) throw IOException("Unexpected Audius track") }
    }

    private fun JSONObject.allowsPublicStream(): Boolean =
        optBoolean("is_streamable") && optBoolean("is_available", true) &&
            !optBoolean("is_unlisted") && !optBoolean("is_stream_gated") &&
            isNull("stream_conditions") && optJSONObject("access")?.optBoolean("stream", true) != false

    private fun JSONObject.publicDownload(): URL? =
        if (optBoolean("is_downloadable") && optJSONObject("access")?.optBoolean("download") == true &&
            has("is_download_gated") && !optBoolean("is_download_gated", true) && isNull("download_conditions")
        ) httpsUrl(optJSONObject("download")?.text("url")) else null

    private fun JSONObject.text(key: String): String = if (isNull(key)) "" else optString(key).trim()

    private fun json(uri: Uri): JSONObject {
        val connection = open(URL(uri.toString()))
        return try {
            connection.inputStream.use { JSONObject(it.readLimited(5_000_000).toString(Charsets.UTF_8)) }
        } finally {
            connection.disconnect()
        }
    }

    private fun httpsUrl(value: String?): URL? = value?.takeIf(String::isNotBlank)?.let {
        runCatching { URL(it) }.getOrNull()?.takeIf { url ->
            url.protocol == "https" && url.host.isNotBlank() && url.userInfo == null &&
                (url.port == -1 || url.port == 443)
        }
    }

    private fun open(url: URL): HttpsURLConnection {
        var next = url
        repeat(5) {
            val connection = (next.openConnection() as HttpsURLConnection).apply {
                instanceFollowRedirects = false
                connectTimeout = 8_000
                readTimeout = 15_000
                setRequestProperty("User-Agent", "NickBar/${BuildConfig.VERSION_NAME}")
                setRequestProperty("Accept-Encoding", "identity")
            }
            try {
                when (val status = connection.responseCode) {
                    200 -> return connection
                    301, 302, 303, 307, 308 -> {
                        val location = connection.getHeaderField("Location") ?: throw IOException("Missing redirect")
                        next = httpsUrl(URL(next, location).toString()) ?: throw IOException("Invalid redirect")
                    }
                    else -> throw IOException("Audius HTTP $status")
                }
            } catch (error: Exception) {
                connection.disconnect()
                throw error
            }
            connection.disconnect()
        }
        throw IOException("Too many redirects")
    }

    private fun detectAudio(input: BufferedInputStream, originalExtension: String): Pair<String, String>? {
        input.mark(AUDIO_HEADER_BYTES)
        val head = ByteArray(AUDIO_HEADER_BYTES)
        var size = 0
        while (size < head.size) {
            val count = input.read(head, size, head.size - size)
            if (count < 0) break
            size += count
        }
        input.reset()
        if (size < 12) return null
        fun matches(offset: Int, signature: String): Boolean =
            offset + signature.length <= size &&
                String(head, offset, signature.length, Charsets.US_ASCII) == signature

        val firstByte = head[0].toInt() and 0xff
        val secondByte = head[1].toInt() and 0xff
        val sampleRateIndex = (head[2].toInt() ushr 2) and 0x0f
        return when {
            matches(0, "fLaC") -> "audio/flac" to "flac"
            matches(0, "OggS") && size >= 27 -> {
                // The first Ogg page starts with a segment table, then a codec identification packet.
                val segments = head[26].toInt() and 0xff
                val packet = 27 + segments
                if (segments == 0 || packet >= size) return null
                when {
                    matches(packet, "OpusHead") -> "audio/ogg" to if (originalExtension == "oga") "oga" else "opus"
                    matches(packet, "\u0001vorbis") || matches(packet, "\u007fFLAC") ->
                        "audio/ogg" to if (originalExtension == "oga") "oga" else "ogg"
                    else -> null
                }
            }
            matches(0, "RIFF") && matches(8, "WAVE") -> "audio/wav" to "wav"
            matches(0, "FORM") && matches(8, "AIFC") -> "audio/aiff" to "aifc"
            matches(0, "FORM") && matches(8, "AIFF") -> "audio/aiff" to "aiff"
            matches(0, "#!AMR-WB\n") -> "audio/amr-wb" to "awb"
            matches(0, "#!AMR\n") -> "audio/amr" to "amr"
            matches(4, "ftyp") -> "audio/mp4" to "m4a"
            firstByte == 0xff && secondByte and 0xf6 == 0xf0 && sampleRateIndex <= 12 -> "audio/aac" to "aac"
            matches(0, "ID3") && originalExtension == "aac" -> "audio/aac" to "aac"
            matches(0, "ID3") || (firstByte == 0xff &&
                secondByte and 0xe0 == 0xe0 && secondByte and 0x06 != 0) -> "audio/mpeg" to "mp3"
            else -> null
        }
    }
}
