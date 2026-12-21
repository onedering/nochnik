package app.torsher.androidtv

import java.io.IOException
import kotlin.math.roundToLong
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONException
import org.json.JSONObject

internal data class ProfileStats(
    val watched: Long? = null,
    val watchlist: Long? = null,
    val minutes: Long = 0,
    val partial: Boolean = false,
) {
    companion object {
        fun counts(data: JSONObject?): ProfileStats {
            // Same non-negative, safe integers as the WebView fallback. Reject numeric strings.
            fun count(field: String): Long? {
                val value = (data?.opt(field) as? Number)?.toDouble() ?: return null
                return if (value in 0.0..9_007_199_254_740_991.0 && value % 1.0 == 0.0) value.toLong() else null
            }
            return ProfileStats(count("watched"), count("watchlist"))
        }
    }
}

private const val DIARY_PAGES = 30

/** Publish the two shortcuts before paging through the optional diary. */
internal suspend fun NativeCatalog.profileStats(
    reads: MineReads = MineReads(),
    timeoutMillis: Long = 6_500,
    publish: (ProfileStats) -> Unit,
) {
    withTimeoutOrNull(timeoutMillis) {
        val active = reads.read { viewer() }
        if (active.guest) return@withTimeoutOrNull
        val query = mapOf("expectedProfileId" to active.id, "language" to active.language)
        suspend fun personal(path: String, extra: Map<String, String> = emptyMap()): JSONObject {
            val page = reads.read {
                checkEpoch(active.epoch)
                try {
                    get("/api/mine/v1/$path", query + extra)
                } finally {
                    checkEpoch(active.epoch)
                }
            }
            if (page.opt("profileId") != active.id) throw NativeCatalog.Failure(409)
            return page
        }

        val counts = ProfileStats.counts(personal("section-counts").optJSONObject("counts"))
        ensureActive()
        publish(counts)
        val seen = mutableSetOf<String>()
        var minutes = 0.0
        var partial = false
        var cursor = ""
        for (index in 1..DIARY_PAGES) {
            val params = mutableMapOf("limit" to "40")
            if (cursor.isNotEmpty()) {
                params["cursor"] = cursor
                params["direction"] = "older"
            }
            val page = try {
                personal("diary", params)
            } catch (e: IOException) {
                if (e is NativeCatalog.Failure && e.sessionChanged) throw e
                // A failed page leaves counts intact, but cannot supply a reliable runtime.
                return@withTimeoutOrNull
            } catch (_: JSONException) {
                return@withTimeoutOrNull
            }
            val entries = page.getJSONArray("entries")
            for (i in 0 until entries.length()) {
                val entry = entries.getJSONObject(i)
                val id = entry.opt("id") as? String
                if (!id.isNullOrEmpty() && !seen.add(id)) continue
                val duration = (entry.optJSONObject("metadata")?.opt("runtimeMinutes") as? Number)?.toDouble()
                if (duration != null && duration.isFinite() && duration > 0) minutes += duration
                else partial = true
            }
            val older = page.opt("olderCursor") as? String
            if (older.isNullOrEmpty()) break
            if (older == cursor || index == DIARY_PAGES) {
                partial = true
                break
            }
            cursor = older
        }
        ensureActive()
        checkEpoch(active.epoch)
        if (minutes > 0) publish(counts.copy(minutes = minutes.roundToLong(), partial = partial))
    }
}
