package app.torsher.androidtv

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import java.util.concurrent.atomic.AtomicInteger
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "ru-w412dp-h800dp-port")
class DiscoverUiTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private val calls = AtomicInteger()

    private fun exercise() {
        val api = NativeCatalog("https://media.example", jsonLoader = { url ->
            when (url.path) {
                "/api/profiles" -> JSONObject("""{"selected":true,"currentId":"one","items":[{"id":"one","language":"ru-RU"}]}""")
                "/api/catalog/discover" -> {
                    val id = calls.incrementAndGet()
                    JSONObject("""{"items":[{"id":"m$id","kind":"movie","title":"Choice $id"}],"totalPages":1}""")
                }
                else -> JSONObject("""{"items":[],"total":0}""")
            }
        })
        var opened = ""
        compose.setContent { NativeDiscover(api, { opened = it }, {}) }
        fun awaitCard(name: String) {
            compose.waitUntil(5000) { compose.onAllNodesWithText(name).fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithText(name).assertIsDisplayed()
        }
        awaitCard("Choice 1")
        compose.onNodeWithText("Подобрать ещё").assertIsDisplayed().performClick()
        awaitCard("Choice 2")
        compose.onNodeWithText("Choice 2").performClick()
        assertEquals(2, calls.get())
        assertEquals("m2", opened)
    }

    @Test fun phoneAutoPicksAndRepeats() = exercise()
    @Config(qualifiers = "ru-w1280dp-h740dp-land")
    @Test fun tabletAutoPicksAndRepeats() = exercise()
}
