package com.amp.kiosk.features.downloads

import android.content.Context
import android.media.MediaMetadataRetriever
import android.os.Bundle
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.core.view.isVisible
import androidx.fragment.app.Fragment
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.amp.kiosk.R
import com.amp.kiosk.core.ui.AmpTheme
import com.amp.kiosk.core.ui.AmpUi
import com.amp.kiosk.core.ui.dp
import com.amp.kiosk.core.util.AmpFormat
import com.amp.kiosk.data.model.Track
import com.amp.kiosk.downloads.DownloadTaskInfo
import com.amp.kiosk.downloads.TrackDownloadManager
import com.amp.kiosk.playback.PlaybackController
import com.google.android.material.progressindicator.LinearProgressIndicator
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/** Downloaded files and live download progress. */
class DownloadsSheetFragment : Fragment() {

    private lateinit var destinationView: TextView
    private lateinit var activeBox: LinearLayout
    private lateinit var activeHeader: LinearLayout
    private lateinit var filesBox: LinearLayout
    private lateinit var filesHeader: LinearLayout
    private var manager: TrackDownloadManager? = null

    private var downloaded: List<DownloadedFile> = emptyList()
    private var loading = false
    private var errorMessage: String? = null
    private var requestGeneration = 0
    private var lastCompletedIds: List<String> = emptyList()

