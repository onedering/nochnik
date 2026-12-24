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
        ui.setContent {
            val scope = rememberCoroutineScope()
            val state = remember { Discovery(AccountStore(ui.activity), scope, "ru-RU") }
            DiscoverScreen(state, null, false, {}, state::show, { opens++ }, {})
        }
        ui.onNodeWithText("Подключить Torsher").performScrollTo().performClick()
        assertEquals(1, opens)
        ui.onNodeWithText("Настроить Ночник").performClick()
        ui.onNodeWithText("RuTracker.org").assertIsDisplayed()
        ui.onNodeWithText("Проверить и сохранить").assertDoesNotExist()
        ui.onNodeWithText("Назад").performClick()
        ui.onNodeWithText("Открыть файл или magnet").performScrollTo().assertIsDisplayed()
    }
}
