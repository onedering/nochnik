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
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import org.json.JSONObject
import java.util.Calendar

private val discoverPanel = Color(0xFF151820)
private val discoverMuted = Color(0xFFABB3C4)
private val titleKey = Regex("[A-Za-z0-9_][A-Za-z0-9_.:-]{0,255}")
private val formats = listOf(
    "movies" to "Фильмы", "series" to "Сериалы", "cartoons" to "Мультфильмы",
    "cartoonSeries" to "Мультсериалы", "anime" to "Аниме"
)
private val scores = listOf("" to "Любой", "6" to "От 6", "7" to "От 7", "8" to "От 8")
private val years = listOf("" to "Все годы") + List(8) { i ->
    val year = Calendar.getInstance()[Calendar.YEAR] / 10 * 10 - 10 * i
    year.toString() to "$year-е"
}
private fun JSONObject.valueOfField(key: String) = if (isNull(key)) "" else optString(key).trim()
private fun JSONObject?.objects(key: String = "items"): List<JSONObject> {
    val data = this?.optJSONArray(key) ?: return emptyList()
    return (0 until data.length()).mapNotNull { data.optJSONObject(it) }
}

private fun JSONObject?.choices(key: String = "items") = objects(key)
    .filter { titleKey.matches(it.valueOfField("id")) && it.valueOfField("title").isNotBlank() }
    .distinctBy { it.optString("id") }

private suspend fun optionalData(load: suspend () -> JSONObject): JSONObject? = try {
    load()
} catch (e: CancellationException) {
    throw e
} catch (e: Exception) {
    if (e is NativeCatalog.Failure && e.status in listOf(401, 403, 409)) throw e
    null
}

private data class DiscoveryViewer(val id: String, val language: String)
private data class DiscoveryShelf(val label: String, val items: List<JSONObject>)
private data class DiscoveryPick(val card: JSONObject, val info: JSONObject?)

private suspend fun NativeCatalog.activeViewer(): DiscoveryViewer {
    val profiles = get("/api/profiles")
    val id = profiles.valueOfField("currentId")
    if (!profiles.optBoolean("selected") || id.isBlank()) throw NativeCatalog.Failure(403)
    val profile = profiles.objects().firstOrNull { it.optString("id") == id }
        ?: throw NativeCatalog.Failure(409)
    return DiscoveryViewer(id, profile.valueOfField("language").replace('_', '-').ifBlank { "ru-RU" })
}

private suspend fun NativeCatalog.suggestions(viewer: DiscoveryViewer): DiscoveryShelf {
    val language = mapOf("language" to viewer.language)
    val personal = language + ("expectedProfileId" to viewer.id)
    val diary = optionalData { get("/api/mine/v1/diary", personal + ("limit" to "10")) }
    val last = diary?.takeIf { it.optString("profileId") == viewer.id }
        .objects("entries").firstOrNull { titleKey.matches(it.valueOfField("titleId")) }
    val recent = if (last == null) optionalData {
        get("/api/home/continue", personal + mapOf("mode" to "all", "personalContinue" to "1"))
    }.choices().firstOrNull() else null
    val id = last?.optString("titleId") ?: recent?.optString("id")
    if (id != null) {
        val name = last?.optJSONObject("metadata")?.valueOfField("title")
            ?: recent?.valueOfField("title").orEmpty()
        val similar = optionalData { get("/api/catalog/titles/$id/extras", language) }
            .choices("similar").filterNot { it.optString("id") == id }
        if (similar.isNotEmpty()) {
            val label = if (name.isBlank()) "Похожее на просмотренное" else "Похоже на «$name»"
            return DiscoveryShelf(label, similar.shuffled().take(12))
        }
    }
    val cards = get("/api/catalog/trending", language).choices().shuffled().take(12)
    return DiscoveryShelf("Сейчас популярно", cards)
}

