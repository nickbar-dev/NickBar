package com.example.nickbar

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.PlaybackParameters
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
    private var incomingLoopRestarted = false
    // The session's normal speed/pitch is never written to preferences here.
    private var baseParameters: PlaybackParameters? = null
    private var ownedParameters: PlaybackParameters? = null
    private var returnFrom: PlaybackParameters? = null
    private var returnStarted = 0L

    private fun deckParameters(base: PlaybackParameters, rate: Float, keepPitch: Boolean) =
        PlaybackParameters(base.speed * rate, base.pitch * if (keepPitch) 1f else rate)

    private fun applyPrimary(parameters: PlaybackParameters) {
        if (player.playbackParameters == parameters) return
        ownedParameters = parameters
        player.playbackParameters = parameters
    }

    private fun restoreParameters() {
        val base = baseParameters
        val owned = ownedParameters
        baseParameters = null
        ownedParameters = null
        returnFrom = null
        returnStarted = 0L
        // A user changing the main player speed during a mix wins over the mix.
        if (base != null && owned != null && player.playbackParameters == owned &&
            player.playbackParameters != base) player.playbackParameters = base
    }

    private val clock = object : Runnable {
        override fun run() {
            tick()
            handler.removeCallbacks(this)
            if (handoff || returnFrom != null || player.isPlaying && enabled())
                handler.postDelayed(this, if (returnFrom != null) 120L else if (incoming == null) 180L else 25L)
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
        if (handoff || returnFrom != null || player.isPlaying && enabled()) handler.post(clock)
    }

    private fun clearDecks() {
        primaryTone.target = MixTone.NEUTRAL
        secondaryTone?.target = MixTone.NEUTRAL
        secondaryTone = null
        val other = incoming
        incoming = null
        from = null
        to = null
        nextIndex = C.INDEX_UNSET
        bounds = null
        incomingLoopRestarted = false
        val restoreVolume = fading || handoff
        fading = false
        handoff = false
        if (restoreVolume) player.volume = baseVolume
        if (other != null) {
            if (attachEqualizer) PlayerHolder.equalizer.attachOverlap(null)
            other.release()
        }
    }

    private fun cancel() {
        clearDecks()
        restoreParameters()
    }

    private fun finishHandoff() {
        val base = baseParameters
        val current = player.playbackParameters
        if (base != null && ownedParameters == current && current != base && player.isPlaying) {
            returnFrom = current
            returnStarted = SystemClock.elapsedRealtime()
            clearDecks()
        } else cancel()
    }

    private fun tickReturn(): Boolean {
        val start = returnFrom ?: return false
        val target = baseParameters ?: run { cancel(); return true }
        if (!player.isPlaying || player.playbackParameters != ownedParameters) {
            cancel()
            return true
        }
        val t = ((SystemClock.elapsedRealtime() - returnStarted) / 1500f).coerceIn(0f, 1f)
        if (t >= 1f) {
            restoreParameters()
        } else {
            val eased = t * t * (3f - 2f * t)
            applyPrimary(PlaybackParameters(
                start.speed + (target.speed - start.speed) * eased,
                start.pitch + (target.pitch - start.pitch) * eased,
            ))
        }
        return true
    }

    private fun tick() {
        if (tickReturn()) return
        val other = incoming
        if (handoff) {
            val elapsed = SystemClock.elapsedRealtime() - handoffStarted
            if (!player.playWhenReady || player.playerError != null) cancel()
            else if (player.isPlaying && player.currentPosition > handoffPosition && elapsed >= 50L) finishHandoff()
            else if (elapsed >= 1500L) cancel()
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
        val normalSpeed = baseParameters?.speed ?: speed
        val range = plan(current, next).bounds(player.duration,
            next.mediaMetadata.durationMs?.takeIf { it > 0 } ?: Long.MAX_VALUE, normalSpeed)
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
            val normal = player.playbackParameters
            baseParameters = normal
            from = current
            to = next
            nextIndex = index
            bounds = range
            incomingLoopRestarted = false
            val tone = MixAudioProcessor().also { it.target = range.tone(0f, true) }
            secondaryTone = tone
            incoming = ExoPlayer.Builder(context, mixRenderers(context, tone)).build().also {
                it.setAudioAttributes(player.audioAttributes, false)
                it.volume = 0f
                it.playbackParameters = deckParameters(normal, range.inRate, range.preservePitch)
                if (attachEqualizer) PlayerHolder.equalizer.attachOverlap(it)
                it.setMediaItem(next, range.cue)
                it.prepare()
            }
            return
        }
        if (position < range.start || other.playbackState != Player.STATE_READY) return
        if (!other.playWhenReady) {
            val intended = range.incomingPosition(position)
            incomingLoopRestarted = range.loopDue(position)
            val tolerance = if (range.outRate == 1f && range.inRate == 1f) 80L else 35L
            if (kotlin.math.abs(other.currentPosition - intended) > tolerance) other.seekTo(intended)
            baseParameters?.let { applyPrimary(deckParameters(it, range.outRate, range.preservePitch)) }
            other.play()
        } else if (!incomingLoopRestarted && range.loopDue(position)) {
            // Only the auxiliary deck seeks: the primary clock remains monotonic.
            // Seek to the mapped position, including any scheduler overshoot.
            incomingLoopRestarted = true
            other.seekTo(range.incomingPosition(position))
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
        // Both players must use the incoming deck's rate during the handoff.
        applyPrimary(other.playbackParameters)
        player.seekTo(nextIndex, handoffPosition)
    }

    override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
        val other = incoming ?: run {
            if (returnFrom != null) cancel()
            schedule()
            return
        }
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
        val externalTempoChange = events.contains(Player.EVENT_PLAYBACK_PARAMETERS_CHANGED) &&
            (ownedParameters == null || player.playbackParameters != ownedParameters)
        if (!player.playWhenReady || player.playerError != null ||
            (!handoff && !fading && !player.isPlaying && returnFrom == null) ||
            externalTempoChange ||
            player.playbackSuppressionReason != Player.PLAYBACK_SUPPRESSION_REASON_NONE ||
            events.containsAny(Player.EVENT_REPEAT_MODE_CHANGED,
                Player.EVENT_PLAYBACK_SUPPRESSION_REASON_CHANGED, Player.EVENT_SHUFFLE_MODE_ENABLED_CHANGED) ||
            (!handoff && events.contains(Player.EVENT_TIMELINE_CHANGED))
        ) cancel()
        if (externalTempoChange || events.containsAny(Player.EVENT_IS_PLAYING_CHANGED, Player.EVENT_MEDIA_ITEM_TRANSITION,
                Player.EVENT_TIMELINE_CHANGED, Player.EVENT_PLAYBACK_STATE_CHANGED,
                Player.EVENT_REPEAT_MODE_CHANGED, Player.EVENT_SHUFFLE_MODE_ENABLED_CHANGED)
        ) schedule()
    }
}
