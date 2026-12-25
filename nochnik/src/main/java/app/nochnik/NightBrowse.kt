package app.nochnik

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.*
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import app.torsher.androidtv.Label
import app.torsher.androidtv.R as TouchR
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.random.Random

internal enum class BrowseTab(val label: Int) {
    Home(TouchR.string.touch_home),
    Movies(R.string.movies),
    Shows(R.string.shows),
    Library(TouchR.string.touch_library),
    Catalog(TouchR.string.nav_catalog),
}

internal val browseGenres = mapOf(
    12 to TouchR.string.catalog_genre_adventure,
    16 to TouchR.string.catalog_genre_animation,
    18 to TouchR.string.catalog_genre_drama,
    27 to TouchR.string.catalog_genre_horror,
    28 to TouchR.string.catalog_genre_action,
    35 to TouchR.string.catalog_genre_comedy,
    53 to TouchR.string.catalog_genre_thriller,
    80 to TouchR.string.catalog_genre_crime,
    878 to TouchR.string.catalog_genre_science_fiction,
    9648 to TouchR.string.catalog_genre_mystery,
    10749 to TouchR.string.catalog_genre_romance,
    10751 to TouchR.string.catalog_genre_family,
    14 to R.string.browse_fantasy,
    36 to R.string.browse_history,
    37 to R.string.browse_western,
    99 to R.string.browse_documentary,
    10402 to R.string.browse_music,
    10752 to R.string.browse_war,
    10759 to R.string.browse_action_adventure,
    10762 to R.string.browse_kids,
    10763 to R.string.browse_news,
    10764 to R.string.browse_reality,
    10765 to R.string.browse_scifi_fantasy,
    10766 to R.string.browse_soap,
    10767 to R.string.browse_talk,
    10768 to R.string.browse_war_politics,
    10770 to R.string.browse_tv_movie,
)

@Composable
internal fun NightBrowse(
    state: Discovery, library: NightLibrary, panel: Color, open: (Title) -> Unit,
    setup: () -> Unit, manual: () -> Unit, initialTab: BrowseTab? = null,
) {
    when (state.destination) {
        Destination.Catalog -> BrowseHome(state, library, panel, open, setup, manual, initialTab)
        Destination.Picks -> NightPicker(state, library, panel, open, setup, manual)
        Destination.Search -> BrowseSearch(state, panel, open, setup, manual)
        else -> Unit
    }
}

