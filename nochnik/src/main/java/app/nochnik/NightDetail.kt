package app.nochnik

import android.content.ActivityNotFoundException
import android.content.Intent
import kotlinx.coroutines.launch
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.net.toUri
import app.torsher.androidtv.Label

@Composable
internal fun NightDetail(
    title: Title, catalog: TmdbCatalog?, panel: Color, saved: Boolean, watched: Boolean,
    toggleSaved: () -> Unit, toggleWatched: () -> Unit, play: () -> Unit, back: () -> Unit,
) {
    val background = if (panel == panelColor(oled = true)) Color.Black else Ink
    val artwork = title.backdrop ?: title.poster
    var menu by rememberSaveable(title.tv, title.id) { mutableStateOf(false) }
    BoxWithConstraints(
        Modifier.fillMaxSize().background(background).safeDrawingPadding(),
        contentAlignment = Alignment.TopCenter,
    ) {
        val short = maxHeight < 500.dp
        val inset = if (maxWidth < 360.dp) 12.dp else 16.dp
        val showArtwork = artwork != null && catalog != null
        val preview = if (short) 70.dp else 180.dp
        key(title.tv, title.id) {
            LazyColumn(Modifier.widthIn(max = 760.dp).fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
                item {
                    Box(Modifier.fillMaxWidth()) {
                        if (showArtwork) {
                            Box(Modifier.fillMaxWidth().height(if (short) 210.dp else 340.dp)) {
                                PosterArtwork(catalog, artwork, Modifier.matchParentSize(), fallback = panel,
                                    alignment = Alignment.TopCenter, wide = title.backdrop != null)
                                Box(Modifier.matchParentSize().background(Brush.verticalGradient(
                                    0f to background.copy(alpha = 0.1f),
                                    .55f to background.copy(alpha = if (short) 0.94f else 0.84f),
                                    .96f to background,
                                )))
                            }
                            Box(Modifier.fillMaxWidth().height(preview).padding(horizontal = 56.dp),
                                contentAlignment = Alignment.Center) {
                                TrailerButton(title, panel, catalog)
                            }
                        }
                        Column(
                            Modifier.fillMaxWidth().padding(top = if (showArtwork) preview else 64.dp)
                                .padding(horizontal = inset),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            TitleSummary(title)
                            if (title.description.isNotBlank()) {
                                Label(title.description, 15, Modifier.padding(top = 5.dp, bottom = 5.dp),
                                    color = Muted, lines = Int.MAX_VALUE)
                            }
                            DetailButton(R.string.detail_watch, Clay, Ink, Modifier.fillMaxWidth(), play)
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                val saveLabel = stringResource(if (saved) R.string.detail_remove_saved else R.string.detail_save)
                                Box(
                                    Modifier.size(48.dp).clip(RoundedCornerShape(14.dp))
                                        .background(if (saved) Cream else panel)
                                        .toggleable(value = saved, role = Role.Checkbox) { toggleSaved() }
                                        .semantics { contentDescription = saveLabel },
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Label(if (saved) "✓" else "+", 21, Modifier.clearAndSetSemantics { },
                                        color = if (saved) Ink else Cream, lines = 1)
                                }
                                DetailIcon("⋯", R.string.detail_more, panel, RoundedCornerShape(14.dp)) { menu = true }
                            }
                            if (saved) DetailBadge(stringResource(R.string.detail_saved), panel, Cream)
                            if (watched) DetailBadge(stringResource(R.string.detail_watched), panel, Clay)
                        }
                    }
                }
                if (title.original.isNotBlank() && title.original != title.name) item {
                    Column(Modifier.fillMaxWidth().padding(horizontal = inset).padding(top = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Label(stringResource(if (title.tv) R.string.detail_about_series else R.string.detail_about_movie),
                            19, color = Cream, bold = true, lines = Int.MAX_VALUE)
                        Label(stringResource(R.string.detail_original), 13, Modifier.padding(top = 6.dp), color = Muted)
                        Label(title.original, 15, color = Cream, lines = Int.MAX_VALUE)
                    }
                }
            }
        }
        Box(Modifier.align(Alignment.TopStart).padding(start = 10.dp, top = 8.dp)) {
            DetailIcon("‹", R.string.back, panel, CircleShape, back)
        }
    }
    if (menu) DetailOptions(title.name, panel, watched, close = { menu = false }) {
        toggleWatched()
        menu = false
    }
}

@Composable
private fun TitleSummary(title: Title) {
    Label(title.name, 27, color = Cream, bold = true, lines = Int.MAX_VALUE)
    if (title.rating > 0) {
        Label("TMDB ${browseScore(title.rating)}", 14, color = Cream, bold = true, lines = Int.MAX_VALUE)
    }
    val kind = stringResource(if (title.tv) R.string.series else R.string.movie)
    val genres = title.genres.mapNotNull(browseGenres::get).map { stringResource(it) }
    val meta = listOf(title.year, kind, genres.joinToString(", ")).filter(String::isNotBlank)
    Label(meta.joinToString(" · "), 15, color = Muted, lines = Int.MAX_VALUE)
}

