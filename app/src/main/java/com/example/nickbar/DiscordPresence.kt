package com.example.nickbar

import android.app.Activity
import android.content.Context
import android.os.SystemClock
import android.util.Log
import androidx.compose.runtime.mutableStateOf
import java.util.concurrent.Executors
import java.util.concurrent.Future
import java.util.concurrent.TimeUnit

/**
 * Rich presence do Discord ("Ouvindo NickBar").
 * Só funciona se o SDK estiver em app/libs/discord_partner_sdk.aar e o APPLICATION_ID abaixo
 * estiver preenchido. Sem isso, tudo aqui vira "não faz nada" e o app roda normal.
 */
object DiscordPresence {

    /** >>> Cole aqui o Application ID da tua aplicação "NickBar" no portal do Discord. <<< */
    const val APPLICATION_ID = 1575477229939458138L

    private const val TAG = "DiscordPresence"
    private const val COVER_PREF = "show_discord_cover"
    private val coverPreference = mutableStateOf(false)
    val showCover: Boolean get() = coverPreference.value
    @Volatile private var coversEnabled = false
    private const val UPDATE_PENDING = -1L
    private const val UPDATE_TIMEOUT_MS = 15_000L
    private const val REFRESH_MS = 60_000L
    private const val INITIAL_RETRY_DELAY_MS = 2_000L
    private const val MAX_RETRY_DELAY_MS = 60_000L

    // todas as chamadas nativas rodam nesta única thread
    private val exec = Executors.newSingleThreadScheduledExecutor()
    private val coverExecutor = Executors.newSingleThreadExecutor()
    private data class CachedCover(val cover: DiscordCover?, val expiresAt: Long)
    private val coverCache = LinkedHashMap<DiscordCoverKey, CachedCover>(64, 0.75f, true)
    private var coverKey: DiscordCoverKey? = null
    private var cover: DiscordCover? = null
    private var coverJob: Future<*>? = null
    private var coverGeneration = 0L

    // Acessados apenas pela thread do executor.
    private var confirmed: Snapshot? = null
    private var pending: Snapshot? = null
    private var requestId = 0L
    private var sentAtMs = 0L
    private var retryAtMs = 0L
    private var retryDelayMs = INITIAL_RETRY_DELAY_MS
    private var hasActivity = false
    private var ready = false
    private var confirmedAtMs = 0L
    private var consecutiveFailures = 0

    @Volatile private var started = false

    private data class Snapshot(
        val mediaId: String,
        val title: String,
        val state: String,
        val start: Long,
        val end: Long,
        val audioInfo: String,
        val coverKey: DiscordCoverKey?,
        val cover: DiscordCover? = null,
    )

    @Volatile private var latest: Snapshot? = null

    private external fun nativeInit(appId: Long)
    private external fun nativeClear()
    private external fun nativeReset()
    private external fun nativeRunCallbacks()
    private external fun nativeUpdateResult(): Long
    private external fun nativeUpdate(
        id: Long, title: String, state: String, startSec: Long, endSec: Long,
        imageText: String, imageUrl: String, imageSource: String,
    )

    fun setShowCover(context: Context, enabled: Boolean) {
        context.getSharedPreferences(TAG, Context.MODE_PRIVATE).edit().putBoolean(COVER_PREF, enabled).apply()
        coverPreference.value = enabled
        coversEnabled = enabled
    }

    fun init(activity: Activity) {
        if (APPLICATION_ID == 0L || started) return
        coversEnabled = activity.getSharedPreferences(TAG, Context.MODE_PRIVATE).getBoolean(COVER_PREF, false)
        coverPreference.value = coversEnabled
        try {
            // o SDK precisa conhecer uma Activity (chamado por reflexão pra compilar sem o .aar)
            Class.forName("com.discord.socialsdk.DiscordSocialSdkInit")
                .methods.first { it.name == "setEngineActivity" }
                .invoke(null, activity)
            System.loadLibrary("nickbar_discord")
            started = true
            exec.scheduleWithFixedDelay({
                try {
                    nativeRunCallbacks()
                    syncPresence()
                } catch (t: Throwable) {
                    Log.w(TAG, "Falha ao sincronizar a presença", t)
                }
            }, 300, 250, TimeUnit.MILLISECONDS)
        } catch (t: Throwable) {
            Log.i(TAG, "Discord desligado (SDK ausente ou erro): ${t.message}")
        }
    }

