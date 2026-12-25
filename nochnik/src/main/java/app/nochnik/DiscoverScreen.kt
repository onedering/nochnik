package app.nochnik

import android.content.Intent
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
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
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.*
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import java.util.Locale

@Composable
internal fun DiscoverScreen(
    state: Discovery, error: Int?, oled: Boolean, theme: (Boolean) -> Unit,
    navigate: (Destination) -> Unit, server: () -> Unit, download: (Release) -> Unit,
    pick: () -> Unit,
    onBack: () -> Unit = state::back,
    library: NightLibrary? = null,
) {
    val panel = panelColor(oled)
    val context = LocalContext.current
    val place = state.destination
    val window = (context as? android.app.Activity)?.window
    DisposableEffect(place, window) {
        val flag = android.view.WindowManager.LayoutParams.FLAG_SECURE
        if (place == Destination.Settings) window?.addFlags(flag)
        onDispose { if (place == Destination.Settings) window?.clearFlags(flag) }
    }
    val local = library ?: remember(context) { NightLibrary(context) }
    val background = if (oled) Color.Black else Ink
    if (place == Destination.Detail) {
        val title = state.selected ?: return
        NightDetail(title, state.catalog, panel, local.isSaved(title), local.isWatched(title),
            toggleSaved = { local.toggleSaved(title) }, toggleWatched = { local.toggleWatched(title) },
            play = { state.find(title) }, back = onBack)
        return
    }
    if (state.account != null && place in listOf(Destination.Catalog, Destination.Picks, Destination.Search)) {
        Box(Modifier.fillMaxSize().background(background).safeDrawingPadding().imePadding()) {
            NightBrowse(state, local, panel, open = state::openTitle,
                setup = { navigate(Destination.Settings) }, manual = { navigate(Destination.Manual) },
                initialTab = state.initialTab)
        }
        return
    }
    val list = rememberLazyListState()
    val message = state.message ?: error
    LaunchedEffect(message, error) { if (message != null) list.scrollToItem(0) }
    Box(Modifier.fillMaxSize().background(if (oled) Color.Black else Ink)
        .safeDrawingPadding().imePadding(), contentAlignment = Alignment.TopCenter) {
        LazyColumn(
            Modifier.widthIn(max = 660.dp).fillMaxSize(), state = list,
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            if (place in listOf(Destination.Catalog, Destination.Picks, Destination.Search)) item {
                NightHeader(oled, theme)
            }
            if (place !in listOf(Destination.Catalog, Destination.Picks, Destination.Search, Destination.Profile)) item {
                TextButton(R.string.back, onBack)
            }
            if (error != null && error != message) item {
                BasicText(stringResource(error), style = style(15, Clay))
            }
            if (message != null) item {
                BasicText(stringResource(message), style = style(15, Clay))
                if (message == R.string.challenge || message == R.string.manual_tracker ||
                    message == R.string.tracker_invalid) {
                    var noBrowser by remember { mutableStateOf(false) }
                    TextButton(R.string.open_tracker) {
                        val page = Intent(Intent.ACTION_VIEW, TRACKER_LOGIN_URL.toUri())
                        noBrowser = runCatching { context.startActivity(page) }.isFailure
                    }
                    if (noBrowser) BasicText(stringResource(R.string.no_browser), style = style(14, Muted))
                    TextButton(R.string.pick_file, pick)
                } else if (state.message != null && place != Destination.Settings) {
                    TextButton(R.string.retry) {
                        if (place == Destination.Releases) state.selected?.let(state::find)
                        else if (state.account == null) state.initialize()
                        else if (place == Destination.Search) state.search() else state.refresh()
                    }
                }
            }
            if (state.busy) item("busy") { BasicText(stringResource(R.string.loading), style = style(15, Clay)) }
            when (place) {
                Destination.Profile -> item {
                    NightProfile(state, local, panel, navigate, server)
                }
                Destination.Preferences -> item {
                    Preferences(local, panel, oled, theme, navigate, server)
                }
                Destination.About -> item { NightAbout() }
                Destination.Watched, Destination.Saved -> {
                    val watched = place == Destination.Watched
                    val titles = if (watched) local.watched else local.saved
                    item {
                        val heading = if (watched) app.torsher.androidtv.R.string.stats_watched
                            else app.torsher.androidtv.R.string.stats_watchlist
                        BasicText(stringResource(heading), style = style(26, Cream, true))
                        if (titles.isEmpty()) BasicText(stringResource(R.string.empty_list),
                            Modifier.padding(top = 18.dp), style(16, Muted))
                    }
                    items(titles, key = { "${it.tv}:${it.id}" }) { title ->
                        TitleRow(title, state.catalog, panel) { state.openTitle(title) }
                    }
                }
                Destination.Catalog, Destination.Picks, Destination.Search -> {
                    if (state.account == null && !state.busy) {
                        item {
                            Column(Modifier.padding(top = 46.dp, bottom = 14.dp)) {
                                val heading = when (place) {
                                    Destination.Picks -> R.string.picks
                                    Destination.Search -> R.string.search
                                    else -> R.string.welcome
                                }
                                BasicText(stringResource(heading), style = style(30, Cream, true))
                                Spacer(Modifier.height(12.dp))
                                BasicText(stringResource(R.string.intro), style = style(17, Muted))
                            }
                        }
                        item { Action(R.string.setup, Clay, Ink) { navigate(Destination.Settings) } }
                        item { Action(R.string.manual, panel, Cream) { navigate(Destination.Manual) } }
                        item { BasicText(stringResource(R.string.server_hint), style = style(14, Muted)) }
                        item { BasicText(stringResource(R.string.privacy), Modifier.padding(top = 12.dp), style(13, Muted)) }
                    }
                }
                Destination.Settings -> {
                    item("settings-form") { SettingsForm(state, panel) }
                    item {
                        TextButton(R.string.tmdb_get) {
                            val intent = Intent(Intent.ACTION_VIEW, "https://www.themoviedb.org/settings/api".toUri())
                            runCatching { context.startActivity(intent) }
                        }
                        BasicText(stringResource(R.string.tmdb_notice), style = style(13, Muted))
                    }
                }
                Destination.Releases -> releaseRows(state, panel, download,
                    settings = { navigate(Destination.Settings) }, error = error)
                Destination.Detail -> Unit
                Destination.Manual -> Unit
            }
        }
    }
}

