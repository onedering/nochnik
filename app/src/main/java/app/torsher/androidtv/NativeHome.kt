package app.torsher.androidtv

import android.content.res.Resources
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.testTag
import kotlinx.coroutines.launch
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import org.json.JSONObject

private val sections = linkedMapOf(
    "all" to R.string.touch_home, "movies" to R.string.nav_movies, "series" to R.string.nav_series,
    "library" to R.string.touch_library, "catalog" to R.string.nav_catalog,
)
private val shelfNames = mapOf(
    "continue" to R.string.catalog_continue_watching, "trending" to R.string.catalog_top_today,
    "trendingMovies" to R.string.catalog_top_movies_today, "trendingSeries" to R.string.catalog_top_series_today,
    "popularMovies" to R.string.catalog_popular_movies, "popularSeries" to R.string.catalog_popular_series,
    "russianSeries" to R.string.catalog_russian_series, "nowPlaying" to R.string.catalog_now_playing,
    "onTheAir" to R.string.catalog_on_the_air, "topRatedMovies" to R.string.catalog_top_rated_movies,
    "topRatedSeries" to R.string.catalog_top_rated_series, "newEpisodes" to R.string.catalog_new_episodes,
    "watchlist" to R.string.catalog_watch_later, "library" to R.string.catalog_my_library,
    "libraryRecent" to R.string.catalog_recently_added, "libraryRecentlyAdded" to R.string.catalog_recently_in_library,
    "libraryDownloading" to R.string.catalog_downloading,
    "libraryMovies" to R.string.nav_movies, "librarySeries" to R.string.nav_series,
    "themeSpace" to R.string.catalog_theme_space, "themeZombies" to R.string.catalog_theme_zombies,
    "themeVampires" to R.string.catalog_theme_vampires, "themeDetectives" to R.string.catalog_theme_detectives,
    "themeSpies" to R.string.catalog_theme_spies, "themeDisasters" to R.string.catalog_theme_disasters,
    "themeWar" to R.string.catalog_theme_war, "themeWesterns" to R.string.catalog_theme_westerns,
)

private fun JSONObject.fieldHome(key: String) = if (isNull(key)) "" else optString(key).trim()
internal fun JSONObject.homeId() = fieldHome("titleId").ifEmpty { fieldHome("id") }
internal fun JSONObject.homeName() = fieldHome("title").ifEmpty { fieldHome("originalTitle") }
private fun JSONObject.picture(vararg fields: String) =
    fields.firstNotNullOfOrNull { fieldHome(it).ifBlank { null } }.orEmpty()
private fun JSONObject.homeItems(field: String = "items"): List<JSONObject> {
    val array = optJSONArray(field) ?: return emptyList()
    return (0 until array.length()).mapNotNull { array.optJSONObject(it) }
}

internal data class HomeShelfData(val label: String, val kind: String, val cards: List<JSONObject>)

internal fun JSONObject.homeShelves(resources: Resources) = homeItems("rows").mapNotNull { row ->
    val kind = row.fieldHome("kind")
    if (kind in listOf("files","releases")) return@mapNotNull null
    val items = row.homeItems(if (kind == "episodes") "episodes" else "items")
        .filter { it.homeId().isNotBlank() }
    if (items.isEmpty()) return@mapNotNull null
    val title = row.fieldHome("title")
    val name = row.fieldHome("name").ifBlank {
        val label = shelfNames[title.substringAfterLast('.')] ?: shelfNames[row.fieldHome("id")]
        label?.let { resources.getString(it) }
            ?: title.takeIf { it.isNotBlank() && !it.startsWith("home.") }
            ?: resources.getString(R.string.catalog_collection)
    }
    HomeShelfData(name,kind,items)
}

@Composable
private fun JSONObject.captionHome(): String {
    val duration = optDouble("duration",0.0)
    val left = duration - optDouble("position",0.0)
    val episode = optInt("episode")
    return listOfNotNull(
        if (episode > 0) stringResource(R.string.catalog_episode_code, optInt("season"), episode) else null,
        when {
            optBoolean("next") -> stringResource(R.string.catalog_next_episode)
            left > 0 -> stringResource(R.string.catalog_minutes_left, kotlin.math.ceil(left / 60).toInt())
            else -> fieldHome("year").takeIf { it.isNotBlank() }
        }
    ).joinToString(" · ")
}

