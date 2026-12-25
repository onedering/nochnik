package app.nochnik

import android.content.Context
import android.content.Intent
import androidx.activity.compose.LocalActivity
import androidx.activity.ComponentActivity
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.core.content.edit
import androidx.core.net.toUri
import app.torsher.androidtv.Label
import app.torsher.androidtv.R as Touch
import app.torsher.androidtv.TouchLanguage

@Composable
internal fun NightProfile(
    state: Discovery, library: NightLibrary, panel: Color, navigate: (Destination) -> Unit, server: () -> Unit,
) {
    fun browse(tab: BrowseTab) {
        if (state.account == null) navigate(Destination.Settings) else state.browse(tab)
    }
    Column(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Image(painterResource(R.drawable.nochnik_mark), null, Modifier.size(36.dp))
            Label(stringResource(R.string.app_name), 20, Modifier.padding(start = 10.dp), Cream, true)
        }
        Row(Modifier.fillMaxWidth().padding(top = 24.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(80.dp).border(2.dp, Clay, CircleShape).padding(5.dp)
                .background(panel, CircleShape), contentAlignment = Alignment.Center) {
                Image(painterResource(Touch.drawable.nav_profile), null, Modifier.size(42.dp),
                    colorFilter = ColorFilter.tint(Clay))
            }
            Spacer(Modifier.weight(1f))
            Box(Modifier.clip(CircleShape).background(panel).clickable(role = Role.Button) {
                navigate(Destination.Settings)
            }.heightIn(min = 48.dp).padding(horizontal = 16.dp), contentAlignment = Alignment.Center) {
                Label(stringResource(R.string.settings), 14, color = Cream, bold = true)
            }
        }
        Label(state.account?.user?.takeIf(String::isNotBlank) ?: stringResource(R.string.device), 26,
            Modifier.padding(top = 12.dp), Cream, true)
        Label(stringResource(R.string.local), 14, color = Muted)
        Row(Modifier.fillMaxWidth().padding(top = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            for ((label, count, target) in listOf(
                Triple(Touch.string.stats_watched, library.watched.size, Destination.Watched),
                Triple(Touch.string.stats_watchlist, library.saved.size, Destination.Saved),
            )) {
                Column(Modifier.weight(1f).clip(Shape).background(panel)
                    .clickable(role = Role.Button) { navigate(target) }.padding(16.dp)) {
                    Label(count.toString(), 23, color = Cream, bold = true)
                    Label(stringResource(label), 14, color = Muted)
                }
            }
        }
        val minutes = library.minutes
        if (minutes > 0) Label(stringResource(R.string.time_viewed, minutes / 60, minutes % 60), 14,
            Modifier.padding(top = 12.dp), Muted)
        ProfileGroup(Touch.string.nav_media, panel) {
            ProfileRow(Touch.string.touch_mine, Touch.drawable.nav_mine) { navigate(Destination.Saved) }
            ProfileRow(Touch.string.nav_library, Touch.drawable.nav_library) { browse(BrowseTab.Library) }
            ProfileRow(Touch.string.nav_movies, Touch.drawable.nav_movies) { browse(BrowseTab.Movies) }
            ProfileRow(Touch.string.nav_series, Touch.drawable.nav_series) { browse(BrowseTab.Shows) }
            ProfileRow(Touch.string.nav_catalog, Touch.drawable.nav_catalog) { browse(BrowseTab.Catalog) }
            ProfileRow(R.string.manual, Touch.drawable.nav_player) { navigate(Destination.Manual) }
        }
        ProfileGroup(Touch.string.nav_manage, panel) {
            ProfileRow(Touch.string.nav_settings, Touch.drawable.nav_settings) { navigate(Destination.Preferences) }
        }
        ProfileGroup(Touch.string.touch_servers, panel) {
            ProfileRow(R.string.server, Touch.drawable.nav_server, server)
        }
        Box(Modifier.fillMaxWidth().clickable(role = Role.Button) { navigate(Destination.About) }
            .height(64.dp), contentAlignment = Alignment.Center) {
            Label(stringResource(Touch.string.touch_about), 15, color = Muted)
        }
    }
}

