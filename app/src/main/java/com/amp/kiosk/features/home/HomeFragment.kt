package com.amp.kiosk.features.home

import android.os.Bundle
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.ScrollView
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
import com.amp.kiosk.core.preferences.AmpPreferences
import com.amp.kiosk.core.ui.AlbumCardAdapter
import com.amp.kiosk.core.ui.AmpTheme
import com.amp.kiosk.core.ui.AmpUi
import com.amp.kiosk.core.ui.AmpWindowSize
import com.amp.kiosk.core.ui.TrackCardAdapter
import com.amp.kiosk.core.ui.dp
import com.amp.kiosk.core.ui.dpF
import com.amp.kiosk.data.repository.LibraryState
import com.amp.kiosk.data.repository.LibraryStore
import com.amp.kiosk.playback.PlaybackController
import com.google.android.material.button.MaterialButton
import com.google.android.material.card.MaterialCardView
import kotlinx.coroutines.launch
import java.util.Calendar

class HomeFragment : Fragment() {

    private lateinit var content: LinearLayout
    private lateinit var prefs: AmpPreferences

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        val context = requireContext()
        prefs = AmpPreferences(context)
        val padding = if (AmpWindowSize.of(context).isMediumOrLarger) context.dp(28) else context.dp(20)
        content = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(padding, context.dp(8), padding, context.dp(32))
        }
        return ScrollView(context).apply {
            clipToPadding = false
            setBackgroundColor(AmpTheme.background(context))
            addView(
                content,
                ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                )
            )
        }
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                LibraryStore.state.collect { state -> render(state) }
            }
        }
        render(LibraryStore.state.value)
    }

    override fun onResume() {
        super.onResume()
        if (::content.isInitialized) render(LibraryStore.state.value)
    }

    override fun onHiddenChanged(hidden: Boolean) {
        super.onHiddenChanged(hidden)
        // Tab switches hide/show rather than pause/resume, so refresh here
        // to pick up settings changes (e.g. a custom greeting).
        if (!hidden && ::content.isInitialized) render(LibraryStore.state.value)
    }

    private fun render(state: LibraryState) {
        if (!::content.isInitialized) return
        val context = requireContext()
        content.removeAllViews()

        content.addView(buildGreeting())
        content.addView(subtitleLine(), AmpUi.matchWrap().apply { topMargin = context.dp(12) })

        when {
            state.permissionDenied -> {
                content.addView(
                    AmpUi.stateView(
                        context,
                        com.amp.kiosk.R.drawable.ic_music_note,
                        getString(R.string.library_permission_title),
                        getString(R.string.library_permission_message),
                        getString(R.string.library_permission_action)
                    ) { navigator?.requestAudioAccess() }
                )
                return
            }

            state.isLoading && state.tracks.isEmpty() -> {
                content.addView(
                    AmpUi.loadingView(context, getString(R.string.home_loading)),
                    LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        context.dp(280)
                    )
                )
                return
            }

            state.errorMessage != null && state.tracks.isEmpty() -> {
                content.addView(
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
                content.addView(
                    AmpUi.stateView(
                        context,
                        R.drawable.ic_library_music,
                        getString(R.string.home_empty_title),
                        getString(R.string.home_empty_message),
                        getString(R.string.home_scan_action)
                    ) { LibraryStore.refresh() }
                )
                return
            }
        }

        if (state.errorMessage != null) {
            content.addView(errorBanner(state.errorMessage))
        }

        content.addView(quickActions(state))
        content.addView(summaryRow(state), AmpUi.matchWrap().apply { topMargin = context.dp(20) })
        content.addView(continueListening(state))
        content.addView(recentlyAdded(state))
        content.addView(albumsSection(state))
    }

    private fun buildGreeting(): TextView {
        val context = requireContext()
        val custom = prefs.customGreeting
        val text = if (custom.isNotBlank()) {
            custom
        } else {
            val hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
            val greeting = when {
                hour in 5..11 -> getString(R.string.home_greeting_morning)
                hour in 12..17 -> getString(R.string.home_greeting_afternoon)
                else -> getString(R.string.home_greeting_evening)
            }
            "$greeting, AMP"
        }
        return AmpUi.headline(context, text).apply {
            ViewCompat.setAccessibilityHeading(this, true)
        }
    }

    private fun subtitleLine(): TextView =
        AmpUi.body(requireContext(), getString(R.string.home_subtitle))

    private fun quickActions(state: LibraryState): View {
        val context = requireContext()
        val row1 = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, context.dp(20), 0, 0)
        }
        val row2 = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, context.dp(8), 0, 0)
        }
        val tracks = state.tracks

        row1.addView(actionButton(
            getString(R.string.home_quick_shuffle),
            R.drawable.ic_shuffle
        ) {
            if (tracks.isNotEmpty()) {
                PlaybackController.playLocalQueue(tracks.shuffled(), 0, shuffle = true)
            }
        }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
            marginEnd = context.dp(4)
        })
        row1.addView(actionButton(
            getString(R.string.home_quick_search),
            R.drawable.ic_search
        ) {
            navigator?.openDestination(R.id.nav_search)
        }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
            marginStart = context.dp(4)
        })
        row2.addView(actionButton(
            getString(R.string.nav_library),
            R.drawable.ic_library_music
        ) {
            navigator?.openDestination(R.id.nav_library)
        }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
            marginEnd = context.dp(4)
        })
        row2.addView(actionButton(
            getString(R.string.home_quick_spotify),
            R.drawable.ic_spotify_cloud
        ) {
            navigator?.openDestination(R.id.nav_spotify)
        }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
            marginStart = context.dp(4)
        })

        return LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            addView(row1)
            addView(row2)
        }
    }

    private fun actionButton(label: String, icon: Int, onClick: () -> Unit): MaterialButton {
        val context = requireContext()
        return MaterialButton(context).apply {
            text = label
            setIconResource(icon)
            iconTint = android.content.res.ColorStateList.valueOf(AmpTheme.accentColor(context))
            setTextColor(AmpTheme.onSurface(context))
            backgroundTintList = android.content.res.ColorStateList.valueOf(
                AmpTheme.surfaceContainer(context)
            )
            cornerRadius = context.dp(16)
            gravity = Gravity.START or Gravity.CENTER_VERTICAL
            isAllCaps = false
            minHeight = context.dp(56)
            insetTop = 0
            insetBottom = 0
            setOnClickListener { onClick() }
        }
    }

    private fun summaryRow(state: LibraryState): View {
        val context = requireContext()
        val row = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        fun metric(value: String, label: String): View {
            val card = MaterialCardView(context).apply {
                radius = context.dpF(16)
                setCardBackgroundColor(AmpTheme.surfaceContainer(context))
                cardElevation = 0f
                strokeWidth = 0
            }
            val column = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(context.dp(16), context.dp(14), context.dp(16), context.dp(14))
            }
            column.addView(AmpUi.titleLarge(context, value))
            column.addView(AmpUi.caption(context, label))
            card.addView(column)
            return card
        }
        row.addView(metric(state.tracks.size.toString(), getString(R.string.nav_songs)),
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginEnd = context.dp(6)
            })
        row.addView(metric(state.albums.size.toString(), getString(R.string.nav_albums)),
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginStart = context.dp(3)
                marginEnd = context.dp(3)
            })
        row.addView(metric(state.artists.size.toString(), getString(R.string.nav_artists)),
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginStart = context.dp(6)
            })
        return row
    }

    private fun continueListening(state: LibraryState): View {
        val context = requireContext()
        val recentKeys = prefs.recentlyPlayedKeys()
        val recent = LibraryStore.tracksForKeys(recentKeys).take(12)
        val box = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, context.dp(24), 0, 0)
        }
        box.addView(AmpUi.sectionHeader(context, getString(R.string.home_jump_back)))
        if (recent.isEmpty()) {
            box.addView(AmpUi.caption(context, getString(R.string.home_no_recent)).apply {
                setPadding(0, context.dp(8), 0, 0)
            })
            return box
        }
        val recycler = RecyclerView(context).apply {
            layoutManager = LinearLayoutManager(context, LinearLayoutManager.HORIZONTAL, false)
            setPadding(0, context.dp(8), 0, 0)
            clipToPadding = false
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
            adapter = TrackCardAdapter(recent, itemWidthDp = if (state.tracks.size > 30) 156 else 148) { index, _ ->
                PlaybackController.playLocalQueue(recent, index)
            }
        }
        box.addView(recycler)
        return box
    }

    private fun recentlyAdded(state: LibraryState): View {
        val context = requireContext()
        val recent = state.tracks
            .filter { it.dateAdded > 0L }
            .sortedByDescending { it.dateAdded }
            .take(12)
        val source = if (recent.isNotEmpty()) recent else state.tracks.take(12)
        val box = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, context.dp(18), 0, 0)
        }
        box.addView(AmpUi.sectionHeader(context, getString(R.string.home_recently_added)))
        val recycler = RecyclerView(context).apply {
            layoutManager = LinearLayoutManager(context, LinearLayoutManager.HORIZONTAL, false)
            setPadding(0, context.dp(8), 0, 0)
            clipToPadding = false
            adapter = TrackCardAdapter(source) { index, _ ->
                PlaybackController.playLocalQueue(source, index)
            }
        }
        box.addView(recycler)
        return box
    }

    private fun albumsSection(state: LibraryState): View {
        val context = requireContext()
        val box = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, context.dp(18), 0, 0)
        }
        box.addView(
            AmpUi.sectionHeader(
                context,
                getString(R.string.home_albums),
                getString(R.string.nav_library)
            ) { navigator?.openDestination(R.id.nav_library) }
        )
        val albums = state.albums.take(16)
        val recycler = RecyclerView(context).apply {
            layoutManager = LinearLayoutManager(context, LinearLayoutManager.HORIZONTAL, false)
            setPadding(0, context.dp(8), 0, 0)
            clipToPadding = false
            adapter = AlbumCardAdapter(albums, itemWidthDp = 176) { album ->
                navigator?.openAlbum(album)
            }
        }
        box.addView(recycler)
        return box
    }

    private fun errorBanner(message: String): View {
        val context = requireContext()
        val card = MaterialCardView(context).apply {
            radius = context.dpF(12)
            setCardBackgroundColor(AmpTheme.accentContainer(context))
            cardElevation = 0f
            strokeWidth = 0
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = context.dp(16) }
        }
        val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(context.dp(14), context.dp(10), context.dp(8), context.dp(10))
        }
        row.addView(
            AmpUi.caption(context, message),
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        )
        row.addView(AmpUi.textButton(context, getString(R.string.retry)) { LibraryStore.refresh() })
        card.addView(row)
        return card
    }

    private val navigator: KioskNavigator?
        get() = activity as? KioskNavigator
}
