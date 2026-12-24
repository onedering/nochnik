package app.torsher.androidtv

import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject
import java.util.Calendar

private val discoverPanel get() = Palette.surface
private val discoverMuted get() = Palette.muted
internal val titleKey = Regex("[A-Za-z0-9_][A-Za-z0-9_.:-]{0,255}")
private val formats = listOf(
    "movies" to R.string.nav_movies, "series" to R.string.nav_series, "cartoons" to R.string.pick_cartoons,
    "cartoonSeries" to R.string.pick_cartoon_series, "anime" to R.string.pick_anime
)
private val decades = List(8) { i ->
    Calendar.getInstance()[Calendar.YEAR] / 10 * 10 - 10 * i
}
internal fun JSONObject.valueOfField(key: String) = if (isNull(key)) "" else optString(key).trim()
internal fun JSONObject?.objects(key: String = "items"): List<JSONObject> {
    val data = this?.optJSONArray(key) ?: return emptyList()
    return (0 until data.length()).mapNotNull { data.optJSONObject(it) }
}

internal fun JSONObject?.choices(key: String = "items") = objects(key)
    .filter { titleKey.matches(it.valueOfField("id")) && it.valueOfField("title").isNotBlank() }
    .distinctBy { it.optString("id") }

internal suspend fun optionalData(load: suspend () -> JSONObject): JSONObject? = try {
    load()
} catch (e: CancellationException) {
    throw e
} catch (e: Exception) {
    if (e is NativeCatalog.Failure && e.sessionChanged) throw e
    null
}

internal data class DiscoveryPick(
    val card: JSONObject,
    val info: JSONObject?,
    private val initialImage: String? = null,
) {
    val id get() = card.getString("id")
    fun field(key: String) = info?.valueOfField(key).orEmpty().ifBlank { card.valueOfField(key) }
    val image get() = initialImage ?: field("backdrop").ifBlank { field("poster") }
}

internal suspend fun NativeCatalog.randomPick(params: Map<String, String>, previous: String) =
    randomPicks(params, previous, emptySet(), 1).firstOrNull()

/** Reuse the current response. A short page must not trigger background catalog requests. */
private suspend fun NativeCatalog.randomPicks(
    params: Map<String, String>, previous: String, recent: Set<String>, count: Int = 3,
): List<DiscoveryPick> {
    suspend fun page(n: Int) = get("/api/catalog/discover", params + mapOf(
        "sort" to "popularity", "page" to n.toString()
    ))
    val first = page(1)
    val number = if (previous.isEmpty()) 1 else (1..first.optInt("totalPages", 1).coerceIn(1, 20)).random()
    val batch = if (number > 1) optionalData { page(number) }.choices() else emptyList()
    val firstPage = first.choices()
    fun List<JSONObject>.fresh() = filterNot {
        val id = it.getString("id")
        id == previous || id in recent
    }.randomOrNull()
    val choice = batch.fresh() ?: firstPage.fresh()
        ?: (batch + firstPage).filterNot { it.getString("id") == previous }.randomOrNull()
        ?: firstPage.randomOrNull() ?: return emptyList()
    val firstPick = DiscoveryPick(choice, null)
    if (count == 1) return listOf(firstPick)
    val extra = (batch + firstPage).distinctBy { it.getString("id") }.filter {
        val id = it.getString("id")
        id != firstPick.id && id != previous && id !in recent
    }.shuffled().take(count - 1)
    return listOf(firstPick) + extra.map { DiscoveryPick(it, null) }
}

@Composable
private fun PickResult(api: NativeCatalog, pick: DiscoveryPick, open: (String) -> Unit) {
    val card = pick.card
    val info = pick.info
    val image = pick.image
    val score = (info.objects("ratings") + card.objects("ratings") + card.objects("posterRatings"))
        .firstOrNull { it.optString("source").equals("tmdb", true) }?.valueOfField("value")
    val kind = stringResource(if (pick.field("kind") == "movie") R.string.pick_movie else R.string.pick_series)
    val meta = listOf(pick.field("year"), kind,
        if (score.isNullOrBlank()) "" else "TMDB $score").filter(String::isNotBlank).joinToString(" · ")
    Box(Modifier.fillMaxSize().clip(RoundedCornerShape(20.dp)).background(Palette.surface)
        .clickable(role = Role.Button) { open(card.getString("id")) }) {
        if (image.isNotBlank()) Art(api, image, Modifier.fillMaxSize())
        Box(Modifier.matchParentSize().background(Brush.verticalGradient(
            0f to Color.Transparent, 0.48f to Color.Black.copy(alpha = .30f), 1f to Color(0xFA050608)
        )))
        Column(Modifier.align(Alignment.BottomStart).fillMaxWidth().padding(16.dp)
            .animateContentSize(tween(EnterMillis), alignment = Alignment.BottomStart),
            verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Label(pick.field("title"), 22, bold = true, lines = 2, color = Color.White)
            Label(meta, 14, color = Palette.accentFill, lines = 1)
            val summary = pick.field("overview")
            if (summary.isNotBlank()) Label(summary, 14, lines = 2, color = Color.White)
        }
    }
}

