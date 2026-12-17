package com.example.nickbar

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Handler
import android.os.Looper
import androidx.media3.common.C
import androidx.media3.common.Player
import androidx.media3.common.util.BitmapLoader
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import com.google.common.util.concurrent.ListenableFuture
import com.google.common.util.concurrent.MoreExecutors
import java.util.concurrent.Callable
import java.util.concurrent.Executors

/**
 * Serviço que mantém a música tocando em segundo plano e cria a notificação
 * com anterior / play-pause / próxima (também usada na tela de bloqueio e no fone Bluetooth).
 */
@UnstableApi
class PlaybackService : MediaSessionService() {

    companion object {
        private var taskDismissed = false
        private var activeService: PlaybackService? = null

        fun onAppOpened() {
            taskDismissed = false
            activeService?.let { service -> service.session?.player?.let(service::pushPresence) }
        }
    }

    private var session: MediaSession? = null
    private val presenceHandler = Handler(Looper.getMainLooper())
    private val presenceHeartbeat = object : Runnable {
        override fun run() {
            session?.player?.let(::pushPresence)
            presenceHandler.postDelayed(this, 10_000L)
        }
    }
    private val presenceListener = object : Player.Listener {
        override fun onEvents(player: Player, events: Player.Events) {
            if (events.containsAny(
                    Player.EVENT_MEDIA_ITEM_TRANSITION,
                    Player.EVENT_MEDIA_METADATA_CHANGED,
                    Player.EVENT_IS_PLAYING_CHANGED,
                    Player.EVENT_POSITION_DISCONTINUITY,
                    Player.EVENT_PLAYBACK_STATE_CHANGED,
                    Player.EVENT_TRACKS_CHANGED,
                    Player.EVENT_PLAYBACK_PARAMETERS_CHANGED,
                )
            ) pushPresence(player)
        }
    }

    private fun pushPresence(p: Player) {
        if (taskDismissed || !p.isPlaying || p.mediaItemCount == 0) {
            DiscordPresence.clear()
            return
        }
        val md = p.mediaMetadata
        val dur = md.durationMs ?: p.duration.takeIf { it != C.TIME_UNSET } ?: 0L
        val extras = p.currentMediaItem?.mediaMetadata?.extras
        val format = extras?.getString("format").orEmpty()
        val kbps = extras?.getInt("bitrate", 0) ?: 0
        val rate = currentSampleRate(p)
        val audioInfo = listOf(
            format,
            if (rate > 0) "${rate}Hz" else "",
            if (kbps > 0) "$kbps kbps" else "",
        ).filter { it.isNotBlank() }.joinToString(" | ")   // ex.: FLAC | 44100Hz | 943 kbps

        DiscordPresence.update(
            p.currentMediaItem?.mediaId.orEmpty(),
            md.title?.toString(), md.artist?.toString(), md.albumTitle?.toString(),
            p.currentPosition, dur, p.playbackParameters.speed, audioInfo,
        )
    }

    /** Taxa de amostragem (Hz) da faixa que está tocando. */
    private fun currentSampleRate(p: Player): Int {
        for (g in p.currentTracks.groups) {
            if (g.type == C.TRACK_TYPE_AUDIO && g.isSelected) {
                for (i in 0 until g.length) {
                    if (g.isTrackSelected(i)) {
                        val sr = g.getTrackFormat(i).sampleRate
                        if (sr > 0) return sr
                    }
                }
            }
        }
        return PlayerHolder.player(this).audioFormat?.sampleRate?.takeIf { it > 0 } ?: 0
    }

    override fun onCreate() {
        super.onCreate()
        val openApp = PendingIntent.getActivity(
            this, 0,
            Intent(this, MainActivity::class.java).apply { flags = Intent.FLAG_ACTIVITY_SINGLE_TOP },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        PlayerHolder.player(this).addListener(presenceListener)
        session = MediaSession.Builder(this, PlayerHolder.player(this))
            .setBitmapLoader(CoverBitmapLoader(this))
            .setSessionActivity(openApp)
            .build()
        activeService = this
        session?.player?.let(::pushPresence)
        presenceHandler.postDelayed(presenceHeartbeat, 10_000L)
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = session

    // Deslizou o app da lista de recentes: se estiver pausado, encerra o serviço
    override fun onTaskRemoved(rootIntent: Intent?) {
        taskDismissed = true
        PlayerHolder.playbackPreferences.save()
        DiscordPresence.clear()
        val p = session?.player
        if (p == null || !p.isPlaying || p.mediaItemCount == 0) stopSelf()
    }

    override fun onDestroy() {
        presenceHandler.removeCallbacks(presenceHeartbeat)
        if (activeService === this) activeService = null
        PlayerHolder.player(this).removeListener(presenceListener)
        DiscordPresence.clear()
        session?.release()   // o player continua no PlayerHolder, só a sessão é liberada
        session = null
        super.onDestroy()
    }
}

/** Carrega a capa da música (embutida ou da pasta) pra notificação e tela de bloqueio. */
@UnstableApi
private class CoverBitmapLoader(private val context: Context) : BitmapLoader {
    private val executor = MoreExecutors.listeningDecorator(Executors.newSingleThreadExecutor())

    override fun supportsMimeType(mimeType: String): Boolean = true

    override fun decodeBitmap(data: ByteArray): ListenableFuture<Bitmap> =
        executor.submit(Callable<Bitmap> {
            BitmapFactory.decodeByteArray(data, 0, data.size)
                ?: throw IllegalStateException("imagem inválida")
        })

    override fun loadBitmap(uri: Uri): ListenableFuture<Bitmap> =
        executor.submit(Callable<Bitmap> {
            val bitmap = if (uri.scheme == "https") CoverLoader.loadOnline(uri, 512)
            else CoverLoader.loadUri(context, uri, 512)
            bitmap ?: throw IllegalStateException("sem capa")
        })
}
