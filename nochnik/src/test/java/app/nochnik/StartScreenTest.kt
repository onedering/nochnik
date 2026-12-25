package app.nochnik

import androidx.activity.ComponentActivity
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "ru-w360dp-h640dp-port")
class StartScreenTest {
    @get:Rule val ui = createAndroidComposeRule<ComponentActivity>()

    @Test fun serverNeedsNoCredentialsAndSetupIsExplicit() {
        var opens = 0
        lateinit var discovery: Discovery
        ui.setContent {
            val scope = rememberCoroutineScope()
            val state = remember { Discovery(AccountStore(ui.activity), scope, "ru-RU") }
            discovery = state
            DiscoverScreen(state, null, false, {}, state::show, { opens++ }, {}, {})
        }
        ui.onNodeWithText("Подключить Torsher").assertDoesNotExist()
        ui.runOnIdle { discovery.show(Destination.Profile) }
        ui.onNodeWithText("Подключить Torsher").performScrollTo().performClick()
        assertEquals(1, opens)
        ui.runOnIdle { discovery.back() }
        ui.onNodeWithText("Настроить Ночник").performClick()
        ui.onNodeWithText("RuTracker.org").assertIsDisplayed()
        ui.onNodeWithText("Проверить и сохранить").assertDoesNotExist()
        ui.onNodeWithText("Назад").performClick()
        ui.onNodeWithText("Открыть файл или magnet").performScrollTo().assertIsDisplayed()
    }

    @Test fun trackerChallengeOffersManualRecovery() {
        var picks = 0
        ui.setContent {
            val scope = rememberCoroutineScope()
            val state = remember {
                Discovery(AccountStore(ui.activity), scope, "ru-RU").apply { show(Destination.Releases) }
            }
            DiscoverScreen(state, R.string.challenge, false, {}, state::show, {}, {}, pick = { picks++ })
        }
        ui.onNodeWithText("Повторить").assertDoesNotExist()
        ui.onNodeWithText("Открыть RuTracker").performScrollTo().assertIsDisplayed()
        ui.onNodeWithText("Открыть .torrent").performScrollTo().performClick()
        ui.runOnIdle { assertEquals(1, picks) }
    }

    @Test fun invalidFileDoesNotHideManualTrackerActions() {
        ui.setContent {
            val scope = rememberCoroutineScope()
            val state = remember {
                Discovery(AccountStore(ui.activity), scope, "ru-RU").apply {
                    find(Title(42, false, "Фильм", "Movie", "2008", "", null, 0.0))
                }
            }
            DiscoverScreen(state, R.string.bad_file, false, {}, state::show, {}, {}, {})
        }
        ui.onNodeWithText(ui.activity.getString(R.string.bad_file)).performScrollTo().assertIsDisplayed()
        ui.onNodeWithText(ui.activity.getString(R.string.manual_tracker)).performScrollTo().assertIsDisplayed()
        ui.onNodeWithText("Открыть .torrent").performScrollTo().assertIsDisplayed()
    }

    @Test fun setupOffersCatalogOnlyWithJustTmdbKey() {
        ui.setContent {
            val scope = rememberCoroutineScope()
            val state = remember {
                Discovery(AccountStore(ui.activity), scope, "ru-RU").apply { show(Destination.Settings) }
            }
            DiscoverScreen(state, null, false, {}, state::show, {}, {}, {})
        }
        ui.onNodeWithText("Сохранить только TMDB").assertDoesNotExist()
        val keyLabel = hasText("Ключ API или токен чтения")
        ui.onNode(hasSetTextAction() and (keyLabel or hasAnyDescendant(keyLabel)))
            .performTextInput("test-key")
        ui.onNodeWithText("Сохранить только TMDB").performScrollTo().assertIsDisplayed()
        ui.onNodeWithText("Проверить и сохранить").assertDoesNotExist()
    }

    @Test fun homeShowsBothKindsAndOpensTheRightTitle() {
        val film = Title(42, false, "Фильм A", "", "2022", "", null, 8.0)
        val show = film.copy(tv = true, name = "Сериал Б")
        var chosen: Title? = null
        ui.setContent { HomeShelves(listOf(film, show), null) { chosen = it } }
        ui.onNodeWithText(film.name).performClick()
        assertEquals(film, chosen)
        ui.onNodeWithText(show.name).performClick()
        assertEquals(show, chosen)
    }

    @Test fun sharedTouchCarouselAdvancesAndOpensTheVisibleCard() {
        val a = Title(1, false, "А", "", "2022", "", null, 8.0)
        val b = a.copy(id = 2, name = "Б")
        var chosen: Title? = null
        ui.setContent { PickCard(listOf(a, b), null) { chosen = it } }
        ui.onNodeWithText("Раздачи RuTracker").performClick()
        val expected = if (chosen == a) b else a
        ui.onNodeWithText("Другой вариант").performClick()
        ui.waitForIdle()
        ui.onNodeWithText("Раздачи RuTracker").performClick()
        assertEquals(expected, chosen)
    }
}
