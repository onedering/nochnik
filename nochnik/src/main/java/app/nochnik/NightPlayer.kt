package app.nochnik

import android.view.SurfaceView
import androidx.activity.compose.BackHandler
import androidx.annotation.OptIn
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.edit
import androidx.core.net.toUri
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.Tracks
import androidx.media3.common.VideoSize
import androidx.media3.common.text.Cue
import androidx.media3.common.text.CueGroup
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy
import androidx.media3.ui.SubtitleView
import kotlinx.coroutines.delay

internal const val NightSkipMs = 10_000L

@Composable
internal fun NightPlayer(
    title: String,
    factory: DataSource.Factory,
    startMs: Long = 0L,
    onProgress: (Long, Long) -> Unit = { _, _ -> },
    onPlaying: (Boolean) -> Unit = {},
    inPictureInPicture: Boolean = false,
    onPictureInPicture: (() -> Unit)? = null,
    deferPause: () -> Boolean = { false },
    onClose: () -> Unit,
) {
    key(factory) {
        NightPlayerContent(
            title, factory, startMs, onProgress, onPlaying, inPictureInPicture, onPictureInPicture, deferPause, onClose,
        )
    }
}

@OptIn(UnstableApi::class)
@Composable
private fun NightPlayerContent(
    title: String,
    factory: DataSource.Factory,
    startMs: Long,
    onProgress: (Long, Long) -> Unit,
    onPlaying: (Boolean) -> Unit,
    inPictureInPicture: Boolean,
    onPictureInPicture: (() -> Unit)?,
    deferPause: () -> Boolean,
    onClose: () -> Unit,
) {
    val context = LocalContext.current
    val activity = remember(context) { context.playerActivity() }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val progressCallback by rememberUpdatedState(onProgress)
    val playingCallback by rememberUpdatedState(onPlaying)
    val pip by rememberUpdatedState(inPictureInPicture)
    val deferBackgroundPause by rememberUpdatedState(deferPause)
    val player = remember {
        val app = context.applicationContext
        val renderers = DefaultRenderersFactory(app).setEnableDecoderFallback(true)
        ExoPlayer.Builder(app, renderers).build().apply {
            setAudioAttributes(AudioAttributes.Builder().setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
                .setUsage(C.USAGE_MEDIA).build(), true)
            trackSelectionParameters = trackSelectionParameters.buildUpon()
                .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
                .build()
        }
    }
    val preferences = remember { context.getSharedPreferences("player", android.content.Context.MODE_PRIVATE) }
    val adjustmentController = remember(activity) { activity?.let(::NightPlayerAdjustments) }
    var adjustmentsEnabled by remember { mutableStateOf(preferences.getBoolean("adjustments", false)) }
    var feedback by remember { mutableStateOf<NightAdjustment?>(null) }
    var adjusting by remember { mutableStateOf(false) }
    var playback by remember { mutableStateOf(NightPlayback()) }
    var cues by remember { mutableStateOf(emptyList<Cue>()) }
    var positionMs by remember { mutableLongStateOf(startMs.coerceAtLeast(0L)) }
    var previewMs by remember { mutableStateOf<Long?>(null) }
    var controlsVisible by remember { mutableStateOf(true) }
    var awaitingFirstResume by remember { mutableStateOf(true) }
    var lastInteraction by remember { mutableLongStateOf(0L) }
    var lastProgress by remember { mutableStateOf<Pair<Long, Long>?>(null) }
    var scale by remember { mutableStateOf(NightVideoScale.Fit) }
    var panel by remember { mutableStateOf<NightPlayerPanel?>(null) }

    fun reportProgress() {
        val duration = player.duration
        if (duration <= 0L) return
        val position = player.currentPosition.coerceIn(0L, duration)
        val current = position to duration
        if (current != lastProgress) {
            lastProgress = current
            progressCallback(position, duration)
        }
    }

    fun revealControls() {
        controlsVisible = true
        lastInteraction++
    }

    fun close() {
        reportProgress()
        onClose()
    }

    fun closePanel() {
        panel = null
        revealControls()
    }

    fun seek(position: Long, reveal: Boolean = true) {
        if (!player.isCurrentMediaItemSeekable) return
        player.seekTo(playerSeekTarget(position, player.duration))
        positionMs = player.currentPosition.coerceAtLeast(0L)
        reportProgress()
        if (reveal) revealControls()
    }

    fun skip(delta: Long) = seek(player.currentPosition + delta)

    fun togglePlayback() {
        revealControls()
        if (player.playWhenReady && player.playbackState != Player.STATE_ENDED) {
            player.pause()
            reportProgress()
        } else {
            if (player.playbackState == Player.STATE_ENDED) seek(0L)
            player.play()
        }
    }

    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onCues(cueGroup: CueGroup) {
                cues = cueGroup.cues
            }

            override fun onEvents(player: Player, events: Player.Events) {
                val tracks = player.currentTracks
                playback = NightPlayback(
                    state = player.playbackState,
                    playing = player.isPlaying,
                    playWhenReady = player.playWhenReady,
                    durationMs = player.duration.coerceAtLeast(0L),
                    bufferedMs = player.bufferedPosition.coerceAtLeast(0L),
                    seekable = player.isCurrentMediaItemSeekable,
                    videoSize = player.videoSize,
                    tracks = tracks,
                    error = player.playerError,
                    unsupportedVideo = player.playbackState == Player.STATE_READY &&
                        tracks.containsType(C.TRACK_TYPE_VIDEO) &&
                        !tracks.isTypeSelected(C.TRACK_TYPE_VIDEO),
                )
                positionMs = player.currentPosition.coerceAtLeast(0L)
                if (playback.unsupportedVideo && player.playWhenReady) player.pause()
                if (events.contains(Player.EVENT_IS_PLAYING_CHANGED)) playingCallback(player.isPlaying)
                if (playback.state == Player.STATE_ENDED) {
                    reportProgress()
                    revealControls()
                }
            }
        }
        player.addListener(listener)
        val mediaItem = MediaItem.fromUri("nochnik:///video".toUri())
        val source = ProgressiveMediaSource.Factory(factory)
            .setLoadErrorHandlingPolicy(DefaultLoadErrorHandlingPolicy(1))
            .createMediaSource(mediaItem)
        player.setMediaSource(source, startMs.coerceAtLeast(0L))
        player.prepare()
        onDispose {
            reportProgress()
            player.removeListener(listener)
            player.release()
            playingCallback(false)
        }
    }

    DisposableEffect(player, lifecycle) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME && awaitingFirstResume) {
                awaitingFirstResume = false
                player.play()
            }
            if (event == Lifecycle.Event.ON_PAUSE || event == Lifecycle.Event.ON_STOP) {
                val deferring = event == Lifecycle.Event.ON_PAUSE && deferBackgroundPause()
                if (!pip && activity?.isInPictureInPictureMode != true && !deferring) player.pause()
                reportProgress()
            }
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }

    DisposableEffect(adjustmentController) {
        onDispose { adjustmentController?.restoreBrightness() }
    }

    LaunchedEffect(player) {
        while (true) {
            positionMs = player.currentPosition.coerceAtLeast(0L)
            playback = playback.copy(bufferedMs = player.bufferedPosition.coerceAtLeast(0L))
            delay(250L)
        }
    }

    LaunchedEffect(player) {
        while (true) {
            delay(5_000L)
            reportProgress()
        }
    }

    LaunchedEffect(playback.playing, controlsVisible, lastInteraction, previewMs != null, panel, adjusting) {
        if (playback.playing && controlsVisible && previewMs == null && panel == null && !adjusting) {
            delay(3_500L)
            controlsVisible = false
        }
    }

    LaunchedEffect(adjusting, feedback) {
        if (!adjusting && feedback != null) {
            delay(800L)
            feedback = null
        }
    }

    LaunchedEffect(inPictureInPicture) {
        if (inPictureInPicture) {
            panel = null
            feedback = null
        }
    }

    val failed = playback.error != null || playback.unsupportedVideo
    val buffering = !failed && (playback.state == Player.STATE_IDLE ||
        playback.state == Player.STATE_BUFFERING)
    val showControls = (controlsVisible || failed) && !inPictureInPicture
    val requestedPlay = playback.playWhenReady && playback.state != Player.STATE_ENDED
    val visiblePosition = previewMs ?: positionMs

    BackHandler(!inPictureInPicture) {
        when {
            panel != null -> closePanel()
            controlsVisible && !failed -> controlsVisible = false
            else -> close()
        }
    }

    NightPlayerWindow(activity, inPictureInPicture)
    Box(Modifier.fillMaxSize().background(Color.Black).clipToBounds()) {
        NightVideo(player, playback.videoSize, scale, playback.playing, cues)
        if (!failed && panel == null && !inPictureInPicture) {
            NightVideoGestures(
                visible = showControls,
                canSkip = playback.seekable,
                toggleControls = { if (controlsVisible) controlsVisible = false else revealControls() },
                skip = { seek(player.currentPosition + it, reveal = false) },
                startAdjustment = { side ->
                    if (adjustmentsEnabled) adjustmentController?.start(side) { feedback = it } else null
                },
                onAdjusting = { adjusting = it },
            )
        }
        if (!inPictureInPicture) {
            NightPlayerControls(
                visible = showControls,
                interactive = showControls && panel == null,
                title = title,
                playback = playback,
                positionMs = visiblePosition,
                buffering = buffering,
                requestedPlay = requestedPlay,
                onClose = ::close,
                openPanel = { panel = it },
                onTogglePlayback = ::togglePlayback,
                onSkip = ::skip,
                onPreview = { previewMs = it },
                onSeek = { seek(it) },
                onRetry = {
                    if (playback.unsupportedVideo) player.stop()
                    playback = playback.copy(error = null, unsupportedVideo = false)
                    player.playWhenReady = true
                    player.prepare()
                    revealControls()
                },
            )
            feedback?.let { NightAdjustmentIndicator(it, Modifier.align(Alignment.Center)) }
            panel?.let { activePanel ->
                NightPlayerMenu(
                    panel = activePanel,
                    player = player,
                    playback = playback,
                    scale = scale,
                    setScale = { scale = it; closePanel() },
                    adjustmentsEnabled = adjustmentsEnabled,
                    setAdjustmentsEnabled = { enabled ->
                        adjustmentsEnabled = enabled
                        preferences.edit { putBoolean("adjustments", enabled) }
                        if (!enabled) adjustmentController?.restoreBrightness()
                    },
                    requestedPlay = requestedPlay,
                    onOpenPanel = { panel = it },
                    onTogglePlayback = { togglePlayback(); closePanel() },
                    onSkip = { skip(it); closePanel() },
                    onPictureInPicture = onPictureInPicture?.let { enter -> { closePanel(); enter() } },
                    onClose = ::close,
                    onDismiss = ::closePanel,
                )
            }
        }
    }
}

