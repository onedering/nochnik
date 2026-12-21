package app.torsher.androidtv

import androidx.activity.ComponentActivity
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "ru-w360dp-h640dp-port-mdpi")
class PrivacyNoticeTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    @Test fun bundledNoticeCanBeReadBeforeConnecting() {
        var closed = false
        compose.setContent { PrivacyNotice { closed = true } }
        val title = compose.onNodeWithText("Политика конфиденциальности", substring = true)
        title.assertIsDisplayed()
        val button = compose.onNodeWithText("Закрыть")
        button.performKeyInput { pressKey(Key.DirectionDown) }
        compose.waitForIdle()
        title.assertIsNotDisplayed()
        compose.onNodeWithText("Хранение и удаление").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Обращения публичны", substring = true).performScrollTo().assertIsDisplayed()
        button.performClick()
        compose.runOnIdle { assertTrue(closed) }
    }

    @Test
    @Config(qualifiers = "en-w360dp-h640dp-port-mdpi")
    fun englishLocaleShowsTheBundledEnglishNotice() {
        var closed = false
        compose.setContent { PrivacyNotice { closed = true } }
        compose.onNodeWithText("Privacy Policy", substring = true).assertIsDisplayed()
        compose.onNodeWithText("Политика конфиденциальности", substring = true).assertDoesNotExist()
        compose.onNodeWithText("Close").performClick()
        compose.runOnIdle { assertTrue(closed) }
    }
}
