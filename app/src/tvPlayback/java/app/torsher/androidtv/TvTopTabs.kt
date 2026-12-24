package app.torsher.androidtv

import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp

internal enum class TvLayer(val label: Int) {
    HOME(R.string.touch_home), PICKER(R.string.pick_heading),
    SHOWCASE(R.string.stock_showcase), HUB(R.string.nav_settings),
}

@Composable
internal fun TvTopTabs(active: TvLayer, select: (TvLayer) -> Unit) {
    val home = remember { FocusRequester() }
    // The picker restores the selected card itself.
    LaunchedEffect(active) { if (active == TvLayer.HOME) home.requestFocus() }
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 40.dp, vertical = 12.dp)
            .selectableGroup().focusRestorer().focusGroup(),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        for (page in TvLayer.entries) {
            var focused by remember { mutableStateOf(false) }
            val chosen = active == page
            val modifier = if (page == TvLayer.HOME) Modifier.focusRequester(home) else Modifier
            Box(
                modifier.weight(1f).onFocusChanged { focused = it.isFocused }
                    .clip(RoundedCornerShape(26.dp))
                    .background(when {
                        focused -> Palette.accentFill
                        chosen -> Palette.surface
                        else -> Palette.bg
                    })
                    .selectable(selected = chosen, role = Role.Tab) { select(page) }
                    .heightIn(min = 48.dp).padding(horizontal = 8.dp),
                contentAlignment = Alignment.Center,
            ) {
                Label(stringResource(page.label), 18, bold = true, lines = 1, color = when {
                    focused -> Palette.accentInk
                    chosen -> Palette.accent
                    else -> Palette.text
                })
            }
        }
    }
}