@Composable
fun Poster(api: NativeCatalog, card: JSONObject, open: (String) -> Unit) {
    HomeTile(api,card,false,open)
}

/** Reuse the screen's vertical list so offscreen rows don't start artwork requests. */
internal fun LazyListScope.posterRows(
    width: Dp, section: String, cards: List<JSONObject>, api: NativeCatalog, open: (String) -> Unit,
) {
    val gap = 12.dp
    val columns = ((width - ScreenInset * 2 + gap) / (112.dp + gap)).toInt().coerceAtLeast(1)
    items(cards.chunked(columns), key = { "posters:$section:${it.first().getString("id")}" }) { row ->
        Row(Modifier.fillMaxWidth().padding(horizontal = ScreenInset),
            horizontalArrangement = Arrangement.spacedBy(gap)) {
            row.forEach { card -> HomeTile(api, card, false, open, Modifier.weight(1f)) }
            repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
        }
    }
}

@Composable
private fun HomeTile(api: NativeCatalog, card: JSONObject, wide: Boolean, open: (String) -> Unit,
                     modifier: Modifier = Modifier) {
    val path = if (wide) card.picture("image","backdrop","poster") else card.picture("poster","image","backdrop")
    Column(modifier.width(if (wide) 218.dp else 136.dp)
        .clip(RoundedCornerShape(12.dp)).clickable(role = Role.Button) { open(card.homeId()) }) {
        Box(Modifier.fillMaxWidth().aspectRatio(if (wide) 16f/9 else 2f/3)
            .clip(RoundedCornerShape(12.dp)).background(Palette.surface)) {
            if (path.isNotBlank()) Art(api,path,Modifier.fillMaxSize())
            else Label(card.homeName(),14,color = Palette.muted,bold = true,modifier = Modifier.padding(12.dp),lines = 4)
            val rating = card.optJSONArray("posterRatings")?.optJSONObject(0)
            if (!wide && rating != null && rating.optDouble("value",0.0)>0) {
                Label(rating.fieldHome("source").uppercase()+" "+rating.fieldHome("value"),11,color = Palette.accentFill,bold = true,
                    modifier = Modifier.align(Alignment.BottomStart).padding(7.dp).background(Color(0xD9000000),RoundedCornerShape(8.dp))
                        .padding(horizontal=7.dp,vertical=3.dp),lines = 1)
            }
            val duration = card.optDouble("duration",0.0)
            if (wide && duration>0 && !card.optBoolean("next")) {
                val share = (card.optDouble("position",0.0)/duration).toFloat().coerceIn(0f,1f)
                Box(Modifier.align(Alignment.BottomStart).fillMaxWidth().height(4.dp).background(Color(0x77FFFFFF))) {
                    Box(Modifier.fillMaxWidth(share).fillMaxHeight().background(Palette.accentFill))
                }
            }
        }
        Label(card.homeName(),14,bold = true,modifier = Modifier.padding(top=7.dp),lines = if (wide) 1 else 2)
        val info = card.captionHome()
        if (info.isNotEmpty()) Label(info,12,color = Palette.muted,bold = false,modifier = Modifier.padding(top=2.dp),lines = 1)
    }
}

@Composable
private fun HeroHome(api: NativeCatalog, page: NativeCatalog.Home, card: JSONObject, open: (String) -> Unit) {
    val id = card.homeId()
    var hero by remember(api, page, id) { mutableStateOf(page.hero?.takeIf { it.id == id }) }
    LaunchedEffect(api, page, id) {
        if (hero != null) return@LaunchedEffect
        try {
            val details = api.title(id, page.viewer)
            hero = NativeCatalog.Hero(id, details.picture("backdrop", "image", "poster"), details.fieldHome("overview"))
            page.hero = hero
        }
        catch (e: CancellationException) { throw e }
        catch (_: Exception) { /* The original poster still opens its title. */ }
    }
    val path = hero?.picture.orEmpty().ifBlank { card.picture("backdrop","image","poster") }
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val heroHeight = if (maxWidth>650.dp) 318.dp else 344.dp
        Box(Modifier.fillMaxWidth().height(heroHeight).clickable(role=Role.Button) { open(id) }) {
            if (path.isNotBlank()) Art(api,path,Modifier.fillMaxSize())
            val fade = Brush.verticalGradient(
                0f to Palette.bg.copy(alpha = 0f), .3f to Palette.bg.copy(alpha = .8f), 1f to Palette.bg)
            Box(Modifier.align(Alignment.BottomStart).fillMaxWidth().background(fade).padding(top=96.dp)) {
                Column(Modifier.widthIn(max=550.dp).padding(horizontal=18.dp,vertical=14.dp)) {
                    Label(card.homeName(),26,bold = true,lines=2)
                    val description=hero?.overview.orEmpty().ifBlank { card.fieldHome("overview") }
                    if (description.isNotEmpty()) Label(description,14,modifier = Modifier.padding(top=6.dp),lines = 2)
                    Label(stringResource(R.string.catalog_details),15,color = Palette.accentInk,bold = true,modifier = Modifier.padding(top=14.dp)
                        .background(Palette.accentFill,RoundedCornerShape(24.dp)).padding(horizontal=26.dp,vertical=11.dp),lines = 1)
                }
            }
        }
    }
}

