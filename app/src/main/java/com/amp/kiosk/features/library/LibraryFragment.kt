package com.amp.kiosk.features.library

import android.os.Bundle
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.PopupMenu
import android.widget.TextView
import androidx.core.view.isVisible
import androidx.fragment.app.Fragment
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.amp.kiosk.R
import com.amp.kiosk.app.KioskNavigator
import com.amp.kiosk.core.preferences.AmpPreferences
import com.amp.kiosk.core.ui.AlbumCardAdapter
import com.amp.kiosk.core.ui.AmpSegmentedControl
import com.amp.kiosk.core.ui.AmpTheme
import com.amp.kiosk.core.ui.AmpUi
import com.amp.kiosk.core.ui.AmpWindowSize
import com.amp.kiosk.core.ui.ArtistAdapter
import com.amp.kiosk.core.ui.TrackAdapter
import com.amp.kiosk.core.ui.dp
import com.amp.kiosk.core.ui.gridColumns
import com.amp.kiosk.data.model.Track
import com.amp.kiosk.data.repository.LibraryState
import com.amp.kiosk.data.repository.LibraryStore
import com.amp.kiosk.playback.PlaybackController
import kotlinx.coroutines.launch
import java.text.Collator
import java.util.Locale

enum class LibraryMode { SONGS, ALBUMS, ARTISTS }

class LibraryFragment : Fragment() {

