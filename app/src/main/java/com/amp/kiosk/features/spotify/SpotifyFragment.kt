package com.amp.kiosk.features.spotify

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.widget.PopupMenu
import androidx.core.view.isVisible
import androidx.core.widget.doAfterTextChanged
import androidx.fragment.app.Fragment
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.amp.kiosk.R
import com.amp.kiosk.core.preferences.AmpPreferences
import com.amp.kiosk.core.ui.AmpTheme
import com.amp.kiosk.core.ui.AmpUi
import com.amp.kiosk.core.ui.TrackAdapter
import com.amp.kiosk.core.ui.dp
import com.amp.kiosk.core.ui.dpF
import com.amp.kiosk.playback.PlaybackController
import com.amp.kiosk.spotify.SpotifyApiClient
import com.amp.kiosk.spotify.SpotifyAuthManager
import com.amp.kiosk.spotify.SpotifyTrack
import com.amp.kiosk.spotify.toTrack
import com.google.android.material.chip.Chip
import com.google.android.material.chip.ChipGroup
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.progressindicator.LinearProgressIndicator
import com.google.android.material.textfield.TextInputEditText
import com.google.android.material.textfield.TextInputLayout
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Spotify screen. Authentication and search are deliberately separated:
 * the auth panel only appears when disconnected, search only when connected.
 */
class SpotifyFragment : Fragment() {

    private lateinit var auth: SpotifyAuthManager
    private lateinit var api: SpotifyApiClient
    private lateinit var prefs: AmpPreferences

    private lateinit var authPanel: ScrollView
    private lateinit var workspace: LinearLayout
    private lateinit var clientLayout: TextInputLayout
    private lateinit var authStatus: TextView
    private lateinit var authProgress: LinearProgressIndicator
    private lateinit var deviceSummary: TextView
    private lateinit var searchLayout: TextInputLayout
    private lateinit var searchInput: TextInputEditText
    private lateinit var listHeader: TextView
    private lateinit var recentGroup: LinearLayout
    private lateinit var recentChips: ChipGroup
    private lateinit var recycler: androidx.recyclerview.widget.RecyclerView
    private lateinit var stateHost: LinearLayout
    private lateinit var listHost: FrameLayout
    private lateinit var adapter: TrackAdapter

    private var searchJob: Job? = null
    private var generation = 0
    private var authPending = false
    private var authError: String? = null
    private var savedTracks: List<SpotifyTrack> = emptyList()
    private var displayedTracks: List<SpotifyTrack> = emptyList()
    private var savedLoaded = false
    private var savedLoading = false

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        val context = requireContext()
        auth = SpotifyAuthManager(context)
        api = SpotifyApiClient(auth)
        prefs = AmpPreferences(context)

