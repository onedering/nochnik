package app.torsher.androidtv

import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import java.text.NumberFormat
import java.util.Locale
import kotlinx.coroutines.CancellationException
import org.json.JSONObject

private val titleMuted = Palette.muted
private val titlePanel = Palette.surface
private val russian = Locale.forLanguageTag("ru-RU")

private fun JSONObject.detail(key: String) = if (isNull(key)) "" else optString(key).trim()

private fun JSONObject.parts(key: String): List<JSONObject> {
    val items = optJSONArray(key) ?: return emptyList()
    return (0 until items.length()).mapNotNull { items.optJSONObject(it) }
}

private fun JSONObject.words(key: String): List<String> {
    val items = optJSONArray(key) ?: return emptyList()
    return (0 until items.length()).mapNotNull { i ->
        (items.opt(i) as? String)?.trim()?.takeIf { it.isNotBlank() }
    }
}

private fun JSONObject.titleMeta(): String = buildList {
    val year = optInt("year")
    val end = optInt("endYear")
    if (year > 0) add(when {
        optBoolean("ongoing") -> "$year – н. в."
        end > year -> "$year–$end"
        else -> "$year"
    })
    when (detail("kind")) {
        "movie" -> add("Фильм")
        "series" -> add("Сериал")
    }
    val count = optJSONArray("seasons")?.length() ?: 0
    val minutes = optInt("runtime")
    if (count > 0) add("Сезонов: $count")
    else if (minutes > 0) add(when {
        minutes < 60 -> "$minutes мин"
        minutes % 60 == 0 -> "${minutes / 60} ч"
        else -> "${minutes / 60} ч ${minutes % 60} мин"
    })
    detail("certification").takeIf { it.isNotEmpty() }?.let { add(it) }
}.joinToString("  ·  ")

private fun JSONObject.scoreLine(): String = parts("ratings").mapNotNull {
    val source = it.detail("label").ifBlank { it.detail("provider") }
    val value = it.optDouble("value")
    if (source.isBlank() || !value.isFinite()) null
    else "$source " + String.format(Locale.ROOT, "%.1f", value)
}.joinToString("     ")

private fun JSONObject.facts(extra: JSONObject?): List<Pair<String, String>> = buildList {
    fun fact(name: String, value: String) {
        if (value.isNotBlank()) add(name to value)
    }
    val release = detail("firstAirDate").ifBlank { parts("releases").firstOrNull()?.detail("date").orEmpty() }
    if (release.matches(Regex("[0-9]{4}-[0-9]{2}-[0-9]{2}"))) {
        fact("Премьера", release.split('-').reversed().joinToString("."))
    }
    optInt("episodeCount").takeIf { it > 0 }?.let { fact("Серий", it.toString()) }
    optInt("episodeRuntime").takeIf { it > 0 }?.let { fact("Серия", "$it мин") }
    fact("Страна", words("countries").joinToString(", ") {
        if (it.matches(Regex("[A-Za-z]{2}"))) Locale.Builder().setRegion(it).build().getDisplayCountry(russian) else it
    })
    fact("Режиссёр", extra?.words("directors").orEmpty().joinToString(", "))
    fact("Создатели", words("creators").joinToString(", "))
    val money = NumberFormat.getIntegerInstance(russian)
    optLong("budget").takeIf { it > 0 }?.let { fact("Бюджет", money.format(it) + " $") }
    optLong("revenue").takeIf { it > 0 }?.let { fact("Сборы", money.format(it) + " $") }
    fact("Студия", words("studios").joinToString(", "))
}

@Composable
private fun TitleButton(text: String, modifier: Modifier = Modifier, color: Color = titlePanel, action: () -> Unit) {
    Box(modifier.clip(RoundedCornerShape(18.dp)).background(color)
        .clickable(role = Role.Button, onClick = action).heightIn(min = 48.dp)
        .padding(horizontal = ScreenInset, vertical = 10.dp), contentAlignment = Alignment.Center) {
        Label(text, 15, color = if (color == Gold) Color.Black else Color.White, bold = true)
    }
}

@Composable
private fun TitleIntro(title: JSONObject, play: () -> Unit, more: () -> Unit) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        val name = title.detail("title").ifBlank { title.detail("originalTitle") }
        Label(name, 27, color = Color.White, bold = true, lines = Int.MAX_VALUE)
        val original = title.detail("originalTitle")
        if (original.isNotBlank() && original != name) Label(original, 14, color = titleMuted, lines = 4)
        val ratings = title.scoreLine()
        if (ratings.isNotEmpty()) Label(ratings, 16, color = Gold, bold = true, lines = Int.MAX_VALUE)
        val meta = title.titleMeta()
        if (meta.isNotEmpty()) Label(meta, 15, color = Color.White, lines = Int.MAX_VALUE)
        val genres = title.words("genres").joinToString(", ")
        if (genres.isNotEmpty()) Label(genres, 15, color = titleMuted, lines = Int.MAX_VALUE)
        if (title.optBoolean("hasSources", true)) {
            TitleButton("Смотреть", Modifier.fillMaxWidth(), Gold, play)
        } else {
            TitleButton("Открыть в витрине", Modifier.fillMaxWidth(), Gold, more)
        }
    }
}