    private var mode = LibraryMode.SONGS
    private lateinit var prefs: AmpPreferences
    private lateinit var countView: TextView
    private lateinit var segment: AmpSegmentedControl
    private lateinit var contentHost: FrameLayout
    private var lastState: LibraryState = LibraryState()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        mode = runCatching {
            LibraryMode.valueOf(savedInstanceState?.getString(KEY_MODE) ?: LibraryMode.SONGS.name)
        }.getOrDefault(LibraryMode.SONGS)
        prefs = AmpPreferences(requireContext())
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        val context = requireContext()
        val padding = if (AmpWindowSize.of(context).isMediumOrLarger) context.dp(28) else context.dp(16)
        val root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(padding, context.dp(8), padding, 0)
            setBackgroundColor(AmpTheme.background(context))
        }

        val header = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val titleBox = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        titleBox.addView(AmpUi.headline(context, getString(R.string.library_title)).apply {
            androidx.core.view.ViewCompat.setAccessibilityHeading(this, true)
        })
        countView = AmpUi.caption(context)
        titleBox.addView(countView)
        header.addView(titleBox, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        val sortButton = AmpUi.iconButton(
            context,
            R.drawable.ic_sort,
            getString(R.string.library_sort)
        ) { }
        sortButton.setOnClickListener { showSortMenu(sortButton) }
        header.addView(sortButton)
        header.addView(
            AmpUi.iconButton(
                context,
                R.drawable.ic_refresh,
                getString(R.string.library_refresh_action)
            ) { LibraryStore.refresh() }
        )
        root.addView(header)

        segment = AmpSegmentedControl(context).apply {
            setItems(
                listOf(
                    getString(R.string.nav_songs),
                    getString(R.string.nav_albums),
                    getString(R.string.nav_artists)
                ),
                mode.ordinal
            ) { index ->
                mode = LibraryMode.entries[index]
                render(lastState)
            }
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = context.dp(16)
                bottomMargin = context.dp(8)
            }
        }
        root.addView(segment)

        contentHost = FrameLayout(context).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                0,
                1f
            )
        }
        root.addView(contentHost)
        return root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                LibraryStore.state.collect { state ->
                    lastState = state
                    render(state)
                }
            }
        }
        render(LibraryStore.state.value)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString(KEY_MODE, mode.name)
    }

    private fun render(state: LibraryState) {
        if (!::contentHost.isInitialized) return
        lastState = state
        val context = requireContext()
        countView.text = when (mode) {
            LibraryMode.SONGS -> plural(R.plurals.library_songs_count, state.tracks.size)
            LibraryMode.ALBUMS -> plural(R.plurals.library_albums_count, state.albums.size)
            LibraryMode.ARTISTS -> plural(R.plurals.library_artists_count, state.artists.size)
        }
        segment.select(mode.ordinal)

        contentHost.removeAllViews()
        when {
            state.permissionDenied -> {
                contentHost.addView(
                    AmpUi.stateView(
                        context,
                        R.drawable.ic_music_note,
                        getString(R.string.library_permission_title),
                        getString(R.string.library_permission_message),
                        getString(R.string.library_permission_action)
                    ) { navigator?.requestAudioAccess() }
                )
                return
            }

            state.isLoading && state.tracks.isEmpty() -> {
                contentHost.addView(AmpUi.loadingView(context, getString(R.string.library_loading)))
                return
            }

            state.errorMessage != null && state.tracks.isEmpty() -> {
                contentHost.addView(
                    AmpUi.stateView(
                        context,
                        R.drawable.ic_error_outline,
                        getString(R.string.library_error_title),
                        getString(R.string.library_error_message),
                        getString(R.string.retry)
                    ) { LibraryStore.refresh() }
                )
                return
            }

            state.tracks.isEmpty() -> {
                contentHost.addView(
                    AmpUi.stateView(
                        context,
                        R.drawable.ic_library_music,
                        getString(R.string.library_empty_title),
                        getString(R.string.library_empty_message),
                        getString(R.string.library_refresh_action)
                    ) { LibraryStore.refresh() }
                )
                return
            }
        }

        val recycler = RecyclerView(context).apply {
            clipToPadding = false
            setPadding(0, 0, 0, context.dp(24))
            itemAnimator = null
        }
        when (mode) {
            LibraryMode.SONGS -> {
                recycler.layoutManager = LinearLayoutManager(context)
                val tracks = sortedTracks(state.tracks)
                recycler.adapter = TrackAdapter(tracks, onClick = { index, _ ->
                    PlaybackController.playLocalQueue(tracks, index)
                }, onMore = { anchor, _, track ->
                    showTrackMenu(anchor, track, state)
                })
            }

            LibraryMode.ALBUMS -> {
                val columns = AmpWindowSize.of(context).gridColumns(context, 176, 28, 2, 5)
                recycler.layoutManager = GridLayoutManager(context, columns)
                recycler.adapter = AlbumCardAdapter(state.albums) { album ->
                    navigator?.openAlbum(album)
                }
            }

            LibraryMode.ARTISTS -> {
                recycler.layoutManager = LinearLayoutManager(context)
                recycler.adapter = ArtistAdapter(state.artists) { artist ->
                    navigator?.openArtist(artist.name)
                }
            }
        }
        contentHost.addView(
            recycler,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        )
    }

    private fun sortedTracks(tracks: List<Track>): List<Track> {
        val collator = Collator.getInstance(Locale.getDefault())
        return when (prefs.librarySort) {
            "artist" -> tracks.sortedWith(
                compareBy<Track, String>(collator) { it.artist }
                    .thenBy { it.title.lowercase(Locale.getDefault()) }
            )

            "album" -> tracks.sortedWith(
                compareBy<Track, String>(collator) { it.album }
                    .thenBy { if (it.trackNumber > 0) it.trackNumber else Int.MAX_VALUE }
                    .thenBy { it.title.lowercase(Locale.getDefault()) }
            )

            "recent" -> tracks.sortedByDescending { it.dateAdded }
            else -> tracks.sortedWith(
                compareBy<Track, String>(collator) { it.title }
                    .thenBy { it.artist.lowercase(Locale.getDefault()) }
            )
        }
    }

    private fun showSortMenu(anchor: View) {
        val popup = PopupMenu(requireContext(), anchor)
        popup.gravity = Gravity.END
        val labels = listOf(
            "title" to getString(R.string.library_sort_title),
            "artist" to getString(R.string.library_sort_artist),
            "album" to getString(R.string.library_sort_album),
            "recent" to getString(R.string.library_sort_recent)
        )
        labels.forEachIndexed { index, pair ->
            popup.menu.add(0, index, index, pair.second).isCheckable = true
            if (prefs.librarySort == pair.first) popup.menu.findItem(index).isChecked = true
        }
        popup.setOnMenuItemClickListener { item ->
            val key = labels[item.itemId].first
            prefs.librarySort = key
            render(lastState)
            true
        }
        popup.show()
    }

    private fun showTrackMenu(anchor: View, track: Track, state: LibraryState) {
        val popup = PopupMenu(requireContext(), anchor)
        popup.gravity = Gravity.END
        popup.menu.add(0, MENU_PLAY_NEXT, 0, getString(R.string.play_next))
        popup.menu.add(0, MENU_ADD_QUEUE, 1, getString(R.string.add_to_queue))
        val album = state.albums.firstOrNull { it.id == track.albumId && it.name == track.album }
        if (album != null) {
            popup.menu.add(0, MENU_ALBUM, 2, getString(R.string.open_album))
        }
        if (track.artist.isNotBlank()) {
            popup.menu.add(0, MENU_ARTIST, 3, getString(R.string.open_artist))
        }
        popup.setOnMenuItemClickListener { item ->
            when (item.itemId) {
                MENU_PLAY_NEXT -> PlaybackController.playNext(track)
                MENU_ADD_QUEUE -> PlaybackController.addToQueue(track)
                MENU_ALBUM -> album?.let { navigator?.openAlbum(it) }
                MENU_ARTIST -> navigator?.openArtist(track.artist)
            }
            true
        }
        popup.show()
    }

    private fun plural(id: Int, count: Int): String =
        resources.getQuantityString(id, count, count)

    private val navigator: KioskNavigator?
        get() = activity as? KioskNavigator

    companion object {
        private const val KEY_MODE = "library_mode"
        private const val MENU_PLAY_NEXT = 100
        private const val MENU_ADD_QUEUE = 101
        private const val MENU_ALBUM = 102
        private const val MENU_ARTIST = 103
    }
}
