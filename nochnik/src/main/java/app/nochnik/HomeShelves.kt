package app.nochnik

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import app.torsher.androidtv.Label
import app.torsher.androidtv.PickCarousel
import kotlin.random.Random

@Composable
internal fun HomeShelves(titles: List<Title>, catalog: TmdbCatalog?, open: (Title) -> Unit) {
    val (shows, movies) = remember(titles) { titles.partition { it.tv } }
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(20.dp)) {
        CatalogShelf(R.string.movies, movies, catalog, open)
        CatalogShelf(R.string.shows, shows, catalog, open)
    }
}

@Composable
private fun CatalogShelf(label: Int, titles: List<Title>, catalog: TmdbCatalog?, open: (Title) -> Unit) {
    if (titles.isEmpty()) return
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Label(stringResource(label), 20, color = Cream, bold = true, lines = 1)
        LazyRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            items(titles, key = Title::catalogIdentity) { title ->
                Column(Modifier.width(136.dp).clip(RoundedCornerShape(12.dp))
                    .clickable(role = Role.Button) { open(title) }) {
                    Box(Modifier.fillMaxWidth().aspectRatio(2f / 3).clip(RoundedCornerShape(12.dp))) {
                        PosterArtwork(catalog, title.poster, Modifier.matchParentSize())
                        if (title.rating > 0) {
                            val score = String.format(LocalConfiguration.current.locales[0], "%.1f", title.rating)
                            Label(score, 11, color = Clay, bold = true, lines = 1,
                                modifier = Modifier.align(Alignment.BottomStart).padding(7.dp)
                                    .background(Color(0xD9000000), RoundedCornerShape(8.dp))
                                    .padding(horizontal = 7.dp, vertical = 3.dp))
                        }
                    }
                    Label(title.name, 14, color = Cream, bold = true, modifier = Modifier.padding(top = 7.dp))
                    if (title.year.isNotEmpty()) Label(title.year, 12, color = Muted, lines = 1,
                        modifier = Modifier.padding(top = 2.dp))
                }
            }
        }
    }
}

@Composable
internal fun PickCard(titles: List<Title>, catalog: TmdbCatalog?, open: (Title) -> Unit) {
    val seed = rememberSaveable { Random.nextLong() }
    var position by rememberSaveable { mutableLongStateOf(0L) }
    var returning by remember { mutableStateOf(false) }
    val picks = remember(titles, seed) {
        titles.distinctBy(Title::catalogIdentity).sortedBy(Title::catalogIdentity).shuffled(Random(seed))
    }
    if (picks.isEmpty()) return
    val canAdvance = picks.size > 1
    val next: () -> Unit = {
        returning = false
        position++
    }
    Box(Modifier.fillMaxWidth().height(354.dp).clip(Shape)) {
        PickCarousel(
            pick = picks[(position % picks.size).toInt()],
            enabled = canAdvance,
            canGoBack = position > 0,
            returning = returning,
            next = next,
            previous = {
                if (position > 0) {
                    returning = true
                    position--
                }
            },
            identity = Title::catalogIdentity,
        ) { title ->
            PickFace(title, catalog, next.takeIf { canAdvance }) { open(title) }
        }
    }
}

@Composable
private fun PickFace(title: Title, catalog: TmdbCatalog?, next: (() -> Unit)?, open: () -> Unit) {
    Box(Modifier.fillMaxSize()) {
        PosterArtwork(catalog, title.poster, Modifier.matchParentSize())
        Box(Modifier.matchParentSize().background(Brush.verticalGradient(
            0f to Color(0x1640241B), 0.30f to Color(0x5640241B),
            0.58f to Color(0xEF211813), 1f to Color(0xFF17120F),
        )))
        Column(Modifier.align(Alignment.BottomStart).fillMaxWidth().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(7.dp)) {
            val type = stringResource(if (title.tv) R.string.series else R.string.movie)
            val metadata = listOf(type, title.year).filter { it.isNotBlank() }.joinToString(" · ")
            Label(metadata, 13, color = Clay, bold = true, lines = 1)
            Label(title.name, 26, color = Cream, bold = true, lines = 2)
            if (title.description.isNotBlank()) Label(title.description, 14, color = Cream, lines = 3)
            Row(Modifier.fillMaxWidth().padding(top = 5.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PickButton(R.string.sources, Clay, Ink, Modifier.weight(1f), open)
                if (next != null) PickButton(R.string.next_pick, Color(0xFF3B2C25), Cream, Modifier.weight(1f), next)
            }
        }
    }
}

@Composable
private fun PickButton(label: Int, fill: Color, text: Color, modifier: Modifier, action: () -> Unit) {
    Box(modifier.heightIn(min = 48.dp).clip(RoundedCornerShape(24.dp)).background(fill)
        .clickable(role = Role.Button, onClick = action).padding(horizontal = 12.dp, vertical = 6.dp),
        contentAlignment = Alignment.Center) {
        Label(stringResource(label), 14, color = text, bold = true, lines = 2)
    }
}

@Composable
private fun PosterArtwork(catalog: TmdbCatalog?, path: String?, modifier: Modifier) {
    Box(modifier.background(Color(0xFF312622))) {
        if (catalog != null && path != null) key(catalog, path) {
            val poster by produceState<ImageBitmap?>(null) {
                value = catalog.poster(path)?.asImageBitmap()
            }
            poster?.let { Image(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
        }
    }
}

private fun Title.catalogIdentity(): String = "$tv:$id"
