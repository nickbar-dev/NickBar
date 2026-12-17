package com.example.nickbar

import android.content.Context
import android.util.LruCache
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.math.*

internal data class MixBeatGrid(val bpm: Float, val phaseMs: Long, val confidence: Float) {
    val intervalMs: Double get() = 60_000.0 / bpm
    fun snap(position: Long): Long =
        (phaseMs + ((position - phaseMs) / intervalMs).roundToLong() * intervalMs).roundToLong()
    fun snapWithin(position: Long, min: Long, max: Long): Long {
        if (max <= min) return min
        val first = ceil((min - phaseMs) / intervalMs).toLong()
        val last = floor((max - phaseMs) / intervalMs).toLong()
        if (last < first) return position.coerceIn(min, max)
        val index = ((position - phaseMs) / intervalMs).roundToLong().coerceIn(first, last)
        return (phaseMs + index * intervalMs).roundToLong().coerceIn(min, max)
    }
    fun barLength(bars: Int): Long = (bars * 4 * intervalMs).roundToLong()
}
internal data class MixAnalysis(
    val peak: FloatArray, val bass: FloatArray, val mid: FloatArray, val treble: FloatArray,
    val grid: MixBeatGrid?,
)
private data class MixAnalysisKey(val uri: String, val size: Long, val duration: Long)
private val mixCache = LruCache<MixAnalysisKey, MixAnalysis>(12)
private const val BINS = 4096

internal suspend fun analyzeMixTrack(context: Context, track: Track): MixAnalysis? {
    if (track.isOnline || track.durationMs <= 0) return null
    val key = MixAnalysisKey(track.uri.toString(), track.sizeBytes, track.durationMs)
    mixCache.get(key)?.let { return it }
    return withTimeoutOrNull(65_000L) {
        withContext(Dispatchers.IO) {
            try {
                val analyzer = MixAnalyzer(track.durationMs)
                val wave = decodeStoryWaveform(context, StoryLocalAudio(track.uri, track.title,
                    track.artist, track.durationMs), BINS, analyzer::sample) ?: return@withContext null
                analyzer.finish(wave).also { mixCache.put(key, it) }
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { null }
        }
    }
}

private class MixAnalyzer(private val duration: Long) {
    private val low = FloatArray(BINS)
    private val mid = FloatArray(BINS)
    private val high = FloatArray(BINS)
    private val pulse = FloatArray((duration / 10L + 1).coerceIn(1L, 36_000L).toInt())
    private var rate = 0
    private var lowC = 0f; private var highC = 0f
    private var lo = 0f; private var upper = 0f
    fun sample(timeUs: Double, sample: Float, sampleRate: Int) {
        if (timeUs < 0 || sampleRate <= 0 || !sample.isFinite()) return
        if (sampleRate != rate) {
            rate = sampleRate
            fun coef(freq: Double) = (1.0 - exp(-2.0 * PI * minOf(freq, rate * .4) / rate)).toFloat()
            lowC = coef(180.0); highC = coef(2500.0)
        }
        lo += lowC * (sample - lo)
        upper += highC * (sample - upper)
        val m = upper - lo; val h = sample - upper
        val index = (timeUs / (duration * 1000.0) * BINS).toInt().coerceIn(0, BINS - 1)
        low[index] = maxOf(low[index], abs(lo))
        mid[index] = maxOf(mid[index], abs(m))
        high[index] = maxOf(high[index], abs(h))
        val frame = (timeUs / 10_000.0).toInt()
        if (frame in pulse.indices) pulse[frame] = maxOf(pulse[frame], abs(lo) + abs(m) * .28f + abs(h) * .12f)
    }
    fun finish(wave: FloatArray): MixAnalysis {
        val max = maxOf(low.maxOrNull() ?: 0f, mid.maxOrNull() ?: 0f, high.maxOrNull() ?: 0f, .04f)
        for (i in low.indices) { low[i] /= max; mid[i] /= max; high[i] /= max }
        return MixAnalysis(wave, low, mid, high, estimateBeatGrid(pulse))
    }
}

/** 10 ms onset envelope, normalized autocorrelation and phase fit.
 * Estimates a constant beat spacing, not musical meter or a verified downbeat. */
internal fun estimateBeatGrid(pulse: FloatArray): MixBeatGrid? {
    if (pulse.size < 800 || (pulse.maxOrNull() ?: 0f) < .015f) return null
    val onset = FloatArray(pulse.size)
    var average = 0f
    for (i in pulse.indices) {
        val v = sqrt(pulse[i].coerceAtLeast(0f))
        onset[i] = (v - average * 1.10f).coerceAtLeast(0f)
        average += .12f * (v - average)
    }
    val count = onset.count { it > .025f }
    if (count < 20) return null
    fun correlation(lag: Int): Float {
        var xy = 0.0; var xx = 0.0; var yy = 0.0
        for (i in lag until onset.size) {
            val a = onset[i].toDouble(); val b = onset[i - lag].toDouble()
            xy += a * b; xx += a * a; yy += b * b
        }
        return (xy / sqrt(xx * yy).coerceAtLeast(1e-9)).toFloat()
    }
    val scores = FloatArray(101)
    for (lag in 30..100) scores[lag] = correlation(lag)
    var best = 0; var score = 0f
    for (lag in 32..92) {
        // A gentle preference for typical dance tempos helps octave ambiguities.
        val weighted = scores[lag] * (if (lag in 40..68) 1.07f else 1f)
        if (weighted > score && scores[lag] >= scores[lag - 1] && scores[lag] >= scores[lag + 1]) {
            score = weighted; best = lag
        }
    }
    if (best == 0 || scores[best] < .28f) return null
    val left = scores[best - 1]; val center = scores[best]; val right = scores[best + 1]
    val denom = left - 2f * center + right
    val adjusted = best + if (abs(denom) > .0001f) (.5f * (left - right) / denom).coerceIn(-.5f, .5f) else 0f
    val bpm = 6000f / adjusted
    // Refine the fractional BPM against phase concentration over the whole onset
    // envelope, avoiding drift from rounding a beat to a 10 ms bucket.
    val phaseBins = 48
    val phase = FloatArray(phaseBins)
    val events = onset.indices.filter { onset[it] > .025f }
    val total = events.sumOf { onset[it].toDouble() }.toFloat().coerceAtLeast(.001f)
    var refined = bpm
    var bestPhase = 0
    var coherence = 0f
    for (step in -30..30) {
        val candidate = bpm + step * .05f
        if (candidate <= 0f) continue
        val lag = 6000.0 / candidate
        phase.fill(0f)
        for (i in events) {
            val x = i / lag
            val index = ((x - floor(x)) * phaseBins).toInt().coerceIn(0, phaseBins - 1)
            phase[index] += onset[i]
        }
        for (i in phase.indices) {
            var sum = 0f
            for (offset in -3..3) sum += phase[(i + offset + phaseBins) % phaseBins]
            val ratio = sum / total
            if (ratio > coherence) {
                coherence = ratio; bestPhase = i; refined = candidate
            }
        }
    }
    if (coherence < .24f) return null
    val phaseMs = ((bestPhase + .5) * 60_000.0 / refined / phaseBins).roundToLong()
    return MixBeatGrid(refined, phaseMs, minOf(center, coherence))
}