@Composable
private fun BrowseHome(
    state: Discovery, library: NightLibrary, panel: Color, open: (Title) -> Unit, setup: () -> Unit,
    manual: () -> Unit, initialTab: BrowseTab?,
) {
    val tabs = BrowseTab.entries
    val pager = rememberPagerState(initialPage = (initialTab ?: BrowseTab.Home).ordinal) { tabs.size }
    val rail = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val seed = rememberSaveable { Random.nextLong() }
    var rounds by rememberSaveable { mutableStateOf(IntArray(tabs.size)) }
    val refresh: (BrowseTab) -> Unit = { tab ->
        rounds = rounds.copyOf().apply { this[tab.ordinal]++ }
        if (tab != BrowseTab.Library && !state.busy) state.refresh()
    }
    LaunchedEffect(initialTab) {
        if (initialTab != null && pager.currentPage != initialTab.ordinal) pager.scrollToPage(initialTab.ordinal)
    }
    LaunchedEffect(pager.settledPage) {
        val page = pager.settledPage
        val layout = rail.layoutInfo
        val item = layout.visibleItemsInfo.firstOrNull { it.index == page }
        if (item == null || item.offset < layout.viewportStartOffset || item.offset + item.size > layout.viewportEndOffset) {
            rail.animateScrollToItem((page - 1).coerceAtLeast(0))
        }
    }
    Column(Modifier.fillMaxSize()) {
        LazyRow(state = rail, modifier = Modifier.fillMaxWidth().selectableGroup(),
            contentPadding = PaddingValues(horizontal = 6.dp),
            horizontalArrangement = Arrangement.SpaceEvenly) {
            items(tabs, key = { it.name }) { tab ->
                val active = tab.ordinal == pager.settledPage
                Column(
                    Modifier.selectable(active, role = Role.Tab) {
                        if (active && !pager.isScrollInProgress) refresh(tab)
                        else scope.launch { pager.animateScrollToPage(tab.ordinal) }
                    }.padding(horizontal = 9.dp, vertical = 6.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Label(stringResource(tab.label), 15, color = if (active) Cream else Muted, bold = true,
                        modifier = Modifier.padding(vertical = 8.dp), lines = 1)
                    Box(Modifier.width(32.dp).height(3.dp).graphicsLayer {
                        val distance = abs(pager.currentPage - tab.ordinal + pager.currentPageOffsetFraction)
                        alpha = (1f - distance).coerceIn(0f, 1f)
                        scaleX = 0.5f + alpha * 0.5f
                    }.background(Clay, RoundedCornerShape(3.dp)))
                }
            }
        }
        HorizontalPager(pager, Modifier.fillMaxSize().testTag("home-pager"), key = { tabs[it].name }) { index ->
            val tab = tabs[index]
            BrowsePullRefresh(panel, { refresh(tab) }) {
                if (tab == BrowseTab.Catalog) BrowseCatalog(state, panel, open, setup, manual)
                else BrowseShelves(state, library, tab, seed, rounds[index], panel, open, setup, manual)
            }
        }
    }
}

@Composable
private fun BrowseShelves(
    state: Discovery, library: NightLibrary, tab: BrowseTab, seed: Long, round: Int,
    panel: Color, open: (Title) -> Unit, setup: () -> Unit, manual: () -> Unit,
) {
    val weekly = state.weekly
    val saved = library.saved
    val watched = library.watched
    val continuing = library.continuing
    val picks = remember(weekly, tab) {
        when (tab) {
            BrowseTab.Movies -> weekly.filterNot(Title::tv)
            BrowseTab.Shows -> weekly.filter(Title::tv)
            BrowseTab.Library -> emptyList()
            else -> weekly
        }
    }
    val hero = remember(picks, seed, round) {
        val order = picks.shuffled(Random(seed))
        if (order.isEmpty()) null else order[Math.floorMod(round, order.size)]
    }
    val mix = remember(picks, saved, watched, continuing, tab, seed, round) {
        val candidates = if (tab == BrowseTab.Library) (saved + watched + continuing).distinctBy(Title::catalogIdentity)
            else picks.filterNot { it.catalogIdentity() == hero?.catalogIdentity() }
        candidates.shuffled(Random(seed + round)).take(12)
    }
    val scroll = rememberLazyListState()
    var displayedRound by rememberSaveable { mutableIntStateOf(round) }
    LaunchedEffect(round) {
        if (round != displayedRound) {
            scroll.scrollToItem(0)
            displayedRound = round
        }
    }
    LazyColumn(Modifier.fillMaxSize(), state = scroll, contentPadding = PaddingValues(bottom = 32.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp)) {
        if (tab != BrowseTab.Library && state.message != null) item("error") {
            BrowseIssue(state, panel, setup, manual, state::refresh)
        }
        if (hero != null) item("hero") { BrowseHero(hero, state.catalog, panel) { open(hero) } }
        if (continuing.isNotEmpty() && (tab == BrowseTab.Home || tab == BrowseTab.Library)) item("continue") {
            CatalogShelf(TouchR.string.catalog_continue_watching, continuing, state.catalog, panel,
                wide = true, library = library, open = open)
        }
        if (tab == BrowseTab.Library) {
            if (saved.isNotEmpty()) item("saved") {
                CatalogShelf(TouchR.string.catalog_watch_later, saved, state.catalog, panel, open = open)
            }
            if (watched.isNotEmpty()) item("watched") {
                CatalogShelf(R.string.browse_watched, watched, state.catalog, panel, open = open)
            }
            if (mix.size >= 4) item("mix") {
                CatalogShelf(TouchR.string.catalog_from_library, mix, state.catalog, panel, open = open)
            }
            if (saved.isEmpty() && watched.isEmpty() && continuing.isEmpty()) item("empty") {
                BrowseNotice(R.string.browse_library_empty)
            }
        } else {
            if (picks.isNotEmpty()) item("weekly") { CatalogShelf(R.string.week, picks, state.catalog, panel, open = open) }
            if (mix.isNotEmpty()) item("mix") {
                CatalogShelf(R.string.browse_mix, mix, state.catalog, panel, open = open)
            }
            if (picks.isEmpty() && state.message == null) item("status") {
                BrowseNotice(if (state.busy) R.string.loading else R.string.none)
            }
        }
    }
}

@Composable
private fun BrowseCatalog(state: Discovery, panel: Color, open: (Title) -> Unit, setup: () -> Unit, manual: () -> Unit) {
    var tv by rememberSaveable { mutableStateOf(false) }
    var genre by rememberSaveable { mutableIntStateOf(0) }
    val titles = remember(state.weekly, tv) { state.weekly.filter { it.tv == tv } }
    val options = listOf(0 to stringResource(TouchR.string.catalog_all_genres)) + genreOptions(titles)
    val selectedGenre = genre.takeIf { options.any { (value, _) -> value == it } } ?: 0
    Column(Modifier.fillMaxSize()) {
        LazyRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(12.dp),
            verticalAlignment = Alignment.CenterVertically, modifier = Modifier.selectableGroup(),
        ) {
            items(listOf(false, true)) { show ->
                Label(stringResource(if (show) R.string.shows else R.string.movies), 15,
                    color = if (tv == show) Ink else Cream, bold = true,
                    modifier = Modifier.clip(CircleShape).background(if (tv == show) Clay else panel)
                        .selectable(tv == show, role = Role.Button) {
                            if (tv != show) { tv = show; genre = 0 }
                        }.padding(horizontal = 18.dp, vertical = 12.dp))
            }
            items(options, key = { it.first }) { (id, name) ->
                Label(name, 14, color = if (selectedGenre == id) Clay else Cream, bold = selectedGenre == id,
                    modifier = Modifier.clip(Shape).selectable(selectedGenre == id, role = Role.Button) { genre = id }
                        .padding(horizontal = 12.dp, vertical = 15.dp))
            }
        }
        if (state.message != null) BrowseIssue(state, panel, setup, manual, state::refresh)
        val filtered = remember(titles, selectedGenre) {
            if (selectedGenre == 0) titles else titles.filter { selectedGenre in it.genres }
        }
        if (filtered.isNotEmpty()) key(tv, selectedGenre) { BrowseGrid(filtered, state.catalog, panel, open) }
        else if (state.message == null) BrowseNotice(if (state.busy) R.string.loading else R.string.none)
    }
}

