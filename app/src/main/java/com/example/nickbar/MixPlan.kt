package com.example.nickbar

import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.pow
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.roundToLong

/** Cue points are in source milliseconds, never edits to the audio file. */
internal enum class MixCurve { LINEAR, EQUAL_POWER, SMOOTH, FADE_IN_CUT, CUT_IN_FADE, CENTER_CUT, OVERLAP, FAST_OUT, BAR_FADE_CUT, BAR_OVERLAP_CUT }
internal enum class MixEq { NONE, BASS_START, BASS_CENTER, BASS_END, THREE_BAND }
internal enum class MixFilter { NONE, LOW_PASS_OUT, HIGH_PASS_OUT, LOW_PASS_IN, HIGH_PASS_IN, LOW_PASS_BOTH, HIGH_PASS_BOTH }
internal enum class MixEffect { NONE, ECHO_OUT, ECHO_IN, PULSE_OUT, PULSE_IN }
/** An incoming loop repeats its initial segment once, then resumes normally. */
internal enum class MixLoop {
    NONE, ONE_BEAT, TWO_BEATS, ONE_BAR, ONE_SECOND, TWO_SECONDS;
    fun span(beatMs: Long): Long = when (this) {
        NONE -> 0L
        ONE_BEAT -> beatMs
        TWO_BEATS -> beatMs * 2L
        ONE_BAR -> beatMs * 4L
        ONE_SECOND -> 1000L
        TWO_SECONDS -> 2000L
    }
}
internal fun mixValidBeat(ms: Long): Long = ms.takeIf { it in 100L..3000L } ?: 0L
internal fun MixCurve.needsBar(): Boolean = this == MixCurve.BAR_FADE_CUT || this == MixCurve.BAR_OVERLAP_CUT
internal data class MixTone(
    val low: Float = 1f, val mid: Float = 1f, val high: Float = 1f,
    val lp: Float = 20_000f, val hp: Float = 0f,
    val echoWet: Float = 0f, val echoDelayMs: Long = 250L,
    val pulseDepth: Float = 0f, val pulsePeriodMs: Long = 250L,
) {
    companion object { val NEUTRAL = MixTone() }
}

internal const val MIX_MIN_RATE = .80f
internal const val MIX_MAX_RATE = 1.25f
internal fun mixRate(value: Float): Float = if (value.isFinite()) value.coerceIn(MIX_MIN_RATE, MIX_MAX_RATE) else 1f
internal fun mixSpeedRatio(outRate: Float, inRate: Float): Double = mixRate(inRate).toDouble() / mixRate(outRate)
internal fun mixIncomingSpan(length: Long, outRate: Float, inRate: Float): Long =
    ceil(length * mixSpeedRatio(outRate, inRate)).toLong()
internal fun mixMaxOutgoing(available: Long, outRate: Float, inRate: Float): Long =
    floor(available.coerceAtLeast(0L) / mixSpeedRatio(outRate, inRate)).toLong()

internal data class MixPlan(
    val overlapMs: Long,
    val endMs: Long? = null,
    val incomingMs: Long = 0L,
    val curve: MixCurve = MixCurve.LINEAR,
    val eq: MixEq = MixEq.NONE,
    val filter: MixFilter = MixFilter.NONE,
    val outOctave: Int = 0, val inOctave: Int = 0,
    val outRate: Float = 1f, val inRate: Float = 1f,
    val preservePitch: Boolean = true,
    val effect: MixEffect = MixEffect.NONE,
    val loop: MixLoop = MixLoop.NONE,
    val outBeatMs: Long = 0L, val inBeatMs: Long = 0L,
) {
    fun bounds(outDuration: Long, inDuration: Long, speed: Float): MixBounds? {
        if (outDuration <= 0 || inDuration <= 0 || overlapMs <= 0) return null
        val end = (endMs ?: outDuration).coerceIn(1L, outDuration)
        val cue = incomingMs.coerceIn(0L, inDuration - 1L)
        val outgoingRate = if (endMs == null) 1f else mixRate(outRate)
        val incomingRate = if (endMs == null) 1f else mixRate(inRate)
        val length = if (endMs == null) {
            minOf((overlapMs * speed).toLong(), end / 2, (inDuration - cue) / 2)
        } else minOf(overlapMs, end, mixMaxOutgoing(inDuration - cue - 1L, outgoingRate, incomingRate))
        if (length < 100L) return null
        return MixBounds(end - length, end, cue, curve, eq, filter, outgoingRate, incomingRate, preservePitch,
            if (endMs == null) MixEffect.NONE else effect, if (endMs == null) MixLoop.NONE else loop,
            mixValidBeat(outBeatMs), mixValidBeat(inBeatMs))
    }
}

