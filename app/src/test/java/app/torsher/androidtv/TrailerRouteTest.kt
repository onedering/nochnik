package app.torsher.androidtv

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TrailerRouteTest {
    @Test fun onlyAnActualTitleCanOpenATrailer() {
        assertEquals(TrailerTitle("tv", 12), trailerRoute("/title/tmdb%3atv%3A12?source=home"))
        assertEquals(TrailerTitle("movie", 42), trailerRoute("/title/tmdb:movie:42"))
        for (path in listOf(null, "/profiles", "/title/tmdb:movie:42/sources", "/title/https://example.invalid",
            "/search?next=/title/tmdb:tv:12", "/title/tmdb:tv:7%2Fplay", "/title/tmdb%253Atv%253A12")) {
            assertNull(trailerRoute(path))
        }
    }
}
