package app.nochnik

import androidx.activity.ComponentActivity
import androidx.compose.runtime.*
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
class NightHomeTest {
    @get:Rule val ui = createAndroidComposeRule<ComponentActivity>()

    @Test fun changingThemePreservesDraftAndRequiresExplicitStart() {
        var request: String? = null
        ui.setContent {
            var oled by remember { mutableStateOf(false) }
            NightHome(Page.Home(), oled, { oled = it }, {}, { request = it }, {}, {})
        }
        ui.onNodeWithText("Графит").assertIsSelected()
        ui.onNodeWithText("Найти видео").assertDoesNotExist()
        ui.onNode(hasSetTextAction()).performTextInput("  magnet:?xt=test  ")
        ui.onNodeWithText("OLED").performClick().assertIsSelected()
        assertEquals(null, request)
        ui.onNodeWithText("Найти видео").performScrollTo().performClick()
        assertEquals("magnet:?xt=test", request)
    }

    @Test fun selectionUsesOriginalIndexAndCanBeCancelled() {
        var chosen: Int? = null
        val files = listOf(VideoEntry(3, "A.mkv", 400), VideoEntry(9, "B.mp4", 900))
        ui.setContent {
            NightHome(Page.Choose(files), true, {}, {}, {}, { chosen = it.index }, { chosen = null })
        }
        ui.onNodeWithText("B.mp4").performClick()
        assertEquals(9, chosen)
        ui.onNodeWithText("Отмена").performClick()
        assertEquals(null, chosen)
    }
}
