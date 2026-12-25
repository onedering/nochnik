package app.nochnik

import android.content.Context
import androidx.compose.runtime.mutableStateMapOf
import androidx.core.content.edit
import org.json.JSONArray
import org.json.JSONObject

/** Device-only lists. No torrent, magnet, filename, account or API key enters these records. */
internal class NightLibrary(context: Context) {
    private val store = context.getSharedPreferences("night_library", Context.MODE_PRIVATE)
    private val entries = mutableStateMapOf<String, Entry>()

    private data class Entry(
        val title: Title, val saved: Boolean = false, val watched: Boolean = false,
        val source: String = "", val position: Long = 0, val updated: Long = 0, val played: Long = 0,
        val duration: Long = 0,
    )

    init {
        store.all.forEach { (key, value) ->
            val item = runCatching { decode(JSONObject(value as String)) }.getOrNull()
            if (item != null && item.title.localId == key) entries[key] = item
        }
    }

    private fun list(filter: (Entry) -> Boolean) = entries.values.filter(filter)
        .sortedByDescending { it.updated }.map { it.title }
    val saved get() = list { it.saved }
    val watched get() = list { it.watched }
    val continuing get() = list { it.position > 0 }
    val minutes get() = entries.values.sumOf { it.played } / 60_000
    val hasData get() = entries.isNotEmpty()

    fun isSaved(title: Title) = entries[title.localId]?.saved == true
    fun isWatched(title: Title) = entries[title.localId]?.watched == true

    fun toggleSaved(title: Title) = update(title) { copy(saved = !saved) }
    fun toggleWatched(title: Title) = update(title) { copy(watched = !watched, position = 0) }

    private fun incomplete(title: Title) = entries[title.localId]?.takeIf { it.position in 1 until it.duration }

    fun continueProgress(title: Title) = incomplete(title)?.let { it.position.toFloat() / it.duration }
    fun continueMinutes(title: Title) = incomplete(title)?.let { ((it.duration - it.position + 59999) / 60000).toInt() }

    fun resume(title: Title, source: String) =
        entries[title.localId]?.takeIf { it.source == source }?.position ?: 0L

    fun progress(title: Title, source: String, position: Long, duration: Long, elapsed: Long) {
        if (duration <= 0 || position !in 0..duration || source.isBlank()) return
        val complete = position >= duration * .95
        update(title) {
            // Completing one episode does not mark the entire show as watched.
            copy(source = source, duration = duration, position = if (complete) 0 else position,
                watched = watched || (complete && !title.tv),
                played = played + elapsed.coerceAtLeast(0))
        }
    }

    fun clear() {
        entries.clear()
        store.edit { clear() }
    }

    private fun update(title: Title, change: Entry.() -> Entry) {
        val key = title.localId
        val entry = (entries[key] ?: Entry(title)).change().copy(title = title, updated = System.currentTimeMillis())
        if (!entry.watched && !entry.saved && entry.position == 0L && entry.played == 0L) {
            entries.remove(key)
            store.edit { remove(key) }
        } else {
            entries[key] = entry
            store.edit { putString(key, encode(entry).toString()) }
        }
    }

    private val Title.localId get() = (if (tv) "tv:" else "movie:") + id

    private fun encode(item: Entry) = with(item.title) {
        JSONObject().put("id", id).put("tv", tv).put("name", name).put("original", original)
            .put("year", year).put("description", description).put("rating", rating)
            .put("poster", poster).put("backdrop", backdrop).put("genres", JSONArray(genres))
            .put("language", originalLanguage).put("saved", item.saved).put("watched", item.watched)
            .put("source", item.source).put("position", item.position)
            .put("updated", item.updated).put("played", item.played).put("duration", item.duration)
    }

    private fun decode(json: JSONObject): Entry = with(json) {
        val genres = optJSONArray("genres") ?: JSONArray()
        Entry(Title(getInt("id"), getBoolean("tv"), getString("name"), optString("original"),
            optString("year"), optString("description"), optString("poster").ifBlank { null },
            optDouble("rating", 0.0), backdrop = optString("backdrop").ifBlank { null },
            genres = List(genres.length()) { genres.getInt(it) }, originalLanguage = optString("language")),
            optBoolean("saved"), optBoolean("watched"), optString("source"), optLong("position"),
            optLong("updated"), optLong("played"), optLong("duration"))
    }
}

/** Count elapsed playback only. Seeking across a film must not add hours to the profile. */
internal class WatchTimer(private val clock: () -> Long = android.os.SystemClock::elapsedRealtime) {
    private var started: Long? = null
    private var pending = 0L

    fun playing(active: Boolean) {
        if (active == (started != null)) return
        val now = clock()
        started?.let { pending += now - it }
        started = if (active) now else null
    }

    fun consume(): Long {
        val now = clock()
        started?.let {
            pending += now - it
            started = now
        }
        return pending.also { pending = 0L }
    }
}
