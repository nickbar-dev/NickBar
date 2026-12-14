package com.example.nickbar

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.SystemClock
import android.util.Base64
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.IOException
import java.net.URL
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.UUID
import javax.net.ssl.HttpsURLConnection

internal object RankingAccount {
    private const val CALLBACK = "com.example.nickbar://ranking-auth/callback"
    private val scope = CoroutineScope(Dispatchers.Main)
    private val refreshLock = Mutex()
    private var vault: RankingSessionVault? = null
    private var pending: Login? = null
    private var session: Session? = null
    private var profileRequest: Job? = null
    private var participation = Any()

    private class Login(val verifier: String, val deadline: Long)
    private class Session(
        var refresh: String,
        var access: String = "",
        var expiresAt: Long = 0,
    )
    private class RequestError(val status: Int, val apiCode: String? = null) : IOException()

    var profile by mutableStateOf<RankingProfile?>(null)
        private set
    var enabled by mutableStateOf(false)
        private set
    var signedIn by mutableStateOf(false)
        private set
    var deletionPending by mutableStateOf(false)
        private set
    var signingIn by mutableStateOf(false)
        private set
    var signInError by mutableStateOf<Int?>(null)
        private set
    var signInHttpStatus by mutableStateOf<Int?>(null)
        private set
    var lastRecorded by mutableStateOf<Long?>(null)
        private set
    val configured: Boolean get() = BuildConfig.RANKING_URL.isNotEmpty() &&
        BuildConfig.RANKING_AUTH_URL.isNotEmpty() && BuildConfig.RANKING_AUTH_KEY.isNotEmpty()

    fun restore(context: Context) {
        if (!configured || vault != null) return
        val storage = RankingSessionVault(context.applicationContext)
        vault = storage
        val saved = storage.load() ?: return
        session = Session(saved.getString("refresh"))
        profile = saved.optJSONObject("profile")?.let { RankingProfile.restore(it) }
        deletionPending = saved.optBoolean("deletionPending")
        signedIn = true
        enabled = saved.optBoolean("enabled") && !deletionPending
    }

    fun beginSignIn(context: Context) {
        if (!configured || signingIn) return
        signInError = null
        signInHttpStatus = null
        val verifier = base64(ByteArray(48).also { SecureRandom().nextBytes(it) })
        val challenge = base64(MessageDigest.getInstance("SHA-256").digest(verifier.toByteArray(Charsets.US_ASCII)))
        pending = Login(verifier, SystemClock.elapsedRealtime() + 10 * 60_000)
        val url = Uri.parse(BuildConfig.RANKING_AUTH_URL + "/auth/v1/authorize").buildUpon()
            .appendQueryParameter("provider", "discord")
            .appendQueryParameter("redirect_to", CALLBACK)
            .appendQueryParameter("code_challenge", challenge)
            .appendQueryParameter("code_challenge_method", "s256")
            .build()
        try {
            context.startActivity(Intent(Intent.ACTION_VIEW, url))
        } catch (_: RuntimeException) {
            pending = null
            signInError = R.string.nb_rank_browser_error
        }
    }

