package app.torsher.androidtv

import androidx.annotation.StringRes
import java.io.ByteArrayOutputStream
import java.io.InputStream
import kotlin.io.encoding.Base64
import org.json.JSONArray
import org.json.JSONObject

internal class KinopoiskProblem(@StringRes val messageRes: Int) : Exception()

internal data class KinopoiskRating(val title: String, val year: Int, val movie: Boolean, val score: Int)

internal data class KinopoiskCsv(
    val ratings: List<KinopoiskRating>,
    val duplicates: Int,
    val skipped: Int,
) {
    // Torsher 1.11 supports typed ratings in Trakt JSON. Kinopoisk IDs are NOT TMDB IDs.
    fun request(): JSONObject {
        val records = JSONArray()
        for (rating in ratings) {
            val kind = if (rating.movie) "movie" else "show"
            val media = JSONObject().put("title", rating.title).put("year", rating.year)
            records.put(JSONObject().put("type", kind).put(kind, media).put("rating", rating.score))
        }
        val file = JSONObject().put("name", "ratings.json")
            .put("data", Base64.encode(records.toString().encodeToByteArray()))
        return JSONObject().put("files", JSONArray().put(file))
    }
}

private const val MAX_BYTES = 4 * 1024 * 1024
private const val MAX_ROWS = 20_000

// The exporter writes UTF-8 CSV with a BOM, one record per line, using Python's csv.DictWriter.
// https://github.com/TyranR/kinopoisk-ratings-export/blob/main/parse_kinopoisk.py
internal fun readKinopoiskCsv(input: InputStream): KinopoiskCsv {
    val bytes = ByteArrayOutputStream()
    val block = ByteArray(8192)
    while (true) {
        val size = input.read(block)
        if (size == -1) break
        if (size <= 0 || bytes.size() + size > MAX_BYTES) throw KinopoiskProblem(R.string.kinopoisk_file_too_large)
        bytes.write(block, 0, size)
    }
    val text = try {
        bytes.toByteArray().decodeToString(throwOnInvalidSequence = true)
    } catch (_: java.nio.charset.CharacterCodingException) {
        throw KinopoiskProblem(R.string.kinopoisk_wrong_file)
    }
    val lines = text.removePrefix("\uFEFF").lineSequence().filter { it.isNotBlank() }.iterator()
    if (!lines.hasNext()) throw KinopoiskProblem(R.string.kinopoisk_wrong_file)
    val fields = csvLine(lines.next())
    val required = listOf("Title", "Year", "Title Type", "Your Rating", "Kinopoisk ID")
    if (fields.distinct().size != fields.size || !fields.containsAll(required)) throw KinopoiskProblem(R.string.kinopoisk_wrong_file)
    val (titleIndex, yearIndex, kindIndex, scoreIndex, idIndex) = required.map(fields::indexOf)
    val unique = linkedMapOf<Long, KinopoiskRating?>()
    var total = 0
    var duplicates = 0
    for (line in lines) {
        if (++total > MAX_ROWS) throw KinopoiskProblem(R.string.kinopoisk_too_many_rows)
        val row = csvLine(line)
        if (row.size != fields.size) continue
        val title = row[titleIndex]
        val id = row[idIndex].toLongOrNull() ?: continue
        val year = row[yearIndex].toIntOrNull() ?: continue
        val score = row[scoreIndex].toIntOrNull() ?: continue
        val movie = when (row[kindIndex]) {
            "movie" -> true
            "series" -> false
            else -> continue
        }
        if (id <= 0 || year !in 1870..2100 || score !in 1..10 || title.length !in 1..500 ||
            title.any { it.isISOControl() }) continue
        val rating = KinopoiskRating(title, year, movie, score)
        when {
            id !in unique -> unique[id] = rating
            unique[id] == rating -> duplicates++
            // Never arbitrarily choose between two scores for the same title.
            else -> unique[id] = null
        }
    }
    // Distinct IDs can become indistinguishable after converting to title, kind and year.
    val ratings = unique.values.filterNotNull().groupBy { Triple(it.title.lowercase(), it.year, it.movie) }
        .values.mapNotNull { it.singleOrNull() }
    if (ratings.isEmpty()) throw KinopoiskProblem(R.string.kinopoisk_no_valid_rows)
    return KinopoiskCsv(ratings, duplicates, total - ratings.size - duplicates)
}

private fun csvLine(line: String): List<String> {
    if (line.length > 16_384) throw KinopoiskProblem(R.string.kinopoisk_wrong_file)
    val fields = mutableListOf<String>()
    var index = 0
    do {
        if (fields.size >= 64) throw KinopoiskProblem(R.string.kinopoisk_wrong_file)
        val value = StringBuilder()
        if (line.getOrNull(index) == '"') {
            index++
            while (true) {
                val ch = line.getOrNull(index++) ?: throw KinopoiskProblem(R.string.kinopoisk_wrong_file)
                if (ch == '"') {
                    if (line.getOrNull(index) != '"') break
                    index++
                }
                value.append(ch)
            }
        } else {
            while (index < line.length && line[index] != ',') {
                if (line[index] == '"') throw KinopoiskProblem(R.string.kinopoisk_wrong_file)
                value.append(line[index++])
            }
        }
        fields.add(value.toString().trim())
        if (index == line.length) break
        if (line[index++] != ',') throw KinopoiskProblem(R.string.kinopoisk_wrong_file)
    } while (true)
    return fields
}
