package app.torsher.androidtv

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import org.json.JSONObject

private val sections = linkedMapOf(
    "all" to "Главное", "movies" to "Фильмы", "series" to "Сериалы",
    "library" to "Библиотека", "catalog" to "Каталог"
)
private val mutedHome = Palette.muted
private val surfaceHome = Palette.surface
private val shelfNames = mapOf(
    "continue" to "Продолжить просмотр", "trending" to "Топ-10 сегодня",
    "trendingMovies" to "Топ-10 фильмов сегодня", "trendingSeries" to "Топ-10 сериалов сегодня",
    "popularMovies" to "Популярные фильмы", "popularSeries" to "Популярные сериалы",
    "russianSeries" to "Русские сериалы", "nowPlaying" to "Сейчас в кино",
    "onTheAir" to "Сейчас в эфире", "topRatedMovies" to "Лучшие фильмы",
    "topRatedSeries" to "Лучшие сериалы", "newEpisodes" to "Новые серии",
    "watchlist" to "Позже", "library" to "Моя библиотека", "libraryRecent" to "Недавно добавлено",
    "libraryRecentlyAdded" to "Недавно в библиотеке", "libraryMovies" to "Фильмы",
    "librarySeries" to "Сериалы", "themeSpace" to "Про космос", "themeZombies" to "Зомби",
    "themeVampires" to "Вампиры", "themeDetectives" to "Детективы", "themeSpies" to "Шпионы",
    "themeDisasters" to "Катастрофы", "themeWar" to "Про войну", "themeWesterns" to "Вестерны"
)

private fun JSONObject.fieldHome(key: String) = if (isNull(key)) "" else optString(key).trim()
private fun JSONObject.homeId() = fieldHome("titleId").ifEmpty { fieldHome("id") }
private fun JSONObject.homeName() = fieldHome("title").ifEmpty { fieldHome("originalTitle") }
private fun JSONObject.picture(vararg fields: String) =
    fields.firstNotNullOfOrNull { fieldHome(it).ifBlank { null } }.orEmpty()
private fun JSONObject.homeItems(field: String = "items"): List<JSONObject> {
    val array = optJSONArray(field) ?: return emptyList()
    return (0 until array.length()).mapNotNull { array.optJSONObject(it) }
}

private data class Shelf(val label: String, val kind: String, val cards: List<JSONObject>)

private fun JSONObject.shelves() = homeItems("rows").mapNotNull { row ->
    val kind = row.fieldHome("kind")
    if (kind in listOf("files","releases")) return@mapNotNull null
    val items = row.homeItems(if (kind == "episodes") "episodes" else "items")
        .filter { it.homeId().isNotBlank() }
    if (items.isEmpty()) return@mapNotNull null
    val title = row.fieldHome("title")
    val name = row.fieldHome("name").ifBlank {
        shelfNames[title.substringAfterLast('.')] ?: shelfNames[row.fieldHome("id")]
        ?: title.takeIf { it.isNotBlank() && !it.startsWith("home.") } ?: "Подборка"
    }
    Shelf(name,kind,items)
}

private fun JSONObject.captionHome(): String {
    val duration = optDouble("duration",0.0)
    val left = duration - optDouble("position",0.0)
    return listOfNotNull(
        if (optInt("episode") > 0) "S${optInt("season")}E${optInt("episode")}" else null,
        when {
            optBoolean("next") -> "Следующая серия"
            left > 0 -> "Ещё ${kotlin.math.ceil(left/60).toInt()} мин"
            else -> fieldHome("year").takeIf { it.isNotBlank() }
        }
    ).joinToString(" · ")
}

@Composable
fun Poster(api: NativeCatalog, card: JSONObject, open: (String) -> Unit) {
    HomeTile(api,card,false,open)
}

