package com.amp.kiosk.data.repository

import android.content.ContentUris
import android.content.Context
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import com.amp.kiosk.core.util.AmpPermissions
import com.amp.kiosk.data.model.Album
import com.amp.kiosk.data.model.Artist
import com.amp.kiosk.data.model.Track
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.text.Collator
import java.util.Locale

sealed interface LibraryFailure {
    data object PermissionDenied : LibraryFailure
    data class QueryFailed(val message: String?) : LibraryFailure
}

data class LibraryQueryResult(
    val tracks: List<Track> = emptyList(),
    val failure: LibraryFailure? = null
)

class MediaStoreLibraryRepository(private val context: Context) {

    suspend fun queryTracks(): LibraryQueryResult = withContext(Dispatchers.IO) {
        if (!AmpPermissions.hasAudioAccess(context)) {
            return@withContext LibraryQueryResult(failure = LibraryFailure.PermissionDenied)
        }
        val collection = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL)
        } else {
            MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
        }
        val projection = arrayOf(
            MediaStore.Audio.Media._ID,
            MediaStore.Audio.Media.TITLE,
            MediaStore.Audio.Media.ARTIST,
            MediaStore.Audio.Media.ALBUM,
            MediaStore.Audio.Media.ALBUM_ID,
            MediaStore.Audio.Media.DURATION,
            MediaStore.Audio.Media.DATA,
            MediaStore.Audio.Media.TRACK,
            MediaStore.Audio.Media.YEAR,
            MediaStore.Audio.Media.DATE_ADDED
        )
        val selection = "${MediaStore.Audio.Media.IS_MUSIC} != 0"
        val sortOrder = "${MediaStore.Audio.Media.TITLE} COLLATE NOCASE ASC"

        return@withContext try {
            val result = mutableListOf<Track>()
            val seen = HashSet<Long>()
            context.contentResolver.query(
                collection,
                projection,
                selection,
                null,
                sortOrder
            )?.use { cursor ->
                val idCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media._ID)
                val titleCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.TITLE)
                val artistCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ARTIST)
                val albumCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM)
                val albumIdCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM_ID)
                val durCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DURATION)
                val dataCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DATA)
                val trackCol = cursor.getColumnIndex(MediaStore.Audio.Media.TRACK)
                val yearCol = cursor.getColumnIndex(MediaStore.Audio.Media.YEAR)
                val dateCol = cursor.getColumnIndex(MediaStore.Audio.Media.DATE_ADDED)
                val artBase = Uri.parse("content://media/external/audio/albumart")

                while (cursor.moveToNext()) {
                    val duration = cursor.getLong(durCol)
                    if (duration < MIN_TRACK_DURATION_MS) continue
                    val id = cursor.getLong(idCol)
                    if (!seen.add(id)) continue
                    val albumId = cursor.getLong(albumIdCol)
                    result += Track(
                        id = id,
                        title = cleanTitle(cursor.getString(titleCol)),
                        artist = cleanArtist(cursor.getString(artistCol)),
                        album = cleanAlbum(cursor.getString(albumCol)),
                        albumId = albumId,
                        durationMs = duration,
                        dataPath = cursor.getString(dataCol).orEmpty(),
                        artworkUri = ContentUris.withAppendedId(artBase, albumId).toString(),
                        trackNumber = if (trackCol >= 0) cursor.getInt(trackCol) % 1000 else 0,
                        year = if (yearCol >= 0) cursor.getInt(yearCol) else 0,
                        dateAdded = if (dateCol >= 0) cursor.getLong(dateCol) * 1000L else 0L
                    )
                }
            }
            LibraryQueryResult(tracks = result.sortedWith(trackComparator()))
        } catch (e: SecurityException) {
            LibraryQueryResult(failure = LibraryFailure.PermissionDenied)
        } catch (e: Exception) {
            LibraryQueryResult(failure = LibraryFailure.QueryFailed(e.message))
        }
    }

    fun groupAlbums(tracks: List<Track>): List<Album> {
        val collator = Collator.getInstance(Locale.getDefault())
        return tracks.groupBy { it.albumId to it.album }
            .map { (key, list) ->
                Album(
                    id = key.first,
                    name = key.second,
                    artist = list.first().artist,
                    tracks = list.sortedWith(
                        compareBy<Track> { it.trackNumber == 0 }
                            .thenBy { it.trackNumber }
                            .thenBy(collator) { it.title }
                    )
                )
            }
            .sortedWith(compareBy(collator) { it.name.lowercase(Locale.getDefault()) })
    }

    fun groupArtists(tracks: List<Track>): List<Artist> {
        val collator = Collator.getInstance(Locale.getDefault())
        return tracks.groupBy { it.artist }
            .map { (name, list) -> Artist(name = name, tracks = list) }
            .sortedWith(compareBy(collator) { it.name.lowercase(Locale.getDefault()) })
    }

    private fun trackComparator(): Comparator<Track> {
        val collator = Collator.getInstance(Locale.getDefault())
        return compareBy<Track, String>(collator) { it.title.lowercase(Locale.getDefault()) }
            .thenBy { it.artist.lowercase(Locale.getDefault()) }
    }

    private fun cleanTitle(raw: String?): String {
        val value = raw?.trim().orEmpty()
        return if (value.isBlank() || value.equals("<unknown>", true)) Track.UNKNOWN_TITLE else value
    }

    private fun cleanArtist(raw: String?): String {
        val value = raw?.trim().orEmpty()
        return if (value.isBlank() || value.equals("<unknown>", true)) Track.UNKNOWN_ARTIST else value
    }

    private fun cleanAlbum(raw: String?): String {
        val value = raw?.trim().orEmpty()
        return if (value.isBlank() || value.equals("<unknown>", true)) Track.UNKNOWN_ALBUM else value
    }

    companion object {
        private const val MIN_TRACK_DURATION_MS = 3_000L
    }
}