@Composable
private fun HomeAction(text:String, action:()->Unit) {
    Box(Modifier.clip(RoundedCornerShape(24.dp)).background(Palette.surface)
        .clickable(role=Role.Button,onClick=action).heightIn(min=48.dp).padding(horizontal=18.dp),
        contentAlignment=Alignment.Center) { Label(text,14,color = Gold,bold = true) }
}

@Composable
private fun StatusHome(message:String, retry:(()->Unit)?=null, fallback:(()->Unit)?=null) {
    Column(Modifier.fillMaxWidth().padding(24.dp),horizontalAlignment=Alignment.CenterHorizontally,
        verticalArrangement=Arrangement.spacedBy(14.dp)) {
        Label(message,16,color = Palette.muted)
        if (retry!=null) HomeAction(stringResource(R.string.catalog_retry),retry)
        if (fallback!=null) HomeAction(stringResource(R.string.catalog_open_showcase),fallback)
    }
}

@Composable
private fun HomeShelf(shelf: HomeShelfData, api: NativeCatalog, open: (String) -> Unit) {
    Column {
        Label(shelf.label,19,bold = true,modifier = Modifier.padding(horizontal=16.dp,vertical=10.dp))
        LazyRow(horizontalArrangement=Arrangement.spacedBy(12.dp),contentPadding=PaddingValues(horizontal=16.dp)) {
            items(shelf.cards) { card -> HomeTile(api,card,shelf.kind=="continue" || shelf.kind=="episodes",open) }
        }
    }
}

@Composable
private fun ExtraShelf(
    api: NativeCatalog, home: NativeCatalog.Home, topic: HomeTopic, existing: Set<String>, open: (String) -> Unit,
) {
    val cards by produceState<List<JSONObject>?>(null, home, topic) {
        value = try {
            home.extras.load(topic, existing) {
                api.grid(null, topic.type, previous = home.viewer, genre = topic.genre).items
            }
        } catch (_: CancellationException) {
            currentCoroutineContext().ensureActive()
            emptyList()
        } catch (_: Exception) {
            // The server's existing rows remain usable when an optional collection fails.
            emptyList()
        }
    }
    val row = cards
    val label = topic.label(LocalResources.current)
    if (row == null) {
        Column {
            Label(label, 19, bold = true, modifier = Modifier.padding(horizontal=16.dp,vertical=10.dp))
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                repeat(5) { Spacer(Modifier.size(136.dp, 204.dp).background(Palette.surface, RoundedCornerShape(12.dp))) }
            }
        }
    } else if (row.isNotEmpty()) HomeShelf(HomeShelfData(label, "posters", row), api, open)
}

