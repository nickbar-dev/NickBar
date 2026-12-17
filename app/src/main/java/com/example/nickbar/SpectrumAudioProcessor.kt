package com.example.nickbar

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.ConcurrentLinkedQueue
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.log10
import kotlin.math.log2
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sqrt

/**
 * Fica no meio da cadeia de áudio do ExoPlayer: o ReplayGain é aplicado quando habilitado,
 * mas uma cópia mono vai pra FFT e vira colunas de pixels (o espectrograma).
 * Não precisa de permissão de microfone.
 */
/** Coluna do espectrograma com o instante em que foi calculada. */
class TimedColumn(val t: Long, val pixels: IntArray, val intervalNs: Long)

/** Níveis das barras com o instante em que foram calculados. */
class TimedBars(
    val t: Long,
    val levels: FloatArray,
    val peakBins: IntArray,
    val peakDbfs: FloatArray,
    val sampleRate: Int,
)

@UnstableApi
class SpectrumAudioProcessor : BaseAudioProcessor() {

    companion object {
        const val FFT_SIZE = 4096
        const val HOP = 1024          // ~43 colunas/s a 44.1 kHz; mais espaçado em Hi-Res
        const val ROWS = 256          // altura do espectrograma
        const val BARS = 48           // número de barras do analisador
        private const val MAX_QUEUE = 240
        private const val DB_FLOOR = -90f
        private const val BAR_MIN_HZ = 40f

        internal fun barFrequency(position: Float, sampleRate: Int): Float {
            val upperHz = min(16000f, sampleRate / 2f)
            return BAR_MIN_HZ * (upperHz / BAR_MIN_HZ).pow(position / BARS)
        }

        val PALETTE: IntArray = buildPalette()

        private fun buildPalette(): IntArray {
            val stops = listOf(
                0.00f to 0xFF05020A.toInt(),
                0.25f to 0xFF2A0B5E.toInt(),
                0.50f to 0xFF7B2CBF.toInt(),
                0.75f to 0xFFE0409A.toInt(),
                0.90f to 0xFFFFA45C.toInt(),
                1.00f to 0xFFFFF3E0.toInt(),
            )
            return IntArray(256) { i ->
                val t = i / 255f
                var k = 0
                while (k < stops.size - 2 && t > stops[k + 1].first) k++
                val (t0, c0) = stops[k]
                val (t1, c1) = stops[k + 1]
                val f = ((t - t0) / (t1 - t0)).coerceIn(0f, 1f)
                fun ch(shift: Int): Int {
                    val a = (c0 shr shift) and 0xFF
                    val b = (c1 shr shift) and 0xFF
                    return (a + (b - a) * f).toInt()
                }
                (0xFF shl 24) or (ch(16) shl 16) or (ch(8) shl 8) or ch(0)
            }
        }
    }

    /** Colunas prontas (ARGB, de cima pra baixo) esperando a UI desenhar. */
    val columns = ConcurrentLinkedQueue<TimedColumn>()

    /** true = frequência em escala logarítmica, false = linear (bom pra ver corte de FLAC/MP3). */
    @Volatile var logScale = true

    /** A tela liga/desliga isso: com o app em segundo plano não gasta CPU com FFT. */
    @Volatile var enabled = true
    @Volatile var playbackGain = 1f

    /** Qual visual está em uso: só ele é calculado (economiza CPU). */
    @Volatile var wantBars = true
    @Volatile var wantSpectrogram = false

    /** Quadros das barras (níveis 0..1, graves à esquerda). */
    val barFrames = ConcurrentLinkedQueue<TimedBars>()

    /** A UI só desenha um quadro depois de passar este tempo (compensa o atraso do buffer de áudio). */
    @Volatile var delayMs = 300