    fun handleCallback(uri: Uri?) {
        if (uri == null || uri.scheme != "com.example.nickbar" || uri.host != "ranking-auth" || uri.path != "/callback") return
        val login = pending ?: return
        pending = null
        val code = uri.getQueryParameter("code")
        if (code.isNullOrBlank() || code.length > 512 || SystemClock.elapsedRealtime() >= login.deadline) {
            signInError = R.string.nb_rank_callback_error
            return
        }
        signingIn = true
        scope.launch {
            var errorMessage = R.string.nb_rank_session_error
            try {
                val data = auth("/token?grant_type=pkce", JSONObject()
                    .put("auth_code", code).put("code_verifier", login.verifier))
                val next = Session("").also { installTokens(it, data) }
                errorMessage = R.string.nb_rank_account_error
                val account = request(BuildConfig.RANKING_URL + "/api/account", "GET", token = next.access)
                deletionPending = account.optBoolean("deletionPending")
                enabled = false
                session = next
                profile = data.optJSONObject("user")?.let { RankingProfile.fromUser(it) }
                persist()
                signedIn = true
                (data.opt("provider_token") as? String)?.takeIf { it.isNotBlank() }?.let { token ->
                    fetchDiscordProfile(next, token)
                }
            } catch (error: RequestError) {
                clearLocal()
                signInError = if (errorMessage == R.string.nb_rank_account_error) {
                    when (error.apiCode) {
                        "beta_access_denied" -> R.string.nb_rank_beta_denied
                        "auth_not_configured" -> R.string.nb_rank_worker_auth_config
                        "auth_unavailable" -> R.string.nb_rank_worker_auth_unavailable
                        "ranking_storage_unavailable" -> R.string.nb_rank_worker_storage_unavailable
                        else -> errorMessage
                    }
                } else {
                    errorMessage
                }
                signInHttpStatus = error.status
            } catch (_: IOException) {
                clearLocal()
                signInError = errorMessage
            } catch (_: org.json.JSONException) {
                clearLocal()
                signInError = errorMessage
            } finally {
                signingIn = false
            }
        }
    }

    private fun base64(bytes: ByteArray): String =
        Base64.encodeToString(bytes, Base64.URL_SAFE or Base64.NO_PADDING or Base64.NO_WRAP)

    fun captureParticipation(): Any? = participation.takeIf { enabled && session != null }

    fun setParticipationEnabled(value: Boolean) {
        participation = Any()
        enabled = value && session != null && !deletionPending
        persist()
    }

    fun signOut() {
        val access = session?.access.orEmpty()
        clearLocal()
        if (access.isNotEmpty()) {
            scope.launch {
                try {
                    request(BuildConfig.RANKING_AUTH_URL + "/auth/v1/logout?scope=local", "POST",
                        token = access, apiKey = BuildConfig.RANKING_AUTH_KEY)
                } catch (_: IOException) {
                    // A sessão local já foi removida.
                }
            }
        }
    }

    private fun clearLocal() {
        pending = null
        participation = Any()
        session = null
        profile = null
        enabled = false
        signedIn = false
        deletionPending = false
        lastRecorded = null
        vault?.clear()
    }

    private fun persist() {
        val current = session ?: return
        vault?.save(JSONObject().put("refresh", current.refresh).put("enabled", enabled)
            .put("deletionPending", deletionPending).put("profile", profile?.saved()))
    }

    private fun installTokens(current: Session, data: JSONObject) {
        current.access = data.getString("access_token")
        current.refresh = data.getString("refresh_token")
        current.expiresAt = SystemClock.elapsedRealtime() + data.getLong("expires_in").coerceIn(1, 86_400) * 1000
    }

    private suspend fun tokenFor(current: Session): String = refreshLock.withLock {
        if (session !== current) throw RequestError(401)
        if (current.access.isNotEmpty() && SystemClock.elapsedRealtime() + 30_000 < current.expiresAt) {
            return@withLock current.access
        }
        try {
            val data = auth("/token?grant_type=refresh_token", JSONObject().put("refresh_token", current.refresh))
            if (session !== current) throw RequestError(401)
            installTokens(current, data)
            if (profile == null) profile = data.optJSONObject("user")?.let { RankingProfile.fromUser(it) }
            persist()
            current.access
        } catch (error: RequestError) {
            if (error.status in listOf(400, 401, 403) && session === current) clearLocal()
            throw error
        } catch (error: org.json.JSONException) {
            throw IOException("Invalid session response", error)
        }
    }

    private fun fetchDiscordProfile(current: Session, providerToken: String) {
        scope.launch {
            try {
                // O token do Discord é usado nesta consulta e não é salvo na sessão do app.
                val user = request("https://discord.com/api/v10/users/@me", "GET", token = providerToken)
                if (session === current) {
                    profile = RankingProfile.fromDiscord(user, profile?.avatar) ?: profile
                    persist()
                }
            } catch (_: IOException) {
                // O perfil do Supabase continua disponível se a consulta ao Discord falhar.
            } catch (_: IllegalArgumentException) {
                // Resposta acima do limite dos dados de perfil.
            }
        }
    }