private suspend fun NativeCatalog.randomPick(params: Map<String, String>, previous: String): DiscoveryPick? {
    suspend fun page(n: Int) = get("/api/catalog/discover", params + mapOf(
        "sort" to "popularity", "page" to n.toString()
    ))
    val first = page(1)
    val number = (1..first.optInt("totalPages", 1).coerceIn(1, 20)).random()
    val batch = if (number > 1) optionalData { page(number) }.choices() else emptyList()
    val candidates = batch.ifEmpty { first.choices() }
    val choice = candidates.filterNot { it.optString("id") == previous }.randomOrNull()
        ?: candidates.randomOrNull() ?: return null
    return DiscoveryPick(choice, optionalData { title(choice.getString("id")) })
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
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(discoverPanel)
        .clickable(role = Role.Button) { open(card.getString("id")) }) {
        if (image.isNotBlank()) Art(api, image, Modifier.fillMaxWidth().aspectRatio(2f))
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Label(field("title"), 22, bold = true, lines = 3)
            Label(meta, 14, Gold)
            val summary = field("overview")
            if (summary.isNotBlank()) Label(summary, 15, lines = 4)
            Label("Открыть карточку  ›", 16, Gold, true)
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
                Label(title, 12, discoverMuted)
                Label(options.firstOrNull { it.first == selected }?.second ?: options.first().second, 15, bold = true)
            }
            Label(if (expanded) "−" else "+", 20, Gold)
        }
        if (expanded) Column(Modifier.heightIn(max = 216.dp).verticalScroll(rememberScrollState())) {
            for ((key, text) in options) {
                Box(Modifier.fillMaxWidth().heightIn(min = 48.dp)
                    .clickable(role = Role.Button) { expanded = false; change(key) }
                    .padding(horizontal = 12.dp), contentAlignment = Alignment.CenterStart) {
                    Label(text, 14, if (key == selected) Gold else Color.White)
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
    var round by remember(api) { mutableIntStateOf(0) }
    var viewer by remember(api, retry) { mutableStateOf<DiscoveryViewer?>(null) }
    var blocked by remember(api, retry) { mutableStateOf(false) }
    var shelf by remember(viewer, retry) { mutableStateOf<DiscoveryShelf?>(null) }
    var shelfFailed by remember(viewer, retry) { mutableStateOf(false) }
    var genres by remember(viewer, type, retry) { mutableStateOf<List<Pair<String, String>>?>(null) }
    var genreFailed by remember(viewer, type, retry) { mutableStateOf(false) }
    var lastId by remember(viewer) { mutableStateOf("") }
    var result by remember(viewer, round) { mutableStateOf<DiscoveryPick?>(null) }
    var message by remember(viewer, round) { mutableStateOf("") }
    val loading = round > 0 && result == null && message.isEmpty()
    val user = viewer
    LaunchedEffect(api, retry) {
        try {
            viewer = api.activeViewer()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            blocked = true
        }
    }
    LaunchedEffect(api, user, retry) {
        if (user == null) return@LaunchedEffect
        try {
            shelf = api.suggestions(user)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            shelfFailed = true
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
        } catch (_: Exception) {
            genre = ""
            genreFailed = true
        }
    }
    LaunchedEffect(api, user, round) {
        if (round == 0 || user == null) return@LaunchedEffect
        try {
            val filters = mapOf("language" to user.language, "type" to type,
                "genre" to genre, "decade" to decade, "rating" to rating).filterValues { it.isNotBlank() }
            val pick = api.randomPick(filters, lastId)
            if (pick == null) message = "Ничего не нашлось. Попробуй изменить фильтры."
            else {
                lastId = pick.card.getString("id")
                result = pick
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (e is NativeCatalog.Failure && e.status in listOf(401, 403, 409)) blocked = true
            else message = "Каталог недоступен. Попробуй ещё раз."
        }
    }

    LazyColumn(Modifier.fillMaxSize().background(Color.Black), horizontalAlignment = Alignment.CenterHorizontally,
        contentPadding = PaddingValues(vertical = 14.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        item {
            Column(Modifier.widthIn(max = 760.dp).fillMaxWidth().padding(horizontal = 16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Label("Что посмотреть", 23, bold = true, modifier = Modifier.weight(1f))
                    Label("Сбросить", 14, Gold, modifier = Modifier.clickable(role = Role.Button) {
                        type = "movies"; genre = ""; decade = ""; rating = ""; round = 0
                        if (blocked || genreFailed || shelfFailed) retry++
                    }.padding(vertical = 16.dp))
                }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    PickControl("Формат", formats, type, Modifier.weight(1f)) {
                        if (type != it) { type = it; genre = ""; round = 0 }
                    }
                    val default = if (genres == null && !genreFailed && !blocked) "Загрузка…" else "Любой"
                    PickControl("Жанр", listOf("" to default) + genres.orEmpty(), genre, Modifier.weight(1f)) {
                        genre = it; round = 0
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    PickControl("Годы", years, decade, Modifier.weight(1f)) { decade = it; round = 0 }
                    PickControl("Рейтинг TMDB", scores, rating, Modifier.weight(1f)) { rating = it; round = 0 }
                }
                if (genreFailed) Label("Жанры недоступны. Остальные фильтры работают.", 14, discoverMuted)
                if (blocked) {
                    Label("Проверь подключение и выбор профиля.", 15)
                    Label("Открыть в витрине", 16, Gold, true,
                        Modifier.clickable(role = Role.Button, onClick = fallback).padding(vertical = 14.dp))
                }
                val ready = blocked || (user != null && !loading && (genre.isBlank() || genres != null))
                Box(Modifier.fillMaxWidth().heightIn(min = 52.dp).clip(RoundedCornerShape(26.dp))
                    .background(if (ready) Gold else discoverMuted)
                    .clickable(enabled = ready, role = Role.Button) {
                        if (blocked) { round = 0; retry++ } else round++
                    }.padding(12.dp), contentAlignment = Alignment.Center) {
                    val text = when {
                        blocked -> "Повторить"
                        loading -> "Ищем в каталоге…"
                        round > 0 -> "Подобрать ещё"
                        else -> "Подобрать случайно"
                    }
                    Label(text, 16, Color.Black, true)
                }
                if (message.isNotBlank()) Label(message, 15, discoverMuted)
                result?.let { PickResult(api, it, open) }
            }
        }
        val picks = shelf
        if (picks != null && picks.items.isNotEmpty()) {
            item {
                Label(picks.label, 19, bold = true, modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp))
            }
            item {
                LazyRow(Modifier.fillMaxWidth(), contentPadding = PaddingValues(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    items(picks.items, key = { it.getString("id") }) { Poster(api, it, open) }
                }
            }
        } else if (shelfFailed && !blocked) {
            item {
                Label("Загрузить подборку ещё раз", 15, Gold, modifier = Modifier
                    .clickable(role = Role.Button) { round = 0; retry++ }.padding(14.dp))
            }
        }
    }
}
