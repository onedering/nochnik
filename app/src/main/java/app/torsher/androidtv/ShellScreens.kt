package app.torsher.androidtv

import androidx.core.graphics.drawable.toDrawable
import android.view.ViewGroup.LayoutParams
import android.view.Window
import androidx.activity.ComponentActivity
import androidx.activity.ComponentDialog
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.error
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import kotlinx.coroutines.launch

/** Экран оболочки до витрины */
sealed interface ShellScreen {
    data class Address(val input: String, val error: String? = null, val servers: List<String> = emptyList()) : ShellScreen
    data class Connecting(val base: String) : ShellScreen
    data class Outdated(val version: String) : ShellScreen
}

// Макет витрины рисуется на 1920 px, экран ТВ — 960 dp: 1 px макета = 0,5 dp
private fun u(px: Int) = (px / 2f).dp
private fun fontU(px: Int) = (px / 2f).sp

private fun textStyle(px: Int, color: Color, weight: FontWeight = FontWeight.Normal) =
    TextStyle(fontFamily = Onest, fontSize = fontU(px), color = color, fontWeight = weight)

@Composable
fun ShellApp(
    screen: ShellScreen,
    onConnect: (String) -> Unit,
    onChangeAddress: () -> Unit,
    onContinueOutdated: () -> Unit,
) {
    BoxWithConstraints(
        Modifier
            .fillMaxSize()
            .background(Palette.bg),
        contentAlignment = Alignment.Center,
    ) {
        val compact = maxHeight < 280.dp && screen is ShellScreen.Address
        Column(
            Modifier.widthIn(max = 544.dp).fillMaxWidth().verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp, vertical = if (compact) 6.dp else 24.dp)
        ) {
            if (!compact) {
                Brand()
                BasicText(
                    stringResource(R.string.shell_tagline),
                    Modifier.padding(top = u(16), bottom = u(64)),
                    style = textStyle(36, Palette.muted),
                )
            }
            when (screen) {
                is ShellScreen.Address -> AddressForm(screen, onConnect, compact = compact)
                is ShellScreen.Connecting -> Connecting(screen.base, onChangeAddress)
                is ShellScreen.Outdated -> Outdated(screen.version, onContinueOutdated)
            }
        }
    }
}

@Composable
private fun Brand() {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Image(
            painterResource(R.drawable.brand_mark),
            contentDescription = null,
            Modifier.size(u(64)),
        )
        Spacer(Modifier.width(u(16)))
        BasicText("Torsher Touch", style = textStyle(56, Palette.accent, FontWeight.SemiBold))
    }
}

/** Проверка нового сервера не прерывает текущий сеанс до успешного ответа. */
internal fun ComponentActivity.showAddServerDialog(
    errorText: (CheckResult, String) -> String,
    request: HealthRequest = httpHealthRequest,
    onConnected: (String) -> Unit,
) {
    val dialog = ComponentDialog(this)
    dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
    dialog.window?.setBackgroundDrawable(android.graphics.Color.TRANSPARENT.toDrawable())
    val owner = object : DefaultLifecycleObserver {
        override fun onDestroy(owner: LifecycleOwner) = dialog.dismiss()
    }
    lifecycle.addObserver(owner)
    dialog.setOnDismissListener { lifecycle.removeObserver(owner) }
    dialog.setContentView(ComposeView(dialog.context).apply {
        setContent {
            val scope = rememberCoroutineScope()
            var checking by remember { mutableStateOf(false) }
            var problem by remember { mutableStateOf<String?>(null) }
            BoxWithConstraints(
                Modifier.safeDrawingPadding().padding(horizontal = 16.dp, vertical = 8.dp),
                contentAlignment = Alignment.Center,
            ) {
                val compact = maxHeight < 280.dp
                Column(
                    Modifier.widthIn(max = 480.dp).fillMaxWidth()
                        .background(Palette.panel, RoundedCornerShape(24.dp))
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 22.dp, vertical = if (compact) 6.dp else 22.dp)
                ) {
                    if (!compact) BasicText(
                        stringResource(R.string.add_server),
                        Modifier.padding(bottom = 20.dp).semantics { heading() },
                        style = textStyle(46, Palette.text, FontWeight.SemiBold),
                    )
                    AddressForm(
                        screen = ShellScreen.Address("", problem),
                        checking = checking,
                        compact = compact,
                        cancel = dialog::dismiss,
                        onConnect = { base ->
                            if (!checking) {
                                checking = true
                                problem = null
                                scope.launch {
                                    val result = checkServer(base, request)
                                    if (!dialog.isShowing || isDestroyed || isFinishing) return@launch
                                    if (result == CheckResult.Ok) {
                                        dialog.dismiss()
                                        onConnected(base)
                                    } else {
                                        checking = false
                                        problem = errorText(result, base)
                                    }
                                }
                            }
                        },
                    )
                }
            }
        }
    })
    dialog.show()
    dialog.window?.setLayout(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT)
}

