package com.amp.kiosk.spotify

import android.content.Context
import android.content.Intent
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.FormBody
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.security.MessageDigest
import java.security.SecureRandom

class SpotifyAuthManager(
    context: Context,
    private val httpClient: OkHttpClient = OkHttpClient()
) {
    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun getClientId(): String = prefs.getString(KEY_CLIENT_ID, "").orEmpty()

    fun setClientId(clientId: String) {
        prefs.edit().putString(KEY_CLIENT_ID, clientId.trim()).apply()
    }

    fun isConnected(): Boolean = !prefs.getString(KEY_REFRESH_TOKEN, null).isNullOrBlank()

    fun buildAuthorizeIntent(clientId: String): Intent {
        val cleanId = clientId.trim()
        setClientId(cleanId)
        val verifier = PkceHelper.generateCodeVerifier()
        val challenge = PkceHelper.generateCodeChallenge(verifier)
        val state = PkceHelper.generateCodeVerifier(32)
        prefs.edit()
            .putString(KEY_VERIFIER, verifier)
            .putString(KEY_STATE, state)
            .apply()

        val uri = Uri.parse(AUTH_URL).buildUpon()
            .appendQueryParameter("client_id", cleanId)
            .appendQueryParameter("response_type", "code")
            .appendQueryParameter("redirect_uri", REDIRECT_URI)
            .appendQueryParameter("code_challenge_method", "S256")
            .appendQueryParameter("code_challenge", challenge)
            .appendQueryParameter("state", state)
            .appendQueryParameter("scope", SCOPES)
            .build()

        return Intent(Intent.ACTION_VIEW, uri)
    }

    suspend fun handleCallbackUri(uri: Uri): Result<Unit> = withContext(Dispatchers.IO) {
        if (uri.scheme != REDIRECT_SCHEME || uri.host != REDIRECT_HOST) {
            return@withContext Result.failure(IllegalArgumentException("Not a Spotify callback URI"))
        }
        // The custom scheme can be claimed by another app, so verify the
        // one-time state value before trusting any callback parameter.
        val expectedState = prefs.getString(KEY_STATE, null)
        val actualState = uri.getQueryParameter("state")
        if (expectedState.isNullOrBlank() || actualState != expectedState) {
            return@withContext Result.failure(IllegalStateException("Invalid OAuth state"))
        }
        prefs.edit().remove(KEY_STATE).apply()
        uri.getQueryParameter("error")?.let { err ->
            return@withContext Result.failure(IllegalStateException("Spotify auth error: $err"))
        }
        val code = uri.getQueryParameter("code")
            ?: return@withContext Result.failure(IllegalStateException("Missing authorization code"))
        val verifier = prefs.getString(KEY_VERIFIER, null)
            ?: return@withContext Result.failure(IllegalStateException("Missing PKCE verifier"))
        val clientId = getClientId()
        if (clientId.isBlank()) {
            return@withContext Result.failure(IllegalStateException("Missing Spotify Client ID"))
        }

        val body = FormBody.Builder()
            .add("client_id", clientId)
            .add("grant_type", "authorization_code")
            .add("code", code)
            .add("redirect_uri", REDIRECT_URI)
            .add("code_verifier", verifier)
            .build()

        exchangeToken(body).also { prefs.edit().remove(KEY_VERIFIER).apply() }
    }

    suspend fun getValidAccessToken(): String? = sharedRefreshMutex.withLock {
        val token = prefs.getString(KEY_ACCESS_TOKEN, null)
        val expiresAt = prefs.getLong(KEY_EXPIRES_AT, 0L)
        if (!token.isNullOrBlank() && System.currentTimeMillis() < expiresAt - EXPIRY_BUFFER_MS) {
            return@withLock token
        }
        val refreshToken = prefs.getString(KEY_REFRESH_TOKEN, null) ?: return@withLock null
        val clientId = getClientId().takeIf { it.isNotBlank() } ?: return@withLock null

        val body = FormBody.Builder()
            .add("client_id", clientId)
            .add("grant_type", "refresh_token")
            .add("refresh_token", refreshToken)
            .build()

        val result = withContext(Dispatchers.IO) { exchangeToken(body) }
        if (result.isSuccess) prefs.getString(KEY_ACCESS_TOKEN, null) else null
    }

    fun disconnect() {
        prefs.edit()
            .remove(KEY_ACCESS_TOKEN)
            .remove(KEY_REFRESH_TOKEN)
            .remove(KEY_EXPIRES_AT)
            .remove(KEY_VERIFIER)
            .remove(KEY_STATE)
            .apply()
    }

    private fun exchangeToken(body: FormBody): Result<Unit> {
        val request = Request.Builder().url(TOKEN_URL).post(body).build()
        return try {
            httpClient.newCall(request).execute().use { response ->
                val raw = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    return Result.failure(IllegalStateException("Token HTTP ${response.code}: $raw"))
                }
                val json = JSONObject(raw)
                val accessToken = json.getString("access_token")
                val expiresInSec = json.optLong("expires_in", 3600L)
                val newRefresh = json.optString("refresh_token", "").takeIf { it.isNotBlank() }
                    ?: prefs.getString(KEY_REFRESH_TOKEN, null)

                prefs.edit()
                    .putString(KEY_ACCESS_TOKEN, accessToken)
                    .putLong(KEY_EXPIRES_AT, System.currentTimeMillis() + expiresInSec * 1000L)
                    .apply { if (newRefresh != null) putString(KEY_REFRESH_TOKEN, newRefresh) }
                    .apply()
                Result.success(Unit)
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    companion object {
        // Serialise refreshes across every manager instance; the refresh token
        // can rotate, so two parallel refreshes may invalidate each other.
        private val sharedRefreshMutex = Mutex()
        const val REDIRECT_SCHEME = "amp"
        const val REDIRECT_HOST = "callback"
        const val REDIRECT_URI = "$REDIRECT_SCHEME://$REDIRECT_HOST"
        private const val AUTH_URL = "https://accounts.spotify.com/authorize"
        private const val TOKEN_URL = "https://accounts.spotify.com/api/token"
        private const val SCOPES =
            "user-read-playback-state user-modify-playback-state user-read-currently-playing user-library-read user-library-modify playlist-read-private"
        private const val PREFS_NAME = "amp_spotify_auth"
        private const val KEY_CLIENT_ID = "client_id"
        private const val KEY_ACCESS_TOKEN = "access_token"
        private const val KEY_REFRESH_TOKEN = "refresh_token"
        private const val KEY_EXPIRES_AT = "expires_at"
        private const val KEY_VERIFIER = "pkce_verifier"
        private const val KEY_STATE = "oauth_state"
        private const val EXPIRY_BUFFER_MS = 60_000L
    }
}

object PkceHelper {
    private const val VERIFIER_CHARS = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-._~"
    private const val BASE64_URL_ALPHABET = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-_"

    fun generateCodeVerifier(length: Int = 64): String {
        val random = SecureRandom()
        return buildString(length) { repeat(length) { append(VERIFIER_CHARS[random.nextInt(VERIFIER_CHARS.length)]) } }
    }

    fun generateCodeChallenge(verifier: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(verifier.toByteArray(Charsets.US_ASCII))
        return base64UrlNoPad(digest)
    }

    internal fun base64UrlNoPad(bytes: ByteArray): String {
        val out = StringBuilder((bytes.size * 4 + 2) / 3)
        var i = 0
        while (i < bytes.size) {
            val b0 = bytes[i++].toInt() and 0xFF
            val hasB1 = i < bytes.size
            val b1 = if (hasB1) bytes[i++].toInt() and 0xFF else 0
            val hasB2 = i < bytes.size
            val b2 = if (hasB2) bytes[i++].toInt() and 0xFF else 0
            out.append(BASE64_URL_ALPHABET[b0 ushr 2])
            out.append(BASE64_URL_ALPHABET[((b0 and 0x03) shl 4) or (b1 ushr 4)])
            if (hasB1) out.append(BASE64_URL_ALPHABET[((b1 and 0x0F) shl 2) or (b2 ushr 6)])
            if (hasB2) out.append(BASE64_URL_ALPHABET[b2 and 0x3F])
        }
        return out.toString()
    }
}
