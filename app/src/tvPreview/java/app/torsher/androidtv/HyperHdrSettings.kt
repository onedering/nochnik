package app.torsher.androidtv

import android.graphics.Color
import android.view.ViewGroup.LayoutParams
import android.view.Window
import androidx.activity.ComponentActivity
import androidx.activity.ComponentDialog
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.byValue
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.error
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.graphics.drawable.toDrawable
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner

internal fun ComponentActivity.showHyperHdrSettings() {
    val initial = HyperHdrSettings.load(this)
    val dialog = ComponentDialog(this)
    dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
    dialog.window?.setBackgroundDrawable(Color.TRANSPARENT.toDrawable())
    val owner = object : DefaultLifecycleObserver {
        override fun onDestroy(owner: LifecycleOwner) = dialog.dismiss()
    }
    lifecycle.addObserver(owner)
    dialog.setOnDismissListener { lifecycle.removeObserver(owner) }
    dialog.setContentView(ComposeView(dialog.context).apply {
        setContent {
            HyperHdrForm(initial, cancel = dialog::dismiss) { settings ->
                settings.save(this@showHyperHdrSettings)
                dialog.dismiss()
            }
        }
    })
    dialog.show()
    dialog.window?.setLayout(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT)
}

private val ipv4Input = InputTransformation.byValue { current, proposed ->
    when {
        proposed.length > 15 || proposed.any { it !in '0'..'9' && it != '.' && it != ',' } -> current
        ',' in proposed -> proposed.toString().replace(',', '.')
        else -> proposed
    }
}

@Composable
private fun HyperHdrForm(initial: HyperHdrSettings, cancel: () -> Unit, save: (HyperHdrSettings) -> Unit) {
    val input = remember { TextFieldState(initial.host) }
    val host = input.text.toString()
    val valid = remember(host) { isHyperHdrHost(host) }
    var enabled by remember { mutableStateOf(initial.enabled) }
    var status by remember(host) { mutableStateOf<Int?>(null) }
    var fieldFocused by remember { mutableStateOf(false) }
    val first = remember { FocusRequester() }
    val checking = status == R.string.tv_hyperhdr_checking
    val showInvalid = status == R.string.tv_hyperhdr_invalid
    val message = status?.let { stringResource(it) }
    LaunchedEffect(first) { first.requestFocus() }
    if (checking) {
        LaunchedEffect(host) {
            status = if (checkHyperHdr(host)) R.string.tv_hyperhdr_connected else R.string.tv_hyperhdr_unreachable
        }
    }

    Box(
        Modifier.fillMaxWidth().safeDrawingPadding().padding(12.dp),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            Modifier.widthIn(max = 560.dp).fillMaxWidth()
                .background(Palette.panel, RoundedCornerShape(24.dp))
                .verticalScroll(rememberScrollState()).padding(ScreenInset),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Label(stringResource(R.string.tv_hyperhdr), 23, Modifier.semantics { heading() }, bold = true)
            Label(stringResource(R.string.tv_hyperhdr_notice), 15, color = Palette.muted, lines = Int.MAX_VALUE)
            HyperHdrToggle(enabled, Modifier.focusRequester(first)) { enabled = it }
            val label = stringResource(R.string.tv_hyperhdr_host)
            Label(label, 15, bold = true)
            val shape = RoundedCornerShape(CardRadius)
            BasicTextField(
                state = input,
                lineLimits = TextFieldLineLimits.SingleLine,
                inputTransformation = ipv4Input,
                modifier = Modifier.fillMaxWidth().onFocusChanged { fieldFocused = it.isFocused }
                    .background(Palette.surface, shape)
                    .border(
                        if (fieldFocused) 2.dp else 1.dp,
                        when {
                            fieldFocused -> Palette.focus
                            showInvalid -> Palette.bad
                            else -> Palette.muted
                        },
                        shape,
                    )
                    .heightIn(min = 52.dp)
                    .padding(horizontal = 16.dp, vertical = 14.dp)
                    .semantics {
                        contentDescription = label
                        if (showInvalid && message != null) error(message)
                    },
                textStyle = TextStyle(fontFamily = Onest, fontSize = 17.sp, color = Palette.text),
                cursorBrush = SolidColor(Palette.accent),
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Ascii,
                    autoCorrectEnabled = false,
                    imeAction = ImeAction.Done,
                ),
            )
            if (message != null) {
                Label(
                    message, 15,
                    Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                    color = if (showInvalid || status == R.string.tv_hyperhdr_unreachable) Palette.bad else Palette.text,
                    lines = Int.MAX_VALUE,
                )
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TvAction(stringResource(R.string.tv_hyperhdr_test), Modifier.weight(1f)) {
                    if (!checking) {
                        status = if (valid) R.string.tv_hyperhdr_checking else R.string.tv_hyperhdr_invalid
                    }
                }
                TvAction(stringResource(R.string.tv_hyperhdr_save), Modifier.weight(1f)) {
                    if (enabled && !valid) status = R.string.tv_hyperhdr_invalid
                    else save(HyperHdrSettings(enabled, if (valid) host else ""))
                }
                TvAction(stringResource(R.string.tv_hyperhdr_cancel), Modifier.weight(1f), cancel)
            }
        }
    }
}

@Composable
private fun HyperHdrToggle(enabled: Boolean, modifier: Modifier, onChange: (Boolean) -> Unit) {
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(28.dp)
    val color = if (focused) Palette.accentInk else Palette.text
    Row(
        modifier.fillMaxWidth().onFocusChanged { focused = it.isFocused }.clip(shape)
            .background(if (focused) Palette.accentFill else Palette.surface)
            .border(if (focused) 3.dp else 1.dp, if (focused) Palette.focus else Palette.muted, shape)
            .toggleable(value = enabled, role = Role.Switch, onValueChange = onChange)
            .heightIn(min = 52.dp).padding(horizontal = 24.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Label(stringResource(R.string.tv_hyperhdr_enable), 18, Modifier.weight(1f),
            color = color, bold = true, lines = Int.MAX_VALUE)
        Label(stringResource(if (enabled) R.string.tv_hyperhdr_on else R.string.tv_hyperhdr_off), 16, color = color)
    }
}
