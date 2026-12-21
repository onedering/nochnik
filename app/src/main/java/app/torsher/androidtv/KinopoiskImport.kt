package app.torsher.androidtv

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.json.JSONObject

private val importId = Regex("[A-Za-z0-9_-]{1,100}")

private fun JSONObject.count(key: String): Int = (opt(key) as? Int)?.takeIf { it in 0..20_000 }
    ?: error("Invalid count")

private fun JSONObject.identifier(): String = (opt("id") as? String)?.takeIf(importId::matches)
    ?: error("Invalid import ID")

internal data class KinopoiskPreview(
    val fresh: Int, val same: Int, val conflicts: Int, val unsure: Int, val missing: Int,
) {
    val total get() = fresh + same + conflicts + unsure + missing
}

internal data class KinopoiskResult(val imported: Int, val unchanged: Int, val unmatched: Int)

// A review is bound to the exact server, session, profile and job that received the converted rows.
internal class KinopoiskImport private constructor(
    private val api: NativeCatalog,
    val viewer: NativeCatalog.Viewer,
) {
    private val path = "/api/profiles/" + viewer.id + "/imports"
    private var job: String? = null
    val hasJob get() = job != null

    companion object {
        suspend fun open(api: NativeCatalog): KinopoiskImport {
            val viewer = api.viewer()
            if (viewer.guest || !importId.matches(viewer.id)) throw NativeCatalog.Failure(403)
            return KinopoiskImport(api, viewer).also { it.requireFreeSlot() }
        }
    }

    private suspend fun recheck() {
        api.checkEpoch(viewer.epoch)
        if (api.viewer() != viewer) throw NativeCatalog.Failure(409)
    }

    private suspend fun requireFreeSlot() {
        // Device-only sessions can read profiles. This route additionally requires owner access.
        // Torsher replaces any in-flight job on POST, so leave a pre-existing preview alone.
        val overview = api.get(path)
        check(overview.has("job") && overview.has("last") && overview.opt("unmatched") is Int)
        if (!overview.isNull("job")) throw KinopoiskProblem(
            "В профиле уже открыт импорт. Заверши его или отмени в панели Torsher."
        )
        recheck()
    }

    suspend fun match(csv: KinopoiskCsv, progress: (Int, Int) -> Unit): KinopoiskPreview {
        check(job == null && csv.ratings.isNotEmpty())
        val request = withContext(Dispatchers.Default) { csv.request() }
        requireFreeSlot()
        var response = api.post(path, request)
        val id = response.identifier()
        job = id
        while (true) {
            api.checkEpoch(viewer.epoch)
            check(response.identifier() == id)
            when (response.optString("state")) {
                "matching" -> {
                    val counts = response.getJSONObject("progress")
                    val done = counts.count("done")
                    val total = counts.count("total")
                    check(done <= total && total <= csv.ratings.size)
                    progress(done, total)
                    delay(1_500)
                    response = api.get("$path/$id")
                }
                "ready" -> {
                    val preview = previewOf(response, csv.ratings.size)
                    recheck()
                    return preview
                }
                else -> throw KinopoiskProblem("Torsher не смог сверить оценки с каталогом.")
            }
        }
    }

    private fun previewOf(response: JSONObject, size: Int): KinopoiskPreview {
        check(response.identifier() == job && response.opt("state") == "ready")
        val preview = response.getJSONObject("preview")
        val sources = preview.getJSONArray("sources")
        check(sources.length() == 1 && sources.opt(0) == "trakt")
        check(listOf("progress", "favorites", "dropped", "personal", "history").none(preview::has))
        for (key in listOf("watchlist", "watched")) {
            val counts = preview.getJSONObject(key)
            check(counts.count("new") == 0 && counts.count("same") == 0)
        }
        val ratings = preview.getJSONObject("ratings")
        val result = KinopoiskPreview(
            ratings.count("new"), ratings.count("same"), ratings.count("conflicts"),
            preview.count("unsure"), preview.count("notFound"),
        )
        if (result.total != size || preview.count("skipped") != 0) throw KinopoiskProblem(
            "Часть строк пропущена или несколько оценок относятся к одному фильму. Проверь файл."
        )
        return result
    }

    suspend fun cancel() {
        val id = checkNotNull(job)
        recheck()
        api.delete("$path/$id")
        job = null
    }

    suspend fun apply(confirmed: KinopoiskPreview): KinopoiskResult {
        val id = checkNotNull(job)
        check(confirmed.fresh > 0)
        val latest = previewOf(api.get("$path/$id"), confirmed.total)
        if (latest != confirmed) throw KinopoiskProblem("Оценки профиля изменились. Повтори сверку.")
        recheck()
        val result = api.post("$path/$id/apply", JSONObject().put("conflicts", "keep"))
        job = null
        api.invalidateRows()
        result.identifier()
        val summary = KinopoiskResult(result.count("imported"), result.count("unchanged"), result.count("unmatched"))
        check(summary.imported + summary.unchanged + summary.unmatched == confirmed.total)
        return summary
    }
}
