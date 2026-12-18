package com.example.nickbar

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import org.json.JSONArray

internal data class QueueSnapshot(
    val ids: List<Long>,
    val originalIds: List<Long>,
    val index: Int,
    val positionMs: Long,
    val shuffle: Boolean,
    val repeat: Int,
    val playlistId: String? = null,
)

internal data class SegmentLoop(val mediaId: String, val start: Long, val end: Long? = null)

@UnstableApi
internal class PlaybackPreferences(context: Context, private val player: ExoPlayer) : Player.Listener {
    private val prefs = context.getSharedPreferences("nickbar_resume", Context.MODE_PRIVATE)
    private val handler = Handler(Looper.getMainLooper())
    val resumeEnabled = mutableStateOf(prefs.getBoolean("resume_enabled", true))
    val loop = mutableStateOf<SegmentLoop?>(null)
    private val loopTick = object : Runnable {
        override fun run() {
            val segment = loop.value ?: return
            val end = segment.end ?: return
            if (player.currentMediaItem?.mediaId != segment.mediaId || !player.isPlaying) return
            val position = player.currentPosition
            if (position !in segment.start until end) player.seekTo(segment.start)
            val remaining = ((end - position) / player.playbackParameters.speed).toLong()
            handler.postDelayed(this, remaining.coerceIn(18L, 180L))
        }
    }
    private var savedOrder: List<Track>? = null
    private var savedIds: List<Long>? = null
    private var queueChangedWhileOnline = false
    val timerMinutes = mutableIntStateOf(prefs.getInt("timer_minutes", 30).coerceIn(1, 180))
    val timerDeadline = mutableLongStateOf(0L)
    val timerUntilTrackEnd = mutableStateOf(false)
    val replayGainMode = mutableStateOf(
        ReplayGainMode.entries.firstOrNull { it.name == prefs.getString("gain_mode", null) } ?: ReplayGainMode.OFF,
    )

    val crossfadeEnabled = mutableStateOf(prefs.getBoolean("crossfade_enabled", false))
    val crossfadeSeconds = mutableIntStateOf(prefs.getInt("crossfade_seconds", 5).coerceIn(0, 20))
    private var mixPlaylistId: String? = null
    // Observable so playlist rows update immediately after saving/removing a mix.
    val mixRevision = mutableIntStateOf(0)

    private val crossfade = Crossfade(context.applicationContext, player, { from, to ->
        resolveMix(mixPlaylistId, from.mediaId, to.mediaId)
    }, { timerUntilTrackEnd.value || loop.value?.end != null }, {
        loop.value?.end == null && (mixPlaylistId != null || crossfadeEnabled.value && crossfadeSeconds.intValue > 0)
    })

    private fun mixKey(id: String, from: String, to: String) = "mix/$id/$from/$to"

    fun playlistTransition(id: String, from: Long, to: Long): Int =
        prefs.getInt(mixKey(id, from.toString(), to.toString()), -1)

    private fun readMix(key: String): MixPlan? = runCatching {
        val json = org.json.JSONObject(prefs.getString("$key/visual", null) ?: return null)
        MixPlan(json.getLong("length"), json.getLong("end"), json.getLong("cue"),
            MixCurve.valueOf(json.getString("curve")),
            runCatching { MixEq.valueOf(json.optString("eq")) }.getOrDefault(MixEq.NONE),
            runCatching { MixFilter.valueOf(json.optString("filter")) }.getOrDefault(MixFilter.NONE),
            json.optInt("outOctave", 0).coerceIn(-1, 1), json.optInt("inOctave", 0).coerceIn(-1, 1),
            mixRate(json.optDouble("outRate", 1.0).toFloat()), mixRate(json.optDouble("inRate", 1.0).toFloat()),
            json.optBoolean("preservePitch", true),
            runCatching { MixEffect.valueOf(json.optString("effect")) }.getOrDefault(MixEffect.NONE),
            runCatching { MixLoop.valueOf(json.optString("loop")) }.getOrDefault(MixLoop.NONE),
            mixValidBeat(json.optLong("outBeatMs", 0L)), mixValidBeat(json.optLong("inBeatMs", 0L)))
    }.getOrNull()

