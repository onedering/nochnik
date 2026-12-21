package app.torsher.androidtv

import android.content.res.Resources
import android.net.Uri
import androidx.annotation.StringRes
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
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import java.text.NumberFormat
import java.util.Locale
import kotlinx.coroutines.CancellationException
import org.json.JSONObject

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

private fun JSONObject.titleMeta(resources: Resources): String = buildList {
    val year = optInt("year")
    val end = optInt("endYear")
    if (year > 0) add(when {
        optBoolean("ongoing") -> resources.getString(R.string.catalog_year_ongoing, year)
        end > year -> resources.getString(R.string.catalog_year_range, year, end)
        else -> "$year"
    })
    when (detail("kind")) {
        "movie" -> add(resources.getString(R.string.catalog_movie))
        "series" -> add(resources.getString(R.string.catalog_series))
    }
    val count = optJSONArray("seasons")?.length() ?: 0
    val minutes = optInt("runtime")
    if (count > 0) add(resources.getString(R.string.catalog_season_count, count))
    else if (minutes > 0) add(when {
        minutes < 60 -> resources.getString(R.string.stats_minutes, minutes)
        minutes % 60 == 0 -> resources.getString(R.string.catalog_runtime_hours, minutes / 60)
        else -> resources.getString(R.string.stats_hours, minutes / 60, minutes % 60)
    })
    detail("certification").takeIf { it.isNotEmpty() }?.let { add(it) }
}.joinToString("  ·  ")

private fun JSONObject.scoreLine(): String = parts("ratings").mapNotNull {
    val source = it.detail("label").ifBlank { it.detail("provider") }
    val value = it.optDouble("value")
    if (source.isBlank() || !value.isFinite()) null
    else "$source " + String.format(Locale.ROOT, "%.1f", value)
}.joinToString("     ")

private fun JSONObject.facts(extra: JSONObject?, resources: Resources): List<Pair<String, String>> = buildList {
    val locale = resources.configuration.locales[0] ?: Locale.getDefault()
    fun fact(@StringRes name: Int, value: String) {
        if (value.isNotBlank()) add(resources.getString(name) to value)
    }
    val release = detail("firstAirDate").ifBlank { parts("releases").firstOrNull()?.detail("date").orEmpty() }
    if (release.matches(Regex("[0-9]{4}-[0-9]{2}-[0-9]{2}"))) {
        val (year, month, day) = release.split('-')
        fact(R.string.catalog_premiere, resources.getString(R.string.catalog_premiere_date, year, month, day))
    }
    optInt("episodeCount").takeIf { it > 0 }?.let { fact(R.string.catalog_episode_count, it.toString()) }
    optInt("episodeRuntime").takeIf { it > 0 }?.let {
        fact(R.string.catalog_episode_runtime, resources.getString(R.string.stats_minutes, it))
    }
    fact(R.string.catalog_country, words("countries").joinToString(", ") {
        if (it.matches(Regex("[A-Za-z]{2}"))) Locale.Builder().setRegion(it).build().getDisplayCountry(locale) else it
    })
    fact(R.string.catalog_director, extra?.words("directors").orEmpty().joinToString(", "))
    fact(R.string.catalog_creators, words("creators").joinToString(", "))
    val money = NumberFormat.getIntegerInstance(locale)
    optLong("budget").takeIf { it > 0 }?.let {
        fact(R.string.catalog_budget, resources.getString(R.string.catalog_usd_amount, money.format(it)))
    }
    optLong("revenue").takeIf { it > 0 }?.let {
        fact(R.string.catalog_box_office, resources.getString(R.string.catalog_usd_amount, money.format(it)))
    }
    fact(R.string.catalog_studio, words("studios").joinToString(", "))
}

@Composable
private fun TitleButton(text: String, modifier: Modifier = Modifier, primary: Boolean = false, action: () -> Unit) {
    Box(modifier.clip(RoundedCornerShape(18.dp)).background(if (primary) Palette.accentFill else Palette.surface)
        .clickable(role = Role.Button, onClick = action).heightIn(min = 48.dp)
        .padding(horizontal = ScreenInset, vertical = 10.dp), contentAlignment = Alignment.Center) {
        Label(text, 15, color = if (primary) Palette.accentInk else Palette.text, bold = true)
    }
}

@Composable
private fun TitleIntro(title: JSONObject, play: () -> Unit, more: () -> Unit) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        val name = title.detail("title").ifBlank { title.detail("originalTitle") }
        Label(name, 27, bold = true, lines = Int.MAX_VALUE)
        val original = title.detail("originalTitle")
        if (original.isNotBlank() && original != name) Label(original, 14, color = Palette.muted, lines = 4)
        val ratings = title.scoreLine()
        if (ratings.isNotEmpty()) Label(ratings, 16, color = Gold, bold = true, lines = Int.MAX_VALUE)
        val meta = title.titleMeta(LocalResources.current)
        if (meta.isNotEmpty()) Label(meta, 15, lines = Int.MAX_VALUE)
        val genres = title.words("genres").joinToString(", ")
        if (genres.isNotEmpty()) Label(genres, 15, color = Palette.muted, lines = Int.MAX_VALUE)
        if (title.optBoolean("hasSources", true)) {
            TitleButton(stringResource(R.string.catalog_watch), Modifier.fillMaxWidth(), primary = true, action = play)
        } else {
            TitleButton(stringResource(R.string.catalog_open_showcase), Modifier.fillMaxWidth(), primary = true, action = more)
        }
    }
}