@Composable
private fun AddressForm(
    screen: ShellScreen.Address,
    onConnect: (String) -> Unit,
    checking: Boolean = false,
    cancel: (() -> Unit)? = null,
    compact: Boolean = false,
) {
    var value by rememberSaveable(screen.input, stateSaver = TextFieldValue.Saver) {
        mutableStateOf(TextFieldValue(screen.input, TextRange(screen.input.length)))
    }
    val fieldInteraction = remember { MutableInteractionSource() }
    val fieldFocused by fieldInteraction.collectIsFocusedAsState()
    val focus = LocalFocusManager.current
    val label = stringResource(R.string.shell_address_label)
    val invalid = stringResource(R.string.shell_errors_invalid)
    var problem by remember(screen.error, checking) { mutableStateOf(screen.error) }
    val submit = {
        val base = normalizeAddress(value.text)
        if (base == null) {
            problem = invalid
        } else if (!checking) {
            focus.clearFocus()
            onConnect(base)
        }
    }
    val borderColor = when {
        problem != null -> Palette.bad
        fieldFocused -> Palette.accent
        else -> Palette.glass
    }
    BasicText(
        label, Modifier.padding(bottom = if (compact) 4.dp else 8.dp),
        style = textStyle(30, Palette.text, FontWeight.SemiBold),
    )
    BasicTextField(
        value = value,
        onValueChange = {
            if (value.text != it.text) problem = null
            value = it
        },
        enabled = !checking,
        modifier = Modifier.fillMaxWidth()
            .semantics {
                contentDescription = label
                problem?.let { error(it) }
            }
            .background(Palette.surface, RoundedCornerShape(14.dp))
            .border(if (fieldFocused) 2.dp else 1.dp, borderColor, RoundedCornerShape(14.dp))
            .heightIn(min = 54.dp)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        textStyle = textStyle(34, Palette.text),
        singleLine = true,
        cursorBrush = SolidColor(Palette.accent),
        interactionSource = fieldInteraction,
        keyboardOptions = KeyboardOptions(
            capitalization = KeyboardCapitalization.None,
            autoCorrectEnabled = false,
            keyboardType = KeyboardType.Uri,
            imeAction = ImeAction.Go,
        ),
        keyboardActions = KeyboardActions(onGo = { submit() }),
        decorationBox = { inner ->
            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.CenterStart) {
                if (value.text.isEmpty()) {
                    BasicText("192.168.1.10:8080", style = textStyle(34, Palette.muted))
                }
                inner()
            }
        },
    )
    if (!compact || problem != null) {
        BasicText(
            problem ?: stringResource(R.string.shell_address_hint),
            Modifier.padding(top = if (compact) 4.dp else 8.dp)
                .semantics { liveRegion = LiveRegionMode.Polite },
            style = textStyle(28, if (problem == null) Palette.muted else Palette.bad),
        )
    }
    val connectLabel = stringResource(if (checking) R.string.check_address else R.string.shell_connect)
    val enabled = !checking && value.text.isNotBlank()
    Spacer(Modifier.heightIn(min = if (compact) 6.dp else 20.dp))
    if (compact && cancel != null) {
        Row {
            ShellButton(connectLabel, primary = true, Modifier.weight(1f), enabled, submit)
            Spacer(Modifier.width(8.dp))
            ShellButton(stringResource(android.R.string.cancel), primary = false,
                modifier = Modifier.weight(1f), topGap = false, onClick = cancel)
        }
    } else {
        ShellButton(connectLabel, primary = true, enabled = enabled, onClick = submit)
        if (cancel != null) {
            ShellButton(stringResource(android.R.string.cancel), primary = false, onClick = cancel)
        }
    }
    val others = screen.servers.filter { displayAddress(it) != screen.input }
    if (others.isNotEmpty()) {
        BasicText(
            stringResource(R.string.touch_servers),
            Modifier.padding(top = 24.dp).semantics { heading() },
            style = textStyle(30, Palette.muted, FontWeight.SemiBold),
        )
        for (server in others) {
            ShellButton(displayAddress(server), primary = false, onClick = {
                focus.clearFocus()
                onConnect(server)
            })
        }
    }
}