    fun playlistMix(id: String, from: Long, to: Long): MixPlan? =
        readMix(mixKey(id, from.toString(), to.toString()))

    /** The saved ordered pair is the source of truth, both in the list and player.
     * A zero-length override explicitly suppresses the global crossfade.
     */
    fun savedPlaylistMix(id: String, from: Long, to: Long): MixPlan? =
        playlistMix(id, from, to) ?: playlistTransition(id, from, to)
            .takeIf { it >= 0 }?.let { MixPlan(it * 1000L) }

    private fun resolveMix(id: String?, from: String, to: String): MixPlan {
        val fromId = from.toLongOrNull()
        val toId = to.toLongOrNull()
        if (id != null && fromId != null && toId != null) {
            // A custom transition remains active even with global crossfade off.
            savedPlaylistMix(id, fromId, toId)?.let { return it }
        }
        return MixPlan(if (crossfadeEnabled.value) crossfadeSeconds.intValue * 1000L else 0L)
    }

    fun setPlaylistMix(id: String, from: Long, to: Long, plan: MixPlan?) {
        val key = mixKey(id, from.toString(), to.toString())
        val edit = prefs.edit().remove(key)
        if (plan == null) edit.remove("$key/visual")
        else edit.putString("$key/visual", org.json.JSONObject()
            .put("length", plan.overlapMs).put("end", plan.endMs)
            .put("cue", plan.incomingMs).put("curve", plan.curve.name)
            .put("eq", plan.eq.name).put("filter", plan.filter.name)
            .put("outOctave", plan.outOctave).put("inOctave", plan.inOctave)
            .put("outRate", plan.outRate.toDouble()).put("inRate", plan.inRate.toDouble())
            .put("preservePitch", plan.preservePitch)
            .put("effect", plan.effect.name).put("loop", plan.loop.name)
            .put("outBeatMs", plan.outBeatMs).put("inBeatMs", plan.inBeatMs).toString())
        edit.apply()
        mixRevision.intValue++
        crossfade.restart()
    }

    fun usePlaylistMix(id: String?) {
        if (mixPlaylistId == id) return
        mixPlaylistId = id
        crossfade.restart()
    }

    fun setCrossfade(enabled: Boolean, seconds: Int) {
        crossfadeEnabled.value = enabled
        crossfadeSeconds.intValue = seconds.coerceIn(0, 20)
        prefs.edit().putBoolean("crossfade_enabled", enabled)
            .putInt("crossfade_seconds", crossfadeSeconds.intValue).apply()
        crossfade.restart()
    }

    private var listeningId: String? = null
    private var rankingMark: Any? = null
    private var rankingTitle = ""
    private var rankingArtist = ""
    private var rankingAlbum = ""
    private var listeningSince: Long? = null
    private var listenedMs = 0L
    private var requiredMs = 30_000L
    private var counted = false
    private val listeningCheckpoint = Runnable { updateListening() }

    private fun updateListening(newTrack: Boolean = false, finished: Boolean = false) {
        handler.removeCallbacks(listeningCheckpoint)
        val now = SystemClock.elapsedRealtime()
        listeningSince?.let { listenedMs += now - it }
        listeningSince = null
        val previous = listeningId
        if (previous != null && !counted && listenedMs >= requiredMs) {
            PlayerHolder.listeningHistory.countPlayback(previous)
            RankingAccount.submit(rankingMark, rankingTitle, rankingArtist, rankingAlbum)
            counted = true
        }

        val item = player.currentMediaItem
        val id = item?.mediaId?.takeIf { it.toLongOrNull() != null }
        if (newTrack || finished || listeningId != id) {
            listeningId = id
            rankingMark = RankingAccount.captureParticipation()
            rankingTitle = item?.mediaMetadata?.title?.toString().orEmpty().trim()
            rankingArtist = item?.mediaMetadata?.artist?.toString().orEmpty().trim()
                .takeUnless { it == "Artista desconhecido" || it == "<unknown>" }.orEmpty()
            rankingAlbum = item?.mediaMetadata?.albumTitle?.toString().orEmpty().trim()
                .takeUnless { it == "Álbum desconhecido" || it == "<unknown>" }.orEmpty()
            listenedMs = 0L
            counted = false
            requiredMs = 30_000L
        }
        val duration = player.duration.takeIf { it > 0L } ?: item?.mediaMetadata?.durationMs ?: 0L
        if (duration > 0L) requiredMs = minOf(30_000L, (duration / 2).coerceAtLeast(1L))
        if (id != null && player.isPlaying && !counted) {
            listeningSince = now
            handler.postDelayed(listeningCheckpoint, (requiredMs - listenedMs).coerceAtLeast(1L))
        }
    }