@Composable
private fun TitleHeader(api: NativeCatalog, id: String, title: JSONObject, wide: Boolean, play: () -> Unit,
                        more: () -> Unit) {
    val activity = androidx.activity.compose.LocalActivity.current as? androidx.activity.ComponentActivity
    val trailer = remember(id) { TrailerTitle.parse(id) }
    val launch = remember(activity) { activity?.let(::TrailerLaunch) }
    DisposableEffect(launch, id) { onDispose { launch?.cancel() } }
    val artwork = if (trailer == null || launch == null) Modifier else
        Modifier.clickable(role = Role.Button, onClickLabel = stringResource(R.string.catalog_open_trailer)) {
            launch.open(trailer) { true }
        }
    val poster = title.detail("poster")
    val backdrop = title.detail("backdrop")
    if (wide) {
        Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 14.dp),
            horizontalArrangement = Arrangement.spacedBy(22.dp)) {
            val image = poster.ifBlank { backdrop }
            if (image.isNotBlank()) {
                Art(api, image, Modifier.width(184.dp)
                    .aspectRatio(2f / 3).clip(RoundedCornerShape(CardRadius)).background(Palette.surface).then(artwork))
            }
            TitleIntro(title, play, more)
        }
    } else {
        val image = backdrop.ifBlank { poster }
        if (image.isNotBlank()) {
            Box(Modifier.fillMaxWidth().heightIn(max = 360.dp).aspectRatio(1.55f).background(Palette.surface).then(artwork)) {
                Art(api, image, Modifier.fillMaxSize())
                Box(Modifier.fillMaxSize().background(Brush.verticalGradient(
                    .52f to Palette.bg.copy(alpha = 0f), 1f to Palette.bg)))
            }
        }
        Box(Modifier.padding(horizontal = 18.dp, vertical = 6.dp)) { TitleIntro(title, play, more) }
    }
}

@Composable
private fun TitleFacts(facts: List<Pair<String, String>>, columns: Int) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 18.dp)
        .background(Palette.surface, RoundedCornerShape(18.dp)).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)) {
        for (line in facts.chunked(columns)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                line.forEach { (name, value) ->
                    Column(Modifier.weight(1f)) {
                        Label(name, 13, color = Palette.muted)
                        Label(value, 15, modifier = Modifier.padding(top = 3.dp), lines = Int.MAX_VALUE)
                    }
                }
                repeat(columns - line.size) { Spacer(Modifier.weight(1f)) }
            }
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
    Column(Modifier.fillMaxSize().background(Palette.bg)) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically) {
            TitleButton(stringResource(R.string.touch_back_label, stringResource(R.string.catalog_back)), action = back)
            Spacer(Modifier.weight(1f))
            Label(stringResource(R.string.app_name), 15, color = Gold, bold = true, modifier = Modifier.padding(end = 8.dp))
        }
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
            val title = data
            val resources = LocalResources.current
            val facts = remember(title, extra, LocalConfiguration.current) { title?.facts(extra, resources).orEmpty() }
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
                            Label(stringResource(if (failed) R.string.catalog_title_failed else R.string.catalog_loading_title),
                                16, color = Palette.muted)
                            if (failed) {
                                TitleButton(stringResource(R.string.catalog_retry), primary = true) { attempt++ }
                                TitleButton(stringResource(R.string.catalog_open_showcase), action = more)
                            }
                        }
                    }
                    return@LazyColumn
                }
                item { TitleHeader(api, id, title, wide, { watch("$path/sources") }, more) }
                val overview = title.detail("overview")
                if (overview.isNotEmpty()) item {
                    Label(overview, 16, modifier = Modifier.padding(horizontal = 18.dp), lines = Int.MAX_VALUE)
                }
                val seasons = title.parts("seasons").filter { it.optInt("number", -1) >= 0 }
                if (seasons.isNotEmpty()) item {
                    LazyRow(contentPadding = PaddingValues(horizontal = 18.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        items(seasons) { season ->
                            val number = season.optInt("number")
                            val label = if (number == 0) stringResource(R.string.catalog_specials)
                                else stringResource(R.string.catalog_season, number)
                            TitleButton(label) {
                                watch("$path?season=$number")
                            }
                        }
                    }
                }
                if (facts.isNotEmpty()) item { TitleFacts(facts, columns) }
                val cast = extra?.parts("cast").orEmpty().map { it.detail("name") }.filter { it.isNotBlank() }.take(8)
                if (cast.isNotEmpty()) item {
                    Column(Modifier.padding(horizontal = 18.dp)) {
                        Label(stringResource(R.string.catalog_cast), 20, bold = true)
                        Label(cast.joinToString(", "), 15, color = Palette.muted, modifier = Modifier.padding(top = 8.dp), lines = Int.MAX_VALUE)
                    }
                }
                val similar = extra?.parts("similar").orEmpty().filter {
                    it.detail("id").isNotBlank() && it.detail("id") != id
                }
                if (similar.isNotEmpty()) {
                    item { Label(stringResource(R.string.catalog_similar), 20, bold = true, modifier = Modifier.padding(start = ScreenInset)) }
                    posterRows(maxWidth, "similar", similar.distinctBy { it.detail("id") }, api, open)
                }
            }
        }
    }
}