@Composable
private fun Connecting(base: String, onChangeAddress: () -> Unit) {
    val change = remember { FocusRequester() }

    Row(verticalAlignment = Alignment.CenterVertically) {
        Spinner()
        Spacer(Modifier.width(u(24)))
        BasicText(
            stringResource(R.string.shell_connecting, displayAddress(base)),
            style = textStyle(36, Palette.text),
        )
    }
    ShellButton(
        stringResource(R.string.shell_change_address),
        primary = false,
        modifier = Modifier.focusRequester(change),
        onClick = onChangeAddress,
    )

    LaunchedEffect(base) { change.requestFocus() }
}

@Composable
private fun Outdated(version: String, onContinue: () -> Unit) {
    val button = remember { FocusRequester() }

    BasicText(
        stringResource(R.string.shell_webview_outdated, version),
        style = textStyle(36, Palette.text),
    )
    ShellButton(
        stringResource(R.string.shell_continue_anyway),
        primary = false,
        modifier = Modifier.focusRequester(button),
        onClick = onContinue,
    )

    LaunchedEffect(Unit) { button.requestFocus() }
}

@Composable
internal fun ShellButton(
    label: String,
    primary: Boolean,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    onClick: () -> Unit,
    topGap: Boolean = !primary,
) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val background = when {
        !enabled -> Palette.accent.copy(alpha = 0.18f)
        focused -> Palette.focus
        primary -> Palette.accentFill
        else -> Palette.glass
    }
    val color = when {
        !enabled -> Palette.accent
        focused -> Palette.bg
        primary -> Palette.accentInk
        else -> Palette.text
    }

    Box(
        modifier
            .fillMaxWidth()
            .padding(top = if (topGap) 12.dp else 0.dp)
            .heightIn(min = 50.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(background)
            .clickable(
                interactionSource = interaction, indication = LocalIndication.current, enabled = enabled,
                role = Role.Button, onClick = onClick,
            )
            .padding(horizontal = 16.dp, vertical = 12.dp),
        contentAlignment = Alignment.Center,
    ) {
        BasicText(label, style = textStyle(32, color, FontWeight.SemiBold))
    }
}

@Composable
private fun Spinner() {
    val rotation by rememberInfiniteTransition(label = "spinner").animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(tween(900, easing = LinearEasing), RepeatMode.Restart),
        label = "rotation",
    )

    Canvas(Modifier.size(u(48))) {
        val stroke = u(6).toPx()
        drawArc(
            Palette.glass,
            startAngle = 0f,
            sweepAngle = 360f,
            useCenter = false,
            style = Stroke(stroke),
        )
        drawArc(
            Palette.accent,
            startAngle = rotation,
            sweepAngle = 90f,
            useCenter = false,
            style = Stroke(stroke, cap = StrokeCap.Round),
        )
    }
}
