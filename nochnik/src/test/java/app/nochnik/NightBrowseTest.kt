package app.nochnik

import androidx.activity.ComponentActivity
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import app.torsher.androidtv.R as TouchR
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "ru-w360dp-h640dp-port")
class NightBrowseTest {
    @get:Rule val ui = createAndroidComposeRule<ComponentActivity>()

    @Test fun opensLibraryDirectlyAndSwipesToAdjacentSection() {
        val title = Title(42, false, "Маяк", "", "2022", "", null, 8.0)
        var opened: Title? = null
        ui.setContent {
            val scope = rememberCoroutineScope()
            val state = remember { Discovery(AccountStore(ui.activity), scope, "ru-RU") }
            val library = remember { NightLibrary(ui.activity).apply { toggleSaved(title) } }
            NightBrowse(state, library, panelColor(true), { opened = it }, {}, {}, BrowseTab.Library)
        }
        ui.onNodeWithText(ui.activity.getString(TouchR.string.touch_library)).assertIsSelected()
        ui.onNodeWithText(title.name).performClick()
        ui.runOnIdle { assertEquals(title, opened) }
        ui.onNodeWithTag("home-pager").performTouchInput { swipeRight() }
        ui.onNodeWithText(ui.activity.getString(R.string.shows)).assertIsSelected()
    }

    @Test fun touchSuggestionsSeparateMoviesAndShowsAndExcludeWatchedTitles() {
        val seen = Title(42, false, "Маяк", "", "2022", "", null, 2.0, genres = listOf(18))
        val show = seen.copy(tv = true)
        val other = seen.copy(id = 12)
        val unrelated = seen.copy(id = 34, genres = listOf(35))
        val shelves = suggestions(listOf(seen), listOf(seen, show, unrelated, other, other))
        assertEquals(listOf(TouchR.string.pick_recent, TouchR.string.pick_for_you), shelves.map { it.first })
        assertEquals(listOf(show, other), shelves.flatMap { it.second })
        assertEquals(0, suggestions(emptyList(), listOf(show)).size)
    }

    @Test fun pickerCombinesFormatGenreDecadeAndMinimumRating() {
        val anime = Title(42, true, "Аниме", "", "2022", "", null, 8.0, genres = listOf(16, 878),
            originalLanguage = "ja")
        val film = anime.copy(tv = false)
        val westernAnimation = anime.copy(id = 43, originalLanguage = "en")
        val earlier = anime.copy(id = 44, year = "2019")
        val unrated = anime.copy(id = 45, rating = 0.0, year = "")
        val titles = listOf(anime, film, westernAnimation, earlier, unrated)
        assertEquals(listOf(anime, film), matchingPicks(titles, PickFormat.Anime, 878, 2020, 8))
        assertEquals(listOf(film), matchingPicks(titles, PickFormat.AnimatedFilms, 16, 0, 0))
        assertEquals(emptyList<Title>(), matchingPicks(titles, PickFormat.Anime, 80, 0, 0))
    }
}