internal data class MixBounds(
    val start: Long, val end: Long, val cue: Long, val curve: MixCurve,
    val eq: MixEq = MixEq.NONE, val filter: MixFilter = MixFilter.NONE,
    val outRate: Float = 1f, val inRate: Float = 1f, val preservePitch: Boolean = true,
    val effect: MixEffect = MixEffect.NONE, val loop: MixLoop = MixLoop.NONE,
    val outBeatMs: Long = 0L, val inBeatMs: Long = 0L,
) {
    val length get() = end - start
    val ratio get() = mixSpeedRatio(outRate, inRate)
    val virtualIncomingLength get() = mixIncomingSpan(length, outRate, inRate)
    val loopMs get() = loop.span(inBeatMs).takeIf { it >= 100L && it * 2L <= length * ratio } ?: 0L
    val incomingLength get() = virtualIncomingLength - loopMs
    fun incomingOffset(virtualOffset: Double): Double =
        if (loopMs > 0L && virtualOffset >= loopMs) virtualOffset - loopMs else virtualOffset
    fun incomingPosition(outgoingPosition: Long): Long =
        cue + incomingOffset((outgoingPosition - start).coerceIn(0L, length) * ratio).roundToLong()
    fun loopDue(outgoingPosition: Long): Boolean =
        loopMs > 0L && (outgoingPosition - start) * ratio >= loopMs
    val barMs get() = outBeatMs * 4L
    val optionsFit get() = (loop == MixLoop.NONE || loopMs > 0L) &&
        (!curve.needsBar() || barMs in 1L..length)
    val playbackLengthMs get() = (length / outRate.toDouble()).roundToLong()
    fun fraction(position: Long) = ((position - start).toFloat() / length).coerceIn(0f, 1f)
    private fun ramp(t: Float, at: Float, width: Float = .04f) =
        ((t - at + width / 2) / width).coerceIn(0f, 1f)
    private fun rawGain(fraction: Float, incoming: Boolean): Float {
        val t = fraction.coerceIn(0f, 1f)
        return when (curve) {
            MixCurve.LINEAR -> if (incoming) t else 1f - t
            MixCurve.EQUAL_POWER -> if (incoming) sin(t * Math.PI / 2).toFloat() else cos(t * Math.PI / 2).toFloat()
            MixCurve.SMOOTH -> {
                val s = t * t * (3f - 2f * t)
                if (incoming) s else 1f - s
            }
            MixCurve.FADE_IN_CUT -> if (incoming) (t * 2f).coerceAtMost(1f) else 1f - ramp(t, .97f)
            MixCurve.CUT_IN_FADE -> if (incoming) ramp(t, .03f) else 1f - t
            MixCurve.CENTER_CUT -> if (incoming) ramp(t, .5f) else 1f - ramp(t, .5f)
            MixCurve.OVERLAP -> if (incoming) ramp(t, .03f) else 1f - ramp(t, .97f)
            MixCurve.FAST_OUT -> if (incoming) t else ((1f - t) / .20f).coerceAtMost(1f)
            MixCurve.BAR_FADE_CUT, MixCurve.BAR_OVERLAP_CUT -> {
                val barFraction = if (barMs > 0L) (barMs.toFloat() / length).coerceIn(.001f, 1f) else 1f
                val lastBar = 1f - barFraction
                val cutWidth = (20f / length).coerceIn(.001f, .10f)
                if (!incoming) ((1f - t) / cutWidth).coerceIn(0f, 1f)
                else if (curve == MixCurve.BAR_FADE_CUT) ((t - lastBar) / barFraction).coerceIn(0f, 1f)
                else ((t - lastBar) / cutWidth).coerceIn(0f, 1f)
            }
        }.coerceIn(0f, 1f)
    }
    fun gain(fraction: Float, incoming: Boolean): Float {
        val a = rawGain(fraction, false)
        val b = rawGain(fraction, true)
        val headroom = kotlin.math.sqrt(a * a + b * b).coerceAtLeast(1f)
        return (if (incoming) b else a) / headroom
    }
    fun tone(fraction: Float, incoming: Boolean): MixTone {
        val t = fraction.coerceIn(0f, 1f)
        val blend = if (incoming) t else 1f - t
        val band = when (eq) {
            MixEq.NONE -> 1f
            MixEq.THREE_BAND -> if (incoming) ramp(t, .62f, .70f) else 1f - ramp(t, .38f, .70f)
            else -> {
                val center = when (eq) {
                    MixEq.BASS_START -> .12f
                    MixEq.BASS_END -> .88f
                    else -> .5f
                }
                val x = ramp(t, center, .10f)
                if (incoming) x else 1f - x
            }
        }
        val filterAmount = if (incoming) 1f - t else t
        val useLowPass = filter == MixFilter.LOW_PASS_BOTH ||
            incoming && filter == MixFilter.LOW_PASS_IN || !incoming && filter == MixFilter.LOW_PASS_OUT
        val useHighPass = filter == MixFilter.HIGH_PASS_BOTH ||
            incoming && filter == MixFilter.HIGH_PASS_IN || !incoming && filter == MixFilter.HIGH_PASS_OUT
        val beat = (if (incoming) inBeatMs else outBeatMs).takeIf { it > 0L } ?: 500L
        val echo = effect == (if (incoming) MixEffect.ECHO_IN else MixEffect.ECHO_OUT)
        val pulse = effect == (if (incoming) MixEffect.PULSE_IN else MixEffect.PULSE_OUT)
        return MixTone(
            low = band,
            mid = if (eq == MixEq.THREE_BAND) blend else 1f,
            high = if (eq == MixEq.THREE_BAND) (if (incoming) ramp(t, .38f, .70f) else 1f - ramp(t, .62f, .70f)) else 1f,
            lp = if (useLowPass) 20_000f * (0.025f).pow(filterAmount) else 20_000f,
            hp = if (useHighPass) 20f * (200f).pow(filterAmount) else 0f,
            echoWet = if (echo) filterAmount * .65f else 0f,
            echoDelayMs = if (echo) (beat / 2L).coerceIn(80L, 600L) else 250L,
            pulseDepth = if (pulse) filterAmount * .8f else 0f,
            pulsePeriodMs = if (pulse) (beat / 2L).coerceIn(90L, 900L) else 250L,
        )
    }
}