@Composable
private fun RowsHome(
    api: NativeCatalog, mode: String, open: (String) -> Unit, refresh: Int, resume: Int, fallback: () -> Unit,
    seed: Long, round: Int,
) {
    var attempt by remember(api, mode, refresh) { mutableIntStateOf(0) }
    var page by remember(api, mode, refresh, attempt) { mutableStateOf<NativeCatalog.Home?>(null) }
    var failed by remember(api, mode, refresh, attempt) { mutableStateOf(false) }
    val latestResume by rememberUpdatedState(resume)
    LaunchedEffect(api, mode, refresh, attempt) {
        suspend fun load(fresh: Boolean = false) {
            try {
                page = api.home(mode, fresh = fresh)
                failed = false
            } catch (e: Exception) {
                // A live screen needs a retry action when its rows were invalidated.
                currentCoroutineContext().ensureActive()
                if (!e.isTemporaryMineFailure()) page = null
                failed = page == null
            }
        }
        var handled = latestResume
        load(fresh = attempt > 0)
        // Consume a signal even when the previous load was still in progress at resume.
        snapshotFlow { latestResume }.collect { signal ->
            if (handled != signal) {
                handled = signal
                val issue = page?.payload?.fieldHome("catalogError").orEmpty()
                load(fresh = issue.isNotEmpty() && issue != "notConfigured")
            }
        }
    }
    val current = page
    val resources = LocalResources.current
    val loaded = remember(current, LocalConfiguration.current) { current?.payload?.homeShelves(resources) }
    val catalogError = current?.payload?.fieldHome("catalogError").orEmpty()
    val topics = remember(current, mode) {
        val hasCatalog = loaded.orEmpty().any { it.kind == "top10" || it.kind == "posters" }
        if (catalogError.isEmpty() && hasCatalog) homeTopics(mode, seed, round).take(3) else emptyList()
    }
    val existing = remember(current) { loaded.orEmpty().flatMap { it.cards }.mapTo(mutableSetOf()) { it.homeId() } }
    val library = remember(current, mode) {
        if (mode == "library") loaded.orEmpty().filter { it.kind == "posters" }.flatMap { it.cards }
            .distinctBy { it.homeId() }.shuffled(kotlin.random.Random(seed + round)).take(12) else emptyList()
    }
    when {
        failed -> StatusHome(stringResource(R.string.catalog_section_failed),{attempt++},fallback)
        current==null || loaded==null -> StatusHome(stringResource(R.string.catalog_loading_collections))
        loaded.isEmpty() && catalogError.isEmpty() -> StatusHome(stringResource(R.string.catalog_section_empty),fallback=fallback)
        else -> LazyColumn(Modifier.fillMaxSize(),contentPadding=PaddingValues(bottom=32.dp),
            verticalArrangement=Arrangement.spacedBy(18.dp)) {
            val candidates = loaded.firstOrNull { it.kind=="top10" || it.kind=="posters" }?.cards
            val hero = candidates?.get(round % candidates.size)
            if(hero!=null && mode!="library") item { HeroHome(api,current,hero,open) }
            loaded.forEachIndexed { index, shelf ->
                item { HomeShelf(shelf, api, open) }
                if (index == minOf(1, loaded.lastIndex) && library.size >= 4) item {
                    HomeShelf(HomeShelfData(stringResource(R.string.catalog_from_library), "posters", library), api, open)
                }
                topics.forEachIndexed { position, topic ->
                    if (index == minOf(position * 2, loaded.lastIndex)) item(key = "mix:${topic.genre}") {
                        ExtraShelf(api, current, topic, existing, open)
                    }
                }
            }
            if (catalogError.isNotEmpty()) item {
                if (catalogError == "notConfigured") StatusHome(stringResource(R.string.catalog_not_configured), fallback=fallback)
                else StatusHome(stringResource(R.string.catalog_unavailable), { attempt++ }, fallback)
            }
            if (mode=="library") item {
                Box(Modifier.padding(horizontal=16.dp)) { HomeAction(stringResource(R.string.catalog_all_library_files),fallback) }
            }
        }
    }
}

