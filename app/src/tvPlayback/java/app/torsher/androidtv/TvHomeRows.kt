package app.torsher.androidtv

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import org.json.JSONObject

@Composable
internal fun TvHomeRows(api: NativeCatalog, mix: HomeMix, open: (String) -> Unit, fallback: () -> Unit) {
    val round = mix.round("all")
    val resources = LocalResources.current
    val configuration = LocalConfiguration.current
    var retry by remember(api, mix, round) { mutableIntStateOf(0) }
    var serverRows by remember(api, mix, round, retry, configuration) { mutableStateOf(emptyList<HomeShelfData>()) }
    var collections by remember(api, mix, round, retry, configuration) { mutableStateOf(emptyList<HomeShelfData>()) }
    var notice by remember(api, mix, round, retry, configuration) { mutableIntStateOf(0) }
    var loading by remember(api, mix, round, retry, configuration) { mutableStateOf(true) }

    LaunchedEffect(api, mix, round, retry, configuration) {
        try {
            val home = api.home("all", fresh = retry > 0)
            serverRows = home.payload.homeShelves(resources)
            when (home.payload.valueOfField("catalogError")) {
                "" -> {
                    val continuing = serverRows.filter { it.kind == "continue" }
                    val existing = continuing.flatMap { it.cards }.mapTo(mutableSetOf(), JSONObject::homeId)
                    for (topic in homeTopics("all", mix.seed, round).take(3)) {
                        try {
                            val cards = home.extras.load(topic, existing) {
                                api.grid(null, topic.type, previous = home.viewer, genre = topic.genre).items
                            }
                            if (cards.isNotEmpty()) collections += HomeShelfData(topic.label(resources), "posters", cards)
                        } catch (e: Exception) {
                            currentCoroutineContext().ensureActive()
                            if (e is NativeCatalog.Failure && e.sessionChanged) throw e
                            notice = R.string.catalog_unavailable
                        }
                    }
                }
                "notConfigured" -> notice = R.string.catalog_not_configured
                else -> notice = R.string.catalog_unavailable
            }
        } catch (_: Exception) {
            currentCoroutineContext().ensureActive()
            serverRows = emptyList()
            collections = emptyList()
            notice = R.string.catalog_section_failed
        } finally {
            loading = false
        }
    }

    val rows = remember(serverRows, collections, loading) {
        val (resume, rest) = serverRows.partition { it.kind == "continue" }
        resume + collections + if (loading) emptyList() else rest
    }
    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(vertical = 24.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp),
    ) {
        itemsIndexed(rows, key = { index, shelf -> "${shelf.kind}:$index:${shelf.label}" }) { _, shelf ->
            TvShelf(api, shelf.label, shelf.cards.distinctBy { it.homeId() }, cardId = { it.homeId() }, open = open)
        }
        if (loading || notice != 0 || rows.isEmpty()) item(key = "status") {
            Column(
                Modifier.padding(horizontal = tvInset),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                val message = when {
                    loading -> R.string.catalog_loading_collections
                    notice != 0 -> notice
                    else -> R.string.catalog_section_empty
                }
                Label(stringResource(message), 18, color = Palette.muted)
                if (!loading) {
                    if (notice != 0 && notice != R.string.catalog_not_configured) {
                        TvAction(stringResource(R.string.catalog_retry)) { retry++ }
                    }
                    TvAction(stringResource(R.string.catalog_open_showcase), action = fallback)
                }
            }
        }
    }
}
