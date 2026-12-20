package app.torsher.androidtv

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsNotFocused
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import androidx.test.platform.app.InstrumentationRegistry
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
class ServerUiTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private val connected = AtomicReference<String>()
    private val checked = AtomicReference<String>()

    private fun showDialog(status: Int = 200) {
        InstrumentationRegistry.getInstrumentation().setInTouchMode(true)
        compose.runOnIdle {
            compose.activity.showAddServerDialog(
                errorText = { _, _ -> "Нет ответа" },
                request = HealthRequest { url, _ ->
                    checked.set(url)
                    status to """{"status":"ok"}"""
                },
                onConnected = connected::set,
            )
        }
    }

    @Test fun phoneRejectsInvalidInputAndConnectsFromIme() {
        showDialog()
        compose.onNodeWithText("Добавить сервер").assertIsDisplayed()
        compose.onNodeWithText("Подключиться").assertIsNotEnabled()
        val field = compose.onNode(hasSetTextAction())
        field.assertIsNotFocused()
        field.performTouchInput { click() }
        field.performTextReplacement("bad address")
        field.performImeAction()
        val error = compose.activity.getString(R.string.shell_errors_invalid)
        compose.onNodeWithText(error).assertIsDisplayed()
        assertNull(checked.get())
        field.performTextReplacement(" https://example.invalid/panel/ ")
        compose.onNodeWithText(error).assertDoesNotExist()
        field.performImeAction()
        compose.waitUntil(timeoutMillis = 5_000) { connected.get() != null }
        assertEquals("https://example.invalid/api/health", checked.get())
        assertEquals("https://example.invalid", connected.get())
    }

    @Config(qualifiers = "ru-w1024dp-h768dp-land")
    @Test fun tabletKeepsFailedServerEditableAndAllowsCancel() {
        showDialog(status = 503)
        val field = compose.onNode(hasSetTextAction())
        field.performTextReplacement("media.local:8080")
        compose.onNodeWithText("Подключиться").performClick()
        compose.waitUntil(timeoutMillis = 5_000) {
            compose.onAllNodesWithText("Нет ответа").fetchSemanticsNodes().isNotEmpty()
        }
        field.performTextReplacement("media.local:9090")
        compose.onNodeWithText("Нет ответа").assertDoesNotExist()
        compose.onNodeWithText(compose.activity.getString(android.R.string.cancel)).performClick()
        compose.onNodeWithText("Добавить сервер").assertDoesNotExist()
        assertNull(connected.get())
    }

    @Config(qualifiers = "ru-w640dp-h320dp-land")
    @Test fun keyboardResizePreservesInputAndKeepsValidationVisible() {
        val height = mutableStateOf(320.dp)
        compose.setContent {
            Box(Modifier.height(height.value)) {
                ShellApp(
                    screen = ShellScreen.Address(""),
                    onConnect = connected::set, onChangeAddress = {}, onContinueOutdated = {},
                )
            }
        }
        val field = compose.onNode(hasSetTextAction())
        field.performTextReplacement("https://")
        field.performImeAction()
        compose.runOnIdle { height.value = 180.dp }
        compose.onNodeWithText("https://").assertIsDisplayed()
        compose.onNodeWithText(compose.activity.getString(R.string.shell_errors_invalid)).assertIsDisplayed()
        compose.onNodeWithText("Подключиться").assertIsDisplayed()
        compose.runOnIdle { height.value = 320.dp }
        compose.onNodeWithText("https://").assertIsDisplayed()
        assertNull(connected.get())
    }

    @Config(qualifiers = "ru-w640dp-h320dp-land")
    @Test fun shortViewportAllowsScrollingToSavedServers() {
        compose.setContent {
            ShellApp(
                screen = ShellScreen.Address(
                    "media.local", servers = listOf("http://media.local", "https://backup.invalid")
                ),
                onConnect = connected::set, onChangeAddress = {}, onContinueOutdated = {},
            )
        }
        compose.onNodeWithText("https://backup.invalid").performScrollTo().assertIsDisplayed().performClick()
        assertEquals("https://backup.invalid", connected.get())
    }
}
