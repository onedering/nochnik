package app.torsher.androidtv

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Column
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.test.platform.app.InstrumentationRegistry
import java.util.concurrent.CopyOnWriteArrayList
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "ru-w960dp-h540dp-land")
class TvHomeRowsTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    @Volatile private var selected = true
    private var target = ""
    private val topics = CopyOnWriteArrayList<String>()
    private val api = NativeCatalog(
        base = "https://example.invalid",
        cookieFor = { null },
        jsonLoader = { uri ->
            when (uri.path) {
                "/api/profiles" -> JSONObject(
                    """{"selected":$selected,"currentId":"one","items":[{"id":"one","language":"ru-RU"}]}"""
                )
                "/api/home" -> JSONObject(
                    """{"rows":[{"kind":"continue","title":"home.continue","items":[
                        {"id":"entry","titleId":"resume","title":"Продолжение"}
                    ]}]}"""
                )
                "/api/catalog/discover" -> {
                    val genre = uri.query.substringAfter("genre=").substringBefore('&')
                    topics.add(genre)
                    JSONObject("""{"items":[{"id":"resume","title":"Повтор"},
                        {"id":"genre-$genre","title":"Жанр $genre"}]}""")
                }
                else -> error("Unexpected path: ${uri.path}")
            }
        }
    )
    private val mix = HomeMix(api)

    private fun show() {
        InstrumentationRegistry.getInstrumentation().setInTouchMode(false)
        compose.setContent {
            Column {
                TvTopTabs(TvLayer.HOME) { if (it == TvLayer.HOME) mix.shuffle("all") else target = it.name }
                TvHomeRows(api, mix, open = { target = it }, fallback = { target = "server" })
            }
        }
    }

    private fun await(text: String) {
        compose.waitUntil(5_000) {
            compose.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithText(text).assertIsDisplayed()
    }

    private fun press(key: Key) {
        compose.onRoot().performKeyInput { pressKey(key) }
        compose.waitForIdle()
    }

    @Test fun server112DownloadsAreLocalizedOnlyWhenPresent() {
        val resources = compose.activity.resources
        val row = JSONObject("""{"id":"libraryDownloading","kind":"posters",
            "title":"home.rows.libraryDownloading","items":[{"id":"movie:9","title":"Фильм"}]}""")
        val page = JSONObject().put("rows", org.json.JSONArray().put(row))
        val shelf = page.homeShelves(resources).single()
        assertEquals("Сейчас загружается", shelf.label)
        assertEquals("movie:9", shelf.cards.single().homeId())
        assertEquals(0, JSONObject().homeShelves(resources).size)
    }

    @Test fun remoteNavigatesTheTopTabsWithoutReloadingOnFocus() {
        InstrumentationRegistry.getInstrumentation().setInTouchMode(false)
        compose.setContent {
            TvTopTabs(TvLayer.HOME) { if (it == TvLayer.HOME) mix.shuffle("all") else target = it.name }
        }
        compose.onNodeWithText("Главное").assertIsFocused()
        for (page in listOf(TvLayer.PICKER, TvLayer.SHOWCASE, TvLayer.HUB)) {
            press(Key.DirectionRight)
            assertEquals(0, mix.round("all"))
            press(Key.DirectionCenter)
            assertEquals(page.name, target)
        }
        assertEquals(0, mix.round("all"))
    }

    @Test fun remoteOpensResumeAndGenreCardsAndRefreshesTheMix() {
        show()
        val initial = homeTopics("all", mix.seed).take(3).map { it.genre }
        await("Продолжение")
        await("Жанр ${initial.first()}")
        compose.waitUntil(5_000) { topics.size == 3 }
        compose.onNodeWithText("Главное").assertIsFocused()
        press(Key.DirectionDown)
        compose.onNodeWithText("Продолжение").assertIsFocused()
        press(Key.DirectionCenter)
        assertEquals("resume", target)
        press(Key.DirectionDown)
        compose.onNodeWithText("Жанр ${initial.first()}").assertIsFocused()
        press(Key.DirectionCenter)
        assertEquals("genre-${initial.first()}", target)
        press(Key.DirectionUp)
        press(Key.DirectionUp)
        compose.onNodeWithText("Главное").assertIsFocused()
        press(Key.DirectionCenter)
        val refreshed = homeTopics("all", mix.seed, round = 1).take(3).map { it.genre }
        await("Жанр ${refreshed.first()}")
        compose.waitUntil(5_000) { topics.size == 6 }
        assertEquals(initial + refreshed, topics.toList())
    }

    @Test fun profileFailureOffersRemoteRetryAndServerFallback() {
        selected = false
        show()
        await("Повторить")
        press(Key.DirectionDown)
        compose.onNodeWithText("Повторить").assertIsFocused()
        press(Key.DirectionDown)
        press(Key.DirectionCenter)
        assertEquals("server", target)
        selected = true
        press(Key.DirectionUp)
        press(Key.DirectionCenter)
        await("Продолжение")
    }
}
