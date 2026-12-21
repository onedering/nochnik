package app.torsher.androidtv

import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class RecommendationFeedTest {
    private val viewer = NativeCatalog.Viewer("one", "ru-RU", 0)
    private fun profile(id: String = "one") =
        JSONObject("""{"selected":true,"currentId":"$id","items":[{"id":"$id","language":"ru-RU"}]}""")
    private fun card(id: String) = """{"id":"$id","title":"$id","kind":"movie"}"""

    @Test fun allPagesInfluenceRankingAndRevisitingUsesCache() = runBlocking {
        var requests = 0
        var pages = 0
        val api = NativeCatalog("https://media.example", jsonLoader = { url ->
            requests++
            when (url.path) {
                "/api/profiles" -> profile()
                "/api/mine/v1/diary" -> JSONObject("""{"profileId":"one","entries":[]}""")
                "/api/mine/v1/watched" -> {
                    pages++
                    val ids = if ("offset=40" in url.query) 41..41 else 1..40
                    val rows = ids.joinToString { id ->
                        val genre = if (id == 41) "History" else "Fantasy"
                        """{"titleId":"m$id","kind":"movie","metadata":{"genres":["$genre"]}}"""
                    }
                    JSONObject("""{"profileId":"one","total":41,"items":[$rows]}""")
                }
                "/api/mine/v1/recommendations" -> JSONObject(
                    """{"profileId":"one","items":[{"card":${card("old")},"genres":[{"name":"History"}]},
                       {"card":${card("new")},"genres":[{"name":"Fantasy"}]}]}"""
                )
                "/api/mine/v1/recommendation-exclusions" -> JSONObject("""{"profileId":"one","total":1,"items":[{"id":"hidden"}]}""")
                "/api/mine/items" -> JSONObject("""{"total":1,"items":[{"id":"drop"}]}""")
                "/api/catalog/titles/m1/extras", "/api/catalog/titles/m2/extras" ->
                    JSONObject("""{"similar":[${card("drop")},${card("hidden")},${card("m30")}]}""")
                else -> error(url.path)
            }
        })
        val shelves = api.suggestions(viewer)
        assertEquals(2, pages)
        assertEquals(R.string.pick_recent_context, shelves.first().context)
        assertEquals(RECENT_WATCHED_COUNT, shelves.first().sourceCount)
        assertEquals(R.string.pick_for_you_context, shelves.last().context)
        assertEquals(41, shelves.last().sourceCount)
        assertEquals("new", shelves.first().items.single().getString("id"))
        assertEquals("old", shelves.last().items.single().getString("id"))
        val before = requests
        assertSame(shelves, api.suggestions(viewer))
        assertEquals(before, requests)
        api.invalidateRows()
        api.suggestions(viewer)
        assertEquals(4, pages)
    }

    @Test fun noHistoryAndSwitchedProfileNeverShowStaleFallback() = runBlocking {
        var id = "two"
        val api = NativeCatalog("https://media.example", jsonLoader = { url ->
            when (url.path) {
                "/api/profiles" -> profile(id)
                "/api/catalog/trending" -> JSONObject("""{"items":[${card("popular")}]}""")
                else -> JSONObject("""{"total":0,"items":[]}""")
            }
        })
        val failure = runCatching { api.suggestions(viewer) }.exceptionOrNull()
        assertEquals(409, (failure as NativeCatalog.Failure).status)
        id = "one"
        assertEquals(R.string.pick_popular, api.suggestions(viewer).single().label)
    }

    @Test fun guestAvoidsOwnerOnlyEndpointsAndHonorsServerProfile() = runBlocking {
        val api = NativeCatalog("https://media.example", jsonLoader = { url ->
            when (url.path) {
                "/api/profiles" -> throw NativeCatalog.Failure(403)
                "/api/guests/me" -> JSONObject("""{"profileId":"g","profile":{"id":"g","language":"ru-RU"}}""")
                "/api/mine/v1/watched" -> JSONObject("""{"total":1,"profileId":"g","items":[{"titleId":"one","kind":"movie"}]}""")
                "/api/mine/items" -> JSONObject("""{"total":0,"items":[]}""")
                "/api/catalog/titles/one/extras" -> JSONObject("""{"similar":[${card("new")}]}""")
                else -> error(url.path)
            }
        })
        val guest = api.viewer()
        assertTrue(guest.guest)
        assertEquals("new", api.suggestions(guest).single().items.single().getString("id"))
    }
}
