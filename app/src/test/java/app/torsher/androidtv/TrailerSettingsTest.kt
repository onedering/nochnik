package app.torsher.androidtv

import android.app.Dialog
import android.content.Context
import android.util.Base64
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.core.content.edit
import androidx.core.view.descendants
import androidx.test.platform.app.InstrumentationRegistry
import javax.crypto.KeyGenerator
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDialog

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "ru-w360dp-h640dp-port")
class TrailerSettingsTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private val preferences by lazy { compose.activity.getSharedPreferences("test-trailers", Context.MODE_PRIVATE) }
    // Robolectric has no Android Keystore. Use a fresh AES key and the same GCM code.
    private val key = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
    private val store by lazy { TrailerStore(preferences) { key } }
    private val sample = "ab".repeat(16)
    private lateinit var dialog: Dialog

    private fun show(remote: Boolean = false) {
        InstrumentationRegistry.getInstrumentation().setInTouchMode(!remote)
        compose.runOnIdle {
            compose.activity.showTrailerSettings(store)
            dialog = ShadowDialog.getLatestDialog()
        }
        compose.onNodeWithText("Трейлеры").assertIsDisplayed()
    }

    private fun awaitRemoveButton() {
        compose.waitUntil(5_000) {
            compose.onAllNodesWithText("Удалить ключ").fetchSemanticsNodes().isNotEmpty()
        }
    }

    @Test fun encryptsWithFreshIvAndFallsBackOnMissingKeyOrCorruption() {
        assertNull(store.read())
        assertFalse(store.save(""))
        assertFalse(store.save("invalid"))
        assertTrue(preferences.all.isEmpty())
        assertTrue(store.save(sample))
        val first = preferences.all.values.single() as String
        assertFalse(first.contains(sample))
        assertFalse(Base64.decode(first, Base64.NO_WRAP).decodeToString().contains(sample))
        assertEquals(sample, TrailerStore(preferences) { key }.read())
        assertTrue(store.save(sample))
        val (name, value) = preferences.all.entries.single()
        assertNotEquals(first, value)
        val unreadable = TrailerStore(preferences) { null }
        assertNull(unreadable.read())
        assertFalse(unreadable.save("one.two.three"))
        assertEquals(sample, store.read())
        val bytes = Base64.decode(value as String, Base64.NO_WRAP)
        bytes[bytes.lastIndex] = (bytes.last().toInt() xor 1).toByte()
        preferences.edit { putString(name, Base64.encodeToString(bytes, Base64.NO_WRAP)) }
        assertNull(store.read())
        assertTrue(unreadable.save(null))
        assertTrue(preferences.all.isEmpty())
    }

    @Test fun passwordFieldRejectsBadFormatAndSavesFromKeyboard() {
        show()
        compose.runOnIdle {
            val window = dialog.window!!
            assertTrue(window.attributes.flags and WindowManager.LayoutParams.FLAG_SECURE != 0)
            val view = (window.decorView as ViewGroup).descendants.filterIsInstance<ComposeView>().single()
            assertEquals(View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS, view.importantForAutofill)
            assertEquals(View.IMPORTANT_FOR_CONTENT_CAPTURE_NO_EXCLUDE_DESCENDANTS, view.importantForContentCapture)
        }
        compose.onNodeWithText("Сохранить").assertIsNotEnabled()
        compose.onNodeWithText("Удалить ключ").assertDoesNotExist()
        val field = compose.onNode(hasSetTextAction()).assert(SemanticsMatcher.keyIsDefined(SemanticsProperties.Password))
        field.performClick().performTextReplacement("bad key")
        field.performImeAction()
        compose.onNodeWithText("Проверь ключ", substring = true).assertIsDisplayed()
        assertFalse(store.hasKey())
        field.performTextReplacement("  one.two.three  ")
        compose.onNodeWithText("Проверь ключ", substring = true).assertDoesNotExist()
        field.performImeAction()
        compose.waitUntil(5_000) { !dialog.isShowing }
        assertEquals("one.two.three", store.read())
    }

    @Config(qualifiers = "ru-w640dp-h320dp-land")
    @Test fun savedValueStaysHiddenAndCancelPreservesItInShortLightDialog() {
        assertTrue(store.save(sample))
        compose.runOnIdle { TouchTheme.setLight(compose.activity, true) }
        show()
        awaitRemoveButton()
        compose.onNodeWithText(sample).assertDoesNotExist()
        compose.onNodeWithText("Сохранить").assertIsNotEnabled()
        compose.onNode(hasSetTextAction()).performTextReplacement("cc".repeat(16))
        compose.onNodeWithText("Отмена").performScrollTo().assertIsDisplayed().performClick()
        assertEquals(sample, store.read())
    }

    @Config(qualifiers = "ru-w960dp-h540dp-land")
    @Test fun remoteCanRemoveExistingKeyWithoutOpeningKeyboard() {
        assertTrue(store.save(sample))
        show(remote = true)
        awaitRemoveButton()
        compose.onNodeWithText("Отмена").assertIsFocused().performKeyInput { pressKey(Key.DirectionDown) }
        compose.onNodeWithText("Удалить ключ").assertIsFocused().performKeyInput { pressKey(Key.DirectionCenter) }
        compose.waitUntil(5_000) { !dialog.isShowing }
        assertFalse(store.hasKey())
    }
}
