package app.torsher.androidtv

import android.content.Context
import android.content.pm.PackageManager
import android.icu.text.MeasureFormat
import android.icu.util.Measure
import android.icu.util.MeasureUnit
import android.os.Build
import android.widget.FrameLayout
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.core.view.isVisible

/** Only the explicit mobile menu covers the WebView. Torsher owns the timeline and room commands. */
class PlayerMenuView @JvmOverloads constructor(
    context: Context,
    private val choose: (TouchAction) -> Unit = {},
) : FrameLayout(context) {
    val isOpen get() = isVisible

    init {
        visibility = GONE
    }

    fun show() {
        if (isOpen) return
        val pip = Build.VERSION.SDK_INT >= 26 &&
            context.packageManager.hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE)
        addView(ComposeView(context).apply {
            setContent { PlaybackMenu(pip, ::dismiss) { action ->
                if (isOpen) {
                    dismiss()
                    choose(action)
                }
            } }
        })
        visibility = VISIBLE
    }

    fun dismiss() {
        visibility = GONE
        removeAllViews()
    }
}

@Composable
private fun PlaybackMenu(pip: Boolean, dismiss: () -> Unit, select: (TouchAction) -> Unit) {
    val title = stringResource(R.string.touch_menu)
    Box(
        Modifier.fillMaxSize().background(Color.Black.copy(alpha = .6f)).safeDrawingPadding(),
        contentAlignment = Alignment.BottomCenter,
    ) {
        Spacer(Modifier.matchParentSize().pointerInput(Unit) { detectTapGestures { dismiss() } })
        Column(
            Modifier.widthIn(max = 480.dp).fillMaxWidth()
                .clip(RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp))
                .background(Palette.panel)
                .semantics { paneTitle = title }
                .verticalScroll(rememberScrollState())
                .padding(ScreenInset),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                Modifier.padding(bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Image(
                    painterResource(R.drawable.nav_more), contentDescription = null,
                    colorFilter = ColorFilter.tint(Palette.accent),
                )
                Label(title, 18, Modifier.semantics { heading() }, bold = true)
            }
            TransportRow(select)
            if (pip) ShellButton(
                stringResource(R.string.touch_pip), primary = false, topGap = false,
                onClick = { select(TouchAction.Pip) },
            )
            ShellButton(
                stringResource(R.string.touch_leave), primary = false, topGap = false,
                onClick = { select(TouchAction.Back) },
            )
            ShellButton(stringResource(android.R.string.cancel), primary = false, topGap = false, onClick = dismiss)
        }
    }
}

@Composable
private fun TransportRow(select: (TouchAction) -> Unit) {
    val locale = LocalConfiguration.current.locales[0]
    val interval = remember(locale) {
        MeasureFormat.getInstance(locale, MeasureFormat.FormatWidth.NARROW).format(Measure(10, MeasureUnit.SECOND))
    }
    Row(
        Modifier.fillMaxWidth().height(IntrinsicSize.Min),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        for (action in listOf(TouchAction.Rewind, TouchAction.Toggle, TouchAction.Forward)) {
            val label = stringResource(action.label)
            val toggle = action == TouchAction.Toggle
            val button = Modifier.weight(if (toggle) 1.5f else 1f).fillMaxHeight()
            ShellButton(
                label = if (toggle) label else (if (action == TouchAction.Rewind) "−" else "+") + interval,
                primary = toggle,
                modifier = if (toggle) button else button.semantics { contentDescription = "$label $interval" },
                topGap = false,
                onClick = { select(action) },
            )
        }
    }
}