@Composable
private fun HomeTile(api: NativeCatalog, card: JSONObject, wide: Boolean, open: (String) -> Unit) {
    val path = if (wide) card.picture("image","backdrop","poster") else card.picture("poster","image","backdrop")
    Column(Modifier.width(if (wide) 218.dp else 136.dp)
        .clip(RoundedCornerShape(12.dp)).clickable(role = Role.Button) { open(card.homeId()) }) {
        Box(Modifier.fillMaxWidth().aspectRatio(if (wide) 16f/9 else 2f/3)
            .clip(RoundedCornerShape(12.dp)).background(surfaceHome)) {
            if (path.isNotBlank()) Art(api,path,Modifier.fillMaxSize())
            else Label(card.homeName(),14,color = mutedHome,bold = true,modifier = Modifier.padding(12.dp),lines = 4)
            val rating = card.optJSONArray("posterRatings")?.optJSONObject(0)
            if (!wide && rating != null && rating.optDouble("value",0.0)>0) {
                Label(rating.fieldHome("source").uppercase()+" "+rating.fieldHome("value"),11,color = Gold,bold = true,
                    modifier = Modifier.align(Alignment.BottomStart).padding(7.dp).background(Color(0xD9000000),RoundedCornerShape(8.dp))
                        .padding(horizontal=7.dp,vertical=3.dp),lines = 1)
            }
            val duration = card.optDouble("duration",0.0)
            if (wide && duration>0 && !card.optBoolean("next")) {
                val share = (card.optDouble("position",0.0)/duration).toFloat().coerceIn(0f,1f)
                Box(Modifier.align(Alignment.BottomStart).fillMaxWidth().height(4.dp).background(Color(0x77FFFFFF))) {
                    Box(Modifier.fillMaxWidth(share).fillMaxHeight().background(Gold))
                }
            }
        }
        Label(card.homeName(),14,color = Color.White,bold = true,modifier = Modifier.padding(top=7.dp),lines = if (wide) 1 else 2)
        val info = card.captionHome()
        if (info.isNotEmpty()) Label(info,12,color = mutedHome,bold = false,modifier = Modifier.padding(top=2.dp),lines = 1)
    }
}

@Composable
private fun HeroHome(api: NativeCatalog, viewer: NativeCatalog.Viewer, card: JSONObject, open: (String) -> Unit) {
    val id = card.homeId()
    var details by remember(api,viewer,id) { mutableStateOf(card) }
    LaunchedEffect(api,viewer,id) {
        try { details = api.title(id, viewer) }
        catch (e: CancellationException) { throw e }
        catch (_: Exception) { /* The original poster still opens its title. */ }
    }
    val path = details.picture("backdrop","image","poster").ifBlank { card.picture("backdrop","image","poster") }
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val heroHeight = if (maxWidth>650.dp) 318.dp else 344.dp
        Box(Modifier.fillMaxWidth().height(heroHeight).clickable(role=Role.Button) { open(id) }) {
            if (path.isNotBlank()) Art(api,path,Modifier.fillMaxSize())
            Box(Modifier.fillMaxSize().background(Brush.verticalGradient(
                0f to Color.Transparent, .38f to Color(0x22000000), .84f to Color(0xED000000), 1f to Color.Black)))
            Column(Modifier.align(Alignment.BottomStart).widthIn(max=550.dp).padding(horizontal=18.dp,vertical=14.dp)) {
                Label(card.homeName(),26,color = Color.White,bold = true,lines=2)
                val description=details.fieldHome("overview")
                if (description.isNotEmpty()) Label(description,14,color = Color(0xFFDFE1E6),bold = false,modifier = Modifier.padding(top=6.dp),lines = 2)
                Label("Подробнее",15,color = Color.Black,bold = true,modifier = Modifier.padding(top=14.dp)
                    .background(Gold,RoundedCornerShape(24.dp)).padding(horizontal=26.dp,vertical=11.dp),lines = 1)
            }
        }
    }
}

@Composable
private fun HomeAction(text:String, action:()->Unit) {
    Box(Modifier.clip(RoundedCornerShape(24.dp)).background(surfaceHome)
        .clickable(role=Role.Button,onClick=action).heightIn(min=48.dp).padding(horizontal=18.dp),
        contentAlignment=Alignment.Center) { Label(text,14,color = Gold,bold = true) }
}

@Composable
private fun StatusHome(message:String, retry:(()->Unit)?=null, fallback:(()->Unit)?=null) {
    Column(Modifier.fillMaxWidth().padding(24.dp),horizontalAlignment=Alignment.CenterHorizontally,
        verticalArrangement=Arrangement.spacedBy(14.dp)) {
        Label(message,16,color = mutedHome)
        if (retry!=null) HomeAction("Повторить",retry)
        if (fallback!=null) HomeAction("Открыть в витрине",fallback)
    }
}

