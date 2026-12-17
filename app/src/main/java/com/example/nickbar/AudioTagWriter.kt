package com.example.nickbar

import android.content.Context
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.MediaStore
import org.jaudiotagger.audio.AudioFileIO
import org.jaudiotagger.tag.FieldKey
import org.jaudiotagger.tag.TagOptionSingleton
import org.jaudiotagger.tag.images.AndroidArtwork
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.Locale
import kotlin.math.roundToInt

internal data class AudioTagEdit(
    val title: String,
    val artist: String,
    val album: String,
    val genre: String,
    val artwork: Uri?,
    val extraTags: Map<ExtraAudioTag, String> = emptyMap(),
)

internal enum class ExtraAudioTag(val key: FieldKey, val label: Int, val numeric: Boolean = false) {
    ALBUM_ARTIST(FieldKey.ALBUM_ARTIST, R.string.nb_tag_album_artist),
    COMPOSER(FieldKey.COMPOSER, R.string.nb_tag_composer),
    YEAR(FieldKey.YEAR, R.string.nb_tag_year, numeric = true),
    TRACK(FieldKey.TRACK, R.string.nb_tag_track_number, numeric = true),
    DISC(FieldKey.DISC_NO, R.string.nb_tag_disc_number, numeric = true),
    BPM(FieldKey.BPM, R.string.nb_tag_bpm, numeric = true),
    COMMENT(FieldKey.COMMENT, R.string.nb_tag_comment),
}

internal object AudioTagWriter {
    private val formats = setOf("mp3", "flac", "m4a", "mp4", "ogg", "oga", "wav", "aif", "aiff")

    fun supports(track: Track) = track.format.lowercase(Locale.ROOT) in formats

    fun supportsTempo(track: Track): Boolean =
        track.format in setOf("MP3", "FLAC", "M4A", "MP4", "OGG", "OGA")

    fun allowsFractionalTempo(track: Track): Boolean = track.format in setOf("FLAC", "OGG", "OGA")

    fun validTempoEdit(track: Track, value: String): Boolean {
        if (value.isBlank()) return true
        if (allowsFractionalTempo(track)) {
            val normalized = value.replace(',', '.')
            return normalized.toBigDecimalOrNull()?.signum() == 1 && parseTempo(normalized) != null
        }
        val number = value.toIntOrNull() ?: return false
        return number in 1..Short.MAX_VALUE.toInt() && parseTempo(value) != null
    }

    fun readExtraTags(context: Context, track: Track): Map<ExtraAudioTag, String> {
        require(supports(track))
        val file = File.createTempFile("audio-tag-read-", ".${extension(track)}", context.cacheDir)
        try {
            checkNotNull(context.contentResolver.openInputStream(track.uri)).use { input ->
                file.outputStream().use { output -> input.copyTo(output) }
            }
            TagOptionSingleton.getInstance().setAndroid(true)
            val tag = AudioFileIO.read(file).tag
            return ExtraAudioTag.entries
                .filter { it != ExtraAudioTag.BPM || supportsTempo(track) }
                .associateWith { field ->
                    if (field == ExtraAudioTag.BPM) runCatching { tag?.getFirst(field.key) }.getOrNull().orEmpty()
                    else tag?.getFirst(field.key).orEmpty()
                }
        } finally {
            file.delete()
        }
    }

    private fun extension(track: Track): String =
        track.format.lowercase(Locale.ROOT).let { if (it == "oga") "ogg" else it }

    fun decodeCover(context: Context, uri: Uri, maxSide: Int): Bitmap =
        ImageDecoder.decodeBitmap(ImageDecoder.createSource(context.contentResolver, uri)) { decoder, info, _ ->
            val scale = minOf(1f, maxSide.toFloat() / maxOf(info.size.width, info.size.height))
            decoder.setTargetSize(
                (info.size.width * scale).roundToInt().coerceAtLeast(1),
                (info.size.height * scale).roundToInt().coerceAtLeast(1),
            )
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
        }