@Composable
private fun PickControl(title: String, options: List<Pair<String, String>>, selected: String,
                        modifier: Modifier, change: (String) -> Unit) {
    var expanded by remember(options) { mutableStateOf(false) }
    Column(modifier.clip(RoundedCornerShape(14.dp)).background(discoverPanel)) {
        Row(Modifier.fillMaxWidth().clickable(role = Role.Button) { expanded = !expanded }.padding(12.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Label(title, 12, color = discoverMuted)
                Label(options.firstOrNull { it.first == selected }?.second ?: options.first().second, 15, bold = true, lines = 1)
            }
            Label(if (expanded) "−" else "+", 20, color = Gold)
        }
        if (expanded) Dialog(onDismissRequest = { expanded = false }) {
            Column(Modifier.widthIn(max = 440.dp).fillMaxWidth().clip(RoundedCornerShape(20.dp))
                .background(Palette.panel).verticalScroll(rememberScrollState()).padding(16.dp)) {
                Label(title, 19, bold = true, modifier = Modifier.padding(8.dp).semantics { heading() })
                for ((key, text) in options) {
                    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp)
                        .clickable(role = Role.Button) { expanded = false; change(key) }
                        .padding(horizontal = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                        Label(text, 16, modifier = Modifier.weight(1f), color = if (key == selected) Gold else Palette.text)
                        if (key == selected) Label("✓", 18, color = Gold)
                    }
                }
            }
        }
    }
}