@Composable
private fun BrowseSearch(state: Discovery, panel: Color, open: (Title) -> Unit, setup: () -> Unit, manual: () -> Unit) {
    val focus = LocalFocusManager.current
    val term = state.query.trim()
    var submitted by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(term, state.catalog, submitted) {
        if (term.isNotBlank() && term != state.term && submitted != term) {
            delay(330)
            if (term != state.term) state.search()
        }
    }
    fun submit() {
        submitted = term
        focus.clearFocus()
        state.search()
    }
    fun change(value: String) {
        if (value.length > 2048) return
        val wasBlank = state.query.isBlank()
        if (value.trim() != term) submitted = null
        state.query = value
        if (!wasBlank && value.isBlank()) state.search()
    }
    Column(Modifier.fillMaxSize()) {
        BasicTextField(
            value = state.query, onValueChange = ::change, singleLine = true,
            modifier = Modifier.fillMaxWidth().padding(16.dp).clip(Shape).background(panel)
                .padding(start = 16.dp, end = 8.dp).heightIn(min = 50.dp),
            textStyle = style(17, Cream), cursorBrush = SolidColor(Clay),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { submit() }),
            decorationBox = { input ->
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.heightIn(min = 50.dp)) {
                    Box(Modifier.weight(1f)) {
                        if (state.query.isEmpty()) Label(stringResource(R.string.search), 16, color = Muted, lines = 1)
                        input()
                    }
                    if (state.query.isNotEmpty()) {
                        Box(Modifier.heightIn(min = 48.dp).clip(Shape).clickable(role = Role.Button) { change("") }
                            .padding(horizontal = 8.dp), contentAlignment = Alignment.Center) {
                            Label(stringResource(TouchR.string.catalog_clear_search), 13, color = Clay, bold = true)
                        }
                    }
                }
            },
        )
        if (term.isBlank()) Label(stringResource(R.string.week), 19, color = Cream, bold = true,
            modifier = Modifier.padding(start = 16.dp, bottom = 12.dp).semantics { heading() })
        val matches = when {
            term.isBlank() -> state.weekly
            term == state.term -> state.results
            else -> emptyList()
        }
        if (state.message != null) BrowseIssue(state, panel, setup, manual) {
            if (term.isBlank() && state.weekly.isEmpty()) state.refresh() else submit()
        }
        if (matches.isNotEmpty()) key(term) {
            BrowseGrid(matches, state.catalog, panel) { focus.clearFocus(); open(it) }
        } else if (state.message == null) {
            BrowseNotice(if (state.busy || term != state.term) R.string.loading else R.string.none)
        }
    }
}