    private val fft = Fft(FFT_SIZE)
    private val window = FloatArray(FFT_SIZE) { (0.5 - 0.5 * cos(2.0 * PI * it / (FFT_SIZE - 1))).toFloat() }
    private val ring = FloatArray(FFT_SIZE)
    private val re = FloatArray(FFT_SIZE)
    private val im = FloatArray(FFT_SIZE)
    private var ringPos = 0
    private var sinceLast = 0

    private var sampleRate = 44100
    private var hopSamples = HOP
    private var channels = 2
    private var encoding = C.ENCODING_PCM_16BIT

    override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
        return when (inputAudioFormat.encoding) {
            C.ENCODING_PCM_16BIT, C.ENCODING_PCM_24BIT, C.ENCODING_PCM_FLOAT -> {
                sampleRate = inputAudioFormat.sampleRate
                // Avoid doing 90–180 FFTs/s on 96/192 kHz files. Keep the
                // original FFT length/resolution; only the update cadence changes.
                hopSamples = maxOf(HOP, sampleRate / 48)
                channels = inputAudioFormat.channelCount
                encoding = inputAudioFormat.encoding
                inputAudioFormat
            }
            // outros formatos: processador fica desligado, o áudio toca normal
            else -> AudioProcessor.AudioFormat.NOT_SET
        }
    }

    override fun onFlush() {
        columns.clear()
        barFrames.clear()
        ring.fill(0f)
        ringPos = 0
        sinceLast = 0
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val remaining = inputBuffer.remaining()
        if (remaining == 0) return

        val view = inputBuffer.duplicate().order(ByteOrder.LITTLE_ENDIAN)
        val bytesPerSample = when (encoding) {
            C.ENCODING_PCM_16BIT -> 2
            C.ENCODING_PCM_24BIT -> 3
            else -> 4
        }
        val frames = remaining / (bytesPerSample * channels)
        val gain = playbackGain
        val analyze = enabled && (wantBars || wantSpectrogram)
        val out = replaceOutputBuffer(remaining).order(ByteOrder.LITTLE_ENDIAN)
        if (gain == 1f) {
            if (analyze) repeat(frames) {
                var sum = 0f
                repeat(channels) { sum += readSample(view) }
                pushSample(sum / channels)
            }
            out.put(inputBuffer)
        } else {
            repeat(frames) {
                var sum = 0f
                repeat(channels) {
                    val sample = (readSample(view) * gain).coerceIn(-1f, 1f)
                    writeSample(out, sample)
                    sum += sample
                }
                if (analyze) pushSample(sum / channels)
            }
            out.put(view)
            inputBuffer.position(inputBuffer.limit())
        }
        out.flip()
    }

    private fun writeSample(buffer: ByteBuffer, sample: Float) {
        when (encoding) {
            C.ENCODING_PCM_16BIT ->
                buffer.putShort((sample * 32768f).toInt().coerceIn(-32768, 32767).toShort())
            C.ENCODING_PCM_24BIT -> {
                val value = (sample * 8388608f).toInt().coerceIn(-8388608, 8388607)
                buffer.put(value.toByte())
                buffer.put((value shr 8).toByte())
                buffer.put((value shr 16).toByte())
            }
            else -> buffer.putFloat(sample)
        }
    }

    private fun readSample(b: ByteBuffer): Float = when (encoding) {
        C.ENCODING_PCM_16BIT -> b.short / 32768f
        C.ENCODING_PCM_24BIT -> {
            val v = (b.get().toInt() and 0xFF) or
                ((b.get().toInt() and 0xFF) shl 8) or
                (b.get().toInt() shl 16)
            v / 8388608f
        }
        else -> b.float
    }

    private fun pushSample(s: Float) {
        ring[ringPos] = s
        ringPos = (ringPos + 1) % FFT_SIZE
        if (++sinceLast >= hopSamples) {
            sinceLast = 0
            analyze()
        }
    }

    private fun freqAt(t: Float, nyquist: Float, log: Boolean): Float =
        if (log) {
            val minHz = 30f
            minHz * (nyquist / minHz).pow(t)
        } else nyquist * t

    private val power = FloatArray(FFT_SIZE / 2)
    private val rowLo = IntArray(ROWS)
    private val rowHi = IntArray(ROWS)
    private var mappedRate = -1
    private var mappedLog = false

    // The frequency-to-bin mapping is constant until the sample rate or
    // logarithmic scale changes. Do not evaluate hundreds of powers per FFT.
    private fun mapSpectrogramRows(nyquist: Float, binHz: Float, half: Int, log: Boolean) {
        if (mappedRate == sampleRate && mappedLog == log) return
        for (r in 0 until ROWS) {
            rowLo[r] = (freqAt(r / ROWS.toFloat(), nyquist, log) / binHz).toInt().coerceIn(0, half - 1)
            rowHi[r] = (freqAt((r + 1) / ROWS.toFloat(), nyquist, log) / binHz).toInt().coerceIn(rowLo[r], half - 1)
        }
        mappedRate = sampleRate
        mappedLog = log
    }

    private fun analyze() {
        for (i in 0 until FFT_SIZE) {
            re[i] = ring[(ringPos + i) % FFT_SIZE] * window[i]
            im[i] = 0f
        }
        fft.transform(re, im)

        val half = FFT_SIZE / 2
        val nyquist = sampleRate / 2f
        val binHz = nyquist / half
        val norm = 4f / FFT_SIZE   // sinusoide em fundo de escala = 0 dB
        for (k in 0 until half) power[k] = re[k] * re[k] + im[k] * im[k]
        val nowNs = System.nanoTime()

        // --- espectrograma: uma coluna de pixels ---
        if (wantSpectrogram) {
            mapSpectrogramRows(nyquist, binHz, half, logScale)
            val col = IntArray(ROWS)
            for (r in 0 until ROWS) {
                var peak = 0f
                for (k in rowLo[r]..rowHi[r]) peak = max(peak, power[k])
                val db = 20f * log10(sqrt(peak) * norm + 1e-9f)
                val level = ((db - DB_FLOOR) / -DB_FLOOR).coerceIn(0f, 1f)
                col[ROWS - 1 - r] = PALETTE[(level * 255).toInt()]   // grave embaixo, agudo em cima
            }
            val interval = hopSamples.toLong() * 1_000_000_000L / sampleRate.coerceAtLeast(1)
            columns.add(TimedColumn(nowNs, col, interval))
            while (columns.size > MAX_QUEUE) columns.poll()
        }

        // --- barras: 48 faixas em escala log, de 40 Hz a 16 kHz ---
        if (wantBars) {
            val out = FloatArray(BARS)
            val peakBins = IntArray(BARS)
            val peakDbfs = FloatArray(BARS)
            for (b in 0 until BARS) {
                val f0 = barFrequency(b.toFloat(), sampleRate)
                val f1 = barFrequency(b + 1f, sampleRate)
                val lo = (f0 / binHz).toInt().coerceIn(1, half - 1)
                val hi = (f1 / binHz).toInt().coerceIn(lo, half - 1)
                var peakBin = lo
                for (k in lo + 1..hi) {
                    if (power[k] > power[peakBin]) peakBin = k
                }
                peakBins[b] = peakBin
                val dbfs = 20f * log10(sqrt(power[peakBin]) * norm + 1e-9f)
                peakDbfs[b] = dbfs
                val centre = sqrt(f0 * f1)
                // +3 dB/oitava compensa o fato de a música ter menos energia nos agudos
                val db = dbfs + 3f * log2(centre / 500f)
                out[b] = ((db + 75f) / 70f).coerceIn(0f, 1f)
            }
            barFrames.add(TimedBars(nowNs, out, peakBins, peakDbfs, sampleRate))
            while (barFrames.size > MAX_QUEUE) barFrames.poll()
        }
    }
}
