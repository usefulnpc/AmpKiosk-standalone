package com.amp.kiosk.features.player

import android.content.Context
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.view.isVisible
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.ItemTouchHelper
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.amp.kiosk.R
import com.amp.kiosk.core.ui.AmpColors
import com.amp.kiosk.core.ui.AmpGlide
import com.amp.kiosk.core.ui.AmpTheme
import com.amp.kiosk.core.ui.AmpUi
import com.amp.kiosk.core.ui.dp
import com.amp.kiosk.core.ui.dpF
import com.amp.kiosk.data.model.Track
import com.amp.kiosk.playback.PlaybackController
import com.amp.kiosk.playback.PlaybackUiState
import com.amp.kiosk.spotify.SpotifyApiClient
import com.amp.kiosk.spotify.SpotifyAuthManager
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.bottomsheet.BottomSheetDialogFragment
import com.google.android.material.button.MaterialButton
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.progressindicator.LinearProgressIndicator
import kotlinx.coroutines.launch

/**
 * Queue sheet. Local queues are reorderable/removable; Spotify owns its own
 * queue, so its view is explicitly read-only and fetched from the Web API.
 */
class QueueSheetFragment : BottomSheetDialogFragment() {

    private lateinit var titleView: TextView
    private lateinit var countView: TextView
    private lateinit var noteView: TextView
    private lateinit var progress: LinearProgressIndicator
    private lateinit var listHost: FrameLayout
    private lateinit var recycler: RecyclerView
    private lateinit var stateHost: LinearLayout
    private lateinit var clearButton: MaterialButton
    private lateinit var refreshButton: View
    private lateinit var adapter: QueueAdapter
    private var touchHelper: ItemTouchHelper? = null

    private var lastTracks: List<Track> = emptyList()
    private var lastIndex = Int.MIN_VALUE
    private var lastReadOnly = false

    private var spotifyTracks: List<Track> = emptyList()
    private var spotifyHasCurrent = false
    private var spotifyLoading = false
    private var spotifyError = false
    private var spotifyLoaded = false
    private var spotifyRequest = 0