@Composable
private fun BrowseGrid(titles: List<Title>, catalog: TmdbCatalog?, panel: Color, open: (Title) -> Unit) {
    LazyVerticalGrid(columns = GridCells.Adaptive(112.dp), modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(14.dp), horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)) {
        items(titles, key = Title::catalogIdentity) { title ->
            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.TopCenter) {
                BrowseTile(title, catalog, panel, Modifier.width(136.dp)) { open(title) }
            }
        }
    }
}

@Composable
internal fun genreOptions(titles: List<Title>): List<Pair<Int, String>> {
    val ids = remember(titles) { titles.flatMap(Title::genres).distinct() }
    return ids.mapNotNull { id -> browseGenres[id]?.let { id to stringResource(it) } }.sortedBy { it.second }
}

@Composable
internal fun BrowseNotice(label: Int, modifier: Modifier = Modifier) {
    Label(stringResource(label), 16, color = Muted,
        modifier = modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 14.dp))
}

@Composable
internal fun BrowseIssue(state: Discovery, panel: Color, setup: () -> Unit, manual: () -> Unit, retry: () -> Unit) {
    val message = state.message ?: return
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp)) {
        Label(stringResource(message), 16, color = Cream)
        Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            BrowseButton(R.string.retry, panel, Clay, action = retry)
            if (message == R.string.tmdb_invalid) BrowseButton(R.string.settings, panel, Clay, action = setup)
        }
        BrowseButton(R.string.manual, Color.Transparent, Clay, action = manual)
    }
}

@Composable
internal fun BrowseButton(
    label: Int, fill: Color, color: Color, modifier: Modifier = Modifier,
    enabled: Boolean = true, minimumHeight: Int = 48, action: () -> Unit,
) {
    Box(modifier.heightIn(min = minimumHeight.dp).clip(CircleShape).background(fill)
        .clickable(enabled = enabled, role = Role.Button, onClick = action).padding(horizontal = 16.dp, vertical = 9.dp),
        contentAlignment = Alignment.Center) {
        Label(stringResource(label), 15, color = color, bold = true, lines = 2)
    }
}

@Composable
private fun BrowsePullRefresh(panel: Color, onRefresh: () -> Unit, content: @Composable () -> Unit) {
    val threshold = with(LocalDensity.current) { 84.dp.toPx() }
    val refresh by rememberUpdatedState(onRefresh)
    var pull by remember(threshold) { mutableFloatStateOf(0f) }
    val scroll = remember(threshold) {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (source != NestedScrollSource.UserInput || available.y >= 0f || pull == 0f) return Offset.Zero
                val delta = maxOf(-pull, available.y)
                pull += delta
                return Offset(0f, delta)
            }

            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                if (source != NestedScrollSource.UserInput || available.y <= 0f) return Offset.Zero
                pull = minOf(threshold * 1.4f, pull + available.y)
                return Offset(0f, available.y)
            }

            override suspend fun onPreFling(available: Velocity): Velocity {
                if (pull == 0f) return Velocity.Zero
                val ready = pull >= threshold
                pull = 0f
                if (ready) refresh()
                return Velocity(0f, available.y)
            }
        }
    }
    val progress by animateFloatAsState((pull / threshold).coerceIn(0f, 1f),
        tween(if (pull == 0f) 220 else 50), label = "Refresh")
    Box(Modifier.fillMaxSize().nestedScroll(scroll)) {
        content()
        if (progress > 0f) Label(
            stringResource(if (pull >= threshold) TouchR.string.catalog_release_to_refresh else TouchR.string.catalog_pull_down),
            14, color = Clay, bold = true, modifier = Modifier.align(Alignment.TopCenter).graphicsLayer {
                alpha = progress
                translationY = threshold * (.55f * progress - .4f)
            }.background(panel, CircleShape).padding(horizontal = 16.dp, vertical = 10.dp),
        )
    }
}
