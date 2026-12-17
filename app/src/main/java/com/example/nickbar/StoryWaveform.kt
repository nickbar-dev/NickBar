package com.example.nickbar

import android.content.Context
import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.util.LruCache
import java.nio.ByteOrder
import kotlin.coroutines.coroutineContext
import kotlin.math.abs
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

private const val WAVEFORM_BINS = 224
private val cachedStoryWaveforms = LruCache<Pair<StoryLocalAudio, Int>, FloatArray>(8)

internal suspend fun readStoryWaveform(context: Context, track: StoryLocalAudio, binCount: Int = WAVEFORM_BINS): FloatArray? {
    val key = track.copy(startMs = 0, durationMs = 15_000) to binCount
    cachedStoryWaveforms.get(key)?.let { return it }
    return withTimeoutOrNull(30_000L) {
        withContext(Dispatchers.IO) {
            try {
                decodeStoryWaveform(context, track, binCount)?.also { cachedStoryWaveforms.put(key, it) }
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                null
            }
        }
    }
}

internal suspend fun decodeStoryWaveform(context: Context, track: StoryLocalAudio, binCount: Int,
    onFrame: ((Double, Float, Int) -> Unit)? = null): FloatArray? {
    val extractor = MediaExtractor()
    try {
        extractor.setDataSource(context, track.uri, null)
        val index = (0 until extractor.trackCount).firstOrNull {
            extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true
        } ?: return null
        val format = extractor.getTrackFormat(index)
        val mime = format.getString(MediaFormat.KEY_MIME) ?: return null
        extractor.selectTrack(index)
        val originUs = extractor.sampleTime.coerceAtLeast(0)
        val codec = MediaCodec.createDecoderByType(mime)
        try {
            codec.configure(format, null, null, 0)
            codec.start()
            val bins = FloatArray(binCount)
            val info = MediaCodec.BufferInfo()
            var sampleRate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            var channelCount = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
            var encoding = AudioFormat.ENCODING_PCM_16BIT
            var inputFinished = false
            var outputFinished = false
            var hasFrames = false
            val totalUs = track.totalMs * 1_000.0
            while (!outputFinished) {
                coroutineContext.ensureActive()
                if (!inputFinished) {
                    val input = codec.dequeueInputBuffer(0)
                    if (input >= 0) {
                        val buffer = checkNotNull(codec.getInputBuffer(input))
                        val bytes = extractor.readSampleData(buffer, 0)
                        if (bytes < 0) {
                            codec.queueInputBuffer(input, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputFinished = true
                        } else {
                            codec.queueInputBuffer(input, 0, bytes, extractor.sampleTime, 0)
                            extractor.advance()
                        }
                    }
                }
                val output = codec.dequeueOutputBuffer(info, 8_000L)
                if (output == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    val pcm = codec.outputFormat
                    sampleRate = pcm.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                    channelCount = pcm.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                    if (pcm.containsKey(MediaFormat.KEY_PCM_ENCODING)) encoding = pcm.getInteger(MediaFormat.KEY_PCM_ENCODING)
                } else if (output >= 0) {
                    try {
                        val bytesPerSample = when (encoding) {
                            AudioFormat.ENCODING_PCM_16BIT -> 2
                            AudioFormat.ENCODING_PCM_FLOAT, AudioFormat.ENCODING_PCM_32BIT -> 4
                            AudioFormat.ENCODING_PCM_8BIT -> 1
                            AudioFormat.ENCODING_PCM_24BIT_PACKED -> 3
                            else -> return null
                        }
                        val frameBytes = bytesPerSample * channelCount
                        val buffer = codec.getOutputBuffer(output)?.order(ByteOrder.LITTLE_ENDIAN)
                        if (buffer != null && frameBytes > 0 && sampleRate > 0 && info.size >= frameBytes &&
                            info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG == 0) {
                            val frames = info.size / frameBytes
                            val startUs = info.presentationTimeUs - originUs
                            for (frame in 0 until frames step 4) {
                                val timeUs = startUs + frame * (1_000_000.0 / sampleRate)
                                val bin = (timeUs / totalUs * bins.size).toInt().coerceIn(bins.indices)
                                val position = info.offset + frame * frameBytes
                                var mono = 0f
                                for (channel in 0 until channelCount) {
                                    val offset = position + channel * bytesPerSample
                                    val sample = when (encoding) {
                                        AudioFormat.ENCODING_PCM_FLOAT -> buffer.getFloat(offset)
                                        AudioFormat.ENCODING_PCM_32BIT -> buffer.getInt(offset) / 2_147_483_648f
                                        AudioFormat.ENCODING_PCM_24BIT_PACKED -> {
                                            val raw = (buffer.get(offset).toInt() and 255) or
                                                ((buffer.get(offset + 1).toInt() and 255) shl 8) or
                                                (buffer.get(offset + 2).toInt() shl 16)
                                            raw / 8_388_608f
                                        }
                                        AudioFormat.ENCODING_PCM_8BIT -> ((buffer.get(offset).toInt() and 255) - 128) / 128f
                                        else -> buffer.getShort(offset) / 32768f
                                    }
                                    if (sample.isFinite()) {
                                        bins[bin] = maxOf(bins[bin], abs(sample).coerceAtMost(1f))
                                        mono += sample.coerceIn(-1f, 1f)
                                    }
                                }
                                onFrame?.invoke(timeUs, mono / channelCount, sampleRate / 4)
                            }
                            hasFrames = true
                        }
                        outputFinished = info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0
                    } finally {
                        codec.releaseOutputBuffer(output, false)
                    }
                }
            }
            if (!hasFrames) return null
            val max = bins.maxOrNull()?.coerceAtLeast(0.04f) ?: 1f
            for (i in bins.indices) bins[i] /= max
            return bins
        } finally {
            codec.release()
        }
    } finally {
        extractor.release()
    }
}
