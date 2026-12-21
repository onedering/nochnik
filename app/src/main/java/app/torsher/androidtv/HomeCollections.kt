package app.torsher.androidtv

import kotlin.random.Random
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONObject

internal data class HomeTopic(val type: String, val genre: String, val label: String)

// Genre IDs shared by TMDB movies and TV, followed by movie-only genres.
private val sharedGenres = listOf(
    "35" to "Комедии", "80" to "Криминал", "9648" to "Детективы",
    "18" to "Драмы", "16" to "Анимация", "10751" to "Для всей семьи",
)
private val movieGenres = listOf(
    "878" to "Фантастика", "12" to "Приключения", "28" to "Боевики",
    "53" to "Триллеры", "27" to "Ужасы", "10749" to "Мелодрамы",
)

internal fun homeTopics(mode: String, seed: Long, round: Int = 0): List<HomeTopic> {
    if (mode == "library") return emptyList()
    val choices = if (mode == "movies") sharedGenres + movieGenres else sharedGenres
    val cycle = round / (choices.size / 3)
    val random = Random((seed + cycle) xor mode.hashCode().toLong())
    val shuffled = choices.shuffled(random)
    val start = (round * 3) % choices.size
    return (shuffled.drop(start) + shuffled.take(start)).mapIndexed { index, (id, name) ->
        val type = if (mode != "all") mode else if ((seed + round + index) % 2 == 0L) "movies" else "series"
        val label = when {
            mode != "all" -> name
            type == "movies" -> "Фильмы · $name"
            else -> "Сериалы · $name"
        }
        HomeTopic(type, id, label)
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
