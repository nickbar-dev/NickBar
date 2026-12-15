package com.example.nickbar

import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import android.provider.MediaStore
import java.util.UUID
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

internal const val MAX_MUSIC_FOLDERS = 3

internal class MusicFolders(private val context: Context) {
    private val resolver = context.contentResolver
    private val prefs = context.getSharedPreferences("nickbar_library", Context.MODE_PRIVATE)

    fun saved(): List<Uri> =
        prefs.getString("folders", "").orEmpty().lineSequence().filter(String::isNotBlank)
            .map(Uri::parse).distinct().take(MAX_MUSIC_FOLDERS).toList()

    fun savedLyricsFolder(): Uri? =
        prefs.getString("lyrics_folder", null)?.takeIf(String::isNotBlank)?.let(Uri::parse)

    fun setLyricsFolder(uri: Uri?): Uri? {
        val previous = savedLyricsFolder()
        if (uri != null) {
            require(DocumentsContract.isTreeUri(uri))
            resolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        prefs.edit().putString("lyrics_folder", uri?.toString()).apply()
        if (previous != null && previous != uri && previous !in saved()) {
            runCatching {
                resolver.releasePersistableUriPermission(previous, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
        }
        return uri
    }

    fun add(current: List<Uri>, uri: Uri): List<Uri> {
        if (current.size >= MAX_MUSIC_FOLDERS || uri in current) return current
        try {
            resolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
        } catch (_: SecurityException) {
            resolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        return (current + uri).also(::save)
    }

    fun remove(current: List<Uri>, uri: Uri): List<Uri> {
        val remaining = current - uri
        save(remaining)
        try {
            val writable = resolver.persistedUriPermissions.any { it.uri == uri && it.isWritePermission }
            val releaseRead = if (uri == savedLyricsFolder()) 0 else Intent.FLAG_GRANT_READ_URI_PERMISSION
            val flags = releaseRead or (if (writable) Intent.FLAG_GRANT_WRITE_URI_PERMISSION else 0)
            if (flags != 0) resolver.releasePersistableUriPermission(uri, flags)
        } catch (_: SecurityException) {
            // A pasta já perdeu o acesso antes de ser removida da lista.
        }
        return remaining
    }

    private fun save(folders: List<Uri>) {
        prefs.edit().putString("folders", folders.joinToString("\n")).apply()
    }

    suspend fun query(folders: List<Uri>, indexedTracks: List<Track>): List<Track> {
        val coroutine = currentCoroutineContext()
        val indexed = indexedTracks.associateBy(Track::id)
        val tracks = mutableListOf<Track>()
        val seenDocuments = HashSet<Pair<String?, String>>()
        for (tree in folders) {
            val pending = ArrayDeque<String>()
            pending.add(DocumentsContract.getTreeDocumentId(tree))
            while (pending.isNotEmpty()) {
                coroutine.ensureActive()
                val parent = pending.removeFirst()
                if (!seenDocuments.add(tree.authority to parent)) continue
                val folderUri = DocumentsContract.buildDocumentUriUsingTree(tree, parent)
                val children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, parent)
                try {
                    resolver.query(children, columns, null, null, null)?.use { cursor ->
                        while (cursor.moveToNext()) {
                            coroutine.ensureActive()
                            val id = cursor.getString(0) ?: continue
                            val mime = cursor.getString(1).orEmpty()
                            val name = cursor.getString(2).orEmpty()
                            if (mime == Document.MIME_TYPE_DIR) {
                                pending.add(id)
                            } else if (isAudio(mime, name) && seenDocuments.add(tree.authority to id)) {
                                val uri = DocumentsContract.buildDocumentUriUsingTree(tree, id)
                                val mediaId = mediaStoreId(uri)
                                val track = mediaId?.let(indexed::get)
                                    ?: readTrack(uri, mediaId, name, cursor.getLong(3))
                                if (track != null) tracks.add(track.copy(documentFolder = folderUri))
                            }
                        }
                    }
                } catch (_: SecurityException) {
                    // Uma pasta revogada não impede a leitura das demais.
                } catch (_: IllegalArgumentException) {
                    // O provedor pode informar que a pasta foi movida ou removida.
                }
            }
        }
        return tracks.distinctBy(Track::id)
    }

    private fun mediaStoreId(uri: Uri): Long? = try {
        MediaStore.getMediaUri(context, uri)?.let(ContentUris::parseId)?.takeIf { it > 0 }
    } catch (_: Exception) {
        null
    }

    private fun readTrack(uri: Uri, mediaId: Long?, name: String, size: Long): Track? =
        try {
            MediaMetadataRetriever().use { retriever ->
                retriever.setDataSource(context, uri)
                fun metadata(key: Int) = retriever.extractMetadata(key)?.trim()?.takeIf(String::isNotEmpty)
                val duration = metadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull()
                if (duration == null || duration <= 0) return@use null
                val document = DocumentsContract.buildDocumentUri(uri.authority.orEmpty(), DocumentsContract.getDocumentId(uri))
                val stableId = UUID.nameUUIDFromBytes(document.toString().toByteArray(Charsets.UTF_8)).leastSignificantBits or Long.MIN_VALUE
                Track(
                    id = mediaId ?: stableId,
                    uri = uri,
                    title = metadata(MediaMetadataRetriever.METADATA_KEY_TITLE) ?: name.substringBeforeLast('.').ifBlank { "Sem título" },
                    artist = metadata(MediaMetadataRetriever.METADATA_KEY_ARTIST) ?: "Artista desconhecido",
                    album = metadata(MediaMetadataRetriever.METADATA_KEY_ALBUM) ?: "Álbum desconhecido",
                    durationMs = duration,
                    trackNumber = metadata(MediaMetadataRetriever.METADATA_KEY_CD_TRACK_NUMBER)?.substringBefore('/')?.toIntOrNull() ?: 0,
                    year = metadata(MediaMetadataRetriever.METADATA_KEY_YEAR)?.toIntOrNull() ?: 0,
                    sizeBytes = size,
                    fileName = name,
                    bitrateKbps = (metadata(MediaMetadataRetriever.METADATA_KEY_BITRATE)?.toIntOrNull() ?: 0) / 1000,
                    genre = metadata(MediaMetadataRetriever.METADATA_KEY_GENRE) ?: "Sem gênero",
                )
            }
        } catch (_: Exception) {
            null
        }

    private fun isAudio(mime: String, name: String): Boolean =
        mime.startsWith("audio/") || name.substringAfterLast('.', "").lowercase() in audioExtensions

    companion object {
        private val columns = arrayOf(Document.COLUMN_DOCUMENT_ID, Document.COLUMN_MIME_TYPE, Document.COLUMN_DISPLAY_NAME, Document.COLUMN_SIZE)
        internal val audioExtensions = setOf("aac", "aif", "aifc", "aiff", "alac", "amr", "ape", "awb",
            "flac", "m4a", "mp3", "oga", "ogg", "opus", "wav", "wma", "wv")
    }
}

internal fun musicFolderLabel(uri: Uri): String =
    DocumentsContract.getTreeDocumentId(uri).substringAfter(':').trimEnd('/').ifBlank { uri.authority.orEmpty() }
