package com.amp.kiosk.app

import android.Manifest
import android.content.Intent
import android.content.res.ColorStateList
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.View
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isVisible
import androidx.core.view.updatePadding
import androidx.fragment.app.Fragment
import androidx.fragment.app.commit
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.amp.kiosk.R
import com.amp.kiosk.core.preferences.AmpPreferences
import com.amp.kiosk.core.ui.AmpGlide
import com.amp.kiosk.core.ui.AmpTheme
import com.amp.kiosk.core.ui.dp
import com.amp.kiosk.core.util.AmpPermissions
import com.amp.kiosk.data.model.Album
import com.amp.kiosk.data.repository.LibraryStore
import com.amp.kiosk.features.downloads.DownloadsSheetFragment
import com.amp.kiosk.features.home.HomeFragment
import com.amp.kiosk.features.library.AlbumDetailFragment
import com.amp.kiosk.features.library.ArtistDetailFragment
import com.amp.kiosk.features.library.LibraryFragment
import com.amp.kiosk.features.player.NowPlayingSheetFragment
import com.amp.kiosk.features.search.SearchFragment
import com.amp.kiosk.features.settings.SettingsFragment
import com.amp.kiosk.features.spotify.SpotifyFragment
import com.amp.kiosk.playback.PlaybackController
import com.google.android.material.bottomnavigation.BottomNavigationView
import com.google.android.material.navigationrail.NavigationRailView
import com.google.android.material.snackbar.Snackbar
import kotlinx.coroutines.launch

class MainActivity : AppCompatActivity(), KioskNavigator {

    private lateinit var prefs: AmpPreferences
    private var suppressNavigationCallback = false
    private var currentTabId = R.id.nav_home

    private val tabTags = linkedMapOf(
        R.id.nav_home to "tab:home",
        R.id.nav_library to "tab:library",
        R.id.nav_search to "tab:search",
        R.id.nav_downloads to "tab:downloads",
        R.id.nav_spotify to "tab:spotify"
    )

