package com.example.nickbar

import android.content.ContentResolver
import android.content.ContentValues
import android.net.Uri
import android.provider.MediaStore
import android.util.Base64
import java.io.BufferedOutputStream
import java.io.OutputStream

private const val MAX_WAV_BYTES = 8 * 60 * 48_000 * 4 + 44

internal class StudioWavExport(private val resolver: ContentResolver) {
    private var closed = false
    private var pending: Pending? = null

    private data class Pending(val uri: Uri, val stream: OutputStream, val expected: Int, var bytes: Int = 0)

    @Synchronized
    fun begin(name: String, size: Int): Boolean {
        if (closed || pending != null || size !in 48..MAX_WAV_BYTES || (size - 44) % 4 != 0) return false
        val base = name.replace(Regex("[\\\\/:*?\"<>|\\p{Cntrl}]"), "_")
            .trim(' ', '.').ifBlank { "Audio" }
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, "$base - NickBar.wav")
            put(MediaStore.MediaColumns.MIME_TYPE, "audio/wav")
            put(MediaStore.MediaColumns.RELATIVE_PATH, STUDIO_EXPORT_FOLDER)
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
        val collection = MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        val uri = runCatching { resolver.insert(collection, values) }.getOrNull() ?: return false
        val stream = runCatching { resolver.openOutputStream(uri, "w") }.getOrNull()
        if (stream == null) {
            delete(uri)
            return false
        }
        pending = Pending(uri, BufferedOutputStream(stream), size)
        return true
    }

    @Synchronized
    fun write(chunk: String): Boolean {
        val target = pending ?: return false
        if (chunk.length !in 1..44_000) return false
        return runCatching {
            val bytes = Base64.decode(chunk, Base64.DEFAULT)
            require(bytes.isNotEmpty() && bytes.size <= target.expected - target.bytes)
            target.stream.write(bytes)
            target.bytes += bytes.size
        }.isSuccess
    }

    @Synchronized
    fun finish(): Boolean {
        val target = pending ?: return false
        val success = runCatching {
            target.stream.close()
            if (target.bytes != target.expected) return@runCatching false
            val values = ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }
            resolver.update(target.uri, values, null, null) == 1
        }.getOrDefault(false)
        if (!success) delete(target.uri)
        pending = null
        return success
    }

    @Synchronized
    fun cancel() {
        val target = pending ?: return
        pending = null
        runCatching { target.stream.close() }
        delete(target.uri)
    }

    @Synchronized
    fun close() {
        closed = true
        cancel()
    }

    private fun delete(uri: Uri) {
        runCatching { resolver.delete(uri, null, null) }
    }
}
