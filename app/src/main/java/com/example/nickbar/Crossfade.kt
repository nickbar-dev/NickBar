package com.example.nickbar

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer

/** The session player owns the queue. The auxiliary player only plays the overlap. */
@UnstableApi
internal class Crossfade(
    private val context: Context,
    private val player: ExoPlayer,
    private val plan: (MediaItem, MediaItem) -> MixPlan,
    private val trackEndTimer: () -> Boolean,
    private val enabled: () -> Boolean,
    private val attachEqualizer: Boolean = true,
    private val primaryTone: MixAudioProcessor = PlayerHolder.mixTone,
) : Player.Listener {
    private val handler = Handler(Looper.getMainLooper())
    private var incoming: ExoPlayer? = null
    private var secondaryTone: MixAudioProcessor? = null
    private var from: MediaItem? = null
    private var to: MediaItem? = null
    private var baseVolume = 1f
    private var fading = false
    private var handoff = false
    private var nextIndex = C.INDEX_UNSET
    private var handoffPosition = 0L
    private var handoffStarted = 0L
    private var bounds: MixBounds? = null

    private val clock = object : Runnable {
        override fun run() {
            tick()
            if (handoff || player.isPlaying && enabled()) handler.postDelayed(this, if (incoming == null) 180L else 25L)
        }
    }

    init { player.addListener(this) }

    fun restart() {
        cancel()
        schedule()
    }

    fun release() {
        handler.removeCallbacks(clock)
        player.removeListener(this)
        cancel()
    }

    private fun schedule() {
        handler.removeCallbacks(clock)
        if (handoff || player.isPlaying && enabled()) handler.post(clock)
    }

    private fun cancel() {
        primaryTone.target = MixTone.NEUTRAL
        secondaryTone?.target = MixTone.NEUTRAL
        secondaryTone = null
        val other = incoming ?: return
        incoming = null
        from = null
        to = null
        nextIndex = C.INDEX_UNSET
        bounds = null
        if (fading || handoff) player.volume = baseVolume
        fading = false
        handoff = false
        if (attachEqualizer) PlayerHolder.equalizer.attachOverlap(null)
        other.release()
    }

    private fun tick() {
        val other = incoming
        if (handoff) {
            val elapsed = SystemClock.elapsedRealtime() - handoffStarted
            if (!player.playWhenReady || player.playerError != null || elapsed >= 1500L ||
                (player.isPlaying && player.currentPosition > handoffPosition && elapsed >= 50L)
            ) cancel()
            return
        }
        val current = player.currentMediaItem
        val index = player.nextMediaItemIndex
        if (!player.isPlaying || trackEndTimer() || player.repeatMode == Player.REPEAT_MODE_ONE ||
            current == null || index == C.INDEX_UNSET || player.duration <= 0
        ) {
            cancel()
            return
        }
        val next = player.getMediaItemAt(index)
        val speed = player.playbackParameters.speed
        val range = plan(current, next).bounds(player.duration,
            next.mediaMetadata.durationMs?.takeIf { it > 0 } ?: Long.MAX_VALUE, speed)
        val position = player.currentPosition
        if (range == null || position < range.start - (3000 * speed).toLong() ||
            other != null && (from != current || to != next || bounds != range || other.playerError != null)
        ) {
            cancel()
            return
        }
        if (fading && other != null && player.currentMediaItem == from &&
            player.nextMediaItemIndex == nextIndex &&
            position >= range.end - (70 * speed).toLong()
        ) {
            beginHandoff(other)
            return
        }
        if (position >= range.end) {
            cancel()
            return
        }
        if (other == null) {
            if (range.end - position < (250 * speed).toLong()) return
            baseVolume = player.volume
            from = current
            to = next
            nextIndex = index
            bounds = range
            val tone = MixAudioProcessor().also { it.target = range.tone(0f, true) }
            secondaryTone = tone
            incoming = ExoPlayer.Builder(context, mixRenderers(context, tone)).build().also {
                it.setAudioAttributes(player.audioAttributes, false)
                it.volume = 0f
                it.playbackParameters = player.playbackParameters
                if (attachEqualizer) PlayerHolder.equalizer.attachOverlap(it)
                it.setMediaItem(next, range.cue)
                it.prepare()
            }
            return
        }
        if (position < range.start || other.playbackState != Player.STATE_READY) return
        if (!other.playWhenReady) {
            val intended = range.cue + (position - range.start)
            if (kotlin.math.abs(other.currentPosition - intended) > 80L) other.seekTo(intended)
            other.play()
        }
        if (!other.isPlaying) return
        fading = true
        val fraction = range.fraction(position)
        primaryTone.target = range.tone(fraction, false)
        secondaryTone?.target = range.tone(fraction, true)
        player.volume = baseVolume * range.gain(fraction, false)
        other.volume = baseVolume * range.gain(fraction, true)
    }

    private fun beginHandoff(other: ExoPlayer) {
        handoff = true
        handoffStarted = SystemClock.elapsedRealtime()
        handoffPosition = other.currentPosition
        player.volume = 0f
        primaryTone.target = MixTone.NEUTRAL
        secondaryTone?.target = MixTone.NEUTRAL
        other.volume = baseVolume
        player.seekTo(nextIndex, handoffPosition)
    }

    override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
        val other = incoming ?: return
        if (handoff && player.currentMediaItemIndex == nextIndex && mediaItem == to) return
        if (reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO && player.currentMediaItemIndex == nextIndex &&
            mediaItem == to && fading && other.currentPosition > 0L
        ) {
            beginHandoff(other)
        } else cancel()
        schedule()
    }

    override fun onPositionDiscontinuity(old: Player.PositionInfo, new: Player.PositionInfo, reason: Int) {
        if (reason == Player.DISCONTINUITY_REASON_SEEK &&
            (!handoff || new.mediaItemIndex != nextIndex || kotlin.math.abs(new.positionMs - handoffPosition) > 100L)
        ) cancel()
    }

    override fun onEvents(player: Player, events: Player.Events) {
        if (!player.playWhenReady || player.playerError != null ||
            (!handoff && !fading && !player.isPlaying) ||
            player.playbackSuppressionReason != Player.PLAYBACK_SUPPRESSION_REASON_NONE ||
            events.containsAny(Player.EVENT_PLAYBACK_PARAMETERS_CHANGED, Player.EVENT_REPEAT_MODE_CHANGED,
                Player.EVENT_PLAYBACK_SUPPRESSION_REASON_CHANGED, Player.EVENT_SHUFFLE_MODE_ENABLED_CHANGED) ||
            (!handoff && events.contains(Player.EVENT_TIMELINE_CHANGED))
        ) cancel()
        if (events.containsAny(Player.EVENT_IS_PLAYING_CHANGED, Player.EVENT_MEDIA_ITEM_TRANSITION,
                Player.EVENT_TIMELINE_CHANGED, Player.EVENT_PLAYBACK_STATE_CHANGED,
                Player.EVENT_PLAYBACK_PARAMETERS_CHANGED, Player.EVENT_REPEAT_MODE_CHANGED, Player.EVENT_SHUFFLE_MODE_ENABLED_CHANGED)
        ) schedule()
    }
}
