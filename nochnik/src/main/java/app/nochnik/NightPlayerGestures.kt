package app.nochnik

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.media.AudioManager
import android.os.Build
import android.provider.Settings
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt

internal const val NightSideTapTimeoutMs = 280L

internal enum class NightSide { Left, Center, Right }

internal fun nightTapSide(fraction: Float): NightSide = when {
    fraction < 0.4f -> NightSide.Left
    fraction > 0.6f -> NightSide.Right
    else -> NightSide.Center
}

internal fun isNightAdjustment(dx: Float, dy: Float, slop: Float): Boolean =
    abs(dy) >= slop && abs(dy) >= abs(dx) * 1.5f

@Composable
internal fun NightVideoGestures(
    visible: Boolean,
    canSkip: Boolean,
    toggleControls: () -> Unit,
    skip: (Long) -> Unit,
    startAdjustment: (NightSide) -> ((Float) -> Unit)?,
    onAdjusting: (Boolean) -> Unit,
) {
    val currentVisible by rememberUpdatedState(visible)
    val toggle by rememberUpdatedState(toggleControls)
    val seek by rememberUpdatedState(skip)
    val canSeek by rememberUpdatedState(canSkip)
    val start by rememberUpdatedState(startAdjustment)
    val adjusting by rememberUpdatedState(onAdjusting)
    val label = stringResource(if (visible) R.string.hide else R.string.show)
    Box(
        Modifier.fillMaxSize()
            .semantics {
                contentDescription = label
                onClick { toggle(); true }
            }
            .pointerInput(Unit) {
                val edge = 24.dp.toPx()
                val doubleTapDistance = 96.dp.toPx()
                val touchSlop = viewConfiguration.touchSlop
                val swipeSlop = touchSlop * 2f
                coroutineScope {
                    var pending: Job? = null
                    var previous: Offset? = null
                    awaitEachGesture {
                        val down = awaitFirstDown()
                        val origin = down.position
                        val side = nightTapSide(origin.x / size.width.coerceAtLeast(1))
                        val canAdjust = origin.x >= edge && size.width - origin.x >= edge &&
                            origin.y >= edge && size.height - origin.y >= edge
                        var adjustment: ((Float) -> Unit)? = null
                        var moved = false
                        var mayAdjust = canAdjust
                        down.consume()
                        try {
                            while (true) {
                                val event = awaitPointerEvent()
                                val change = event.changes.firstOrNull { it.id == down.id } ?: break
                                if (change.isConsumed || event.changes.any { it.id != down.id && it.pressed }) {
                                    pending?.cancel()
                                    previous = null
                                    break
                                }
                                val offset = change.position - origin
                                if (!change.pressed) {
                                    change.consume()
                                    if (moved || offset.getDistance() > touchSlop) break
                                    val secondTap = canSeek && side != NightSide.Center &&
                                        previous?.let { (origin - it).getDistance() < doubleTapDistance &&
                                            nightTapSide(it.x / size.width.coerceAtLeast(1)) == side } == true
                                    pending?.cancel()
                                    previous = null
                                    when {
                                        secondTap -> seek(if (side == NightSide.Left) -NightSkipMs else NightSkipMs)
                                        side == NightSide.Center || !canSeek -> toggle()
                                        else -> {
                                            previous = origin
                                            val wasVisible = currentVisible
                                            pending = launch {
                                                delay(NightSideTapTimeoutMs)
                                                previous = null
                                                if (currentVisible == wasVisible) toggle()
                                            }
                                        }
                                    }
                                    break
                                }
                                if (offset.getDistance() > touchSlop) moved = true
                                if (mayAdjust && maxOf(abs(offset.x), abs(offset.y)) >= swipeSlop) {
                                    mayAdjust = false
                                    if (isNightAdjustment(offset.x, offset.y, swipeSlop)) {
                                        val half = if (origin.x < size.width / 2f) NightSide.Left else NightSide.Right
                                        adjustment = start(half)
                                        if (adjustment != null) {
                                            pending?.cancel()
                                            previous = null
                                            adjusting(true)
                                        }
                                    }
                                }
                                adjustment?.invoke(-offset.y / (size.height.coerceAtLeast(1) * 0.75f))
                                change.consume()
                            }
                        } finally {
                            if (adjustment != null) adjusting(false)
                        }
                    }
                }
            },
    )
}

