package com.amp.kiosk.playback

import android.content.Context
import com.amp.kiosk.data.model.Track
import org.json.JSONArray
import org.json.JSONObject

data class RestoredPlayback(
    val queue: List<Track>,
    val index: Int,
    val positionMs: Long,
    val shuffleEnabled: Boolean,
    val repeatMode: Int
)

/**
 * Persists the local queue and playback preferences so the kiosk resumes
 * where it left off after process death. Spotify queues are intentionally not
 * persisted: Spotify owns that queue and it can change outside AMP.
 */
class PlaybackPersistence(context: Context) {

    private val prefs = context.applicationContext
        .getSharedPreferences("amp_playback_state", Context.MODE_PRIVATE)

    fun restore(): RestoredPlayback? {
        val raw = prefs.getString(KEY_QUEUE, null) ?: return null
        return runCatching {
            val array = JSONArray(raw)
            val tracks = buildList {
                for (i in 0 until array.length()) {
                    val item = array.optJSONObject(i) ?: continue
                    trackFromJson(item)?.let(::add)
                }
            }
            if (tracks.isEmpty()) return null
            val index = prefs.getInt(KEY_INDEX, 0).coerceIn(0, tracks.lastIndex)
            RestoredPlayback(
                queue = tracks,
                index = index,
                positionMs = prefs.getLong(KEY_POSITION, 0L).coerceAtLeast(0L),
                shuffleEnabled = prefs.getBoolean(KEY_SHUFFLE, false),
                repeatMode = prefs.getInt(KEY_REPEAT, 0)
            )
        }.getOrNull()
    }

    fun save(
        queue: List<Track>,
        index: Int,
        positionMs: Long,
        shuffleEnabled: Boolean,
        repeatMode: Int
    ) {
        val array = JSONArray()
        queue.take(MAX_QUEUE).forEach { array.put(trackToJson(it)) }
        prefs.edit()
            .putString(KEY_QUEUE, array.toString())
            .putInt(KEY_INDEX, index)
            .putLong(KEY_POSITION, positionMs.coerceAtLeast(0L))
            .putBoolean(KEY_SHUFFLE, shuffleEnabled)
            .putInt(KEY_REPEAT, repeatMode)
            .apply()
    }

    private fun trackToJson(track: Track): JSONObject = JSONObject().apply {
        put("id", track.id)
        put("title", track.title)
        put("artist", track.artist)
        put("album", track.album)
        put("albumId", track.albumId)
        put("durationMs", track.durationMs)
        put("dataPath", track.dataPath)
        put("artworkUri", track.artworkUri.orEmpty())
        put("trackNumber", track.trackNumber)
        put("year", track.year)
        put("dateAdded", track.dateAdded)
    }

    private fun trackFromJson(json: JSONObject): Track? {
        val dataPath = json.optString("dataPath")
        val id = json.optLong("id", 0L)
        if (id <= 0L && dataPath.isBlank()) return null
        return Track(
            id = id,
            title = json.optString("title", Track.UNKNOWN_TITLE),
            artist = json.optString("artist", Track.UNKNOWN_ARTIST),
            album = json.optString("album", Track.UNKNOWN_ALBUM),
            albumId = json.optLong("albumId", -1L),
            durationMs = json.optLong("durationMs", 0L),
            dataPath = dataPath,
            artworkUri = json.optString("artworkUri").takeIf { it.isNotBlank() },
            trackNumber = json.optInt("trackNumber", 0),
            year = json.optInt("year", 0),
            dateAdded = json.optLong("dateAdded", 0L)
        )
    }

    companion object {
        private const val KEY_QUEUE = "queue"
        private const val KEY_INDEX = "index"
        private const val KEY_POSITION = "position"
        private const val KEY_SHUFFLE = "shuffle"
        private const val KEY_REPEAT = "repeat"
        private const val MAX_QUEUE = 500
    }
}
