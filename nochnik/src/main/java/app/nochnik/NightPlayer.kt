package app.nochnik

import androidx.core.net.toUri
import android.view.SurfaceView
import androidx.annotation.OptIn
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicText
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy
import kotlinx.coroutines.delay

private val ControlScrim = Color(0xE020201E)
private const val SkipMs = 10_000L

@Composable
internal fun NightPlayer(title: String, factory: DataSource.Factory, onClose: () -> Unit) {
    key(factory) {
        NightPlayerContent(title, factory, onClose)
    }
}

@OptIn(UnstableApi::class)
@Composable
private fun NightPlayerContent(title: String, factory: DataSource.Factory, onClose: () -> Unit) {
    val context = LocalContext.current.applicationContext
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val player = remember {
        val renderers = DefaultRenderersFactory(context).setEnableDecoderFallback(true)
        ExoPlayer.Builder(context, renderers).build().apply {
            setAudioAttributes(AudioAttributes.Builder().setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
                .setUsage(C.USAGE_MEDIA).build(), true)
            trackSelectionParameters = trackSelectionParameters.buildUpon()
                .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
                .build()
        }
    }
    var playback by remember { mutableStateOf(NightPlayback()) }
    var positionMs by remember { mutableLongStateOf(0L) }
    var previewMs by remember { mutableStateOf<Long?>(null) }
    var controlsVisible by remember { mutableStateOf(true) }
    var awaitingFirstResume by remember { mutableStateOf(true) }
    var lastInteraction by remember { mutableLongStateOf(0L) }

    fun revealControls() {
        controlsVisible = true
        lastInteraction++
    }

    fun seek(position: Long) {
        player.seekTo(position)
        positionMs = player.currentPosition.coerceAtLeast(0L)
        revealControls()
    }


    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onEvents(player: Player, events: Player.Events) {
                val tracks = player.currentTracks
                playback = NightPlayback(
                    state = player.playbackState,
                    playing = player.isPlaying,
                    playWhenReady = player.playWhenReady,
                    durationMs = player.duration.coerceAtLeast(0L),
                    seekable = player.isCurrentMediaItemSeekable,
                    videoSize = player.videoSize,
                    error = player.playerError,
                    unsupportedVideo = player.playbackState == Player.STATE_READY &&
                        tracks.containsType(C.TRACK_TYPE_VIDEO) &&
                        !tracks.isTypeSelected(C.TRACK_TYPE_VIDEO),
                )
                positionMs = player.currentPosition.coerceAtLeast(0L)
                if (playback.unsupportedVideo && player.playWhenReady) player.pause()
            }
        }
        player.addListener(listener)
        val mediaItem = MediaItem.fromUri("nochnik:///video".toUri())
        val source = ProgressiveMediaSource.Factory(factory)
            .setLoadErrorHandlingPolicy(DefaultLoadErrorHandlingPolicy(1))
            .createMediaSource(mediaItem)
        player.setMediaSource(source)
        player.prepare()
        onDispose {
            player.removeListener(listener)
            player.release()
        }
    }

    DisposableEffect(player, lifecycle) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME && awaitingFirstResume) {
                awaitingFirstResume = false
                player.play()
            }
            if (event == Lifecycle.Event.ON_PAUSE) player.pause()
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(player) {
        while (true) {
            positionMs = player.currentPosition.coerceAtLeast(0L)
            delay(250L)
        }
    }

    LaunchedEffect(playback.playing, controlsVisible, lastInteraction, previewMs != null) {
        if (playback.playing && controlsVisible && previewMs == null) {
            delay(3_500L)
            controlsVisible = false
        }
    }

    val failed = playback.error != null || playback.unsupportedVideo
    val buffering = !failed && (playback.state == Player.STATE_IDLE ||
        playback.state == Player.STATE_BUFFERING)
    val showControls = controlsVisible || !playback.playing || failed || buffering

    Box(Modifier.fillMaxSize().background(Color.Black), contentAlignment = Alignment.Center) {
        val videoSize = playback.videoSize
        val videoRatio = (videoSize.width * videoSize.pixelWidthHeightRatio / videoSize.height)
            .takeIf { it.isFinite() && it > 0f }
        AndroidView(
            factory = { SurfaceView(it).also(player::setVideoSurfaceView) },
            modifier = if (videoRatio == null) Modifier.fillMaxSize() else Modifier.aspectRatio(videoRatio),
            update = { it.keepScreenOn = playback.playing },
        )

        Box(
            Modifier.fillMaxSize().clickable(
                enabled = playback.playing,
                interactionSource = null,
                indication = null,
                onClickLabel = if (showControls) stringResource(R.string.hide) else stringResource(R.string.show),
            ) {
                if (showControls) controlsVisible = false else revealControls()
            },
        )

        if (showControls) {
            Box(
                Modifier.fillMaxSize()
                    .background(Brush.verticalGradient(
                        0f to Color.Black.copy(alpha = 0.9f),
                        0.3f to Color.Transparent,
                        0.65f to Color.Transparent,
                        1f to Color.Black.copy(alpha = 0.9f),
                    ))
                    .safeDrawingPadding()
                    .padding(horizontal = 16.dp, vertical = 4.dp),
            ) {
                Row(
                    Modifier.align(Alignment.TopStart).fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    PlayerButton(stringResource(R.string.back), onClick = onClose)
                    BasicText(
                        title,
                        Modifier.weight(1f),
                        style = TextStyle(Cream, fontSize = 17.sp, fontWeight = FontWeight.SemiBold),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                if (failed) {
                    Column(
                        Modifier.align(Alignment.Center)
                            .clip(CircleShape)
                            .background(ControlScrim)
                            .padding(horizontal = 24.dp, vertical = 10.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        BasicText(
                            if (playback.unsupportedVideo || playback.error?.isDecoderError() == true) {
                                stringResource(R.string.unsupported)
                            } else {
                                stringResource(R.string.failed)
                            },
                            style = TextStyle(Cream, fontSize = 16.sp),
                        )
                        PlayerButton(stringResource(R.string.retry)) {
                            if (playback.unsupportedVideo) player.stop()
                            playback = playback.copy(error = null, unsupportedVideo = false)
                            player.playWhenReady = true
                            player.prepare()
                            revealControls()
                        }
                    }
                } else {
                    val playingRequested = playback.playWhenReady && playback.state != Player.STATE_ENDED
                    Row(
                        Modifier.align(Alignment.Center),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        PlayerButton(stringResource(R.string.rewind), enabled = playback.seekable) {
                            seek((player.currentPosition - SkipMs).coerceAtLeast(0L))
                        }
                        PlayPauseButton(playingRequested, buffering) {
                            revealControls()
                            if (playingRequested) {
                                player.pause()
                            } else {
                                if (playback.state == Player.STATE_ENDED) seek(0L)
                                player.play()
                            }
                        }
                        PlayerButton(stringResource(R.string.forward), enabled = playback.seekable) {
                            val target = player.currentPosition + SkipMs
                            seek(if (playback.durationMs > 0L) target.coerceAtMost(playback.durationMs) else target)
                        }
                    }

                    val shownPosition = previewMs ?: positionMs
                    Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth()) {
                        SeekBar(
                            shownPosition,
                            playback.durationMs,
                            playback.seekable && playback.durationMs > 0L,
                            onPreview = { previewMs = it },
                            onSeek = ::seek,
                        )
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            val timeStyle = TextStyle(Cream, fontSize = 13.sp)
                            BasicText(formatPosition(shownPosition), style = timeStyle)
                            BasicText(
                                if (playback.durationMs > 0L) formatPosition(playback.durationMs) else "—",
                                style = timeStyle,
                            )
                        }
                    }
                }
            }
        }
    }
}

