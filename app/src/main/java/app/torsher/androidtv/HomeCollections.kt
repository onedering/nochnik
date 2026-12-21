package app.torsher.androidtv

import android.content.res.Resources
import androidx.annotation.StringRes
import kotlin.random.Random
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONObject

internal data class HomeTopic(
    val type: String,
    val genre: String,
    @StringRes val labelRes: Int,
    val showType: Boolean,
) {
    fun label(resources: Resources): String {
        val name = resources.getString(labelRes)
        if (!showType) return name
        val category = resources.getString(if (type == "movies") R.string.nav_movies else R.string.nav_series)
        return resources.getString(R.string.catalog_typed_genre, category, name)
    }
}

// Genre IDs shared by TMDB movies and TV, followed by movie-only genres.
private val sharedGenres = listOf(
    "35" to R.string.catalog_genre_comedy, "80" to R.string.catalog_genre_crime,
    "9648" to R.string.catalog_genre_mystery, "18" to R.string.catalog_genre_drama,
    "16" to R.string.catalog_genre_animation, "10751" to R.string.catalog_genre_family,
)
private val movieGenres = listOf(
    "878" to R.string.catalog_genre_science_fiction, "12" to R.string.catalog_genre_adventure,
    "28" to R.string.catalog_genre_action, "53" to R.string.catalog_genre_thriller,
    "27" to R.string.catalog_genre_horror, "10749" to R.string.catalog_genre_romance,
)

internal fun homeTopics(mode: String, seed: Long, round: Int = 0): List<HomeTopic> {
    if (mode == "library") return emptyList()
    val choices = if (mode == "movies") sharedGenres + movieGenres else sharedGenres
    val cycle = round / (choices.size / 3)
    val random = Random((seed + cycle) xor mode.hashCode().toLong())
    val shuffled = choices.shuffled(random)
    val start = (round * 3) % choices.size
    return (shuffled.drop(start) + shuffled.take(start)).mapIndexed { index, (id, labelRes) ->
        val type = if (mode != "all") mode else if ((seed + round + index) % 2 == 0L) "movies" else "series"
        HomeTopic(type, id, labelRes, showType = mode == "all")
    }
}

/** One instance per profile-checked Home response. Off-screen rows never start a request. */
internal class HomeCollections {
    private val lock = Mutex()
    private val rows = mutableMapOf<HomeTopic, List<JSONObject>>()

    suspend fun load(
        topic: HomeTopic, existing: Set<String>, fetch: suspend () -> List<JSONObject>,
    ): List<JSONObject> = lock.withLock {
        rows[topic]?.let { return it }
        val used = existing.toMutableSet()
        rows.values.forEach { row -> row.forEach { used += it.getString("id") } }
        fetch().filter {
            val id = it.opt("id") as? String ?: return@filter false
            id.isNotBlank() && used.add(id)
        }.take(12).also { rows[topic] = it }
    }
}
