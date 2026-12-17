package com.example.nickbar

import android.content.Context
import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.exp

/** Per-deck attenuating EQ and sweeps. No global equalizer settings are modified. */
@UnstableApi
internal class MixAudioProcessor : BaseAudioProcessor() {
    @Volatile var target = MixTone.NEUTRAL
    private var rate = 44100
    private var channels = 2
    private var encoding = C.ENCODING_PCM_16BIT
    private var lowState = FloatArray(2)
    private var midState = FloatArray(2)
    private var lpState = FloatArray(2)
    private var hpState = FloatArray(2)
    private var current = MixTone.NEUTRAL
    private var active = false

    override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
        if (inputAudioFormat.encoding !in listOf(C.ENCODING_PCM_16BIT, C.ENCODING_PCM_24BIT, C.ENCODING_PCM_FLOAT))
            return AudioProcessor.AudioFormat.NOT_SET
        rate = inputAudioFormat.sampleRate
        channels = inputAudioFormat.channelCount
        encoding = inputAudioFormat.encoding
        lowState = FloatArray(channels); midState = FloatArray(channels)
        lpState = FloatArray(channels); hpState = FloatArray(channels)
        return inputAudioFormat
    }

    override fun onFlush() {
        lowState.fill(0f); midState.fill(0f); lpState.fill(0f); hpState.fill(0f)
        current = target
        active = false
    }

    private fun coeff(hz: Float): Float = (1.0 - exp(-2.0 * Math.PI *
        hz.coerceIn(1f, rate * .45f) / rate)).toFloat()
    private fun read(b: ByteBuffer): Float = when (encoding) {
        C.ENCODING_PCM_16BIT -> b.short / 32768f
        C.ENCODING_PCM_24BIT -> ((b.get().toInt() and 255) or ((b.get().toInt() and 255) shl 8) or
            (b.get().toInt() shl 16)) / 8388608f
        else -> b.float
    }
    private fun write(b: ByteBuffer, v: Float) {
        val x = if (v.isFinite()) v.coerceIn(-1f, 1f) else 0f
        when (encoding) {
            C.ENCODING_PCM_16BIT -> b.putShort((x * 32768f).toInt().coerceIn(-32768, 32767).toShort())
            C.ENCODING_PCM_24BIT -> {
                val i = (x * 8388608f).toInt().coerceIn(-8388608, 8388607)
                b.put(i.toByte()); b.put((i shr 8).toByte()); b.put((i shr 16).toByte())
            }
            else -> b.putFloat(x)
        }
    }
    override fun queueInput(inputBuffer: ByteBuffer) {
        val bytes = inputBuffer.remaining()
        if (bytes == 0) return
        val out = replaceOutputBuffer(bytes).order(ByteOrder.LITTLE_ENDIAN)
        val next = target
        if (next == MixTone.NEUTRAL && current == MixTone.NEUTRAL) {
            active = false
            out.put(inputBuffer)
            out.flip()
            return
        }
        val view = inputBuffer.duplicate().order(ByteOrder.LITTLE_ENDIAN)
        val bps = when (encoding) { C.ENCODING_PCM_16BIT -> 2; C.ENCODING_PCM_24BIT -> 3; else -> 4 }
        val frames = bytes / (bps * channels)
        val lowC = coeff(180f); val highC = coeff(2500f)
        // Ramp coefficients between buffers, preventing clicks while automation changes.
        val oldLp = coeff(current.lp); val newLp = coeff(next.lp)
        val oldHp = coeff(current.hp.coerceAtLeast(5f)); val newHp = coeff(next.hp.coerceAtLeast(5f))
        val oldLPWet = if (current.lp >= 19999f) 0f else 1f
        val newLPWet = if (next.lp >= 19999f) 0f else 1f
        val oldHPWet = if (current.hp <= 20f) 0f else 1f
        val newHPWet = if (next.hp <= 20f) 0f else 1f
        for (f in 0 until frames) {
            val t = ((f + 1) / (rate * .012f)).coerceIn(0f, 1f)
            val lowGain = current.low + (next.low - current.low) * t
            val midGain = current.mid + (next.mid - current.mid) * t
            val highGain = current.high + (next.high - current.high) * t
            val lc = oldLp + (newLp - oldLp) * t
            val hc = oldHp + (newHp - oldHp) * t
            val lw = oldLPWet + (newLPWet - oldLPWet) * t
            val hw = oldHPWet + (newHPWet - oldHPWet) * t
            for (ch in 0 until channels) {
                val x = read(view).let { if (it.isFinite()) it else 0f }
                if (!active && f == 0) {
                    lowState[ch] = x; midState[ch] = x; lpState[ch] = x; hpState[ch] = x
                }
                lowState[ch] += lowC * (x - lowState[ch])
                midState[ch] += highC * (x - midState[ch])
                val eq = lowState[ch] * lowGain + (midState[ch] - lowState[ch]) * midGain +
                    (x - midState[ch]) * highGain
                lpState[ch] += lc * (eq - lpState[ch])
                val filtered = eq + (lpState[ch] - eq) * lw
                hpState[ch] += hc * (filtered - hpState[ch])
                write(out, filtered - hpState[ch] * hw)
            }
        }
        active = true
        // If a decoder produces a partial frame, keep its bytes rather than dropping them.
        out.put(view)
        inputBuffer.position(inputBuffer.limit())
        current = next
        out.flip()
    }
}

@UnstableApi
internal fun mixRenderers(context: Context, processor: MixAudioProcessor): DefaultRenderersFactory =
    object : DefaultRenderersFactory(context) {
        override fun buildAudioSink(context: Context, enableFloatOutput: Boolean,
            enableAudioTrackPlaybackParams: Boolean): AudioSink = DefaultAudioSink.Builder(context)
            .setAudioProcessors(arrayOf(processor)).build()
    }
