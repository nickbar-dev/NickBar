package com.example.nickbar

import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.pow

/** Cue points are in source milliseconds, never edits to the audio file. */
internal enum class MixCurve { LINEAR, EQUAL_POWER, SMOOTH, FADE_IN_CUT, CUT_IN_FADE, CENTER_CUT, OVERLAP }
internal enum class MixEq { NONE, BASS_START, BASS_CENTER, BASS_END, THREE_BAND }
internal enum class MixFilter { NONE, LOW_PASS_OUT, HIGH_PASS_OUT, LOW_PASS_IN, HIGH_PASS_IN, LOW_PASS_BOTH, HIGH_PASS_BOTH }
internal data class MixTone(
    val low: Float = 1f, val mid: Float = 1f, val high: Float = 1f,
    val lp: Float = 20_000f, val hp: Float = 0f,
) {
    companion object { val NEUTRAL = MixTone() }
}

internal data class MixPlan(
    val overlapMs: Long,
    val endMs: Long? = null,
    val incomingMs: Long = 0L,
    val curve: MixCurve = MixCurve.LINEAR,
    val eq: MixEq = MixEq.NONE,
    val filter: MixFilter = MixFilter.NONE,
    val outOctave: Int = 0, val inOctave: Int = 0,
) {
    fun bounds(outDuration: Long, inDuration: Long, speed: Float): MixBounds? {
        if (outDuration <= 0 || inDuration <= 0 || overlapMs <= 0) return null
        val end = (endMs ?: outDuration).coerceIn(1L, outDuration)
        val cue = incomingMs.coerceIn(0L, inDuration - 1L)
        val length = if (endMs == null) {
            minOf((overlapMs * speed).toLong(), end / 2, (inDuration - cue) / 2)
        } else minOf(overlapMs, end, inDuration - cue - 1L)
        if (length < 100L) return null
        return MixBounds(end - length, end, cue, curve, eq, filter)
    }
}

internal data class MixBounds(
    val start: Long, val end: Long, val cue: Long, val curve: MixCurve,
    val eq: MixEq = MixEq.NONE, val filter: MixFilter = MixFilter.NONE,
) {
    val length get() = end - start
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
        return MixTone(
            low = band,
            mid = if (eq == MixEq.THREE_BAND) blend else 1f,
            high = if (eq == MixEq.THREE_BAND) (if (incoming) ramp(t, .38f, .70f) else 1f - ramp(t, .62f, .70f)) else 1f,
            lp = if (useLowPass) 20_000f * (0.025f).pow(filterAmount) else 20_000f,
            hp = if (useHighPass) 20f * (200f).pow(filterAmount) else 0f,
        )
    }
}
