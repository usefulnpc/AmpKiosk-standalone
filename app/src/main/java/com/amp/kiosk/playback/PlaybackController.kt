package com.amp.kiosk.playback

import android.content.ComponentName
import android.content.Context
import android.net.Uri
import androidx.annotation.StringRes
import androidx.core.content.ContextCompat
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.amp.kiosk.R
import com.amp.kiosk.core.preferences.AmpPreferences
import com.amp.kiosk.data.model.Track
import com.amp.kiosk.spotify.SpotifyApiClient
import com.amp.kiosk.spotify.SpotifyAuthManager
import com.amp.kiosk.spotify.SpotifyTrack
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

data class PlaybackUiState(
    val currentTrack: Track? = null,
    val queue: List<Track> = emptyList(),
    val currentIndex: Int = -1,
    val isPlaying: Boolean = false,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val isSpotifyMode: Boolean = false,
    val activeSpotifyDeviceId: String? = null,
    val activeDeviceName: String = "This tablet",
    val shuffleEnabled: Boolean = false,
    val repeatMode: Int = Player.REPEAT_MODE_OFF,
    val serviceReady: Boolean = false,
    val isSpotifyLoading: Boolean = false
) {
    val hasTrack: Boolean get() = currentTrack != null
}

/**
 * Playback façade.
 *
 * - The Media3 controller is connected lazily; a play request made before the
 *   service is ready is queued and replayed instead of being dropped.
 * - Local queues are the source of truth for queue edits and are persisted.
 * - Spotify commands report success/failure to the UI; failures never look
 *   like success.
 */
object PlaybackController {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val _state = MutableStateFlow(PlaybackUiState())
    val state: StateFlow<PlaybackUiState> = _state.asStateFlow()

    private val _events = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val events: SharedFlow<String> = _events.asSharedFlow()

    private var appContext: Context? = null
    private var prefs: AmpPreferences? = null
    private var persistence: PlaybackPersistence? = null
    private var spotifyApi: SpotifyApiClient? = null

    private var controller: MediaController? = null
    private var connecting = false
    private var localQueue: List<Track> = emptyList()
    private var pendingPlay: PendingPlay? = null
    private var tickerJob: Job? = null
    private var spotifyCommandJob: Job? = null
    private var spotifySyncJob: Job? = null
    private var restored = false

    private data class PendingPlay(
        val queue: List<Track>,
        val index: Int,
        val positionMs: Long,
        val play: Boolean,
        val shuffle: Boolean
    )

    /** Lightweight initialisation safe to run from Application.onCreate. */
    fun attach(context: Context) {
        if (appContext != null) return
        val app = context.applicationContext
        appContext = app
        prefs = AmpPreferences(app)
        persistence = PlaybackPersistence(app)
        spotifyApi = SpotifyApiClient(SpotifyAuthManager(app))
        restoreState()
    }

    /** Connects to the media service. Called after first layout or on demand. */
    fun init(context: Context) {
        attach(context)
        ensureConnected()
    }

    private fun restoreState() {
        if (restored) return
        restored = true
        val saved = persistence?.restore() ?: return
        localQueue = saved.queue
        _state.update {
            it.copy(
                queue = saved.queue,
                currentTrack = saved.queue.getOrNull(saved.index),
                currentIndex = saved.index,
                durationMs = saved.queue.getOrNull(saved.index)?.durationMs ?: 0L,
                positionMs = saved.positionMs,
                isPlaying = false,
                isSpotifyMode = false,
                shuffleEnabled = saved.shuffleEnabled,
                repeatMode = saved.repeatMode
            )
        }
    }

    private fun ensureConnected() {
        val context = appContext ?: return
        if (controller != null || connecting) return
        connecting = true
        val token = SessionToken(context, ComponentName(context, AmpPlaybackService::class.java))
        val future = MediaController.Builder(context, token).buildAsync()
        future.addListener({
            connecting = false
            val mediaController = runCatching { future.get() }.getOrNull()
            if (mediaController == null) {
                emitMessage(R.string.msg_playback_unavailable)
                return@addListener
            }
            controller = mediaController
            attachPlayerListener(mediaController)
            _state.update { it.copy(serviceReady = true) }
            applyInitialControllerState(mediaController)
        }, ContextCompat.getMainExecutor(context))
    }

