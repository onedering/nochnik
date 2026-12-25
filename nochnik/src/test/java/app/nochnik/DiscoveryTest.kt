package app.nochnik

import org.junit.Assert.assertEquals
import org.junit.Test

class DiscoveryTest {
    @Test fun changingOnlyTmdbKeepsSavedTrackerSettings() {
        val updated = Account("old", "reader", "example").withCatalogKey(" new ")
        assertEquals("new", updated.key)
        assertEquals("reader", updated.user)
        assertEquals("example", updated.password)
        org.junit.Assert.assertNull(null.withCatalogKey("new").trackerOrNull())
    }

    @Test fun catalogOnlyDoesNotCreateATracker() {
        org.junit.Assert.assertNull(Account("key", "", "").trackerOrNull())
        org.junit.Assert.assertThrows(IllegalArgumentException::class.java) {
            Account("key", "user", "").trackerOrNull()
        }
    }

    @Test fun activeReleasesBeforeDeadOnesAndCorrectYearFirst() {
        val title = Title(42, false, "Фильм", "Movie", "2008", "", null, 0.0)
        val hits = listOf(
            Release(5L, "Movie 2020", "1 GB", 900),
            Release(7L, "Movie 2008", "2 GB", 0),
            Release(2L, "Movie 2008", "3 GB", 12),
            Release(4L, "Movie 2008", "4 GB", 22),
        )
        assertEquals(listOf(4L, 2L, 5L, 7L), rank(hits + hits, title).map { it.id })
    }
}
