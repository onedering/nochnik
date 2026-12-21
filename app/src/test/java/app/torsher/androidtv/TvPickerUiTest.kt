package app.torsher.androidtv

import androidx.activity.ComponentActivity
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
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
import java.util.concurrent.atomic.AtomicInteger
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "ru-w960dp-h540dp-land")
class TvPickerUiTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private val rounds = AtomicInteger()
    private val visible = mutableStateOf(true)
    private var target = ""
    @Volatile private var selected = true
    private val api = NativeCatalog(
        base = "https://example.invalid",
        cookieFor = { null },
        jsonLoader = { uri ->
            when (uri.path) {
                "/api/profiles" -> JSONObject(
                    """{"selected":$selected,"currentId":"one","items":[{"id":"one","language":"ru-RU"}]}"""
                )
                "/api/catalog/discover" -> {
                    val number = rounds.incrementAndGet()
                    JSONObject("""{"items":[{"id":"film$number","title":"Фильм $number"}]}""")
                }
                "/api/catalog/trending" -> {
                    val cards = (1..9).joinToString(",") { """{"id":"rec$it","title":"Совет $it"}""" }
                    JSONObject("""{"items":[$cards]}""")
                }
                "/api/mine/v1/watched", "/api/mine/v1/recommendation-exclusions",
                "/api/mine/items" -> JSONObject("""{"total":0,"items":[]}""")
                "/api/mine/v1/diary", "/api/home/continue" -> JSONObject()
                else -> {
                    check(uri.path.startsWith("/api/catalog/titles/"))
                    JSONObject()
                }
            }
        }
    )

    private fun show() {
        InstrumentationRegistry.getInstrumentation().setInTouchMode(false)
        compose.setContent {
            val holder = rememberSaveableStateHolder()
            if (visible.value) holder.SaveableStateProvider("picker") {
                TvPicker(api, open = { target = it }, close = { target = "server" })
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

    @Test fun autoPickRerollOpenAndReturnToServerWithRemote() {
        show()
        await("Фильм 1")
        compose.onNodeWithText("Открыть").assertIsFocused()
        press(Key.DirectionRight)
        press(Key.DirectionCenter)
        await("Фильм 2")
        compose.onNodeWithText("Подобрать ещё").assertIsFocused()
        press(Key.DirectionLeft)
        press(Key.DirectionCenter)
        assertEquals("film2", target)
        press(Key.DirectionRight)
        press(Key.DirectionRight)
        press(Key.DirectionCenter)
        assertEquals("server", target)
        assertEquals(2, rounds.get())
    }

    @Config(qualifiers = "en-w960dp-h540dp-land")
    @Test fun englishControlsAndRecommendationsKeepCatalogTitles() {
        show()
        await("Фильм 1")
        await("Popular now")
        compose.onNodeWithText("What to watch").assertIsDisplayed()
        compose.onNodeWithText("Open").assertIsFocused()
        press(Key.DirectionRight)
        compose.onNodeWithText("Pick another").assertIsFocused()
    }

    @Test fun scrollAndRestoreCardAcrossRowsAndAfterOpeningTitle() {
        show()
        await("Фильм 1")
        await("Совет 1")
        press(Key.DirectionDown)
        compose.onNodeWithText("Совет 1").assertIsFocused()
        repeat(6) { press(Key.DirectionRight) }
        compose.onNodeWithText("Совет 7").assertIsDisplayed().assertIsFocused()
        press(Key.DirectionUp)
        compose.onNodeWithText("Открыть").assertIsFocused()
        press(Key.DirectionDown)
        compose.onNodeWithText("Совет 7").assertIsFocused()
        press(Key.DirectionCenter)
        assertEquals("rec7", target)
        compose.runOnIdle { visible.value = false }
        compose.runOnIdle { visible.value = true }
        await("Совет 7")
        compose.onNodeWithText("Совет 7").assertIsFocused()
    }

    @Test fun retryAfterProfileSelectionWithoutTouch() {
        selected = false
        show()
        await("Повторить")
        assertEquals(0, rounds.get())
        selected = true
        press(Key.DirectionCenter)
        await("Фильм 1")
        compose.onNodeWithText("Открыть").assertIsFocused()
    }
}