private data class NightPlayback(
    val state: Int = Player.STATE_IDLE,
    val playing: Boolean = false,
    val playWhenReady: Boolean = false,
    val durationMs: Long = 0L,
    val seekable: Boolean = false,
    val videoSize: VideoSize = VideoSize.UNKNOWN,
    val error: PlaybackException? = null,
    val unsupportedVideo: Boolean = false,
)

private fun PlaybackException.isDecoderError(): Boolean =
    errorCode == PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED ||
        errorCode == PlaybackException.ERROR_CODE_DECODER_INIT_FAILED

@Composable
private fun PlayerButton(label: String, enabled: Boolean = true, onClick: () -> Unit) {
    Box(
        Modifier.heightIn(min = 48.dp)
            .clip(CircleShape)
            .background(ControlScrim)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = 14.dp),
        contentAlignment = Alignment.Center,
    ) {
        BasicText(
            label,
            style = TextStyle(
                Clay.copy(alpha = if (enabled) 1f else 0.45f),
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
            ),
        )
    }
}

@Composable
private fun PlayPauseButton(pause: Boolean, buffering: Boolean, onClick: () -> Unit) {
    val label = if (pause) stringResource(R.string.pause) else stringResource(R.string.play)
    val description = if (buffering) stringResource(R.string.buffering, label) else label
    Box(
        Modifier.size(72.dp)
            .clip(CircleShape)
            .background(ControlScrim)
            .semantics { contentDescription = description }
            .clickable(role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        if (buffering) {
            val transition = rememberInfiniteTransition(label = "buffering")
            val angle by transition.animateFloat(
                initialValue = 0f,
                targetValue = 360f,
                animationSpec = infiniteRepeatable(tween(850, easing = LinearEasing)),
                label = "rotation",
            )
            Canvas(Modifier.size(64.dp)) {
                drawArc(Clay, angle, 95f, false, style = Stroke(2.dp.toPx(), cap = StrokeCap.Round))
            }
        }

        Canvas(Modifier.size(28.dp)) {
            if (pause) {
                val bar = Size(size.width * 0.23f, size.height * 0.76f)
                drawRect(Clay, Offset(size.width * 0.18f, size.height * 0.12f), bar)
                drawRect(Clay, Offset(size.width * 0.59f, size.height * 0.12f), bar)
            } else {
                val triangle = Path().apply {
                    moveTo(size.width * 0.23f, size.height * 0.08f)
                    lineTo(size.width * 0.87f, size.height * 0.5f)
                    lineTo(size.width * 0.23f, size.height * 0.92f)
                    close()
                }
                drawPath(triangle, Clay)
            }
        }
    }
}

@Composable
private fun SeekBar(
    positionMs: Long,
    durationMs: Long,
    enabled: Boolean,
    onPreview: (Long?) -> Unit,
    onSeek: (Long) -> Unit,
) {
    val fraction = if (durationMs > 0L) {
        (positionMs.toDouble() / durationMs).toFloat().coerceIn(0f, 1f)
    } else {
        0f
    }
    val seekLabel = stringResource(R.string.seek)
    val preview by rememberUpdatedState(onPreview)
    val seek by rememberUpdatedState(onSeek)
    val seekGesture = if (enabled) {
        Modifier.pointerInput(durationMs) {
            fun target(x: Float): Long {
                val inset = 7.dp.toPx()
                val trackWidth = (size.width - inset * 2f).coerceAtLeast(1f)
                val progress = ((x - inset) / trackWidth).coerceIn(0f, 1f)
                return (progress.toDouble() * durationMs).toLong()
            }

            awaitEachGesture {
                val down = awaitFirstDown()
                down.consume()
                var selected = target(down.position.x)
                preview(selected)
                try {
                    val released = drag(down.id) { change ->
                        selected = target(change.position.x)
                        preview(selected)
                        change.consume()
                    }
                    if (released) seek(selected)
                } finally {
                    preview(null)
                }
            }
        }
    } else {
        Modifier
    }

    Canvas(
        Modifier.fillMaxWidth().height(48.dp)
            .then(seekGesture)
            .semantics {
                contentDescription = seekLabel
                if (durationMs > 0L) progressBarRangeInfo = ProgressBarRangeInfo(fraction, 0f..1f)
                if (enabled) {
                    setProgress { requested ->
                        onSeek((requested.coerceIn(0f, 1f).toDouble() * durationMs).toLong())
                        true
                    }
                }
            },
    ) {
        val inset = 7.dp.toPx().coerceAtMost(size.width / 2f)
        val start = Offset(inset, center.y)
        val end = Offset(size.width - inset, center.y)
        val thumb = Offset(start.x + (end.x - start.x) * fraction, center.y)
        drawLine(Cream.copy(alpha = 0.40f), start, end, 3.dp.toPx(), StrokeCap.Round)
        if (fraction > 0f) drawLine(Clay, start, thumb, 3.dp.toPx(), StrokeCap.Round)
        if (enabled) drawCircle(Clay, radius = inset, center = thumb)
    }
}

private fun formatPosition(positionMs: Long): String {
    val seconds = positionMs.coerceAtLeast(0L) / 1_000L
    val hours = seconds / 3_600L
    val minutes = (seconds / 60L % 60L).toString().padStart(2, '0')
    val remainder = (seconds % 60L).toString().padStart(2, '0')
    return if (hours > 0L) "$hours:$minutes:$remainder" else "$minutes:$remainder"
}
