package com.amp.kiosk.downloads

import android.content.Context
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.StatFs
import android.provider.MediaStore
import android.text.format.Formatter
import androidx.documentfile.provider.DocumentFile
import androidx.work.ExistingWorkPolicy
import androidx.work.WorkManager
import com.amp.kiosk.R
import com.amp.kiosk.core.preferences.AmpPreferences
import com.amp.kiosk.data.model.Track
import com.amp.kiosk.downloads.provider.DownloadErrorKind
import com.amp.kiosk.downloads.provider.DownloadException
import com.amp.kiosk.downloads.provider.DownloadProviders
import com.amp.kiosk.downloads.provider.DownloadState
import com.amp.kiosk.downloads.provider.ResolvedAudio
import com.amp.kiosk.lyrics.OnlineLyricsFetcher
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.URL
import java.net.UnknownHostException

data class DownloadOutcome(
    val destinationLabel: String,
    val audioSaved: Boolean,
    val lyricsSaved: Boolean,
    val errorKind: DownloadErrorKind? = null,
    val errorMessage: String? = null
)

data class DownloadTaskInfo(
    val id: String,
    val title: String,
    val artist: String,
    val destinationFolder: String,
    val progressPercent: Int,
    val status: String,
    val state: DownloadState = DownloadState.QUEUED,
    val trackKey: String = "",
    val track: Track? = null,
    val directUrl: String? = null,
    val errorKind: DownloadErrorKind? = null,
    val workName: String? = null
)

