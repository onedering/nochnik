package app.torsher.androidtv

import androidx.activity.ComponentActivity
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeRight
import androidx.compose.ui.test.swipeUp
import kotlinx.coroutines.CompletableDeferred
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
    private val details = AtomicInteger()
    private var opened = ""

    private fun show(
        oneResult: Boolean = false,
        batchSize: Int = 1,
        gate: CompletableDeferred<Unit>? = null,
        gateRequest: Int = 1,
        nextDetailsGate: CompletableDeferred<Unit>? = null,
    ) {
        val api = NativeCatalog("https://media.example", jsonLoader = { url ->
            when (url.path) {
                "/api/profiles" -> JSONObject("""{"selected":true,"currentId":"one","items":[{"id":"one","language":"ru-RU"}]}""")
                "/api/catalog/discover" -> {
                    val request = calls.incrementAndGet()
                    if (request == gateRequest) gate?.await()
                    val cards = (1..batchSize).joinToString(",") {
                        val id = if (oneResult) 1 else (request - 1) * batchSize + it
                        """{"id":"m$id","kind":"movie","title":"Choice $id"}"""
                    }
                    JSONObject("""{"items":[$cards],"totalPages":1}""")
                }
                "/api/catalog/trending" -> {
                    val cards = (1..6).joinToString(",") {
                        """{"id":"t$it","title":"Trend $it","kind":"movie","year":${2000 + it}}"""
                    }
                    JSONObject("""{"items":[$cards]}""")
                }
                "/api/catalog/titles/m1", "/api/catalog/titles/m2", "/api/catalog/titles/m3" -> {
                    if (details.incrementAndGet() == 2) nextDetailsGate?.await()
                    JSONObject("""{"overview":"About ${url.path.substringAfterLast('/')}"}""")
                }
                else -> JSONObject("""{"items":[],"total":0}""")
            }
        })
        compose.setContent { NativeDiscover(api, { opened = it }, {}) }
    }

    private fun awaitCard(name: String) {
        compose.waitUntil(5000) { compose.onAllNodesWithText(name).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText(name).assertIsDisplayed()
    }

    private fun exercise() {
        show()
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

    @Test fun placeholderKeepsCardBoundsUntilTheDelayedCatalogArrives() {
        val gate = CompletableDeferred<Unit>()
        show(gate = gate)
        compose.waitUntil(5_000) { calls.get() == 1 }
        val placeholder = compose.onNodeWithTag("pick-loading").assertIsDisplayed()
        val bounds = placeholder.fetchSemanticsNode().boundsInRoot
        placeholder.performTouchInput { swipeLeft() }
        assertEquals(1, calls.get())
        gate.complete(Unit)
        awaitCard("About m1")
        placeholder.assertDoesNotExist()
        assertEquals(bounds, compose.onNodeWithTag("discovery-pick").fetchSemanticsNode().boundsInRoot)
    }

    @Test fun pendingNextCatalogKeepsTheCurrentCardInPlaceUntilReplacement() {
        val gate = CompletableDeferred<Unit>()
        show(gate = gate, gateRequest = 2)
        awaitCard("About m1")
        val pick = compose.onNodeWithTag("discovery-pick")
        val bounds = pick.fetchSemanticsNode().boundsInRoot
        pick.performTouchInput { swipeLeft() }
        compose.waitUntil(5_000) { calls.get() == 2 }
        compose.onNodeWithText("About m1").assertIsDisplayed()
        compose.onNodeWithTag("pick-loading").assertDoesNotExist()
        assertEquals(bounds, pick.fetchSemanticsNode().boundsInRoot)

        gate.complete(Unit)
        awaitCard("About m2")
        compose.onNodeWithText("Choice 1").assertDoesNotExist()
        compose.onNodeWithTag("pick-loading").assertDoesNotExist()
        assertEquals(bounds, pick.fetchSemanticsNode().boundsInRoot)
        assertEquals(2, details.get())
    }

    @Test fun preparedNextCardOpensWhileItsDetailsArePending() {
        val gate = CompletableDeferred<Unit>()
        show(batchSize = 3, nextDetailsGate = gate)
        val pick = compose.onNodeWithTag("discovery-pick")
        fun visibleChoice() = (1..3).singleOrNull {
            compose.onAllNodesWithText("Choice $it").fetchSemanticsNodes().isNotEmpty()
        }
        compose.waitUntil(5_000) { visibleChoice() != null }
        val first = checkNotNull(visibleChoice())
        awaitCard("About m$first")

        pick.performTouchInput { swipeLeft() }
        compose.waitUntil(5_000) { details.get() == 2 && visibleChoice()?.let { it != first } == true }
        val second = checkNotNull(visibleChoice())
        compose.onNodeWithText("Choice $second").assertIsDisplayed()
        compose.onNodeWithText("Подобрать ещё").assertIsDisplayed()
        compose.onNodeWithTag("pick-loading").assertDoesNotExist()
        assertEquals(1, calls.get())

        pick.performTouchInput { swipeRight() }
        awaitCard("About m$first")
        gate.complete(Unit)
        compose.onNodeWithText("Следующая карточка").performClick()
        awaitCard("About m$second")
        assertEquals(1, calls.get())
        assertEquals(2, details.get())
    }

    @Test fun twoPreparedSuggestionsNeedNoExtraCatalogFetchAndFiltersDiscardTheQueue() {
        show(batchSize = 3)
        val pick = compose.onNodeWithTag("discovery-pick")
        val seen = mutableSetOf<Int>()
        repeat(3) { i ->
            if (i > 0) pick.performTouchInput { swipeLeft() }
            compose.waitUntil(5_000) {
                details.get() == i + 1 && (1..3).any {
                    it !in seen && compose.onAllNodesWithText("About m$it").fetchSemanticsNodes().isNotEmpty()
                }
            }
            val id = (1..3).single { compose.onAllNodesWithText("Choice $it").fetchSemanticsNodes().isNotEmpty() }
            assertTrue(seen.add(id))
            compose.onNodeWithTag("pick-loading").assertDoesNotExist()
            assertEquals(1, calls.get())
        }
        pick.performTouchInput { swipeLeft() }
        compose.waitUntil(5_000) { calls.get() == 2 }
        compose.onNodeWithText("Фильмы").performClick()
        compose.onNodeWithText("Сериалы").performClick()
        compose.waitUntil(5_000) { calls.get() == 3 }
        compose.waitForIdle()
        assertTrue((7..9).any { compose.onAllNodesWithText("Choice $it").fetchSemanticsNodes().isNotEmpty() })
    }

    @Test fun swipeLeftPicksAnotherAndSwipeRightRestoresDetailsWithoutRefetching() = checkHistory()

    @Config(qualifiers = "ru-w1280dp-h740dp-land")
    @Test fun tabletSwipeLeftAndRightUsesTheSameHistory() = checkHistory()

    private fun checkHistory() {
        show()
        awaitCard("About m1")
        val pick = compose.onNodeWithTag("discovery-pick")
        pick.performTouchInput { swipeRight() }
        compose.runOnIdle { assertEquals(1, calls.get()) }
        pick.performTouchInput { swipeLeft() }
        awaitCard("About m2")
        compose.onNodeWithText("Choice 2").assertIsDisplayed()
        assertEquals("", opened)

        pick.performTouchInput { swipeRight() }
        awaitCard("About m1")
        compose.onNodeWithText("Choice 1").assertIsDisplayed()
        assertEquals("", opened)
        pick.performTouchInput { swipeLeft() }
        awaitCard("About m2")
        pick.performTouchInput { swipeRight() }
        awaitCard("About m1")
        assertEquals(2, calls.get())
        assertEquals(2, details.get())

        pick.performTouchInput { click() }
        compose.runOnIdle { assertEquals("m1", opened) }
    }

    @Test fun phoneShowsThreeTrendingCardsPerRowAfterVerticalSwipe() {
        show()
        awaitCard("Choice 1")
        val list = compose.onNode(hasScrollToIndexAction())
        compose.waitUntil(5_000) {
            list.fetchSemanticsNode().config[SemanticsProperties.VerticalScrollAxisRange].maxValue() > 0f
        }
        list.performTouchInput { swipeUp() }
        awaitCard("2004")
        val tiles = (2001..2004).map {
            compose.onNodeWithText(it.toString()).assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        }
        val (first, second, third, fourth) = tiles
        assertTrue(first.right <= second.left && second.right <= third.left)
        assertEquals(first.top, second.top, 1f)
        assertEquals(first.top, third.top, 1f)
        assertEquals(first.left, fourth.left, 1f)
        assertTrue(fourth.top >= first.bottom)
        compose.onNodeWithText("2004").performTouchInput { click() }
        compose.runOnIdle { assertEquals("t4", opened) }
    }

    @Test fun singleResultStaysReadableAndDoesNotRefetchDetails() {
        show(oneResult = true)
        awaitCard("About m1")
        val pick = compose.onNodeWithTag("discovery-pick")
        pick.performTouchInput { swipeRight() }
        compose.runOnIdle { assertEquals(1, calls.get()) }
        pick.performTouchInput { swipeLeft() }
        awaitCard("Других вариантов пока нет.")
        compose.onNodeWithText("About m1").assertIsDisplayed()
        pick.performTouchInput { click() }
        compose.runOnIdle {
            assertEquals(2, calls.get())
            assertEquals(1, details.get())
            assertEquals("m1", opened)
        }
    }

    @Test fun changingFormatClearsHistory() {
        val gate = CompletableDeferred<Unit>()
        show(gate = gate, gateRequest = 2)
        awaitCard("About m1")
        compose.onNodeWithText("Фильмы").performClick()
        compose.onNodeWithText("Сериалы").performClick()
        compose.waitUntil(5_000) { calls.get() == 2 }
        compose.onNodeWithTag("pick-loading").assertIsDisplayed()
        compose.onNodeWithText("Choice 1").assertDoesNotExist()
        gate.complete(Unit)
        awaitCard("About m2")
        compose.onNodeWithTag("discovery-pick").performTouchInput { swipeRight() }
        compose.onNodeWithText("About m2").assertIsDisplayed()
        assertEquals(2, calls.get())
    }
}
