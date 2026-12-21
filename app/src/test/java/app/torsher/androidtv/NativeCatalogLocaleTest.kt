package app.torsher.androidtv

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import org.json.JSONObject
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "en-rUS-w1000dp-h900dp")
class NativeCatalogLocaleTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private fun catalog(vararg responses: Pair<String, String>): NativeCatalog {
        val pages = responses.toMap() + (
            "/api/profiles" to """{"selected":true,"currentId":"test","items":[{"id":"test","language":"ru-RU"}]}"""
        )
        return NativeCatalog("https://example.invalid", jsonLoader = { uri ->
            JSONObject(pages.getValue(uri.path))
        }, cookieFor = { null })
    }

    private fun awaitText(text: String) {
        compose.waitUntil(5_000) {
            compose.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithText(text).assertIsDisplayed()
    }

    @Test fun homeLocalizesFallbackLabelsAndKeepsServerContent() {
        val api = catalog("/api/home" to """
            {"rows":[
                {"kind":"continue","title":"home.continue","items":[
                    {"id":"1","title":"Русский заголовок","season":2,"episode":3,"duration":600,"position":301}
                ]},
                {"kind":"continue","name":"Подборка с сервера","items":[
                    {"id":"2","title":"Ещё один сериал","next":true}
                ]}
            ]}
        """.trimIndent())
        compose.setContent { NativeHome(api, "all", {}, {}) {} }
        awaitText("Continue watching")
        listOf("Home", "Русский заголовок", "S2E3 · 5 min left", "Подборка с сервера", "Next episode").forEach {
            compose.onNodeWithText(it).assertIsDisplayed()
        }
    }

    @Test fun watchedRatingUsesTheClientLanguage() {
        val api = catalog("/api/mine/v1/watched" to """
            {"profileId":"test","total":1,"items":[
                {"titleId":"1","ownRating":9,"metadata":{"title":"Фильм с сервера"}}
            ]}
        """.trimIndent())
        compose.setContent { NativeMine(api, "watched", {}) {} }
        awaitText("MY RATING 9")
        compose.onNodeWithText("Watched").assertIsDisplayed()
        compose.onNodeWithText("Фильм с сервера").assertIsDisplayed()
    }

    @Test fun titleFactsUseTheClientLanguageAndFormatting() {
        val api = catalog(
            "/api/catalog/titles/1" to """{
                "title":"Фильм с сервера","kind":"movie","year":2024,"runtime":92,"firstAirDate":"2024-06-25",
                "countries":["US"],"budget":1234567
            }""",
            "/api/catalog/titles/1/extras" to "{}",
        )
        compose.setContent { NativeTitle(api, "1", {}, {}, {}) {} }
        awaitText("Watch")
        listOf("Фильм с сервера", "2024  ·  Movie  ·  1 h 32 min", "Premiere", "06/25/2024",
            "United States", "$1,234,567").forEach {
            compose.onNodeWithText(it).assertIsDisplayed()
        }
    }
}
