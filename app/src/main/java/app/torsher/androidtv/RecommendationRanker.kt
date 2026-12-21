package app.torsher.androidtv

internal const val RECENT_WATCHED_COUNT = 8

/** Rating is the viewer's own 1–10 score. Sources identify watched titles that list this card as similar. */
internal data class RecommendationTitle(
    val id: String,
    val kind: String,
    val genres: Set<String> = emptySet(),
    val rating: Double? = null,
    val sources: Set<String> = emptySet()
) {
    val key get() = kind to id
}

internal data class RecommendationShelves(
    val recent: List<RecommendationTitle>,
    val all: List<RecommendationTitle>
)

/** Watched titles are newest first. Blocked IDs include abandoned titles. */
internal fun rankRecommendations(
    watched: List<RecommendationTitle>,
    candidates: List<RecommendationTitle>,
    blocked: Set<String> = emptySet(),
    limit: Int = 12
): RecommendationShelves {
    val history = watched.uniqueTitles(blocked)
    val seen = history.mapTo(hashSetOf()) { it.key }
    val pool = candidates.uniqueTitles(blocked).filterNotTo(mutableListOf()) { it.key in seen }
    val recentInterests = Interests(history.take(RECENT_WATCHED_COUNT))
    val allInterests = Interests(history)
    val recent = mutableListOf<RecommendationTitle>()
    val all = mutableListOf<RecommendationTitle>()
    // Alternate picks so even a short pool can supply both shelves without repeating a card.
    for (i in 0 until limit) {
        val first = recentInterests.pick(pool)
        val second = allInterests.pick(pool)
        if (first == null && second == null) break
        if (first != null) recent.add(first)
        if (second != null) all.add(second)
    }
    return RecommendationShelves(recent, all)
}

private fun List<RecommendationTitle>.uniqueTitles(blocked: Set<String>) =
    filter { it.id.isNotBlank() && it.id !in blocked }.groupBy { it.key }.values.map { copies ->
        copies.first().copy(
            genres = copies.flatMap { it.genres }.map { it.trim().lowercase() }.toSet() - "",
            rating = copies.firstNotNullOfOrNull { it.rating?.takeIf { value -> value in 1.0..10.0 } },
            sources = copies.flatMapTo(mutableSetOf()) { it.sources }
        )
    }

private class Interests(history: List<RecommendationTitle>) {
    private val sources = mutableMapOf<String, Double>()
    private val genres = mutableMapOf<String, Double>()

    init {
        for (title in history) {
            // Share one title's weight across its genres, regardless of how many tags it has.
            val weight = when (title.rating ?: 0.0) {
                in 1.0..5.0 -> -1.0
                in 8.0..10.0 -> 2.0
                else -> 1.0
            }
            sources[title.id] = weight
            for (genre in title.genres) {
                genres[genre] = (genres[genre] ?: 0.0) + weight / title.genres.size
            }
        }
    }

    fun pick(pool: MutableList<RecommendationTitle>): RecommendationTitle? {
        var best: RecommendationTitle? = null
        var bestScore = 0.0
        for (title in pool) {
            val score = title.sources.sumOf { sources[it] ?: 0.0 } +
                title.genres.sumOf { genres[it] ?: 0.0 }
            if (score > bestScore) {
                best = title
                bestScore = score
            }
        }
        best ?: return null
        pool.remove(best)
        sources.discount(best.sources)
        genres.discount(best.genres)
        return best
    }

    // Reduce repeated positive signals, preserving evidence from disliked titles.
    private fun MutableMap<String, Double>.discount(keys: Set<String>) {
        for (key in keys) {
            val weight = get(key) ?: continue
            if (weight > 0) this[key] = weight / 2
        }
    }
}
