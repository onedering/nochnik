package app.torsher.androidtv

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp

/** Only this card owns horizontal gestures. The surrounding list keeps vertical drags. */
@Composable
internal fun PickCarousel(
    pick: DiscoveryPick,
    enabled: Boolean,
    canGoBack: Boolean,
    returning: Boolean,
    next: () -> Unit,
    previous: () -> Unit,
    content: @Composable (DiscoveryPick) -> Unit,
) {
    val density = LocalDensity.current
    val maxDrag = with(density) { 96.dp.toPx() }
    val fling = with(density) { 800.dp.toPx() }
    var width by remember { mutableIntStateOf(0) }
    var drag by remember { mutableFloatStateOf(0f) }
    val dragState = rememberDraggableState { delta ->
        drag = (drag + delta).coerceIn(if (canGoBack) -maxDrag else 0f, maxDrag)
    }
    val offset by animateFloatAsState(drag * .5f,
        if (drag == 0f) tween(EnterMillis) else snap(), label = "Pick drag")
    val direction = if (returning) -1 else 1
    AnimatedContent(
        targetState = pick,
        contentKey = { it.card.getString("id") },
        label = "Pick",
        modifier = Modifier.fillMaxSize().testTag("discovery-pick")
            .onSizeChanged { width = it.width }
            .semantics {
                if (enabled) customActions = buildList {
                    add(CustomAccessibilityAction("Подобрать ещё") { next(); true })
                    if (canGoBack) add(CustomAccessibilityAction("Предыдущий вариант") { previous(); true })
                }
            }
            .draggable(dragState, Orientation.Horizontal, enabled = enabled,
                onDragStarted = { drag = 0f },
                onDragStopped = { velocity ->
                    val distance = minOf(width * .18f, maxDrag * .8f)
                    val delta = drag
                    drag = 0f
                    if (enabled && distance > 0) when {
                        delta >= distance || (delta > 0 && velocity >= fling) -> next()
                        canGoBack && (delta <= -distance || (delta < 0 && velocity <= -fling)) -> previous()
                    }
                })
            .graphicsLayer { translationX = offset },
        transitionSpec = {
            slideInHorizontally(tween(EnterMillis)) { -direction * it } togetherWith
                slideOutHorizontally(tween(EnterMillis)) { direction * it }
        },
    ) { content(it) }
}
