package app.nochnik

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import app.torsher.androidtv.RecommendationTitle
import app.torsher.androidtv.rankRecommendations
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import app.torsher.androidtv.Label
import app.torsher.androidtv.PickCarousel
import app.torsher.androidtv.R as TouchR
import java.util.Calendar
import kotlin.random.Random

internal enum class PickFormat(val label: Int) {
    Movies(R.string.movies),
    Shows(R.string.shows),
    AnimatedFilms(TouchR.string.pick_cartoons),
    AnimatedShows(TouchR.string.pick_cartoon_series),
    Anime(TouchR.string.pick_anime);

    fun includes(title: Title) = when (this) {
        Movies -> !title.tv
        Shows -> title.tv
        AnimatedFilms -> !title.tv && 16 in title.genres
        AnimatedShows -> title.tv && 16 in title.genres
        Anime -> 16 in title.genres && title.originalLanguage == "ja"
    }
}

internal fun matchingPicks(titles: List<Title>, format: PickFormat, genre: Int, decade: Int, rating: Int): List<Title> =
    titles.filter { title ->
        format.includes(title) && (genre == 0 || genre in title.genres) &&
            (decade == 0 || title.year.toIntOrNull()?.let { it in decade..(decade + 9) } == true) &&
            title.rating >= rating
    }

private class PickDeck(seed: Long = Random.nextLong(), position: Long = 0L) {
    var seed by mutableLongStateOf(seed)
        private set
    var position by mutableLongStateOf(position)
        private set
    var returning by mutableStateOf(false)
        private set

    fun next() {
        returning = false
        position++
    }

    fun previous() {
        if (position == 0L) return
        returning = true
        position--
    }

    fun reset() {
        returning = false
        position = 0L
        seed = Random.nextLong()
    }

    companion object {
        val Saver = listSaver<PickDeck, Long>(
            save = { listOf(it.seed, it.position) },
            restore = { PickDeck(it[0], it[1]) },
        )
    }
}

@Composable
private fun pickOrder(titles: List<Title>, seed: Long) = remember(titles, seed) {
    titles.distinctBy(Title::catalogIdentity).sortedBy(Title::catalogIdentity).shuffled(Random(seed))
}

@Composable
internal fun PickCard(titles: List<Title>, catalog: TmdbCatalog?, open: (Title) -> Unit) {
    val deck = rememberSaveable(saver = PickDeck.Saver) { PickDeck() }
    val picks = pickOrder(titles, deck.seed)
    if (picks.isEmpty()) return
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (picks.size > 1) BrowseButton(R.string.next_pick, Clay, Ink, Modifier.fillMaxWidth(), action = deck::next)
        NightPickCarousel(picks, catalog, panelColor(false), deck, Modifier.fillMaxWidth().height(354.dp),
            openLabel = R.string.sources, open = open)
    }
}

/** Match locally. TMDB vote averages are not viewer ratings. */
internal fun suggestions(watched: List<Title>, candidates: List<Title>): List<Pair<Int, List<Title>>> {
    if (watched.isEmpty()) return emptyList()
    fun Title.asInterest() = RecommendationTitle(
        catalogIdentity(), if (tv) "tv" else "movie", genres.map { it.toString() }.toSet(),
    )
    val indexed = candidates.associateBy(Title::catalogIdentity)
    val ranked = rankRecommendations(watched.map { it.asInterest() }, candidates.map { it.asInterest() })
    return listOf(TouchR.string.pick_recent to ranked.recent, TouchR.string.pick_for_you to ranked.all)
        .map { (label, items) -> label to items.mapNotNull { indexed[it.id] } }
        .filter { it.second.isNotEmpty() }
}

