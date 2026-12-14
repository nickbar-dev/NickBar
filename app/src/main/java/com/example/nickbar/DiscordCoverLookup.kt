package com.example.nickbar

import android.net.Uri
import android.os.SystemClock
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.text.Normalizer
import java.util.Locale
import org.json.JSONArray
import org.json.JSONObject

internal data class DiscordCoverKey(val title: String, val artist: String, val album: String?)
internal data class DiscordCover(val image: String, val source: String)

internal object DiscordCoverLookup {
    private const val AGENT = "NickBar/${BuildConfig.VERSION_NAME} (https://github.com/nickbar-dev/NickBar/issues)"
    private val mbid = Regex("[0-9a-fA-F]{8}(-[0-9a-fA-F]{4}){3}-[0-9a-fA-F]{12}")
    private val accent = Regex("\\p{M}+")
    private val punctuation = Regex("[^\\p{L}\\p{N}]+")
    private val featuring = Regex("\\b(?:featuring|ft)\\b")
    private val audioDbAlbumId = Regex("[0-9]{1,15}")
    private val audioDbImageHosts = setOf("www.theaudiodb.com", "theaudiodb.com", "r2.theaudiodb.com", "cdn.theaudiodb.com")
    private var lastMusicBrainzRequest = -1_100L

    private data class ArchiveRelease(
        val id: String,
        val groupId: String?,
        val date: String,
        val original: Boolean,
    )

    // Called on the dedicated cover executor. Cancellation prevents additional catalog requests.
    fun find(key: DiscordCoverKey): DiscordCover? {
        val album = key.album?.takeIf { matchText(it).isNotEmpty() }
        val checkedArchive = mutableSetOf<String>()
        if (album != null) {
            musicBrainz(key, album, checkedArchive)?.let { return it }
        }
        return musicBrainz(key, null, checkedArchive) ?: audioDb(key)
    }

    private fun musicBrainz(
        key: DiscordCoverKey,
        albumFilter: String?,
        checkedArchive: MutableSet<String>,
    ): DiscordCover? {
        if (Thread.currentThread().isInterrupted) return null
        val wait = lastMusicBrainzRequest + 1_100 - SystemClock.elapsedRealtime()
        if (wait > 0) Thread.sleep(wait)
        if (Thread.currentThread().isInterrupted) return null
        lastMusicBrainzRequest = SystemClock.elapsedRealtime()
        val leadArtist = key.artist.split(Regex("\\s+(?:feat(?:uring)?\\.?|ft\\.?)\\s+", RegexOption.IGNORE_CASE), 2).first()
        val query = buildString {
            append("recording:").append(quoted(key.title))
            append(" AND artistname:").append(quoted(leadArtist))
            albumFilter?.let { append(" AND release:").append(quoted(it)) }
        }
        val response = json("https://musicbrainz.org/ws/2/recording", "query" to query, "fmt" to "json", "limit" to "12")
        val album = matchText(albumFilter)
        val title = matchText(key.title)
        val artist = creditText(key.artist)
        val recordings = response?.optJSONArray("recordings").objects().filter { recording ->
            matchText(recording.optString("title")) == title &&
                listOf(false, true).any { canonical ->
                    val credit = recording.optJSONArray("artist-credit").objects().joinToString("") { part ->
                        val name = part.optString("name")
                        val canonicalName = part.optJSONObject("artist")?.optString("name").orEmpty()
                        (if (canonical) canonicalName.ifBlank { name } else name.ifBlank { canonicalName }) +
                            part.optString("joinphrase")
                    }
                    creditText(credit) == artist
                }
        }
        val releases = recordings.flatMap { recording ->
            recording.optJSONArray("releases").objects().mapNotNull { release ->
                val group = release.optJSONObject("release-group")
                val status = release.optString("status")
                val id = release.optString("id")
                val groupId = group?.optString("id").orEmpty().takeIf(mbid::matches)
                if (!mbid.matches(id) || (status.isNotEmpty() && status != "Official")) return@mapNotNull null
                if (album.isNotEmpty() && album != matchText(release.optString("title")) &&
                    album != matchText(group?.optString("title"))) return@mapNotNull null
                val type = group?.optString("primary-type")
                val secondary = group?.optJSONArray("secondary-types")?.length() ?: 0
                val original = (type == "Album" || type == "Single" || type == "EP") && secondary == 0
                ArchiveRelease(id, groupId, release.optString("date").ifBlank { "9999" }, original)
            }
        }
        val candidates = releases.sortedWith(compareByDescending<ArchiveRelease> { it.original }
            .thenBy { it.date }.thenBy { it.id })
            .asSequence()
            .flatMap { release ->
                listOfNotNull(release.groupId?.let { "release-group/$it" }, "release/${release.id}").asSequence()
            }
            .filter(checkedArchive::add)
            .take(4)
        for (release in candidates) {
            val front = "https://coverartarchive.org/$release/front-250"
            if (hasArchiveImage(front)) return DiscordCover(front, "https://musicbrainz.org/$release")
        }
        return null
    }