    fun save(context: Context, track: Track, edit: AudioTagEdit, writeUri: Uri = track.uri): Long {
        require(supports(track))
        edit.extraTags[ExtraAudioTag.BPM]?.let {
            require(supportsTempo(track) && validTempoEdit(track, it))
        }
        val resolver = context.contentResolver
        val directory = java.nio.file.Files.createTempDirectory(context.cacheDir.toPath(), "audio-tags-").toFile()
        val original = File(directory, "original")
        val edited = File(directory, "edited.${extension(track)}")
        var keepBackup = false
        var stage = "read"
        try {
            checkNotNull(resolver.openInputStream(track.uri)).use { input ->
                original.outputStream().use { input.copyTo(it) }
            }
            if (writeUri != track.uri) {
                // The alternative picker must refer to the same audio, never overwrite an unrelated file.
                stage = "selection"
                val same = resolver.openInputStream(writeUri)?.use { input ->
                    original.inputStream().use { backup -> sameBytes(input, backup) }
                } ?: false
                if (!same) throw AudioTagSelectionException()
            }
            stage = "metadata"
            original.copyTo(edited)
            TagOptionSingleton.getInstance().setAndroid(true)
            val audio = AudioFileIO.read(edited)
            val tag = audio.getTagOrCreateAndSetDefault()
            val fields = listOf(
                Triple(FieldKey.TITLE, track.title, edit.title),
                Triple(FieldKey.ARTIST, track.artist, edit.artist),
                Triple(FieldKey.ALBUM, track.album, edit.album),
                Triple(FieldKey.GENRE, track.genre, edit.genre),
            ).filter { (_, previous, value) -> previous != value }.associate { (key, _, value) ->
                key to value
            } + edit.extraTags.mapKeys { (field, _) -> field.key }
            for ((key, value) in fields) {
                if (value.isBlank()) tag.deleteField(key) else tag.setField(key, value)
            }
            edit.artwork?.let { uri ->
                val bitmap = decodeCover(context, uri, 1200)
                val jpeg = try {
                    ByteArrayOutputStream().use { output ->
                        check(bitmap.compress(Bitmap.CompressFormat.JPEG, 90, output))
                        output.toByteArray()
                    }
                } finally {
                    bitmap.recycle()
                }
                tag.deleteArtworkField()
                tag.setField(AndroidArtwork().apply {
                    setBinaryData(jpeg)
                    setMimeType("image/jpeg")
                    setPictureType(3)
                    setDescription("")
                })
            }
            audio.commit()
            stage = "verify"
            val verified = AudioFileIO.read(edited).tag
            check(verified != null)
            for ((key, value) in fields) {
                val actual = verified.getFirst(key)
                when (key) {
                    FieldKey.TRACK, FieldKey.DISC_NO ->
                        check(actual.substringBefore('/').toIntOrNull() == value.toIntOrNull())
                    FieldKey.BPM -> {
                        val expectedTempo = parseTempo(value)
                        check(if (value.isBlank()) actual.isBlank() else expectedTempo != null && parseTempo(actual) == expectedTempo)
                    }
                    else -> check(actual == value)
                }
            }
            check(edit.artwork == null || verified.firstArtwork?.binaryData?.isNotEmpty() == true)

            stage = "write"
            var writeAttempted = false
            try {
                val descriptor = checkNotNull(resolver.openFileDescriptor(writeUri, "rw"))
                ParcelFileDescriptor.AutoCloseOutputStream(descriptor).use { output ->
                    // Reject non-seekable providers before touching the original.
                    output.channel.position(0)
                    output.channel.size()
                    writeAttempted = true
                    replaceContents(output, edited)
                }
                // Some providers only commit changes when the descriptor closes.
                check(resolver.openInputStream(writeUri)?.use { input ->
                    edited.inputStream().use { expected -> sameBytes(input, expected) }
                } == true)
                if (writeUri != track.uri) {
                    check(resolver.openInputStream(track.uri)?.use { input ->
                        edited.inputStream().use { expected -> sameBytes(input, expected) }
                    } == true)
                }
            } catch (error: Exception) {
                if (writeAttempted) {
                    try {
                        val rollbackFd = checkNotNull(resolver.openFileDescriptor(writeUri, "rw"))
                        ParcelFileDescriptor.AutoCloseOutputStream(rollbackFd).use { output ->
                            replaceContents(output, original)
                        }
                        check(resolver.openInputStream(writeUri)?.use { input ->
                            original.inputStream().use { expected -> sameBytes(input, expected) }
                        } == true)
                    } catch (rollback: Exception) {
                        keepBackup = true
                        throw AudioTagRecoveryException(original, rollback)
                    }
                }
                throw error
            }
            requestRescan(context, track.uri)
            if (writeUri != track.uri) requestRescan(context, writeUri)
            return edited.length()
        } catch (error: Exception) {
            if (error is SecurityException || error is AudioTagRecoveryException ||
                error is AudioTagSelectionException) throw error
            throw AudioTagStageException(stage, error)
        } finally {
            if (keepBackup) edited.delete() else directory.deleteRecursively()
        }
    }

    private fun sameBytes(a: java.io.InputStream, b: java.io.InputStream): Boolean {
        val left = ByteArray(64 * 1024)
        val right = ByteArray(left.size)
        // readNBytes may not be present on every supported Android version.
        fun fill(input: java.io.InputStream, buffer: ByteArray): Int {
            var count = 0
            while (count < buffer.size) {
                val n = input.read(buffer, count, buffer.size - count)
                if (n <= 0) break
                count += n
            }
            return count
        }
        while (true) {
            val n = fill(a, left)
            if (n != fill(b, right)) return false
            if (n == 0) return true
            for (i in 0 until n) if (left[i] != right[i]) return false
        }
    }

    private fun replaceContents(output: java.io.FileOutputStream, source: File) {
        output.channel.position(0)
        source.inputStream().use { it.copyTo(output) }
        output.channel.truncate(source.length())
        output.fd.sync()
    }

    private fun requestRescan(context: Context, uri: Uri) {
        runCatching {
            val path = context.contentResolver.query(uri, arrayOf(MediaStore.MediaColumns.DATA), null, null, null)
                ?.use { if (it.moveToFirst()) it.getString(0) else null }
            if (!path.isNullOrBlank()) MediaScannerConnection.scanFile(context, arrayOf(path), null, null)
        }
    }
}

internal class AudioTagRecoveryException(val backup: File, cause: Exception) : Exception(cause)

internal class AudioTagSelectionException : Exception()
internal class AudioTagStageException(val stage: String, cause: Exception) : Exception(cause)