@Composable
internal fun NightPicker(state: Discovery, library: NightLibrary, panel: Color, open: (Title) -> Unit, setup: () -> Unit, manual: () -> Unit) {
    val deck = rememberSaveable(saver = PickDeck.Saver) { PickDeck() }
    var formatIndex by rememberSaveable { mutableIntStateOf(PickFormat.Movies.ordinal) }
    var genre by rememberSaveable { mutableIntStateOf(0) }
    var decade by rememberSaveable { mutableIntStateOf(0) }
    var rating by rememberSaveable { mutableIntStateOf(0) }
    val format = PickFormat.entries[formatIndex]
    val available = remember(state.weekly, format) { state.weekly.filter(format::includes) }
    val genres = genreOptions(available)
    val selectedGenre = genre.takeIf { genres.any { (value, _) -> value == it } } ?: 0
    val matches = remember(state.weekly, format, selectedGenre, decade, rating) {
        matchingPicks(state.weekly, format, selectedGenre, decade, rating)
    }
    val picks = pickOrder(matches, deck.seed)
    val controls: @Composable (Modifier) -> Unit = { modifier ->
        Column(modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Label(stringResource(R.string.picks), 23, color = Cream, bold = true,
                    modifier = Modifier.weight(1f).semantics { heading() })
                BrowseButton(TouchR.string.pick_reset, Color.Transparent, Clay) {
                    formatIndex = PickFormat.Movies.ordinal
                    genre = 0
                    decade = 0
                    rating = 0
                    deck.reset()
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                val formats = PickFormat.entries.map { it.ordinal to stringResource(it.label) }
                PickFilter(TouchR.string.pick_format, formats, formatIndex, panel, Modifier.weight(1f)) {
                    if (formatIndex != it) {
                        formatIndex = it
                        genre = 0
                        deck.reset()
                    }
                }
                PickFilter(TouchR.string.pick_genre, listOf(0 to stringResource(TouchR.string.pick_any)) + genres,
                    selectedGenre, panel, Modifier.weight(1f)) {
                    if (selectedGenre != it) { genre = it; deck.reset() }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                val current = remember { Calendar.getInstance()[Calendar.YEAR] / 10 * 10 }
                val decades = listOf(0 to stringResource(TouchR.string.pick_all_years)) +
                    (0..7).map { current - 10 * it }.map { it to stringResource(TouchR.string.pick_decade, it) }
                val ratings = listOf(0 to stringResource(TouchR.string.pick_any)) +
                    (6..8).map { it to stringResource(TouchR.string.pick_min_rating, it) }
                PickFilter(TouchR.string.pick_years, decades, decade, panel, Modifier.weight(1f)) {
                    if (decade != it) { decade = it; deck.reset() }
                }
                PickFilter(TouchR.string.pick_rating, ratings, rating, panel, Modifier.weight(1f)) {
                    if (rating != it) { rating = it; deck.reset() }
                }
            }
            val enabled = picks.size > 1
            val label = when {
                state.busy && picks.isEmpty() -> TouchR.string.pick_searching_catalog
                picks.isEmpty() -> TouchR.string.pick_random
                else -> R.string.next_pick
            }
            BrowseButton(label, if (enabled) Clay else panel, if (enabled) Ink else Muted, Modifier.fillMaxWidth(),
                enabled = enabled, minimumHeight = 52, action = deck::next)
            if (state.message != null) BrowseIssue(state, panel, setup, manual, state::refresh)
        }
    }
    val recommendation: @Composable (Modifier) -> Unit = { modifier ->
        if (picks.isEmpty()) {
            Box(modifier.clip(Shape).background(panel), contentAlignment = Alignment.Center) {
                BrowseNotice(if (state.busy) R.string.loading else TouchR.string.pick_no_results)
            }
        } else {
            NightPickCarousel(picks, state.catalog, panel, deck, modifier, open = open)
        }
    }
    val history = library.watched
    val shelves = remember(history, state.weekly) { suggestions(history, state.weekly) }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val columns = (maxWidth / 118.dp).toInt().coerceIn(2, 8)
        LazyColumn(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally,
            contentPadding = PaddingValues(vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            item("selection") {
                BoxWithConstraints(Modifier.widthIn(max = 1100.dp).fillMaxWidth().fillParentMaxHeight()
                    .padding(horizontal = 16.dp)) {
                    val controlHeight = maxHeight * .64f
                    if (maxWidth >= 620.dp && maxWidth > maxHeight) {
                        Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                            controls(Modifier.weight(.9f))
                            recommendation(Modifier.weight(1.1f).fillMaxHeight())
                        }
                    } else {
                        Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            controls(Modifier.fillMaxWidth().heightIn(max = controlHeight))
                            recommendation(Modifier.weight(1f).fillMaxWidth())
                        }
                    }
                }
            }
            for ((label, titles) in shelves) {
                item("heading:$label") {
                    Label(stringResource(label), 20, color = Cream, bold = true,
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp).semantics { heading() })
                }
                for (line in titles.chunked(columns)) item("row:$label:${line.first().catalogIdentity()}") {
                    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        for (title in line) BrowseTile(title, state.catalog, panel, Modifier.weight(1f)) { open(title) }
                        repeat(columns - line.size) { Spacer(Modifier.weight(1f)) }
                    }
                }
            }
        }
    }
}

