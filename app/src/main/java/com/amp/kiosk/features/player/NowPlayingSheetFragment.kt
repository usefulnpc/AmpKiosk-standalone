package com.amp.kiosk.features.player

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.media.AudioManager
import android.os.Build
import android.os.Bundle
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import androidx.core.content.ContextCompat
import androidx.core.content.getSystemService
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isVisible
import androidx.core.view.updatePadding
import androidx.fragment.app.DialogFragment
import androidx.core.graphics.ColorUtils
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.amp.kiosk.R
import com.amp.kiosk.core.preferences.AmpPreferences
import com.amp.kiosk.core.ui.AmpBlur
import com.amp.kiosk.core.ui.AmpColors
import com.amp.kiosk.core.ui.AmpGlide
import com.amp.kiosk.core.ui.AmpTheme
import com.amp.kiosk.core.ui.AmpUi
import com.amp.kiosk.core.ui.AmpWindowSize
import com.amp.kiosk.core.ui.DragDismissLayout
import com.amp.kiosk.core.ui.dp
import com.amp.kiosk.core.util.AmpFormat
import com.amp.kiosk.data.model.Track
import com.amp.kiosk.downloads.TrackDownloadManager
import com.amp.kiosk.lyrics.LrcLine
import com.amp.kiosk.lyrics.LrcParser
import com.amp.kiosk.lyrics.LyricsResult
import com.amp.kiosk.lyrics.LyricsSource
import com.amp.kiosk.lyrics.OnlineLyricsFetcher
import com.amp.kiosk.playback.PlaybackController
import com.amp.kiosk.playback.PlaybackUiState
import com.amp.kiosk.spotify.SpotifyApiClient
import com.amp.kiosk.spotify.SpotifyAuthManager
import com.google.android.material.button.MaterialButton
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.slider.Slider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class NowPlayingSheetFragment : DialogFragment() {

    private lateinit var root: LinearLayout
    private lateinit var art: ImageView
    private lateinit var bgArt: ImageView
    private lateinit var dragLayout: DragDismissLayout
    private lateinit var topBar: View
    private lateinit var prefs: AmpPreferences
    private var playerBgKey: String? = null
    private lateinit var stage: FrameLayout
    private lateinit var lyricsScroll: ScrollView
    private lateinit var lyricsContainer: LinearLayout
    private lateinit var lyricsBadge: TextView
    private lateinit var titleView: TextView
    private lateinit var artistView: TextView
    private lateinit var deviceView: TextView
    private lateinit var slider: Slider
    private lateinit var elapsedView: TextView
    private lateinit var totalView: TextView
    private lateinit var playButton: ImageButton
    private lateinit var shuffleButton: ImageButton
    private lateinit var repeatButton: ImageButton
    private lateinit var lyricsButton: ImageButton
    private lateinit var volumeRow: LinearLayout

    private var showLyrics = false
    private var sliderTracking = false
    private var lyricsTrackKey: String? = null
    private var lyricsJob: Job? = null
    private var syncedLines: List<LrcLine> = emptyList()
    private var plainLines: List<String> = emptyList()
    private var lyricsSynced = false
    private var lyricsSource: LyricsSource? = null
    private var lyricsLoading = false
    private var lyricsError: String? = null
    private var lyricsFound = false
    private var lastActiveLine = -1
    private var downloadInProgress = false
    private val handledDownloadTasks = mutableSetOf<String>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val context = requireContext()
        setStyle(
            STYLE_NORMAL,
            if (AmpTheme.isDark(context)) R.style.Theme_AmpKiosk_PlayerDialog
            else R.style.Theme_AmpKiosk_PlayerDialog_Light
        )
    }

    override fun onStart() {
        super.onStart()
        val window = dialog?.window ?: return
        window.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        window.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
        window.statusBarColor = Color.TRANSPARENT
        window.navigationBarColor = Color.TRANSPARENT
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            window.isNavigationBarContrastEnforced = false
            window.isStatusBarContrastEnforced = false
        }
        WindowCompat.setDecorFitsSystemWindows(window, false)
        val controller = WindowCompat.getInsetsController(window, window.decorView)
        controller.isAppearanceLightStatusBars = !AmpTheme.isDark(requireContext())
        controller.isAppearanceLightNavigationBars = !AmpTheme.isDark(requireContext())
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        val context = requireContext()
        prefs = AmpPreferences(context)
        root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
        }
        val wide = AmpWindowSize.of(context).isMediumOrLarger
        val padding = if (wide) context.dp(32) else context.dp(18)
        val baseBottom = context.dp(16)
        root.setPadding(padding, 0, padding, baseBottom)
        ViewCompat.setOnApplyWindowInsetsListener(root) { view, insets ->
            val bars = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout()
            )
            view.updatePadding(top = bars.top, bottom = bars.bottom + baseBottom)
            insets
        }

        topBar = buildTopBar(context)
        root.addView(topBar)
        if (wide) {
            root.addView(buildWideContent(context), LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                0,
                1f
            ))
        } else {
            root.addView(buildCompactContent(context), LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                0,
                1f
            ))
        }

        bgArt = ImageView(context).apply {
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
            scaleType = ImageView.ScaleType.CENTER_CROP
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }
        val scrim = View(context).apply {
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
            val bg = AmpTheme.background(context)
            val alpha = if (AmpTheme.isDark(context)) 160 else 165
            setBackgroundColor(ColorUtils.setAlphaComponent(bg, alpha))
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }

        dragLayout = DragDismissLayout(context).apply {
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
            addView(bgArt)
            addView(scrim)
            addView(root, FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            ))
            dragTargets = {
                if (showLyrics) {
                    listOf(topBar)
                } else {
                    listOfNotNull(topBar, stage.takeIf { ::stage.isInitialized })
                }
            }
            onDismissed = { dismissAllowingStateLoss() }
        }
        return dragLayout
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                PlaybackController.state.collect { state -> render(state) }
            }
        }
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                TrackDownloadManager.activeDownloads.collect { tasks ->
                    val track = PlaybackController.state.value.currentTrack ?: return@collect
                    val task = tasks.firstOrNull { it.trackKey == track.stableKey } ?: return@collect
                    if (!task.state.isTerminal || !handledDownloadTasks.add(task.id)) return@collect
                    downloadInProgress = false
                    val context = context ?: return@collect
                    when {
                        task.state == com.amp.kiosk.downloads.provider.DownloadState.COMPLETED ->
                            Toast.makeText(
                                context,
                                getString(R.string.player_download_complete, task.destinationFolder),
                                Toast.LENGTH_LONG
                            ).show()
                        task.state == com.amp.kiosk.downloads.provider.DownloadState.FAILED &&
                            task.errorKind == com.amp.kiosk.downloads.provider.DownloadErrorKind.NO_AUTHORIZED_SOURCE ->
                            promptForAudioUrl(track)
                        task.state == com.amp.kiosk.downloads.provider.DownloadState.FAILED ->
                            Toast.makeText(
                                context,
                                getString(R.string.player_download_failed, task.status),
                                Toast.LENGTH_LONG
                            ).show()
                    }
                }
            }
        }
        render(PlaybackController.state.value)
    }

    private fun buildTopBar(context: Context): View {
        val bar = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = context.dp(60)
            setPadding(0, context.dp(6), 0, context.dp(2))
        }
        bar.addView(
            AmpUi.iconButton(
                context,
                R.drawable.ic_close,
                getString(R.string.player_close)
            ) { if (::dragLayout.isInitialized) dragLayout.dismissAnimated() else dismiss() }
        )
        bar.addView(
            AmpUi.titleMedium(context, getString(R.string.now_playing)),
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginStart = context.dp(8)
            }
        )
        bar.addView(
            AmpUi.iconButton(
                context,
                R.drawable.ic_devices,
                getString(R.string.player_device_picker)
            ) { openDevicePicker() }
        )
        lyricsButton = AmpUi.iconButton(
            context,
            R.drawable.ic_lyrics,
            getString(R.string.player_open_lyrics),
            tint = AmpTheme.onSurfaceVariant(context)
        ) { toggleLyrics() }
        bar.addView(lyricsButton)
        bar.addView(
            AmpUi.iconButton(
                context,
                R.drawable.ic_download,
                getString(R.string.download)
            ) { downloadCurrentTrack() }
        )
        return bar
    }

    private fun buildWideContent(context: Context): View {
        val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        row.addView(buildStage(context), LinearLayout.LayoutParams(
            0,
            ViewGroup.LayoutParams.MATCH_PARENT,
            1.1f
        ).apply { marginEnd = context.dp(24) })
        val infoScroll = ScrollView(context).apply {
            isFillViewport = true
            clipToPadding = false
        }
        infoScroll.addView(
            buildInfoPanel(context),
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        )
        row.addView(infoScroll, LinearLayout.LayoutParams(
            0,
            ViewGroup.LayoutParams.MATCH_PARENT,
            1f
        ))
        return row
    }

    private fun buildCompactContent(context: Context): View {
        val column = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
        }
        val stageView = buildStage(context)
        stage.minimumHeight = context.dp(150)
        column.addView(stageView, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            0,
            1f
        ))
        column.addView(buildInfoPanel(context))
        return column
    }

    private fun buildStage(context: Context): View {
        stage = FrameLayout(context)
        art = ImageView(context).apply {
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
            scaleType = ImageView.ScaleType.FIT_CENTER
            setPadding(context.dp(12), context.dp(12), context.dp(12), context.dp(12))
        }
        lyricsScroll = ScrollView(context).apply {
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
            isVisible = false
            clipToPadding = false
        }
        lyricsContainer = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(context.dp(12), context.dp(24), context.dp(12), context.dp(24))
        }
        lyricsBadge = AmpUi.caption(context).apply {
            gravity = Gravity.CENTER
            setPadding(0, 0, 0, context.dp(12))
            isVisible = false
        }
        val lyricsBox = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            addView(lyricsBadge)
            addView(lyricsContainer)
        }
        lyricsScroll.addView(lyricsBox)
        stage.addView(art)
        stage.addView(lyricsScroll)
        return stage
    }

    private fun buildInfoPanel(context: Context): View {
        val panel = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(0, context.dp(10), 0, 0)
        }
        titleView = AmpUi.titleLarge(context, getString(R.string.player_not_playing)).apply {
            maxLines = 2
            ellipsize = android.text.TextUtils.TruncateAt.END
            gravity = Gravity.CENTER
        }
        artistView = AmpUi.body(context, getString(R.string.player_no_track)).apply {
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
            gravity = Gravity.CENTER
            setPadding(0, context.dp(2), 0, 0)
        }
        deviceView = AmpUi.caption(context, getString(R.string.player_playing_from_tablet)).apply {
            gravity = Gravity.CENTER
            setPadding(0, context.dp(4), 0, context.dp(8))
        }
        panel.addView(titleView)
        panel.addView(artistView)
        panel.addView(deviceView)

        slider = Slider(context).apply {
            valueFrom = 0f
            valueTo = 1f
            stepSize = 0f
            value = 0f
            contentDescription = getString(R.string.player_progress)
            labelBehavior = com.google.android.material.slider.LabelFormatter.LABEL_GONE
            thumbTintList = ColorStateList.valueOf(AmpTheme.accentColor(context))
            trackActiveTintList = ColorStateList.valueOf(AmpTheme.accentColor(context))
            trackInactiveTintList = ColorStateList.valueOf(
                AmpColors.withAlpha(AmpTheme.onSurfaceVariant(context), 0.3f)
            )
        }
        slider.addOnChangeListener { _, value, fromUser ->
            if (fromUser) {
                elapsedView.text = AmpFormat.duration((value * 1000f).toLong())
            }
        }
        slider.addOnSliderTouchListener(object : Slider.OnSliderTouchListener {
            override fun onStartTrackingTouch(slider: Slider) {
                sliderTracking = true
            }

            override fun onStopTrackingTouch(slider: Slider) {
                sliderTracking = false
                PlaybackController.seekTo((slider.value * 1000f).toLong())
            }
        })
        panel.addView(slider, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        ))

        val timeRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        elapsedView = AmpUi.caption(context, "0:00")
        totalView = AmpUi.caption(context, "0:00").apply { gravity = Gravity.END }
        timeRow.addView(elapsedView, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        timeRow.addView(totalView, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        panel.addView(timeRow)

        panel.addView(buildControls(context), LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = context.dp(6) })

        panel.addView(buildActions(context), LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = context.dp(6) })

        volumeRow = buildVolumeRow(context)
        panel.addView(volumeRow)
        return panel
    }

    private fun buildControls(context: Context): View {
        val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setPadding(0, context.dp(8), 0, context.dp(8))
        }
        shuffleButton = AmpUi.iconButton(
            context,
            R.drawable.ic_shuffle,
            getString(R.string.player_shuffle_off),
            tint = AmpTheme.onSurfaceVariant(context)
        ) { PlaybackController.toggleShuffle() }
        repeatButton = AmpUi.iconButton(
            context,
            R.drawable.ic_repeat,
            getString(R.string.player_repeat_off),
            tint = AmpTheme.onSurfaceVariant(context)
        ) { PlaybackController.cycleRepeat() }
        val previous = AmpUi.iconButton(
            context,
            R.drawable.ic_skip_previous,
            getString(R.string.previous)
        ) { PlaybackController.previous() }
        val next = AmpUi.iconButton(
            context,
            R.drawable.ic_skip_next,
            getString(R.string.next)
        ) { PlaybackController.next() }
        playButton = ImageButton(context).apply {
            setImageResource(R.drawable.ic_play)
            contentDescription = getString(R.string.play)
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(AmpTheme.accentColor(context))
            }
            setColorFilter(AmpTheme.onAccent(context))
            setPadding(context.dp(18), context.dp(18), context.dp(18), context.dp(18))
            setOnClickListener { PlaybackController.togglePlayPause() }
        }
        row.addView(shuffleButton, LinearLayout.LayoutParams(context.dp(48), context.dp(56)))
        row.addView(previous, LinearLayout.LayoutParams(context.dp(56), context.dp(64)))
        row.addView(playButton, LinearLayout.LayoutParams(context.dp(72), context.dp(72)).apply {
            marginStart = context.dp(8)
            marginEnd = context.dp(8)
        })
        row.addView(next, LinearLayout.LayoutParams(context.dp(56), context.dp(64)))
        row.addView(repeatButton, LinearLayout.LayoutParams(context.dp(48), context.dp(56)))
        return row
    }

    private fun buildActions(context: Context): View {
        val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }
        row.addView(
            actionButton(context, R.drawable.ic_queue, getString(R.string.queue)) {
                QueueSheetFragment().show(parentFragmentManager, "queue")
            },
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        )
        row.addView(
            actionButton(context, R.drawable.ic_lyrics, getString(R.string.lyrics)) {
                toggleLyrics()
            },
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        )
        row.addView(
            actionButton(context, R.drawable.ic_download, getString(R.string.download)) {
                downloadCurrentTrack()
            },
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        )
        return row
    }

    private fun actionButton(
        context: Context,
        icon: Int,
        label: String,
        onClick: () -> Unit
    ): MaterialButton = MaterialButton(
        context,
        null,
        com.google.android.material.R.attr.borderlessButtonStyle
    ).apply {
        text = label
        setIconResource(icon)
        iconTint = ColorStateList.valueOf(AmpTheme.accentColor(context))
        setTextColor(AmpTheme.onSurfaceVariant(context))
        isAllCaps = false
        minHeight = context.dp(44)
        insetTop = 0
        insetBottom = 0
        setOnClickListener { onClick() }
    }

    private fun buildVolumeRow(context: Context): LinearLayout =
        com.amp.kiosk.core.ui.VolumeControlView(context).apply {
            onUserVolumeChanged = { level, max ->
                PlaybackController.setVolumeFromStream(level, max)
            }
            setPadding(0, context.dp(2), 0, 0)
        }

    private fun render(state: PlaybackUiState) {
        if (!::titleView.isInitialized) return
        val context = requireContext()
        val track = state.currentTrack
        titleView.text = track?.title ?: getString(R.string.player_not_playing)
        artistView.text = track?.artist ?: getString(R.string.player_no_track)
        deviceView.text = when {
            state.isSpotifyMode -> getString(R.string.player_spotify_device, state.activeDeviceName)
            else -> getString(R.string.player_playing_from_tablet)
        }
        playButton.setImageResource(if (state.isPlaying) R.drawable.ic_pause else R.drawable.ic_play)
        playButton.contentDescription = getString(if (state.isPlaying) R.string.pause else R.string.play)
        playButton.background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(AmpTheme.accentColor(context))
        }
        playButton.setColorFilter(AmpTheme.onAccent(context))

        shuffleButton.setColorFilter(
            if (state.shuffleEnabled) AmpTheme.accentColor(context)
            else AmpTheme.onSurfaceVariant(context)
        )
        shuffleButton.contentDescription = getString(
            if (state.shuffleEnabled) R.string.player_shuffle_on else R.string.player_shuffle_off
        )
        val repeatIcon = when (state.repeatMode) {
            androidx.media3.common.Player.REPEAT_MODE_ONE -> R.drawable.ic_repeat_one
            else -> R.drawable.ic_repeat
        }
        repeatButton.setImageResource(repeatIcon)
        repeatButton.setColorFilter(
            if (state.repeatMode != androidx.media3.common.Player.REPEAT_MODE_OFF) AmpTheme.accentColor(context)
            else AmpTheme.onSurfaceVariant(context)
        )
        repeatButton.contentDescription = getString(
            when (state.repeatMode) {
                androidx.media3.common.Player.REPEAT_MODE_ONE -> R.string.player_repeat_one
                androidx.media3.common.Player.REPEAT_MODE_ALL -> R.string.player_repeat_all
                else -> R.string.player_repeat_off
            }
        )

        val duration = state.durationMs.coerceAtLeast(0L)
        val position = state.positionMs.coerceIn(0L, duration.takeIf { it > 0 } ?: Long.MAX_VALUE)
        val maxSeconds = (duration / 1000f).coerceAtLeast(1f)
        if (!sliderTracking) {
            // Shrink the current value before shrinking the range; Material
            // Slider throws if a value sits outside [valueFrom, valueTo].
            if (slider.value > maxSeconds) slider.value = maxSeconds
            if (slider.valueTo != maxSeconds) slider.valueTo = maxSeconds
            slider.value = (position / 1000f).coerceIn(0f, maxSeconds)
        } else if (slider.valueTo < maxSeconds) {
            slider.valueTo = maxSeconds
        }
        elapsedView.text = AmpFormat.duration(position)
        totalView.text = AmpFormat.duration(duration)
        volumeRow.isVisible = !state.isSpotifyMode

        if (track == null) {
            updatePlayerBackground(null)
            AmpGlide.loadArt(art, null, context.dp(400), 16f, null)
            showEmptyLyrics()
            return
        }
        updatePlayerBackground(track)
        AmpGlide.loadArt(
            art,
            track.artworkUri,
            context.dp(480),
            20f,
            getString(R.string.player_artwork_description, track.title)
        )
        if (track.stableKey != lyricsTrackKey) {
            loadLyrics(track)
        }
        if (showLyrics && lyricsSynced && syncedLines.isNotEmpty()) {
            updateLyricsHighlight(state.positionMs)
        }
    }

    /**
     * Blurred artwork fills the whole player behind the scrim and content.
     * Reloads only when the track or the user's blur radius changes; the
     * 500 ms playback ticker re-renders constantly but lands here cheaply.
     */
    private fun updatePlayerBackground(track: Track?) {
        if (!::bgArt.isInitialized) return
        val context = requireContext()
        val radius = prefs.playerBlurRadiusPx
        val key = (track?.stableKey ?: "none") + "|" + radius
        if (key == playerBgKey) return
        playerBgKey = key
        if (track == null) {
            bgArt.setImageBitmap(
                AmpBlur.blurredCopy(solidBitmap(AmpTheme.background(context)), radius)
            )
            return
        }
        AmpGlide.loadBitmap(bgArt, track.artworkUri, context.dp(320)) { bitmap ->
            if (playerBgKey != key || !isAdded) return@loadBitmap
            lifecycleScope.launch {
                val blurred = withContext(Dispatchers.Default) {
                    val source = bitmap ?: solidBitmap(AmpTheme.background(context))
                    AmpBlur.blurredCopy(source, radius)
                }
                if (playerBgKey == key && isAdded) {
                    bgArt.setImageBitmap(blurred)
                }
            }
        }
    }

    private fun solidBitmap(color: Int): Bitmap {
        val bmp = Bitmap.createBitmap(16, 16, Bitmap.Config.ARGB_8888)
        bmp.eraseColor(color)
        return bmp
    }

    private fun toggleLyrics() {
        showLyrics = !showLyrics
        art.isVisible = !showLyrics
        lyricsScroll.isVisible = showLyrics
        lyricsButton.setColorFilter(
            if (showLyrics) AmpTheme.accentColor(requireContext())
            else AmpTheme.onSurfaceVariant(requireContext())
        )
        if (showLyrics) {
            val track = PlaybackController.state.value.currentTrack
            if (track == null) {
                showEmptyLyrics()
            } else {
                renderLyrics()
            }
        }
    }

    private fun loadLyrics(track: Track) {
        lyricsTrackKey = track.stableKey
        lyricsJob?.cancel()
        syncedLines = emptyList()
        plainLines = emptyList()
        lyricsFound = false
        lyricsError = null
        lyricsSource = null
        lyricsLoading = true
        lyricsSynced = false
        lastActiveLine = -1
        renderLyrics()
        lyricsJob = viewLifecycleOwner.lifecycleScope.launch {
            val result = OnlineLyricsFetcher.loadLyrics(requireContext(), track)
            if (lyricsTrackKey != track.stableKey) return@launch
            lyricsLoading = false
            when (result) {
                is LyricsResult.Found -> {
                    lyricsFound = true
                    lyricsSource = result.source
                    val parsed = if (result.synced) LrcParser.parse(result.text) else emptyList()
                    if (parsed.isNotEmpty()) {
                        syncedLines = parsed
                        lyricsSynced = true
                    } else {
                        plainLines = result.text.lineSequence()
                            .map { it.trim() }
                            .filter { it.isNotBlank() }
                            .take(500)
                            .toList()
                        lyricsSynced = false
                    }
                    renderLyrics()
                }

                LyricsResult.NotFound -> {
                    lyricsFound = false
                    renderLyrics()
                }

                is LyricsResult.Error -> {
                    lyricsError = result.message
                    renderLyrics()
                }
            }
        }
    }

    private fun showEmptyLyrics() {
        if (!::lyricsContainer.isInitialized) return
        lyricsLoading = false
        lyricsFound = false
        lyricsError = null
        syncedLines = emptyList()
        plainLines = emptyList()
        renderLyrics()
    }

    private fun renderLyrics() {
        if (!::lyricsContainer.isInitialized) return
        val context = requireContext()
        lyricsContainer.removeAllViews()
        lyricsBadge.isVisible = false
        if (lyricsLoading) {
            lyricsContainer.addView(AmpUi.loadingView(context, getString(R.string.lyrics_loading)))
            return
        }
        if (lyricsError != null) {
            lyricsContainer.addView(
                AmpUi.stateView(
                    context,
                    R.drawable.ic_wifi_off,
                    getString(R.string.lyrics_error_title),
                    getString(R.string.lyrics_error_message),
                    getString(R.string.lyrics_retry)
                ) {
                    lyricsTrackKey = null
                    PlaybackController.state.value.currentTrack?.let { loadLyrics(it) }
                }
            )
            return
        }
        if (!lyricsFound) {
            lyricsContainer.addView(
                AmpUi.stateView(
                    context,
                    R.drawable.ic_lyrics,
                    getString(R.string.lyrics_empty_title),
                    getString(R.string.lyrics_empty_message)
                )
            )
            return
        }
        lyricsBadge.isVisible = true
        lyricsBadge.text = when {
            lyricsSynced && lyricsSource == LyricsSource.LOCAL_FILE ->
                getString(R.string.lyrics_synced_badge) + " · " + getString(R.string.lyrics_local_badge)
            lyricsSynced -> getString(R.string.lyrics_synced_badge)
            else -> getString(R.string.lyrics_unsynced_badge)
        }
        if (lyricsSynced) {
            syncedLines.forEachIndexed { index, line ->
                val text = TextView(context).apply {
                    text = line.text
                    gravity = Gravity.CENTER
                    setPadding(context.dp(7), context.dp(10), context.dp(7), context.dp(10))
                    setTextColor(AmpTheme.onSurfaceVariant(context))
                    setOnClickListener {
                        PlaybackController.seekTo(line.timeMs)
                        if (!showLyrics) toggleLyrics()
                    }
                }
                lyricsContainer.addView(text)
                if (index == 0) lastActiveLine = -1
            }
            updateLyricsHighlight(PlaybackController.state.value.positionMs)
        } else {
            plainLines.forEach { line ->
                lyricsContainer.addView(AmpUi.body(context, line).apply {
                    gravity = Gravity.CENTER
                    setPadding(context.dp(7), context.dp(6), context.dp(7), context.dp(6))
                })
            }
        }
    }

    private fun updateLyricsHighlight(positionMs: Long) {
        if (!lyricsSynced || syncedLines.isEmpty()) return
        val active = LrcParser.activeLineIndex(syncedLines, positionMs)
        if (active == lastActiveLine) return
        lastActiveLine = active
        val context = requireContext()
        for (i in 0 until lyricsContainer.childCount) {
            val view = lyricsContainer.getChildAt(i) as? TextView ?: continue
            val isActive = i == active
            view.setTextColor(
                if (isActive) AmpTheme.accentColor(context) else AmpTheme.onSurfaceVariant(context)
            )
            view.setTextSize(if (isActive) 19f else 15f)
            if (isActive) {
                view.alpha = 1f
            } else {
                view.alpha = 0.82f
            }
        }
        lyricsContainer.getChildAt(active)?.let { child ->
            val target = (child.top - lyricsScroll.height / 3).coerceAtLeast(0)
            lyricsScroll.smoothScrollTo(0, target)
        }
    }

    private fun openDevicePicker() {
        val context = requireContext()
        val auth = SpotifyAuthManager(context)
        if (!auth.isConnected()) {
            Toast.makeText(context, R.string.player_spotify_connect_hint, Toast.LENGTH_SHORT).show()
            return
        }
        val api = SpotifyApiClient(auth)
        viewLifecycleOwner.lifecycleScope.launch {
            api.getDevices().fold(
                onSuccess = { devices ->
                    if (devices.isEmpty()) {
                        Toast.makeText(context, R.string.player_no_spotify_devices, Toast.LENGTH_SHORT).show()
                        return@fold
                    }
                    val labels = devices.map { "${it.name} (${it.type}, ${it.volumePercent}%)" }.toTypedArray()
                    MaterialAlertDialogBuilder(context)
                        .setTitle(R.string.player_device_picker)
                        .setItems(labels) { _, index ->
                            val device = devices[index]
                            PlaybackController.setSpotifyDevice(device.id, device.name)
                        }
                        .setNegativeButton(R.string.cancel, null)
                        .show()
                },
                onFailure = {
                    Toast.makeText(context, R.string.spotify_network_error, Toast.LENGTH_SHORT).show()
                }
            )
        }
    }

    private fun downloadCurrentTrack() {
        val track = PlaybackController.state.value.currentTrack ?: return
        if (downloadInProgress) return
        val context = requireContext()
        // Real provider workflow: the selected download provider resolves an
        // authorized source in the background (WorkManager); progress and
        // terminal states surface via TrackDownloadManager.activeDownloads.
        TrackDownloadManager.startDownload(context, track).fold(
            onSuccess = {
                downloadInProgress = true
                Toast.makeText(context, R.string.player_download_started, Toast.LENGTH_SHORT).show()
            },
            onFailure = { error ->
                val kind = (error as? com.amp.kiosk.downloads.provider.DownloadException)?.kind
                val messageRes = if (kind == com.amp.kiosk.downloads.provider.DownloadErrorKind.DUPLICATE) {
                    R.string.downloads_already
                } else {
                    R.string.player_download_failed
                }
                Toast.makeText(
                    context,
                    if (messageRes == R.string.downloads_already) {
                        getString(messageRes)
                    } else {
                        getString(messageRes, error.message.orEmpty())
                    },
                    Toast.LENGTH_LONG
                ).show()
            }
        )
    }

    private fun promptForAudioUrl(track: Track) {
        val context = requireContext()
        val input = EditText(context).apply {
            hint = getString(R.string.player_download_url_hint)
            setSingleLine(true)
        }
        val box = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(context.dp(24), context.dp(8), context.dp(24), 0)
            addView(AmpUi.caption(context, getString(R.string.download_no_source_message)))
            addView(input, LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = context.dp(12) })
        }
        MaterialAlertDialogBuilder(context)
            .setTitle(R.string.download_no_source_title)
            .setView(box)
            .setPositiveButton(R.string.download_manual_url) { _, _ ->
                val url = input.text.toString().trim()
                if (!url.startsWith("http://") && !url.startsWith("https://")) {
                    Toast.makeText(context, R.string.player_download_url_invalid, Toast.LENGTH_SHORT).show()
                    return@setPositiveButton
                }
                downloadInProgress = true
                handledDownloadTasks.clear()
                TrackDownloadManager.startDownload(context, track, url).fold(
                    onSuccess = {
                        Toast.makeText(context, R.string.player_download_started, Toast.LENGTH_SHORT).show()
                    },
                    onFailure = { error ->
                        downloadInProgress = false
                        Toast.makeText(
                            context,
                            getString(R.string.player_download_failed, error.message.orEmpty()),
                            Toast.LENGTH_LONG
                        ).show()
                    }
                )
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }
}
