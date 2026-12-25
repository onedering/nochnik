package app.nochnik

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.hideFromAccessibility
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.common.C
import androidx.media3.common.PlaybackException
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

internal val NightControlSurface = Color(0xDB171716)

@Composable
internal fun NightPlayerControls(
    visible: Boolean,
    interactive: Boolean,
    title: String,
    playback: NightPlayback,
    positionMs: Long,
    buffering: Boolean,
    requestedPlay: Boolean,
    onClose: () -> Unit,
    openPanel: (NightPlayerPanel) -> Unit,
    onTogglePlayback: () -> Unit,
    onSkip: (Long) -> Unit,
    onPreview: (Long?) -> Unit,
    onSeek: (Long) -> Unit,
    onRetry: () -> Unit,
) {
    val alpha by animateFloatAsState(if (visible) 1f else 0f, tween(180), label = "player controls")
    if (!visible && alpha == 0f) return
    val error = playback.error
    val failed = error != null || playback.unsupportedVideo
    val hiddenSemantics = if (interactive) Modifier else Modifier.semantics { hideFromAccessibility() }
    BoxWithConstraints(Modifier.fillMaxSize().alpha(alpha).then(hiddenSemantics)) {
        val portrait = maxHeight > maxWidth
        val compact = maxHeight <= 380.dp
        val inset = if (compact) 6.dp else 14.dp
        val playSize = if (compact) 56.dp else 72.dp
        val skipSize = if (compact) 48.dp else 56.dp
        val gap = (maxWidth * 0.07f).coerceIn(20.dp, 72.dp)
        val titleTop = (maxHeight * 0.13f).coerceIn(68.dp, 160.dp)
        val titleSize = if (portrait) (maxWidth.value * 0.05f).coerceIn(19f, 27f)
            else (maxWidth.value * 0.021f).coerceIn(17f, 24f)

        Box(
            Modifier.fillMaxSize().background(Brush.verticalGradient(
                0f to Color.Black.copy(alpha = 0.78f),
                0.31f to Color.Transparent,
                0.60f to Color.Transparent,
                1f to Color.Black.copy(alpha = 0.86f),
            )),
        )

        Box(Modifier.fillMaxSize().safeDrawingPadding()) {
            Row(
                Modifier.align(Alignment.TopCenter).fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                NightIconButton(NightPlayerIcon.Back, stringResource(R.string.back), 48.dp, interactive, onClick = onClose)
                if (portrait) Box(Modifier.weight(1f)) else BasicText(
                    title,
                    Modifier.weight(1f),
                    style = TextStyle(Cream, fontSize = titleSize.sp, fontWeight = FontWeight.SemiBold),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (!failed) NightIconButton(
                    NightPlayerIcon.Menu, stringResource(R.string.night_player_menu), 48.dp, interactive,
                ) { openPanel(NightPlayerPanel.Menu) }
            }
            if (portrait) BasicText(
                title,
                Modifier.align(Alignment.TopCenter).fillMaxWidth().padding(top = titleTop, start = 18.dp, end = 18.dp),
                style = TextStyle(Cream, fontSize = titleSize.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )

            if (!failed) {
                val seekable = playback.seekable && playback.durationMs > 0L
                val actionSize = if (compact) 44.dp else 48.dp
                Column(
                    Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                        .padding(start = 14.dp, end = 14.dp, bottom = inset),
                ) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        val timeStyle = TextStyle(Cream, fontSize = 13.sp)
                        BasicText(nightFormatPosition(positionMs), style = timeStyle)
                        BasicText(
                            if (playback.durationMs > 0L) nightFormatPosition(playback.durationMs) else "—",
                            style = timeStyle,
                        )
                    }
                    NightSeekBar(
                        positionMs, playback.bufferedMs, playback.durationMs,
                        enabled = seekable && interactive,
                        onPreview = onPreview, onSeek = onSeek,
                    )
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Row(
                            Modifier.weight(1f).then(
                                if (interactive) Modifier.horizontalScroll(rememberScrollState()) else Modifier,
                            ),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            if (playback.tracks.containsType(C.TRACK_TYPE_AUDIO)) PlayerChip(
                                stringResource(R.string.night_player_audio), actionSize, interactive,
                            ) { openPanel(NightPlayerPanel.Audio) }
                            if (playback.tracks.containsType(C.TRACK_TYPE_TEXT)) PlayerChip(
                                stringResource(R.string.night_player_subtitles), actionSize, interactive,
                            ) { openPanel(NightPlayerPanel.Subtitles) }
                            PlayerChip(stringResource(R.string.night_player_speed), actionSize, interactive) {
                                openPanel(NightPlayerPanel.Speed)
                            }
                        }
                        NightIconButton(
                            NightPlayerIcon.Settings, stringResource(R.string.night_player_settings), actionSize, interactive,
                            background = NightControlSurface,
                        ) { openPanel(NightPlayerPanel.Settings) }
                    }
                }
            }
        }

        if (failed) {
            Column(
                Modifier.align(Alignment.Center).padding(horizontal = 24.dp)
                    .clip(RoundedCornerShape(20.dp)).background(NightControlSurface)
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                val decoderError = error?.errorCode == PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED ||
                    error?.errorCode == PlaybackException.ERROR_CODE_DECODER_INIT_FAILED
                BasicText(
                    stringResource(if (playback.unsupportedVideo || decoderError) R.string.unsupported else R.string.failed),
                    style = TextStyle(Cream, fontSize = 16.sp, textAlign = TextAlign.Center),
                )
                PlayerChip(stringResource(R.string.retry), 48.dp, interactive, onClick = onRetry)
            }
        } else {
            Row(
                Modifier.align(Alignment.Center),
                horizontalArrangement = Arrangement.spacedBy(gap),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                NightIconButton(
                    NightPlayerIcon.Rewind, stringResource(R.string.rewind), skipSize, interactive,
                    enabled = playback.seekable, background = NightControlSurface,
                ) { onSkip(-NightSkipMs) }
                val label = stringResource(if (requestedPlay) R.string.pause else R.string.play)
                NightIconButton(
                    if (requestedPlay) NightPlayerIcon.Pause else NightPlayerIcon.Play,
                    if (buffering) stringResource(R.string.buffering, label) else label,
                    playSize, interactive, background = NightControlSurface, buffering = buffering,
                    onClick = onTogglePlayback,
                )
                NightIconButton(
                    NightPlayerIcon.Forward, stringResource(R.string.forward), skipSize, interactive,
                    enabled = playback.seekable, background = NightControlSurface,
                ) { onSkip(NightSkipMs) }
            }
        }
    }
}

