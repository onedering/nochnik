package app.torsher.androidtv

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import org.json.JSONObject

internal val tvInset = 40.dp

@Composable
internal fun TvPicker(api: NativeCatalog, open: (String) -> Unit, close: () -> Unit) {
    var retry by remember(api) { mutableIntStateOf(0) }
    var round by remember(api) { mutableIntStateOf(0) }
    var viewer by remember(api, retry) { mutableStateOf<NativeCatalog.Viewer?>(null) }
    var blocked by remember(api, retry) { mutableStateOf(false) }
    val active = viewer.takeUnless { blocked }
    var shelves by remember(active) { mutableStateOf(emptyList<DiscoveryShelf>()) }
    var feedFailed by remember(active) { mutableStateOf(false) }
    var pick by remember(active) { mutableStateOf<DiscoveryPick?>(null) }
    var loading by remember(active, round) { mutableStateOf(true) }
    var message by remember(active, round) { mutableStateOf<Int?>(null) }

    LaunchedEffect(api, retry) {
        try {
            viewer = MineReads().read { api.viewer() }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            blocked = true
        }
    }
    LaunchedEffect(api, active) {
        if (active == null) return@LaunchedEffect
        try {
            shelves = api.suggestions(active).filter { it.items.isNotEmpty() }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (e is NativeCatalog.Failure && e.sessionChanged) blocked = true
            else feedFailed = true
        }
    }
    LaunchedEffect(api, active, round) {
        if (active == null) return@LaunchedEffect
        try {
            val filters = mapOf("type" to "movies", "language" to active.language)
            val next = api.randomPick(filters, pick?.card?.getString("id").orEmpty())
            if (next == null) {
                message = R.string.tv_pick_no_movies
            } else {
                pick = next
                loading = false
                val info = optionalData { api.title(next.card.getString("id"), active) }
                if (info != null) pick = next.copy(info = info)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (e is NativeCatalog.Failure && e.sessionChanged) blocked = true
            else message = R.string.tv_pick_failed
        } finally {
            loading = false
        }
    }

    val scroll = rememberScrollState()
    val first = remember { FocusRequester() }
    var atTop by remember { mutableStateOf(false) }
    // Only keep the selected ID. The next visit loads recommendations for the current viewer.
    var selected by rememberSaveable(api.base) { mutableStateOf("") }
    var returning by remember(api) { mutableStateOf(selected) }
    LaunchedEffect(api, blocked) { first.requestFocus() }
    LaunchedEffect(atTop) { if (atTop) scroll.animateScrollTo(0) }

    Column(Modifier.fillMaxSize().background(Palette.bg)
        .onPreviewKeyEvent { returning = ""; false }
        .verticalScroll(scroll).padding(vertical = 24.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp)) {
        val current = pick.takeUnless { blocked }
        Box(Modifier.padding(horizontal = tvInset).fillMaxWidth()
            .clip(RoundedCornerShape(CardRadius)).background(Palette.surface)) {
            val card = current?.card
            fun field(key: String) = current?.info?.valueOfField(key).orEmpty().ifBlank {
                card?.valueOfField(key).orEmpty()
            }
            val image = field("backdrop").ifBlank { field("image") }.ifBlank { field("poster") }
            if (image.isNotBlank()) {
                Art(api, image, Modifier.matchParentSize().enterContent(image))
                Box(Modifier.matchParentSize().background(Brush.horizontalGradient(
                    0f to Palette.panel, .55f to Palette.panel.copy(alpha = .88f),
                    1f to Color.Transparent
                )))
            }
            Column(Modifier.fillMaxWidth().padding(24.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Label(stringResource(R.string.pick_heading), 18, color = Gold, bold = true)
                Column(Modifier.widthIn(max = 510.dp).heightIn(min = 142.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterVertically)) {
                    val notice = message?.let { stringResource(it) }
                    Label(when {
                        blocked -> stringResource(R.string.pick_check_profile)
                        card != null -> field("title")
                        notice != null -> notice
                        else -> stringResource(R.string.tv_pick_choosing)
                    }, 30, bold = true)
                    if (card != null) {
                        val subtitle = listOf(field("year"), field("overview"))
                            .filter { it.isNotBlank() }.joinToString(" · ")
                        if (notice != null) Label(notice, 17, color = Palette.bad)
                        else if (subtitle.isNotBlank()) Label(subtitle, 17)
                    }
                }
                Row(Modifier.onFocusChanged { atTop = it.hasFocus }.focusRestorer().focusGroup(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    val primary = when {
                        card != null -> R.string.tv_pick_open
                        blocked || !loading -> R.string.pick_retry
                        else -> R.string.tv_pick_searching
                    }
                    TvAction(stringResource(primary), Modifier.focusRequester(first)) {
                        when {
                            card != null -> { selected = ""; open(card.getString("id")) }
                            blocked -> retry++
                            !loading -> round++
                        }
                    }
                    if (card != null) TvAction(stringResource(if (loading) R.string.tv_pick_searching else R.string.pick_another)) {
                        if (!loading) round++
                    }
                    TvAction(stringResource(R.string.tv_pick_back_to_server), action = close)
                }
            }
        }
        for (shelf in shelves) key(shelf.label) {
            TvShelf(api, shelf, returning) { id ->
                selected = id
                open(id)
            }
        }
        if (feedFailed) TvAction(stringResource(R.string.tv_pick_refresh_feed), Modifier.padding(start = tvInset)) {
            retry++
        }
    }
}

@Composable
internal fun TvAction(text: String, modifier: Modifier = Modifier, action: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(28.dp)
    Box(modifier.onFocusChanged { focused = it.isFocused }
        .clip(shape).background(if (focused) Palette.accentFill else Palette.surface)
        .border(if (focused) 3.dp else 1.dp, if (focused) Palette.focus else Palette.muted, shape)
        .clickable(role = Role.Button, onClick = action)
        .heightIn(min = 52.dp).padding(horizontal = 24.dp), contentAlignment = Alignment.Center) {
        Label(text, 18, color = if (focused) Palette.accentInk else Palette.text, bold = true, lines = 1)
    }
}

@Composable
private fun TvShelf(api: NativeCatalog, shelf: DiscoveryShelf, returning: String, open: (String) -> Unit) {
    TvShelf(
        api, stringResource(shelf.label), shelf.items,
        context = shelf.context?.let { stringResource(it, shelf.sourceCount) },
        returning = returning, open = open,
    )
}

@Composable
internal fun TvShelf(
    api: NativeCatalog,
    label: String,
    cards: List<JSONObject>,
    context: String? = null,
    returning: String = "",
    cardId: (JSONObject) -> String = { it.getString("id") },
    open: (String) -> Unit,
) {
    val index = if (returning.isEmpty()) -1 else cards.indexOfFirst { cardId(it) == returning }
    val list = rememberLazyListState()
    LaunchedEffect(index) { if (index >= 0) list.scrollToItem(index) }
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(Modifier.padding(horizontal = tvInset), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            Label(label, 22, bold = true)
            context?.let { Label(it, 16, color = Palette.muted) }
        }
        LazyRow(Modifier.fillMaxWidth().focusRestorer(), state = list,
            contentPadding = PaddingValues(horizontal = tvInset),
            horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            items(cards, key = cardId) { card ->
                val id = cardId(card)
                val requester = remember { FocusRequester() }
                var focused by remember { mutableStateOf(false) }
                LaunchedEffect(returning) { if (id == returning) requester.requestFocus() }
                val shape = RoundedCornerShape(CardRadius)
                Column(Modifier.width(188.dp).focusRequester(requester)
                    .onFocusChanged { focused = it.isFocused }.clip(shape)
                    .background(if (focused) Palette.accentFill else Palette.surface)
                    .border(3.dp, if (focused) Palette.accentFill else Color.Transparent, shape)
                    .clickable(role = Role.Button) { open(id) }) {
                    val image = card.valueOfField("backdrop").ifBlank { card.valueOfField("image") }
                        .ifBlank { card.valueOfField("still") }.ifBlank { card.valueOfField("poster") }
                    Art(api, image, Modifier.fillMaxWidth().aspectRatio(16f / 9))
                    Label(card.homeName(), 16, Modifier.height(64.dp).padding(10.dp),
                        color = if (focused) Palette.accentInk else Palette.text, bold = true)
                }
            }
        }
    }
}