@Composable
private fun ProfileGroup(heading: Int, panel: Color, rows: @Composable ColumnScope.() -> Unit) {
    Label(stringResource(heading), 18, Modifier.padding(top = 22.dp, bottom = 10.dp), Clay, true)
    Column(Modifier.fillMaxWidth().clip(Shape).background(panel), content = rows)
}

@Composable
private fun ProfileRow(label: Int, icon: Int, action: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = action)
        .heightIn(min = 54.dp).padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        Image(painterResource(icon), null, Modifier.size(22.dp), colorFilter = ColorFilter.tint(Muted))
        Label(stringResource(label), 16, Modifier.weight(1f), Cream)
        Label("›", 21, color = Muted)
    }
}

@Composable
internal fun Preferences(
    library: NightLibrary, panel: Color, oled: Boolean, theme: (Boolean) -> Unit,
    navigate: (Destination) -> Unit, server: () -> Unit,
) {
    val context = LocalContext.current
    val activity = LocalActivity.current as? ComponentActivity
    val prefs = remember { context.getSharedPreferences("player", Context.MODE_PRIVATE) }
    var gestures by remember { mutableStateOf(prefs.getBoolean("adjustments", false)) }
    var confirm by remember { mutableStateOf(false) }
    Column {
        Label(stringResource(Touch.string.nav_settings), 26, color = Cream, bold = true)
        Label(stringResource(Touch.string.touch_theme), 18, Modifier.padding(top = 20.dp), Clay, true)
        NightHeader(oled, theme)
        ProfileGroup(Touch.string.nav_player, panel) {
            Row(Modifier.fillMaxWidth().clickable(role = Role.Switch) {
                gestures = !gestures
                prefs.edit { putBoolean("adjustments", gestures) }
            }.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Label(stringResource(Touch.string.player_gestures), 16, color = Cream)
                    Label(stringResource(Touch.string.player_gestures_hint), 13, color = Muted)
                }
                Label(if (gestures) "✓" else "○", 22, color = Clay)
            }
        }
        ProfileGroup(Touch.string.nav_manage, panel) {
            ProfileRow(R.string.settings, Touch.drawable.nav_settings) { navigate(Destination.Settings) }
            ProfileRow(R.string.server, Touch.drawable.nav_server, server)
        }
        if (activity != null) ProfileGroup(Touch.string.touch_language, panel) {
            val current = TouchLanguage.selected(activity)
            for (choice in listOf(TouchLanguage.System, TouchLanguage.English, TouchLanguage.Russian)) {
                val name = choice.nameInLanguage.ifEmpty { stringResource(Touch.string.language_system) }
                Label(if (choice == current) "✓  $name" else name, 16, Modifier.fillMaxWidth()
                    .clickable(role = Role.RadioButton) { TouchLanguage.apply(activity, choice) }.padding(16.dp),
                    if (choice == current) Clay else Cream)
            }
        }
        if (library.hasData) TextButton(if (confirm) R.string.erase_lists_confirm else R.string.erase_lists) {
            if (confirm) library.clear() else confirm = true
        }
        BasicText(stringResource(R.string.privacy), Modifier.padding(top = 12.dp), style(13, Muted))
    }
}

@Composable
internal fun NightAbout() {
    val context = LocalContext.current
    var failed by remember { mutableStateOf(false) }
    val version = remember { context.packageManager.getPackageInfo(context.packageName, 0).versionName.orEmpty() }
    Column {
        Label(stringResource(R.string.app_name) + " · " + version, 22, color = Cream, bold = true)
        Label(stringResource(R.string.local), 15, Modifier.padding(vertical = 12.dp), Muted)
        for ((label, path) in listOf(
            Touch.string.about_port_author to "onedering",
            R.string.night_source to "onedering/nochnik",
            Touch.string.about_all_releases to "onedering/nochnik/releases",
            Touch.string.about_source to "onedering/torsher-touch",
            Touch.string.about_original to "torsher-app/torsher",
            Touch.string.about_privacy to "onedering/nochnik/blob/main/PRIVACY.md",
        )) TextButton(label) {
            failed = runCatching {
                context.startActivity(Intent(Intent.ACTION_VIEW, "https://github.com/$path".toUri()))
            }.isFailure
        }
        if (failed) Label(stringResource(Touch.string.about_browser_error), 14, color = Muted)
    }
}