@Composable
private fun RowsHome(api:NativeCatalog,mode:String,open:(String)->Unit,refresh:Int,fallback:()->Unit) {
    var page by remember(api,mode) { mutableStateOf<NativeCatalog.Home?>(null) }
    var failed by remember(api,mode) { mutableStateOf(false) }
    var attempt by remember { mutableIntStateOf(0) }
    LaunchedEffect(api,mode,attempt,refresh) {
        failed=false
        try { page=api.home(mode) }
        catch(e:CancellationException){ throw e }
        catch(_:Exception){ failed=true }
    }
    val current = page
    val loaded = remember(current) { current?.payload?.shelves() }
    when {
        failed -> StatusHome("Не удалось загрузить раздел",{attempt++},fallback)
        current==null || loaded==null -> StatusHome("Загружаем подборки…")
        loaded.isEmpty() -> StatusHome("В этом разделе пока нет тайтлов",fallback=fallback)
        else -> LazyColumn(Modifier.fillMaxSize(),contentPadding=PaddingValues(bottom=32.dp),
            verticalArrangement=Arrangement.spacedBy(18.dp)) {
            val hero=loaded.firstOrNull { it.kind=="top10" || it.kind=="posters" }?.cards?.firstOrNull()
            if(hero!=null && mode!="library") item { HeroHome(api,current.viewer,hero,open) }
            items(loaded) { shelf ->
                Column {
                    Label(shelf.label,19,color = Color.White,bold = true,modifier = Modifier.padding(horizontal=16.dp,vertical=10.dp))
                    LazyRow(horizontalArrangement=Arrangement.spacedBy(12.dp),contentPadding=PaddingValues(horizontal=16.dp)) {
                        items(shelf.cards) { card -> HomeTile(api,card,shelf.kind=="continue" || shelf.kind=="episodes",open) }
                    }
                }
            }
            if (mode=="library") item {
                Box(Modifier.padding(horizontal=16.dp)) { HomeAction("Все файлы библиотеки",fallback) }
            }
        }
    }
}

