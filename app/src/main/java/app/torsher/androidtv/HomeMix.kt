package app.torsher.androidtv

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.*
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import kotlin.random.Random

/** Only explicit refresh actions advance a section. Back and pager gestures preserve its mix. */
internal class HomeMix(private val api: NativeCatalog) {
    val seed = Random.nextLong()
    private val rounds = mutableStateMapOf<String, Int>()
    fun round(section: String) = rounds[section] ?: 0

    fun shuffle(section: String) {
        api.invalidateHome(section)
        rounds[section] = round(section) + 1
    }
}

/** Only consume downward drag left over after the list or grid reaches its top. */
@Composable
internal fun PullToShuffle(onRefresh: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    val threshold = with(LocalDensity.current) { 84.dp.toPx() }
    val refresh by rememberUpdatedState(onRefresh)
    var pull by remember(threshold) { mutableFloatStateOf(0f) }
    val scroll = remember(threshold) {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (source != NestedScrollSource.UserInput || available.y >= 0f || pull == 0f) return Offset.Zero
                val delta = maxOf(-pull, available.y)
                pull += delta
                return Offset(0f, delta)
            }

            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                if (source != NestedScrollSource.UserInput || available.y <= 0f) return Offset.Zero
                pull = minOf(threshold * 1.4f, pull + available.y)
                return Offset(0f, available.y)
            }

            override suspend fun onPreFling(available: Velocity): Velocity {
                if (pull == 0f) return Velocity.Zero
                val ready = pull >= threshold
                pull = 0f
                if (ready) refresh()
                return Velocity(0f, available.y)
            }
        }
    }
    val progress by animateFloatAsState((pull / threshold).coerceIn(0f, 1f),
        tween(if (pull == 0f) EnterMillis else 50), label = "Refresh")
    Box(Modifier.fillMaxSize().nestedScroll(scroll)) {
        Column(Modifier.fillMaxSize(), content = content)
        if (progress > 0f) {
            Label(stringResource(if (pull >= threshold) R.string.catalog_release_to_refresh else R.string.catalog_pull_down), 14,
                color = Gold, bold = true, modifier = Modifier.align(Alignment.TopCenter).graphicsLayer {
                    alpha = progress
                    translationY = threshold * (.55f * progress - .4f)
                }.background(Palette.panel, CircleShape).padding(horizontal = 16.dp, vertical = 10.dp))
        }
    }
}
