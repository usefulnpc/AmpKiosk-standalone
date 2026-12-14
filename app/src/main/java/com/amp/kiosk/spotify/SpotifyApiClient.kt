package com.amp.kiosk.spotify

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder

data class SpotifyTrack(
    val id: String,
    val uri: String,
    val name: String,
    val artists: String,
    val album: String,
    val durationMs: Long,
    val imageUrl: String?
)

data class SpotifyDevice(
    val id: String,
    val name: String,
    val type: String,
    val isActive: Boolean,
    val volumePercent: Int
)

data class SpotifyPlaybackState(
    val isPlaying: Boolean,
    val progressMs: Long,
    val track: SpotifyTrack?,
    val device: SpotifyDevice?
)

data class SpotifyQueue(
    val currentlyPlaying: SpotifyTrack?,
    val upcoming: List<SpotifyTrack>
)

class SpotifyApiClient(
    private val authManager: SpotifyAuthManager,
    private val httpClient: OkHttpClient = OkHttpClient()
) {
    suspend fun searchTracks(query: String, limit: Int = 10): Result<List<SpotifyTrack>> = withContext(Dispatchers.IO) {
        val safeLimit = limit.coerceIn(1, 10)
        val encoded = URLEncoder.encode(query, "UTF-8")
        getJson("/v1/search?q=$encoded&type=track&limit=$safeLimit").map { json ->
            val items = json.optJSONObject("tracks")?.optJSONArray("items") ?: return@map emptyList()
            (0 until items.length()).mapNotNull { parseTrack(items.optJSONObject(it)) }
        }
    }

    suspend fun getSavedTracks(limit: Int = 25): Result<List<SpotifyTrack>> = withContext(Dispatchers.IO) {
        val safeLimit = limit.coerceIn(1, 50)
        getJson("/v1/me/tracks?limit=$safeLimit").map { json ->
            val items = json.optJSONArray("items") ?: return@map emptyList()
            (0 until items.length()).mapNotNull { parseTrack(items.optJSONObject(it)?.optJSONObject("track")) }
        }
    }

    suspend fun getDevices(): Result<List<SpotifyDevice>> = withContext(Dispatchers.IO) {
        getJson("/v1/me/player/devices").map { json ->
            val arr = json.optJSONArray("devices") ?: return@map emptyList()
            (0 until arr.length()).mapNotNull { parseDevice(arr.optJSONObject(it)) }
        }
    }

    suspend fun getQueue(): Result<SpotifyQueue> = withContext(Dispatchers.IO) {
        getJson("/v1/me/player/queue").map { json ->
            val items = json.optJSONArray("queue") ?: JSONArray()
            SpotifyQueue(
                currentlyPlaying = parseTrack(json.optJSONObject("currently_playing")),
                upcoming = (0 until items.length()).mapNotNull { parseTrack(items.optJSONObject(it)) }
            )
        }
    }

    suspend fun getPlaybackState(): Result<SpotifyPlaybackState?> = withContext(Dispatchers.IO) {
        val token = authManager.getValidAccessToken()
            ?: return@withContext Result.failure(IllegalStateException("Not connected to Spotify"))
        val req = Request.Builder().url("$BASE_URL/v1/me/player").header("Authorization", "Bearer $token").get().build()
        try {
            httpClient.newCall(req).execute().use { res ->
                if (res.code == 204) return@withContext Result.success(null)
                val body = res.body?.string().orEmpty()
                if (!res.isSuccessful) return@withContext Result.failure(IllegalStateException("Spotify HTTP ${res.code}: $body"))
                val json = JSONObject(body)
                Result.success(
                    SpotifyPlaybackState(
                        isPlaying = json.optBoolean("is_playing", false),
                        progressMs = json.optLong("progress_ms", 0L),
                        track = parseTrack(json.optJSONObject("item")),
                        device = parseDevice(json.optJSONObject("device"))
                    )
                )
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun play(deviceId: String? = null, uris: List<String>? = null, offsetPosition: Int? = null): Result<Unit> =
        withContext(Dispatchers.IO) {
            val dev = deviceId?.takeIf { it.isNotBlank() }?.let { "?device_id=$it" }.orEmpty()
            val payload = JSONObject().apply {
                if (!uris.isNullOrEmpty()) {
                    put("uris", JSONArray(uris))
                    if (offsetPosition != null && offsetPosition in uris.indices) {
                        put("offset", JSONObject().put("position", offsetPosition))
                    }
                }
            }
            sendEmpty("PUT", "/v1/me/player/play$dev", payload.toString().toRequestBody(JSON_MEDIA))
        }

    suspend fun pause(deviceId: String? = null): Result<Unit> = withContext(Dispatchers.IO) {
        val dev = deviceId?.takeIf { it.isNotBlank() }?.let { "?device_id=$it" }.orEmpty()
        sendEmpty("PUT", "/v1/me/player/pause$dev", EMPTY_BODY)
    }

    suspend fun next(deviceId: String? = null): Result<Unit> = withContext(Dispatchers.IO) {
        val dev = deviceId?.takeIf { it.isNotBlank() }?.let { "?device_id=$it" }.orEmpty()
        sendEmpty("POST", "/v1/me/player/next$dev", EMPTY_BODY)
    }

    suspend fun previous(deviceId: String? = null): Result<Unit> = withContext(Dispatchers.IO) {
        val dev = deviceId?.takeIf { it.isNotBlank() }?.let { "?device_id=$it" }.orEmpty()
        sendEmpty("POST", "/v1/me/player/previous$dev", EMPTY_BODY)
    }

    suspend fun seekTo(positionMs: Long, deviceId: String? = null): Result<Unit> = withContext(Dispatchers.IO) {
        val dev = deviceId?.takeIf { it.isNotBlank() }?.let { "&device_id=$it" }.orEmpty()
        sendEmpty("PUT", "/v1/me/player/seek?position_ms=${positionMs.coerceAtLeast(0L)}$dev", EMPTY_BODY)
    }

    suspend fun setVolume(percent: Int, deviceId: String? = null): Result<Unit> = withContext(Dispatchers.IO) {
        val dev = deviceId?.takeIf { it.isNotBlank() }?.let { "&device_id=$it" }.orEmpty()
        sendEmpty("PUT", "/v1/me/player/volume?volume_percent=${percent.coerceIn(0, 100)}$dev", EMPTY_BODY)
    }

    suspend fun setShuffle(enabled: Boolean, deviceId: String? = null): Result<Unit> = withContext(Dispatchers.IO) {
        val dev = deviceId?.takeIf { it.isNotBlank() }?.let { "&device_id=$it" }.orEmpty()
        sendEmpty("PUT", "/v1/me/player/shuffle?state=$enabled$dev", EMPTY_BODY)
    }

    suspend fun setRepeat(mode: String, deviceId: String? = null): Result<Unit> = withContext(Dispatchers.IO) {
        val safe = mode.takeIf { it in setOf("track", "context", "off") } ?: "off"
        val dev = deviceId?.takeIf { it.isNotBlank() }?.let { "&device_id=$it" }.orEmpty()
        sendEmpty("PUT", "/v1/me/player/repeat?state=$safe$dev", EMPTY_BODY)
    }

    suspend fun addToQueue(uri: String, deviceId: String? = null): Result<Unit> = withContext(Dispatchers.IO) {
        val encoded = URLEncoder.encode(uri, "UTF-8")
        val dev = deviceId?.takeIf { it.isNotBlank() }?.let { "&device_id=$it" }.orEmpty()
        sendEmpty("POST", "/v1/me/player/queue?uri=$encoded$dev", EMPTY_BODY)
    }

    suspend fun transferDevice(deviceId: String, play: Boolean = true): Result<Unit> = withContext(Dispatchers.IO) {
        val payload = JSONObject().put("device_ids", JSONArray(listOf(deviceId))).put("play", play)
        sendEmpty("PUT", "/v1/me/player", payload.toString().toRequestBody(JSON_MEDIA))
    }

    private suspend fun getJson(path: String): Result<JSONObject> {
        val token = authManager.getValidAccessToken()
            ?: return Result.failure(IllegalStateException("Not connected to Spotify"))
        val req = Request.Builder().url("$BASE_URL$path").header("Authorization", "Bearer $token").get().build()
        return try {
            httpClient.newCall(req).execute().use { res ->
                val raw = res.body?.string().orEmpty()
                if (!res.isSuccessful) Result.failure(IllegalStateException("Spotify HTTP ${res.code}: $raw"))
                else Result.success(JSONObject(raw))
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    private suspend fun sendEmpty(method: String, path: String, body: RequestBody): Result<Unit> {
        val token = authManager.getValidAccessToken()
            ?: return Result.failure(IllegalStateException("Not connected to Spotify"))
        val req = Request.Builder().url("$BASE_URL$path").header("Authorization", "Bearer $token").method(method, body).build()
        return try {
            httpClient.newCall(req).execute().use { res ->
                if (!res.isSuccessful) Result.failure(IllegalStateException("Spotify HTTP ${res.code}: ${res.body?.string().orEmpty()}"))
                else Result.success(Unit)
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    private fun parseTrack(obj: JSONObject?): SpotifyTrack? {
        if (obj == null) return null
        val id = obj.optString("id")
        val uri = obj.optString("uri")
        if (uri.isBlank()) return null
        val artistsArr = obj.optJSONArray("artists")
        val artists = if (artistsArr != null) {
            (0 until artistsArr.length()).mapNotNull { artistsArr.optJSONObject(it)?.optString("name") }.joinToString(", ")
        } else ""
        val albumObj = obj.optJSONObject("album")
        val images = albumObj?.optJSONArray("images")
        val imageUrl = images?.optJSONObject(0)?.optString("url")?.takeIf { it.isNotBlank() }
        return SpotifyTrack(
            id = id,
            uri = uri,
            name = obj.optString("name", "Unknown"),
            artists = artists.ifBlank { "Unknown Artist" },
            album = albumObj?.optString("name", "").orEmpty(),
            durationMs = obj.optLong("duration_ms", 0L),
            imageUrl = imageUrl
        )
    }

    private fun parseDevice(obj: JSONObject?): SpotifyDevice? {
        if (obj == null) return null
        val id = obj.optString("id")
        if (id.isBlank()) return null
        return SpotifyDevice(
            id = id,
            name = obj.optString("name", "Device"),
            type = obj.optString("type", "Unknown"),
            isActive = obj.optBoolean("is_active", false),
            volumePercent = obj.optInt("volume_percent", 50)
        )
    }

    companion object {
        private const val BASE_URL = "https://api.spotify.com"
        private val JSON_MEDIA = "application/json; charset=utf-8".toMediaType()
        private val EMPTY_BODY = ByteArray(0).toRequestBody(null, 0, 0)
    }
}