    private val checkpoint = object : Runnable {
        override fun run() {
            save()
            if (player.isPlaying) handler.postDelayed(this, 10_000L)
        }
    }
    private val sleep = Runnable {
        timerDeadline.longValue = 0L
        player.pause()
    }

    init {
        player.addListener(this)
    }

    fun setResumeEnabled(enabled: Boolean) {
        resumeEnabled.value = enabled
        prefs.edit().putBoolean("resume_enabled", enabled).apply()
        if (enabled) {
            save(queueChanged = true)
        } else {
            prefs.edit().remove("queue").remove("original").remove("index").remove("position").apply()
            savedIds = null
            savedOrder = null
        }
    }

    fun setLoopStart() {
        val item = player.currentMediaItem ?: return
        clearLoop()
        loop.value = SegmentLoop(item.mediaId, player.currentPosition.coerceAtLeast(0L))
    }

    fun setLoopEnd(): Boolean {
        val segment = loop.value ?: return false
        if (segment.mediaId != player.currentMediaItem?.mediaId) return false
        val duration = player.duration
        val position = if (duration > 500L) player.currentPosition.coerceAtMost(duration - 180L) else player.currentPosition
        if (position < segment.start + 300L) return false
        loop.value = segment.copy(end = position)
        crossfade.restart()
        player.seekTo(segment.start)
        scheduleLoop()
        return true
    }

    fun clearLoop() {
        val active = loop.value?.end != null
        loop.value = null
        handler.removeCallbacks(loopTick)
        if (active) crossfade.restart()
    }

    private fun scheduleLoop() {
        handler.removeCallbacks(loopTick)
        if (loop.value?.end != null && player.isPlaying) handler.post(loopTick)
    }

    fun restore(): QueueSnapshot? = runCatching {
        if (!resumeEnabled.value) return@runCatching null
        fun ids(key: String): List<Long> {
            val array = JSONArray(prefs.getString(key, "[]") ?: "[]")
            return List(array.length(), array::getLong)
        }
        val queue = ids("queue")
        if (queue.isEmpty()) return@runCatching null
        QueueSnapshot(
            queue, ids("original"), prefs.getInt("index", 0), prefs.getLong("position", 0L),
            prefs.getBoolean("shuffle", false), prefs.getInt("repeat", Player.REPEAT_MODE_OFF),
            prefs.getString("mix_playlist", null),
        )
    }.getOrNull()

    fun save(queueChanged: Boolean = false) {
        if (!resumeEnabled.value || player.mediaItemCount == 0 && savedIds == null) return
        val current = player.currentMediaItem
        if (current != null && current.mediaId.toLongOrNull() == null) {
            queueChangedWhileOnline = queueChangedWhileOnline || queueChanged
            return
        }
        val edit = prefs.edit()
        if (queueChanged || queueChangedWhileOnline || savedIds == null) {
            queueChangedWhileOnline = false
            val ids = (0 until player.mediaItemCount).mapNotNull { player.getMediaItemAt(it).mediaId.toLongOrNull() }
            if (ids != savedIds) {
                edit.putString("queue", JSONArray(ids).toString())
                savedIds = ids
            }
        }
        val order = PlayerHolder.originalOrder
        if (order !== savedOrder) {
            edit.putString("original", JSONArray(order.filterNot(Track::isOnline).map(Track::id)).toString())
            savedOrder = order
        }
        val currentIndex = player.currentMediaItemIndex
        val localIndex = if (savedIds?.size == player.mediaItemCount) currentIndex
            else (0 until currentIndex).count { player.getMediaItemAt(it).mediaId.toLongOrNull() != null }
        edit.putInt("index", localIndex)
            .putLong("position", player.currentPosition)
            .putBoolean("shuffle", PlayerHolder.shuffleOn)
            .putInt("repeat", player.repeatMode)
            .putString("mix_playlist", mixPlaylistId)
            .apply()
    }