        val root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(context.dp(20), context.dp(8), context.dp(20), 0)
        }
        root.addView(
            AmpUi.screenTitle(
                context,
                getString(R.string.spotify_title),
                getString(R.string.search_spotify_connect_message)
            ).apply { setPadding(0, 0, 0, context.dp(10)) }
        )

        authPanel = ScrollView(context).apply {
            isFillViewport = true
            clipToPadding = false
        }
        authPanel.addView(buildAuthPanel(context))
        root.addView(
            authPanel,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
        )

        workspace = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            isVisible = false
        }
        workspace.addView(buildConnectedCard(context))
        workspace.addView(buildSearchField(context))
        recentGroup = buildRecentSearches(context)
        workspace.addView(recentGroup)
        listHeader = AmpUi.titleMedium(context).apply {
            setPadding(context.dp(4), context.dp(8), context.dp(4), context.dp(4))
        }
        workspace.addView(listHeader)
        listHost = FrameLayout(context)
        recycler = androidx.recyclerview.widget.RecyclerView(context).apply {
            layoutManager = androidx.recyclerview.widget.LinearLayoutManager(context)
            clipToPadding = false
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        }
        adapter = TrackAdapter(
            onClick = { index, _ -> playTrack(index) },
            onMore = { view, index, _ -> showTrackMenu(view, index) }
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
        workspace.addView(
            listHost,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
        )
        root.addView(
            workspace,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
        )
        return root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        renderAuth()
        consumePendingCallback()
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                PlaybackController.state.collect { state ->
                    deviceSummary.text = if (state.isSpotifyMode) {
                        getString(R.string.player_spotify_device, state.activeDeviceName)
                    } else {
                        getString(R.string.player_playing_from_tablet)
                    }
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        if (::auth.isInitialized) renderAuth()
    }

    private fun buildAuthPanel(context: Context): View {
        val panel = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(context.dp(4), context.dp(8), context.dp(4), context.dp(32))
        }
        panel.addView(AmpUi.headline(context, getString(R.string.spotify_connect_title)))
        panel.addView(AmpUi.body(context, getString(R.string.spotify_connect_message)).apply {
            setPadding(0, context.dp(8), 0, context.dp(18))
        })

        clientLayout = TextInputLayout(context).apply {
            hint = getString(R.string.spotify_client_id)
            boxBackgroundMode = TextInputLayout.BOX_BACKGROUND_OUTLINE
            setBoxCornerRadii(
                context.dpF(12),
                context.dpF(12),
                context.dpF(12),
                context.dpF(12)
            )
        }
        val clientInput = TextInputEditText(context).apply {
            setText(auth.getClientId())
            hint = getString(R.string.spotify_client_id_hint)
            inputType = android.text.InputType.TYPE_CLASS_TEXT or
                android.text.InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
            setSingleLine(true)
        }
        clientLayout.addView(clientInput)
        panel.addView(clientLayout)

        val connectButton = AmpUi.filledButton(
            context,
            getString(R.string.spotify_connect),
            R.drawable.ic_spotify_cloud
        ) {
            val id = clientInput.text.toString().trim()
            if (id.isBlank()) {
                clientLayout.error = getString(R.string.spotify_client_id_required)
                return@filledButton
            }
            clientLayout.error = null
            authPending = true
            authError = null
            renderAuthStatus()
            runCatching { startActivity(auth.buildAuthorizeIntent(id)) }
                .onFailure {
                    authPending = false
                    authError = getString(R.string.spotify_launch_failed)
                    renderAuthStatus()
                }
        }
        panel.addView(
            connectButton,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = context.dp(18) }
        )

        authProgress = AmpUi.progressLine(context).apply {
            isVisible = false
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = context.dp(16) }
        }
        panel.addView(authProgress)
        authStatus = AmpUi.caption(context).apply {
            setPadding(0, context.dp(10), 0, 0)
        }
        panel.addView(authStatus)
        panel.addView(
            AmpUi.card(
                context,
                radiusDp = 16,
                content = AmpUi.caption(context, getString(R.string.spotify_redirect_hint)).apply {
                    setPadding(context.dp(16), context.dp(14), context.dp(16), context.dp(14))
                }
            ),
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = context.dp(20) }
        )
        return panel
    }

    private fun buildConnectedCard(context: Context): View {
        val card = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(context.dp(16), context.dp(12), context.dp(8), context.dp(12))
            background = AmpUi.selectable(context)
        }
        card.addView(
            android.widget.ImageView(context).apply {
                setImageResource(R.drawable.ic_spotify_cloud)
                setColorFilter(AmpTheme.onSurfaceVariant(context))
            },
            LinearLayout.LayoutParams(context.dp(26), context.dp(26)).apply {
                marginEnd = context.dp(14)
            }
        )
        val column = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            addView(AmpUi.titleMedium(context, getString(R.string.spotify_connected)))
            deviceSummary = AmpUi.caption(context, getString(R.string.player_playing_from_tablet)).apply {
                setPadding(0, context.dp(2), 0, 0)
            }
            addView(deviceSummary)
        }
        card.addView(column, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        card.addView(AmpUi.textButton(context, getString(R.string.spotify_logout)) { confirmDisconnect() })
        return AmpUi.card(context, radiusDp = 18, content = card).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        }
    }

    private fun buildSearchField(context: Context): View {
        searchLayout = TextInputLayout(context).apply {
            hint = getString(R.string.spotify_search_hint)
            boxBackgroundMode = TextInputLayout.BOX_BACKGROUND_OUTLINE
            setBoxCornerRadii(
                context.dpF(24),
                context.dpF(24),
                context.dpF(24),
                context.dpF(24)
            )
            endIconMode = TextInputLayout.END_ICON_CLEAR_TEXT
            setStartIconDrawable(R.drawable.ic_search)
            setStartIconTintList(android.content.res.ColorStateList.valueOf(
                AmpTheme.onSurfaceVariant(context)
            ))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = context.dp(14)
                bottomMargin = context.dp(4)
            }
        }
        searchInput = TextInputEditText(context).apply {
            inputType = android.text.InputType.TYPE_CLASS_TEXT
            imeOptions = EditorInfo.IME_ACTION_SEARCH
            setSingleLine(true)
        }
        searchLayout.addView(searchInput)

        searchInput.doAfterTextChanged { editable ->
            val query = editable?.toString()?.trim().orEmpty()
            // Invalidate any in-flight request immediately, even if the new
            // input only lives in the debounce window.
            generation++
            renderRecentSearches()
            searchJob?.cancel()
            searchJob = viewLifecycleOwner.lifecycleScope.launch {
                delay(350L)
                if (query.isEmpty()) loadSaved(force = false) else performSearch(query)
            }
        }
        searchInput.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_SEARCH) {
                val query = searchInput.text?.toString()?.trim().orEmpty()
                searchJob?.cancel()
                if (query.isNotEmpty()) {
                    viewLifecycleOwner.lifecycleScope.launch { performSearch(query) }
                }
                hideKeyboard()
                true
            } else false
        }
        return searchLayout
    }

    private fun buildRecentSearches(context: Context): LinearLayout {
        val group = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            isVisible = false
            setPadding(0, context.dp(10), 0, context.dp(2))
        }
        group.addView(AmpUi.label(context, getString(R.string.search_recent)))
        recentChips = ChipGroup(context).apply {
            isSingleLine = true
            chipSpacingHorizontal = context.dp(6)
            setPadding(0, context.dp(6), 0, 0)
        }
        group.addView(
            HorizontalScrollView(context).apply {
                isHorizontalScrollBarEnabled = false
                addView(recentChips)
            }
        )
        return group
    }

    private fun renderAuth() {
        if (!::auth.isInitialized) return
        val connected = auth.isConnected()
        authPanel.isVisible = !connected
        workspace.isVisible = connected
        renderAuthStatus()
        if (connected && !savedLoaded) loadSaved(force = false)
    }

    private fun renderAuthStatus() {
        if (!::authStatus.isInitialized) return
        authProgress.isVisible = authPending
        authStatus.isVisible = authPending || authError != null
        when {
            authError != null -> {
                authStatus.setTextColor(AmpTheme.error(requireContext()))
                authStatus.text = authError
            }

            authPending -> {
                authStatus.setTextColor(AmpTheme.onSurfaceVariant(requireContext()))
                authStatus.text = getString(R.string.spotify_connecting)
            }

            else -> authStatus.text = ""
        }
    }

    fun consumePendingCallback() {
        if (view == null) return
        val uri = pendingCallbackUri ?: return
        pendingCallbackUri = null
        authPending = true
        authError = null
        renderAuthStatus()
        viewLifecycleOwner.lifecycleScope.launch {
            val result = auth.handleCallbackUri(uri)
            authPending = false
            result.fold(
                onSuccess = {
                    savedLoaded = false
                    authError = null
                    renderAuth()
                },
                onFailure = { error ->
                    authError = getString(
                        R.string.spotify_auth_failed,
                        error.message.orEmpty().take(180)
                    )
                    renderAuthStatus()
                }
            )
        }
    }

    private fun loadSaved(force: Boolean) {
        if (!auth.isConnected() || savedLoading) return
        if (savedLoaded && !force) {
            renderTracks(savedTracks, "", saved = true)
            return
        }
        val request = ++generation
        savedLoading = true
        listHeader.text = getString(R.string.spotify_saved)
        showState(AmpUi.loadingView(requireContext(), getString(R.string.spotify_loading)))
        viewLifecycleOwner.lifecycleScope.launch {
            val result = api.getSavedTracks()
            if (request != generation) return@launch
            savedLoading = false
            result.fold(
                onSuccess = { tracks ->
                    savedLoaded = true
                    savedTracks = tracks
                    renderTracks(tracks, "", saved = true)
                },
                onFailure = { error -> showFailure(error, getString(R.string.spotify_saved_error)) }
            )
        }
    }

    private fun performSearch(query: String) {
        if (!auth.isConnected() || query.isBlank()) return
        val request = ++generation
        savedLoading = false
        listHeader.text = getString(R.string.spotify_results)
        showState(AmpUi.loadingView(requireContext(), getString(R.string.search_requesting)))
        viewLifecycleOwner.lifecycleScope.launch {
            val result = api.searchTracks(query)
            if (request != generation) return@launch
            result.fold(
                onSuccess = { tracks ->
                    prefs.addRecentSearch("spotify", query)
                    renderRecentSearches()
                    renderTracks(tracks, query, saved = false)
                },
                onFailure = { error ->
                    showFailure(error, getString(R.string.search_spotify_error))
                }
            )
        }
    }

    private fun renderTracks(tracks: List<SpotifyTrack>, query: String, saved: Boolean) {
        if (!isAdded) return
        displayedTracks = tracks
        adapter.submit(tracks.map { it.toTrack() })
        listHeader.text = if (saved) {
            getString(R.string.spotify_saved)
        } else {
            resources.getQuantityString(
                R.plurals.search_results_count,
                tracks.size,
                tracks.size
            )
        }
        renderRecentSearches()
        if (tracks.isEmpty()) {
            showState(
                AmpUi.stateView(
                    requireContext(),
                    if (saved) R.drawable.ic_spotify_cloud else R.drawable.ic_search,
                    if (saved) getString(R.string.spotify_empty_saved) else
                        getString(R.string.spotify_no_results, query),
                    if (saved) getString(R.string.spotify_empty_saved_message) else
                        getString(R.string.spotify_empty_search)
                )
            )
        } else {
            stateHost.isVisible = false
            recycler.isVisible = true
        }
    }

    private fun showFailure(error: Throwable, title: String) {
        val context = requireContext()
        val message = error.message.orEmpty()
        val authIssue = message.contains("401") ||
            message.contains("token", ignoreCase = true) ||
            message.contains("Not connected", ignoreCase = true)
        showState(
            AmpUi.stateView(
                context,
                R.drawable.ic_wifi_off,
                title,
                if (authIssue) getString(R.string.spotify_session_expired)
                else getString(R.string.spotify_network_error),
                if (authIssue) getString(R.string.spotify_reconnect) else getString(R.string.retry)
            ) {
                if (authIssue) {
                    auth.disconnect()
                    savedLoaded = false
                    savedTracks = emptyList()
                    displayedTracks = emptyList()
                    adapter.submit(emptyList())
                    renderAuth()
                } else {
                    val query = searchInput.text?.toString()?.trim().orEmpty()
                    if (query.isEmpty()) loadSaved(force = true) else performSearch(query)
                }
            }
        )
    }

    private fun showState(view: View) {
        recycler.isVisible = false
        stateHost.isVisible = true
        stateHost.removeAllViews()
        stateHost.addView(view)
    }

    private fun renderRecentSearches() {
        if (!::recentChips.isInitialized) return
        val recent = prefs.recentSearches("spotify")
        recentChips.removeAllViews()
        recentGroup.isVisible = recent.isNotEmpty() &&
            searchInput.text?.toString().isNullOrBlank() &&
            searchLayout.isVisible
        recent.forEach { query ->
            val chip = Chip(requireContext()).apply {
                text = query
                isCheckable = false
                isClickable = true
                setOnClickListener {
                    searchInput.setText(query)
                    searchInput.setSelection(query.length)
                    hideKeyboard()
                }
            }
            recentChips.addView(chip)
        }
    }

    private fun playTrack(index: Int) {
        if (displayedTracks.getOrNull(index) == null) return
        // Success is reflected by playback state; failures surface as events.
        PlaybackController.playSpotifyTracks(displayedTracks, index)
    }

    private fun showTrackMenu(anchor: View, index: Int) {
        val track = displayedTracks.getOrNull(index) ?: return
        val popup = PopupMenu(requireContext(), anchor)
        popup.gravity = Gravity.END
        popup.menu.add(0, 1, 0, getString(R.string.spotify_play_now))
        popup.menu.add(0, 2, 1, getString(R.string.add_to_queue))
        popup.setOnMenuItemClickListener { item ->
            when (item.itemId) {
                1 -> playTrack(index)
                2 -> addToSpotifyQueue(track)
            }
            true
        }
        popup.show()
    }

    private fun addToSpotifyQueue(track: SpotifyTrack) {
        viewLifecycleOwner.lifecycleScope.launch {
            api.addToQueue(track.uri, PlaybackController.state.value.activeSpotifyDeviceId).fold(
                onSuccess = {
                    Toast.makeText(
                        requireContext(),
                        R.string.spotify_added_to_queue,
                        Toast.LENGTH_SHORT
                    ).show()
                },
                onFailure = { error ->
                    val message = error.message.orEmpty()
                    Toast.makeText(
                        requireContext(),
                        if (message.contains("NO_ACTIVE_DEVICE")) R.string.spotify_no_active_device
                        else R.string.spotify_queue_failed,
                        Toast.LENGTH_SHORT
                    ).show()
                }
            )
        }
    }

    private fun confirmDisconnect() {
        MaterialAlertDialogBuilder(requireContext())
            .setTitle(R.string.spotify_logout)
            .setMessage(R.string.spotify_logout_confirm)
            .setPositiveButton(R.string.spotify_logout) { _, _ ->
                auth.disconnect()
                savedLoaded = false
                savedLoading = false
                savedTracks = emptyList()
                displayedTracks = emptyList()
                adapter.submit(emptyList())
                searchInput.setText("")
                generation++
                renderAuth()
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun hideKeyboard() {
        val imm = requireContext().getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
        imm?.hideSoftInputFromWindow(searchInput.windowToken, 0)
    }

    companion object {
        @Volatile
        var pendingCallbackUri: Uri? = null
    }
}