    fun update(
        mediaId: String,
        title: String?,
        artist: String?,
        album: String?,
        positionMs: Long,
        durationMs: Long,
        speed: Float,
        audioInfo: String,
    ) {
        if (title.isNullOrBlank()) {
            clear()
            return
        }
        val a = artist?.takeIf { it.isNotBlank() && !it.startsWith("Artista desconhecido") }
        val al = album?.takeIf { it.isNotBlank() && !it.startsWith("Álbum desconhecido") }
        val state = listOfNotNull(a, al).joinToString(": ")
        val now = System.currentTimeMillis()
        val rate = speed.takeIf { it.isFinite() && it > 0f }?.toDouble() ?: 1.0
        val start = (now - (positionMs.coerceAtLeast(0) / rate).toLong()) / 1000
        val end = if (durationMs > 0) {
            (now + ((durationMs - positionMs).coerceAtLeast(0) / rate).toLong()) / 1000
        } else 0L

        val key = a?.takeIf { it.length <= 160 && title.length <= 160 }?.let {
            DiscordCoverKey(title.trim(), it.trim(), al?.trim()?.takeIf { name -> name.length <= 160 })
        }
        // Preserve the original clock between heartbeat updates, but not after a seek or track change.
        val previous = latest
        val stable = previous?.takeIf {
            it.mediaId == mediaId && kotlin.math.abs(it.start - start) <= 1 &&
                kotlin.math.abs(it.end - end) <= 1
        }
        latest = Snapshot(mediaId, title, state, stable?.start ?: start, stable?.end ?: end, audioInfo, key)
    }

    /** Limpa a atividade e invalida atualizações pendentes. */
    fun clear() {
        latest = null
    }

    // Called on the SDK executor. Network requests run on coverExecutor.
    private fun updateCover(key: DiscordCoverKey?) {
        if (key == coverKey) return
        val generation = ++coverGeneration
        coverJob?.cancel(true)
        coverKey = key
        cover = null
        if (key == null) return
        val cached = coverCache[key]
        if (cached != null && cached.expiresAt > SystemClock.elapsedRealtime()) {
            cover = cached.cover
            return
        }
        coverJob = coverExecutor.submit {
            val result = try {
                DiscordCoverLookup.find(key)
            } catch (_: InterruptedException) {
                return@submit
            } catch (error: Exception) {
                Log.d(TAG, "Catálogo de capas indisponível", error)
                null
            }
            if (Thread.currentThread().isInterrupted) return@submit
            exec.execute {
                if (generation != coverGeneration || !coversEnabled || latest?.coverKey != key) return@execute
                val ttl = if (result == null) TimeUnit.MINUTES.toMillis(5) else TimeUnit.HOURS.toMillis(12)
                coverCache[key] = CachedCover(result, SystemClock.elapsedRealtime() + ttl)
                if (coverCache.size > 96) coverCache.remove(coverCache.keys.first())
                cover = result
            }
        }
    }

    // sempre chamado na thread "exec"
    private fun syncPresence() {
        val current = latest
        updateCover(current?.coverKey?.takeIf { coversEnabled })
        if (current == null) {
            if (hasActivity) nativeClear()
            hasActivity = false
            confirmed = null
            pending = null
            confirmedAtMs = 0L
            consecutiveFailures = 0
            return
        }

        val desired = current.copy(cover = cover)
        val now = SystemClock.elapsedRealtime()
        pending?.let { sent ->
            val result = nativeUpdateResult()
            if (result == UPDATE_PENDING && now - sentAtMs < UPDATE_TIMEOUT_MS) return
            pending = null
            if (result == 0L) {
                confirmed = sent
                confirmedAtMs = now
                consecutiveFailures = 0
                retryAtMs = 0L
                retryDelayMs = INITIAL_RETRY_DELAY_MS
                Log.d(TAG, "Presença confirmada pelo SDK")
            } else {
                if (result == UPDATE_PENDING) Log.w(TAG, "Sem resposta ao atualizar a presença")
                confirmed = null
                consecutiveFailures++
                // Recreate a stalled client rather than keeping the same dead session forever.
                if (result == UPDATE_PENDING || consecutiveFailures >= 3) {
                    nativeReset()
                    ready = false
                    consecutiveFailures = 0
                }
                retryAtMs = now + maxOf(retryDelayMs, result)
                retryDelayMs = (retryDelayMs * 2).coerceAtMost(MAX_RETRY_DELAY_MS)
            }
        }

        if (now < retryAtMs || (desired == confirmed && now - confirmedAtMs < REFRESH_MS)) return
        if (!ready) {
            nativeInit(APPLICATION_ID)
            ready = true
        }
        nativeUpdate(
            ++requestId, desired.title, desired.state, desired.start, desired.end, desired.audioInfo,
            desired.cover?.image.orEmpty(), desired.cover?.source.orEmpty(),
        )
        pending = desired
        sentAtMs = now
        hasActivity = true
    }
}
