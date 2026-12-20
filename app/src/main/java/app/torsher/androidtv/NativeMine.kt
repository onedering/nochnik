package app.torsher.androidtv

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import org.json.JSONObject
import kotlin.math.ceil

private val mineSurface = Color(0xFF151820)
private val mineText = Color(0xFFB2BBC9)
private data class MineViewer(val id:String,val language:String)

private suspend fun NativeCatalog.mineViewer(): MineViewer {
    val profiles=get("/api/profiles")
    val id=profiles.optString("currentId")
    if (!profiles.optBoolean("selected") || profiles.isNull("currentId") || id.isBlank())
        throw NativeCatalog.Failure(403)
    val items=profiles.getJSONArray("items")
    val profile=(0 until items.length()).firstNotNullOfOrNull { i ->
        items.optJSONObject(i)?.takeIf { it.optString("id")==id }
    } ?: throw NativeCatalog.Failure(409)
    val lang=profile.optString("language").replace('_','-')
    return MineViewer(id,lang.takeIf { it.matches(Regex("[a-z]{2}-[A-Z]{2}")) } ?: "ru-RU")
}

@Composable
private fun ResumeTile(api:NativeCatalog,row:JSONObject,open:(String)->Unit) {
    val id=row.getString("titleId")
    val meta=row.optJSONObject("metadata")
    val cycle=row.optJSONObject("cycle")?.takeIf { it.optString("state")=="active" }
    val cursor=if(cycle!=null) cycle.optJSONObject("resume") else row.optJSONObject("normalResume")
    val duration=cursor?.optDouble("duration",0.0) ?: 0.0
    val position=cursor?.optDouble("position",0.0) ?: 0.0
    val next=cursor?.optBoolean("next")==true
    val episode=cursor?.optInt("episode") ?: 0
    val title=meta?.takeUnless { it.isNull("title") }?.optString("title")?.takeIf { it.isNotBlank() } ?: id
    val detail=listOfNotNull(
        if(cycle!=null) "Пересмотр" else null,
        if(episode>0) "S${cursor?.optInt("season")}E$episode" else null,
        when {
            next -> "Следующая серия"
            duration>position -> "Ещё ${ceil((duration-position)/60).toInt()} мин"
            else -> null
        }
    ).joinToString(" · ")
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(mineSurface)
        .clickable(role=Role.Button) { open(id) }.padding(12.dp),
        horizontalArrangement=Arrangement.spacedBy(14.dp), verticalAlignment=Alignment.CenterVertically) {
        Art(api,meta?.optString("poster").orEmpty(),Modifier.width(82.dp).aspectRatio(2f/3).clip(RoundedCornerShape(10.dp)))
        Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(7.dp)) {
            Label(title,17,Color.White,true)
            if(detail.isNotBlank()) Label(detail,14,Gold)
            if(meta!=null && !meta.isNull("episodeTitle") && meta.optString("episodeTitle").isNotBlank())
                Label(meta.optString("episodeTitle"),13,mineText)
            if(!next && duration>0) {
                val share=(position/duration).toFloat().coerceIn(0f,1f)
                Box(Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(3.dp)).background(Color(0xFF383D46))) {
                    Box(Modifier.fillMaxWidth(share).fillMaxHeight().background(Gold))
                }
            }
        }
    }
}

@Composable
private fun MineButton(text:String,action:()->Unit) {
    Box(Modifier.clip(RoundedCornerShape(24.dp)).background(mineSurface)
        .clickable(role=Role.Button,onClick=action).heightIn(min=48.dp).padding(horizontal=14.dp),
        contentAlignment=Alignment.Center) { Label(text,14,Gold,true) }
}

@Composable
fun NativeMine(api:NativeCatalog,mode:String,open:(String)->Unit,fallback:()->Unit) {
    val resume=mode=="continue"
    key(api,mode) {
        var viewer by remember { mutableStateOf<MineViewer?>(null) }
        var entries by remember { mutableStateOf(emptyList<JSONObject>()) }
        var loading by remember { mutableStateOf(true) }
        var failed by remember { mutableStateOf(false) }
        var more by remember { mutableStateOf(false) }
        var request by remember { mutableIntStateOf(0) }
        LaunchedEffect(request) {
            loading=true
            failed=false
            try {
                val active=api.mineViewer()
                if(viewer!=active) entries=emptyList()
                viewer=active
                val query=mapOf("offset" to entries.size.toString(),"language" to active.language,
                    "kind" to "all","sort" to "added","rating" to "any")
                val data=if(resume) api.get("/api/mine/v1/continue",query+mapOf(
                    "expectedProfileId" to active.id,"state" to "normal"))
                else api.get("/api/mine/items",query+("section" to "watchlist"))
                // The watchlist endpoint uses the session and has no profile query parameter.
                if((data.has("profileId") && data.optString("profileId")!=active.id) || api.mineViewer()!=active)
                    throw NativeCatalog.Failure(409)
                val page=data.getJSONArray("items")
                val keyName=if(resume) "titleId" else "id"
                val batch=(0 until page.length()).map { i ->
                    page.getJSONObject(i).also { require(!it.isNull(keyName) && it.getString(keyName).isNotBlank()) }
                }
                entries=entries+batch
                more=batch.isNotEmpty() && entries.size<data.optInt("total",entries.size)
            } catch(e:CancellationException) { throw e }
            catch(_:Exception) {
                entries=emptyList()
                failed=true
                more=false
            } finally { loading=false }
        }
        Column(Modifier.fillMaxSize().background(Color.Black)) {
            Row(Modifier.fillMaxWidth().padding(16.dp),verticalAlignment=Alignment.CenterVertically,
                horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                Label(if(resume) "Продолжить" else "Буду смотреть",21,Color.White,true,Modifier.weight(1f))
                MineButton("Все разделы",fallback)
            }
            LazyVerticalGrid(columns=GridCells.Adaptive(if(resume) 300.dp else 112.dp),
                modifier=Modifier.fillMaxSize(),contentPadding=PaddingValues(start=14.dp,end=14.dp,bottom=28.dp),
                horizontalArrangement=Arrangement.spacedBy(10.dp),verticalArrangement=Arrangement.spacedBy(14.dp)) {
                items(entries) { item ->
                    if(resume) ResumeTile(api,item,open)
                    else Box(Modifier.fillMaxWidth(),contentAlignment=Alignment.TopCenter) { Poster(api,item,open) }
                }
                item(span={ GridItemSpan(maxLineSpan) }) {
                    Column(Modifier.fillMaxWidth().padding(vertical=12.dp),horizontalAlignment=Alignment.CenterHorizontally,
                        verticalArrangement=Arrangement.spacedBy(14.dp)) {
                        when {
                            loading -> Label("Загружаем…",15,mineText)
                            failed -> {
                                Label("Список недоступен. Проверь профиль.",15,mineText)
                                MineButton("Повторить") { request++ }
                            }
                            entries.isEmpty() -> Label(if(resume) "Здесь появятся начатые фильмы и сериалы."
                                else "Добавляй фильмы и сериалы в «Буду смотреть».",15,mineText,lines=3)
                            more -> MineButton("Показать ещё") { request++ }
                        }
                    }
                }
            }
        }
    }
}