@Composable
private fun SettingsForm(state: Discovery, panel: Color) {
    val current = state.account
    var key by remember(current) { mutableStateOf(current?.key.orEmpty()) }
    var user by remember(current) { mutableStateOf(current?.user.orEmpty()) }
    var password by remember(current) { mutableStateOf(current?.password.orEmpty()) }
    var confirm by remember { mutableStateOf(false) }
    val focus = LocalFocusManager.current
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        BasicText("TMDB", style = style(22, Cream, true))
        Field(R.string.key, key, panel, secret = true) { key = it }
        BasicText("RuTracker.org", style = style(22, Cream, true))
        Field(R.string.user, user, panel) { user = it }
        Field(R.string.password, password, panel, secret = true) { password = it }
        BasicText(stringResource(R.string.storage), style = style(14, Muted))
        if (key.isNotBlank() && user.isNotBlank() && password.isNotEmpty() && !state.busy) {
            Action(R.string.save, Clay, Ink) {
                focus.clearFocus()
                state.save(Account(key.trim(), user.trim(), password))
            }
        }
        if (!state.busy && key.isNotBlank()) {
            TextButton(R.string.catalog_only) {
                focus.clearFocus()
                state.saveCatalog(key)
            }
        }
        if (current != null && !state.busy) {
            TextButton(if (confirm) R.string.confirm_forget else R.string.forget) {
                if (confirm) state.forget() else confirm = true
            }
        }
    }
}

@Composable
internal fun Field(label: Int, text: String, panel: Color, secret: Boolean = false,
                  submit: (() -> Unit)? = null, change: (String) -> Unit) {
    BasicTextField(
        value = text, onValueChange = { if (it.length <= 2048) change(it) },
        modifier = Modifier.fillMaxWidth().clip(Shape).background(panel).padding(16.dp),
        singleLine = true, textStyle = style(16, Cream), cursorBrush = SolidColor(Clay),
        visualTransformation = if (secret) PasswordVisualTransformation() else VisualTransformation.None,
        keyboardOptions = KeyboardOptions(
            keyboardType = if (secret) KeyboardType.Password else KeyboardType.Text,
            imeAction = if (submit == null) ImeAction.Next else ImeAction.Search,
        ),
        keyboardActions = KeyboardActions(onSearch = { submit?.invoke() }),
        decorationBox = { input ->
            Box {
                if (text.isEmpty()) BasicText(stringResource(label), style = style(16, Muted))
                input()
            }
        },
    )
}

@Composable
internal fun TitleRow(title: Title, catalog: TmdbCatalog?, panel: Color, open: () -> Unit) {
    Row(Modifier.fillMaxWidth().clip(Shape).background(panel).clickable(role = Role.Button, onClick = open),
        verticalAlignment = Alignment.CenterVertically) {
        val poster by produceState<android.graphics.Bitmap?>(null, title.poster, catalog) {
            value = title.poster?.let { catalog?.poster(it) }
        }
        Box(Modifier.size(82.dp, 123.dp).background(Color.Black.copy(alpha = 0.3f)), contentAlignment = Alignment.Center) {
            val art = poster
            if (art != null) Image(art.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            else BasicText("▶", style = style(20, Clay))
        }
        Column(Modifier.weight(1f).padding(14.dp)) {
            BasicText(title.name, style = style(18, Cream, true), maxLines = 2, overflow = TextOverflow.Ellipsis)
            val kind = stringResource(if (title.tv) R.string.series else R.string.movie)
            BasicText(listOf(kind, title.year).filter { it.isNotBlank() }.joinToString(" · "), style = style(14, Muted))
            if (title.rating > 0) BasicText("TMDB  " + String.format(Locale.ROOT, "%.1f", title.rating), style = style(13, Clay))
        }
    }
}

@Composable
internal fun TextButton(label: Int, action: () -> Unit) {
    Box(Modifier.heightIn(min = 48.dp).clickable(role = Role.Button, onClick = action),
        contentAlignment = Alignment.CenterStart) {
        BasicText(stringResource(label), style = style(16, Clay, true))
    }
}
