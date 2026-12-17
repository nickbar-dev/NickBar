package com.example.nickbar

import android.content.Context
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink

/**
 * O player vive no processo (e não na tela), pra continuar tocando quando
 * a Activity fecha. A tela e o PlaybackService usam este mesmo ExoPlayer.
 */
@UnstableApi
object PlayerHolder {

    val spectrum = SpectrumAudioProcessor()
    internal val mixTone = MixAudioProcessor()

    /** true enquanto a tela "Tocando agora" (com o visualizador) está aberta. */
    @Volatile var visualizerShown = false

    /** false quando o app está em segundo plano (a tela para de atualizar posição etc.). */
    @Volatile var uiActive = true

    /** Aleatório ligado e a ordem original da fila (pra desligar o aleatório depois). */
    @Volatile var shuffleOn = false
    @Volatile var originalOrder: List<Track> = emptyList()

    @Volatile private var instance: ExoPlayer? = null

    fun player(context: Context): ExoPlayer =
        instance ?: synchronized(this) {
            instance ?: build(context.applicationContext).also { instance = it }
        }

    internal lateinit var playbackPreferences: PlaybackPreferences
        private set

    internal lateinit var listeningHistory: ListeningHistory
        private set

    internal lateinit var equalizer: NickEqualizer
        private set

    private fun build(app: Context): ExoPlayer {
        val renderers = object : DefaultRenderersFactory(app) {
            override fun buildAudioSink(
                context: Context,
                enableFloatOutput: Boolean,
                enableAudioTrackPlaybackParams: Boolean,
            ): AudioSink = DefaultAudioSink.Builder(context)
                .setAudioProcessors(arrayOf(mixTone, spectrum))
                .build()
        }
        val attrs = AudioAttributes.Builder()
            .setUsage(C.USAGE_MEDIA)
            .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
            .build()
        return ExoPlayer.Builder(app, renderers)
            .setAudioAttributes(attrs, true)       // respeita ligações e outros apps
            .setHandleAudioBecomingNoisy(true)     // pausa se tirar o fone
            .setWakeMode(C.WAKE_MODE_LOCAL)        // CPU acordada com a tela apagada
            .build()
            .also {
                equalizer = NickEqualizer(app, it)
                listeningHistory = ListeningHistory(app)
                playbackPreferences = PlaybackPreferences(app, it)
            }
    }
}
