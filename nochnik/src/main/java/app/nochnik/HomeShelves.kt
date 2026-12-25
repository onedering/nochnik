package app.nochnik

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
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
import app.torsher.androidtv.R as TouchR

@Composable
internal fun HomeShelves(titles: List<Title>, catalog: TmdbCatalog?, open: (Title) -> Unit) {
    val (shows, movies) = remember(titles) { titles.partition { it.tv } }
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(18.dp)) {
        CatalogShelf(R.string.movies, movies, catalog, panelColor(false), open = open)
        CatalogShelf(R.string.shows, shows, catalog, panelColor(false), open = open)
    }
}

@Composable
internal fun CatalogShelf(
    label: Int, titles: List<Title>, catalog: TmdbCatalog?, panel: Color,
    wide: Boolean = false, library: NightLibrary? = null, open: (Title) -> Unit,
) {
    if (titles.isEmpty()) return
    Column(Modifier.fillMaxWidth()) {
        Label(stringResource(label), 19, color = Cream, bold = true,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp))
        LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp),
            contentPadding = PaddingValues(horizontal = 16.dp)) {
            items(titles, key = Title::catalogIdentity) { title ->
                BrowseTile(title, catalog, panel, Modifier.width(if (wide) 218.dp else 136.dp), wide,
                    progress = library?.continueProgress(title), minutes = library?.continueMinutes(title)) { open(title) }
            }
        }
    }
}

@Composable
internal fun BrowseTile(
    title: Title, catalog: TmdbCatalog?, panel: Color, modifier: Modifier = Modifier,
    wide: Boolean = false, progress: Float? = null, minutes: Int? = null, open: () -> Unit,
) {
    val shape = RoundedCornerShape(12.dp)
    val backdrop = title.backdrop.takeIf { wide }
    Column(modifier.clip(shape).clickable(role = Role.Button, onClick = open)) {
        Box(Modifier.fillMaxWidth().aspectRatio(if (wide) 16f / 9 else 2f / 3).clip(shape).background(panel)) {
            PosterArtwork(catalog, backdrop ?: title.poster, Modifier.matchParentSize(),
                fallback = panel, wide = backdrop != null)
            if (!wide && title.rating > 0) {
                val score = browseScore(title.rating)
                Label("TMDB $score", 11, color = Clay, bold = true, lines = 1,
                    modifier = Modifier.align(Alignment.BottomStart).padding(7.dp)
                        .background(Color(0xD9000000), RoundedCornerShape(8.dp))
                        .padding(horizontal = 7.dp, vertical = 3.dp))
            }
            if (wide && progress != null) {
                Box(Modifier.align(Alignment.BottomStart).fillMaxWidth().height(4.dp)
                    .background(Color.White.copy(alpha = .46f))) {
                    Box(Modifier.fillMaxWidth(progress.coerceIn(0f, 1f)).fillMaxHeight().background(Clay))
                }
            }
        }
        Label(title.name, 14, color = Cream, bold = true, lines = if (wide) 1 else 2,
            modifier = Modifier.padding(top = 7.dp))
        val caption = if (minutes != null) stringResource(TouchR.string.catalog_minutes_left, minutes) else title.year
        if (caption.isNotEmpty()) Label(caption, 12, color = Muted, lines = 1,
            modifier = Modifier.padding(top = 2.dp))
    }
}

@Composable
internal fun BrowseHero(title: Title, catalog: TmdbCatalog?, panel: Color, open: () -> Unit) {
    val background = if (panel == panelColor(true)) Color.Black else Ink
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        Box(Modifier.fillMaxWidth().height(if (maxWidth > 650.dp) 318.dp else 344.dp)
            .clickable(role = Role.Button, onClick = open)) {
            PosterArtwork(catalog, title.backdrop ?: title.poster, Modifier.matchParentSize(), panel,
                alignment = Alignment.TopCenter, wide = title.backdrop != null)
            Box(Modifier.align(Alignment.BottomStart).fillMaxWidth()
                .background(Brush.verticalGradient(0f to background.copy(alpha = 0f),
                    .3f to background.copy(alpha = .8f), 1f to background)).padding(top = 96.dp)) {
                Column(Modifier.widthIn(max = 550.dp).padding(horizontal = 18.dp, vertical = 14.dp)) {
                    Label(title.name, 26, color = Cream, bold = true, lines = 2)
                    if (title.description.isNotBlank()) Label(title.description, 14, color = Cream, lines = 2,
                        modifier = Modifier.padding(top = 6.dp))
                    Label(stringResource(TouchR.string.catalog_details), 15, color = Ink, bold = true, lines = 1,
                        modifier = Modifier.padding(top = 14.dp).background(Clay, RoundedCornerShape(24.dp))
                            .padding(horizontal = 26.dp, vertical = 11.dp))
                }
            }
        }
    }
}

@Composable
internal fun PosterArtwork(
    catalog: TmdbCatalog?, path: String?, modifier: Modifier, fallback: Color = Color(0xFF343432),
    contentScale: ContentScale = ContentScale.Crop, alignment: Alignment = Alignment.Center,
    wide: Boolean = false,
) {
    Box(modifier.background(fallback)) {
        if (catalog != null && path != null) key(catalog, path, wide) {
            val poster by produceState<ImageBitmap?>(null) {
                value = catalog.poster(path, wide)?.asImageBitmap()
            }
            poster?.let { Image(it, null, Modifier.fillMaxSize(), alignment = alignment, contentScale = contentScale) }
        }
    }
}

@Composable
internal fun browseScore(rating: Double) = String.format(LocalConfiguration.current.locales[0], "%.1f", rating)

internal fun Title.catalogIdentity(): String = "$tv:$id"
