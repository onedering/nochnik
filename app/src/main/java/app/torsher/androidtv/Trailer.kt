package app.torsher.androidtv

import java.io.IOException
import java.net.CookieHandler
import java.net.HttpURLConnection
import java.net.URI
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONException
import org.json.JSONObject

internal data class TrailerTitle(val kind: String, val id: Long) {
    init {
        require((kind == "movie" || kind == "tv") && id in 1L..Int.MAX_VALUE.toLong())
    }

    val videosUrl get() = "https://www.themoviedb.org/$kind/$id/videos"

    companion object {
        private val catalogIdPattern = Regex("tmdb:(movie|tv):([1-9][0-9]{0,9})")

        fun parse(catalogId: String): TrailerTitle? {
            val (kind, digits) = catalogIdPattern.matchEntire(catalogId)?.destructured ?: return null
            return TrailerTitle(kind, digits.toIntOrNull()?.toLong() ?: return null)
        }
    }
}

private val apiKey = Regex("[0-9a-fA-F]{32}")
private val readToken = Regex("""[A-Za-z0-9_-]+\.[A-Za-z0-9_-]+\.[A-Za-z0-9_-]+""")
private val youtubeId = Regex("[A-Za-z0-9_-]{11}")
private const val MAX_VIDEO_BYTES = 256 * 1024

internal fun isTrailerKey(value: String): Boolean =
    value.length <= 4096 && (apiKey.matches(value) || readToken.matches(value))

internal suspend fun trailerUrl(title: TrailerTitle, credential: String?, preferEnglish: Boolean = false): String =
    resolveTrailer(title, credential, preferEnglish) { it.toURL().openConnection() as HttpURLConnection }

internal suspend fun resolveTrailer(
    title: TrailerTitle,
    credential: String?,
    preferEnglish: Boolean = false,
    open: (URI) -> HttpURLConnection
): String {
    currentCoroutineContext().ensureActive()
    val key = credential?.takeIf(::isTrailerKey) ?: return title.videosUrl
    val query = if (apiKey.matches(key)) "&api_key=$key" else ""
    val endpoint = "https://api.themoviedb.org/3/${title.kind}/${title.id}/videos"
    val locales = if (preferEnglish) listOf("en-US", "ru-RU") else listOf("ru-RU", "en-US")
    return withContext(Dispatchers.IO) {
        try {
            withTimeoutOrNull(5_000) {
                for (locale in locales) {
                    currentCoroutineContext().ensureActive()
                    // URLConnection would automatically consult a process-wide cookie jar.
                    if (CookieHandler.getDefault() != null) return@withTimeoutOrNull null
                    val connection = open(URI("$endpoint?language=$locale$query"))
                    val videos = try {
                        connection.instanceFollowRedirects = false
                        connection.useCaches = false
                        connection.connectTimeout = 2_500
                        connection.readTimeout = 2_500
                        connection.setRequestProperty("Accept", "application/json")
                        if (query.isEmpty()) connection.setRequestProperty("Authorization", "Bearer $key")
                        connection.readVideos()
                    } finally {
                        connection.disconnect()
                    }
                    if (videos.optLong("id") != title.id) return@withTimeoutOrNull null
                    videos.officialTrailer(locale.take(2))?.let { id ->
                        return@withTimeoutOrNull "https://www.youtube.com/watch?v=$id"
                    }
                }
                null
            }
        } catch (_: IOException) {
            null
        } catch (_: JSONException) {
            null
        } catch (_: SecurityException) {
            null
        } ?: title.videosUrl
    }
}

private fun JSONObject.officialTrailer(language: String): String? {
    val results = getJSONArray("results")
    for (i in 0 until results.length()) {
        val video = results.optJSONObject(i) ?: continue
        if (video.opt("site") != "YouTube" || video.opt("type") != "Trailer" ||
            video.opt("official") != true || video.opt("iso_639_1") != language) continue
        val id = video.opt("key") as? String ?: continue
        if (youtubeId.matches(id)) return id
    }
    return null
}

private suspend fun HttpURLConnection.readVideos(): JSONObject {
    if (responseCode != HttpURLConnection.HTTP_OK || contentLengthLong > MAX_VIDEO_BYTES) throw IOException()
    return inputStream.use { input ->
        // Check the decoded body as well, including chunked and compressed responses.
        val bytes = ByteArray(MAX_VIDEO_BYTES + 1)
        var size = 0
        while (size < bytes.size) {
            currentCoroutineContext().ensureActive()
            val count = input.read(bytes, size, bytes.size - size)
            if (count < 0) return@use JSONObject(String(bytes, 0, size, Charsets.UTF_8))
            size += count
        }
        throw IOException()
    }
}
