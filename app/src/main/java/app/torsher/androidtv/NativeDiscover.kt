package app.torsher.androidtv

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import org.json.JSONObject
import java.util.Calendar

private val discoverPanel get() = Palette.surface
private val discoverMuted get() = Palette.muted
internal val titleKey = Regex("[A-Za-z0-9_][A-Za-z0-9_.:-]{0,255}")
private val formats = listOf(
    "movies" to "Фильмы", "series" to "Сериалы", "cartoons" to "Мультфильмы",
    "cartoonSeries" to "Мультсериалы", "anime" to "Аниме"
)
private val scores = listOf("" to "Любой", "6" to "От 6", "7" to "От 7", "8" to "От 8")
private val years = listOf("" to "Все годы") + List(8) { i ->
    val year = Calendar.getInstance()[Calendar.YEAR] / 10 * 10 - 10 * i
    year.toString() to "$year-е"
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

internal data class DiscoveryPick(val card: JSONObject, val info: JSONObject?)

internal suspend fun NativeCatalog.randomPick(
    params: Map<String, String>, previous: String
): DiscoveryPick? {
    suspend fun page(n: Int) = get("/api/catalog/discover", params + mapOf(
        "sort" to "popularity", "page" to n.toString()
    ))
    val first = page(1)
    val number = if (previous.isEmpty()) 1 else (1..first.optInt("totalPages", 1).coerceIn(1, 20)).random()
    val batch = if (number > 1) optionalData { page(number) }.choices() else emptyList()
    val candidates = batch.ifEmpty { first.choices() }
    val choice = candidates.filterNot { it.optString("id") == previous }.randomOrNull()
        ?: candidates.randomOrNull() ?: return null
    return DiscoveryPick(choice, null)
}

@Composable
private fun PickResult(api: NativeCatalog, pick: DiscoveryPick, open: (String) -> Unit) {
    val card = pick.card
    val info = pick.info
    fun field(key: String) = info?.valueOfField(key).orEmpty().ifBlank { card.valueOfField(key) }
    val image = field("backdrop").ifBlank { field("poster") }
    val score = (info.objects("ratings") + card.objects("ratings") + card.objects("posterRatings"))
        .firstOrNull { it.optString("source").equals("tmdb", true) }?.valueOfField("value")
    val meta = listOf(field("year"), if (field("kind") == "movie") "Фильм" else "Сериал",
        if (score.isNullOrBlank()) "" else "TMDB $score").filter(String::isNotBlank).joinToString(" · ")
    Box(Modifier.fillMaxSize().clip(RoundedCornerShape(20.dp)).background(Palette.surface)
        .clickable(role = Role.Button) { open(card.getString("id")) }) {
        if (image.isNotBlank()) Art(api, image, Modifier.fillMaxSize())
        Box(Modifier.matchParentSize().background(Brush.verticalGradient(
            0f to Color.Transparent, 0.48f to Color.Black.copy(alpha = .30f), 1f to Color(0xFA050608)
        )))
        Column(Modifier.align(Alignment.BottomStart).fillMaxWidth().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Label(field("title"), 22, bold = true, lines = 2, color = Color.White)
            Label(meta, 14, color = Palette.accentFill, lines = 1)
            val summary = field("overview")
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
    var lastId by remember(viewer) { mutableStateOf("") }
    var result by remember(viewer) { mutableStateOf<DiscoveryPick?>(null) }
    var message by remember(viewer, round) { mutableStateOf("") }
    var loading by remember(viewer, round) { mutableStateOf(true) }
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
    LaunchedEffect(api, user, round) {
        if (user == null) return@LaunchedEffect
        try {
            val filters = mapOf("language" to user.language, "type" to type,
                "genre" to genre, "decade" to decade, "rating" to rating).filterValues { it.isNotBlank() }
            val pick = api.randomPick(filters, lastId)
            if (pick == null) {
                result = null
                message = "Ничего не нашлось. Попробуй изменить фильтры."
            }
            else {
                lastId = pick.card.getString("id")
                result = pick
                loading = false
                val details = optionalData { api.title(lastId, user) }
                if (details != null) result = pick.copy(info = details)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (e is NativeCatalog.Failure && e.sessionChanged) blocked = true
            else message = "Каталог недоступен. Попробуй ещё раз."
        } finally {
            loading = false
        }
    }

    val controls: @Composable (Modifier) -> Unit = { modifier ->
        Column(modifier, verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Label("Что посмотреть", 23, bold = true, modifier = Modifier.weight(1f))
                Label("Сбросить", 14, color = Gold, modifier = Modifier.clickable(role = Role.Button) {
                    type = "movies"; genre = ""; decade = ""; rating = ""; round++
                    if (blocked || genreFailed || shelfFailed) retry++
                }.padding(vertical = 16.dp))
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                PickControl("Формат", formats, type, Modifier.weight(1f)) {
                    if (type != it) { type = it; genre = ""; round++ }
                }
                val default = if (genres == null && !genreFailed && !blocked) "Загрузка…" else "Любой"
                PickControl("Жанр", listOf("" to default) + genres.orEmpty(), genre, Modifier.weight(1f)) {
                    genre = it; round++
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                PickControl("Годы", years, decade, Modifier.weight(1f)) { decade = it; round++ }
                PickControl("Рейтинг TMDB", scores, rating, Modifier.weight(1f)) { rating = it; round++ }
            }
            if (genreFailed) Label("Жанры недоступны. Остальные фильтры работают.", 14, color = discoverMuted)
            if (blocked) {
                Label("Проверь подключение и выбор профиля.", 15)
                Label("Открыть в витрине", 16, color = Gold, bold = true,
                    modifier = Modifier.clickable(role = Role.Button, onClick = fallback).padding(vertical = 14.dp))
            }
            val ready = blocked || (user != null && !loading && (genre.isBlank() || genres != null))
            Box(Modifier.fillMaxWidth().heightIn(min = 52.dp).clip(RoundedCornerShape(26.dp))
                .background(if (ready) Palette.accentFill else Palette.glass)
                .clickable(enabled = ready, role = Role.Button) {
                    if (blocked) { round++; retry++ } else round++
                }.padding(12.dp), contentAlignment = Alignment.Center) {
                val text = when {
                    blocked -> "Повторить"
                    loading -> "Ищем в каталоге…"
                    result != null -> "Подобрать ещё"
                    else -> "Подобрать случайно"
                }
                Label(text, 16, color = if (ready) Palette.accentInk else Palette.muted, bold = true)
            }
        }
    }
    val recommendation: @Composable (Modifier) -> Unit = { modifier ->
        Box(modifier.clip(RoundedCornerShape(20.dp)).background(Palette.surface),
            contentAlignment = Alignment.Center) {
            val current = result
            if (current != null && !blocked && message.isEmpty()) {
                Box(Modifier.fillMaxSize().enterContent(current.card.optString("id"))) {
                    PickResult(api, current, open)
                }
            } else {
                Label(when {
                    blocked -> "Нет подключения"
                    message.isNotBlank() -> message
                    else -> "Выбираем фильм или сериал…"
                }, 16, color = Palette.muted, modifier = Modifier.padding(18.dp))
            }
        }
    }
    LazyColumn(Modifier.fillMaxSize().background(Palette.bg), horizontalAlignment = Alignment.CenterHorizontally,
        contentPadding = PaddingValues(vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        item("selection") {
            BoxWithConstraints(Modifier.widthIn(max = 1100.dp).fillMaxWidth().fillParentMaxHeight()
                .padding(horizontal = ScreenInset)) {
                if (maxWidth >= 620.dp && maxWidth > maxHeight) {
                    Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(ScreenInset)) {
                        controls(Modifier.weight(0.9f).verticalScroll(rememberScrollState()))
                        recommendation(Modifier.weight(1.1f).fillMaxHeight())
                    }
                } else {
                    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        controls(Modifier.fillMaxWidth().heightIn(max = this@BoxWithConstraints.maxHeight * .64f)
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
                    Label(picks.label, 20, bold = true, modifier = Modifier.semantics { heading() })
                    if (picks.context.isNotEmpty()) Label(picks.context, 13, color = discoverMuted)
                }
            }
            item("cards:" + picks.label) {
                LazyRow(Modifier.fillMaxWidth(), contentPadding = PaddingValues(horizontal = ScreenInset),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    items(picks.items, key = { it.getString("id") }) { Poster(api, it, open) }
                }
            }
        }
        if (shelfFailed && !blocked) {
            item {
                Label("Загрузить подборку ещё раз", 15, color = Gold, modifier = Modifier
                    .clickable(role = Role.Button) { retry++ }.padding(14.dp))
            }
        }
    }
}
