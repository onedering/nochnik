package app.torsher.androidtv

import android.app.Activity
import android.content.Intent
import android.net.Uri
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import java.util.concurrent.CopyOnWriteArrayList
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDialog

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "ru-w360dp-h640dp-port")
class KinopoiskDialogTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private val reads = CopyOnWriteArrayList<String>()

    private fun show(owner: Boolean) {
        val api = NativeCatalog("https://media.example", jsonLoader = { url ->
            reads.add(url.path)
            when (url.path) {
                "/api/profiles" -> JSONObject("""{"selected":true,"currentId":"test",
                    "items":[{"id":"test","name":"Зритель","language":"ru_RU"}]}""")
                "/api/profiles/test/imports" -> if (owner) JSONObject("""{"job":null,"last":null,"unmatched":0}""")
                    else throw NativeCatalog.Failure(401)
                else -> error("Unexpected GET")
            }
        })
        compose.runOnIdle { compose.activity.showKinopoiskImport(api) }
    }

    private fun await(text: String) {
        compose.waitUntil(5_000) {
            compose.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty()
        }
    }

    @Test fun deviceViewerCannotChooseAFile() {
        show(owner = false)
        await("Для импорта войди как владелец сервера.")
        compose.onNodeWithText("Выбрать CSV").assertDoesNotExist()
        compose.onNodeWithText("Закрыть").performClick()
    }

    @Config(qualifiers = "ru-w640dp-h320dp-land")
    @Test fun localPickerShowsOnlyPreviewUntilExplicitSend() {
        show(owner = true)
        await("Выбрать CSV")
        val before = reads.toList()
        compose.onNodeWithText("Выбрать CSV").performScrollTo().performClick()
        compose.runOnIdle {
            val activity = shadowOf(compose.activity)
            val request = activity.nextStartedActivityForResult.intent
            assertEquals(Intent.ACTION_OPEN_DOCUMENT, request.action)
            assertTrue(request.getBooleanExtra(Intent.EXTRA_LOCAL_ONLY, false))
            val uri = Uri.parse("content://example.invalid/ratings")
            val csv = "Title,Year,Title Type,Your Rating,Kinopoisk ID\nКосмос,2024,movie,7,99999"
            shadowOf(compose.activity.contentResolver).registerInputStream(uri, csv.byteInputStream())
            activity.receiveResult(request, Activity.RESULT_OK, Intent().setData(uri))
        }
        await("Отправить на сверку")
        compose.onNodeWithText("Космос (2024) · 7/10").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Добавить новые оценки").assertDoesNotExist()
        compose.onNodeWithText("Закрыть").performScrollTo().performClick()
        compose.waitUntil(5_000) { !ShadowDialog.getLatestDialog().isShowing }
        assertEquals(before, reads.toList())
    }
}
