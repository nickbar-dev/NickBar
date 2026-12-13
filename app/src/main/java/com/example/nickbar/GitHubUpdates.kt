package com.example.nickbar

import android.content.Context
import android.content.pm.PackageManager
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

internal data class GitHubUpdate(
    val version: String,
    val notes: String,
    val apk: URL,
    val size: Long,
    val sha256: String?,
)

internal const val NICKBAR_REPOSITORY = "nickbar-dev/NickBar"

internal object GitHubUpdates {
    private const val MAX_APK = 256L * 1024 * 1024
    private val versionPattern = Regex("""v?(\d+)\.(\d+)\.(\d+)""")
    private val digestPattern = Regex("sha256:([0-9a-fA-F]{64})")
    private val downloadHosts = setOf("github.com", "release-assets.githubusercontent.com",
        "objects.githubusercontent.com", "github-releases.githubusercontent.com")

    fun check(): GitHubUpdate? {
        val connection = connect(URL("https://api.github.com/repos/$NICKBAR_REPOSITORY/releases/latest"))
        try {
            connection.setRequestProperty("Accept", "application/vnd.github+json")
            val status = connection.responseCode
            if (status == 404) return null
            if (status != 200) throw IOException("Release HTTP $status")
            val release = JSONObject(connection.inputStream.use { it.readLimited(2_000_000) }.toString(Charsets.UTF_8))
            val tag = release.getString("tag_name")
            val remote = parseVersion(tag)
            val installed = parseVersion(BuildConfig.VERSION_NAME)
            for (index in remote.indices) {
                if (remote[index] < installed[index]) return null
                if (remote[index] > installed[index]) return releaseUpdate(release, tag)
            }
            return null
        } finally {
            connection.disconnect()
        }
    }

    private fun parseVersion(value: String): List<Int> =
        requireNotNull(versionPattern.matchEntire(value.trim())).groupValues.drop(1).map(String::toInt)

    private fun releaseUpdate(release: JSONObject, tag: String): GitHubUpdate {
        val assets = release.getJSONArray("assets")
        val apks = (0 until assets.length()).map { assets.getJSONObject(it) }.filter {
            it.optString("state") == "uploaded" && it.optString("name").endsWith(".apk", ignoreCase = true)
        }
        val asset = apks.singleOrNull { it.optString("name").equals("NickBar.apk", ignoreCase = true) }
            ?: apks.singleOrNull() ?: throw InvalidUpdate()
        val apk = URL(asset.getString("browser_download_url"))
        require(isAllowed(apk, setOf("github.com")) && apk.path.startsWith("/$NICKBAR_REPOSITORY/releases/download/"))
        val size = asset.getLong("size")
        if (size !in 1..MAX_APK) throw InvalidUpdate()
        val digest = digestPattern.matchEntire(asset.optString("digest"))?.groupValues?.get(1)?.lowercase()
        val notes = (release.opt("body") as? String).orEmpty().trim().take(8_000)
        return GitHubUpdate(tag, notes, apk, size, digest)
    }

    suspend fun download(context: Context, update: GitHubUpdate, onProgress: (Int) -> Unit): File {
        val directory = File(context.cacheDir, "nickbar-updates")
        check(directory.isDirectory || directory.mkdirs())
        val part = File(directory, "pending.apk")
        val apk = File(directory, "update.apk")
        val digest = MessageDigest.getInstance("SHA-256")
        try {
            val connection = openDownload(update.apk)
            try {
                connection.inputStream.use { input ->
                    var total = 0L
                    var lastProgress = -1
                    part.outputStream().buffered().use { output ->
                        val buffer = ByteArray(64 * 1024)
                        while (true) {
                            currentCoroutineContext().ensureActive()
                            val read = input.read(buffer)
                            if (read < 0) break
                            total += read
                            if (total > update.size) throw InvalidUpdate()
                            digest.update(buffer, 0, read)
                            output.write(buffer, 0, read)
                            val percent = (total * 100 / update.size).toInt()
                            if (percent != lastProgress) {
                                onProgress(percent)
                                lastProgress = percent
                            }
                        }
                    }
                    if (total != update.size) throw InvalidUpdate()
                }
            } finally {
                connection.disconnect()
            }
            val sha256 = digest.digest().joinToString("") { "%02x".format(it.toInt() and 0xff) }
            if (update.sha256 != null && sha256 != update.sha256) throw InvalidUpdate()
            verify(context, part, update.version)
            if (!part.renameTo(apk)) throw IOException("Could not finish APK download")
            return apk
        } finally {
            part.delete()
        }
    }

    @Suppress("DEPRECATION")
    private fun verify(context: Context, file: File, tag: String) {
        val manager = context.packageManager
        val flags = PackageManager.GET_SIGNING_CERTIFICATES
        val installed = manager.getPackageInfo(context.packageName, flags)
        val archive = manager.getPackageArchiveInfo(file.absolutePath, flags) ?: throw InvalidUpdate()
        if (archive.packageName != installed.packageName || archive.longVersionCode <= installed.longVersionCode ||
            (archive.applicationInfo?.minSdkVersion ?: Int.MAX_VALUE) > android.os.Build.VERSION.SDK_INT) {
            throw InvalidUpdate()
        }
        val version = archive.versionName ?: throw InvalidUpdate()
        if (version.removePrefix("v") != tag.removePrefix("v")) throw InvalidUpdate()
        val expected = installed.signingInfo?.apkContentsSigners?.toSet().orEmpty()
        val actual = archive.signingInfo?.apkContentsSigners?.toSet().orEmpty()
        if (expected.isEmpty() || actual != expected) throw InvalidUpdate()
    }

    private fun openDownload(url: URL): HttpURLConnection {
        var target = url
        repeat(6) {
            if (!isAllowed(target, downloadHosts)) throw InvalidUpdate()
            val connection = connect(target)
            var keepOpen = false
            try {
                val status = connection.responseCode
                if (status == 200) {
                    keepOpen = true
                    return connection
                }
                if (status !in setOf(301, 302, 303, 307, 308)) throw IOException("APK HTTP $status")
                val location = connection.getHeaderField("Location") ?: throw InvalidUpdate()
                target = URL(target, location)
            } finally {
                if (!keepOpen) connection.disconnect()
            }
        }
        throw InvalidUpdate()
    }

    private fun isAllowed(url: URL, hosts: Set<String>): Boolean =
        url.protocol == "https" && url.host in hosts && url.userInfo == null &&
            (url.port == -1 || url.port == 443)

    private fun connect(url: URL): HttpURLConnection = (url.openConnection() as HttpURLConnection).apply {
        instanceFollowRedirects = false
        connectTimeout = 12_000
        readTimeout = 18_000
    }
}

internal class InvalidUpdate : IOException()