    private val audioPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) {
        LibraryStore.refresh()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        AmpTheme.applyActivityTheme(this)
        super.onCreate(savedInstanceState)
        AmpTheme.applyDynamicColors(this)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        volumeControlStream = AudioManager.STREAM_MUSIC
        setContentView(R.layout.activity_main)
        AmpTheme.applySystemBarAppearance(this)

        prefs = AmpPreferences(this)
        val hasSpotifyCallback = savedInstanceState == null && handleSpotifyIntent(intent)
        applyWindowInsets()
        setupToolbar()
        setupNavigation(savedInstanceState)
        if (hasSpotifyCallback) {
            openDestination(R.id.nav_spotify)
            (supportFragmentManager.findFragmentByTag(tabTags[R.id.nav_spotify]) as? SpotifyFragment)
                ?.consumePendingCallback()
        }
        setupMiniPlayer()
        observePlayback()
        maybeRequestAudioPermission()

        // Connect the media service after the first frame so it stays off the
        // cold-start critical path.
        findViewById<View>(R.id.root).post { PlaybackController.init(this) }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (handleSpotifyIntent(intent)) {
            openDestination(R.id.nav_spotify)
            val fragment = supportFragmentManager.findFragmentByTag(tabTags[R.id.nav_spotify])
            (fragment as? SpotifyFragment)?.consumePendingCallback()
        }
    }

    private fun applyWindowInsets() {
        val root = findViewById<View>(R.id.root)
        ViewCompat.setOnApplyWindowInsetsListener(root) { view, insets ->
            val bars = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout()
            )
            val ime = insets.getInsets(WindowInsetsCompat.Type.ime())
            view.updatePadding(
                top = bars.top,
                bottom = maxOf(bars.bottom, ime.bottom)
            )
            insets
        }
        // Root padding already keeps content clear of the navigation bar, so
        // stop the Material navigation components from double-applying it.
        listOfNotNull(
            findViewById<View?>(R.id.bottomNav),
            findViewById<View?>(R.id.navRail)
        ).forEach { navigation ->
            ViewCompat.setOnApplyWindowInsetsListener(navigation) { _, insets ->
                // Return the insets unconsumed: consuming would stop dispatch to
                // sibling views (fragment container), breaking IME inset handling.
                insets
            }
        }
        ViewCompat.requestApplyInsets(root)
    }

    private fun setupToolbar() {
        val toolbar = findViewById<com.google.android.material.appbar.MaterialToolbar>(R.id.topToolbar)
        toolbar.setNavigationIconTint(AmpTheme.onSurface(this))
        toolbar.setNavigationOnClickListener {
            onBackPressedDispatcher.onBackPressed()
        }
        findViewById<ImageButton>(R.id.settingsBtn).setOnClickListener { openSettings() }
        supportFragmentManager.addOnBackStackChangedListener { updateUpState() }
        updateUpState()
    }

    private fun updateUpState() {
        val toolbar = findViewById<com.google.android.material.appbar.MaterialToolbar?>(R.id.topToolbar) ?: return
        val canGoBack = supportFragmentManager.backStackEntryCount > 0
        if (canGoBack) {
            toolbar.setNavigationIcon(R.drawable.ic_arrow_back)
            toolbar.navigationContentDescription = getString(R.string.back)
        } else {
            toolbar.navigationIcon = null
            toolbar.setTitle(tabTitleFor(currentTabId))
        }
    }

    private fun tabTitleFor(menuId: Int): Int = when (menuId) {
        R.id.nav_library -> R.string.nav_library
        R.id.nav_search -> R.string.nav_search
        R.id.nav_downloads -> R.string.nav_downloads
        R.id.nav_spotify -> R.string.nav_spotify
        else -> R.string.app_name
    }

    private fun setupNavigation(savedInstanceState: Bundle?) {
        val navColors = ColorStateList(
            arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()),
            intArrayOf(AmpTheme.primary(this), AmpTheme.onSurfaceVariant(this))
        )
        val bottomNav = findViewById<BottomNavigationView?>(R.id.bottomNav)
        val navRail = findViewById<NavigationRailView?>(R.id.navRail)
        bottomNav?.apply {
            itemIconTintList = navColors
            itemTextColor = navColors
        }
        navRail?.apply {
            itemIconTintList = navColors
            itemTextColor = navColors
        }

        if (savedInstanceState == null) {
            val initial = preferredDestination()
            openDestinationInternal(initial)
            suppressNavigationCallback = true
            bottomNav?.selectedItemId = initial
            navRail?.selectedItemId = initial
            suppressNavigationCallback = false
        } else {
            val restored = restoredTabId()
            currentTabId = restored
            if (supportFragmentManager.backStackEntryCount > 0) {
                // A detail fragment (Settings/Album/Artist) sits on top of the
                // tab. Showing the underlying tab as well overlays both views
                // after recreation (e.g. a theme change), so keep every tab
                // hidden and restore the detail title the Toolbar lost.
                hideAllTabs()
                restoredDetailTitle()?.let { title ->
                    findViewById<com.google.android.material.appbar.MaterialToolbar>(
                        R.id.topToolbar
                    ).title = title
                }
            } else {
                applyTabVisibility(restored)
                // setupToolbar ran before currentTabId was restored, so
                // re-apply the toolbar title/icon for the restored tab.
                updateUpState()
            }
            suppressNavigationCallback = true
            bottomNav?.selectedItemId = restored
            navRail?.selectedItemId = restored
            suppressNavigationCallback = false
        }

        val listener = { itemId: Int ->
            if (!suppressNavigationCallback) openDestination(itemId)
            true
        }
        bottomNav?.setOnItemSelectedListener { listener(it.itemId) }
        navRail?.setOnItemSelectedListener { listener(it.itemId) }
    }

    private fun preferredDestination(): Int = when (prefs.selectedTab) {
        "library" -> R.id.nav_library
        "search" -> R.id.nav_search
        "downloads" -> R.id.nav_downloads
        "spotify" -> R.id.nav_spotify
        else -> R.id.nav_home
    }

    private fun tabLabel(menuId: Int): String = when (menuId) {
        R.id.nav_library -> "library"
        R.id.nav_search -> "search"
        R.id.nav_downloads -> "downloads"
        R.id.nav_spotify -> "spotify"
        else -> "home"
    }

    override fun openDestination(menuId: Int) {
        if (menuId !in tabTags) return
        currentTabId = menuId
        prefs.selectedTab = tabLabel(menuId)
        supportFragmentManager.executePendingTransactions()
        if (supportFragmentManager.backStackEntryCount > 0) {
            supportFragmentManager.popBackStackImmediate(
                null,
                androidx.fragment.app.FragmentManager.POP_BACK_STACK_INCLUSIVE
            )
        }
        openDestinationInternal(menuId)
        suppressNavigationCallback = true
        findViewById<BottomNavigationView?>(R.id.bottomNav)?.selectedItemId = menuId
        findViewById<NavigationRailView?>(R.id.navRail)?.selectedItemId = menuId
        suppressNavigationCallback = false
    }

    private fun openDestinationInternal(menuId: Int) {
        val tag = tabTags[menuId] ?: return
        currentTabId = menuId
        val manager = supportFragmentManager
        if (manager.isStateSaved) return
        manager.commit {
            setReorderingAllowed(true)
            manager.fragments.forEach { fragment ->
                if (fragment.isAdded && fragment.tag != tag) hide(fragment)
            }
            val existing = manager.findFragmentByTag(tag)
            if (existing == null) {
                add(R.id.fragmentContainer, createFragment(menuId), tag)
            } else {
                show(existing)
            }
        }
        // Tab switches must be synchronous: a queued commit lets a rapid
        // second navigation act on a stale fragment list, leaving several
        // tabs visible on top of one another.
        manager.executePendingTransactions()
        updateUpState()
    }

    private fun restoredTabId(): Int {
        val manager = supportFragmentManager
        return tabTags.entries.firstOrNull { (_, tag) ->
            manager.findFragmentByTag(tag)?.let { !it.isHidden } == true
        }?.key ?: preferredDestination()
    }

    private fun restoredDetailTitle(): CharSequence? {
        val manager = supportFragmentManager
        if (manager.backStackEntryCount == 0) return null
        val name = manager.getBackStackEntryAt(manager.backStackEntryCount - 1).name ?: return null
        return when {
            name == TAG_SETTINGS -> getString(R.string.settings)
            name.startsWith("album:") -> {
                val secondColon = name.indexOf(':', ALBUM_PREFIX_LENGTH)
                if (secondColon >= 0) name.substring(secondColon + 1) else null
            }
            name.startsWith("artist:") -> name.removePrefix("artist:")
            else -> null
        }
    }

    private fun hideAllTabs() {
        val manager = supportFragmentManager
        if (manager.isStateSaved) return
        manager.commit {
            setReorderingAllowed(true)
            manager.fragments.forEach { fragment ->
                if (fragment.tag in tabTags.values) hide(fragment)
            }
        }
        manager.executePendingTransactions()
    }

    private fun applyTabVisibility(menuId: Int) {
        val tag = tabTags[menuId] ?: return
        val manager = supportFragmentManager
        if (manager.isStateSaved) return
        manager.commit {
            setReorderingAllowed(true)
            manager.fragments.forEach { fragment ->
                if (fragment.tag in tabTags.values) {
                    if (fragment.tag == tag) show(fragment) else hide(fragment)
                }
            }
        }
        manager.executePendingTransactions()
    }

    private fun createFragment(menuId: Int): Fragment = when (menuId) {
        R.id.nav_library -> LibraryFragment()
        R.id.nav_search -> SearchFragment()
        R.id.nav_downloads -> DownloadsSheetFragment()
        R.id.nav_spotify -> SpotifyFragment()
        else -> HomeFragment()
    }

    private fun setupMiniPlayer() {
        val card = findViewById<View>(R.id.miniPlayerCard)
        val playButton = findViewById<ImageButton>(R.id.miniPlayPause)
        card.setOnClickListener { openPlayer() }
        findViewById<ImageButton>(R.id.miniPrev).setOnClickListener { PlaybackController.previous() }
        playButton.setOnClickListener { PlaybackController.togglePlayPause() }
        findViewById<ImageButton>(R.id.miniNext).setOnClickListener { PlaybackController.next() }
    }

    private fun observePlayback() {
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch {
                    PlaybackController.state.collect { state ->
                        val card = findViewById<View>(R.id.miniPlayerCard)
                        val track = state.currentTrack
                        card.isVisible = track != null
                        findViewById<TextView>(R.id.miniTitle).text =
                            track?.title ?: getString(R.string.player_not_playing)
                        findViewById<TextView>(R.id.miniArtist).text =
                            track?.artist ?: getString(R.string.player_no_track)
                        val playButton = findViewById<ImageButton>(R.id.miniPlayPause)
                        playButton.setImageResource(
                            if (state.isPlaying) R.drawable.ic_pause else R.drawable.ic_play
                        )
                        playButton.contentDescription =
                            getString(if (state.isPlaying) R.string.pause else R.string.play)
                        if (track != null) {
                            AmpGlide.loadArt(
                                findViewById<ImageView>(R.id.miniArt),
                                track.artworkUri,
                                dp(44),
                                10f,
                                getString(R.string.player_artwork_description, track.title)
                            )
                        }
                    }
                }
                launch {
                    PlaybackController.events.collect { message ->
                        Snackbar.make(findViewById(R.id.root), message, Snackbar.LENGTH_SHORT)
                            .setAnchorView(R.id.miniPlayerCard)
                            .show()
                    }
                }
            }
        }
    }

    override fun openAlbum(album: Album) {
        pushFragment(
            tag = "album:${album.id}:${album.name}",
            fragment = AlbumDetailFragment.newInstance(album.id, album.name),
            title = album.name
        )
    }

    override fun openArtist(artistName: String) {
        pushFragment(
            tag = "artist:$artistName",
            fragment = ArtistDetailFragment.newInstance(artistName),
            title = artistName
        )
    }

    override fun openPlayer() {
        if (supportFragmentManager.findFragmentByTag(TAG_PLAYER) != null) return
        NowPlayingSheetFragment().show(supportFragmentManager, TAG_PLAYER)
    }

    override fun openSettings() {
        if (supportFragmentManager.findFragmentByTag(TAG_SETTINGS) != null) return
        pushFragment(TAG_SETTINGS, SettingsFragment(), getString(R.string.settings))
    }

    private fun pushFragment(tag: String, fragment: Fragment, title: CharSequence? = null) {
        val manager = supportFragmentManager
        if (manager.isStateSaved) return
        manager.commit {
            setReorderingAllowed(true)
            manager.fragments.forEach { existing ->
                // Only hide the currently visible fragment. Hiding fragments
                // that are already hidden records them in this back-stack
                // transaction, so popping it would un-hide every tab at once
                // and leave several screens overlapping.
                if (existing.isAdded && !existing.isHidden && existing.tag != tag) {
                    hide(existing)
                }
            }
            add(R.id.fragmentContainer, fragment, tag)
            addToBackStack(tag)
        }
        manager.executePendingTransactions()
        if (title != null) {
            findViewById<com.google.android.material.appbar.MaterialToolbar>(R.id.topToolbar)
                .title = title
        }
    }

    private fun maybeRequestAudioPermission() {
        if (AmpPermissions.hasAudioAccess(this)) return
        if (prefs.hasRequestedAudioPermission) return
        prefs.hasRequestedAudioPermission = true
        launchAudioPermissionRequest()
    }

    override fun requestAudioAccess() {
        if (AmpPermissions.hasAudioAccess(this)) {
            LibraryStore.refresh()
            return
        }
        val audioPermission = AmpPermissions.audioPermission()
        if (prefs.hasRequestedAudioPermission &&
            !shouldShowRequestPermissionRationale(audioPermission)
        ) {
            openAppSettings()
            return
        }
        prefs.hasRequestedAudioPermission = true
        launchAudioPermissionRequest()
    }

    private fun launchAudioPermissionRequest() {
        val permissions = buildList {
            add(AmpPermissions.audioPermission())
            if (AmpPermissions.needsNotificationPermission()) {
                add(Manifest.permission.POST_NOTIFICATIONS)
            }
        }.toTypedArray()
        audioPermissionLauncher.launch(permissions)
    }

    private fun openAppSettings() {
        runCatching {
            startActivity(
                Intent(
                    Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    Uri.parse("package:$packageName")
                )
            )
        }
    }

    private fun handleSpotifyIntent(intent: Intent?): Boolean {
        val data = intent?.data ?: return false
        if (data.scheme != "amp" || data.host != "callback") return false
        SpotifyFragment.pendingCallbackUri = data
        return true
    }

    companion object {
        private const val TAG_PLAYER = "now_playing"
        private const val TAG_SETTINGS = "settings"
        private const val ALBUM_PREFIX_LENGTH = 6
    }
}