@Composable
private fun NightPickCarousel(
    picks: List<Title>, catalog: TmdbCatalog?, panel: Color, deck: PickDeck,
    modifier: Modifier, openLabel: Int? = null, open: (Title) -> Unit,
) {
    val pick = picks[(deck.position % picks.size).toInt()]
    Box(modifier.clip(RoundedCornerShape(20.dp)).background(panel)) {
        PickCarousel(
            pick = pick, enabled = picks.size > 1, canGoBack = deck.position > 0,
            returning = deck.returning, next = deck::next, previous = deck::previous, identity = Title::catalogIdentity,
        ) { title ->
            val kind = stringResource(if (title.tv) R.string.series else R.string.movie)
            val score = if (title.rating > 0) "TMDB " + browseScore(title.rating) else ""
            val meta = listOf(title.year, kind, score).filter(String::isNotBlank).joinToString(" · ")
            Box(Modifier.fillMaxSize().testTag("night-pick-card").clickable(
                role = Role.Button, onClickLabel = stringResource(TouchR.string.catalog_details),
            ) {
                if (title.catalogIdentity() == pick.catalogIdentity()) open(title)
            }) {
                PosterArtwork(catalog, title.backdrop ?: title.poster, Modifier.matchParentSize(), panel,
                    alignment = Alignment.TopCenter, wide = title.backdrop != null)
                Box(Modifier.matchParentSize().background(Brush.verticalGradient(
                    0f to Color.Transparent, .48f to Color.Black.copy(alpha = .30f), 1f to Color(0xFA050608),
                )))
                Column(Modifier.align(Alignment.BottomStart).fillMaxWidth().padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Label(title.name, 22, bold = true, lines = 2, color = Cream)
                    Label(meta, 14, color = Clay, lines = 1)
                    if (title.description.isNotBlank()) Label(title.description, 14, lines = 2, color = Cream)
                    if (openLabel != null) Label(stringResource(openLabel), 14, lines = 1, color = Cream)
                }
            }
        }
    }
}

@Composable
private fun PickFilter(
    label: Int, options: List<Pair<Int, String>>, selected: Int,
    panel: Color, modifier: Modifier, change: (Int) -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    Row(modifier.clip(RoundedCornerShape(14.dp)).background(panel)
        .clickable(role = Role.Button) { expanded = true }.padding(12.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Label(stringResource(label), 12, color = Muted, lines = 1)
            Label(options.firstOrNull { it.first == selected }?.second ?: options.first().second,
                15, color = Cream, bold = true, lines = 1)
        }
        Label("+", 20, color = Clay)
    }
    if (expanded) Dialog(onDismissRequest = { expanded = false }) {
        Column(Modifier.widthIn(max = 440.dp).fillMaxWidth().clip(RoundedCornerShape(20.dp))
            .background(panel).verticalScroll(rememberScrollState()).selectableGroup().padding(16.dp)) {
            Label(stringResource(label), 19, color = Cream, bold = true,
                modifier = Modifier.padding(8.dp).semantics { heading() })
            for ((id, option) in options) {
                Row(Modifier.fillMaxWidth().heightIn(min = 48.dp)
                    .selectable(selected == id, role = Role.RadioButton) { expanded = false; change(id) }
                    .padding(horizontal = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Label(option, 16, color = if (selected == id) Clay else Cream, modifier = Modifier.weight(1f))
                    if (id == selected) Label("✓", 18, color = Clay)
                }
            }
        }
    }
}