    private fun audioDb(key: DiscordCoverKey): DiscordCover? {
        val base = "https://www.theaudiodb.com/api/v1/json/123"
        val album = matchText(key.album)
        val title = matchText(key.title)
        val artist = creditText(key.artist)
        val matches = json("$base/searchtrack.php", "s" to key.artist, "t" to key.title)
            ?.optJSONArray("track").objects()
            .filter { track ->
                matchText(track.optString("strTrack")) == title &&
                    creditText(track.optString("strArtist")) == artist &&
                    audioDbAlbumId.matches(track.optString("idAlbum"))
            }
            .sortedByDescending { album.isNotEmpty() && matchText(it.optString("strAlbum")) == album }
            .distinctBy { it.optString("idAlbum") }
            .take(3)
        for (track in matches) {
            val id = track.optString("idAlbum")
            val image = audioDbImage(track.optString("strAlbumThumb")) ?: run {
                val details = json("$base/album.php", "m" to id)
                    ?.optJSONArray("album").objects().firstOrNull { it.optString("idAlbum") == id }
                audioDbImage(details?.optString("strAlbumThumb").orEmpty())
            }
            if (image != null) return DiscordCover(image.toString(), "https://www.theaudiodb.com/album/$id")
        }
        return null
    }

    private fun audioDbImage(value: String): Uri? = Uri.parse(value).takeIf { image ->
        image.scheme == "https" && image.userInfo == null &&
            image.host in audioDbImageHosts && image.path?.startsWith("/images/media/album/thumb/") == true
    }

    private fun matchText(value: String?): String = Normalizer.normalize(value.orEmpty(), Normalizer.Form.NFKD)
        .lowercase(Locale.ROOT).replace(accent, "").replace(punctuation, " ").trim()
    private fun creditText(value: String): String = matchText(value).replace(featuring, "feat")
    private fun quoted(value: String): String = "\"" + value.replace("\\", "\\\\").replace("\"", "\\\"") + "\""
    private fun JSONArray?.objects(): List<JSONObject> =
        if (this == null) emptyList() else (0 until length()).mapNotNull { index -> optJSONObject(index) }

    private fun hasArchiveImage(endpoint: String): Boolean {
        if (Thread.currentThread().isInterrupted) return false
        val connection = URL(endpoint).openConnection() as HttpURLConnection
        return try {
            connection.connectTimeout = 3_000
            connection.readTimeout = 3_000
            connection.instanceFollowRedirects = false
            connection.requestMethod = "HEAD"
            connection.setRequestProperty("User-Agent", AGENT)
            val status = connection.responseCode
            if (status in 300..399) {
                val target = Uri.parse(connection.getHeaderField("Location").orEmpty())
                val host = target.host.orEmpty()
                target.scheme == "https" && (host == "archive.org" || host.endsWith(".archive.org"))
            } else {
                status in 200..299 && connection.contentType?.startsWith("image/") == true
            }
        } catch (_: IOException) {
            false
        } finally {
            connection.disconnect()
        }
    }

    private fun json(endpoint: String, vararg parameters: Pair<String, String>): JSONObject? {
        if (Thread.currentThread().isInterrupted) return null
        val uri = Uri.parse(endpoint).buildUpon().apply {
            parameters.forEach { (name, value) -> appendQueryParameter(name, value) }
        }.build()
        val connection = URL(uri.toString()).openConnection() as HttpURLConnection
        return try {
            connection.connectTimeout = 3_000
            connection.readTimeout = 3_000
            connection.instanceFollowRedirects = false
            connection.setRequestProperty("User-Agent", AGENT)
            connection.setRequestProperty("Accept", "application/json")
            if (connection.responseCode == HttpURLConnection.HTTP_OK) {
                connection.inputStream.bufferedReader().use { JSONObject(it.readText()) }
            } else null
        } catch (_: IOException) {
            null
        } catch (_: org.json.JSONException) {
            null
        } finally {
            connection.disconnect()
        }
    }
}
