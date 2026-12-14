package com.example.nickbar

import android.net.Uri
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject

internal enum class SoundCloudSearchType(val key: String, val label: Int) {
    TRACKS("tracks", R.string.nb_discover_soundcloud_tracks),
    ARTISTS("artists", R.string.nb_discover_soundcloud_artists),
    PLAYLISTS("playlists", R.string.nb_discover_soundcloud_playlists),
}

internal data class SoundCloudSearchPage(val items: List<CatalogTrack>, val nextCursor: String?)

internal class UnsupportedSoundCloudSearch : IOException("Worker returned track results for a typed search")

internal object SoundCloudCatalog {
    val enabled: Boolean get() = BuildConfig.SOUNDCLOUD_URL.isNotEmpty()
    private val trackId = Regex("soundcloud:tracks:[0-9]{1,20}")

    suspend fun searchTypes(): List<SoundCloudSearchType> = withContext(Dispatchers.IO) {
        val tracks = listOf(SoundCloudSearchType.TRACKS)
        val url = Uri.parse(BuildConfig.SOUNDCLOUD_URL).buildUpon().appendPath("capabilities").build()
        try {
            val entries = getJson(url, timeoutMs = 4_000).optJSONArray("searchTypes")
                ?: return@withContext tracks
            val keys = (0 until entries.length()).map(entries::optString).toSet()
            tracks + SoundCloudSearchType.entries.filter { it != SoundCloudSearchType.TRACKS && it.key in keys }
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            tracks // Older Workers return 404 here; track search remains available.
        }
    }

    suspend fun search(
        query: String,
        type: SoundCloudSearchType,
        cursor: String?,
    ): SoundCloudSearchPage = withContext(Dispatchers.IO) {
        val url = Uri.parse(BuildConfig.SOUNDCLOUD_URL).buildUpon()
            .appendPath("search").appendQueryParameter("q", query)
            .appendQueryParameter("type", type.key)
            .apply { cursor?.let { appendQueryParameter("cursor", it) } }
            .build()
        val result = getJson(url)
        val tracksOnly = type == SoundCloudSearchType.TRACKS
        if (!tracksOnly && !result.has("items") && result.has("tracks")) {
            throw UnsupportedSoundCloudSearch()
        }
        val items = result.getJSONArray(if (tracksOnly) "tracks" else "items")
        val matches = (0 until items.length()).mapNotNull { index ->
            val item = items.optJSONObject(index) ?: return@mapNotNull null
            val id = item.optString("id")
            val title = item.optString("title")
            val artist = item.optString("artist")
            val source = Uri.parse(item.optString("source"))
            if (id.isBlank() || title.isBlank() || !isTrackPage(source) ||
                (tracksOnly && (!trackId.matches(id) || artist.isBlank()))) return@mapNotNull null
            val artwork = Uri.parse(item.optString("artwork")).takeIf { uri ->
                uri.scheme == "https" && uri.host?.endsWith(".sndcdn.com") == true
            }
            CatalogTrack(id, title, artist, source.toString(), canStream = tracksOnly, canDownload = false,
                artwork = artwork, album = "", durationMs = item.optLong("durationMs").coerceAtLeast(0L))
        }.distinctBy(CatalogTrack::id)
        val next = result.optString("nextCursor", "").takeIf { it.isNotBlank() && it != cursor }
        SoundCloudSearchPage(matches, next)
    }

    private fun getJson(url: Uri, timeoutMs: Int = 15_000): JSONObject {
        val connection = URL(url.toString()).openConnection() as HttpURLConnection
        try {
            connection.connectTimeout = minOf(timeoutMs, 10_000)
            connection.readTimeout = timeoutMs
            connection.instanceFollowRedirects = false
            if (connection.responseCode != HttpURLConnection.HTTP_OK) throw IOException("SoundCloud request failed")
            return connection.inputStream.bufferedReader().use { JSONObject(it.readText()) }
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
