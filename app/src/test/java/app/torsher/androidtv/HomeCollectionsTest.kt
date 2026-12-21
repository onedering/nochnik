package app.torsher.androidtv

import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class HomeCollectionsTest {
    @Test fun genreMixStaysStableUntilExplicitRefreshAndMatchesTheSection() {
        val today = homeTopics("all", 20100).take(3)
        assertEquals(today, homeTopics("all", 20100).take(3))
        val refreshed = homeTopics("all", 20100, 1).take(3)
        assertTrue(refreshed.none { it.genre in today.map(HomeTopic::genre) })
        assertEquals(3, today.distinctBy { it.genre }.size)
        assertEquals(setOf("movies", "series"), today.map { it.type }.toSet())
        assertTrue(homeTopics("movies", 2).all { it.type == "movies" })
        assertTrue(homeTopics("series", 2).all { it.type == "series" && it.genre != "878" })
        assertTrue(homeTopics("library", 2).isEmpty())
    }

    @Test fun eachPageSharesInflightResultsAndSkipsExistingTitles() = runBlocking {
        val page = HomeCollections()
        val (first, second) = homeTopics("movies", 42)
        var calls = 0
        fun title(id: String) = JSONObject().put("id", id)
        val requests = List(2) { async {
            page.load(first, setOf("seen")) {
                calls++
                yield()
                listOf(title("seen"), title("new"), JSONObject(), title(""), title("new"))
            }
        } }
        requests.forEach { assertEquals("new", it.await().single().getString("id")) }
        assertEquals(1, calls)
        val more = page.load(second, emptySet()) { listOf(title("new")) + (1..18).map { title(it.toString()) } }
        assertEquals((1..12).map { it.toString() }, more.map { it.getString("id") })
        assertTrue(HomeCollections().load(first, emptySet()) { emptyList() }.isEmpty())
    }
}
