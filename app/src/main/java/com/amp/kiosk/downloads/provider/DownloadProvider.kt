package com.amp.kiosk.downloads.provider

import androidx.annotation.StringRes
import com.amp.kiosk.R
import com.amp.kiosk.core.preferences.AmpPreferences
import com.amp.kiosk.data.model.Track
import com.amp.kiosk.spotify.SpotDlClient
import okhttp3.OkHttpClient
import java.io.File

/** Lifecycle of one download task. Terminal states absorb further transitions. */
enum class DownloadState {
    IDLE,
    RESOLVING,
    CHECKING,
    QUEUED,
    DOWNLOADING,
    PROCESSING,
    COMPLETED,
    FAILED,
    CANCELLED;

    val isTerminal: Boolean get() = this == COMPLETED || this == FAILED || this == CANCELLED
    val isActive: Boolean get() = !isTerminal && this != IDLE

    fun canTransitionTo(next: DownloadState): Boolean {
        if (isTerminal) return false
        if (next == this) return true
        return when (this) {
            IDLE -> next == RESOLVING || next == CANCELLED
            RESOLVING -> next == CHECKING || next == FAILED || next == CANCELLED
            CHECKING -> next == QUEUED || next == DOWNLOADING || next == FAILED || next == CANCELLED
            QUEUED -> next == RESOLVING || next == DOWNLOADING || next == FAILED || next == CANCELLED
            DOWNLOADING -> next == PROCESSING || next == FAILED || next == CANCELLED
            PROCESSING -> next == COMPLETED || next == FAILED || next == CANCELLED
            else -> false
        }
    }
}

enum class DownloadErrorKind {
    NO_AUTHORIZED_SOURCE,
    PROVIDER_UNAVAILABLE,
    NETWORK,
    STORAGE_FULL,
    PERMISSION,
    HTTP,
    IO,
    DUPLICATE,
    CANCELLED,
    UNKNOWN
}

class DownloadException(
    val kind: DownloadErrorKind,
    message: String,
    cause: Throwable? = null
) : Exception(message, cause)

sealed interface ResolvedAudio {
    data class LocalFile(val file: File) : ResolvedAudio
    data class RemoteUrl(val url: String) : ResolvedAudio
    data class BackendFetch(val spotifyUri: String) : ResolvedAudio
}

/**
 * A source AMP is allowed to download from. Implementations only resolve and
 * fetch audio; destination handling (temp file, folder, metadata) stays in
 * `TrackDownloadManager`. UI never talks to providers directly.
 */
interface DownloadProvider {
    val id: String

    @get:StringRes val nameRes: Int

    @get:StringRes val descriptionRes: Int

    /** False means "shown but not selectable" (e.g. unmaintained upstream). */
    val isAvailable: Boolean get() = true

    @get:StringRes val unavailableReasonRes: Int? get() = null

    fun supports(track: Track, directUrl: String?): Boolean

    /** @throws DownloadException with a structured [DownloadErrorKind]. */
    suspend fun resolve(track: Track, directUrl: String?): ResolvedAudio

    /**
     * Transfers [source] into [targetFile] (a `.dl` temp file owned by the
     * engine). Default implementations are handled by the engine for local
     * and remote sources; backend providers override this.
     */
    suspend fun fetchToFile(
        source: ResolvedAudio,
        targetFile: File,
        onProgress: (Int) -> Unit
    ): Unit = throw DownloadException(
        DownloadErrorKind.UNKNOWN,
        "Provider cannot transfer this source"
    )
}

class LocalLibraryProvider : DownloadProvider {
    override val id = "local"
    override val nameRes = R.string.provider_local_name
    override val descriptionRes = R.string.provider_local_desc

    override fun supports(track: Track, directUrl: String?): Boolean =
        localFile(track) != null

    override suspend fun resolve(track: Track, directUrl: String?): ResolvedAudio {
        val file = localFile(track)
            ?: throw DownloadException(
                DownloadErrorKind.NO_AUTHORIZED_SOURCE,
                "Track is not available as a file on this device"
            )
        return ResolvedAudio.LocalFile(file)
    }

    private fun localFile(track: Track): File? {
        val path = track.dataPath
        if (path.isBlank() || path.startsWith("http://") || path.startsWith("https://") ||
            path.startsWith("ftp://") || path.startsWith("content://")
        ) {
            return null
        }
        return File(path).takeIf { it.exists() && it.isFile }
    }
}

class DirectUrlProvider : DownloadProvider {
    override val id = "direct_url"
    override val nameRes = R.string.provider_direct_url_name
    override val descriptionRes = R.string.provider_direct_url_desc

    override fun supports(track: Track, directUrl: String?): Boolean =
        resolveUrl(track, directUrl) != null

    override suspend fun resolve(track: Track, directUrl: String?): ResolvedAudio {
        val url = resolveUrl(track, directUrl)
            ?: throw DownloadException(
                DownloadErrorKind.NO_AUTHORIZED_SOURCE,
                "Track has no direct audio URL"
            )
        return ResolvedAudio.RemoteUrl(url)
    }

