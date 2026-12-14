package com.amp.kiosk.features.search

import android.content.Context
import android.os.Bundle
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.LinearLayout
import android.widget.PopupMenu
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.core.content.getSystemService
import androidx.core.view.isVisible
import androidx.core.widget.doAfterTextChanged
import androidx.fragment.app.Fragment
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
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
import com.amp.kiosk.data.model.Track
import com.amp.kiosk.data.repository.LibraryState
import com.amp.kiosk.data.repository.LibraryStore
import com.amp.kiosk.data.repository.LocalSearchResults
import com.amp.kiosk.data.repository.SearchEngine
import com.amp.kiosk.playback.PlaybackController
import com.amp.kiosk.spotify.SpotifyApiClient
import com.amp.kiosk.spotify.SpotifyAuthManager
import com.amp.kiosk.spotify.SpotifyTrack
import com.google.android.material.button.MaterialButton
import com.google.android.material.chip.Chip
import com.google.android.material.chip.ChipGroup
import com.google.android.material.textfield.TextInputEditText
import com.google.android.material.textfield.TextInputLayout
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.Locale

class SearchFragment : Fragment() {

    private enum class Source { LOCAL, SPOTIFY }

    private enum class SpotifyPhase { IDLE, LOADING, ERROR, RESULTS }

    private var source = Source.LOCAL
    private var query = ""
    private var savedQuery: String = ""
    private var libraryState = LibraryState()
    private var spotifyPhase = SpotifyPhase.IDLE
    private var spotifyResults: List<SpotifyTrack> = emptyList()
    private var spotifyError: String? = null
    private var searchJob: Job? = null
    private var generation = 0