    fun setTimer(minutes: Int, enabled: Boolean, untilTrackEnd: Boolean = false) {
        timerMinutes.intValue = minutes.coerceIn(1, 180)
        prefs.edit().putInt("timer_minutes", timerMinutes.intValue).apply()
        handler.removeCallbacks(sleep)
        val delay = timerMinutes.intValue * 60_000L
        timerUntilTrackEnd.value = enabled && untilTrackEnd
        player.setPauseAtEndOfMediaItems(timerUntilTrackEnd.value)
        crossfade.restart()
        timerDeadline.longValue = if (enabled && !untilTrackEnd) SystemClock.elapsedRealtime() + delay else 0L
        if (timerDeadline.longValue > 0) handler.postDelayed(sleep, delay)
    }

    fun enforceTimer() {
        val deadline = timerDeadline.longValue
        if (deadline > 0 && SystemClock.elapsedRealtime() >= deadline) {
            handler.removeCallbacks(sleep)
            sleep.run()
        }
    }

    fun setReplayGain(mode: ReplayGainMode) {
        replayGainMode.value = mode
        prefs.edit().putString("gain_mode", mode.name).apply()
        updateGain()
    }

    private fun updateGain() {
        PlayerHolder.spectrum.playbackGain = replayGainFor(player.currentTracks, replayGainMode.value)
    }

    override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
        if (timerUntilTrackEnd.value && reason == Player.PLAY_WHEN_READY_CHANGE_REASON_END_OF_MEDIA_ITEM) {
            setTimer(timerMinutes.intValue, enabled = false)
        }
    }

    override fun onEvents(player: Player, events: Player.Events) {
        if (events.containsAny(Player.EVENT_TIMELINE_CHANGED, Player.EVENT_POSITION_DISCONTINUITY,
                Player.EVENT_MEDIA_ITEM_TRANSITION, Player.EVENT_REPEAT_MODE_CHANGED, Player.EVENT_IS_PLAYING_CHANGED)) {
            save(queueChanged = events.contains(Player.EVENT_TIMELINE_CHANGED))
        }
        if (events.contains(Player.EVENT_IS_PLAYING_CHANGED)) {
            handler.removeCallbacks(checkpoint)
            if (player.isPlaying) handler.postDelayed(checkpoint, 10_000L)
        }
        if (events.containsAny(Player.EVENT_MEDIA_ITEM_TRANSITION, Player.EVENT_IS_PLAYING_CHANGED)) {
            if (events.contains(Player.EVENT_MEDIA_ITEM_TRANSITION)) clearLoop()
            if (player.isPlaying) PlayerHolder.listeningHistory.markPlayed(player.currentMediaItem?.mediaId)
            scheduleLoop()
        }
        if (events.containsAny(Player.EVENT_MEDIA_ITEM_TRANSITION, Player.EVENT_IS_PLAYING_CHANGED,
                Player.EVENT_PLAYBACK_STATE_CHANGED)) {
            updateListening(
                newTrack = events.contains(Player.EVENT_MEDIA_ITEM_TRANSITION),
                finished = player.playbackState == Player.STATE_ENDED,
            )
        }
        if (events.contains(Player.EVENT_POSITION_DISCONTINUITY)) scheduleLoop()
        if (events.containsAny(Player.EVENT_TRACKS_CHANGED, Player.EVENT_MEDIA_ITEM_TRANSITION)) updateGain()
        if (timerUntilTrackEnd.value && player.playbackState == Player.STATE_ENDED) {
            setTimer(timerMinutes.intValue, enabled = false)
            player.pause()
        }
        if (player.isPlaying) enforceTimer()
    }
}