    companion object {
        fun resolveUrl(track: Track, directUrl: String?): String? {
            val explicit = directUrl?.takeIf { it.startsWith("http://") || it.startsWith("https://") }
            if (explicit != null) return explicit
            return track.dataPath.takeIf {
                it.startsWith("http://") || it.startsWith("https://")
            }
        }
    }
}

/**
 * Fetches Spotify audio through a spotDL-compatible server the user runs
 * themselves (configured in Settings). AMP never extracts Spotify streams.
 */
class SpotDlBackendProvider(
    private val prefs: AmpPreferences,
    private val httpClient: OkHttpClient = OkHttpClient()
) : DownloadProvider {
    override val id = "spotdl"
    override val nameRes = R.string.provider_spotdl_name
    override val descriptionRes = R.string.provider_spotdl_desc
    override val unavailableReasonRes = R.string.provider_spotdl_unavailable_reason
    override val isAvailable: Boolean get() = SpotDlClient(prefs, httpClient).isConfigured()

    override fun supports(track: Track, directUrl: String?): Boolean =
        isAvailable && !track.spotifyUri.isNullOrBlank()

    override suspend fun resolve(track: Track, directUrl: String?): ResolvedAudio {
        val uri = track.spotifyUri?.takeIf { it.isNotBlank() }
            ?: throw DownloadException(
                DownloadErrorKind.NO_AUTHORIZED_SOURCE,
                "Only Spotify tracks can be fetched through the spotDL backend"
            )
        if (!isAvailable) {
            throw DownloadException(
                DownloadErrorKind.PROVIDER_UNAVAILABLE,
                "No spotDL server is configured in Settings"
            )
        }
        return ResolvedAudio.BackendFetch(uri)
    }

    override suspend fun fetchToFile(
        source: ResolvedAudio,
        targetFile: File,
        onProgress: (Int) -> Unit
    ) {
        val fetch = source as? ResolvedAudio.BackendFetch
            ?: throw DownloadException(DownloadErrorKind.UNKNOWN, "Unexpected source for spotDL backend")
        onProgress(-1)
        if (!SpotDlClient(prefs, httpClient).downloadTrackAudio(fetch.spotifyUri, targetFile)) {
            throw DownloadException(
                DownloadErrorKind.NETWORK,
                "spotDL server failed to return audio"
            )
        }
    }
}

/**
 * SpotiFlyer compatibility placeholder. Investigation (Dec 2026): last
 * release v3.6.4 (Nov 2023), last push Oct 2024, README states SpotiFlyer
 * "won't be getting any more updates" in favour of Soundbound; GPL-3.0; its
 * downloads resolve Spotify tracks to third-party (YouTube/JioSaavn) streams,
 * which AMP must not use. Listed so the choice is explicit, never selectable.
 */
class SpotiFlyerProvider : DownloadProvider {
    override val id = "spotiflyer"
    override val nameRes = R.string.provider_spotflyer_name
    override val descriptionRes = R.string.provider_spotflyer_desc
    override val isAvailable = false
    override val unavailableReasonRes = R.string.provider_spotflyer_unavailable_reason

    override fun supports(track: Track, directUrl: String?): Boolean =
        !track.spotifyUri.isNullOrBlank() || track.isSpotify

    override suspend fun resolve(track: Track, directUrl: String?): ResolvedAudio =
        throw DownloadException(
            DownloadErrorKind.PROVIDER_UNAVAILABLE,
            "SpotiFlyer is unmaintained and its audio sources are not authorized for AMP"
        )
}

object DownloadProviders {

    fun all(
        prefs: AmpPreferences,
        httpClient: OkHttpClient = OkHttpClient()
    ): List<DownloadProvider> = listOf(
        LocalLibraryProvider(),
        DirectUrlProvider(),
        SpotDlBackendProvider(prefs, httpClient),
        SpotiFlyerProvider()
    )

    fun byId(providers: List<DownloadProvider>, id: String?): DownloadProvider? =
        providers.firstOrNull { it.id == id }

    /**
     * The persisted id wins when it is available and supports this track;
     * otherwise the first available supporting provider in list order.
     * Returns null when nothing can legally provide this track.
     */
    fun select(
        providers: List<DownloadProvider>,
        preferredId: String?,
        track: Track,
        directUrl: String?
    ): DownloadProvider? {
        val preferred = byId(providers, preferredId)
        if (preferred != null && preferred.isAvailable && preferred.supports(track, directUrl)) {
            return preferred
        }
        return providers.firstOrNull { it.isAvailable && it.supports(track, directUrl) }
    }

    /** Coerces a stored id to a selectable one so settings never point at a dead provider. */
    fun resolveStoredId(providers: List<DownloadProvider>, storedId: String?): String {
        val stored = byId(providers, storedId)
        if (stored != null && stored.isAvailable) return stored.id
        return providers.firstOrNull { it.isAvailable }?.id ?: AmpPreferences.DEFAULT_PROVIDER_ID
    }
}
