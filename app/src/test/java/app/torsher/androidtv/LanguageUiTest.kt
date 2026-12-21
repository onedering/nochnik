package app.torsher.androidtv

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "en-w360dp-h640dp-port-mdpi")
class LanguageUiTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    @Test fun englishPickerCanSelectDeviceLanguage() {
        var choice: TouchLanguage? = null
        compose.setContent { LanguagePicker(TouchLanguage.English) { choice = it } }
        compose.onNodeWithText("Language").assertIsDisplayed()
        compose.onNodeWithText("English", substring = true).assertIsSelected()
        compose.onNodeWithText("Use device language").performClick()
        compose.runOnIdle { assertEquals(TouchLanguage.System, choice) }
    }

    @Test
    @Config(qualifiers = "ru-w740dp-h320dp-land-mdpi")
    fun russianPickerHasEnglishOptionInShortWindow() {
        var choice: TouchLanguage? = null
        compose.setContent { LanguagePicker(TouchLanguage.System) { choice = it } }
        compose.onNodeWithText("Как на устройстве", substring = true).assertIsSelected()
        compose.onNodeWithText("English").performScrollTo().performClick()
        compose.runOnIdle { assertEquals(TouchLanguage.English, choice) }
    }

    @Test fun everyOverlayLabelComesFromTheAndroidBundle() {
        val ctx = compose.activity
        val labels = webLabels(ctx)
        assertEquals("Trailer", labels.getString("web_trailer"))
        assertEquals("What to watch", labels.getString("pick_heading"))
        assertFalse(labels.has("catalogLanguage"))
        val keys = Regex("""\bttText\.(\w+)""")
        for (file in ctx.assets.list("").orEmpty().filter { it.endsWith(".js") }) {
            val text = ctx.assets.open(file).bufferedReader().use { it.readText() }
            keys.findAll(text).map { it.groupValues[1] }.filterNot { it == "catalogLanguage" }.forEach {
                assertTrue("$file requires $it", labels.optString(it).isNotBlank())
            }
        }
    }

    @Test fun explicitLanguageAppliesLocallyWithoutWritingProfile() = runBlocking {
        val data = JSONObject("""{"selected":true,"currentId":"test","items":[{"id":"test","language":"ru_RU"}]}""")
        suspend fun viewer(option: TouchLanguage) = NativeCatalog(
            "https://media.example", jsonLoader = { data }, languageOverride = option.metadata
        ).viewer()
        assertEquals("en-US", viewer(TouchLanguage.English).language)
        assertEquals("ru-RU", viewer(TouchLanguage.System).language)
        assertEquals("ru_RU", data.getJSONArray("items").getJSONObject(0).getString("language"))
    }
}