@Composable
private fun TrailerButton(title: Title, panel: Color, catalog: TmdbCatalog?) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var loading by remember(title) { mutableStateOf(false) }
    val label = stringResource(if (loading) R.string.loading else R.string.detail_trailer)
    Row(Modifier.clip(CircleShape).background(panel)
        .clickable(enabled = !loading, role = Role.Button) {
            loading = true
            scope.launch {
                try {
                    val kind = if (title.tv) "tv" else "movie"
                    val url = catalog?.trailer(title) ?: "https://www.themoviedb.org/$kind/${title.id}/videos"
                    context.startActivity(Intent(Intent.ACTION_VIEW, url.toUri()))
                } catch (_: ActivityNotFoundException) {
                    Toast.makeText(context, R.string.detail_no_browser, Toast.LENGTH_SHORT).show()
                } catch (_: SecurityException) {
                    Toast.makeText(context, R.string.detail_no_browser, Toast.LENGTH_SHORT).show()
                } finally {
                    loading = false
                }
            }
        }.heightIn(min = 48.dp).padding(horizontal = 16.dp, vertical = 7.dp),
        horizontalArrangement = Arrangement.spacedBy(9.dp), verticalAlignment = Alignment.CenterVertically) {
        Label("▶", 13, Modifier.clearAndSetSemantics { }, color = Clay, lines = 1)
        Label(label, 15, color = Cream, bold = true, lines = Int.MAX_VALUE)
    }
}

@Composable
private fun DetailOptions(name: String, panel: Color, watched: Boolean, close: () -> Unit, toggle: () -> Unit) {
    Dialog(onDismissRequest = close, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.BottomCenter) {
            Box(Modifier.matchParentSize().clickable(interactionSource = null, indication = null, onClick = close)
                .clearAndSetSemantics { })
            Column(Modifier.widthIn(max = 540.dp).fillMaxWidth().clip(RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp))
                .background(panel).verticalScroll(rememberScrollState()).padding(10.dp)) {
                Row(Modifier.fillMaxWidth().padding(start = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Label(name, 19, Modifier.weight(1f).padding(end = 8.dp), color = Cream, bold = true, lines = 3)
                    DetailIcon("×", R.string.detail_close, Ink, CircleShape, close)
                }
                Spacer(Modifier.fillMaxWidth().padding(vertical = 6.dp).height(1.dp).background(Muted.copy(alpha = .2f)))
                Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp))
                    .toggleable(value = watched, role = Role.Checkbox) { toggle() }
                    .heightIn(min = 51.dp).padding(horizontal = 12.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
                    Label(stringResource(R.string.detail_watched), 16, Modifier.weight(1f),
                        color = if (watched) Clay else Cream, lines = Int.MAX_VALUE)
                    if (watched) Label("✓", 17, Modifier.clearAndSetSemantics { }, color = Clay, lines = 1)
                }
            }
        }
    }
}

@Composable
private fun DetailIcon(
    icon: String, label: Int, fill: Color, shape: androidx.compose.ui.graphics.Shape, action: () -> Unit,
) {
    val description = stringResource(label)
    Box(Modifier.size(48.dp).clip(shape).background(fill).clickable(role = Role.Button, onClick = action)
        .semantics { contentDescription = description }, contentAlignment = Alignment.Center) {
        Label(icon, 22, Modifier.clearAndSetSemantics { }, color = Cream, lines = 1)
    }
}

@Composable
private fun DetailButton(label: Int, fill: Color, color: Color, modifier: Modifier = Modifier, action: () -> Unit) {
    Box(modifier.clip(RoundedCornerShape(14.dp)).background(fill).clickable(role = Role.Button, onClick = action)
        .heightIn(min = 48.dp).padding(horizontal = 14.dp, vertical = 8.dp), contentAlignment = Alignment.Center) {
        Label(stringResource(label), 15, color = color, bold = true, lines = Int.MAX_VALUE)
    }
}

@Composable
private fun DetailBadge(text: String, fill: Color, color: Color) {
    Label(text, 13, Modifier.background(fill, RoundedCornerShape(7.dp)).padding(horizontal = 7.dp, vertical = 3.dp),
        color = color, lines = Int.MAX_VALUE)
}

internal fun LazyListScope.releaseRows(
    state: Discovery, panel: Color, download: (Release) -> Unit, settings: () -> Unit, error: Int? = null,
) {
    item("release-heading") {
        Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
            state.selected?.let { Label(it.name, 21, color = Cream, bold = true, lines = Int.MAX_VALUE) }
            val source = stringResource(R.string.sources)
            Label(source, if (state.selected == null) 21 else 15, color = Cream, bold = true, lines = Int.MAX_VALUE)
            Label(stringResource(R.string.source_intro), 13, color = Muted, lines = Int.MAX_VALUE)
        }
    }
    if (!state.busy && state.releases.isEmpty() && state.message == null && error == null) item("release-empty") {
        Label(stringResource(R.string.none), 16, color = Muted, lines = Int.MAX_VALUE)
    }
    if (state.message != null) item("release-settings") {
        DetailButton(R.string.settings, panel, Cream, Modifier.fillMaxWidth(), settings)
    }
    items(state.releases, key = { it.id }) { release ->
        NightReleaseRow(release, panel, enabled = !state.busy, open = download)
    }
}

@Composable
internal fun NightReleaseRow(release: Release, panel: Color, enabled: Boolean, open: (Release) -> Unit) {
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(panel)
        .clickable(enabled = enabled, role = Role.Button) { open(release) }.padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(9.dp)) {
        Label(release.name, 15, color = Cream, bold = true, lines = Int.MAX_VALUE)
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            val seedText = stringResource(R.string.detail_seeds, stringResource(R.string.seeds), release.seeds)
            Label(seedText, 13, Modifier.weight(1f), color = if (release.seeds > 0) Clay else Muted, lines = Int.MAX_VALUE)
            DetailBadge(release.size, Ink, Cream)
        }
    }
}