    private fun attachPlayerListener(mediaController: MediaController) {
        mediaController.addListener(object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                if (_state.value.isSpotifyMode) return
                _state.update { it.copy(isPlaying = isPlaying) }
                ensureTicker()
                persist()
            }

            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                if (_state.value.isSpotifyMode) return
                syncFromLocalController(mediaController)
                rememberCurrentTrack()
                persist()
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                if (_state.value.isSpotifyMode) return
                syncFromLocalController(mediaController)
                if (playbackState == Player.STATE_ENDED) {
                    _state.update { it.copy(isPlaying = false) }
                    ensureTicker()
                }
            }

            override fun onPlayerError(error: PlaybackException) {
                _state.update { it.copy(isPlaying = false) }
                ensureTicker()
                emitMessage(R.string.player_error_message)
            }

            override fun onShuffleModeEnabledChanged(shuffleModeEnabled: Boolean) {
                _state.update { it.copy(shuffleEnabled = shuffleModeEnabled) }
            }

            override fun onRepeatModeChanged(repeatMode: Int) {
                _state.update { it.copy(repeatMode = repeatMode) }
                persist()
            }
        })
    }

    private fun applyInitialControllerState(mediaController: MediaController) {
        mediaController.shuffleModeEnabled = _state.value.shuffleEnabled
        mediaController.repeatMode = _state.value.repeatMode

        val pending = pendingPlay
        if (pending != null) {
            pendingPlay = null
            applyLocalQueue(mediaController, pending)
            return
        }
        if (localQueue.isNotEmpty() && mediaController.mediaItemCount == 0) {
            mediaController.setMediaItems(
                localQueue.map(::toMediaItem),
                _state.value.currentIndex.coerceIn(0, localQueue.lastIndex),
                _state.value.positionMs
            )
            mediaController.prepare()
            syncFromLocalController(mediaController)
        } else if (mediaController.mediaItemCount > 0) {
            syncFromLocalController(mediaController)
        }
    }

    fun playLocalQueue(
        tracks: List<Track>,
        startIndex: Int,
        startPositionMs: Long = 0L,
        shuffle: Boolean = false
    ) {
        if (tracks.isEmpty()) return
        val safeIndex = startIndex.coerceIn(0, tracks.lastIndex)
        if (_state.value.isSpotifyMode) {
            spotifyApi?.let { api ->
                scope.launch { api.pause(_state.value.activeSpotifyDeviceId) }
            }
        }
        localQueue = tracks
        if (shuffle) {
            _state.update { it.copy(shuffleEnabled = true) }
        }
        val startTrack = tracks[safeIndex]
        _state.update {
            it.copy(
                isSpotifyMode = false,
                queue = tracks,
                currentIndex = safeIndex,
                currentTrack = startTrack,
                isPlaying = true,
                positionMs = startPositionMs.coerceAtLeast(0L),
                durationMs = startTrack.durationMs,
                activeDeviceName = "This tablet",
                isSpotifyLoading = false
            )
        }
        rememberTrack(startTrack)

        val mediaController = controller
        if (mediaController == null) {
            pendingPlay = PendingPlay(tracks, safeIndex, startPositionMs, play = true, shuffle = shuffle)
            ensureConnected()
            return
        }
        applyLocalQueue(
            mediaController,
            PendingPlay(tracks, safeIndex, startPositionMs, play = true, shuffle = shuffle)
        )
    }

    private fun applyLocalQueue(mediaController: MediaController, request: PendingPlay) {
        if (request.shuffle) mediaController.shuffleModeEnabled = true
        mediaController.setMediaItems(
            request.queue.map(::toMediaItem),
            request.index.coerceIn(0, request.queue.lastIndex),
            request.positionMs.coerceAtLeast(0L)
        )
        mediaController.prepare()
        if (request.play) mediaController.play()
        syncFromLocalController(mediaController)
        persist()
    }

    private fun toMediaItem(track: Track): MediaItem {
        val artwork = track.artworkUri?.takeIf { it.isNotBlank() }?.let(Uri::parse)
        return MediaItem.Builder()
            .setMediaId(track.stableKey)
            .setUri(track.contentUri)
            .setMediaMetadata(
                MediaMetadata.Builder()
                    .setTitle(track.title)
                    .setArtist(track.artist)
                    .setAlbumTitle(track.album)
                    .setArtworkUri(artwork)
                    .build()
            )
            .build()
    }

    private fun syncFromLocalController(mediaController: MediaController) {
        val index = mediaController.currentMediaItemIndex
        val track = localQueue.getOrNull(index)
        val duration = mediaController.duration
            .takeIf { it > 0L }
            ?: track?.durationMs
            ?: _state.value.durationMs
        _state.update {
            it.copy(
                currentIndex = if (index >= 0) index else it.currentIndex,
                currentTrack = track ?: it.currentTrack,
                isPlaying = mediaController.isPlaying,
                positionMs = mediaController.currentPosition.coerceAtLeast(0L),
                durationMs = duration,
                isSpotifyMode = false,
                activeDeviceName = "This tablet"
            )
        }
        ensureTicker()
    }

    fun playSpotifyTracks(tracks: List<SpotifyTrack>, offset: Int) {
        if (tracks.isEmpty()) return
        val api = spotifyApi ?: return
        val safeOffset = offset.coerceIn(0, tracks.lastIndex)
        val mapped = tracks.map { it.toTrack() }
        _state.update { it.copy(isSpotifyLoading = true) }
        spotifyCommandJob?.cancel()
        spotifyCommandJob = scope.launch {
            val devicesResult = api.getDevices()
            val devices = devicesResult.getOrNull()
            val preferred = devices?.firstOrNull { it.isActive } ?: devices?.firstOrNull()
            val deviceId = _state.value.activeSpotifyDeviceId ?: preferred?.id
            if (deviceId == null) {
                _state.update { it.copy(isSpotifyLoading = false) }
                emitMessage(R.string.spotify_no_active_device)
                return@launch
            }
            val deviceName = preferred?.takeIf { it.id == deviceId }?.name

            api.play(deviceId, tracks.map { it.uri }, safeOffset).fold(
                onSuccess = {
                    controller?.pause()
                    _state.update {
                        it.copy(
                            isSpotifyMode = true,
                            queue = mapped,
                            currentIndex = safeOffset,
                            currentTrack = mapped[safeOffset],
                            isPlaying = true,
                            positionMs = 0L,
                            durationMs = mapped[safeOffset].durationMs,
                            activeSpotifyDeviceId = deviceId,
                            activeDeviceName = deviceName ?: it.activeDeviceName,
                            isSpotifyLoading = false
                        )
                    }
                    rememberTrack(mapped[safeOffset])
                    ensureTicker()
                    delay(700L)
                    syncSpotifyState()
                },
                onFailure = { error ->
                    _state.update { it.copy(isSpotifyLoading = false) }
                    emitMessage(spotifyFailureMessage(error))
                }
            )
        }
    }

    fun syncSpotifyState() {
        if (!_state.value.isSpotifyMode) return
        val api = spotifyApi ?: return
        spotifySyncJob?.cancel()
        spotifySyncJob = scope.launch {
            api.getPlaybackState().onSuccess { playback ->
                if (playback == null) return@onSuccess
                val track = playback.track?.toTrack() ?: return@onSuccess
                _state.update {
                    it.copy(
                        isSpotifyMode = true,
                        currentTrack = track,
                        isPlaying = playback.isPlaying,
                        positionMs = playback.progressMs,
                        durationMs = track.durationMs.takeIf { d -> d > 0L } ?: it.durationMs,
                        activeSpotifyDeviceId = playback.device?.id ?: it.activeSpotifyDeviceId,
                        activeDeviceName = playback.device?.name ?: it.activeDeviceName
                    )
                }
                rememberTrack(track)
                ensureTicker()
            }
        }
    }

    fun togglePlayPause() {
        val current = _state.value
        if (current.isSpotifyMode) {
            val api = spotifyApi ?: return
            spotifyCommandJob?.cancel()
            spotifyCommandJob = scope.launch {
                val result = if (current.isPlaying) {
                    api.pause(current.activeSpotifyDeviceId)
                } else {
                    api.play(current.activeSpotifyDeviceId)
                }
                result.fold(
                    onSuccess = {
                        _state.update { it.copy(isPlaying = !current.isPlaying) }
                        ensureTicker()
                    },
                    onFailure = { emitMessage(spotifyFailureMessage(it)) }
                )
            }
            return
        }

        val mediaController = controller
        if (mediaController == null) {
            if (localQueue.isEmpty()) {
                emitMessage(R.string.msg_no_track)
                return
            }
            pendingPlay = PendingPlay(
                queue = localQueue,
                index = current.currentIndex.coerceIn(0, localQueue.lastIndex),
                positionMs = current.positionMs,
                play = true,
                shuffle = current.shuffleEnabled
            )
            _state.update { it.copy(isPlaying = true) }
            ensureConnected()
            return
        }
        if (mediaController.isPlaying) {
            mediaController.pause()
        } else {
            if (mediaController.playbackState == Player.STATE_IDLE) mediaController.prepare()
            mediaController.play()
        }
    }

    fun next() {
        val current = _state.value
        if (current.isSpotifyMode) {
            val api = spotifyApi ?: return
            spotifyCommandJob?.cancel()
            spotifyCommandJob = scope.launch {
                api.next(current.activeSpotifyDeviceId).fold(
                    onSuccess = { delay(450L); syncSpotifyState() },
                    onFailure = { emitMessage(spotifyFailureMessage(it)) }
                )
            }
        } else {
            val mediaController = controller ?: return
            if (mediaController.hasNextMediaItem()) {
                mediaController.seekToNextMediaItem()
            } else if (mediaController.repeatMode == Player.REPEAT_MODE_ALL) {
                mediaController.seekTo(0, 0L)
            }
        }
    }

    fun previous() {
        val current = _state.value
        if (current.isSpotifyMode) {
            val api = spotifyApi ?: return
            spotifyCommandJob?.cancel()
            spotifyCommandJob = scope.launch {
                api.previous(current.activeSpotifyDeviceId).fold(
                    onSuccess = { delay(450L); syncSpotifyState() },
                    onFailure = { emitMessage(spotifyFailureMessage(it)) }
                )
            }
        } else {
            val mediaController = controller ?: return
            if (mediaController.hasPreviousMediaItem()) {
                mediaController.seekToPreviousMediaItem()
            } else {
                mediaController.seekTo(0L)
            }
        }
    }

    fun seekTo(positionMs: Long) {
        val current = _state.value
        val safe = positionMs.coerceAtLeast(0L)
        if (current.isSpotifyMode) {
            val api = spotifyApi ?: return
            _state.update { it.copy(positionMs = safe) }
            scope.launch {
                api.seekTo(safe, current.activeSpotifyDeviceId)
                    .onFailure { emitMessage(spotifyFailureMessage(it)) }
            }
        } else {
            controller?.seekTo(safe)
            _state.update { it.copy(positionMs = safe) }
            persist()
        }
    }

    fun toggleShuffle() {
        val current = _state.value
        val target = !current.shuffleEnabled
        _state.update { it.copy(shuffleEnabled = target) }
        if (current.isSpotifyMode) {
            val api = spotifyApi ?: return
            scope.launch {
                api.setShuffle(target, current.activeSpotifyDeviceId)
                    .onFailure {
                        // Spotify rejected the command: show the real state.
                        _state.update { it.copy(shuffleEnabled = !target) }
                        emitMessage(spotifyFailureMessage(it))
                    }
            }
        } else {
            controller?.shuffleModeEnabled = target
            persist()
        }
    }

    fun cycleRepeat() {
        val current = _state.value
        val previousMode = current.repeatMode
        val nextMode = when (previousMode) {
            Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ALL
            Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE
            else -> Player.REPEAT_MODE_OFF
        }
        _state.update { it.copy(repeatMode = nextMode) }
        if (current.isSpotifyMode) {
            val api = spotifyApi ?: return
            val mode = when (nextMode) {
                Player.REPEAT_MODE_ONE -> "track"
                Player.REPEAT_MODE_ALL -> "context"
                else -> "off"
            }
            scope.launch {
                api.setRepeat(mode, current.activeSpotifyDeviceId)
                    .onFailure {
                        _state.update { it.copy(repeatMode = previousMode) }
                        emitMessage(spotifyFailureMessage(it))
                    }
            }
        } else {
            controller?.repeatMode = nextMode
            persist()
        }
    }

    fun addToQueue(track: Track) {
        val current = _state.value
        if (current.isSpotifyMode) {
            if (track.spotifyUri.isNullOrBlank()) {
                emitMessage(R.string.msg_queue_spotify_owned)
                return
            }
            val api = spotifyApi ?: return
            scope.launch {
                api.addToQueue(track.spotifyUri, current.activeSpotifyDeviceId).fold(
                    onSuccess = { emitMessage(R.string.spotify_added_to_queue) },
                    onFailure = { emitMessage(R.string.spotify_queue_failed) }
                )
            }
            return
        }
        val mediaController = controller
        localQueue = localQueue + track
        if (mediaController != null) {
            mediaController.addMediaItem(toMediaItem(track))
        }
        _state.update { it.copy(queue = localQueue) }
        persist()
        emitMessage(R.string.msg_queue_added)
    }

    fun playNext(track: Track) {
        val current = _state.value
        if (current.isSpotifyMode) {
            addToQueue(track)
            return
        }
        val insertAt = (current.currentIndex + 1).coerceIn(0, localQueue.size)
        val updated = localQueue.toMutableList().apply { add(insertAt, track) }
        localQueue = updated
        controller?.addMediaItem(insertAt, toMediaItem(track))
        _state.update { it.copy(queue = updated) }
        persist()
        emitMessage(R.string.msg_queue_play_next)
    }

    fun removeFromQueue(index: Int) {
        val current = _state.value
        if (current.isSpotifyMode) {
            emitMessage(R.string.msg_queue_spotify_owned)
            return
        }
        if (index !in localQueue.indices) return
        if (index == current.currentIndex) {
            emitMessage(R.string.msg_queue_remove_current)
            return
        }
        localQueue = localQueue.toMutableList().apply { removeAt(index) }
        controller?.removeMediaItem(index)
        val newIndex = when {
            index < current.currentIndex -> current.currentIndex - 1
            else -> current.currentIndex
        }
        _state.update {
            it.copy(
                queue = localQueue,
                currentIndex = newIndex.coerceIn(-1, localQueue.lastIndex),
                currentTrack = localQueue.getOrNull(newIndex) ?: it.currentTrack
            )
        }
        persist()
        emitMessage(R.string.msg_queue_item_removed)
    }

    fun moveQueueItem(fromIndex: Int, toIndex: Int) {
        val current = _state.value
        if (current.isSpotifyMode) {
            emitMessage(R.string.msg_queue_spotify_owned)
            return
        }
        if (fromIndex !in localQueue.indices || toIndex !in localQueue.indices) return
        if (fromIndex == toIndex) return
        val updated = localQueue.toMutableList()
        val item = updated.removeAt(fromIndex)
        updated.add(toIndex, item)
        localQueue = updated
        val oldIndex = current.currentIndex
        val newIndex = when {
            oldIndex < 0 -> oldIndex
            oldIndex == fromIndex -> toIndex
            fromIndex < oldIndex && toIndex >= oldIndex -> oldIndex - 1
            fromIndex > oldIndex && toIndex <= oldIndex -> oldIndex + 1
            else -> oldIndex
        }
        controller?.moveMediaItem(fromIndex, toIndex)
        _state.update {
            it.copy(
                queue = updated,
                currentIndex = newIndex,
                currentTrack = updated.getOrNull(newIndex) ?: it.currentTrack
            )
        }
        persist()
    }

    fun clearQueue() {
        val current = _state.value
        if (current.isSpotifyMode) {
            emitMessage(R.string.msg_queue_spotify_owned)
            return
        }
        if (localQueue.isEmpty()) {
            emitMessage(R.string.msg_queue_empty)
            return
        }
        val currentTrack = current.currentTrack
        if (currentTrack == null) {
            localQueue = emptyList()
            controller?.clearMediaItems()
            _state.update { it.copy(queue = emptyList(), currentIndex = -1) }
            persist()
            emitMessage(R.string.msg_queue_cleared)
            return
        }
        val position = current.positionMs
        localQueue = listOf(currentTrack)
        val mediaController = controller
        if (mediaController != null) {
            mediaController.setMediaItems(
                listOf(toMediaItem(currentTrack)),
                0,
                position.coerceAtLeast(0L)
            )
            mediaController.prepare()
            if (current.isPlaying) mediaController.play()
        }
        _state.update {
            it.copy(queue = localQueue, currentIndex = 0, durationMs = currentTrack.durationMs)
        }
        persist()
        emitMessage(R.string.msg_queue_cleared)
    }

    fun jumpToQueueIndex(index: Int) {
        val current = _state.value
        if (index !in current.queue.indices) return
        if (current.isSpotifyMode) {
            emitMessage(R.string.msg_queue_spotify_owned)
            return
        }
        val mediaController = controller ?: return
        mediaController.seekToDefaultPosition(index)
        mediaController.play()
        _state.update {
            it.copy(
                currentIndex = index,
                currentTrack = current.queue.getOrNull(index),
                positionMs = 0L
            )
        }
        rememberCurrentTrack()
        persist()
    }

    fun setSpotifyDevice(deviceId: String, deviceName: String? = null) {
        val api = spotifyApi ?: return
        val previousId = _state.value.activeSpotifyDeviceId
        val previousName = _state.value.activeDeviceName
        _state.update {
            it.copy(
                activeSpotifyDeviceId = deviceId,
                activeDeviceName = deviceName ?: it.activeDeviceName
            )
        }
        scope.launch {
            api.transferDevice(deviceId, true).fold(
                onSuccess = { delay(450L); syncSpotifyState() },
                onFailure = {
                    _state.update {
                        it.copy(
                            activeSpotifyDeviceId = previousId,
                            activeDeviceName = previousName
                        )
                    }
                    emitMessage(spotifyFailureMessage(it))
                }
            )
        }
    }

    fun setVolumeFromStream(currentVolume: Int, maxVolume: Int) {
        val current = _state.value
        if (!current.isSpotifyMode || maxVolume <= 0) return
        val api = spotifyApi ?: return
        val percent = ((currentVolume * 100f) / maxVolume).toInt().coerceIn(0, 100)
        scope.launch { api.setVolume(percent, current.activeSpotifyDeviceId) }
    }

    private fun ensureTicker() {
        tickerJob?.cancel()
        if (!_state.value.isPlaying) return
        tickerJob = scope.launch {
            var spotifyPolls = 0
            while (isActive) {
                val current = _state.value
                if (!current.isPlaying) break
                if (current.isSpotifyMode) {
                    val duration = current.durationMs.coerceAtLeast(1L)
                    val next = (current.positionMs + 500L).coerceAtMost(duration)
                    _state.update { it.copy(positionMs = next) }
                    spotifyPolls++
                    if (next >= duration || spotifyPolls >= 8) {
                        spotifyPolls = 0
                        syncSpotifyState()
                    }
                } else {
                    val mediaController = controller
                    if (mediaController != null) {
                        val index = mediaController.currentMediaItemIndex
                        val track = localQueue.getOrNull(index)
                        val duration = mediaController.duration
                            .takeIf { it > 0L }
                            ?: track?.durationMs
                            ?: _state.value.durationMs
                        _state.update {
                            it.copy(
                                currentIndex = if (index >= 0) index else it.currentIndex,
                                currentTrack = track ?: it.currentTrack,
                                positionMs = mediaController.currentPosition.coerceAtLeast(0L),
                                durationMs = duration
                            )
                        }
                    }
                }
                delay(500L)
            }
        }
    }

    private fun rememberCurrentTrack() {
        _state.value.currentTrack?.let(::rememberTrack)
    }

    private fun rememberTrack(track: Track) {
        runCatching { prefs?.addRecentlyPlayed(track.stableKey) }
    }

    private fun persist() {
        val persistence = persistence ?: return
        val current = _state.value
        if (current.isSpotifyMode) return
        if (localQueue.isEmpty()) return
        persistence.save(
            queue = localQueue,
            index = current.currentIndex.coerceIn(0, localQueue.lastIndex),
            positionMs = current.positionMs,
            shuffleEnabled = current.shuffleEnabled,
            repeatMode = current.repeatMode
        )
    }

    private fun spotifyFailureMessage(error: Throwable): Int {
        val raw = error.message.orEmpty()
        return when {
            raw.contains("NO_ACTIVE_DEVICE") -> R.string.spotify_no_active_device
            raw.contains("401") || raw.contains("token", ignoreCase = true) ->
                R.string.spotify_session_expired
            else -> R.string.spotify_network_error
        }
    }

    private fun emitMessage(@StringRes messageRes: Int) {
        val text = appContext?.getString(messageRes) ?: return
        _events.tryEmit(text)
    }

    private fun SpotifyTrack.toTrack(): Track = Track(
        id = -1L,
        title = name,
        artist = artists,
        album = album,
        albumId = -1L,
        durationMs = durationMs,
        dataPath = "",
        artworkUri = imageUrl,
        spotifyUri = uri
    )
}
