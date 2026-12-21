package app.torsher.androidtv

import androidx.activity.ComponentActivity
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.pressKey
import androidx.test.platform.app.InstrumentationRegistry
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "ru-w360dp-h640dp-port")
class AccountChooserTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private val picked = AtomicReference<Pair<String, Boolean>>()
    private val added = AtomicReference<Pair<String, Boolean>>()
    private val cancelled = AtomicInteger()
    private val anna = TouchAccount("anna", "Анна")
    private val boris = TouchAccount("boris", "Борис")

    private fun show(
        touch: Boolean,
        accounts: List<TouchAccount> = listOf(anna, boris),
        currentId: String? = null,
        defaultId: String? = null,
    ) {
        InstrumentationRegistry.getInstrumentation().setInTouchMode(touch)
        compose.setContent {
            AccountChooser(
                accounts, currentId, defaultId,
                onChoose = { id, remember -> picked.set(id to remember) },
                onAdd = { name, remember -> added.set(name to remember) },
                onCancel = { cancelled.incrementAndGet() },
            )
        }
    }

    private fun press(key: Key) {
        compose.onRoot().performKeyInput { pressKey(key) }
        compose.waitForIdle()
    }

    @Config(qualifiers = "ru-w960dp-h540dp-land")
    @Test fun remoteStartsOnCurrentAndCanClearDefaultWhenSwitching() {
        show(touch = false, currentId = anna.id, defaultId = boris.id)
        compose.onNodeWithText(anna.name).assertIsFocused()
        press(Key.DirectionUp)
        compose.onNodeWithText("Открывать выбранный аккаунт при запуске Torsher.")
            .assertIsFocused().assertIsOn()
        press(Key.DirectionCenter)
        compose.onNodeWithText("Спрашивать, какой аккаунт открыть при запуске Torsher.")
            .assertIsOff()
        press(Key.DirectionDown)
        press(Key.DirectionDown)
        compose.onNodeWithText(boris.name).assertIsFocused()
        press(Key.DirectionCenter)
        assertEquals(boris.id to false, picked.get())
    }

    @Config(qualifiers = "ru-w960dp-h540dp-land")
    @Test fun remoteStartsOnDefaultWithoutCurrentAccount() {
        show(touch = false, defaultId = boris.id)
        compose.onNodeWithText(boris.name).assertIsFocused()
        press(Key.DirectionCenter)
        assertEquals(boris.id to true, picked.get())
    }

    @Config(qualifiers = "ru-w960dp-h540dp-land")
    @Test fun remoteCanMoveFromNewAccountNameToSignIn() {
        show(touch = false, currentId = boris.id)
        press(Key.DirectionDown)
        compose.onNodeWithText("Добавить аккаунт").assertIsFocused()
        press(Key.DirectionCenter)
        val name = compose.onNode(hasSetTextAction()).assertIsFocused()
        name.performTextReplacement("Маша")
        press(Key.DirectionDown)
        compose.onNodeWithText("По умолчанию").assertIsFocused()
        press(Key.DirectionDown)
        compose.onNodeWithText("Перейти ко входу").assertIsFocused()
        press(Key.DirectionCenter)
        assertEquals("Маша" to false, added.get())
    }

    @Test fun phoneScrollsToAddAndSubmitsTrimmedNameFromIme() {
        show(touch = true, accounts = (1..9).map { TouchAccount("account-$it", "Аккаунт $it") })
        compose.onNodeWithText("Добавить аккаунт").performScrollTo().assertIsDisplayed().performClick()
        compose.onNodeWithText("Перейти ко входу").assertIsNotEnabled()
        val name = compose.onNode(hasSetTextAction())
        name.performTouchInput { click() }
        name.performTextReplacement("   ")
        name.performImeAction()
        assertNull(added.get())
        name.performTextReplacement("  Катя  ")
        compose.onNodeWithText("По умолчанию").performClick().assertIsOn()
        name.performImeAction()
        assertEquals("Катя" to true, added.get())
    }

    @Config(qualifiers = "ru-w1024dp-h768dp-land")
    @Test fun backReturnsFromAddBeforeCancellingTheChooser() {
        show(touch = true)
        compose.onNodeWithText("Добавить аккаунт").performClick()
        compose.onNodeWithText("К списку аккаунтов").assertIsDisplayed()
        compose.runOnIdle { compose.activity.onBackPressedDispatcher.onBackPressed() }
        compose.onNodeWithText(anna.name).assertIsDisplayed()
        assertEquals(0, cancelled.get())
        assertNull(added.get())
        compose.runOnIdle { compose.activity.onBackPressedDispatcher.onBackPressed() }
        assertEquals(1, cancelled.get())
    }
}