internal fun Context.playerActivity(): Activity? {
    var context = this
    while (context is ContextWrapper) {
        if (context is Activity) return context
        context = context.baseContext
    }
    return null
}

@Composable
internal fun NightPlayerWindow(activity: Activity?, inPictureInPicture: Boolean) {
    DisposableEffect(activity, inPictureInPicture) {
        if (activity == null || inPictureInPicture) return@DisposableEffect onDispose {}
        val window = activity.window
        val decor = window.decorView
        val original = ViewCompat.getRootWindowInsets(decor)
        val status = WindowInsetsCompat.Type.statusBars()
        val navigation = WindowInsetsCompat.Type.navigationBars()
        val system = status or navigation
        val controller = WindowCompat.getInsetsController(window, decor)
        val behavior = controller.systemBarsBehavior
        controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        controller.hide(system)
        onDispose {
            controller.systemBarsBehavior = behavior
            if (original?.isVisible(status) != false) controller.show(status)
            if (original?.isVisible(navigation) != false) controller.show(navigation)
        }
    }
}

internal data class NightAdjustment(val side: NightSide, val percent: Int)

@Composable
internal fun NightAdjustmentIndicator(value: NightAdjustment, modifier: Modifier) {
    val label = stringResource(
        if (value.side == NightSide.Left) R.string.night_player_volume_percent else R.string.night_player_brightness_percent,
        value.percent,
    )
    BasicText(
        label,
        modifier.clip(CircleShape).background(NightControlSurface).padding(horizontal = 16.dp, vertical = 8.dp)
            .semantics { liveRegion = LiveRegionMode.Polite },
        style = TextStyle(Cream, fontSize = 16.sp),
    )
}

internal class NightPlayerAdjustments(private val activity: Activity) {
    private var originalBrightness: Float? = null

    fun start(side: NightSide, show: (NightAdjustment) -> Unit): ((Float) -> Unit)? =
        if (side == NightSide.Left) volume(show) else brightness(show)

    private fun volume(show: (NightAdjustment) -> Unit): ((Float) -> Unit)? {
        val audio = activity.getSystemService(AudioManager::class.java) ?: return null
        if (audio.isVolumeFixed) return null
        val stream = AudioManager.STREAM_MUSIC
        val min = if (Build.VERSION.SDK_INT >= 28) audio.getStreamMinVolume(stream) else 0
        val max = audio.getStreamMaxVolume(stream)
        if (max <= min) return null
        val initial = audio.getStreamVolume(stream)
        var last: Int? = null
        return { delta ->
            val selected = (initial + delta * (max - min)).roundToInt().coerceIn(min, max)
            if (selected != last) {
                last = selected
                try {
                    audio.setStreamVolume(stream, selected, 0)
                } catch (_: SecurityException) {
                    // A device policy can reject the change. Read back the system volume.
                }
                val level = (audio.getStreamVolume(stream) - min) * 100f / (max - min)
                show(NightAdjustment(NightSide.Left, level.roundToInt()))
            }
        }
    }

    private fun brightness(show: (NightAdjustment) -> Unit): (Float) -> Unit {
        val window = activity.window
        val current = window.attributes.screenBrightness
        if (originalBrightness == null) originalBrightness = current
        val initial = if (current >= 0f) current else {
            Settings.System.getInt(activity.contentResolver, Settings.System.SCREEN_BRIGHTNESS, 128) / 255f
        }
        var last: Int? = null
        return { delta ->
            val percent = ((initial + delta) * 100).roundToInt().coerceIn(2, 100)
            if (percent != last) {
                last = percent
                window.attributes = window.attributes.apply { screenBrightness = percent / 100f }
                show(NightAdjustment(NightSide.Right, percent))
            }
        }
    }

    fun restoreBrightness() {
        val value = originalBrightness ?: return
        val window = activity.window
        window.attributes = window.attributes.apply { screenBrightness = value }
        originalBrightness = null
    }
}