class TrackDownloadManager(
    private val context: Context,
    private val prefs: AmpPreferences = AmpPreferences(context),
    private val httpClient: OkHttpClient = OkHttpClient()
) {

    fun getInternalMusicDir(): File {
        // Scoped storage blocks direct writes to public Music on Android 11+.
        // Android 10 still allows it through requestLegacyExternalStorage.
        if (Build.VERSION.SDK_INT <= Build.VERSION_CODES.Q) {
            val publicMusic = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MUSIC)
            val publicTarget = File(publicMusic, "AmpDownloads")
            if ((publicTarget.exists() || publicTarget.mkdirs()) && publicTarget.canWrite()) {
                return publicTarget
            }
        }
        val fallback = context.getExternalFilesDirs(Environment.DIRECTORY_MUSIC).firstOrNull()
            ?: context.filesDir
        return File(fallback, "AmpDownloads").apply { mkdirs() }
    }

    fun getSdCardMusicDir(): File? {
        val dirs = context.getExternalFilesDirs(Environment.DIRECTORY_MUSIC)
        val appSdDir = dirs.drop(1).firstOrNull { dir ->
            dir != null && Environment.isExternalStorageRemovable(dir)
        } ?: return null

        val path = appSdDir.absolutePath
        if (path.contains("/Android/data/")) {
            val sdRoot = path.substringBefore("/Android/data/")
            val publicSdTarget = File(sdRoot, "${Environment.DIRECTORY_MUSIC}/AmpDownloads")
            if ((publicSdTarget.exists() || publicSdTarget.mkdirs()) && publicSdTarget.canWrite()) {
                return publicSdTarget
            }
        }
        return File(appSdDir, "AmpDownloads").apply { mkdirs() }
    }

    fun getDownloadDirectory(): Pair<File, Boolean> {
        return when (prefs.downloadStorageMode) {
            "internal" -> getInternalMusicDir() to false
            else -> {
                val sd = getSdCardMusicDir()
                if (sd != null) sd to true else getInternalMusicDir() to false
            }
        }
    }

    fun getCurrentDestinationDisplay(): String {
        return when (prefs.downloadStorageMode) {
            "custom" -> {
                val uriStr = prefs.downloadCustomUri
                if (uriStr.isBlank()) {
                    context.getString(R.string.settings_storage_not_selected)
                } else {
                    runCatching {
                        DocumentFile.fromTreeUri(context, Uri.parse(uriStr))?.name
                    }.getOrNull()?.takeIf { it.isNotBlank() } ?: uriStr
                }
            }
            "nas_ftp" -> prefs.downloadFtpUrl.ifBlank {
                context.getString(R.string.settings_storage_not_selected)
            }.let(::maskFtpCredentials)
            else -> getDownloadDirectory().first.absolutePath
        }
    }

    /** UI-safe FTP destination: never expose embedded credentials. */
    private fun maskFtpCredentials(raw: String): String {
        val uri = runCatching { Uri.parse(raw) }.getOrNull() ?: return raw
        if (!uri.scheme.equals("ftp", true) || uri.host.isNullOrBlank()) return raw
        val port = if (uri.port > 0) ":${uri.port}" else ""
        return "ftp://${uri.host}$port${uri.path.orEmpty()}"
    }

    fun formatFreeSpace(dir: File?): String {
        if (dir == null) return "Not mounted"
        return try {
            val stat = StatFs(dir.absolutePath)
            "${Formatter.formatShortFileSize(context, stat.availableBytes)} free"
        } catch (_: Exception) {
            "Unavailable"
        }
    }

    fun listDownloadedTracks(): List<File> {
        val dirs = linkedSetOf<File>()
        dirs += getInternalMusicDir()
        getSdCardMusicDir()?.let { dirs += it }
        context.getExternalFilesDirs(Environment.DIRECTORY_MUSIC).filterNotNull().forEach {
            dirs += File(it, "AmpDownloads")
        }
        return dirs
            .filter { it.exists() && it.isDirectory }
            .flatMap { it.listFiles()?.toList().orEmpty() }
            .filter { file ->
                file.isFile &&
                    !file.name.endsWith(".lrc", ignoreCase = true) &&
                    !file.name.endsWith(".part", ignoreCase = true) &&
                    !file.name.endsWith(".dl", ignoreCase = true)
            }
            .distinctBy { it.absolutePath }
            .sortedByDescending { it.lastModified() }
    }

    /**
     * Runs one download end to end on [Dispatchers.IO] under the provider
     * selected in Settings (falling back to the first supporting provider).
     * Audio lands in a cache `.dl` temp file first and is finalized into the
     * configured destination only after a complete transfer, so interrupted
     * downloads never appear as finished songs. CancellationException from
     * WorkManager propagates after the task is marked CANCELLED; other
     * failures are reported inside the returned outcome (audioSaved=false)
     * with the task moved to FAILED and a structured error kind.
     */
    suspend fun saveTrackWithLyrics(
        track: Track,
        audioUrl: String? = null,
        syncedLyrics: String? = null,
        taskIdOverride: String? = null
    ): Result<DownloadOutcome> = withContext(Dispatchers.IO) {
        val safeBase = sanitizeFilename("${track.artist} - ${track.title}")
        val lyricsSaved = if (!syncedLyrics.isNullOrBlank()) {
            OnlineLyricsFetcher.saveLrc(context, track, syncedLyrics)
        } else false

        val taskId = taskIdOverride ?: "${System.currentTimeMillis()}_${track.title.hashCode()}"
        val providers = DownloadProviders.all(prefs, httpClient)
        val provider = DownloadProviders.select(providers, prefs.downloadProviderId, track, audioUrl)
        upsertTask(
            DownloadTaskInfo(
                id = taskId,
                title = track.title,
                artist = track.artist,
                destinationFolder = getCurrentDestinationDisplay(),
                progressPercent = 0,
                status = "Resolving...",
                state = DownloadState.RESOLVING,
                trackKey = track.stableKey,
                track = track,
                directUrl = audioUrl
            )
        )
        if (provider == null) {
            val error = DownloadException(
                DownloadErrorKind.NO_AUTHORIZED_SOURCE,
                "No authorized download source for this track"
            )
            failTask(taskId, error)
            return@withContext Result.success(
                DownloadOutcome(
                    "Lyrics library",
                    audioSaved = false,
                    lyricsSaved = lyricsSaved,
                    errorKind = error.kind,
                    errorMessage = error.message
                )
            )
        }

        try {
            val source = provider.resolve(track, audioUrl)
            transitionTask(taskId, DownloadState.CHECKING, 0, "Checking source...")
            val knownBytes = when (source) {
                is ResolvedAudio.LocalFile -> source.file.length()
                else -> 0L
            }
            ensureFreeSpace(context.cacheDir, knownBytes)
            val ext = extensionFor(source)
            val tempAudio = File(context.cacheDir, "$safeBase.$ext.dl")
            try {
                transitionTask(taskId, DownloadState.DOWNLOADING, 0, "Downloading...")
                when (source) {
                    is ResolvedAudio.LocalFile -> {
                        source.file.inputStream().use { input ->
                            tempAudio.outputStream().use { output ->
                                copyWithProgress(input, output, source.file.length()) { pct ->
                                    updateProgress(taskId, pct, "Downloading...")
                                }
                            }
                        }
                    }
                    is ResolvedAudio.RemoteUrl -> {
                        downloadUrlToFile(source.url, tempAudio) { pct ->
                            updateProgress(taskId, pct, "Downloading...")
                        }
                    }
                    is ResolvedAudio.BackendFetch -> {
                        provider.fetchToFile(source, tempAudio) { pct ->
                            updateProgress(taskId, pct, "Downloading...")
                        }
                    }
                }

                transitionTask(taskId, DownloadState.PROCESSING, 95, "Saving to folder...")
                val destLabel = when (prefs.downloadStorageMode) {
                    "custom" -> writeToCustomTree(tempAudio, "$safeBase.$ext", syncedLyrics, "$safeBase.lrc")
                    "nas_ftp" -> uploadToFtp(tempAudio, "$safeBase.$ext", syncedLyrics, "$safeBase.lrc")
                    else -> {
                        val (dir, _) = getDownloadDirectory()
                        val audioTarget = File(dir, "$safeBase.$ext")
                        tempAudio.copyTo(audioTarget, overwrite = true)
                        if (!syncedLyrics.isNullOrBlank()) {
                            File(dir, "$safeBase.lrc").writeText(syncedLyrics)
                        }
                        MediaScannerConnection.scanFile(
                            context,
                            arrayOf(audioTarget.absolutePath),
                            arrayOf("audio/*")
                        ) { _, _ ->
                            context.contentResolver.notifyChange(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, null)
                        }
                        dir.absolutePath
                    }
                }
                transitionTask(taskId, DownloadState.COMPLETED, 100, "Completed")
                Result.success(DownloadOutcome(destLabel, audioSaved = true, lyricsSaved = lyricsSaved))
            } finally {
                tempAudio.delete()
            }
        } catch (e: CancellationException) {
            transitionTask(taskId, DownloadState.CANCELLED, currentProgress(taskId), "Cancelled", DownloadErrorKind.CANCELLED)
            throw e
        } catch (e: DownloadException) {
            val safe = maskDownloadError(e)
            failTask(taskId, safe)
            Result.success(
                DownloadOutcome(
                    getCurrentDestinationDisplay(),
                    audioSaved = false,
                    lyricsSaved = lyricsSaved,
                    errorKind = safe.kind,
                    errorMessage = safe.message
                )
            )
        } catch (e: Exception) {
            val safeError = maskError(e)
            val wrapped = DownloadException(
                kindFor(safeError),
                safeError.message ?: "Download failed",
                safeError
            )
            failTask(taskId, wrapped)
            Result.success(
                DownloadOutcome(
                    getCurrentDestinationDisplay(),
                    audioSaved = false,
                    lyricsSaved = lyricsSaved,
                    errorKind = wrapped.kind,
                    errorMessage = wrapped.message
                )
            )
        }
    }

    private fun extensionFor(source: ResolvedAudio): String = when (source) {
        is ResolvedAudio.LocalFile -> source.file.extension.ifBlank { "mp3" }
        is ResolvedAudio.RemoteUrl -> source.url.substringBefore('?')
            .substringAfterLast('.', "mp3")
            .takeIf { it.length in 2..5 } ?: "mp3"
        is ResolvedAudio.BackendFetch -> "mp3"
    }

    private fun ensureFreeSpace(dir: File, neededBytes: Long) {
        if (neededBytes <= 0L) return
        val available = runCatching { StatFs(dir.absolutePath).availableBytes }.getOrDefault(Long.MAX_VALUE)
        if (available < neededBytes + STORAGE_RESERVE_BYTES) {
            throw DownloadException(
                DownloadErrorKind.STORAGE_FULL,
                "Not enough free space for this download"
            )
        }
    }

    private fun kindFor(error: Throwable): DownloadErrorKind {
        var current: Throwable? = error
        val seen = mutableSetOf<Throwable>()
        while (current != null && seen.add(current)) {
            when (current) {
                is UnknownHostException, is ConnectException, is SocketTimeoutException ->
                    return DownloadErrorKind.NETWORK
                is SecurityException -> return DownloadErrorKind.PERMISSION
            }
            current = current.cause
        }
        return DownloadErrorKind.IO
    }

    private suspend fun downloadUrlToFile(url: String, target: File, onProgress: (Int) -> Unit) {
        val req = Request.Builder().url(url).get().build()
        httpClient.newCall(req).execute().use { res ->
            if (!res.isSuccessful) {
                throw DownloadException(DownloadErrorKind.HTTP, "Download HTTP ${res.code}")
            }
            val body = res.body ?: throw DownloadException(DownloadErrorKind.HTTP, "Empty response")
            val total = body.contentLength()
            body.byteStream().use { input ->
                target.outputStream().use { output -> copyWithProgress(input, output, total, onProgress) }
            }
        }
    }

    private suspend fun copyWithProgress(input: InputStream, output: OutputStream, totalBytes: Long, onProgress: (Int) -> Unit) {
        val buffer = ByteArray(8192)
        var copied = 0L
        var lastPct = -1
        while (true) {
            currentCoroutineContext().ensureActive()
            val read = input.read(buffer)
            if (read == -1) break
            output.write(buffer, 0, read)
            copied += read
            val pct = if (totalBytes > 0L) ((copied * 90L) / totalBytes).toInt().coerceIn(0, 90) else -1
            if (pct != lastPct) {
                lastPct = pct
                onProgress(pct)
            }
        }
    }

    private suspend fun writeToCustomTree(audioFile: File, audioName: String, lyrics: String?, lrcName: String): String {
        val uriStr = prefs.downloadCustomUri
        if (uriStr.isBlank()) error("No custom folder selected")
        val tree = DocumentFile.fromTreeUri(context, Uri.parse(uriStr)) ?: error("Custom folder unavailable")
        tree.findFile(audioName)?.delete()
        val audioDoc = tree.createFile(audioMime(audioName), audioName) ?: error("Cannot create file")
        context.contentResolver.openOutputStream(audioDoc.uri)?.use { out ->
            audioFile.inputStream().use { copyTransferring(it, out) }
        } ?: error("Cannot write to custom folder")
        if (!lyrics.isNullOrBlank()) {
            tree.findFile(lrcName)?.delete()
            tree.createFile("application/octet-stream", lrcName)?.let { lrcDoc ->
                context.contentResolver.openOutputStream(lrcDoc.uri)?.use { it.write(lyrics.toByteArray()) }
            }
        }
        return tree.name?.takeIf { it.isNotBlank() } ?: uriStr
    }

    private suspend fun uploadToFtp(audioFile: File, audioName: String, lyrics: String?, lrcName: String): String {
        val base = prefs.downloadFtpUrl.trim().trimEnd('/')
        if (!base.startsWith("ftp://", ignoreCase = true)) error("Configure a valid ftp:// URL in Settings")
        val audioConn = URL("$base/${Uri.encode(audioName)}").openConnection().apply {
            connectTimeout = FTP_CONNECT_TIMEOUT_MS
            readTimeout = FTP_READ_TIMEOUT_MS
            doOutput = true
        }
        audioConn.getOutputStream().use { out -> audioFile.inputStream().use { copyTransferring(it, out) } }
        if (!lyrics.isNullOrBlank()) {
            val lrcConn = URL("$base/${Uri.encode(lrcName)}").openConnection().apply {
                connectTimeout = FTP_CONNECT_TIMEOUT_MS
                readTimeout = FTP_READ_TIMEOUT_MS
                doOutput = true
            }
            lrcConn.getOutputStream().use { it.write(lyrics.toByteArray()) }
        }
        return maskFtpCredentials(base)
    }

    private suspend fun copyTransferring(input: InputStream, output: OutputStream) {
        val buffer = ByteArray(8192)
        while (true) {
            currentCoroutineContext().ensureActive()
            val read = input.read(buffer)
            if (read == -1) break
            output.write(buffer, 0, read)
        }
    }

    /** Removes any configured FTP credentials that an exception may echo. */
    private fun maskError(error: Exception): Exception {
        val raw = error.message ?: return error
        val masked = maskSensitiveText(raw)
        return if (masked == raw) error else Exception(masked, error)
    }

    private fun maskDownloadError(error: DownloadException): DownloadException {
        val masked = maskSensitiveText(error.message.orEmpty())
        return if (masked == error.message) error else DownloadException(error.kind, masked, error)
    }

    private fun maskSensitiveText(raw: String): String {
        val configured = prefs.downloadFtpUrl
        var masked = raw
        if (configured.isNotBlank()) {
            masked = masked.replace(configured, maskFtpCredentials(configured))
            val userInfo = runCatching { Uri.parse(configured).userInfo }.getOrNull()
            if (!userInfo.isNullOrBlank()) masked = masked.replace(userInfo, "***")
        }
        masked = masked.replace(Regex("(?i)ftp://[^\\s/@]+@"), "ftp://***@")
        return masked
    }

    private fun audioMime(name: String): String = when (
        name.substringAfterLast('.', "").lowercase()
    ) {
        "wav" -> "audio/wav"
        "flac" -> "audio/flac"
        "ogg", "opus" -> "audio/ogg"
        "m4a", "aac", "mp4" -> "audio/mp4"
        else -> "audio/mpeg"
    }

    private fun sanitizeFilename(raw: String): String =
        raw.replace(Regex("[\\\\/:*?\"<>|]"), "_").trim().ifEmpty { "track_${System.currentTimeMillis()}" }

    companion object {
        private const val FTP_CONNECT_TIMEOUT_MS = 15_000
        private const val FTP_READ_TIMEOUT_MS = 60_000
        private const val STORAGE_RESERVE_BYTES = 1_000_000L
        private val _activeDownloads = MutableStateFlow<List<DownloadTaskInfo>>(emptyList())
        val activeDownloads: StateFlow<List<DownloadTaskInfo>> = _activeDownloads.asStateFlow()

        /**
         * Enqueues a background (WorkManager) download and returns its task
         * id. Fails fast with [DownloadErrorKind.DUPLICATE] when the same
         * track is already downloading. Unique work per track prevents
         * double-enqueue after process death.
         */
        fun startDownload(context: Context, track: Track, directUrl: String? = null): Result<String> {
            val key = track.stableKey
            if (_activeDownloads.value.any { it.trackKey == key && it.state.isActive }) {
                return Result.failure(
                    DownloadException(DownloadErrorKind.DUPLICATE, "Already downloading")
                )
            }
            val taskId = "${System.currentTimeMillis()}_${track.title.hashCode()}"
            val workName = workNameFor(key)
            upsertTask(
                DownloadTaskInfo(
                    id = taskId,
                    title = track.title,
                    artist = track.artist,
                    destinationFolder = TrackDownloadManager(context.applicationContext)
                        .getCurrentDestinationDisplay(),
                    progressPercent = 0,
                    status = "Queued",
                    state = DownloadState.QUEUED,
                    trackKey = key,
                    track = track,
                    directUrl = directUrl,
                    workName = workName
                )
            )
            val workManager = WorkManager.getInstance(context.applicationContext)
            workManager.cancelUniqueWork(workName)
            workManager.enqueueUniqueWork(
                workName,
                ExistingWorkPolicy.KEEP,
                TrackDownloadWorker.request(track, directUrl, taskId)
            )
            return Result.success(taskId)
        }

        fun cancelDownload(context: Context, taskId: String) {
            val task = _activeDownloads.value.firstOrNull { it.id == taskId } ?: return
            task.workName?.let {
                WorkManager.getInstance(context.applicationContext).cancelUniqueWork(it)
            }
            transitionTask(
                taskId,
                DownloadState.CANCELLED,
                task.progressPercent,
                "Cancelled",
                DownloadErrorKind.CANCELLED
            )
        }

        fun retryDownload(context: Context, task: DownloadTaskInfo): Result<String> {
            val track = task.track
                ?: return Result.failure(
                    DownloadException(DownloadErrorKind.UNKNOWN, "Track is no longer available to retry")
                )
            return startDownload(context, track, task.directUrl)
        }

        fun workNameFor(trackKey: String): String =
            "amp_dl_" + trackKey.hashCode().toUInt().toString(16)

        private fun upsertTask(task: DownloadTaskInfo) {
            _activeDownloads.update { list -> (listOf(task) + list.filterNot { it.id == task.id }).take(10) }
        }

        private fun transitionTask(
            id: String,
            to: DownloadState,
            pct: Int,
            status: String,
            kind: DownloadErrorKind? = null
        ) {
            _activeDownloads.update { list ->
                list.map { task ->
                    if (task.id == id && task.state.canTransitionTo(to)) {
                        task.copy(
                            state = to,
                            progressPercent = pct,
                            status = status,
                            errorKind = kind ?: task.errorKind
                        )
                    } else {
                        task
                    }
                }
            }
        }

        private fun failTask(id: String, error: DownloadException) {
            transitionTask(id, DownloadState.FAILED, 0, "Failed: ${error.message}", error.kind)
        }

        private fun currentProgress(id: String): Int =
            _activeDownloads.value.firstOrNull { it.id == id }?.progressPercent ?: 0

        private fun updateProgress(id: String, pct: Int, status: String) {
            _activeDownloads.update { list ->
                list.map { if (it.id == id) it.copy(progressPercent = pct, status = status) else it }
            }
        }
    }
}
