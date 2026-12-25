package app.nochnik

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.json.JSONException
import org.json.JSONObject

internal data class Title(
    val id: Int,
    val tv: Boolean,
    val name: String,
    val original: String,
    val year: String,
    val description: String,
    val poster: String?,
    val rating: Double,
    val backdrop: String? = null,
    val genres: List<Int> = emptyList(),
    val originalLanguage: String = "",
)

internal class TmdbUnauthorized : IOException()

internal class TmdbCatalog(
    private val key: String,
    private val language: String,
    private val openConnection: (URL) -> HttpURLConnection = { it.openConnection() as HttpURLConnection },
) {
    private val posters = object : LruCache<String, Bitmap>(4 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.allocationByteCount
    }

    suspend fun trailer(title: Title): String = app.torsher.androidtv.trailerUrl(
        app.torsher.androidtv.TrailerTitle(if (title.tv) "tv" else "movie", title.id.toLong()),
        key, preferEnglish = language.startsWith("en", ignoreCase = true),
    )

    suspend fun search(query: String): List<Title> = withContext(Dispatchers.IO) {
        val credential = key.trim()
        if (!BEARER_TOKEN.matches(credential)) throw TmdbUnauthorized()
        val apiKey = V3_KEY.matches(credential)
        val term = query.trim()
        val endpoint = if (term.isEmpty()) "trending/all/week" else "search/multi"
        val parameters = buildList {
            add("language=${encode(language.ifBlank { "en-US" })}")
            if (term.isNotEmpty()) {
                add("query=${encode(term)}")
                add("include_adult=false")
            }
            if (apiKey) add("api_key=${encode(credential)}")
        }.joinToString("&")
        val response = request(
            url = URL("https://api.themoviedb.org/3/$endpoint?$parameters"),
            accept = "application/json",
            bearer = credential.takeUnless { apiKey },
        )
        try {
            val results = JSONObject(response.toString(Charsets.UTF_8)).getJSONArray("results")
            (0 until results.length())
                .mapNotNull { results.optJSONObject(it)?.toTitle() }
                .distinctBy { it.tv to it.id }
        } catch (_: JSONException) {
            throw IOException("Invalid TMDB catalog response")
        }
    }

    suspend fun poster(path: String, wide: Boolean = false): Bitmap? {
        if (!POSTER_PATH.matches(path)) return null
        currentCoroutineContext().ensureActive()
        val image = (if (wide) "w500" else "w185") + path
        posters.get(image)?.let { return it }
        return withContext(Dispatchers.IO) {
            val bytes = try {
                request(URL("https://image.tmdb.org/t/p/$image"), "image/*")
            } catch (_: IOException) {
                ensureActive()
                return@withContext null
            }
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
            if (bounds.outWidth !in 1..512 || bounds.outHeight !in 1..1024) return@withContext null
            val bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: return@withContext null
            ensureActive()
            posters.put(image, bitmap)
            bitmap
        }
    }

    private suspend fun request(url: URL, accept: String, bearer: String? = null): ByteArray {
        val context = currentCoroutineContext()
        context.ensureActive()
        try {
            val connection = openConnection(url)
            try {
                connection.connectTimeout = 5_000
                connection.readTimeout = 5_000
                connection.instanceFollowRedirects = false
                connection.useCaches = false
                connection.setRequestProperty("Accept", accept)
                if (bearer != null) connection.setRequestProperty("Authorization", "Bearer $bearer")
                val started = System.nanoTime()
                val status = connection.responseCode
                if (status == HttpURLConnection.HTTP_UNAUTHORIZED) throw TmdbUnauthorized()
                if (status != HttpURLConnection.HTTP_OK) throw IOException()
                if (connection.contentLength > MAX_RESPONSE_BYTES) throw IOException()
                return connection.inputStream.use { input ->
                    val output = ByteArrayOutputStream()
                    val buffer = ByteArray(8 * 1024)
                    while (true) {
                        context.ensureActive()
                        if (System.nanoTime() - started > TimeUnit.SECONDS.toNanos(15)) throw IOException()
                        val read = input.read(buffer)
                        if (read == -1) break
                        if (read > MAX_RESPONSE_BYTES - output.size()) throw IOException()
                        output.write(buffer, 0, read)
                    }
                    output.toByteArray()
                }
            } finally {
                connection.disconnect()
            }
        } catch (unauthorized: TmdbUnauthorized) {
            context.ensureActive()
            throw unauthorized
        } catch (_: IOException) {
            context.ensureActive()
            throw IOException("TMDB request failed")
        }
    }

    private fun JSONObject.toTitle(): Title? {
        val tv = when (text("media_type")) {
            "movie" -> false
            "tv" -> true
            else -> return null
        }
        val id = optInt("id")
        if (id <= 0 || optBoolean("adult")) return null
        val original = text(if (tv) "original_name" else "original_title")
        val name = text(if (tv) "name" else "title").ifBlank { original }
        if (name.isBlank()) return null
        val date = text(if (tv) "first_air_date" else "release_date")
        val year = date.take(4).takeIf { it.length == 4 && it.all { digit -> digit in '0'..'9' } }.orEmpty()
        val genreIds = optJSONArray("genre_ids")
        return Title(
            id = id,
            tv = tv,
            name = name,
            original = original,
            year = year,
            description = text("overview"),
            poster = text("poster_path").takeIf { POSTER_PATH.matches(it) },
            rating = optDouble("vote_average", 0.0).takeIf { it in 0.0..10.0 } ?: 0.0,
            backdrop = text("backdrop_path").takeIf { POSTER_PATH.matches(it) },
            genres = genreIds?.let { ids ->
                (0 until ids.length()).mapNotNull { ids.optInt(it).takeIf { id -> id > 0 } }.distinct()
            }.orEmpty(),
            originalLanguage = text("original_language"),
        )
    }

    private fun JSONObject.text(key: String): String = (opt(key) as? String)?.trim().orEmpty()

    private fun encode(value: String): String = URLEncoder.encode(value, "UTF-8")

    private companion object {
        const val MAX_RESPONSE_BYTES = 1024 * 1024
        val V3_KEY = Regex("[0-9a-fA-F]{32}")
        val BEARER_TOKEN = Regex("[A-Za-z0-9._~+/-]+=*")
        val POSTER_PATH = Regex("/[A-Za-z0-9_-]+\\.(jpg|jpeg|png|webp)")
    }
}
