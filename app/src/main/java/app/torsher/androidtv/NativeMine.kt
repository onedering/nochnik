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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.ceil

private fun JSONObject.watchedPoster(ratingLabel: String): JSONObject {
    val id = getString("titleId")
    val meta = optJSONObject("metadata")
    val title = meta?.takeUnless { it.isNull("title") }?.optString("title")?.takeIf { it.isNotBlank() }
    val card = JSONObject().put("id", id).put("title", title ?: id)
        .put("year", meta?.opt("year")).put("poster", meta?.opt("poster"))
    val rating = optInt("ownRating")
    if (rating in 1..10) {
        val badge = JSONObject().put("source", ratingLabel).put("value", rating)
        card.put("posterRatings", JSONArray().put(badge))
    }
    return card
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
        if(cycle!=null) stringResource(R.string.catalog_rewatch) else null,
        if(episode>0) stringResource(R.string.catalog_episode_code, cursor?.optInt("season") ?: 0, episode) else null,
        when {
            next -> stringResource(R.string.catalog_next_episode)
            duration>position -> stringResource(R.string.catalog_minutes_left, ceil((duration-position)/60).toInt())
            else -> null
        }
    ).joinToString(" · ")
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(CardRadius)).background(Palette.surface)
        .clickable(role=Role.Button) { open(id) }.padding(12.dp),
        horizontalArrangement=Arrangement.spacedBy(14.dp), verticalAlignment=Alignment.CenterVertically) {
        Art(api,meta?.optString("poster").orEmpty(),Modifier.width(82.dp).aspectRatio(2f/3).clip(RoundedCornerShape(10.dp)))
        Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(7.dp)) {
            Label(title,17,bold = true)
            if(detail.isNotBlank()) Label(detail,14,color = Gold)
            if(meta!=null && !meta.isNull("episodeTitle") && meta.optString("episodeTitle").isNotBlank())
                Label(meta.optString("episodeTitle"),13,color = Palette.muted)
            if(!next && duration>0) {
                val share=(position/duration).toFloat().coerceIn(0f,1f)
                Box(Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(3.dp)).background(Palette.glass)) {
                    Box(Modifier.fillMaxWidth(share).fillMaxHeight().background(Gold))
                }
            }
        }
    }
}

@Composable
private fun MineButton(text:String,action:()->Unit) {
    Box(Modifier.clip(RoundedCornerShape(24.dp)).background(Palette.surface)
        .clickable(role=Role.Button,onClick=action).heightIn(min=48.dp).padding(horizontal=14.dp),
        contentAlignment=Alignment.Center) { Label(text,14,color = Gold,bold = true) }
}

@Composable
fun NativeMine(api:NativeCatalog,mode:String,open:(String)->Unit,fallback:()->Unit) {
    val resume=mode=="continue"
    val watched=mode=="watched"
    key(api,mode) {
        var viewer by remember { mutableStateOf<NativeCatalog.Viewer?>(null) }
        var entries by remember { mutableStateOf(emptyList<JSONObject>()) }
        var loading by remember { mutableStateOf(true) }
        var failed by remember { mutableStateOf(false) }
        var more by remember { mutableStateOf(false) }
        var request by remember { mutableIntStateOf(0) }
        LaunchedEffect(request) {
            loading=true
            failed=false
            try {
                val reads = MineReads()
                val active = reads.read { api.viewer() }
                if(viewer!=active) entries=emptyList()
                viewer=active
                val guestResume = resume && active.guest
                val pageQuery=mapOf("offset" to entries.size.toString(),"language" to active.language,
                    "sort" to "added")
                val query=pageQuery+mapOf("kind" to "all","rating" to "any")
                val data = reads.read {
                    when {
                        watched -> api.get("/api/mine/v1/watched",pageQuery+mapOf(
                            "expectedProfileId" to active.id,"limit" to "40"))
                        guestResume -> api.get("/api/home/continue", mapOf(
                            "mode" to "all", "language" to active.language,
                            "personalContinue" to "1", "expectedProfileId" to active.id))
                        resume -> api.get("/api/mine/v1/continue",query+mapOf(
                            "expectedProfileId" to active.id,"state" to "normal"))
                        else -> api.get("/api/mine/items",query+("section" to "watchlist"))
                    }
                }
                // Watched guarantees the requested profile. The watchlist uses only the session.
                if ((watched || data.has("profileId")) && data.optString("profileId") != active.id)
                    throw NativeCatalog.Failure(409)
                if (!watched && reads.read { api.viewer() } != active) throw NativeCatalog.Failure(409)
                val page=data.getJSONArray("items")
                val keyName=if(watched || (resume && !guestResume)) "titleId" else "id"
                val batch=(0 until page.length()).map { i ->
                    val item=page.getJSONObject(i)
                    require(!item.isNull(keyName) && item.getString(keyName).isNotBlank())
                    item
                }
                entries=entries+batch
                more=!guestResume && batch.isNotEmpty() && entries.size<data.optInt("total",entries.size)
            } catch(e:CancellationException) { throw e }
            catch(e:Exception) {
                if (!e.isTemporaryMineFailure()) entries=emptyList()
                failed=true
                more=false
            } finally { loading=false }
        }
        Column(Modifier.fillMaxSize().background(Palette.bg)) {
            Row(Modifier.fillMaxWidth().padding(16.dp),verticalAlignment=Alignment.CenterVertically,
                horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                val title = when {
                    watched -> R.string.stats_watched
                    resume -> R.string.catalog_resume
                    else -> R.string.stats_watchlist
                }
                Label(stringResource(title),21,bold = true,modifier = Modifier.weight(1f))
                MineButton(stringResource(R.string.catalog_all_sections),fallback)
            }
            val detailed = resume && viewer?.guest == false
            LazyVerticalGrid(columns=GridCells.Adaptive(if(detailed) 300.dp else 112.dp),
                modifier=Modifier.fillMaxSize(),contentPadding=PaddingValues(start=14.dp,end=14.dp,bottom=28.dp),
                horizontalArrangement=Arrangement.spacedBy(10.dp),verticalArrangement=Arrangement.spacedBy(14.dp)) {
                items(entries) { item ->
                    if(detailed) ResumeTile(api,item,open)
                    else Box(Modifier.fillMaxWidth(),contentAlignment=Alignment.TopCenter) {
                        val card = if(watched) {
                            val ratingLabel = stringResource(R.string.catalog_my_rating)
                            remember(item, ratingLabel) { item.watchedPoster(ratingLabel) }
                        } else item
                        Poster(api,card,open)
                    }
                }
                item(span={ GridItemSpan(maxLineSpan) }) {
                    Column(Modifier.fillMaxWidth().padding(vertical=12.dp),horizontalAlignment=Alignment.CenterHorizontally,
                        verticalArrangement=Arrangement.spacedBy(14.dp)) {
                        when {
                            loading -> Label(stringResource(R.string.catalog_loading),15,color = Palette.muted)
                            failed -> {
                                Label(stringResource(R.string.catalog_list_failed),15,color = Palette.muted)
                                MineButton(stringResource(R.string.catalog_retry)) { request++ }
                            }
                            entries.isEmpty() -> Label(stringResource(when {
                                watched -> R.string.catalog_watched_empty
                                resume -> R.string.catalog_resume_empty
                                else -> R.string.catalog_watchlist_empty
                            }),15,color = Palette.muted,lines=3)
                            more -> MineButton(stringResource(R.string.catalog_show_more)) { request++ }
                        }
                    }
                }
            }
        }
    }
}
