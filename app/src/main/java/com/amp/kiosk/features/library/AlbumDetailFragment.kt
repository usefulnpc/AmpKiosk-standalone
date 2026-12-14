package com.amp.kiosk.features.library

import android.os.Bundle
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.PopupMenu
import android.widget.TextView
import androidx.core.view.ViewCompat
import androidx.fragment.app.Fragment
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.amp.kiosk.R
import com.amp.kiosk.app.KioskNavigator
import com.amp.kiosk.core.ui.AmpGlide
import com.amp.kiosk.core.ui.AmpTheme
import com.amp.kiosk.core.ui.AmpUi
import com.amp.kiosk.core.ui.AmpWindowSize
import com.amp.kiosk.core.ui.TrackAdapter
import com.amp.kiosk.core.ui.dp
import com.amp.kiosk.core.util.AmpFormat
import com.amp.kiosk.data.model.Album
import com.amp.kiosk.data.model.Track
import com.amp.kiosk.data.repository.LibraryState
import com.amp.kiosk.data.repository.LibraryStore
import com.amp.kiosk.playback.PlaybackController
import kotlinx.coroutines.launch

class AlbumDetailFragment : Fragment() {

    private var albumId: Long = -1L
    private lateinit var albumName: String
    private lateinit var host: LinearLayout
    private var renderedKey: String = ""

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        albumId = requireArguments().getLong(ARG_ID, -1L)
        albumName = requireArguments().getString(ARG_NAME).orEmpty()
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        val context = requireContext()
        host = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(AmpTheme.background(context))
        }
        return host
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                LibraryStore.state.collect { state -> renderIfNeeded(state) }
            }
        }
        renderIfNeeded(LibraryStore.state.value)
    }

    private fun renderIfNeeded(state: LibraryState) {
        val album = LibraryStore.findAlbum(albumId, albumName)
        val key = "${album?.tracks?.size}:${album?.name}"
        if (key == renderedKey && host.childCount > 0) return
        renderedKey = key
        render(state, album)
    }

    private fun render(state: LibraryState, album: Album?) {
        if (!::host.isInitialized) return
        val context = requireContext()
        host.removeAllViews()
        if (album == null) {
            host.addView(
                AmpUi.stateView(
                    context,
                    R.drawable.ic_album,
                    getString(R.string.unknown_album),
                    getString(R.string.library_empty_message)
                )
            )
            return
        }

        val padding = if (AmpWindowSize.of(context).isMediumOrLarger) context.dp(28) else context.dp(20)
        val header = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(padding, context.dp(8), padding, context.dp(20))
        }
        val artSize = if (AmpWindowSize.of(context).isMediumOrLarger) 200 else 132
        val art = ImageView(context).apply {
            layoutParams = LinearLayout.LayoutParams(context.dp(artSize), context.dp(artSize))
            scaleType = ImageView.ScaleType.CENTER_CROP
        }
        AmpGlide.loadArt(
            art,
            album.artworkUri,
            context.dp(artSize),
            16f,
            getString(R.string.player_artwork_description, album.name)
        )
        val info = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(context.dp(20), 0, 0, 0)
        }
        info.addView(AmpUi.caption(context, getString(R.string.album_title)).apply {
            ViewCompat.setAccessibilityHeading(this, true)
        })
        info.addView(AmpUi.headline(context, album.name).apply {
            ViewCompat.setAccessibilityHeading(this, true)
            setPadding(0, context.dp(2), 0, context.dp(2))
        })
        info.addView(AmpUi.titleMedium(context, album.artist))
        info.addView(AmpUi.caption(
            context,
            resources.getQuantityString(
                R.plurals.album_track_count,
                album.tracks.size,
                album.tracks.size,
                AmpFormat.duration(album.durationMs)
            )
        ).apply { setPadding(0, context.dp(4), 0, context.dp(12)) })

        val actions = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        actions.addView(
            AmpUi.filledButton(context, getString(R.string.play_album), R.drawable.ic_play) {
                PlaybackController.playLocalQueue(album.tracks, 0)
            },
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                marginEnd = context.dp(8)
            }
        )
        actions.addView(
            AmpUi.textButton(context, getString(R.string.shuffle_all)) {
                PlaybackController.playLocalQueue(album.tracks.shuffled(), 0, shuffle = true)
            }
        )
        info.addView(actions)
        header.addView(art)
        header.addView(info, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        host.addView(header)

        val recycler = RecyclerView(context).apply {
            layoutManager = LinearLayoutManager(context)
            clipToPadding = false
            setPadding(0, 0, 0, context.dp(24))
            adapter = TrackAdapter(album.tracks, onClick = { index, _ ->
                PlaybackController.playLocalQueue(album.tracks, index)
            }, onMore = { anchor, _, track ->
                showTrackMenu(anchor, track)
            })
        }
        host.addView(
            recycler,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                0,
                1f
            )
        )
    }

    private fun showTrackMenu(anchor: View, track: Track) {
        val popup = PopupMenu(requireContext(), anchor)
        popup.gravity = Gravity.END
        popup.menu.add(0, 1, 0, getString(R.string.play_next))
        popup.menu.add(0, 2, 1, getString(R.string.add_to_queue))
        popup.menu.add(0, 3, 2, getString(R.string.open_artist))
        popup.setOnMenuItemClickListener { item ->
            when (item.itemId) {
                1 -> PlaybackController.playNext(track)
                2 -> PlaybackController.addToQueue(track)
                3 -> (activity as? KioskNavigator)?.openArtist(track.artist)
            }
            true
        }
        popup.show()
    }

    companion object {
        private const val ARG_ID = "album_id"
        private const val ARG_NAME = "album_name"

        fun newInstance(albumId: Long, albumName: String): AlbumDetailFragment =
            AlbumDetailFragment().apply {
                arguments = Bundle().apply {
                    putLong(ARG_ID, albumId)
                    putString(ARG_NAME, albumName)
                }
            }
    }
}
