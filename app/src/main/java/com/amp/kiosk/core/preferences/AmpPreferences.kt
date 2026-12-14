package com.amp.kiosk.core.preferences

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import org.json.JSONArray

class AmpPreferences(context: Context) {
    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences("amp_kiosk_prefs", Context.MODE_PRIVATE)

    var downloadStorageMode: String
        get() = prefs.getString("download_storage_mode", "sd_card") ?: "sd_card"
        set(value) = prefs.edit { putString("download_storage_mode", value) }

    var downloadCustomUri: String
        get() = prefs.getString("download_custom_uri", "") ?: ""
        set(value) = prefs.edit { putString("download_custom_uri", value) }

    var downloadFtpUrl: String
        get() = prefs.getString("download_ftp_url", "") ?: ""
        set(value) = prefs.edit { putString("download_ftp_url", value) }

    var spotDlServerUrl: String
        get() = prefs.getString("spotdl_server_url", "") ?: ""
        set(value) = prefs.edit { putString("spotdl_server_url", value) }

    var downloadProviderId: String
        get() = prefs.getString("download_provider_id", DEFAULT_PROVIDER_ID) ?: DEFAULT_PROVIDER_ID
        set(value) = prefs.edit { putString("download_provider_id", value) }

    var themeMode: String
        get() = prefs.getString("amp_theme_mode", "dark") ?: "dark"
        set(value) = prefs.edit { putString("amp_theme_mode", value) }

    var accentColorInt: Int
        get() = prefs.getInt("amp_accent_color_int", 0xFFE53935.toInt())
        set(value) = prefs.edit { putInt("amp_accent_color_int", value) }

    var selectedTab: String
        get() = prefs.getString("amp_selected_tab", "home") ?: "home"
        set(value) = prefs.edit { putString("amp_selected_tab", value) }

    var librarySort: String
        get() = prefs.getString("amp_library_sort", "title") ?: "title"
        set(value) = prefs.edit { putString("amp_library_sort", value) }

    var customGreeting: String
        get() = prefs.getString("amp_custom_greeting", "") ?: ""
        set(value) = prefs.edit { putString("amp_custom_greeting", value.trim().take(MAX_GREETING_LENGTH)) }

    var playerBlurRadiusPx: Int
        get() = prefs.getInt("amp_player_blur_radius_px", DEFAULT_BLUR_RADIUS_PX)
            .coerceIn(MIN_BLUR_RADIUS_PX, MAX_BLUR_RADIUS_PX)
        set(value) = prefs.edit {
            putInt(
                "amp_player_blur_radius_px",
                value.coerceIn(MIN_BLUR_RADIUS_PX, MAX_BLUR_RADIUS_PX)
            )
        }

    var hasRequestedAudioPermission: Boolean
        get() = prefs.getBoolean("amp_requested_audio", false)
        set(value) = prefs.edit { putBoolean("amp_requested_audio", value) }

    fun recentSearches(source: String): List<String> =
        readList("amp_recent_searches_$source")

    fun addRecentSearch(source: String, query: String) {
        val clean = query.trim().take(120)
        if (clean.isBlank()) return
        val current = recentSearches(source)
        val updated = (listOf(clean) + current.filterNot { it.equals(clean, ignoreCase = true) })
            .take(MAX_RECENT_SEARCHES)
        writeList("amp_recent_searches_$source", updated)
    }

    fun clearRecentSearches(source: String) {
        prefs.edit { remove("amp_recent_searches_$source") }
    }

    fun recentlyPlayedKeys(): List<String> = readList("amp_recently_played")

    fun addRecentlyPlayed(key: String) {
        if (key.isBlank()) return
        val updated = (listOf(key) + recentlyPlayedKeys().filterNot { it == key }).take(MAX_RECENTLY_PLAYED)
        writeList("amp_recently_played", updated)
    }

    private fun readList(key: String): List<String> {
        val raw = prefs.getString(key, null) ?: return emptyList()
        return runCatching {
            val array = JSONArray(raw)
            buildList {
                for (i in 0 until array.length()) {
                    array.optString(i).takeIf { it.isNotBlank() }?.let(::add)
                }
            }
        }.getOrDefault(emptyList())
    }

    private fun writeList(key: String, values: List<String>) {
        prefs.edit {
            putString(key, JSONArray(values).toString())
        }
    }

    companion object {
        private const val MAX_RECENT_SEARCHES = 8
        private const val MAX_RECENTLY_PLAYED = 24
        private const val MAX_GREETING_LENGTH = 60
        const val MIN_BLUR_RADIUS_PX = 0
        const val MAX_BLUR_RADIUS_PX = 40
        const val DEFAULT_BLUR_RADIUS_PX = 12
        const val DEFAULT_PROVIDER_ID = "local"
    }
}