@Composable
private fun TitleHeader(api: NativeCatalog, title: JSONObject, wide: Boolean, play: () -> Unit,
                        more: () -> Unit) {
    val poster = title.detail("poster")
    val backdrop = title.detail("backdrop")
    if (wide) {
        Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 14.dp),
            horizontalArrangement = Arrangement.spacedBy(22.dp)) {
            val image = poster.ifBlank { backdrop }
            if (image.isNotBlank()) {
                Art(api, image, Modifier.width(184.dp)
                    .aspectRatio(2f / 3).clip(RoundedCornerShape(CardRadius)).background(titlePanel))
            }
            TitleIntro(title, play, more)
        }
    } else {
        val image = backdrop.ifBlank { poster }
        if (image.isNotBlank()) {
            Box(Modifier.fillMaxWidth().heightIn(max = 360.dp).aspectRatio(1.55f).background(titlePanel)) {
                Art(api, image, Modifier.fillMaxSize())
                Box(Modifier.fillMaxSize().background(Brush.verticalGradient(
                    0f to Color.Transparent, .52f to Color.Transparent, 1f to Color.Black)))
            }
        }
        Box(Modifier.padding(horizontal = 18.dp, vertical = 6.dp)) { TitleIntro(title, play, more) }
    }
}

@Composable
private fun TitleFacts(facts: List<Pair<String, String>>, columns: Int) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 18.dp)
        .background(titlePanel, RoundedCornerShape(18.dp)).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)) {
        for (line in facts.chunked(columns)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                line.forEach { (name, value) ->
                    Column(Modifier.weight(1f)) {
                        Label(name, 13, color = titleMuted)
                        Label(value, 15, modifier = Modifier.padding(top = 3.dp), lines = Int.MAX_VALUE)
                    }
                }
                repeat(columns - line.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

@Composable
private fun TitleShelf(api: NativeCatalog, heading: String, cards: List<JSONObject>, open: (String) -> Unit) {
    Column {
        Label(heading, 20, color = Color.White, bold = true, modifier = Modifier.padding(start = 18.dp, bottom = 12.dp))
        LazyRow(contentPadding = PaddingValues(horizontal = 18.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            items(cards) { card -> Poster(api, card, open) }
        }
    }
}

/** Fallback for a showcase that is still reconnecting. */
@Composable
fun NativeTitle(
    api: NativeCatalog, id: String, back: () -> Unit, open: (String) -> Unit,
    watch: (String) -> Unit, more: () -> Unit,
) = key(api, id) {
    var data by remember { mutableStateOf<JSONObject?>(null) }
    var extra by remember { mutableStateOf<JSONObject?>(null) }
    var failed by remember { mutableStateOf(false) }
    var attempt by remember { mutableIntStateOf(0) }
    LaunchedEffect(attempt) {
        failed = false
        try {
            val viewer = api.viewer()
            data = api.title(id, viewer)
            extra = api.title(id, viewer, extras = true)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // Optional extras must never block the main actions.
            failed = data == null
        }
    }
    Column(Modifier.fillMaxSize().background(Color.Black)) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically) {
            TitleButton("‹  Назад", action = back)
            Spacer(Modifier.weight(1f))
            Label("Torsher Touch", 15, color = Gold, bold = true, modifier = Modifier.padding(end = 8.dp))
        }
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
            val title = data
            val wide = maxWidth >= 620.dp && maxWidth > maxHeight
            val columns = when {
                maxWidth >= 780.dp -> 3
                maxWidth >= 375.dp -> 2
                else -> 1
            }
            val path = "/title/" + Uri.encode(id, ":")
            LazyColumn(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(18.dp),
                contentPadding = PaddingValues(bottom = 30.dp)) {
                if (title == null) {
                    item {
                        Column(Modifier.fillMaxWidth().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(14.dp)) {
                            Label(if (failed) "Не удалось загрузить карточку" else "Загружаем карточку…", 16, color = titleMuted)
                            if (failed) {
                                TitleButton("Повторить", color = Gold) { attempt++ }
                                TitleButton("Открыть в витрине", action = more)
                            }
                        }
                    }
                    return@LazyColumn
                }
                item { TitleHeader(api, title, wide, { watch("$path/sources") }, more) }
                val overview = title.detail("overview")
                if (overview.isNotEmpty()) item {
                    Label(overview, 16, color = Color(0xFFE0E3EA), modifier = Modifier.padding(horizontal = 18.dp), lines = Int.MAX_VALUE)
                }
                val seasons = title.parts("seasons").filter { it.optInt("number", -1) >= 0 }
                if (seasons.isNotEmpty()) item {
                    LazyRow(contentPadding = PaddingValues(horizontal = 18.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        items(seasons) { season ->
                            val number = season.optInt("number")
                            TitleButton(if (number == 0) "Спецвыпуски" else "Сезон $number") {
                                watch("$path?season=$number")
                            }
                        }
                    }
                }
                val facts = title.facts(extra)
                if (facts.isNotEmpty()) item { TitleFacts(facts, columns) }
                val cast = extra?.parts("cast").orEmpty().map { it.detail("name") }.filter { it.isNotBlank() }.take(8)
                if (cast.isNotEmpty()) item {
                    Column(Modifier.padding(horizontal = 18.dp)) {
                        Label("В ролях", 20, color = Color.White, bold = true)
                        Label(cast.joinToString(", "), 15, color = titleMuted, modifier = Modifier.padding(top = 8.dp), lines = Int.MAX_VALUE)
                    }
                }
                val similar = extra?.parts("similar").orEmpty().filter {
                    it.detail("id").isNotBlank() && it.detail("id") != id
                }
                if (similar.isNotEmpty()) item { TitleShelf(api, "Похожие", similar, open) }
            }
        }
    }
}
