package com.example.nickbar

import android.net.Uri
import java.text.Normalizer

private val accents = Regex("\\p{Mn}+")

/** Minúsculo e sem acento, pra busca achar "cafe" em "Café". */
fun fold(s: String): String =
    Normalizer.normalize(s, Normalizer.Form.NFD).replace(accents, "").lowercase()

data class Track(
    val id: Long,
    val uri: Uri,
    val title: String,
    val artist: String,
    val album: String,
    val durationMs: Long,
    val trackNumber: Int,
    val year: Int,
    val sizeBytes: Long,
    val fileName: String,
    val bitrateKbps: Int,
    val genre: String = "Sem gênero",
    val albumId: Long = 0L,
    val documentFolder: Uri? = null,
    val audiusId: String? = null,
    val artworkUri: Uri? = null,
    val soundCloudUrn: String? = null,
    val onlineSourceUrl: String? = null,
) {
    val isOnline: Boolean get() = audiusId != null || soundCloudUrn != null
    internal val mediaId: String get() = soundCloudUrn ?: audiusId?.let { "audius:$it" } ?: id.toString()
    val format: String get() = fileName.substringAfterLast('.', "").uppercase()
    val searchKey: String by lazy(LazyThreadSafetyMode.NONE) { fold("$title $artist $album") }
}
