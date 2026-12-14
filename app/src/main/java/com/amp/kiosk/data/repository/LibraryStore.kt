package com.amp.kiosk.data.repository

import android.content.Context
import android.database.ContentObserver
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import com.amp.kiosk.data.model.Album
import com.amp.kiosk.data.model.Artist
import com.amp.kiosk.data.model.Track
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class LibraryState(
    val tracks: List<Track> = emptyList(),
    val albums: List<Album> = emptyList(),
    val artists: List<Artist> = emptyList(),
    val isLoading: Boolean = false,
    val loadedOnce: Boolean = false,
    val permissionDenied: Boolean = false,
    val errorMessage: String? = null,
    val lastUpdatedMs: Long = 0L
) {
    val isEmpty: Boolean get() = loadedOnce && !isLoading && tracks.isEmpty()
}

/**
 * Single source of truth for the on-device music library.
 *
 * Scans once, groups albums/artists off the main thread, and refreshes when
 * MediaStore changes. Screens observe [state] instead of running their own
 * repository scans, which keeps permission, empty and error handling
 * consistent across the app.
 */
object LibraryStore {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val _state = MutableStateFlow(LibraryState())
    val state: StateFlow<LibraryState> = _state.asStateFlow()

    private var appContext: Context? = null
    private var repository: MediaStoreLibraryRepository? = null
    private var refreshJob: Job? = null
    private var debounceJob: Job? = null
    private var observer: ContentObserver? = null
    private var generation = 0

    fun init(context: Context) {
        if (appContext != null) return
        val app = context.applicationContext
        appContext = app
        repository = MediaStoreLibraryRepository(app)
        registerObserver(app)
        refresh()
    }

    /** Re-reads MediaStore. Safe to call from UI actions. */
    fun refresh() {
        val repo = repository ?: return
        val requestId = ++generation
        refreshJob?.cancel()
        refreshJob = scope.launch {
            _state.update { it.copy(isLoading = true, errorMessage = null) }
            val result = repo.queryTracks()
            if (requestId != generation) return@launch
            when {
                result.failure is LibraryFailure.PermissionDenied -> {
                    _state.update {
                        it.copy(
                            tracks = emptyList(),
                            albums = emptyList(),
                            artists = emptyList(),
                            isLoading = false,
                            loadedOnce = true,
                            permissionDenied = true,
                            errorMessage = null,
                            lastUpdatedMs = System.currentTimeMillis()
                        )
                    }
                }

                result.failure is LibraryFailure.QueryFailed -> {
                    _state.update {
                        it.copy(
                            isLoading = false,
                            loadedOnce = true,
                            permissionDenied = false,
                            errorMessage = result.failure.message ?: "MediaStore query failed",
                            lastUpdatedMs = System.currentTimeMillis()
                        )
                    }
                }

                else -> {
                    val grouped = withContext(Dispatchers.Default) {
                        repo.groupAlbums(result.tracks) to repo.groupArtists(result.tracks)
                    }
                    _state.update {
                        it.copy(
                            tracks = result.tracks,
                            albums = grouped.first,
                            artists = grouped.second,
                            isLoading = false,
                            loadedOnce = true,
                            permissionDenied = false,
                            errorMessage = null,
                            lastUpdatedMs = System.currentTimeMillis()
                        )
                    }
                }
            }
        }
    }

    fun findTrack(stableKey: String): Track? =
        _state.value.tracks.firstOrNull { it.stableKey == stableKey }

    fun tracksForKeys(keys: List<String>): List<Track> {
        if (keys.isEmpty()) return emptyList()
        val byKey = _state.value.tracks.associateBy { it.stableKey }
        return keys.mapNotNull { byKey[it] }
    }

    fun findAlbum(albumId: Long, albumName: String): Album? =
        _state.value.albums.firstOrNull { it.id == albumId && it.name == albumName }
            ?: _state.value.albums.firstOrNull { it.id == albumId }

    fun findArtist(name: String): Artist? =
        _state.value.artists.firstOrNull { it.name.equals(name, ignoreCase = true) }

    private fun registerObserver(context: Context) {
        if (observer != null) return
        val contentObserver = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean, uri: Uri?) {
                scheduleRefresh()
            }
        }
        val resolver = context.contentResolver
        resolver.registerContentObserver(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, true, contentObserver)
        resolver.registerContentObserver(MediaStore.Audio.Media.INTERNAL_CONTENT_URI, true, contentObserver)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            resolver.registerContentObserver(
                MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL),
                true,
                contentObserver
            )
        }
        observer = contentObserver
    }

    private fun scheduleRefresh() {
        debounceJob?.cancel()
        debounceJob = scope.launch {
            delay(600L)
            refresh()
        }
    }
}
