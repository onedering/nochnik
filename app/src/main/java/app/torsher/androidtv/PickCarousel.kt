package app.torsher.androidtv

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp

/** Only this card owns horizontal gestures. The surrounding list keeps vertical drags. */
@Composable
fun <T: Any> PickCarousel(
    pick: T?,
    enabled: Boolean,
    canGoBack: Boolean,
    returning: Boolean,
    next: () -> Unit,
    previous: () -> Unit,
    identity: (T) -> String,
    content: @Composable (T) -> Unit,
) {
    val density = LocalDensity.current
    val maxDrag = with(density) { 96.dp.toPx() }
    val fling = with(density) { 800.dp.toPx() }
    var width by remember { mutableIntStateOf(0) }
    var drag by remember { mutableFloatStateOf(0f) }
    val dragState = rememberDraggableState { delta ->
        drag = (drag + delta).coerceIn(-maxDrag, if (canGoBack) maxDrag else 0f)
    }
    val offset by animateFloatAsState(drag * .5f,
        if (drag == 0f) tween(EnterMillis) else snap(), label = "Pick drag")
    val direction = if (returning) 1 else -1
    val nextLabel = stringResource(R.string.pick_another)
    val previousLabel = stringResource(R.string.pick_previous)
    AnimatedContent(
        targetState = pick,
        contentKey = { it?.let(identity) },
        label = "Pick",
        modifier = Modifier.fillMaxSize().testTag("discovery-pick")
            .onSizeChanged { width = it.width }
            .semantics {
                if (enabled) customActions = buildList {
                    add(CustomAccessibilityAction(nextLabel) { next(); true })
                    if (canGoBack) add(CustomAccessibilityAction(previousLabel) { previous(); true })
                }
            }
            .draggable(dragState, Orientation.Horizontal, enabled = enabled,
                onDragStarted = { drag = 0f },
                onDragStopped = { velocity ->
                    val distance = minOf(width * .18f, maxDrag * .8f)
                    val delta = drag
                    drag = 0f
                    if (enabled && distance > 0) when {
                        delta <= -distance || (delta < 0 && velocity <= -fling) -> next()
                        canGoBack && (delta >= distance || (delta > 0 && velocity >= fling)) -> previous()
                    }
                })
            .graphicsLayer { translationX = offset },
        transitionSpec = {
            if (initialState == null) {
                fadeIn(tween(EnterMillis)) togetherWith fadeOut(snap(delayMillis = EnterMillis))
            } else {
                slideInHorizontally(tween(EnterMillis)) { -direction * it } togetherWith
                    slideOutHorizontally(tween(EnterMillis)) { direction * it }
            }
        },
    ) { if (it == null) PickPlaceholder() else content(it) }
}

@Composable
private fun PickPlaceholder() {
    val tint = Palette.glass
    Column(
        Modifier.fillMaxSize().testTag("pick-loading")
            .semantics { progressBarRangeInfo = ProgressBarRangeInfo.Indeterminate }
            .background(Brush.verticalGradient(listOf(Palette.surface, Palette.panel)))
            .padding(ScreenInset),
        verticalArrangement = Arrangement.spacedBy(10.dp, androidx.compose.ui.Alignment.Bottom),
    ) {
        Spacer(Modifier.fillMaxWidth(.65f).height(22.dp).background(tint, RoundedCornerShape(6.dp)))
        Spacer(Modifier.fillMaxWidth(.42f).height(13.dp).background(tint, RoundedCornerShape(4.dp)))
        Spacer(Modifier.fillMaxWidth().height(13.dp).background(tint, RoundedCornerShape(4.dp)))
        Spacer(Modifier.fillMaxWidth(.82f).height(13.dp).background(tint, RoundedCornerShape(4.dp)))
    }
}
