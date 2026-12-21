package app.torsher.androidtv

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RecommendationRankerTest {
    private fun movie(n: Int, genre: String = "", rating: Double? = null) =
        RecommendationTitle("tmdb:movie:$n", "movie", setOf(genre), rating)

    @Test fun recentUsesEightDistinctTitlesAndAllIncludesOlderHistory() {
        val history = List(10) { movie(1) } + (2..7).map { movie(it) } +
            movie(8, " Драма ") + (9..20).map { movie(it, "комедия") }
        val pool = listOf(movie(30, "комедия"), movie(31, "драма"), movie(32, "комедия"),
            movie(20, "комедия"))
        val shelves = rankRecommendations(history, pool)
        assertEquals(listOf(pool[1]), shelves.recent)
        assertEquals(listOf(pool[0], pool[2]), shelves.all)
    }

    @Test fun filtersWatchedAndBlockedAndMergesDuplicateEvidenceByKindAndId() {
        val watched = movie(1, "драма").copy(id = "catalog:1")
        val abandoned = movie(2, "хоррор")
        val series = watched.copy(kind = "series")
        val pool = listOf(watched, series, abandoned, movie(3, "драма"), movie(4),
            movie(4, "драма"), movie(5, "хоррор"))
        val shelves = rankRecommendations(listOf(watched, abandoned), pool,
            blocked = setOf(abandoned.id, movie(3).id))
        assertEquals(listOf(series), shelves.recent)
        assertEquals(listOf(movie(4, "драма")), shelves.all)
    }

    @Test fun explicitRatingsIncreaseOrReduceGenreSupport() {
        val history = (1..8).map { movie(it) } + listOf(
            movie(9, "драма", 5.0), movie(10, "комедия"), movie(11, "триллер", 8.0))
        val pool = listOf(movie(12, "драма"), movie(13, "комедия"), movie(14, "триллер"))
        val shelves = rankRecommendations(history, pool)
        assertTrue(shelves.recent.isEmpty())
        assertEquals(listOf(pool[2], pool[1]), shelves.all)
    }

    @Test fun repeatedGenresLosePriorityAndTiesKeepInputOrder() {
        val history = listOf(movie(1, "драма"), movie(2, "комедия"))
        val pool = listOf(movie(8, "драма"), movie(7, "драма"), movie(6, "драма"),
            movie(5, "комедия"), movie(4, "комедия"), movie(3, "комедия"))
        val shelves = rankRecommendations(history, pool, limit = 2)
        assertEquals(listOf(pool[0], pool[3]), shelves.recent)
        assertEquals(listOf(pool[1], pool[4]), shelves.all)
        assertEquals(shelves, rankRecommendations(history, pool, limit = 2))
    }

    @Test fun sparseHistoryRequiresEvidenceAndCanUseSimilarListsWithoutGenres() {
        val seed = movie(1)
        val related = movie(2).copy(genres = emptySet(), sources = setOf(seed.id))
        val pool = listOf(movie(3), related)
        val shelves = rankRecommendations(listOf(seed), pool)
        assertEquals(listOf(related), shelves.recent)
        assertTrue(shelves.all.isEmpty())
        assertEquals(RecommendationShelves(emptyList(), emptyList()), rankRecommendations(emptyList(), pool))
    }
}
