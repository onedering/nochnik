package app.nochnik

import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class NightLibraryTest {
    private val movie = Title(42, false, "Фильм", "Movie", "2008", "", null, 8.0,
        genres = listOf(16), originalLanguage = "ja")
    private val show = movie.copy(tv = true, name = "Сериал")
    private fun load() = NightLibrary(ApplicationProvider.getApplicationContext())

    @Test fun listsSurviveReopenAndSeparateSeriesFromMovies() {
        val library = load()
        library.toggleSaved(movie)
        library.toggleWatched(show)
        val restored = load()
        assertEquals(listOf(movie), restored.saved)
        assertEquals(listOf(show), restored.watched)
        restored.toggleSaved(movie)
        restored.toggleWatched(show)
        assertFalse(load().hasData)
    }

    @Test fun resumeOnlyForSameFileAndDoNotMarkEntireSeries() {
        val library = load()
        library.progress(movie, "123:0:24000", 30_000, 120_000, 15_000)
        assertEquals(listOf(movie), library.continuing)
        assertEquals(.25f, load().continueProgress(movie)!!, .001f)
        assertEquals(2, load().continueMinutes(movie)!!)
        assertNull(library.continueProgress(show))
        assertEquals(0L, library.resume(movie, "123:1:24000"))
        assertEquals(30_000L, load().resume(movie, "123:0:24000"))
        library.progress(movie, "123:0:24000", 119_000, 120_000, 20_000)
        library.progress(show, "123:1:24000", 119_000, 120_000, 25_000)
        assertEquals(1L, library.minutes)
        assertTrue(library.continuing.isEmpty())
        assertEquals(listOf(movie), load().watched)
        library.clear()
        assertFalse(load().hasData)
    }

    @Test fun pauseAndScrubbingCannotAddTime() {
        var clock = 0L
        val timer = WatchTimer { clock }
        timer.playing(true)
        clock = 3000
        timer.playing(false)
        clock = 100000
        assertEquals(3000L, timer.consume())
        assertEquals(0L, timer.consume())
        timer.playing(true)
        clock += 4500
        assertEquals(4500L, timer.consume())
    }
}