@Composable
private fun GridHome(api:NativeCatalog,search:Boolean,open:(String)->Unit,refresh:Int,fallback:()->Unit) {
    var text by rememberSaveable { mutableStateOf("") }
    var type by rememberSaveable { mutableStateOf("movies") }
    var genre by rememberSaveable { mutableStateOf<String?>(null) }
    val query=text.trim()
    val focus=LocalFocusManager.current
    if(search){
        val keyboard = LocalSoftwareKeyboardController.current
        val input = LocalInputModeManager.current
        BasicTextField(
            value=text,onValueChange={text=it},singleLine=true,
            modifier=Modifier.fillMaxWidth().padding(16.dp).clip(RoundedCornerShape(CardRadius))
                .background(Palette.surface).padding(horizontal=16.dp,vertical=14.dp),
            textStyle=TextStyle(color=Palette.text,fontSize=17.sp),
            cursorBrush=SolidColor(Gold),keyboardOptions=KeyboardOptions(imeAction=ImeAction.Search),
            keyboardActions=KeyboardActions(onSearch={
                keyboard?.hide()
                if (input.inputMode != InputMode.Keyboard || !focus.moveFocus(FocusDirection.Down)) {
                    focus.clearFocus(force = true)
                }
            }),
            decorationBox={ field ->
                Row(verticalAlignment=Alignment.CenterVertically) {
                    Box(Modifier.weight(1f)) {
                        if(text.isEmpty()) Label(stringResource(R.string.catalog_movies_and_series),16,color = Palette.muted,lines=1)
                        field()
                    }
                    if(text.isNotEmpty()) Label(stringResource(R.string.catalog_clear_search),13,color = Gold,bold = true,modifier = Modifier.clickable { text="" })
                }
            })
    } else {
        val resources = LocalResources.current
        val allGenres = stringResource(R.string.catalog_all_genres)
        val topics = remember(type) { homeTopics(type, 0L) }
            .map { it.genre to it.label(resources) }.sortedBy { it.second }
        LazyRow(horizontalArrangement=Arrangement.spacedBy(8.dp), contentPadding=PaddingValues(12.dp),
            verticalAlignment = Alignment.CenterVertically) {
            items(listOf("movies" to R.string.nav_movies, "series" to R.string.nav_series)) { (value,name) ->
                Label(stringResource(name),15,color = if(type==value) Palette.accentInk else Palette.text,bold = true,modifier = Modifier
                    .clip(RoundedCornerShape(24.dp)).background(if(type==value) Palette.accentFill else Palette.surface)
                    .clickable { if (type != value) { type=value; genre=null } }.padding(horizontal=18.dp,vertical=12.dp))
            }
            items(listOf("" to allGenres) + topics) { (id, label) ->
                val value = id.ifEmpty { null }
                Label(label, 14, color = if (genre == value) Gold else Palette.text,
                    bold = genre == value, modifier = Modifier.clip(RoundedCornerShape(18.dp))
                        .semantics { selected = genre == value }
                        .clickable(role = Role.Button) { genre = value }
                        .padding(horizontal = 12.dp, vertical = 15.dp))
            }
        }
    }
    val emptySearch=search&&query.isBlank()
    if(emptySearch) Label(stringResource(R.string.catalog_trending),19,bold = true,modifier = Modifier.padding(start=16.dp,bottom=12.dp))
    var viewer by remember(api, search, refresh) { mutableStateOf<NativeCatalog.Viewer?>(null) }
    key(api,query,type,genre,refresh) {
        var cards by remember { mutableStateOf(emptyList<JSONObject>()) }
        var page by remember { mutableIntStateOf(1) }
        var pages by remember { mutableIntStateOf(1) }
        var retry by remember { mutableIntStateOf(0) }
        var loading by remember { mutableStateOf(true) }
        var failed by remember { mutableStateOf(false) }
        val state=rememberLazyGridState()
        LaunchedEffect(page,retry) {
            loading=true
            failed=false
            try {
                if (search && !emptySearch) delay(330)
                val batch = api.grid(if (search) query else null, type, page, viewer, genre = genre)
                viewer = batch.viewer
                pages = batch.pages
                cards=(cards+batch.items).filter { it.homeId().isNotBlank() }.distinctBy { it.homeId() }
            } catch (_: CancellationException) {
                currentCoroutineContext().ensureActive()
                viewer = null
                failed = true
            }
            catch(e:Exception) {
                if (!e.isTemporaryMineFailure()) {
                    cards = emptyList()
                    viewer = null
                }
                failed=true
            }
            finally { loading=false }
        }
        when {
            cards.isEmpty()&&failed -> StatusHome(stringResource(R.string.catalog_load_failed),{page=1;retry++},fallback)
            cards.isEmpty()&&loading -> StatusHome(stringResource(if(search&&!emptySearch) R.string.catalog_searching else R.string.catalog_loading))
            cards.isEmpty() -> StatusHome(stringResource(R.string.catalog_no_results))
            else -> LazyVerticalGrid(columns=GridCells.Adaptive(112.dp),state=state,
                modifier=Modifier.fillMaxSize(),contentPadding=PaddingValues(14.dp),
                horizontalArrangement=Arrangement.spacedBy(10.dp),verticalArrangement=Arrangement.spacedBy(16.dp)) {
                items(cards,key={it.homeId()}) { card ->
                    Box(Modifier.fillMaxWidth(),contentAlignment=Alignment.TopCenter) {
                        Poster(api,card) { focus.clearFocus();open(it) }
                    }
                }
                if (!search&&(loading||failed||page<pages)) item(span={androidx.compose.foundation.lazy.grid.GridItemSpan(maxLineSpan)}) {
                    Box(Modifier.fillMaxWidth(),contentAlignment=Alignment.Center) {
                        when {
                            failed -> HomeAction(stringResource(R.string.catalog_retry)) { retry++ }
                            loading -> Label(stringResource(R.string.catalog_loading),15,color = Palette.muted)
                            else -> HomeAction(stringResource(R.string.catalog_show_more)) { page++ }
                        }
                    }
                }
            }
        }
    }
}

