package com.amp.kiosk.spotify

import com.amp.kiosk.core.preferences.AmpPreferences
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.net.URLEncoder

/**
 * HTTP client for a self-hosted spotDL (https://github.com/spotDL/spotify-downloader)
 * or Amp-Backend service that resolves Spotify track URIs into downloadable audio streams.
 */
class SpotDlClient(
    private val prefs: AmpPreferences,
    private val httpClient: OkHttpClient = OkHttpClient()
) {
    fun isConfigured(): Boolean = prefs.spotDlServerUrl.trim().startsWith("http")

    suspend fun downloadTrackAudio(
        spotifyUri: String,
        targetFile: File,
        onProgress: (Int) -> Unit = {}
    ): Boolean {
        val base = prefs.spotDlServerUrl.trim().trimEnd('/')
        if (!base.startsWith("http")) return false
        val trackId = spotifyUri.substringAfterLast(":")
        val spotifyUrl = "https://open.spotify.com/track/$trackId"
        val encoded = URLEncoder.encode(spotifyUrl, "UTF-8")
        val candidates = listOf(
            "$base/api/download?url=$encoded",
            "$base/download?url=$encoded"
        )
        for (url in candidates) {
            val ok = runCatching {
                val req = Request.Builder().url(url).get().build()
                httpClient.newCall(req).execute().use { res ->
                    if (!res.isSuccessful) return@use false
                    val body = res.body ?: return@use false
                    val total = body.contentLength()
                    body.byteStream().use { input ->
                        targetFile.outputStream().use { output ->
                            val buffer = ByteArray(8192)
                            var copied = 0L
                            var lastPct = -1
                            while (true) {
                                currentCoroutineContext().ensureActive()
                                val read = input.read(buffer)
                                if (read == -1) break
                                output.write(buffer, 0, read)
                                copied += read
                                val pct = if (total > 0L) {
                                    ((copied * 90L) / total).toInt().coerceIn(0, 90)
                                } else {
                                    -1
                                }
                                if (pct != lastPct) {
                                    lastPct = pct
                                    onProgress(pct)
                                }
                            }
                        }
                    }
                    targetFile.length() > 0L
                }
            }.getOrElse {
                if (it is kotlinx.coroutines.CancellationException) throw it
                false
            }
            if (ok) return true
        }
        return false
    }
}
