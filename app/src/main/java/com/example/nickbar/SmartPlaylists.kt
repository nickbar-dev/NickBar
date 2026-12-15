package com.example.nickbar

import android.content.Context
import androidx.compose.runtime.mutableLongStateOf
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

internal const val DAY_MS = 86_400_000L

internal const val SMART_FORMAT_LIMIT = 5

internal fun smartFormatKey(value: String): String? = value.trim().uppercase(Locale.ROOT)
    .takeIf { it.length in 1..12 && it.all(Char::isLetterOrDigit) }

internal fun normalizeSmartFormats(values: Iterable<String>): List<String> = values
    .mapNotNull(::smartFormatKey).distinct().take(SMART_FORMAT_LIMIT)

data class SmartRules(
    val formats: List<String> = emptyList(),
    val addedDays: Int = 0,
    val favoritesOnly: Boolean = false,
    val unplayedDays: Int = 0,
) {
    internal fun toJson(): JSONObject {
        val selected = normalizeSmartFormats(formats)
        return JSONObject().put("formats", JSONArray(selected)).put("format", selected.firstOrNull().orEmpty())
            .put("addedDays", addedDays).put("favoritesOnly", favoritesOnly).put("unplayedDays", unplayedDays)
    }

    internal companion object {
        fun read(json: JSONObject): SmartRules {
            val formats = json.optJSONArray("formats")
            return SmartRules(
                formats = normalizeSmartFormats(
                    if (formats == null) listOf(json.optString("format"))
                    else List(formats.length().coerceAtMost(64)) { formats.optString(it) },
                ),
                addedDays = json.optInt("addedDays").coerceIn(0, 365),
                favoritesOnly = json.optBoolean("favoritesOnly"),
                unplayedDays = json.optInt("unplayedDays").coerceIn(0, 365),
            )
        }
    }
}

internal data class PlayedTrack(val track: Track, val plays: Long, val lastPlayed: Long)

internal class ListeningHistory(context: Context) {
    private val prefs = context.getSharedPreferences("nickbar_listening", Context.MODE_PRIVATE)
    val revision = mutableLongStateOf(0L)

    fun markLibrary(tracks: List<Track>, now: Long) {
        val edit = prefs.edit()
        var changed = false
        for (track in tracks) {
            val key = "added/${track.id}"
            if (!prefs.contains(key)) {
                edit.putLong(key, now)
                changed = true
            }
        }
        if (changed) {
            edit.apply()
            revision.longValue++
        }
    }

    fun markPlayed(id: String?) {
        if (id?.toLongOrNull() == null) return
        prefs.edit().putLong("played/$id", System.currentTimeMillis()).apply()
        revision.longValue++
    }

    fun countPlayback(id: String) {
        val key = "plays/$id"
        val plays = prefs.getLong(key, 0L)
        prefs.edit().putLong(key, plays + 1).apply()
        revision.longValue++
    }

    @Suppress("UNUSED_VARIABLE")
    fun mostPlayed(tracks: List<Track>): List<PlayedTrack> {
        val currentRevision = revision.longValue
        return tracks.mapNotNull { track ->
            val plays = prefs.getLong("plays/${track.id}", 0L)
            if (plays == 0L) null else PlayedTrack(track, plays, prefs.getLong("played/${track.id}", 0L))
        }.sortedWith(compareByDescending<PlayedTrack> { it.plays }
            .thenByDescending { it.lastPlayed }.thenBy { fold(it.track.title) })
    }

    @Suppress("UNUSED_VARIABLE")
    fun match(rules: SmartRules, tracks: List<Track>, favoriteIds: Set<Long>, now: Long): List<Track> {
        // Establish the Compose dependency for changes stored in SharedPreferences.
        val currentRevision = revision.longValue
        val addedSince = now - rules.addedDays * DAY_MS
        val unplayedSince = now - rules.unplayedDays * DAY_MS
        val formats = normalizeSmartFormats(rules.formats).toSet()
        return tracks.filter { track ->
            (formats.isEmpty() || track.format in formats) &&
                (!rules.favoritesOnly || track.id in favoriteIds) &&
                (rules.addedDays == 0 || prefs.getLong("added/${track.id}", 0L) >= addedSince) &&
                (rules.unplayedDays == 0 || prefs.getLong("played/${track.id}", 0L) <= unplayedSince)
        }
    }
}

internal fun findDuplicateGroups(tracks: List<Track>): List<List<Track>> = buildList {
    val byTags = tracks.filter { it.title.isNotBlank() && it.durationMs > 0 }
        .groupBy { fold(it.title.trim()) to fold(it.artist.trim()) }
    for (group in byTags.values) {
        if (group.size < 2) continue
        val sorted = group.sortedBy(Track::durationMs)
        var start = 0
        for (index in 1..sorted.size) {
            if (index == sorted.size || sorted[index].durationMs - sorted[start].durationMs > 2000L) {
                if (index - start >= 2) add(sorted.subList(start, index))
                start = index
            }
        }
    }
}
