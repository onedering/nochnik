package app.torsher.androidtv

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
internal fun AccountChooser(
    accounts: List<TouchAccount>,
    currentId: String?,
    defaultId: String?,
    onChoose: (String, Boolean) -> Unit,
    onAdd: (String, Boolean) -> Unit,
    onCancel: () -> Unit,
) {
    val preferredId = accounts.firstOrNull { it.id == currentId }?.id
        ?: accounts.firstOrNull { it.id == defaultId }?.id
        ?: accounts.firstOrNull()?.id
    val accountFocus = remember { FocusRequester() }
    val addFocus = remember { FocusRequester() }
    val nameFocus = remember { FocusRequester() }
    val focusManager = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    val listScroll = rememberScrollState()
    val formScroll = rememberScrollState()
    var remembered by rememberSaveable(defaultId) { mutableStateOf(defaultId != null) }
    var adding by rememberSaveable { mutableStateOf(false) }
    var openedForm by rememberSaveable { mutableStateOf(false) }
    var name by rememberSaveable { mutableStateOf("") }
    val closeForm = {
        keyboard?.hide()
        focusManager.clearFocus()
        adding = false
        name = ""
    }

    BackHandler {
        if (adding) closeForm() else onCancel()
    }
    LaunchedEffect(adding, preferredId) {
        when {
            adding -> nameFocus.requestFocus()
            openedForm || preferredId == null -> addFocus.requestFocus()
            else -> accountFocus.requestFocus()
        }
    }

    Box(
        Modifier.fillMaxSize().background(Palette.bg).safeDrawingPadding().imePadding()
            .padding(ScreenInset),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            Modifier.widthIn(max = 544.dp).fillMaxWidth()
                .clip(RoundedCornerShape(CardRadius))
                .background(Palette.panel)
                .verticalScroll(if (adding) formScroll else listScroll)
                .padding(ScreenInset),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Label(
                stringResource(if (adding) R.string.account_add else R.string.account_title),
                28,
                Modifier.semantics { heading() },
                bold = true,
                lines = Int.MAX_VALUE,
            )
            if (adding) {
                Label(stringResource(R.string.account_add_hint), 15, color = Palette.muted, lines = Int.MAX_VALUE)
                val submit = {
                    if (name.isNotBlank()) {
                        keyboard?.hide()
                        focusManager.clearFocus()
                        onAdd(name.trim(), remembered)
                    }
                }
                AccountNameField(name, { name = it }, Modifier.focusRequester(nameFocus), submit)
                AccountDefaultOption(remembered) { remembered = it }
                ShellButton(stringResource(R.string.account_sign_in), primary = true,
                    enabled = name.isNotBlank(), onClick = submit)
                ShellButton(stringResource(R.string.account_back), primary = false,
                    onClick = closeForm, topGap = false)
            } else {
                AccountDefaultOption(remembered) { remembered = it }
                for (account in accounts) {
                    key(account.id) {
                        val status = when (account.id) {
                            currentId -> if (currentId == defaultId) R.string.account_current_default
                                else R.string.account_current
                            defaultId -> R.string.account_default
                            else -> null
                        }
                        AccountRow(
                            title = account.name,
                            initials = accountInitials(account.name),
                            subtitle = status?.let { stringResource(it) },
                            modifier = if (account.id == preferredId) Modifier.focusRequester(accountFocus)
                                else Modifier,
                            onClick = { onChoose(account.id, remembered) },
                        )
                    }
                }
                AccountRow(
                    stringResource(R.string.account_add),
                    modifier = Modifier.focusRequester(addFocus),
                    onClick = {
                        openedForm = true
                        adding = true
                    },
                )
                ShellButton(stringResource(android.R.string.cancel), primary = false,
                    onClick = onCancel, topGap = false)
            }
        }
    }
}