@OptIn(UnstableApi::class)
@Composable
private fun NightVideo(
    player: ExoPlayer,
    videoSize: VideoSize,
    scale: NightVideoScale,
    playing: Boolean,
    cues: List<Cue>,
) {
    BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        val ratio = (videoSize.width * videoSize.pixelWidthHeightRatio / videoSize.height)
            .takeIf { it.isFinite() && it > 0f }
        val screenRatio = maxWidth.value / maxHeight.value
        val viewSize = if (ratio == null || scale == NightVideoScale.Stretch) {
            Modifier.fillMaxSize()
        } else if ((ratio >= screenRatio) == (scale == NightVideoScale.Fit)) {
            Modifier.requiredSize(maxWidth, maxWidth / ratio)
        } else {
            Modifier.requiredSize(maxHeight * ratio, maxHeight)
        }
        AndroidView(
            factory = { SurfaceView(it).also(player::setVideoSurfaceView) },
            modifier = viewSize,
            update = { it.keepScreenOn = playing },
        )
        if (cues.isNotEmpty()) AndroidView(
            factory = { SubtitleView(it).apply { setUserDefaultStyle(); setUserDefaultTextSize() } },
            modifier = if (scale == NightVideoScale.Crop) Modifier.fillMaxSize() else viewSize,
            update = { it.setCues(cues) },
        )
    }
}

internal data class NightPlayback(
    val state: Int = Player.STATE_IDLE,
    val playing: Boolean = false,
    val playWhenReady: Boolean = false,
    val durationMs: Long = 0L,
    val bufferedMs: Long = 0L,
    val seekable: Boolean = false,
    val videoSize: VideoSize = VideoSize.UNKNOWN,
    val tracks: Tracks = Tracks.EMPTY,
    val error: PlaybackException? = null,
    val unsupportedVideo: Boolean = false,
)

internal fun playerSeekTarget(position: Long, duration: Long): Long =
    if (duration > 0) position.coerceIn(0, duration) else position.coerceAtLeast(0)

internal enum class NightVideoScale { Fit, Crop, Stretch }

internal enum class NightPlayerPanel { Menu, Settings, Audio, Subtitles, Speed, Statistics }