    private lateinit var prefs: AmpPreferences
    private lateinit var auth: SpotifyAuthManager
    private lateinit var api: SpotifyApiClient
    private lateinit var headline: TextView
    private lateinit var segment: AmpSegmentedControl
    private lateinit var inputLayout: TextInputLayout
    private lateinit var input: TextInputEditText
    private lateinit var body: LinearLayout

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = AmpPreferences(requireContext())
        auth = SpotifyAuthManager(requireContext())
        api = SpotifyApiClient(auth)
        source = runCatching {
            Source.valueOf(savedInstanceState?.getString(KEY_SOURCE) ?: Source.LOCAL.name)
        }.getOrDefault(Source.LOCAL)
        savedQuery = savedInstanceState?.getString(KEY_QUERY).orEmpty()
        query = savedQuery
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
        headline = AmpUi.headline(context, getString(R.string.search_title)).apply {
            androidx.core.view.ViewCompat.setAccessibilityHeading(this, true)
        }
        root.addView(headline)
        segment = AmpSegmentedControl(context).apply {
            setItems(
                listOf(
                    getString(R.string.search_source_local),
                    getString(R.string.search_source_spotify)
                ),
                source.ordinal
            ) { index ->
                source = Source.entries[index]
                spotifyPhase = SpotifyPhase.IDLE
                spotifyError = null
                updateHint()
                render()
                if (query.isNotBlank()) scheduleSearch(query)
            }
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = context.dp(14) }
        }
        root.addView(segment)

        inputLayout = TextInputLayout(context).apply {
            hint = getString(R.string.search_hint)
            boxBackgroundMode = TextInputLayout.BOX_BACKGROUND_OUTLINE
            endIconMode = TextInputLayout.END_ICON_CLEAR_TEXT
            setEndIconContentDescription(getString(R.string.clear_search))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = context.dp(12) }
        }
        input = TextInputEditText(context).apply {
            inputType = android.text.InputType.TYPE_CLASS_TEXT
            imeOptions = EditorInfo.IME_ACTION_SEARCH
            maxLines = 1
            setSingleLine(true)
            setText(savedQuery)
            setSelection(text?.length ?: 0)
        }
        inputLayout.addView(input)
        root.addView(inputLayout)

        body = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, context.dp(8), 0, context.dp(32))
        }
        root.addView(
            ScrollView(context).apply {
                clipToPadding = false
                addView(body)
            },
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                0,
                1f
            )
        )

        input.doAfterTextChanged { editable ->
            query = editable?.toString().orEmpty()
            scheduleSearch(query)
        }
        input.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_SEARCH) {
                searchJob?.cancel()
                performSearch(query, addHistory = true)
                hideKeyboard()
                true
            } else false
        }
        updateHint()
        // Focus mode: while the keyboard is open, reclaim the vertical space
        // used by the page title and source switch so results stay usable.
        androidx.core.view.ViewCompat.setOnApplyWindowInsetsListener(root) { _, insets ->
            val keyboardOpen =
                insets.getInsets(androidx.core.view.WindowInsetsCompat.Type.ime()).bottom > 0
            headline.isVisible = !keyboardOpen
            segment.isVisible = !keyboardOpen
            insets
        }
        return root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                LibraryStore.state.collect { state ->
                    libraryState = state
                    if (source == Source.LOCAL) render()
                }
            }
        }
        render()
        // A restored Spotify query would otherwise sit on a spinner forever.
        if (source == Source.SPOTIFY && query.isNotBlank() && auth.isConnected()) {
            scheduleSearch(query)
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString(KEY_SOURCE, source.name)
        outState.putString(KEY_QUERY, query)
    }

    override fun onDestroyView() {
        searchJob?.cancel()
        super.onDestroyView()
    }

    private fun updateHint() {
        inputLayout.hint = getString(
            if (source == Source.LOCAL) R.string.search_hint else R.string.search_hint_spotify
        )
    }

    private fun scheduleSearch(raw: String) {
        searchJob?.cancel()
        spotifyError = null
        if (raw.isBlank()) {
            spotifyPhase = SpotifyPhase.IDLE
            render()
            return
        }
        searchJob = viewLifecycleOwner.lifecycleScope.launch {
            delay(if (source == Source.SPOTIFY) 320L else 120L)
            performSearch(raw, addHistory = false)
        }
    }

    private fun performSearch(raw: String, addHistory: Boolean) {
        val clean = raw.trim()
        if (clean.isBlank()) {
            render()
            return
        }
        if (addHistory) prefs.addRecentSearch(source.name.lowercase(Locale.ROOT), clean)
        when (source) {
            Source.LOCAL -> render()
            Source.SPOTIFY -> searchSpotify(clean)
        }
    }

    private fun searchSpotify(clean: String) {
        if (!auth.isConnected()) {
            spotifyPhase = SpotifyPhase.IDLE
            render()
            return
        }
        val requestId = ++generation
        spotifyPhase = SpotifyPhase.LOADING
        spotifyError = null
        render()
        searchJob?.cancel()
        searchJob = viewLifecycleOwner.lifecycleScope.launch {
            api.searchTracks(clean).fold(
                onSuccess = { results ->
                    if (requestId != generation || source != Source.SPOTIFY) return@fold
                    spotifyResults = results
                    spotifyPhase = SpotifyPhase.RESULTS
                    render()
                },
                onFailure = { error ->
                    if (requestId != generation || source != Source.SPOTIFY) return@fold
                    spotifyError = spotifyErrorMessage(error)
                    spotifyPhase = SpotifyPhase.ERROR
                    render()
                }
            )
        }
    }

    private fun render() {
        if (!::body.isInitialized) return
        val context = requireContext()
        body.removeAllViews()
        if (query.isBlank()) {
            renderIdle(context)
            return
        }
        when (source) {
            Source.LOCAL -> renderLocal(context)
            Source.SPOTIFY -> renderSpotify(context)
        }
    }

    private fun renderIdle(context: Context) {
        val recent = prefs.recentSearches(source.name.lowercase(Locale.ROOT))
        if (recent.isNotEmpty()) {
            body.addView(AmpUi.sectionHeader(context, getString(R.string.search_recent)))
            val chips = ChipGroup(context).apply {
                isSingleLine = false
                setPadding(0, context.dp(8), 0, 0)
            }
            recent.forEach { value ->
                val chip = Chip(context).apply {
                    text = value
                    isCheckable = false
                    setOnClickListener {
                        input.setText(value)
                        input.setSelection(value.length)
                        performSearch(value, addHistory = true)
                        hideKeyboard()
                    }
                }
                chips.addView(chip)
            }
            body.addView(chips)
            body.addView(
                AmpUi.textButton(context, getString(R.string.search_clear_history)) {
                    prefs.clearRecentSearches(source.name.lowercase(Locale.ROOT))
                    render()
                }
            )
        }
        when (source) {
            Source.LOCAL -> when {
                libraryState.permissionDenied -> body.addView(
                    AmpUi.stateView(
                        context,
                        R.drawable.ic_music_note,
                        getString(R.string.search_permission_title),
                        getString(R.string.search_permission_message),
                        getString(R.string.library_permission_action)
                    ) { navigator?.requestAudioAccess() }
                )

                libraryState.tracks.isEmpty() -> body.addView(
                    AmpUi.stateView(
                        context,
                        R.drawable.ic_search,
                        getString(R.string.search_local_empty_title),
                        getString(R.string.search_local_empty_message)
                    )
                )

                else -> body.addView(
                    AmpUi.stateView(
                        context,
                        R.drawable.ic_search,
                        getString(R.string.search_start_title),
                        getString(R.string.search_start_message)
                    )
                )
            }

            Source.SPOTIFY -> {
                if (!auth.isConnected()) {
                    body.addView(
                        AmpUi.stateView(
                            context,
                            R.drawable.ic_spotify_cloud,
                            getString(R.string.search_spotify_connect_title),
                            getString(R.string.search_spotify_connect_message),
                            getString(R.string.search_spotify_action)
                        ) { navigator?.openDestination(R.id.nav_spotify) }
                    )
                } else {
                    body.addView(
                        AmpUi.stateView(
                            context,
                            R.drawable.ic_spotify_cloud,
                            getString(R.string.search_start_title),
                            getString(R.string.search_start_message)
                        )
                    )
                }
            }
        }
    }

    private fun renderLocal(context: Context) {
        if (libraryState.permissionDenied) {
            body.addView(
                AmpUi.stateView(
                    context,
                    R.drawable.ic_music_note,
                    getString(R.string.search_permission_title),
                    getString(R.string.search_permission_message),
                    getString(R.string.library_permission_action)
                ) { navigator?.requestAudioAccess() }
            )
            return
        }
        if (libraryState.isLoading && libraryState.tracks.isEmpty()) {
            body.addView(AmpUi.loadingView(context, getString(R.string.search_requesting)))
            return
        }
        if (libraryState.errorMessage != null && libraryState.tracks.isEmpty()) {
            body.addView(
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
        if (libraryState.tracks.isEmpty()) {
            body.addView(
                AmpUi.stateView(
                    context,
                    R.drawable.ic_library_music,
                    getString(R.string.search_local_empty_title),
                    getString(R.string.search_local_empty_message),
                    getString(R.string.library_refresh_action)
                ) { LibraryStore.refresh() }
            )
            return
        }
        val results = SearchEngine.searchLocal(
            query,
            libraryState.tracks,
            libraryState.albums,
            libraryState.artists
        )
        if (results.isEmpty) {
            body.addView(noResults(context))
            return
        }
        renderLocalResults(context, results)
    }

    private fun renderLocalResults(context: Context, results: LocalSearchResults) {
        if (results.songs.isNotEmpty()) {
            body.addView(AmpUi.sectionHeader(
                context,
                getString(R.string.search_section_songs) + " · ${results.songs.size}"
            ))
            body.addView(
                trackRecycler(
                    context,
                    results.songs,
                    onPlay = { index -> PlaybackController.playLocalQueue(results.songs, index) },
                    onMore = { anchor, track -> showLocalMenu(anchor, track) }
                )
            )
        }
        if (results.albums.isNotEmpty()) {
            body.addView(
                AmpUi.sectionHeader(
                    context,
                    getString(R.string.search_section_albums) + " · ${results.albums.size}"
                ).apply { setPadding(0, context.dp(16), 0, 0) }
            )
            val recycler = RecyclerView(context).apply {
                layoutManager = LinearLayoutManager(context, LinearLayoutManager.HORIZONTAL, false)
                isNestedScrollingEnabled = false
                clipToPadding = false
                adapter = AlbumCardAdapter(results.albums, itemWidthDp = 150) { album ->
                    navigator?.openAlbum(album)
                }
            }
            body.addView(recycler)
        }
        if (results.artists.isNotEmpty()) {
            body.addView(
                AmpUi.sectionHeader(
                    context,
                    getString(R.string.search_section_artists) + " · ${results.artists.size}"
                ).apply { setPadding(0, context.dp(16), 0, 0) }
            )
            body.addView(
                RecyclerView(context).apply {
                    layoutManager = LinearLayoutManager(context)
                    isNestedScrollingEnabled = false
                    adapter = ArtistAdapter(results.artists) { artist ->
                        navigator?.openArtist(artist.name)
                    }
                }
            )
        }
    }

    private fun trackRecycler(
        context: Context,
        tracks: List<Track>,
        onPlay: (Int) -> Unit,
        onMore: ((View, Track) -> Unit)? = null
    ): RecyclerView = RecyclerView(context).apply {
        layoutManager = LinearLayoutManager(context)
        isNestedScrollingEnabled = false
        clipToPadding = false
        val moreHandler = onMore
        adapter = TrackAdapter(
            tracks,
            onClick = { index, _ -> onPlay(index) },
            onMore = if (moreHandler == null) null else { anchor, _, track ->
                moreHandler(anchor, track)
            }
        )
    }

    private fun renderSpotify(context: Context) {
        if (!auth.isConnected()) {
            body.addView(
                AmpUi.stateView(
                    context,
                    R.drawable.ic_spotify_cloud,
                    getString(R.string.search_spotify_connect_title),
                    getString(R.string.search_spotify_connect_message),
                    getString(R.string.search_spotify_action)
                ) { navigator?.openDestination(R.id.nav_spotify) }
            )
            return
        }
        when (spotifyPhase) {
            SpotifyPhase.IDLE, SpotifyPhase.LOADING -> {
                body.addView(AmpUi.loadingView(context, getString(R.string.search_requesting)))
            }

            SpotifyPhase.ERROR -> {
                body.addView(
                    AmpUi.stateView(
                        context,
                        R.drawable.ic_wifi_off,
                        getString(R.string.search_spotify_error),
                        spotifyError,
                        getString(R.string.retry)
                    ) { performSearch(query, addHistory = false) }
                )
            }

            SpotifyPhase.RESULTS -> {
                if (spotifyResults.isEmpty()) {
                    body.addView(noResults(context))
                    return
                }
                val mapped = spotifyResults.map { it.toUiTrack() }
                body.addView(
                    AmpUi.sectionHeader(
                        context,
                        getString(R.string.spotify_title) + " · ${mapped.size}"
                    )
                )
                body.addView(
                    trackRecycler(
                        context,
                        mapped,
                        onPlay = { index ->
                            PlaybackController.playSpotifyTracks(spotifyResults, index)
                        },
                        onMore = { anchor, track ->
                            showSpotifyMenu(anchor, track)
                        }
                    )
                )
            }
        }
    }

    private fun noResults(context: Context): View = AmpUi.stateView(
        context,
        R.drawable.ic_search,
        getString(R.string.search_no_results_title, query),
        getString(R.string.search_no_results_message)
    )

    private fun showLocalMenu(anchor: View, track: Track) {
        val popup = PopupMenu(requireContext(), anchor)
        popup.gravity = Gravity.END
        popup.menu.add(0, 1, 0, getString(R.string.play_next))
        popup.menu.add(0, 2, 1, getString(R.string.add_to_queue))
        popup.menu.add(0, 3, 2, getString(R.string.open_album))
        popup.menu.add(0, 4, 3, getString(R.string.open_artist))
        popup.setOnMenuItemClickListener { item ->
            when (item.itemId) {
                1 -> PlaybackController.playNext(track)
                2 -> PlaybackController.addToQueue(track)
                3 -> LibraryStore.state.value.albums
                    .firstOrNull { it.id == track.albumId && it.name == track.album }
                    ?.let { navigator?.openAlbum(it) }
                4 -> navigator?.openArtist(track.artist)
            }
            true
        }
        popup.show()
    }

    private fun showSpotifyMenu(anchor: View, track: Track) {
        val uri = track.spotifyUri ?: return
        val popup = PopupMenu(requireContext(), anchor)
        popup.gravity = Gravity.END
        popup.menu.add(0, 1, 0, getString(R.string.add_to_queue))
        popup.setOnMenuItemClickListener {
            viewLifecycleOwner.lifecycleScope.launch {
                api.addToQueue(uri, PlaybackController.state.value.activeSpotifyDeviceId).fold(
                    onSuccess = {
                        Toast.makeText(
                            requireContext(),
                            R.string.spotify_added_to_queue,
                            Toast.LENGTH_SHORT
                        ).show()
                    },
                    onFailure = {
                        Toast.makeText(
                            requireContext(),
                            R.string.spotify_queue_failed,
                            Toast.LENGTH_SHORT
                        ).show()
                    }
                )
            }
            true
        }
        popup.show()
    }

    private fun spotifyErrorMessage(error: Throwable): String {
        val raw = error.message.orEmpty()
        return getString(
            when {
                raw.contains("401") -> R.string.spotify_session_expired
                raw.contains("NO_ACTIVE_DEVICE") -> R.string.spotify_no_active_device
                else -> R.string.spotify_network_error
            }
        )
    }

    private fun hideKeyboard() {
        val imm = requireContext().getSystemService<InputMethodManager>() ?: return
        imm.hideSoftInputFromWindow(input.windowToken, 0)
        input.clearFocus()
    }

    private fun SpotifyTrack.toUiTrack(): Track = Track(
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

    private val navigator: KioskNavigator?
        get() = activity as? KioskNavigator

    companion object {
        private const val KEY_SOURCE = "search_source"
        private const val KEY_QUERY = "search_query"
    }
}
