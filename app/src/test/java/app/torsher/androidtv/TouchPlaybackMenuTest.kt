package app.torsher.androidtv

import android.content.pm.PackageManager
import androidx.activity.ComponentActivity
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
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
@Config(sdk = [35], qualifiers = "ru-w360dp-h640dp-port")
class TouchPlaybackMenuTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private lateinit var menu: PlayerMenuView
    private val selected = mutableListOf<TouchAction>()

    private fun open(pip: Boolean = false) {
        compose.runOnIdle {
            val activity = compose.activity
            shadowOf(activity.packageManager).setSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE, pip)
            menu = PlayerMenuView(activity) { action ->
                assertFalse(menu.isOpen)
                selected += action
            }
            activity.setContentView(menu)
            assertFalse(menu.isOpen)
            menu.show()
            assertTrue(menu.isOpen)
        }
    }

    @Test fun onlyTransportButtonsSendTheExistingTorsherKeysOnce() {
        open()
        compose.runOnIdle { menu.show() }
        compose.onNodeWithText("Картинка в картинке").assertDoesNotExist()
        compose.onNodeWithContentDescription("Перемотать назад 10", substring = true)
            .assertHasClickAction().assertIsDisplayed().performClick()
        compose.runOnIdle { menu.show() }
        compose.onNodeWithText("Пуск / пауза").assertIsDisplayed().performTouchInput { click() }
        compose.runOnIdle { menu.show() }
        compose.onNodeWithContentDescription("Перемотать вперёд 10", substring = true)
            .assertHasClickAction().assertIsDisplayed().performClick()
        compose.runOnIdle {
            assertFalse(menu.isOpen)
            assertEquals(listOf(227, 179, 228), selected.map { it.key })
        }
    }

    @Test fun scrimCancelAndExternalDismissNeverTogglePlayback() {
        open()
        compose.onRoot().performTouchInput { click(Offset(center.x, center.y / 2)) }
        compose.runOnIdle {
            assertFalse(menu.isOpen)
            menu.show()
        }
        compose.onNodeWithText(compose.activity.getString(android.R.string.cancel)).performClick()
        compose.runOnIdle {
            assertFalse(menu.isOpen)
            menu.show()
            menu.dismiss()
            assertFalse(menu.isOpen)
            assertTrue(selected.isEmpty())
        }
    }

    @Config(qualifiers = "ru-w640dp-h240dp-land")
    @Test fun shortLandscapeScrollsToPipAndBackAndReopensAtTransport() {
        open(pip = true)
        compose.onNodeWithText("Картинка в картинке").performScrollTo().assertIsDisplayed().performClick()
        compose.runOnIdle { menu.show() }
        compose.onNodeWithText("Вернуться к фильму").performScrollTo().assertIsDisplayed().performClick()
        compose.runOnIdle {
            assertEquals(listOf(TouchAction.Pip, TouchAction.Back), selected)
            menu.show()
        }
        compose.onNodeWithText("Пуск / пауза").assertIsDisplayed()
    }
}
