package com.amp.kiosk.lyrics

import android.content.Context
import android.util.LruCache
import com.amp.kiosk.BuildConfig
import com.amp.kiosk.data.model.Track
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.URLEncoder

enum class LyricsSource { LOCAL_FILE, LRCLIB }

sealed interface LyricsResult {
    data class Found(
        val text: String,
        val synced: Boolean,
        val source: LyricsSource
    ) : LyricsResult

    data object NotFound : LyricsResult
    data class Error(val message: String?) : LyricsResult
}

object OnlineLyricsFetcher {
    private val httpClient = OkHttpClient()
    private val cache = LruCache<String, LyricsResult.Found>(40)

    fun readLocalLrc(context: Context, track: Track): String? {
        return runCatching {
            if (track.dataPath.isNotBlank() && !track.dataPath.startsWith("http")) {
                val sidecar = File(track.dataPath).let { f ->
                    f.parentFile?.resolve("${f.nameWithoutExtension}.lrc")
                }
                if (sidecar != null && sidecar.exists()) return sidecar.readText()
            }
            val appLrc = File(File(context.filesDir, "lyrics"), "${safeName(track)}.lrc")
            if (appLrc.exists()) appLrc.readText() else null
        }.getOrNull()
    }

    fun saveLrc(context: Context, track: Track, lrc: String): Boolean {
        return runCatching {
            val dir = File(context.filesDir, "lyrics").apply { mkdirs() }
            File(dir, "${safeName(track)}.lrc").writeText(lrc)
            true
        }.getOrDefault(false)
    }

    /**
     * Resolves lyrics with an explicit result so the player can distinguish
     * "not found" from "network error" and can show synced/unsynced state.
     * Local .lrc files always win over the network.
     */
    suspend fun loadLyrics(context: Context, track: Track, forceRefresh: Boolean = false): LyricsResult {
        val local = readLocalLrc(context, track)
        if (!local.isNullOrBlank()) {
            return LyricsResult.Found(
                text = local,
                synced = LrcParser.parse(local).isNotEmpty(),
                source = LyricsSource.LOCAL_FILE
            )
        }
        if (track.title.isBlank()) return LyricsResult.NotFound
        val key = "${track.title}|${track.artist}|${track.album}|${track.durationMs}"
        if (!forceRefresh) cache.get(key)?.let { return it }

        return withContext(Dispatchers.IO) {
            try {
                val primaryArtist = track.artist.substringBefore(",").trim()
                val found = fetchExact(track.title, primaryArtist, track.album, track.durationMs)
                    ?: fetchSearch(track.title, primaryArtist)
                if (found == null) LyricsResult.NotFound else {
                    cache.put(key, found)
                    found
                }
            } catch (e: Exception) {
                LyricsResult.Error(e.message)
            }
        }
    }

    /** Backwards-compatible helper used by the download pipeline. */
    suspend fun fetchSyncedLyrics(track: Track): String? {
        if (track.title.isBlank()) return null
        val key = "${track.title}|${track.artist}|${track.durationMs}"
        cache.get(key)?.let { if (it.synced) return it.text }
        return withContext(Dispatchers.IO) {
            try {
                val primaryArtist = track.artist.substringBefore(",").trim()
                val found = fetchExact(track.title, primaryArtist, track.album, track.durationMs)
                    ?: fetchSearch(track.title, primaryArtist)
                if (found != null) cache.put(key, found)
                found?.takeIf { it.synced }?.text
            } catch (_: Exception) {
                null
            }
        }
    }

    private fun fetchExact(
        title: String,
        artist: String,
        album: String,
        durationMs: Long
    ): LyricsResult.Found? {
        val url = "https://lrclib.net/api/get?artist_name=${enc(artist)}&track_name=${enc(title)}" +
            "&album_name=${enc(album)}&duration=${(durationMs / 1000L).coerceAtLeast(0L)}"
        val request = Request.Builder().url(url).header("User-Agent", USER_AGENT).get().build()
        httpClient.newCall(request).execute().use { response ->
            if (!response.isSuccessful) return null
            return parseFound(JSONObject(response.body?.string().orEmpty()))
        }
    }

    private fun fetchSearch(title: String, artist: String): LyricsResult.Found? {
        val cleanTitle = title.substringBefore(" - ").substringBefore(" (").trim()
        val url = "https://lrclib.net/api/search?track_name=${enc(cleanTitle)}&artist_name=${enc(artist)}"
        val request = Request.Builder().url(url).header("User-Agent", USER_AGENT).get().build()
        httpClient.newCall(request).execute().use { response ->
            if (!response.isSuccessful) return null
            val array = JSONArray(response.body?.string().orEmpty())
            var firstPlain: LyricsResult.Found? = null
            for (i in 0 until array.length()) {
                val found = parseFound(array.optJSONObject(i)) ?: continue
                if (found.synced) return found
                if (firstPlain == null) firstPlain = found
            }
            return firstPlain
        }
    }

    private fun parseFound(json: JSONObject?): LyricsResult.Found? {
        if (json == null) return null
        val synced = json.optString("syncedLyrics")
            .takeIf { it.isNotBlank() && it != "null" }
        if (synced != null) {
            return LyricsResult.Found(synced, synced = true, source = LyricsSource.LRCLIB)
        }
        val plain = json.optString("plainLyrics")
            .takeIf { it.isNotBlank() && it != "null" }
        return plain?.let { LyricsResult.Found(it, synced = false, source = LyricsSource.LRCLIB) }
    }

    private fun enc(value: String): String = URLEncoder.encode(value, "UTF-8")

    private fun safeName(track: Track): String =
        "${track.artist} - ${track.title}".replace(Regex("[\\\\/:*?\"<>|]"), "_").trim()

    private val USER_AGENT = "AmpKiosk/${BuildConfig.VERSION_NAME} (https://github.com/usefulnpc)"
}