@Composable
private fun GridHome(api:NativeCatalog,search:Boolean,open:(String)->Unit,fallback:()->Unit) {
    var text by rememberSaveable { mutableStateOf("") }
    var type by rememberSaveable { mutableStateOf("movies") }
    val query=text.trim()
    val focus=LocalFocusManager.current
    if(search){
        val keyboard = LocalSoftwareKeyboardController.current
        val input = LocalInputModeManager.current
        BasicTextField(
            value=text,onValueChange={text=it},singleLine=true,
            modifier=Modifier.fillMaxWidth().padding(16.dp).clip(RoundedCornerShape(CardRadius))
                .background(surfaceHome).padding(horizontal=16.dp,vertical=14.dp),
            textStyle=TextStyle(color=Color.White,fontSize=17.sp),
            cursorBrush=SolidColor(Gold),keyboardOptions=KeyboardOptions(imeAction=ImeAction.Search),
            keyboardActions=KeyboardActions(onSearch={
                keyboard?.hide()
                if (input.inputMode != InputMode.Keyboard || !focus.moveFocus(FocusDirection.Down)) {
                    focus.clearFocus(force = true)
                }
            }),
            decorationBox={ field ->
                Row(verticalAlignment=Alignment.CenterVertically) {
                    Box(Modifier.weight(1f)) {
                        if(text.isEmpty()) Label("Фильмы и сериалы",16,color = mutedHome,lines=1)
                        field()
                    }
                    if(text.isNotEmpty()) Label("Очистить",13,color = Gold,bold = true,modifier = Modifier.clickable { text="" })
                }
            })
    } else {
        Row(Modifier.padding(12.dp),horizontalArrangement=Arrangement.spacedBy(8.dp)){
            for((value,name) in listOf("movies" to "Фильмы","series" to "Сериалы")){
                Label(name,15,color = if(type==value) Color.Black else Color.White,bold = true,modifier = Modifier
                    .clip(RoundedCornerShape(24.dp)).background(if(type==value) Gold else surfaceHome)
                    .clickable { type=value }.padding(horizontal=18.dp,vertical=12.dp))
            }
        }
    }
    val emptySearch=search&&query.isBlank()
    if(emptySearch) Label("В тренде",19,color = Color.White,bold = true,modifier = Modifier.padding(start=16.dp,bottom=12.dp))
    key(api,query,type) {
        var cards by remember { mutableStateOf(emptyList<JSONObject>()) }
        var page by remember { mutableIntStateOf(1) }
        var pages by remember { mutableIntStateOf(1) }
        var retry by remember { mutableIntStateOf(0) }
        var loading by remember { mutableStateOf(true) }
        var failed by remember { mutableStateOf(false) }
        val state=rememberLazyGridState()
        LaunchedEffect(page,retry) {
            loading=true
            failed=false
            try {
                val batch=when {
                    emptySearch -> api.get("/api/catalog/trending",mapOf("language" to "ru-RU")).homeItems()
                    search -> { delay(330); api.search(query) }
                    else -> {
                        val response=api.get("/api/catalog/discover",mapOf("language" to "ru-RU",
                            "type" to type,"sort" to "popularity","page" to page.toString()))
                        pages=response.optInt("totalPages",1).coerceIn(1,500)
                        response.homeItems()
                    }
                }
                cards=(cards+batch).filter { it.homeId().isNotBlank() }.distinctBy { it.homeId() }
            } catch(e:CancellationException){ throw e }
            catch(_:Exception){ failed=true }
            finally { loading=false }
        }
        when {
            cards.isEmpty()&&failed -> StatusHome("Не удалось загрузить каталог",{retry++},fallback)
            cards.isEmpty()&&loading -> StatusHome(if(search&&!emptySearch) "Ищем…" else "Загружаем…")
            cards.isEmpty() -> StatusHome("Ничего не найдено")
            else -> LazyVerticalGrid(columns=GridCells.Adaptive(112.dp),state=state,
                modifier=Modifier.fillMaxSize(),contentPadding=PaddingValues(14.dp),
                horizontalArrangement=Arrangement.spacedBy(10.dp),verticalArrangement=Arrangement.spacedBy(16.dp)) {
                items(cards,key={it.homeId()}) { card ->
                    Box(Modifier.fillMaxWidth(),contentAlignment=Alignment.TopCenter) {
                        Poster(api,card) { focus.clearFocus();open(it) }
                    }
                }
                if (!search&&(loading||failed||page<pages)) item(span={androidx.compose.foundation.lazy.grid.GridItemSpan(maxLineSpan)}) {
                    Box(Modifier.fillMaxWidth(),contentAlignment=Alignment.Center) {
                        when {
                            failed -> HomeAction("Повторить") { retry++ }
                            loading -> Label("Загружаем…",15,color = mutedHome)
                            else -> HomeAction("Показать ещё") { page++ }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun NativeHome(api:NativeCatalog,mode:String,change:(String)->Unit,open:(String)->Unit,refresh:Int=0,fallback:()->Unit) {
    val index=sections.keys.indexOf(mode)
    val latestChange by rememberUpdatedState(change)
    val gesture=if(index<0) Modifier else Modifier.pointerInput(mode){
        var distance=0f
        detectHorizontalDragGestures(
            onDragStart={ distance=0f },
            onDragEnd={
                val direction=when {
                    distance < -60.dp.toPx() -> 1
                    distance > 60.dp.toPx() -> -1
                    else -> 0
                }
                if(direction!=0) sections.keys.elementAtOrNull(index+direction)?.let { latestChange(it) }
            }
        ) { _,dx -> distance+=dx }
    }
    val holder=androidx.compose.runtime.saveable.rememberSaveableStateHolder()
    Column(Modifier.fillMaxSize().background(Color.Black).then(gesture)) {
        if(index>=0) {
            val state=rememberLazyListState()
            LaunchedEffect(index) {
                val item=state.layoutInfo.visibleItemsInfo.firstOrNull { it.index==index }
                if(item==null || item.offset<0 || item.offset+item.size>state.layoutInfo.viewportEndOffset)
                    state.animateScrollToItem((index-1).coerceAtLeast(0))
            }
            LazyRow(state=state,modifier=Modifier.fillMaxWidth(),contentPadding=PaddingValues(horizontal=6.dp),
                horizontalArrangement=Arrangement.SpaceEvenly) {
                items(sections.keys.toList()) { id ->
                    val active=id==mode
                    Column(Modifier.semantics { selected=active }.clickable(role=Role.Tab) { change(id) }
                        .padding(horizontal=9.dp,vertical=6.dp),horizontalAlignment=Alignment.CenterHorizontally) {
                        Label(sections.getValue(id),15,color = if(active) Color.White else mutedHome,bold = true,
                            modifier = Modifier.padding(vertical=8.dp),lines = 1)
                        Box(Modifier.width(32.dp).height(3.dp).background(if(active) Gold else Color.Transparent,RoundedCornerShape(3.dp)))
                    }
                }
            }
        }
        holder.SaveableStateProvider(mode) {
            Column(Modifier.fillMaxSize()) {
                when(mode){
                    "catalog","search" -> GridHome(api,mode=="search",open,fallback)
                    else -> RowsHome(api,mode,open,refresh,fallback)
                }
            }
        }
    }
}
