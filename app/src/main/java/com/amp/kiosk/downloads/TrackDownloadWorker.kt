package com.amp.kiosk.downloads

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.Data
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.amp.kiosk.data.model.Track
import com.amp.kiosk.downloads.provider.DownloadErrorKind
import com.amp.kiosk.lyrics.OnlineLyricsFetcher
import kotlinx.coroutines.CancellationException

/**
 * Runs one [TrackDownloadManager] download off the main thread. WorkManager
 * owns the lifecycle (survives configuration changes and process death,
 * cancellable via unique-work name). Live progress is published through
 * [TrackDownloadManager.activeDownloads]; the worker result carries the
 * structured error kind for any WorkManager-level observers.
 */
class TrackDownloadWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val track = decodeTrack(inputData) ?: return Result.failure()
        val directUrl = inputData.getString(KEY_DIRECT_URL)
        val taskId = inputData.getString(KEY_TASK_ID)
        val manager = TrackDownloadManager(applicationContext)
        val lrc = runCatching { OnlineLyricsFetcher.readLocalLrc(applicationContext, track) }.getOrNull()
            ?: OnlineLyricsFetcher.fetchSyncedLyrics(track)
        return try {
            val outcome = manager.saveTrackWithLyrics(track, directUrl, lrc, taskId).getOrThrow()
            if (outcome.audioSaved) {
                Result.success()
            } else {
                Result.failure(
                    workDataOf(
                        KEY_ERROR_KIND to (outcome.errorKind ?: DownloadErrorKind.UNKNOWN).name,
                        KEY_ERROR_MESSAGE to (outcome.errorMessage ?: "Download failed")
                    )
                )
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(
                workDataOf(
                    KEY_ERROR_KIND to DownloadErrorKind.UNKNOWN.name,
                    KEY_ERROR_MESSAGE to (e.message ?: "Download failed")
                )
            )
        }
    }

    companion object {
        private const val KEY_TASK_ID = "task_id"
        private const val KEY_DIRECT_URL = "direct_url"
        private const val KEY_ERROR_KIND = "error_kind"
        private const val KEY_ERROR_MESSAGE = "error_message"

        private const val KEY_ID = "id"
        private const val KEY_TITLE = "title"
        private const val KEY_ARTIST = "artist"
        private const val KEY_ALBUM = "album"
        private const val KEY_ALBUM_ID = "album_id"
        private const val KEY_DURATION_MS = "duration_ms"
        private const val KEY_DATA_PATH = "data_path"
        private const val KEY_ARTWORK_URI = "artwork_uri"
        private const val KEY_SPOTIFY_URI = "spotify_uri"

        fun request(track: Track, directUrl: String?, taskId: String) =
            OneTimeWorkRequestBuilder<TrackDownloadWorker>()
                .setInputData(encode(track, directUrl, taskId))
                .build()

        private fun encode(track: Track, directUrl: String?, taskId: String): Data =
            workDataOf(
                KEY_TASK_ID to taskId,
                KEY_DIRECT_URL to directUrl,
                KEY_ID to track.id,
                KEY_TITLE to track.title,
                KEY_ARTIST to track.artist,
                KEY_ALBUM to track.album,
                KEY_ALBUM_ID to track.albumId,
                KEY_DURATION_MS to track.durationMs,
                KEY_DATA_PATH to track.dataPath,
                KEY_ARTWORK_URI to track.artworkUri,
                KEY_SPOTIFY_URI to track.spotifyUri
            )

        private fun decodeTrack(data: Data): Track? {
            val title = data.getString(KEY_TITLE)?.takeIf { it.isNotBlank() } ?: return null
            return Track(
                id = data.getLong(KEY_ID, -1L),
                title = title,
                artist = data.getString(KEY_ARTIST).orEmpty(),
                album = data.getString(KEY_ALBUM).orEmpty(),
                albumId = data.getLong(KEY_ALBUM_ID, -1L),
                durationMs = data.getLong(KEY_DURATION_MS, 0L),
                dataPath = data.getString(KEY_DATA_PATH).orEmpty(),
                artworkUri = data.getString(KEY_ARTWORK_URI),
                spotifyUri = data.getString(KEY_SPOTIFY_URI)
            )
        }
    }
}
