package app.nochnik

import android.text.format.Formatter
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

internal val Clay = Color(0xFFE88E70)
internal val Cream = Color(0xFFF9F5ED)
internal val Muted = Color(0xFFBDB9B0)
internal val Ink = Color(0xFF262624)
private val Typeface = FontFamily(Font(R.font.onest))
internal val Shape = RoundedCornerShape(18.dp)

internal fun style(size: Int, color: Color, bold: Boolean = false) = TextStyle(
    color, fontSize = size.sp, lineHeight = (size + 6).sp, fontFamily = Typeface,
    fontWeight = if (bold) FontWeight.Bold else FontWeight.Normal,
)

@Composable
internal fun NightHome(
    page: Page, oled: Boolean, changeTheme: (Boolean) -> Unit, pick: () -> Unit,
    magnet: (String) -> Unit, play: (VideoEntry) -> Unit, cancel: () -> Unit,
    resume: (@Composable () -> Unit)? = null,
) {
    val panel = panelColor(oled)
    val context = LocalContext.current
    var link by remember { mutableStateOf("") }
    Box(
        Modifier.fillMaxSize().background(if (oled) Color.Black else Ink)
            .safeDrawingPadding().imePadding(),
        contentAlignment = Alignment.TopCenter,
    ) {
        LazyColumn(
            Modifier.widthIn(max = 570.dp).fillMaxSize(),
            contentPadding = PaddingValues(horizontal = 24.dp, vertical = 22.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            item {
                if (resume == null) NightHeader(oled, changeTheme)
                else BasicText(stringResource(app.torsher.androidtv.R.string.nav_player), style = style(26, Cream, true))
            }
            when (page) {
                is Page.Home -> {
                    if (resume != null) item { resume() }
                    item {
                        Column(Modifier.padding(top = if (resume == null) 54.dp else 8.dp, bottom = 14.dp)) {
                            BasicText(stringResource(R.string.title), style = style(33, Cream, true))
                            Spacer(Modifier.height(10.dp))
                            BasicText(stringResource(R.string.subtitle), style = style(17, Muted))
                        }
                    }
                    page.error?.let { item { BasicText(stringResource(it), style = style(15, Clay)) } }
                    item { Action(R.string.pick_file, Clay, Ink, pick) }
                    item {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Line(Modifier.weight(1f))
                            BasicText(stringResource(R.string.or), Modifier.padding(horizontal = 14.dp), style(14, Muted))
                            Line(Modifier.weight(1f))
                        }
                    }
                    item {
                        BasicTextField(
                            value = link,
                            onValueChange = { link = it.take(8193) },
                            textStyle = style(16, Cream),
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Go),
                            keyboardActions = KeyboardActions(onGo = { if (link.isNotBlank()) magnet(link.trim()) }),
                            cursorBrush = SolidColor(Clay),
                            modifier = Modifier.fillMaxWidth().clip(Shape).background(panel)
                                .border(1.dp, Muted.copy(alpha = 0.3f), Shape).padding(18.dp),
                            decorationBox = { input ->
                                Box {
                                    if (link.isEmpty()) BasicText(stringResource(R.string.hint), style = style(16, Muted))
                                    input()
                                }
                            },
                        )
                    }
                    if (link.isNotBlank()) item { Action(R.string.action, panel, Clay) { magnet(link.trim()) } }
                    item { Action(R.string.back, panel, Cream, cancel) }
                    item { BasicText(stringResource(R.string.privacy), Modifier.padding(top = 12.dp), style(13, Muted)) }
                }
                is Page.Choose -> {
                    item {
                        BasicText(stringResource(R.string.choose), Modifier.padding(top = 24.dp), style(27, Cream, true))
                    }
                    item { Action(R.string.cancel, panel, Clay, cancel) }
                    items(page.videos, key = { it.index }) { video ->
                        Column(Modifier.fillMaxWidth().clip(Shape).background(panel)
                            .clickable(role = Role.Button) { play(video) }.padding(18.dp)) {
                            BasicText(video.name, style = style(16, Cream, true))
                            BasicText(Formatter.formatFileSize(context, video.length), style = style(14, Clay))
                        }
                    }
                }
                is Page.Busy -> item {
                    BasicText(stringResource(page.label), Modifier.padding(vertical = 32.dp), style(20, Cream))
                    Action(R.string.cancel, panel, Clay, cancel)
                }
                is Page.Playing -> Unit
            }
        }
    }
}

@Composable
private fun Line(modifier: Modifier) {
    Spacer(modifier.height(1.dp).background(Muted.copy(alpha = 0.2f)))
}

@Composable
internal fun Action(label: Int, background: Color, color: Color, action: () -> Unit) {
    Box(Modifier.fillMaxWidth().clip(Shape).background(background)
        .clickable(role = Role.Button, onClick = action).padding(18.dp), contentAlignment = Alignment.Center) {
        BasicText(stringResource(label), style = style(17, color, true))
    }
}

@Composable
internal fun NightHeader(oled: Boolean, changeTheme: (Boolean) -> Unit) {
    val panel = panelColor(oled)
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Image(painterResource(R.drawable.nochnik_mark), null, Modifier.size(44.dp))
        Spacer(Modifier.width(6.dp))
        BasicText(stringResource(R.string.app_name), Modifier.weight(1f), style(20, Cream, true))
        Row(Modifier.clip(Shape).background(panel).selectableGroup()) {
            for (black in listOf(false, true)) {
                val selected = black == oled
                Box(
                    Modifier.height(48.dp).widthIn(min = 60.dp).padding(4.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(if (selected) Cream else Color.Transparent)
                        .selectable(selected, role = Role.RadioButton) { changeTheme(black) }
                        .padding(horizontal = 10.dp), contentAlignment = Alignment.Center,
                ) {
                    BasicText(if (black) "OLED" else stringResource(R.string.graphite),
                        style = style(13, if (selected) Ink else Muted, selected))
                }
            }
        }
    }
}

internal fun panelColor(oled: Boolean) = if (oled) Color(0xFF181817) else Color(0xFF343432)