@Composable
private fun AccountRow(
    title: String,
    modifier: Modifier = Modifier,
    initials: String? = null,
    subtitle: String? = null,
    onClick: () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    Row(
        modifier.accountControl(focused)
            .clickable(interactionSource = interaction, indication = LocalIndication.current,
                role = Role.Button, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.size(42.dp)
                .background(if (initials == null) Palette.glass else Palette.accentFill, CircleShape)
                .clearAndSetSemantics {},
            contentAlignment = Alignment.Center,
        ) {
            if (initials == null) {
                val color = Palette.text
                Canvas(Modifier.size(16.dp)) {
                    val stroke = 2.dp.toPx()
                    drawLine(color, Offset(0f, center.y), Offset(size.width, center.y), stroke)
                    drawLine(color, Offset(center.x, 0f), Offset(center.x, size.height), stroke)
                }
            } else {
                Label(initials, 17, color = Palette.accentInk, bold = true, lines = 1)
            }
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Label(title, 17, bold = true)
            subtitle?.let { Label(it, 13, color = Palette.muted, lines = Int.MAX_VALUE) }
        }
    }
}

@Composable
private fun AccountDefaultOption(checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    Row(
        Modifier.accountControl(focused)
            .toggleable(value = checked, interactionSource = interaction,
                indication = LocalIndication.current, role = Role.Checkbox, onValueChange = onCheckedChange)
            .padding(12.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val shape = RoundedCornerShape(5.dp)
        val border = if (checked) Palette.accentFill else Palette.muted
        val ink = Palette.accentInk
        Canvas(
            Modifier.size(22.dp)
                .background(if (checked) Palette.accentFill else Palette.surface, shape)
                .border(1.dp, border, shape),
        ) {
            if (checked) {
                val middle = Offset(size.width * 0.43f, size.height * 0.68f)
                val stroke = 2.dp.toPx()
                drawLine(ink, Offset(size.width * 0.23f, size.height * 0.48f), middle, stroke)
                drawLine(ink, middle, Offset(size.width * 0.78f, size.height * 0.33f), stroke)
            }
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Label(stringResource(R.string.account_default), 16, bold = true, lines = Int.MAX_VALUE)
            Label(stringResource(if (checked) R.string.account_default_on else R.string.account_default_off),
                14, color = Palette.muted, lines = Int.MAX_VALUE)
        }
    }
}

@Composable
private fun AccountNameField(
    name: String,
    onNameChange: (String) -> Unit,
    modifier: Modifier,
    submit: () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val label = stringResource(R.string.account_name)
    val focusManager = LocalFocusManager.current
    Label(label, 15, bold = true, lines = Int.MAX_VALUE)
    BasicTextField(
        value = name,
        onValueChange = { onNameChange(it.replace('\n', ' ').replace('\r', ' ')) },
        modifier = modifier.accountControl(focused).semantics { contentDescription = label }
            .onPreviewKeyEvent { event ->
                // A single-line editor has no next line. Let the remote reach the checkbox below it.
                event.type == KeyEventType.KeyDown && event.key == Key.DirectionDown &&
                    focusManager.moveFocus(FocusDirection.Down)
            },
        textStyle = TextStyle(color = Palette.text, fontSize = 17.sp, fontFamily = Onest),
        cursorBrush = SolidColor(Palette.accent),
        singleLine = true,
        interactionSource = interaction,
        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words, imeAction = ImeAction.Go),
        keyboardActions = KeyboardActions(onGo = { submit() }),
        decorationBox = { inner ->
            Box(Modifier.fillMaxWidth().padding(12.dp), contentAlignment = Alignment.CenterStart) { inner() }
        },
    )
}

private fun Modifier.accountControl(focused: Boolean): Modifier {
    val shape = RoundedCornerShape(CardRadius)
    return fillMaxWidth().heightIn(min = 52.dp).clip(shape)
        .background(if (focused) Palette.accentFill.copy(alpha = 0.20f) else Palette.surface)
        .border(if (focused) 2.dp else 1.dp, if (focused) Palette.focus else Palette.glass, shape)
}

private fun accountInitials(name: String): String = name.trim().split(Regex("\\s+"), limit = 3)
    .filter(String::isNotEmpty).take(2)
    .joinToString("") { word -> String(Character.toChars(word.codePointAt(0))).uppercase() }
