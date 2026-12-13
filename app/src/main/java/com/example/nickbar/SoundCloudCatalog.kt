package com.example.nickbar

import android.net.Uri
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject

internal object SoundCloudCatalog {
    val enabled: Boolean get() = BuildConfig.SOUNDCLOUD_URL.isNotEmpty()
    private val trackId = Regex("soundcloud:tracks:[0-9]{1,20}")

    suspend fun search(query: String): CatalogPage = withContext(Dispatchers.IO) {
        val url = Uri.parse(BuildConfig.SOUNDCLOUD_URL).buildUpon()
            .appendPath("search").appendQueryParameter("q", query).build()
        val connection = URL(url.toString()).openConnection() as HttpURLConnection
        try {
            connection.connectTimeout = 10_000
            connection.readTimeout = 15_000
            connection.instanceFollowRedirects = false
            if (connection.responseCode != HttpURLConnection.HTTP_OK) throw IOException("SoundCloud search failed")
            val items = connection.inputStream.bufferedReader().use { JSONObject(it.readText()) }.getJSONArray("tracks")
            val tracks = (0 until items.length()).mapNotNull { index ->
                val item = items.optJSONObject(index) ?: return@mapNotNull null
                val id = item.optString("id")
                val title = item.optString("title")
                val artist = item.optString("artist")
                val source = Uri.parse(item.optString("source"))
                if (!trackId.matches(id) || title.isBlank() || artist.isBlank() || !isTrackPage(source)) {
                    return@mapNotNull null
                }
                val artwork = Uri.parse(item.optString("artwork")).takeIf { uri ->
                    uri.scheme == "https" && uri.host?.endsWith(".sndcdn.com") == true
                }
                CatalogTrack(id, title, artist, source.toString(), canStream = true, canDownload = false,
                    artwork = artwork, album = "", durationMs = item.optLong("durationMs").coerceAtLeast(0L))
            }.distinctBy(CatalogTrack::id)
            CatalogPage(tracks, null)
        } finally {
            connection.disconnect()
        }
    }

    fun streamUrl(id: String): Uri {
        require(enabled && trackId.matches(id))
        return Uri.parse("${BuildConfig.SOUNDCLOUD_URL}/tracks/$id/stream.m3u8")
    }

    fun isTrackPage(uri: Uri): Boolean =
        uri.scheme == "https" && (uri.host == "soundcloud.com" || uri.host == "www.soundcloud.com")
}
