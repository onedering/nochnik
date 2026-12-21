package app.torsher.androidtv

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToIndex
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicReference
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "ru-w412dp-h915dp-port")
class NativeMineUiTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private fun awaitText(text: String) {
        compose.waitUntil(5_000) {
            compose.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithText(text).assertIsDisplayed()
    }

    @Test fun guestCanPageThroughWatchedAndOpenCardsWithoutMetadata() {
        val queries = CopyOnWriteArrayList<Set<String>>()
        val opened = AtomicReference<String>()
        val api = NativeCatalog("https://example.invalid", jsonLoader = { uri ->
            when (uri.path) {
                "/api/profiles" -> throw NativeCatalog.Failure(403)
                "/api/guests/me" -> JSONObject(
                    """{"profileId":"one","profile":{"id":"one","language":"ru-RU"}}"""
                )
                "/api/mine/v1/watched" -> {
                    val query = uri.query.split("&").toSet()
                    queries.add(query)
                    val items = JSONArray()
                    if ("offset=0" in query) {
                        for (i in 1..40) items.put(JSONObject(
                            """{"titleId":"tmdb:movie:$i","kind":"movie","ownRating":${if (i == 1) 9 else null},
                                "metadata":{"title":"Фильм $i","year":2024,"poster":null}}"""
                        ))
                    } else {
                        items.put(JSONObject("""{"titleId":"tmdb:tv:41","kind":"series","metadata":null}"""))
                    }
                    JSONObject().put("profileId", "one").put("total", 41).put("items", items)
                }
                else -> throw AssertionError("Unexpected request $uri")
            }
        })
        compose.setContent { NativeMine(api, "watched", opened::set) {} }
        awaitText("Фильм 1")
        compose.onNodeWithText("Просмотрено").assertIsDisplayed()
        compose.onNodeWithText("МОЯ ОЦЕНКА 9").assertIsDisplayed()
        compose.onNodeWithText("Фильм 1").performClick()
        assertEquals("tmdb:movie:1", opened.get())
        compose.onNode(hasScrollToIndexAction()).performScrollToIndex(40)
        compose.onNodeWithText("Показать ещё").performClick()
        awaitText("tmdb:tv:41")
        compose.onNodeWithText("tmdb:tv:41").performClick()
        assertEquals("tmdb:tv:41", opened.get())
        compose.onNodeWithText("Показать ещё").assertDoesNotExist()
        val expected = setOf("language=ru-RU", "expectedProfileId=one", "sort=added", "limit=40")
        assertEquals(listOf(expected + "offset=0", expected + "offset=40"), queries)
    }

    @Test fun unverifiedWatchedPageIsHiddenAndRetryCanLoadEmptyList() {
        var retry = false
        val api = NativeCatalog("https://example.invalid", jsonLoader = { uri ->
            when (uri.path) {
                "/api/profiles" -> JSONObject("""{"selected":true,"currentId":"one","items":[{"id":"one"}]}""")
                "/api/mine/v1/watched" -> if (retry) {
                    JSONObject("""{"profileId":"one","total":0,"items":[]}""")
                } else {
                    retry = true
                    JSONObject("""{"total":1,"items":[{"titleId":"unverified","metadata":null}]}""")
                }
                else -> throw AssertionError("Unexpected request $uri")
            }
        })
        compose.setContent { NativeMine(api, "watched", {}) {} }
        awaitText("Повторить")
        compose.onNodeWithText("unverified").assertDoesNotExist()
        compose.onNodeWithText("Повторить").performClick()
        awaitText("Здесь появятся просмотренные фильмы и сериалы.")
    }

    @Test fun watchlistRetainsItsLabelAndSessionCheck() {
        var active = "one"
        val api = NativeCatalog("https://example.invalid", jsonLoader = { uri ->
            when (uri.path) {
                "/api/profiles" -> JSONObject(
                    """{"selected":true,"currentId":"$active","items":[{"id":"$active"}]}"""
                )
                "/api/mine/items" -> {
                    active = "two"
                    JSONObject("""{"total":1,"items":[{"id":"first","title":"Старый список"}]}""")
                }
                else -> throw AssertionError("Unexpected request $uri")
            }
        })
        compose.setContent { NativeMine(api, "watchlist", {}) {} }
        awaitText("Повторить")
        compose.onNodeWithText("Буду смотреть").assertIsDisplayed()
        compose.onNodeWithText("Старый список").assertDoesNotExist()
    }
}