@Composable
private fun PlayerChip(label: String, height: Dp, interactive: Boolean, onClick: () -> Unit) {
    Box(
        Modifier.heightIn(min = height).clip(RoundedCornerShape(16.dp)).background(NightControlSurface)
            .then(if (interactive) Modifier.clickable(role = Role.Button, onClick = onClick) else Modifier)
            .padding(horizontal = 12.dp, vertical = 6.dp),
        contentAlignment = Alignment.Center,
    ) {
        BasicText(label, style = TextStyle(Cream, fontSize = 13.sp, fontWeight = FontWeight.SemiBold))
    }
}

internal enum class NightPlayerIcon { Back, Menu, Settings, Rewind, Forward, Play, Pause }

@Composable
internal fun NightIconButton(
    icon: NightPlayerIcon,
    label: String,
    diameter: Dp,
    interactive: Boolean,
    enabled: Boolean = true,
    background: Color = Color.Transparent,
    buffering: Boolean = false,
    onClick: () -> Unit,
) {
    val tint = when (icon) {
        NightPlayerIcon.Play, NightPlayerIcon.Pause -> Clay
        else -> Cream
    }.copy(alpha = if (enabled) 1f else 0.42f)
    val hit = if (interactive) Modifier.semantics { contentDescription = label }
        .clickable(enabled = enabled, role = Role.Button, onClick = onClick) else Modifier
    Box(
        Modifier.size(diameter).clip(CircleShape).background(background).then(hit),
        contentAlignment = Alignment.Center,
    ) {
        if (buffering) {
            val transition = rememberInfiniteTransition(label = "buffering")
            val angle by transition.animateFloat(
                initialValue = 0f, targetValue = 360f,
                animationSpec = infiniteRepeatable(tween(850, easing = LinearEasing)), label = "rotation",
            )
            Canvas(Modifier.size(diameter - 6.dp)) {
                drawArc(Clay, angle, 95f, false, style = Stroke(2.dp.toPx(), cap = StrokeCap.Round))
            }
        }
        val iconSize = when (icon) {
            NightPlayerIcon.Rewind, NightPlayerIcon.Forward -> 34.dp
            NightPlayerIcon.Play, NightPlayerIcon.Pause -> if (diameter > 56.dp) 44.dp else 34.dp
            else -> 24.dp
        }
        Canvas(Modifier.size(iconSize)) {
            val unit = size.width / 32
            fun point(x: Number, y: Number) = Offset(x.toFloat() * unit, y.toFloat() * unit)
            val stroke = Stroke(unit * 2.4f, cap = StrokeCap.Round)
            when (icon) {
                NightPlayerIcon.Back -> {
                    drawLine(tint, point(20, 6), point(10, 16), stroke.width, StrokeCap.Round)
                    drawLine(tint, point(10, 16), point(20, 26), stroke.width, StrokeCap.Round)
                }
                NightPlayerIcon.Menu -> (8..24 step 8).forEach { drawCircle(tint, unit * 2, point(it, 16)) }
                NightPlayerIcon.Settings -> {
                    drawCircle(tint, unit * 8, style = stroke)
                    drawCircle(tint, unit * 2.5f)
                    repeat(8) { index ->
                        val angle = index * PI.toFloat() / 4f
                        val direction = Offset(cos(angle), sin(angle))
                        drawLine(tint, center + direction * unit * 9f, center + direction * unit * 12f,
                            stroke.width, StrokeCap.Round)
                    }
                }
                NightPlayerIcon.Play -> {
                    val triangle = Path().apply {
                        moveTo(unit * 9, unit * 5)
                        lineTo(unit * 27, unit * 16)
                        lineTo(unit * 9, unit * 27)
                        close()
                    }
                    drawPath(triangle, tint)
                }
                NightPlayerIcon.Pause -> {
                    val bar = Size(unit * 5, unit * 20)
                    drawRect(tint, point(8, 6), bar)
                    drawRect(tint, point(19, 6), bar)
                }
                NightPlayerIcon.Rewind, NightPlayerIcon.Forward -> {
                    scale(scaleX = if (icon == NightPlayerIcon.Rewind) 1f else -1f, scaleY = 1f) {
                        drawArc(
                            tint, 215f, 300f, false, topLeft = point(2.5, 2.5),
                            size = Size(unit * 27, unit * 27), style = stroke,
                        )
                        val tip = point(5, 8)
                        drawLine(tint, tip, point(5, 2), stroke.width, StrokeCap.Round)
                        drawLine(tint, tip, point(11, 8), stroke.width, StrokeCap.Round)
                    }
                }
            }
        }
        if (icon == NightPlayerIcon.Rewind || icon == NightPlayerIcon.Forward) BasicText(
            "10",
            Modifier.padding(top = 2.dp),
            style = TextStyle(tint, fontSize = 14.sp, fontWeight = FontWeight.Bold),
        )
    }
}