@Composable
fun NativeDiscover(api: NativeCatalog, open: (String) -> Unit, fallback: () -> Unit) {
    var type by rememberSaveable(api.base) { mutableStateOf("movies") }
    var genre by rememberSaveable(api.base) { mutableStateOf("") }
    var decade by rememberSaveable(api.base) { mutableStateOf("") }
    var rating by rememberSaveable(api.base) { mutableStateOf("") }
    var retry by remember(api) { mutableIntStateOf(0) }
    var round by remember(api) { mutableIntStateOf(1) }
    var viewer by remember(api, retry) { mutableStateOf<NativeCatalog.Viewer?>(null) }
    var blocked by remember(api, retry) { mutableStateOf(false) }
    var shelves by remember(viewer, retry) { mutableStateOf<List<DiscoveryShelf>>(emptyList()) }
    var shelfFailed by remember(viewer, retry) { mutableStateOf(false) }
    var genres by remember(viewer, type, retry) { mutableStateOf<List<Pair<String, String>>?>(null) }
    var genreFailed by remember(viewer, type, retry) { mutableStateOf(false) }
    val filters = remember(viewer, type, genre, decade, rating) {
        mapOf("language" to viewer?.language.orEmpty(), "type" to type,
            "genre" to genre, "decade" to decade, "rating" to rating).filterValues { it.isNotBlank() }
    }
    var history by remember(api, viewer, filters) { mutableStateOf(emptyList<DiscoveryPick>()) }
    var cursor by remember(api, viewer, filters) { mutableIntStateOf(-1) }
    var upcoming by remember(api, viewer, filters) { mutableStateOf(emptyList<DiscoveryPick>()) }
    var previews by remember(api, viewer, filters) { mutableStateOf(emptyList<DiscoveryPick>()) }
    val result = history.getOrNull(cursor)
    var returning by remember(viewer, filters) { mutableStateOf(false) }
    var message by remember(viewer, filters, round) { mutableStateOf<Int?>(null) }
    var loading by remember(viewer, filters, round) { mutableStateOf(true) }
    val user = viewer.takeUnless { blocked }
    LaunchedEffect(api, retry) {
        try {
            viewer = MineReads().read { api.viewer() }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            blocked = true
        }
    }
    LaunchedEffect(api, user, retry) {
        if (user == null) return@LaunchedEffect
        try {
            shelves = api.suggestions(user)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (e is NativeCatalog.Failure && e.sessionChanged) blocked = true
            else shelfFailed = true
        }
    }
    LaunchedEffect(api, user, type, retry) {
        if (user == null) return@LaunchedEffect
        try {
            genres = api.get("/api/catalog/genres", mapOf("type" to type, "language" to user.language))
                .objects().map { it.valueOfField("id") to it.valueOfField("name") }
                .filter { it.first.isNotBlank() && it.second.isNotBlank() }
            if (genres?.none { it.first == genre } == true) genre = ""
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            genre = ""
            if (e is NativeCatalog.Failure && e.sessionChanged) blocked = true
            else genreFailed = true
        }
    }
    LaunchedEffect(api, user, previews) {
        if (user == null) return@LaunchedEffect
        for (candidate in previews) {
            val small = previewPath(candidate.image) ?: continue
            api.checkEpoch(user.epoch)
            api.image(small)
        }
    }
    LaunchedEffect(api, user, round, filters) {
        if (user == null) return@LaunchedEffect
        try {
            val lastId = result?.id.orEmpty()
            val prepared = upcoming.isNotEmpty()
            val batch = upcoming.ifEmpty { api.randomPicks(filters, lastId, history.mapTo(mutableSetOf()) { it.id }) }
            api.checkEpoch(user.epoch)
            val pick = batch.firstOrNull()
            if (pick == null) {
                message = R.string.pick_no_results
            } else if (pick.id == lastId) {
                message = R.string.pick_no_more_results
            } else coroutineScope {
                if (!prepared) previews = batch.drop(1)
                val details = async { optionalData { api.title(pick.id, user) } }
                var selected: DiscoveryPick = pick
                withTimeoutOrNull(EnterMillis.toLong()) {
                    if (!prepared && selected.image.isBlank()) {
                        selected = DiscoveryPick(pick.card, details.await())
                    }
                    val small = previewPath(selected.image)
                    if (small != null && api.cachedImage(selected.image) == null && api.cachedImage(small) == null) {
                        // Keep the request alive after the display deadline. Art shares its cache and lock.
                        this@coroutineScope.async { api.image(small) }.await()
                    }
                }
                api.checkEpoch(user.epoch)
                upcoming = batch.drop(1)
                returning = false
                history = history.take(cursor + 1).takeLast(14) + selected
                cursor = history.lastIndex
                loading = false
                val info = details.await()
                if (info != null && selected.info == null && history.lastOrNull() === selected) {
                    history = history.dropLast(1) +
                        selected.copy(info = info, initialImage = selected.image.takeIf(String::isNotBlank))
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (e is NativeCatalog.Failure && e.sessionChanged) blocked = true
            else message = R.string.pick_catalog_unavailable
        } finally {
            loading = false
        }
    }

    val ready = user != null && !loading && (genre.isBlank() || genres != null)
    fun next() {
        if (!ready || loading) return
        returning = false
        if (cursor < history.lastIndex) {
            cursor++
            message = null
            return
        }
        loading = true
        round++
    }
    val controls: @Composable (Modifier) -> Unit = { modifier ->
        Column(modifier, verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Label(stringResource(R.string.pick_heading), 23, bold = true, modifier = Modifier.weight(1f))
                Label(stringResource(R.string.pick_reset), 14, color = Gold, modifier = Modifier.clickable(role = Role.Button) {
                    type = "movies"; genre = ""; decade = ""; rating = ""; round++
                    if (blocked || genreFailed || shelfFailed) retry++
                }.padding(vertical = 16.dp))
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                val options = formats.map { (value, label) -> value to stringResource(label) }
                PickControl(stringResource(R.string.pick_format), options, type, Modifier.weight(1f)) {
                    if (type != it) { type = it; genre = ""; round++ }
                }
                val default = stringResource(
                    if (genres == null && !genreFailed && !blocked) R.string.pick_loading else R.string.pick_any
                )
                PickControl(stringResource(R.string.pick_genre), listOf("" to default) + genres.orEmpty(), genre, Modifier.weight(1f)) {
                    genre = it; round++
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                val years = listOf("" to stringResource(R.string.pick_all_years)) +
                    decades.map { year -> year.toString() to stringResource(R.string.pick_decade, year) }
                val scores = listOf("" to stringResource(R.string.pick_any)) +
                    (6..8).map { score -> score.toString() to stringResource(R.string.pick_min_rating, score) }
                PickControl(stringResource(R.string.pick_years), years, decade, Modifier.weight(1f)) { decade = it; round++ }
                PickControl(stringResource(R.string.pick_rating), scores, rating, Modifier.weight(1f)) { rating = it; round++ }
            }
            if (genreFailed) Label(stringResource(R.string.pick_genres_unavailable), 14, color = discoverMuted)
            if (blocked) {
                Label(stringResource(R.string.pick_check_profile), 15)
                Label(stringResource(R.string.pick_open_showcase), 16, color = Gold, bold = true,
                    modifier = Modifier.clickable(role = Role.Button, onClick = fallback).padding(vertical = 14.dp))
            }
            val buttonEnabled = blocked || ready
            Box(Modifier.fillMaxWidth().heightIn(min = 52.dp).clip(RoundedCornerShape(26.dp))
                .background(if (buttonEnabled) Palette.accentFill else Palette.glass)
                .clickable(enabled = buttonEnabled, role = Role.Button) {
                    if (blocked) { round++; retry++ } else next()
                }.padding(12.dp), contentAlignment = Alignment.Center) {
                val text = when {
                    blocked -> R.string.pick_retry
                    loading -> R.string.pick_searching_catalog
                    cursor < history.lastIndex -> R.string.pick_next
                    result != null -> R.string.pick_another
                    else -> R.string.pick_random
                }
                Label(stringResource(text), 16, color = if (buttonEnabled) Palette.accentInk else Palette.muted, bold = true)
            }
        }
    }
    val recommendation: @Composable (Modifier) -> Unit = { modifier ->
        Box(modifier.clip(RoundedCornerShape(20.dp)).background(Palette.surface),
            contentAlignment = Alignment.Center) {
            val notice = message?.let { stringResource(it) }
            if (!blocked && (loading || result != null)) {
                key(api, viewer, filters) {
                    PickCarousel(result, ready, cursor > 0, returning, ::next, previous = {
                        if (!loading && cursor > 0) {
                            returning = true
                            cursor--
                            message = null
                        }
                    }, identity = { it.id }) { card ->
                        PickResult(api, card) { id ->
                            if (!loading && history.getOrNull(cursor)?.id == id) open(id)
                        }
                    }
                }
                if (notice != null) {
                    Label(notice, 14, color = Color.White, modifier = Modifier.align(Alignment.TopStart)
                        .padding(12.dp).background(Color.Black.copy(alpha = .8f), RoundedCornerShape(12.dp))
                        .padding(10.dp))
                }
            } else {
                val text = if (blocked) stringResource(R.string.pick_no_connection)
                    else notice ?: stringResource(R.string.pick_choosing)
                Label(text, 16, color = Palette.muted, modifier = Modifier.padding(18.dp))
            }
        }
    }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val gridWidth = maxWidth
        LazyColumn(Modifier.fillMaxSize().background(Palette.bg), horizontalAlignment = Alignment.CenterHorizontally,
            contentPadding = PaddingValues(vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            item("selection") {
                BoxWithConstraints(Modifier.widthIn(max = 1100.dp).fillMaxWidth().fillParentMaxHeight()
                    .padding(horizontal = ScreenInset)) card@{
                    if (maxWidth >= 620.dp && maxWidth > maxHeight) {
                        Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(ScreenInset)) {
                            controls(Modifier.weight(0.9f).verticalScroll(rememberScrollState()))
                            recommendation(Modifier.weight(1.1f).fillMaxHeight())
                        }
                    } else {
                        Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            controls(Modifier.fillMaxWidth().heightIn(max = this@card.maxHeight * .64f)
                                .verticalScroll(rememberScrollState()))
                            recommendation(Modifier.weight(1f).fillMaxWidth())
                        }
                    }
                }
            }
            if (!blocked) for (picks in shelves) {
                if (picks.items.isEmpty()) continue
                item("label:" + picks.label) {
                    Column(Modifier.fillMaxWidth().padding(horizontal = ScreenInset)) {
                        Label(stringResource(picks.label), 20, bold = true, modifier = Modifier.semantics { heading() })
                        picks.context?.let { Label(stringResource(it, picks.sourceCount), 13, color = discoverMuted) }
                    }
                }
                posterRows(gridWidth, picks.label.toString(), picks.items, api, open)
            }
            if (shelfFailed && !blocked) {
                item {
                    Label(stringResource(R.string.pick_retry_feed), 15, color = Gold, modifier = Modifier
                        .clickable(role = Role.Button) { retry++ }.padding(14.dp))
                }
            }
        }
    }
}
