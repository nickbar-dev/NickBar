package com.example.nickbar

import android.content.ContentUris
import android.content.Context
import android.provider.MediaStore

private const val NICKBAR_MUSIC_FOLDER = "Music/NickBar/"
internal const val AUDIUS_DOWNLOAD_FOLDER = "${NICKBAR_MUSIC_FOLDER}Audius/"
internal const val STUDIO_EXPORT_FOLDER = "${NICKBAR_MUSIC_FOLDER}Custom Music/"
private const val LEGACY_STUDIO_FOLDER = "${NICKBAR_MUSIC_FOLDER}Custom/"

object MusicRepository {

    fun query(context: Context): List<Track> = query(context, emptyList())

    internal fun queryDownloads(context: Context): List<Track> =
        query(context, listOf(AUDIUS_DOWNLOAD_FOLDER, NICKBAR_MUSIC_FOLDER))

    internal fun queryStudioExports(context: Context): List<Track> =
        query(context, listOf(STUDIO_EXPORT_FOLDER, LEGACY_STUDIO_FOLDER))

    private fun query(context: Context, paths: List<String>): List<Track> {
        val collection = MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
        val projection = arrayOf(
            MediaStore.Audio.Media._ID,
            MediaStore.Audio.Media.TITLE,
            MediaStore.Audio.Media.ARTIST,
            MediaStore.Audio.Media.ALBUM,
            MediaStore.Audio.Media.DURATION,
            MediaStore.Audio.Media.TRACK,
            MediaStore.Audio.Media.YEAR,
            MediaStore.Audio.Media.SIZE,
            MediaStore.Audio.Media.DISPLAY_NAME,
            MediaStore.Audio.Media.BITRATE,
            MediaStore.Audio.Media.GENRE,
            MediaStore.Audio.Media.ALBUM_ID,
            MediaStore.MediaColumns.VOLUME_NAME,
        )
        val pending = "${MediaStore.MediaColumns.IS_PENDING} = 0"
        val selection = if (paths.isEmpty()) {
            "${MediaStore.Audio.Media.IS_MUSIC} != 0 AND $pending"
        } else {
            val placeholders = paths.joinToString(", ") { "?" }
            "${MediaStore.MediaColumns.RELATIVE_PATH} IN ($placeholders) AND $pending"
        }
        val selectionArgs = paths.takeUnless { it.isEmpty() }?.toTypedArray()
        val sort = "${MediaStore.Audio.Media.ARTIST} COLLATE NOCASE ASC, " +
            "${MediaStore.Audio.Media.ALBUM} COLLATE NOCASE ASC, " +
            "${MediaStore.Audio.Media.TRACK} ASC"

        val list = mutableListOf<Track>()
        context.contentResolver.query(collection, projection, selection, selectionArgs, sort)?.use { c ->
            val iId = c.getColumnIndexOrThrow(MediaStore.Audio.Media._ID)
            val iTitle = c.getColumnIndexOrThrow(MediaStore.Audio.Media.TITLE)
            val iArtist = c.getColumnIndexOrThrow(MediaStore.Audio.Media.ARTIST)
            val iAlbum = c.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM)
            val iDur = c.getColumnIndexOrThrow(MediaStore.Audio.Media.DURATION)
            val iTrack = c.getColumnIndexOrThrow(MediaStore.Audio.Media.TRACK)
            val iYear = c.getColumnIndexOrThrow(MediaStore.Audio.Media.YEAR)
            val iSize = c.getColumnIndexOrThrow(MediaStore.Audio.Media.SIZE)
            val iName = c.getColumnIndexOrThrow(MediaStore.Audio.Media.DISPLAY_NAME)
            val iBitrate = c.getColumnIndexOrThrow(MediaStore.Audio.Media.BITRATE)
            val iGenre = c.getColumnIndex(MediaStore.Audio.Media.GENRE)
            val iAlbumId = c.getColumnIndex(MediaStore.Audio.Media.ALBUM_ID)

            val iVolume = c.getColumnIndexOrThrow(MediaStore.MediaColumns.VOLUME_NAME)
            while (c.moveToNext()) {
                val id = c.getLong(iId)
                val artist = c.getString(iArtist)?.takeIf { it != "<unknown>" } ?: "Artista desconhecido"
                val album = c.getString(iAlbum)?.takeIf { it != "<unknown>" } ?: "Álbum desconhecido"
                list += Track(
                    id = id,
                    uri = ContentUris.withAppendedId(MediaStore.Audio.Media.getContentUri(c.getString(iVolume)), id),
                    title = c.getString(iTitle) ?: c.getString(iName) ?: "Sem título",
                    artist = artist,
                    album = album,
                    durationMs = c.getLong(iDur),
                    trackNumber = c.getInt(iTrack) % 1000,
                    year = c.getInt(iYear),
                    sizeBytes = c.getLong(iSize),
                    fileName = c.getString(iName) ?: "",
                    bitrateKbps = c.getInt(iBitrate) / 1000,
                    genre = (if (iGenre >= 0) c.getString(iGenre) else null)
                        ?.takeIf { it.isNotBlank() } ?: "Sem gênero",
                    albumId = if (iAlbumId >= 0) c.getLong(iAlbumId) else 0L,
                )
            }
        }
        return list
    }
}
