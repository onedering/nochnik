package app.torsher.androidtv

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.pm.PackageManager
import android.icu.text.MeasureFormat
import android.icu.util.Measure
import android.icu.util.MeasureUnit
import android.os.Build
import android.widget.FrameLayout
import android.widget.Toast
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.core.view.isVisible
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.delay

/** Only the explicit mobile menu covers the WebView. Torsher owns the timeline and room commands. */
class PlayerMenuView @JvmOverloads constructor(
    context: Context,
    private val choose: (TouchAction) -> Unit = {},
) : FrameLayout(context) {
    val isOpen get() = isVisible

    init {
        visibility = GONE
    }

    private var details by mutableStateOf(false)

    fun back() {
        if (details) details = false else dismiss()
    }

    internal fun show(
        stats: (() -> PlaybackStats?)? = null,
        scale: VideoScale = VideoScale.Fit,
        setScale: (VideoScale) -> Unit = {},
    ) {
        if (isOpen) return
        details = false
        val pip = Build.VERSION.SDK_INT >= 26 &&
            context.packageManager.hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE)
        addView(ComposeView(context).apply {
            setContent {
                PlaybackMenu(pip, ::dismiss, stats, details, { details = !details }, scale, { value ->
                    setScale(value)
                    dismiss()
                }) { action ->
                    if (isOpen) {
                        dismiss()
                        choose(action)
                    }
                }
            }
        })
        visibility = VISIBLE
    }

    fun dismiss() {
        visibility = GONE
        removeAllViews()
    }
}

@Composable
private fun PlaybackMenu(
    pip: Boolean, dismiss: () -> Unit, stats: (() -> PlaybackStats?)?,
    details: Boolean, toggleDetails: () -> Unit,
    scale: VideoScale, setScale: (VideoScale) -> Unit, select: (TouchAction) -> Unit,
) {
    val title = stringResource(if (details) R.string.player_stats else R.string.touch_menu)
    val scroll = key(details) { rememberScrollState() }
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
                .verticalScroll(scroll)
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
                Label(title, 18, Modifier.weight(1f).semantics { heading() }, bold = true)
                if (stats != null) Label(
                    stringResource(if (details) R.string.player_controls else R.string.player_stats),
                    14, Modifier.clip(RoundedCornerShape(14.dp)).clickable(role = Role.Button, onClick = toggleDetails)
                        .padding(horizontal = 8.dp, vertical = 16.dp),
                    color = Palette.accent, bold = true,
                )
            }
            if (details && stats != null) {
                VideoStatistics(stats)
                return@Column
            }
            TransportRow(select)
            ScaleRow(scale, setScale)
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
private fun ScaleRow(scale: VideoScale, apply: (VideoScale) -> Unit) {
    Row(
        Modifier.fillMaxWidth().height(IntrinsicSize.Min).clip(RoundedCornerShape(14.dp))
            .background(Palette.glass).selectableGroup().padding(3.dp),
    ) {
        for (mode in VideoScale.entries) {
            val selected = mode == scale
            Box(
                Modifier.weight(1f).fillMaxHeight().heightIn(min = 48.dp)
                    .clip(RoundedCornerShape(11.dp))
                    .background(if (selected) Palette.accent.copy(alpha = .14f) else Color.Transparent)
                    .selectable(selected, role = Role.RadioButton) { apply(mode) }
                    .padding(horizontal = 3.dp, vertical = 10.dp),
                contentAlignment = Alignment.Center,
            ) {
                Label(stringResource(mode.label), 13, color = if (selected) Palette.accent else Palette.text,
                    bold = selected)
            }
        }
    }
}

@Composable
private fun VideoStatistics(read: () -> PlaybackStats?) {
    val owner = LocalLifecycleOwner.current
    val current by produceState<PlaybackStats?>(null, owner, read) {
        owner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                value = read()
                delay(1_000)
            }
        }
    }
    val stats = current ?: return
    val resolution = if (stats.width > 0 && stats.height > 0) " · ${stats.width} × ${stats.height}" else ""
    val stream = (if (stats.hls) "HLS" else stringResource(R.string.player_direct)) + resolution
    // Both the display and the clipboard are limited to these values. The session, URL,
    // media title and current playback position are not part of the text.
    val rows = listOf(
        stringResource(R.string.player_buffer) to stringResource(R.string.player_seconds, stats.bufferMs / 1000.0),
        stringResource(R.string.player_first_frame) to stats.firstFrameMs?.let { stringResource(R.string.player_ms, it) },
        stringResource(R.string.player_stalls) to "${stats.stalls} · " + stringResource(R.string.player_seconds, stats.stallMs / 1000.0),
        stringResource(R.string.player_rendered) to stats.video?.renderedFrames?.toString(),
        stringResource(R.string.player_dropped) to stats.video?.droppedFrames?.toString(),
    )
    Label(stream, 16, bold = true)
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Palette.glass).padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        rows.forEach { (name, value) ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Label(name, 14, Modifier.weight(1f), color = Palette.muted, lines = 3)
                Label(value ?: "—", 14, bold = true)
            }
        }
    }
    val context = LocalContext.current
    val clipboardLabel = stringResource(R.string.player_stats)
    ShellButton(stringResource(R.string.player_copy), primary = true, onClick = {
        val text = rows.joinToString("\n", prefix = "Torsher Touch ${BuildConfig.VERSION_NAME} · $stream\n") {
            (name, value) -> "$name — ${value ?: "…"}"
        }
        val clipboard = context.getSystemService(ClipboardManager::class.java) ?: return@ShellButton
        clipboard.setPrimaryClip(ClipData.newPlainText(clipboardLabel, text))
        if (Build.VERSION.SDK_INT < 33) Toast.makeText(context, R.string.player_copied, Toast.LENGTH_SHORT).show()
    })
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