    fun restoreProfile() {
        if (profile != null || deletionPending || profileRequest?.isActive == true) return
        val current = session ?: return
        profileRequest = scope.launch {
            try {
                val token = tokenFor(current)
                if (session !== current || profile != null) return@launch
                val user = request(BuildConfig.RANKING_AUTH_URL + "/auth/v1/user", "GET",
                    token = token, apiKey = BuildConfig.RANKING_AUTH_KEY)
                if (session === current) {
                    profile = RankingProfile.fromUser(user)
                    persist()
                }
            } catch (_: IOException) {
                // O cartão ainda pode exibir o ícone do Discord se o perfil estiver indisponível.
            }
        }
    }

    suspend fun storyAccess(): StoryAccess {
        val response = storyAccountRequest("/api/community/account", "GET")
        val entries = response.getJSONArray("ownStories")
        val accountKey = response.getString("accountKey")
        require(accountKey.matches(Regex("[a-f0-9-]{36}")))
        return StoryAccess(accountKey, response.getBoolean("admin"), response.getBoolean("canPublish"),
            List(entries.length()) { entries.getString(it) }.toSet())
    }

    suspend fun publishOfficialStory(cards: List<StoryCard>, audio: StoryAudioUpload?) {
        val body = JSONObject().put("cards", org.json.JSONArray().apply {
            cards.forEach { card -> put(JSONObject().put("text", card.text).put("image", card.image)) }
        })
        if (audio != null) body.put("audio", audio.json())
        profile?.avatar?.let { body.put("avatar", it) }
        profile?.let { body.put("authorName", it.name ?: it.username) }
        try {
            storyAccountRequest("/api/community/account", "POST", body)
        } catch (error: RequestError) {
            if (error.status == 409) throw OfficialStoryLimitException()
            throw error
        }
    }

    suspend fun removeOfficialStory(id: String, admin: Boolean) {
        val path = if (admin) "/api/admin/story/" else "/api/community/stories/"
        storyAccountRequest(path + id, "DELETE")
    }

    suspend fun reportStory(id: String, reason: StoryReportReason) {
        storyAccountRequest("/api/community/stories/$id/report?reason=${reason.apiValue}", "POST")
    }

    suspend fun storyReports(): List<StoryReport> {
        val items = storyAccountRequest("/api/admin/community/reports", "GET").getJSONArray("reports")
        return (0 until items.length()).mapNotNull { index ->
            val entry = items.getJSONObject(index)
            val reason = StoryReportReason.entries.firstOrNull { it.apiValue == entry.getString("reason") }
                ?: return@mapNotNull null
            StoryReport(entry.getString("id"), entry.getString("authorName"), reason, entry.getInt("count"))
        }
    }

    suspend fun dismissStoryReports(id: String) {
        storyAccountRequest("/api/admin/community/reports/$id", "DELETE")
    }

    suspend fun loadStoryForReview(id: String): StoryReview {
        val current = session ?: throw RequestError(401)
        if (BuildConfig.STORIES_URL.isBlank() || deletionPending) throw RequestError(403)
        val token = tokenFor(current)
        val response = request(BuildConfig.STORIES_URL + "/api/admin/community/reports/$id", "GET",
            token = token, maxBytes = 720_000)
        if (session !== current) throw RequestError(401)
        val data = response.getJSONObject("story")
        val summary = parseStorySummary(data, response.getLong("serverTime"), SystemClock.elapsedRealtime())
            ?: throw IOException("Invalid story")
        return StoryReview(requireNotNull(parseStoryCards(summary, data)), token)
    }

    suspend fun officialStoryLiked(id: String, liked: Boolean? = null): Boolean {
        val method = when (liked) {
            true -> "PUT"
            false -> "DELETE"
            null -> "GET"
        }
        return storyReactionRequest(id, "", method).getBoolean("liked")
    }

    suspend fun officialStoryLikes(id: String, offset: Int): Pair<List<String>, Boolean> {
        val response = storyReactionRequest(id, "/users?offset=$offset", "GET")
        val names = response.getJSONArray("names")
        return List(names.length().coerceAtMost(50)) { names.getString(it) } to response.optBoolean("hasMore")
    }

