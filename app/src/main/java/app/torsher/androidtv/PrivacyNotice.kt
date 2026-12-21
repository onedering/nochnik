package app.torsher.androidtv

import android.graphics.Color
import android.view.KeyEvent
import android.view.ViewGroup.LayoutParams
import android.view.Window
import androidx.activity.ComponentActivity
import androidx.activity.ComponentDialog
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.core.graphics.drawable.toDrawable
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import kotlinx.coroutines.launch

internal fun ComponentActivity.showPrivacyNotice() {
    val dialog = ComponentDialog(this)
    dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
    dialog.window?.setBackgroundDrawable(Color.TRANSPARENT.toDrawable())
    val owner = object : DefaultLifecycleObserver {
        override fun onDestroy(owner: LifecycleOwner) = dialog.dismiss()
    }
    lifecycle.addObserver(owner)
    dialog.setOnDismissListener { lifecycle.removeObserver(owner) }
    dialog.setContentView(ComposeView(dialog.context).apply {
        setContent { PrivacyNotice(dialog::dismiss) }
    })
    dialog.show()
    dialog.window?.setLayout(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT)
}

@Composable
internal fun PrivacyNotice(close: () -> Unit) {
    val context = LocalContext.current
    val asset = stringResource(R.string.privacy_notice_asset)
    val paragraphs = remember(context, asset) {
        context.assets.open(asset).bufferedReader().useLines { lines ->
            lines.filter(String::isNotBlank).map {
                it.replace("**", "").replace("`", "").replaceFirst(Regex("^- "), "• ")
                    .replace(Regex("""\[([^]]+)]\(([^)]+)\)"""), "$1 ($2)")
            }.toList()
        }
    }
    val scroll = rememberScrollState()
    val scope = rememberCoroutineScope()
    val focus = remember { FocusRequester() }
    Box(Modifier.fillMaxSize().safeDrawingPadding().padding(12.dp), contentAlignment = Alignment.Center) {
        Column(Modifier.widthIn(max = 640.dp).fillMaxWidth().heightIn(max = 800.dp)
            .background(Palette.panel, RoundedCornerShape(24.dp)).padding(ScreenInset),
            verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Column(Modifier.weight(1f).verticalScroll(scroll), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                paragraphs.forEach { line ->
                    val heading = line.startsWith('#')
                    Label(line.trimStart('#', ' '), when {
                        line.startsWith("# ") -> 23
                        heading -> 19
                        else -> 16
                    }, if (heading) Modifier.semantics { heading() } else Modifier,
                        bold = heading, lines = Int.MAX_VALUE)
                }
            }
            TvAction(stringResource(R.string.extras_close), Modifier.fillMaxWidth().focusRequester(focus).onPreviewKeyEvent {
                val direction = when (it.nativeKeyEvent.keyCode) {
                    KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_PAGE_DOWN -> 1
                    KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_PAGE_UP -> -1
                    else -> return@onPreviewKeyEvent false
                }
                if (it.nativeKeyEvent.action == KeyEvent.ACTION_DOWN) {
                    scope.launch { scroll.animateScrollBy(direction * scroll.viewportSize * 0.7f) }
                }
                true
            }, close)
        }
    }
    LaunchedEffect(focus) { focus.requestFocus() }
}
