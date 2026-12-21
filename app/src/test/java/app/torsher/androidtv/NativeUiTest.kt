package app.torsher.androidtv

import android.content.res.Configuration
import android.os.Looper
import android.view.View
import android.widget.FrameLayout
import androidx.activity.ComponentActivity
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotFocused
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.click
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeRight
import androidx.compose.ui.test.swipeDown
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.test.platform.app.InstrumentationRegistry
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CompletableDeferred
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "ru-w1000dp-h700dp")
class NativeUiTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    @Volatile private var profile = "one"
    private val mode = mutableStateOf("all")
    private val refresh = mutableStateOf(0)

    private val profiles = AtomicInteger()
    private val loads = AtomicInteger()
    private val api = NativeCatalog(
            base = "https://example.invalid",
            cookieFor = { null },
            jsonLoader = { uri ->
                val active = profile
                when (uri.path) {
                    "/api/profiles" -> {
                        profiles.incrementAndGet()
                        JSONObject(
                        """{"selected":true,"currentId":"$active","items":[{"id":"$active","language":"ru-RU"}]}"""
                        )
                    }
                    "/api/home" -> {
                        loads.incrementAndGet()
                        val section = uri.query.substringAfter("mode=").substringBefore('&')
                        JSONObject(
                            """{"profileId":"$active","rows":[{"kind":"continue","name":"$active-$section",
                               "items":[{"id":"$active","title":"Title $active"}]}]}"""
                        )
                    }
                    "/api/catalog/discover" -> {
                        val genre = uri.query.substringAfter("genre=", "").substringBefore('&')
                        items(if (genre.isEmpty()) "Discover" else "Genre $genre")
                    }
                    "/api/catalog/trending" -> items("Trending")
                    "/api/catalog/titles/1" -> JSONObject("""{"title":"Solaris","hasSources":true}""")
                    "/api/catalog/titles/1/extras" -> JSONObject()
                    "/api/catalog/search" -> {
                        val query = uri.query.substringAfter("query=").substringBefore('&')
                        items("Result $query", "tmdb:tv:42")
                    }
                    else -> throw AssertionError("Unexpected request $uri")
                }
            }
        )
    private fun showHome() {
        compose.setContent {
            NativeHome(
                api = api, mode = mode.value, change = { mode.value = it },
                open = {}, refresh = refresh.value, fallback = {}
            )
        }
    }

    private fun items(title: String, id: String = "1") = JSONObject("""{"items":[{"id":"$id","title":"$title"}]}""")

    // The catalog runs on Dispatchers.IO, outside the Compose test clock.
    private fun awaitText(text: String) {
        compose.waitUntil(timeoutMillis = 5_000) {
            compose.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithText(text).assertIsDisplayed()
    }

    private fun tab(label: String) = compose.onNode(
        hasText(label) and SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Tab)
    )

    @Config(qualifiers = "ru-w412dp-h915dp-port")
    @Test fun titleOpensFullPageDirectlyAndBackKeepsCurrentTab() {
        var target = ""
        lateinit var pages: NativeScreens
        compose.runOnIdle {
            pages = NativeScreens(compose.activity, api, { target = it }, {})
            compose.activity.setContentView(pages.view)
            pages.activate("series")
            pages.view.visibility = android.view.View.VISIBLE
        }
        awaitText("Title one")
        compose.onNodeWithText("Title one").performClick()
        assertEquals("/title/one", target)
        assertEquals("series", pages.mode)
        compose.onNodeWithText("Ещё").assertDoesNotExist()
        assertEquals(1, profiles.get())
    }

    @Test fun reconnectingTitleHasOneFullWidthPlayAction() {
        var target = ""
        compose.setContent {
            NativeTitle(api, "1", {}, {}, { target = it }) { target = "web" }
        }
        awaitText("Solaris")
        compose.onNodeWithText("Ещё").assertDoesNotExist()
        compose.onNodeWithText("Смотреть").performScrollTo().performClick()
        assertEquals("/title/1/sources", target)
        assertEquals(1, profiles.get())
    }

    @Test fun upperPagerFollowsDragCancelsAndCommitsOnlyOnce() {
        lateinit var pages: NativeScreens
        compose.runOnIdle {
            pages = NativeScreens(compose.activity, api, {}, {})
            compose.activity.setContentView(pages.view)
            pages.activate("all")
            pages.view.visibility = View.VISIBLE
        }
        awaitText("one-all")
        val pager = compose.onNodeWithTag("home-pager")
        val label = compose.onNodeWithText("one-all")
        val start = label.fetchSemanticsNode().positionInRoot.x
        pager.performTouchInput {
            down(center)
            moveBy(androidx.compose.ui.geometry.Offset(-width * .20f, 0f), 250)
        }
        compose.waitForIdle()
        assertTrue(label.fetchSemanticsNode().positionInRoot.x < start)
        pager.performTouchInput { advanceEventTime(300); up() }
        compose.waitForIdle()
        tab("Главное").assertIsSelected()
        pager.performTouchInput { swipeLeft() }
        awaitText("one-movies")
        tab("Фильмы").assertIsSelected()
        compose.runOnIdle { assertTrue(pages.back()) }
        awaitText("one-all")
        pager.performTouchInput { swipeRight() }
        compose.runOnIdle { assertFalse(pages.back()) }
        tab("Главное").assertIsSelected()
    }

    @Test fun catalogGenreSendsIdAndCanBeCleared() {
        showHome()
        tab("Каталог").performClick()
        awaitText("Discover")
        compose.onNodeWithText("Анимация").performTouchInput { click() }
        awaitText("Genre 16")
        compose.onNodeWithText("Анимация").assertIsSelected()
        compose.onNodeWithText("Все жанры").performClick()
        awaitText("Discover")
    }

    @Test fun reselectAndPullEachRefreshHomeExactlyOnce() {
        showHome()
        awaitText("one-all")
        val initial = loads.get()
        tab("Главное").performClick()
        compose.waitUntil(5_000) { loads.get() > initial }
        awaitText("one-all")
        compose.onNodeWithTag("home-pager").performTouchInput { swipeDown() }
        compose.waitUntil(5_000) { loads.get() > initial + 1 }
        awaitText("one-all")
        assertEquals(initial + 2, loads.get())
        tab("Главное").assertIsSelected()
    }

    @Config(qualifiers = "ru-w800dp-h1280dp-port")
    @Test fun pullRotatesTheHeroAndGenreWithoutDuplicatingTheOriginalRow() {
        val api = NativeCatalog("https://example.invalid", jsonLoader = { url ->
            when (url.path) {
                "/api/profiles" -> JSONObject("""{"selected":true,"currentId":"a","items":[{"id":"a"}]}""")
                "/api/home" -> JSONObject("""{"rows":[{"kind":"top10","name":"Top",
                    "items":[{"id":"1","title":"A"},{"id":"2","title":"B"}]}]}""")
                "/api/catalog/titles/1" -> JSONObject("""{"overview":"First hero"}""")
                "/api/catalog/titles/2" -> JSONObject("""{"overview":"Second hero"}""")
                "/api/catalog/discover" -> {
                    val genre = url.query.substringAfter("genre=").substringBefore('&')
                    JSONObject("""{"items":[{"id":"1","title":"Duplicate"},{"id":"$genre","title":"Genre $genre"}]}""")
                }
                else -> error(url.path)
            }
        })
        val mix = HomeMix(api)
        compose.setContent { NativeHome(api, "all", {}, {}, mix = mix) {} }
        awaitText("First hero")
        val before = homeTopics("all", mix.seed).first()
        val resources = compose.activity.resources
        awaitText(before.label(resources))
        awaitText("Genre ${before.genre}")
        compose.onNodeWithTag("home-pager").performTouchInput { swipeDown() }
        awaitText("Second hero")
        val after = homeTopics("all", mix.seed, 1).first()
        awaitText(after.label(resources))
        awaitText("Genre ${after.genre}")
        compose.onNodeWithText(before.label(resources)).assertDoesNotExist()
        compose.onNodeWithText("Duplicate").assertDoesNotExist()
        assertEquals(1, mix.round("all"))
        assertEquals(0, mix.round("series"))
    }

    @Test fun upperTabsSelectTheirOwnContent() {
        showHome()
        tab("Главное").assertIsSelected()
        awaitText("one-all")
        for ((label, content) in listOf(
            "Фильмы" to "one-movies", "Сериалы" to "one-series",
            "Библиотека" to "one-library", "Каталог" to "Discover", "Главное" to "one-all"
        )) {
            tab(label).performClick()
            tab(label).assertIsSelected()
            awaitText(content)
        }
    }

    @Config(qualifiers = "ru-w412dp-h915dp-port")
    @Test fun phoneHomeRetryShowsLoadingAndReloadsAfterOwnerSessionRenewal() {
        val renewals = AtomicInteger()
        val allowRenewal = CompletableDeferred<Unit>()
        val reads = AtomicInteger()
        val api = NativeCatalog("https://example.invalid", jsonLoader = { url ->
            when (url.path) {
                "/api/profiles" -> if (renewals.get() < 2) throw NativeCatalog.Failure(401) else
                    JSONObject("""{"selected":true,"currentId":"two","items":[{"id":"one"},{"id":"two"}]}""")
                "/api/guests/me" -> throw NativeCatalog.Failure(401)
                "/api/home" -> {
                    assertTrue("expectedProfileId=two" in url.query)
                    reads.incrementAndGet()
                    JSONObject("""{"rows":[{"kind":"continue","name":"Current profile",
                        "items":[{"id":"two","title":"Recovered title"}]}]}""")
                }
                else -> error(url.path)
            }
        }, renewHomeSession = {
            if (renewals.incrementAndGet() == 1) false else {
                allowRenewal.await()
                true
            }
        })
        lateinit var pages: NativeScreens
        compose.runOnIdle {
            pages = NativeScreens(compose.activity, api, {}, {})
            compose.activity.setContentView(pages.view)
            pages.activate("all")
            pages.view.visibility = View.VISIBLE
        }

        tab("Главное").assertIsSelected()
        awaitText("Не удалось загрузить раздел")
        compose.onNodeWithText("Открыть в витрине").assertIsDisplayed()
        compose.onNodeWithText("Повторить").performTouchInput { click() }
        awaitText("Загружаем подборки…")
        compose.onNodeWithText("Не удалось загрузить раздел").assertDoesNotExist()
        assertEquals(0, reads.get())
        allowRenewal.complete(Unit)

        awaitText("Recovered title")
        tab("Главное").assertIsSelected()
        compose.onNodeWithText("Повторить").assertDoesNotExist()
        compose.runOnIdle { pages.refreshHomeOnResume() }
        compose.waitForIdle()
        assertEquals(2, renewals.get())
        assertEquals(1, reads.get())
    }

    @Config(qualifiers = "ru-w412dp-h915dp-port")
    @Test fun homeRecoversWhenConnectionReturnsDuringAnUnfinishedLoad() {
        val releaseOfflineLoad = CompletableDeferred<Unit>()
        val rows = AtomicInteger()
        val api = NativeCatalog("https://example.invalid", jsonLoader = { url ->
            when (url.path) {
                "/api/guests/me" -> JSONObject("""{"profileId":"guest","profile":{"id":"guest"}}""")
                "/api/home" -> {
                    val attempt = rows.incrementAndGet()
                    assertTrue("expectedProfileId=guest" in url.query)
                    if (attempt == 1) releaseOfflineLoad.await()
                    if (attempt <= 3) throw NativeCatalog.Failure(503)
                    JSONObject("""{"rows":[{"kind":"continue","name":"Guest profile",
                        "items":[{"id":"guest-title","title":"Recovered guest title"}]}]}""")
                }
                else -> error(url.path)
            }
        })
        api.useGuestRoute()
        val resume = mutableStateOf(0)
        compose.setContent { NativeHome(api, mode.value, {}, {}, resume = resume.value) {} }
        try {
            compose.waitUntil(5_000) { rows.get() == 1 }
            repeat(2) { compose.runOnIdle { resume.value++ } }
            compose.waitForIdle()
            assertEquals(1, rows.get())
        } finally {
            releaseOfflineLoad.complete(Unit)
        }
        awaitText("Recovered guest title")
        compose.onNodeWithText("Повторить").assertDoesNotExist()
        assertEquals(4, rows.get())
    }

    @Test fun partialCatalogKeepsPersonalRowsAndRetryCachesTheHeroWithThePage() {
        val details = AtomicInteger()
        val api = NativeCatalog("https://example.invalid", jsonLoader = { url ->
            when (url.path) {
                "/api/profiles" -> JSONObject("""{"selected":true,"currentId":"one","items":[{"id":"one"}]}""")
                "/api/home" -> when {
                    "mode=movies" in url.query -> JSONObject(
                        """{"rows":[{"kind":"continue","name":"Movies","items":[{"id":"2","title":"B"}]}]}"""
                    )
                    loads.incrementAndGet() == 1 -> JSONObject(
                        """{"catalogError":"unavailable","rows":[{"kind":"continue","name":"Personal",
                           "items":[{"id":"3","title":"C"}]}]}"""
                    )
                    else -> JSONObject(
                        """{"rows":[{"kind":"posters","name":"Popular","items":[{"id":"1","title":"A"}]}]}"""
                    )
                }
                "/api/catalog/titles/1" -> {
                    details.incrementAndGet()
                    JSONObject("""{"overview":"Description"}""")
                }
                else -> error(url.path)
            }
        })
        compose.setContent { NativeHome(api, mode.value, { mode.value = it }, {}) {} }
        awaitText("Personal")
        awaitText("Каталог временно недоступен")
        compose.onNodeWithText("Повторить").performClick()
        awaitText("Description")
        tab("Фильмы").performClick()
        awaitText("Movies")
        tab("Главное").performClick()
        awaitText("Description")
        assertEquals(2, loads.get())
        assertEquals(1, details.get())
    }

    @Test fun catalogPageAfterProfileChangeHidesOldRatingsAndRestartsAtPageOne() {
        val api = NativeCatalog("https://example.invalid", jsonLoader = { url ->
            when (url.path) {
                "/api/profiles" -> JSONObject(
                    """{"selected":true,"currentId":"$profile","items":[{"id":"$profile"}]}"""
                )
                "/api/catalog/discover" -> {
                    val second = "page=2" in url.query
                    if (second) profile = "two"
                    items(if (second) "Mixed" else "First $profile").put("totalPages", 2)
                }
                else -> error(url.path)
            }
        })
        compose.setContent { NativeHome(api, "catalog", {}, {}) {} }
        awaitText("First one")
        compose.onNodeWithText("Показать ещё").performClick()
        awaitText("Повторить")
        compose.onNodeWithText("First one").assertDoesNotExist()
        compose.onNodeWithText("Mixed").assertDoesNotExist()
        compose.onNodeWithText("Повторить").performClick()
        awaitText("First two")
    }

    @Config(qualifiers = "ru-w412dp-h915dp-port")
    @Test fun searchWaitsForTapAndClearsFocusOnSubmit() {
        // Android restores focus to the first field in hardware keyboard mode.
        InstrumentationRegistry.getInstrumentation().setInTouchMode(true)
        showHome()
        awaitText("one-all")
        compose.runOnIdle { mode.value = "search" }
        val field = compose.onNode(hasSetTextAction())
        field.assertIsNotFocused()
        awaitText("Trending")
        field.assertIsNotFocused()
        field.performTouchInput { click() }
        field.assertIsFocused()
        field.performTextInput("Solaris")
        awaitText("Result Solaris")
        field.performImeAction()
        field.assertIsNotFocused()
        awaitText("Result Solaris")
    }

    @Config(qualifiers = "ru-w1280dp-h800dp-land-mdpi")
    @Test fun searchResultOpensOnceAcrossTabletRotationAndKeepsTheQuery() {
        InstrumentationRegistry.getInstrumentation().setInTouchMode(true)
        val targets = mutableListOf<String>()
        lateinit var pages: NativeScreens
        lateinit var stage: CatalogStage
        lateinit var web: View
        compose.runOnIdle {
            web = View(compose.activity).apply { visibility = View.GONE }
            pages = NativeScreens(compose.activity, api, { path ->
                targets.add(path)
                stage.prepareTitle()
            }, {})
            stage = CatalogStage(pages.view, web)
            compose.activity.setContentView(stage.view, FrameLayout.LayoutParams(1280, 800))
            pages.activate("all")
            pages.select("search")
            pages.view.visibility = View.VISIBLE
        }
        awaitText("Trending")
        val field = compose.onNode(hasSetTextAction())
        field.performTouchInput { click() }
        field.performTextInput("Series")
        awaitText("Result Series")
        compose.onNodeWithText("Result Series").performTouchInput { click() }

        compose.runOnIdle {
            assertTrue(stage.waiting)
            assertTrue(stage.view.width > stage.view.height)
            // MainActivity handles rotation in place, keeping both views attached.
            stage.view.dispatchConfigurationChanged(Configuration(compose.activity.resources.configuration).apply {
                orientation = Configuration.ORIENTATION_PORTRAIT
                screenWidthDp = 800
                screenHeightDp = 1280
            })
            stage.view.layoutParams = FrameLayout.LayoutParams(800, 1280)
        }
        compose.runOnIdle {
            assertTrue(stage.view.width < stage.view.height)
            assertTrue(stage.ignoreHistoryUpdate("/"))
            assertEquals(View.VISIBLE, pages.view.visibility)
            assertEquals(View.VISIBLE, web.visibility)
            stage.showTitle()
        }
        // The fade runs on Android's ViewPropertyAnimator, outside the Compose test clock.
        shadowOf(Looper.getMainLooper()).idleFor(2L * EnterMillis, TimeUnit.MILLISECONDS)
        compose.runOnIdle {
            assertEquals(View.GONE, pages.view.visibility)
            assertEquals(View.VISIBLE, web.visibility)
            assertFalse(stage.waiting)
            // Back from the web title reactivates the current tab.
            pages.activate(null)
            pages.view.visibility = View.VISIBLE
            web.visibility = View.GONE
        }
        awaitText("Result Series")
        field.assertIsNotFocused()
        assertEquals(listOf("/title/tmdb:tv:42"), targets)
        compose.runOnIdle {
            assertEquals("/search", pages.route)
            assertTrue(pages.back())
            assertEquals("/", pages.route)
        }
    }

    @Config(qualifiers = "ru-w800dp-h1280dp-port")
    @Test fun hiddenScreenWaitsForLoginAndRefreshesOnceAfterChanges() {
        lateinit var pages: NativeScreens
        compose.runOnIdle {
            pages = NativeScreens(compose.activity, api, {}, {})
            compose.activity.setContentView(pages.view)
        }
        compose.waitForIdle()
        assertEquals(0, profiles.get())
        compose.runOnIdle {
            pages.activate("all")
            pages.view.visibility = android.view.View.VISIBLE
        }
        awaitText("one-all")
        compose.runOnIdle { pages.activate("all") }
        compose.waitForIdle()
        assertEquals(1, loads.get())
        compose.runOnIdle {
            pages.refreshOnReturn()
            pages.refreshOnReturn()
            pages.activate(null)
        }
        compose.waitForIdle()
        compose.waitUntil(5_000) { loads.get() >= 2 }
        assertEquals(2, loads.get())
        compose.runOnIdle { pages.clear() }
        compose.onNodeWithText("one-all").assertDoesNotExist()
        assertEquals(2, profiles.get())
        compose.runOnIdle {
            profile = "two"
            pages.activate("all")
        }
        awaitText("two-all")
        assertEquals(3, loads.get())
    }

    @Test fun refreshReplacesCachedRowsWhenProfileChanges() {
        showHome()
        awaitText("one-all")
        compose.runOnIdle {
            profile = "two"
            refresh.value++
        }
        awaitText("two-all")
        compose.onNodeWithText("one-all").assertDoesNotExist()
        compose.onNodeWithText("Title one").assertDoesNotExist()
        compose.onNodeWithText("Title two").assertIsDisplayed()
    }

    @Test fun backTraversesVisitsWithoutAddingDuplicates() {
        compose.runOnIdle {
            var profileReturns = 0
            val pages = NativeScreens(compose.activity, api, {}, {}) { profileReturns++ }
            pages.activate("all")
            for (mode in listOf("series", "search", "search", "all")) pages.select(mode)
            pages.activate("watchlist", fromProfile = true)
            assertTrue(pages.back())
            assertEquals(1, profileReturns)
            assertTrue(pages.back())
            assertEquals("search", pages.mode)
            assertTrue(pages.back())
            assertEquals("series", pages.mode)
            assertTrue(pages.back())
            assertEquals("all", pages.mode)
            assertFalse(pages.back())
            pages.select("movies")
            pages.clear()
            pages.activate("search")
            assertFalse(pages.back())
        }
    }
}