    private suspend fun storyReactionRequest(id: String, suffix: String, method: String): JSONObject {
        require(id.matches(Regex("[a-f0-9-]{36}")))
        return storyAccountRequest("/api/stories/$id/likes" + suffix, method)
    }

    private suspend fun storyAccountRequest(path: String, method: String, body: JSONObject? = null): JSONObject {
        val current = session ?: throw RequestError(401)
        if (BuildConfig.STORIES_URL.isBlank() || deletionPending) throw RequestError(403)
        val result = request(BuildConfig.STORIES_URL + path, method, body, tokenFor(current))
        if (session !== current) throw RequestError(401)
        return result
    }

    suspend fun deleteAccount() {
        val current = session ?: throw RequestError(401)
        setParticipationEnabled(false)
        request(BuildConfig.RANKING_URL + "/api/account", "DELETE", token = tokenFor(current))
        if (session === current) clearLocal()
    }

    fun submit(mark: Any?, title: String, artist: String, album: String) {
        if (mark == null || mark !== captureParticipation() || title.isBlank() || artist.isBlank()) return
        val current = session ?: return
        val body = JSONObject()
            .put("eventId", UUID.randomUUID().toString())
            .put("title", title)
            .put("artist", artist)
        if (album.isNotBlank()) body.put("album", album)
        scope.launch {
            try {
                // Não renova nem envia uma escuta se a participação mudou antes desta tarefa.
                if (mark !== captureParticipation() || session !== current) return@launch
                val token = tokenFor(current)
                if (mark !== captureParticipation() || session !== current) return@launch
                val result = request(BuildConfig.RANKING_URL + "/api/plays", "POST", body, token)
                if (session === current && result.optBoolean("recorded")) lastRecorded = System.currentTimeMillis()
            } catch (error: RequestError) {
                if (error.status == 401 && session === current) clearLocal()
            } catch (_: IOException) {
                // Nesta versão não há fila de escutas offline.
            }
        }
    }

    private suspend fun auth(path: String, body: JSONObject): JSONObject =
        request(BuildConfig.RANKING_AUTH_URL + "/auth/v1" + path, "POST", body, apiKey = BuildConfig.RANKING_AUTH_KEY)

    private suspend fun request(
        url: String, method: String, body: JSONObject? = null,
        token: String? = null, apiKey: String? = null, maxBytes: Int = 64 * 1024,
    ): JSONObject = withContext(Dispatchers.IO) {
        val connection = URL(url).openConnection() as HttpsURLConnection
        try {
            connection.instanceFollowRedirects = false
            connection.connectTimeout = 6500
            connection.readTimeout = 8000
            connection.requestMethod = method
            connection.setRequestProperty("Accept", "application/json")
            token?.let { connection.setRequestProperty("Authorization", "Bearer $it") }
            apiKey?.let { connection.setRequestProperty("apikey", it) }
            if (body != null) {
                connection.doOutput = true
                connection.setRequestProperty("Content-Type", "application/json")
                val bytes = body.toString().toByteArray(Charsets.UTF_8)
                connection.setFixedLengthStreamingMode(bytes.size)
                connection.outputStream.use { it.write(bytes) }
            }
            val status = connection.responseCode
            if (status !in 200..299) {
                val apiCode = if ((status == 403 || status == 503) && apiKey == null) {
                    try {
                        connection.errorStream?.use {
                            JSONObject(it.readLimited(4096).toString(Charsets.UTF_8)).optString("error")
                        }
                    } catch (_: IOException) {
                        null
                    } catch (_: org.json.JSONException) {
                        null
                    } catch (_: IllegalArgumentException) {
                        null
                    }
                } else {
                    null
                }
                throw RequestError(status, apiCode)
            }
            val raw = connection.inputStream.use { it.readLimited(maxBytes).toString(Charsets.UTF_8) }
            if (raw.isBlank()) JSONObject() else try {
                JSONObject(raw)
            } catch (error: org.json.JSONException) {
                throw IOException("Invalid response", error)
            }
        } finally {
            connection.disconnect()
        }
    }
}
