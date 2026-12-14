package com.amp.kiosk.features.library

import android.os.Bundle
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.PopupMenu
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
import com.amp.kiosk.data.model.Artist
import com.amp.kiosk.data.model.Track
import com.amp.kiosk.data.repository.LibraryState
import com.amp.kiosk.data.repository.LibraryStore
import com.amp.kiosk.playback.PlaybackController
import kotlinx.coroutines.launch

class ArtistDetailFragment : Fragment() {

    private lateinit var artistName: String
    private lateinit var host: LinearLayout
    private var renderedKey: String = ""

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        artistName = requireArguments().getString(ARG_NAME).orEmpty()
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
        val artist = LibraryStore.findArtist(artistName)
        val key = "${artist?.tracks?.size}:${artist?.name}"
        if (key == renderedKey && host.childCount > 0) return
        renderedKey = key
        render(state, artist)
    }

    private fun render(state: LibraryState, artist: Artist?) {
        if (!::host.isInitialized) return
        val context = requireContext()
        host.removeAllViews()
        if (artist == null) {
            host.addView(
                AmpUi.stateView(
                    context,
                    R.drawable.ic_artist,
                    getString(R.string.unknown_artist),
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
        val artSize = if (AmpWindowSize.of(context).isMediumOrLarger) 180 else 120
        val art = ImageView(context).apply {
            layoutParams = LinearLayout.LayoutParams(context.dp(artSize), context.dp(artSize))
            scaleType = ImageView.ScaleType.CENTER_CROP
        }
        AmpGlide.loadArt(
            art,
            artist.artworkUri,
            context.dp(artSize),
            artSize / 2f,
            getString(R.string.player_artwork_description, artist.name)
        )
        val info = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(context.dp(20), 0, 0, 0)
        }
        info.addView(AmpUi.caption(context, getString(R.string.artist_title)).apply {
            ViewCompat.setAccessibilityHeading(this, true)
        })
        info.addView(AmpUi.headline(context, artist.name).apply {
            ViewCompat.setAccessibilityHeading(this, true)
            setPadding(0, context.dp(2), 0, context.dp(2))
        })
        val songs = resources.getQuantityString(
            R.plurals.library_songs_count,
            artist.tracks.size,
            artist.tracks.size
        )
        val albums = resources.getQuantityString(
            R.plurals.library_albums_count,
            artist.albumCount,
            artist.albumCount
        )
        info.addView(AmpUi.caption(context, "$songs · $albums")
            .apply { setPadding(0, 0, 0, context.dp(12)) })
        val actions = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        actions.addView(
            AmpUi.filledButton(context, getString(R.string.play_artist), R.drawable.ic_play) {
                PlaybackController.playLocalQueue(artist.tracks, 0)
            },
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                marginEnd = context.dp(8)
            }
        )
        actions.addView(
            AmpUi.textButton(context, getString(R.string.shuffle_all)) {
                PlaybackController.playLocalQueue(artist.tracks.shuffled(), 0, shuffle = true)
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
            adapter = TrackAdapter(artist.tracks, onClick = { index, _ ->
                PlaybackController.playLocalQueue(artist.tracks, index)
            }, onMore = { anchor, _, track ->
                showTrackMenu(anchor, track)
            })
        }
        host.addView(
            recycler,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
        )
    }

    private fun showTrackMenu(anchor: View, track: Track) {
        val popup = PopupMenu(requireContext(), anchor)
        popup.gravity = Gravity.END
        popup.menu.add(0, 1, 0, getString(R.string.play_next))
        popup.menu.add(0, 2, 1, getString(R.string.add_to_queue))
        val albums = LibraryStore.state.value.albums.filter { album ->
            album.tracks.any { it.stableKey == track.stableKey }
        }
        if (albums.size == 1) popup.menu.add(0, 3, 2, getString(R.string.open_album))
        popup.setOnMenuItemClickListener { item ->
            when (item.itemId) {
                1 -> PlaybackController.playNext(track)
                2 -> PlaybackController.addToQueue(track)
                3 -> albums.firstOrNull()?.let { (activity as? KioskNavigator)?.openAlbum(it) }
            }
            true
        }
        popup.show()
    }

    companion object {
        private const val ARG_NAME = "artist_name"

        fun newInstance(artistName: String): ArtistDetailFragment =
            ArtistDetailFragment().apply {
                arguments = Bundle().apply { putString(ARG_NAME, artistName) }
            }
    }
}