    override fun getTheme(): Int =
        if (AmpTheme.isDark(requireContext())) R.style.Theme_AmpKiosk_BottomSheet
        else R.style.Theme_AmpKiosk_BottomSheet_Light

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        val context = requireContext()
        val root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(context.dp(16), context.dp(8), context.dp(16), context.dp(12))
        }

        root.addView(View(context).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = context.dpF(2)
                setColor(AmpColors.withAlpha(AmpTheme.onSurfaceVariant(context), 0.55f))
            }
            layoutParams = LinearLayout.LayoutParams(context.dp(36), context.dp(4)).apply {
                gravity = Gravity.CENTER_HORIZONTAL
            }
        })

        val header = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, context.dp(16), 0, context.dp(4))
        }
        val titleColumn = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
        }
        titleView = AmpUi.titleLarge(context, getString(R.string.queue_title)).apply {
            androidx.core.view.ViewCompat.setAccessibilityHeading(this, true)
        }
        countView = AmpUi.caption(context).apply {
            setPadding(0, context.dp(2), 0, 0)
        }
        titleColumn.addView(titleView)
        titleColumn.addView(countView)
        header.addView(
            titleColumn,
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        )
        refreshButton = AmpUi.iconButton(
            context,
            R.drawable.ic_refresh,
            getString(R.string.refresh)
        ) { loadSpotifyQueue() }.apply { isVisible = false }
        header.addView(refreshButton)
        clearButton = AmpUi.textButton(context, getString(R.string.clear)) { confirmClear() }
        header.addView(clearButton)
        root.addView(header)

        progress = AmpUi.progressLine(context).apply {
            isVisible = false
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        }
        root.addView(progress)

        noteView = AmpUi.caption(context).apply {
            setText(R.string.queue_spotify_note)
            setPadding(0, context.dp(6), 0, context.dp(6))
            isVisible = false
        }
        root.addView(noteView)

        val screenHeight = resources.displayMetrics.heightPixels
        val listHeight = (screenHeight * 0.58f).toInt()
            .coerceIn(context.dp(220), context.dp(560))
        listHost = FrameLayout(context)
        recycler = RecyclerView(context).apply {
            layoutManager = LinearLayoutManager(context)
            setHasFixedSize(true)
            clipToPadding = false
            itemAnimator = null
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        }
        adapter = QueueAdapter(
            onPlay = { index -> PlaybackController.jumpToQueueIndex(index) },
            onRemove = { index -> PlaybackController.removeFromQueue(index) },
            onStartDrag = { holder -> touchHelper?.startDrag(holder) }
        )
        recycler.adapter = adapter
        stateHost = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        }
        listHost.addView(recycler)
        listHost.addView(stateHost)
        root.addView(
            listHost,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, listHeight)
        )

        touchHelper = ItemTouchHelper(object : ItemTouchHelper.Callback() {
            override fun isLongPressDragEnabled(): Boolean = false

            override fun getMovementFlags(
                recyclerView: RecyclerView,
                viewHolder: RecyclerView.ViewHolder
            ): Int {
                if (lastReadOnly) return 0
                return makeMovementFlags(
                    ItemTouchHelper.UP or ItemTouchHelper.DOWN,
                    0
                )
            }

            override fun onMove(
                recyclerView: RecyclerView,
                viewHolder: RecyclerView.ViewHolder,
                target: RecyclerView.ViewHolder
            ): Boolean {
                if (lastReadOnly) return false
                val from = viewHolder.bindingAdapterPosition
                val to = target.bindingAdapterPosition
                if (from == RecyclerView.NO_POSITION || to == RecyclerView.NO_POSITION) return false
                adapter.moveItem(from, to)
                lastTracks = adapter.items()
                lastIndex = adapter.currentIndex
                PlaybackController.moveQueueItem(from, to)
                return true
            }

            override fun onSwiped(viewHolder: RecyclerView.ViewHolder, direction: Int) = Unit
        }).also { it.attachToRecyclerView(recycler) }

        return root
    }

    override fun onStart() {
        super.onStart()
        // A queue is content-first: open fully expanded instead of leaving the
        // user with only the drag handle visible.
        (dialog as? BottomSheetDialog)?.behavior?.apply {
            skipCollapsed = true
            peekHeight = (resources.displayMetrics.heightPixels * 0.6f).toInt()
            state = BottomSheetBehavior.STATE_EXPANDED
        }
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                PlaybackController.state.collect { render(it) }
            }
        }
        render(PlaybackController.state.value)
    }

    private fun render(state: PlaybackUiState) {
        if (!::adapter.isInitialized) return
        val readOnly = state.isSpotifyMode
        if (readOnly && !spotifyLoaded && !spotifyLoading) {
            loadSpotifyQueue()
        }

        val tracks = if (readOnly) spotifyTracks else state.queue
        val currentIndex = when {
            readOnly -> if (spotifyHasCurrent) 0 else -1
            else -> state.currentIndex
        }
        val count = if (readOnly) spotifyTracks.size else state.queue.size
        countView.text = resources.getQuantityString(R.plurals.queue_count, count, count)
        noteView.isVisible = readOnly
        refreshButton.isVisible = readOnly
        clearButton.isVisible = !readOnly && state.queue.isNotEmpty()

        if (tracks != lastTracks || readOnly != lastReadOnly) {
            lastTracks = tracks
            lastIndex = currentIndex
            lastReadOnly = readOnly
            adapter.submit(tracks, currentIndex, readOnly)
        } else if (currentIndex != lastIndex) {
            lastIndex = currentIndex
            adapter.setCurrentIndex(currentIndex)
        }

        val showState = when {
            readOnly && spotifyLoading -> true
            readOnly && spotifyError -> true
            else -> tracks.isEmpty()
        }
        recycler.isVisible = !showState
        stateHost.isVisible = showState
        progress.isVisible = readOnly && spotifyLoading
        renderState(readOnly, tracks.isEmpty())
    }

    private fun renderState(readOnly: Boolean, empty: Boolean) {
        val context = requireContext()
        stateHost.removeAllViews()
        when {
            readOnly && spotifyLoading -> stateHost.addView(
                AmpUi.loadingView(context, getString(R.string.queue_spotify_loading))
            )

            readOnly && spotifyError -> stateHost.addView(
                AmpUi.stateView(
                    context,
                    R.drawable.ic_wifi_off,
                    getString(R.string.queue_spotify_error),
                    getString(R.string.spotify_network_error),
                    getString(R.string.retry)
                ) { loadSpotifyQueue() }
            )

            empty -> stateHost.addView(
                AmpUi.stateView(
                    context,
                    R.drawable.ic_queue,
                    getString(R.string.queue_empty_title),
                    getString(R.string.queue_empty_message)
                )
            )
        }
    }

    private fun confirmClear() {
        val context = requireContext()
        MaterialAlertDialogBuilder(context)
            .setTitle(R.string.clear_queue)
            .setMessage(R.string.queue_clear_confirm)
            .setPositiveButton(R.string.clear) { _, _ -> PlaybackController.clearQueue() }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun loadSpotifyQueue() {
        val context = context ?: return
        val request = ++spotifyRequest
        spotifyLoaded = true
        spotifyLoading = true
        spotifyError = false
        render(PlaybackController.state.value)
        viewLifecycleOwner.lifecycleScope.launch {
            val auth = SpotifyAuthManager(context)
            if (!auth.isConnected()) {
                if (request == spotifyRequest) {
                    spotifyLoading = false
                    spotifyError = true
                    render(PlaybackController.state.value)
                }
                return@launch
            }
            val result = SpotifyApiClient(auth).getQueue()
            if (request != spotifyRequest) return@launch
            spotifyLoading = false
            result.fold(
                onSuccess = { queue ->
                    spotifyError = false
                    spotifyHasCurrent = queue.currentlyPlaying != null
                    spotifyTracks = buildList {
                        queue.currentlyPlaying?.let { add(it.toTrack()) }
                        queue.upcoming.forEach { add(it.toTrack()) }
                    }
                    lastTracks = emptyList()
                    render(PlaybackController.state.value)
                },
                onFailure = {
                    spotifyError = true
                    spotifyHasCurrent = false
                    spotifyTracks = emptyList()
                    lastTracks = emptyList()
                    render(PlaybackController.state.value)
                }
            )
        }
    }

    private fun com.amp.kiosk.spotify.SpotifyTrack.toTrack(): Track = Track(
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

    private class QueueAdapter(
        private val onPlay: (Int) -> Unit,
        private val onRemove: (Int) -> Unit,
        private val onStartDrag: (RecyclerView.ViewHolder) -> Unit
    ) : RecyclerView.Adapter<QueueAdapter.VH>() {

        private val tracks = mutableListOf<Track>()
        var currentIndex: Int = -1
            private set
        private var readOnly = false

        fun items(): List<Track> = tracks.toList()

        fun submit(newItems: List<Track>, current: Int, isReadOnly: Boolean) {
            tracks.clear()
            tracks.addAll(newItems)
            currentIndex = current
            readOnly = isReadOnly
            notifyDataSetChanged()
        }

        fun setCurrentIndex(index: Int) {
            if (currentIndex == index) return
            currentIndex = index
            notifyDataSetChanged()
        }

        fun moveItem(from: Int, to: Int) {
            if (from !in tracks.indices || to !in tracks.indices || from == to) return
            val item = tracks.removeAt(from)
            tracks.add(to, item)
            notifyItemMoved(from, to)
        }

        class VH(
            root: View,
            val positionView: TextView,
            val playingIcon: ImageView,
            val art: ImageView,
            val title: TextView,
            val subtitle: TextView,
            val remove: View?,
            val dragHandle: View?
        ) : RecyclerView.ViewHolder(root)

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
            val context = parent.context
            val row = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                layoutParams = RecyclerView.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                )
                minimumHeight = context.dp(60)
                setPadding(context.dp(6), context.dp(4), context.dp(2), context.dp(4))
                background = AmpUi.selectable(context)
                isClickable = true
                isFocusable = true
            }
            val positionView = AmpUi.caption(context).apply {
                gravity = Gravity.CENTER
                minWidth = context.dp(20)
            }
            val playingIcon = ImageView(context).apply {
                setImageResource(R.drawable.ic_play)
                setColorFilter(AmpTheme.accentColor(context))
                layoutParams = LinearLayout.LayoutParams(context.dp(18), context.dp(18))
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                isVisible = false
            }
            val art = ImageView(context).apply {
                layoutParams = LinearLayout.LayoutParams(context.dp(44), context.dp(44)).apply {
                    marginStart = context.dp(6)
                }
                scaleType = ImageView.ScaleType.CENTER_CROP
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            }
            val column = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(context.dp(12), 0, context.dp(8), 0)
            }
            val title = AmpUi.titleMedium(context).apply {
                maxLines = 1
                ellipsize = android.text.TextUtils.TruncateAt.END
            }
            val subtitle = AmpUi.caption(context).apply {
                maxLines = 1
                ellipsize = android.text.TextUtils.TruncateAt.END
                setPadding(0, context.dp(1), 0, 0)
            }
            column.addView(title)
            column.addView(subtitle)
            row.addView(positionView, LinearLayout.LayoutParams(context.dp(20), context.dp(20)))
            row.addView(playingIcon)
            row.addView(art)
            row.addView(column, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            val remove = AmpUi.iconButton(
                context,
                R.drawable.ic_remove_circle,
                context.getString(R.string.remove_from_queue),
                tint = AmpTheme.onSurfaceVariant(context)
            ) { }
            row.addView(remove, LinearLayout.LayoutParams(context.dp(48), context.dp(48)))
            val dragHandle = ImageView(context).apply {
                setImageResource(R.drawable.ic_drag_handle)
                setColorFilter(AmpTheme.onSurfaceVariant(context))
                contentDescription = context.getString(R.string.queue_reorder_hint)
                setPadding(context.dp(12), context.dp(12), context.dp(12), context.dp(12))
            }
            row.addView(dragHandle, LinearLayout.LayoutParams(context.dp(48), context.dp(48)))
            return VH(row, positionView, playingIcon, art, title, subtitle, remove, dragHandle)
        }

        override fun onBindViewHolder(holder: VH, position: Int) {
            val track = tracks[position]
            val context = holder.itemView.context
            val isCurrent = position == currentIndex
            holder.title.text = track.title
            holder.subtitle.text = buildString {
                append(track.artist)
                if (track.album.isNotBlank() &&
                    !track.album.equals(Track.UNKNOWN_ALBUM, ignoreCase = true)
                ) {
                    append(" · ").append(track.album)
                }
            }
            holder.title.setTextColor(
                if (isCurrent) AmpTheme.accentColor(context) else AmpTheme.onSurface(context)
            )
            holder.positionView.text = (position + 1).toString()
            holder.positionView.isVisible = !isCurrent
            holder.playingIcon.isVisible = isCurrent
            if (isCurrent) {
                holder.itemView.background = GradientDrawable().apply {
                    cornerRadius = context.dpF(14)
                    setColor(AmpTheme.accentContainer(context))
                }
            } else {
                holder.itemView.background = AmpUi.selectable(context)
            }
            AmpGlide.loadArt(
                holder.art,
                track.artworkUri,
                context.dp(44),
                8f,
                context.getString(R.string.player_artwork_description, track.title)
            )
            holder.remove?.isVisible = !readOnly && !isCurrent
            holder.remove?.setOnClickListener { index ->
                val current = holder.bindingAdapterPosition
                if (current != RecyclerView.NO_POSITION) onRemove(current)
            }
            holder.dragHandle?.isVisible = !readOnly
            holder.dragHandle?.setOnTouchListener { _, event ->
                if (readOnly) return@setOnTouchListener false
                if (event.actionMasked == android.view.MotionEvent.ACTION_DOWN) {
                    onStartDrag(holder)
                }
                false
            }
            holder.itemView.setOnClickListener {
                if (readOnly) return@setOnClickListener
                val current = holder.bindingAdapterPosition
                if (current != RecyclerView.NO_POSITION) onPlay(current)
            }
            holder.itemView.contentDescription = if (readOnly) {
                "${position + 1}. ${track.title}, ${track.artist}"
            } else {
                context.getString(R.string.queue_play_track, track.title)
            }
        }

        override fun getItemCount(): Int = tracks.size
    }
}
