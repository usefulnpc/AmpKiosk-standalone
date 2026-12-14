package com.amp.kiosk.data.model

import android.net.Uri
import android.provider.MediaStore
import android.os.Parcelable
import androidx.core.net.toUri
import kotlinx.parcelize.Parcelize
import java.io.File

@Parcelize
data class Track(
    val id: Long,
    val title: String,
    val artist: String,
    val album: String,
    val albumId: Long,
    val durationMs: Long,
    val dataPath: String,
    val artworkUri: String? = null,
    val spotifyUri: String? = null,
    val trackNumber: Int = 0,
    val year: Int = 0,
    val dateAdded: Long = 0L
) : Parcelable {
    val isSpotify: Boolean get() = !spotifyUri.isNullOrBlank()

    /** Stable identity across notifications, saved state and queue edits. */
    val stableKey: String
        get() = spotifyUri?.takeIf { it.isNotBlank() }
            ?: if (id > 0) "local:$id" else "file:$dataPath"

    val contentUri: Uri
        get() = when {
            dataPath.startsWith("content://") -> dataPath.toUri()
            dataPath.startsWith("http://") ||
                dataPath.startsWith("https://") ||
                dataPath.startsWith("ftp://") -> dataPath.toUri()
            id > 0 -> Uri.withAppendedPath(
                MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
                id.toString()
            )
            dataPath.isNotBlank() -> Uri.fromFile(File(dataPath))
            else -> Uri.EMPTY
        }

    val isPlayable: Boolean
        get() = isSpotify || contentUri != Uri.EMPTY

    fun sameAs(other: Track?): Boolean {
        if (other == null) return false
        if (spotifyUri != null || other.spotifyUri != null) {
            return spotifyUri != null && spotifyUri == other.spotifyUri
        }
        return stableKey == other.stableKey
    }

    companion object {
        const val UNKNOWN_ARTIST = "Unknown artist"
        const val UNKNOWN_ALBUM = "Unknown album"
        const val UNKNOWN_TITLE = "Unknown title"
    }
}

data class Album(
    val id: Long,
    val name: String,
    val artist: String,
    val tracks: List<Track>
) {
    val artworkUri: String? get() = tracks.firstOrNull()?.artworkUri
    val durationMs: Long get() = tracks.sumOf { it.durationMs }
    val year: Int get() = tracks.firstOrNull { it.year > 0 }?.year ?: 0
}

data class Artist(
    val name: String,
    val tracks: List<Track>
) {
    val artworkUri: String? get() = tracks.firstOrNull()?.artworkUri
    val albumCount: Int get() = tracks.map { it.albumId to it.album }.distinct().size
}