internal fun homeScreenKey(mode: String) = if (mode in sections) "home" else mode

@Composable
internal fun NativeHome(
    api: NativeCatalog, mode: String, change: (String) -> Unit, open: (String) -> Unit,
    refresh: Int = 0, resume: Int = 0, mix: HomeMix = remember(api) { HomeMix(api) }, fallback: () -> Unit,
) {
    val tabs = remember { sections.keys.toList() }
    val index = tabs.indexOf(mode)
    val latestChange by rememberUpdatedState(change)
    Column(Modifier.fillMaxSize().background(Palette.bg)) {
        if (index < 0) {
            GridHome(api, true, open, refresh, fallback)
            return@Column
        }
        // NativeScreens owns the route. Returning from another bottom tab must
        // start on that route, without restoring and loading a stale page first.
        val pager = remember { PagerState(currentPage = index) { tabs.size } }
        val state = rememberLazyListState()
        LaunchedEffect(index) {
            val item = state.layoutInfo.visibleItemsInfo.firstOrNull { it.index == index }
            if (item == null || item.offset < 0 || item.offset + item.size > state.layoutInfo.viewportEndOffset)
                state.animateScrollToItem((index - 1).coerceAtLeast(0))
        }
        LaunchedEffect(pager, index) {
            // A new drag can interrupt a tap animation. Keep observing the final page.
            if (pager.currentPage != index || pager.currentPageOffsetFraction != 0f) {
                launch { pager.animateScrollToPage(index, animationSpec = tween(EnterMillis)) }.join()
            }
            snapshotFlow { if (pager.isScrollInProgress) null else pager.settledPage }.collect { page ->
                if (page != null && page != index) latestChange(tabs[page])
            }
        }
        LazyRow(state = state, modifier = Modifier.fillMaxWidth(), contentPadding = PaddingValues(horizontal = 6.dp),
            horizontalArrangement = Arrangement.SpaceEvenly) {
            items(tabs.size) { position ->
                val id = tabs[position]
                val active = id == mode
                Column(Modifier.semantics { selected = active }.clickable(role = Role.Tab) {
                    if (active) mix.shuffle(id) else change(id)
                }
                    .padding(horizontal = 9.dp, vertical = 6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Label(stringResource(sections.getValue(id)), 15, color = if (active) Palette.text else Palette.muted, bold = true,
                        modifier = Modifier.padding(vertical = 8.dp), lines = 1)
                    Box(Modifier.width(32.dp).height(3.dp).graphicsLayer {
                        val distance = kotlin.math.abs(pager.currentPage - position + pager.currentPageOffsetFraction)
                        alpha = (1f - distance).coerceIn(0f, 1f)
                        scaleX = 0.5f + alpha * 0.5f
                    }.background(Gold, RoundedCornerShape(3.dp)))
                }
            }
        }
        HorizontalPager(
            state = pager, modifier = Modifier.fillMaxSize().testTag("home-pager"), key = { tabs[it] },
        ) { position ->
            val section = tabs[position]
            val round = mix.round(section)
            PullToShuffle({ mix.shuffle(section) }) {
                if (section == "catalog") GridHome(api, false, open, refresh + round, fallback)
                else key(round) { RowsHome(api, section, open, refresh, resume, fallback, mix.seed, round) }
            }
        }
    }
}