    private data class DownloadedFile(val file: File, val durationMs: Long)

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        val context = requireContext()
        manager = TrackDownloadManager(context)
        val content = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(context.dp(20), context.dp(8), context.dp(20), context.dp(40))
        }

        val header = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        header.addView(
            AmpUi.screenTitle(
                context,
                getString(R.string.downloads_title),
                getString(R.string.downloads_subtitle)
            ),
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        )
        header.addView(
            AmpUi.iconButton(
                context,
                R.drawable.ic_refresh,
                getString(R.string.refresh)
            ) { loadFiles() }
        )
        content.addView(header)

        destinationView = AmpUi.caption(context).apply {
            setPadding(0, context.dp(10), 0, context.dp(6))
        }
        content.addView(destinationView)

        activeHeader = AmpUi.sectionHeader(context, getString(R.string.downloads_active)).apply {
            setPadding(0, context.dp(14), 0, context.dp(6))
        }
        content.addView(activeHeader)
        activeBox = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        content.addView(activeBox)

        filesHeader = AmpUi.sectionHeader(context, getString(R.string.downloads_saved_header)).apply {
            setPadding(0, context.dp(18), 0, context.dp(6))
        }
        content.addView(filesHeader)
        filesBox = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        content.addView(filesBox)

        updateDestination()
        return ScrollView(context).apply {
            isFillViewport = true
            clipToPadding = false
            addView(AmpUi.centeredContent(context, content, maxWidthDp = 760))
        }
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        loadFiles()
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch {
                    TrackDownloadManager.activeDownloads.collectLatest { tasks ->
                        renderActive(tasks)
                        val completed = tasks
                            .filter { it.state == com.amp.kiosk.downloads.provider.DownloadState.COMPLETED }
                            .map { it.id }
                        if (completed != lastCompletedIds) {
                            lastCompletedIds = completed
                            if (completed.isNotEmpty()) loadFiles()
                        }
                    }
                }
            }
        }
    }

    private fun updateDestination() {
        val context = context ?: return
        val destination = manager?.getCurrentDestinationDisplay().orEmpty()
        destinationView.text = getString(R.string.downloads_destination, destination)
    }

    private fun loadFiles() {
        val context = context ?: return
        val currentManager = manager ?: return
        val request = ++requestGeneration
        loading = true
        errorMessage = null
        updateDestination()
        renderFiles()
        viewLifecycleOwner.lifecycleScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    currentManager.listDownloadedTracks().map { file ->
                        DownloadedFile(file, readDuration(file))
                    }
                }
            }
            if (request != requestGeneration || !isAdded) return@launch
            loading = false
            result.fold(
                onSuccess = { files -> downloaded = files },
                onFailure = { error -> errorMessage = error.message ?: context.getString(R.string.downloads_empty_title) }
            )
            renderFiles()
        }
    }

    private fun readDuration(file: File): Long {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(file.absolutePath)
            retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                ?.toLongOrNull() ?: 0L
        } catch (_: Exception) {
            0L
        } finally {
            runCatching { retriever.release() }
        }
    }

    private fun renderActive(tasks: List<DownloadTaskInfo>) {
        val context = context ?: return
        activeBox.removeAllViews()
        val shown = tasks.filter {
            it.state.isActive ||
                it.state == com.amp.kiosk.downloads.provider.DownloadState.FAILED ||
                it.state == com.amp.kiosk.downloads.provider.DownloadState.CANCELLED
        }
        val hasActive = shown.any { it.state.isActive }
        (activeHeader.getChildAt(0) as? TextView)?.text = getString(
            if (hasActive) R.string.downloads_active else R.string.downloads_needs_attention
        )
        activeHeader.isVisible = shown.isNotEmpty()
        activeBox.isVisible = shown.isNotEmpty()
        if (shown.isEmpty()) return
        shown.forEach { task ->
            val card = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(context.dp(16), context.dp(12), context.dp(16), context.dp(12))
            }
            card.addView(AmpUi.titleMedium(context, task.title))
            val statusText = buildString {
                append(getString(stateLabelRes(task.state)))
                if (task.state == com.amp.kiosk.downloads.provider.DownloadState.FAILED) {
                    append(" · ").append(task.status.removePrefix("Failed: ").trim())
                }
            }
            card.addView(AmpUi.caption(context, statusText).apply {
                setPadding(0, context.dp(2), 0, context.dp(8))
            })
            card.addView(LinearProgressIndicator(context).apply {
                max = 100
                isIndeterminate = task.progressPercent < 0 || task.state.isActive && task.progressPercent == 0
                if (task.progressPercent > 0) progress = task.progressPercent
                if (task.state == com.amp.kiosk.downloads.provider.DownloadState.FAILED ||
                    task.state == com.amp.kiosk.downloads.provider.DownloadState.CANCELLED
                ) {
                    isIndeterminate = false
                    progress = 0
                }
                setIndicatorColor(AmpTheme.accentColor(context))
                setTrackColor(
                    com.amp.kiosk.core.ui.AmpColors.withAlpha(
                        AmpTheme.onSurfaceVariant(context),
                        0.16f
                    )
                )
                trackCornerRadius = context.dp(2)
            })
            val actions = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
            }
            if (task.state.isActive) {
                actions.addView(AmpUi.textButton(context, getString(R.string.downloads_cancel)) {
                    TrackDownloadManager.cancelDownload(context, task.id)
                })
            } else if (task.track != null) {
                actions.addView(AmpUi.textButton(context, getString(R.string.downloads_retry)) {
                    TrackDownloadManager.retryDownload(context, task)
                })
            }
            if (actions.childCount > 0) {
                card.addView(actions)
            }
            activeBox.addView(
                AmpUi.card(context, radiusDp = 16, content = card),
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { bottomMargin = context.dp(8) }
            )
        }
    }

    private fun stateLabelRes(state: com.amp.kiosk.downloads.provider.DownloadState): Int = when (state) {
        com.amp.kiosk.downloads.provider.DownloadState.RESOLVING -> R.string.downloads_state_resolving
        com.amp.kiosk.downloads.provider.DownloadState.CHECKING -> R.string.downloads_state_checking
        com.amp.kiosk.downloads.provider.DownloadState.QUEUED -> R.string.downloads_state_queued
        com.amp.kiosk.downloads.provider.DownloadState.DOWNLOADING -> R.string.downloads_state_downloading
        com.amp.kiosk.downloads.provider.DownloadState.PROCESSING -> R.string.downloads_state_processing
        com.amp.kiosk.downloads.provider.DownloadState.COMPLETED -> R.string.downloads_state_completed
        com.amp.kiosk.downloads.provider.DownloadState.FAILED -> R.string.downloads_state_failed
        com.amp.kiosk.downloads.provider.DownloadState.CANCELLED -> R.string.downloads_state_cancelled
        com.amp.kiosk.downloads.provider.DownloadState.IDLE -> R.string.downloads_state_queued
    }

    private fun renderFiles() {
        val context = context ?: return
        filesBox.removeAllViews()
        filesHeader.isVisible = !loading && errorMessage == null
        when {
            loading -> filesBox.addView(
                AmpUi.loadingView(context, getString(R.string.downloads_loading))
            )

            errorMessage != null -> filesBox.addView(
                AmpUi.stateView(
                    context,
                    R.drawable.ic_error_outline,
                    getString(R.string.downloads_empty_title),
                    getString(R.string.library_error_message),
                    getString(R.string.retry)
                ) { loadFiles() }
            )

            downloaded.isEmpty() -> filesBox.addView(
                AmpUi.stateView(
                    context,
                    R.drawable.ic_folder,
                    getString(R.string.downloads_empty_title),
                    getString(R.string.downloads_empty_message)
                )
            )

            else -> {
                val tracks = buildTracks(downloaded)
                downloaded.forEachIndexed { index, item ->
                    filesBox.addView(buildFileRow(context, item, index, tracks))
                }
            }
        }
    }

    private fun buildTracks(files: List<DownloadedFile>): List<Track> = files.mapIndexed { index, item ->
        Track(
            id = -1000L - index,
            title = item.file.nameWithoutExtension,
            artist = getString(R.string.downloaded_music),
            album = getString(R.string.downloads_title),
            albumId = -1L,
            durationMs = item.durationMs,
            dataPath = item.file.absolutePath
        )
    }

    private fun buildFileRow(
        context: Context,
        item: DownloadedFile,
        index: Int,
        tracks: List<Track>
    ): View {
        val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = context.dp(64)
            setPadding(context.dp(12), context.dp(8), context.dp(12), context.dp(8))
            background = AmpUi.selectable(context)
            isClickable = true
            isFocusable = true
            setOnClickListener { PlaybackController.playLocalQueue(tracks, index) }
            contentDescription = getString(R.string.downloads_play_file, item.file.nameWithoutExtension)
        }
        row.addView(
            ImageView(context).apply {
                setImageResource(R.drawable.ic_music_note)
                setColorFilter(AmpTheme.onSurfaceVariant(context))
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            },
            LinearLayout.LayoutParams(context.dp(24), context.dp(24)).apply {
                marginEnd = context.dp(14)
            }
        )
        val column = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            addView(AmpUi.titleMedium(context, item.file.nameWithoutExtension).apply {
                maxLines = 1
                ellipsize = android.text.TextUtils.TruncateAt.END
            })
            val folder = item.file.parentFile?.name.orEmpty()
            val meta = getString(
                R.string.downloads_file_meta,
                AmpFormat.fileSize(context, item.file.length()),
                folder
            )
            addView(AmpUi.caption(context, meta).apply {
                maxLines = 1
                ellipsize = android.text.TextUtils.TruncateAt.END
                setPadding(0, context.dp(2), 0, 0)
            })
        }
        row.addView(column, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        if (item.durationMs > 0) {
            row.addView(AmpUi.caption(context, AmpFormat.duration(item.durationMs)))
        }
        return row
    }
}
