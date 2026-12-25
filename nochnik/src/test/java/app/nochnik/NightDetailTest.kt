package app.nochnik

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.runtime.*
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "ru-w360dp-h640dp-port")
class NightDetailTest {
    @get:Rule val ui = createAndroidComposeRule<ComponentActivity>()

    private val title = Title(42, false, "Дорога к звёздам", "Road to the Stars", "2026",
        "Путешествие к далёкой планете.", null, 7.8)

    @Test fun synopsisAndPrimaryActionPrecedeThePersonalActions() {
        var plays = 0
        var backs = 0
        ui.setContent {
            NightDetail(title, null, panelColor(false), false, false, {}, {}, { plays++ }, { backs++ })
        }
        val back = ui.onNodeWithContentDescription("Назад")
        val synopsis = ui.onNodeWithText(title.description)
        val watch = ui.onNodeWithText("Смотреть")
        val save = ui.onNodeWithContentDescription("Добавить в «Буду смотреть»")
        val more = ui.onNodeWithContentDescription("Другие действия")
        assertTrue(back.bounds().bottom <= synopsis.bounds().top)
        assertTrue(synopsis.bounds().bottom <= watch.bounds().top)
        assertTrue(watch.bounds().bottom <= save.bounds().top)
        assertTrue(save.bounds().right <= more.bounds().left)
        assertEquals(0, plays)
        watch.performClick()
        back.performClick()
        assertEquals(1, plays)
        assertEquals(1, backs)
    }

    @Test fun savedAndWatchedActionsExposeTheirCurrentState() {
        ui.setContent {
            var saved by remember { mutableStateOf(false) }
            var watched by remember { mutableStateOf(false) }
            NightDetail(title, null, panelColor(true), saved, watched, { saved = !saved }, { watched = !watched }, {}, {})
        }
        val more = ui.onNodeWithContentDescription("Другие действия")
        val markWatched = ui.onNode(hasText("Просмотрено") and isToggleable())
        val save = ui.onNodeWithContentDescription("Добавить в «Буду смотреть»")
        save.assertIsOff().performClick()
        ui.onNodeWithContentDescription("Убрать из «Буду смотреть»").assertIsOn()
        markWatched.assertDoesNotExist()
        more.performClick()
        markWatched.assertIsOff().performClick()
        markWatched.assertDoesNotExist()
        more.performClick()
        markWatched.assertIsOn()
        ui.onNodeWithContentDescription("Закрыть").performClick()
        markWatched.assertDoesNotExist()
    }

    @Test fun releaseCardsShowMetadataAndKeepTheSelectedReleaseIdentity() {
        val first = Release(44L, "Тестовая раздача 2026", "4 GB", 5)
        val second = Release(52L, "Другая раздача 2026", "8 GB", 0)
        var opened: Release? = null
        ui.setContent {
            Column {
                NightReleaseRow(first, panelColor(false), enabled = true) { opened = it }
                NightReleaseRow(second, panelColor(false), enabled = false) { opened = it }
            }
        }
        ui.onNodeWithText("4 GB").assertIsDisplayed()
        ui.onNodeWithText("↑ Раздают 5").assertIsDisplayed()
        ui.onNodeWithText(second.name).assertIsNotEnabled()
        ui.onNodeWithText(first.name).performClick()
        assertEquals(first, opened)
    }

    @Test fun sessionErrorSuppressesEmptyReleaseTextWhileTrackerErrorsOfferSettings() {
        var error by mutableStateOf<Int?>(R.string.error)
        var settings = 0
        lateinit var discovery: Discovery
        val store = AccountStore(ui.activity)
        ui.setContent {
            val scope = rememberCoroutineScope()
            discovery = remember { Discovery(store, scope, "ru-RU") }
            LazyColumn {
                releaseRows(discovery, panelColor(false), {}, { settings++ }, error)
            }
        }
        val empty = ui.onNodeWithText("Ничего не найдено")
        empty.assertDoesNotExist()
        ui.runOnIdle { error = null }
        empty.assertIsDisplayed()
        ui.runOnIdle { discovery.find(title) }
        empty.assertDoesNotExist()
        ui.onNodeWithText(title.name).assertIsDisplayed()
        ui.onNodeWithText("Подключения").performClick()
        assertEquals(1, settings)
    }

    private fun SemanticsNodeInteraction.bounds(): Rect = fetchSemanticsNode().boundsInRoot
}
