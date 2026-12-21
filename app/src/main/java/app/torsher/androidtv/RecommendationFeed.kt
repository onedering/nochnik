package app.torsher.androidtv

import androidx.annotation.StringRes
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject

internal data class DiscoveryShelf(
    @StringRes val label: Int,
    val items: List<JSONObject>,
    @StringRes val context: Int? = null,
    val sourceCount: Int = 0,
)

private fun JSONObject.signal(): RecommendationTitle? {
    val id = valueOfField("titleId")
    if (!titleKey.matches(id)) return null
    val metadata = optJSONObject("metadata")
    val genres = metadata?.optJSONArray("genres")
    val kind = if (optString("kind") == "episode") "series" else optString("kind")
    if (kind !in setOf("movie", "series")) return null
    return RecommendationTitle(
        id, kind, (0 until (genres?.length() ?: 0)).map { genres!!.optString(it) }.toSet(),
        optDouble("ownRating").takeIf { it in 1.0..10.0 }
    )
}

// A page may omit cards whose metadata is unavailable. The offset still advances by the page size.
private suspend fun NativeCatalog.pages(
    path: String, query: Map<String, String>, visit: (JSONObject) -> Unit
) {
    var offset = 0
    var total: Int
    do {
        val data = get(path, query + mapOf("limit" to "40", "offset" to offset.toString()))
        total = data.getInt("total")
        data.objects().forEach(visit)
        offset += 40
    } while (offset < total)
}

/** The server owns the watch list and permissions. Only short-lived card lists are cached here. */
internal suspend fun NativeCatalog.buildFeed(viewer: NativeCatalog.Viewer): List<DiscoveryShelf> =
    withContext(Dispatchers.Default) {
        val language = mapOf("language" to viewer.language)
        val personal = language + ("expectedProfileId" to viewer.id)
        val watched = linkedMapOf<String, RecommendationTitle>()
        pages("/api/mine/v1/watched", personal + ("sort" to "added")) { item ->
            item.signal()?.let { watched.putIfAbsent(it.id, it) }
        }
        // The diary also has episode entries for series that haven't been marked as finished.
        val diary = if (viewer.guest) emptyList() else optionalData {
            get("/api/mine/v1/diary", personal + mapOf("limit" to "40", "direction" to "older"))
        }.objects("entries").mapNotNull { it.signal() }.distinctBy { it.id }
        val history = (diary.map { watched[it.id] ?: it } + watched.values).distinctBy { it.id }
        val seen = history.mapTo(mutableSetOf()) { it.id }
        val candidates = mutableListOf<RecommendationTitle>()
        val cards = linkedMapOf<String, JSONObject>()

        fun add(card: JSONObject, genres: Set<String>, source: String?) {
            val id = card.valueOfField("id")
            if (!titleKey.matches(id) || id in seen || card.valueOfField("title").isEmpty()) return
            cards.putIfAbsent(id, card)
            candidates += RecommendationTitle(id, card.valueOfField("kind"), genres,
                sources = setOfNotNull(source))
        }

        if (history.isNotEmpty() && !viewer.guest) {
            val response = optionalData { get("/api/mine/v1/recommendations", personal + ("source" to "new")) }
            for (record in response.objects()) {
                val genres = record.objects("genres").mapTo(mutableSetOf()) { it.valueOfField("name") }
                val source = record.optJSONObject("reason")?.valueOfField("titleId")
                add(record.optJSONObject("card") ?: continue, genres, source)
            }
        }

        // Fill a small or still warming server pool using at most two similar-title requests.
        val excluded = mutableSetOf<String>()
        val shortPool = cards.size < 12
        if (shortPool) {
            if (!viewer.guest) pages("/api/mine/v1/recommendation-exclusions", personal) {
                excluded.add(it.valueOfField("id"))
            }
            pages("/api/mine/items", language + ("section" to "dropped")) {
                excluded.add(it.valueOfField("id"))
            }
            val seeds = history.filter { it.id !in excluded && (it.rating ?: 6.0) >= 6.0 }
            val favorite = seeds.drop(1).maxByOrNull { it.rating ?: 0.0 }
            for (seed in listOfNotNull(seeds.firstOrNull(), favorite)) {
                optionalData { title(seed.id, viewer, extras = true) }.choices("similar").forEach {
                    add(it, emptySet(), seed.id)
                }
            }
        }
        val ranked = rankRecommendations(history, candidates, excluded)
        fun cardsOf(items: List<RecommendationTitle>) = items.mapNotNull { cards[it.id] }
        val recent = cardsOf(ranked.recent)
        val all = cardsOf(ranked.all)
        val shelves = buildList {
            if (recent.isNotEmpty()) add(DiscoveryShelf(
                R.string.pick_recent, recent,
                R.string.pick_recent_context, minOf(RECENT_WATCHED_COUNT, history.size)
            ))
            if (all.isNotEmpty()) add(DiscoveryShelf(
                R.string.pick_for_you, all, R.string.pick_for_you_context, history.size
            ))
        }.ifEmpty {
            val latest = if (history.isEmpty()) optionalData {
                get("/api/home/continue", personal + mapOf("mode" to "all", "personalContinue" to "1"))
            }.choices().firstOrNull() else null
            val similar = latest?.let { last ->
                val id = last.getString("id")
                seen.add(id)
                optionalData { title(id, viewer, extras = true) }.choices("similar")
            }.orEmpty()
            val popular = if (similar.isEmpty()) get("/api/catalog/trending", language).choices() else similar
            listOf(DiscoveryShelf(if (similar.isEmpty()) R.string.pick_popular else R.string.pick_similar,
                popular.filterNot { it.optString("id") in seen || it.optString("id") in excluded }.take(12)))
        }
        // /mine/items and /catalog do not validate expectedProfileId.
        if (viewer() != viewer) throw NativeCatalog.Failure(409)
        shelves
    }