@Composable
private fun NightSeekBar(
    positionMs: Long,
    bufferedMs: Long,
    durationMs: Long,
    enabled: Boolean,
    onPreview: (Long?) -> Unit,
    onSeek: (Long) -> Unit,
) {
    fun fraction(time: Long) =
        if (durationMs > 0L) (time.toDouble() / durationMs).toFloat().coerceIn(0f, 1f) else 0f
    val played = fraction(positionMs)
    val buffered = fraction(bufferedMs)
    val label = stringResource(R.string.seek)
    val preview by rememberUpdatedState(onPreview)
    val seek by rememberUpdatedState(onSeek)
    val gesture = if (enabled) {
        Modifier.pointerInput(durationMs) {
            fun target(x: Float): Long {
                val inset = 7.dp.toPx().coerceAtMost(size.width / 2f)
                val width = (size.width - inset * 2f).coerceAtLeast(1f)
                return playerTimelineTarget((x - inset) / width, durationMs)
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
    } else Modifier
    Canvas(
        Modifier.fillMaxWidth().height(44.dp).then(gesture)
            .semantics {
                contentDescription = label
                if (durationMs > 0L) progressBarRangeInfo = ProgressBarRangeInfo(played, 0f..1f)
                if (enabled) {
                    setProgress { requested ->
                        onSeek(playerTimelineTarget(requested, durationMs))
                        true
                    }
                }
            },
    ) {
        val inset = 7.dp.toPx().coerceAtMost(size.width / 2f)
        val start = Offset(inset, center.y)
        val end = Offset(size.width - inset, center.y)
        val trackWidth = end.x - start.x
        val thumb = Offset(start.x + trackWidth * played, center.y)
        val stroke = 5.dp.toPx()
        drawLine(Cream.copy(alpha = 0.26f), start, end, stroke, StrokeCap.Round)
        if (buffered > played) {
            drawLine(Cream.copy(alpha = 0.50f), start, Offset(start.x + trackWidth * buffered, center.y),
                stroke, StrokeCap.Round)
        }
        if (played > 0f) drawLine(Clay, start, thumb, stroke, StrokeCap.Round)
        if (durationMs > 0L) drawCircle(Clay, radius = inset, center = thumb)
    }
}

internal fun playerTimelineTarget(fraction: Float, durationMs: Long): Long =
    (fraction.coerceIn(0f, 1f).toDouble() * durationMs.coerceAtLeast(0L)).toLong()

internal fun nightFormatPosition(positionMs: Long): String {
    val seconds = positionMs.coerceAtLeast(0L) / 1_000L
    val hours = seconds / 3_600L
    val minutes = (seconds / 60L % 60L).toString().padStart(2, '0')
    val remainder = (seconds % 60L).toString().padStart(2, '0')
    return if (hours > 0L) "$hours:$minutes:$remainder" else "$minutes:$remainder"
}
