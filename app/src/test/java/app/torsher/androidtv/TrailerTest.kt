package app.torsher.androidtv

import java.net.CookieHandler
import java.net.CookieManager
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URI
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class TrailerTest {
    private val movie = TrailerTitle("movie", 42L)
    private val series = TrailerTitle("tv", 42L)
    private val key = "aB12".repeat(8)
    private val token = "test_header.test-payload.test_signature"
    private val russian = """{"site":"YouTube","type":"Trailer","official":true,"iso_639_1":"ru","key":"ab_cd-EF123"}"""
    private val english = russian.replace("\"ru\"", "\"en\"").replace("ab_cd-EF123", "EN_trail-01")
    private fun videos(vararg results: String) = """{"id":42,"results":[${results.joinToString(",")}]}"""

    private class Response(uri: URI, val body: String, val status: Int = 200) : HttpURLConnection(uri.toURL()) {
        var closed = false
        override fun connect() = Unit
        override fun disconnect() { closed = true }
        override fun usingProxy() = false
        override fun getResponseCode() = status
        override fun getContentLengthLong() = -1L
        override fun getInputStream() = body.byteInputStream()
    }

    @Test fun onlyCanonicalTmdbMovieAndSeriesIdsAreAccepted() {
        assertEquals(movie, TrailerTitle.parse("tmdb:movie:42"))
        assertEquals(series, TrailerTitle.parse("tmdb:tv:42"))
        assertEquals("https://www.themoviedb.org/movie/42/videos", movie.videosUrl)
        assertEquals("https://www.themoviedb.org/tv/42/videos", series.videosUrl)
        for (invalid in listOf(
            "", "42", "imdb:movie:42", "tmdb:person:42", "tmdb:series:42", "tmdb:tv:0",
            "tmdb:tv:-1", "tmdb:movie:042", "tmdb:movie:2147483648", "tmdb:movie:１２",
            "tmdb:tv:42\n", "tmdb:tv:42?api_key=x", "tmdb:movie:42/../43", "tmdb:tv:42:1"
        )) assertNull(invalid, TrailerTitle.parse(invalid))
    }

    @Test fun noRequestWithoutAWellFormedKeyOrWithASharedCookieJar() = runBlocking {
        assertTrue(isTrailerKey(key))
        assertTrue(isTrailerKey(token))
        for (bad in listOf("", " ", key.drop(1), "$key&other=1", "Bearer $token", "$token\r\nX: 1",
            "a..b", "a.b.c.d", "a.b." + "c".repeat(4093))) {
            assertFalse(isTrailerKey(bad))
            assertEquals(movie.videosUrl, resolveTrailer(movie, bad) { error("Unexpected request") })
        }
        assertEquals(series.videosUrl, trailerUrl(series, null))
        val previous = CookieHandler.getDefault()
        try {
            CookieHandler.setDefault(CookieManager())
            assertEquals(movie.videosUrl, resolveTrailer(movie, key) { error("Unexpected request") })
        } finally {
            CookieHandler.setDefault(previous)
        }
    }

    @Test fun readTokenStaysInHeaderAndRussianOfficialTrailerWins() = runBlocking {
        val calls = mutableListOf<Response>()
        val url = resolveTrailer(movie, token) { uri ->
            Response(uri, videos(english, russian.replace("true", "false"), russian)).also(calls::add)
        }
        assertEquals("https://www.youtube.com/watch?v=ab_cd-EF123", url)
        val call = calls.single()
        assertEquals("https://api.themoviedb.org/3/movie/42/videos?language=ru-RU", call.url.toString())
        assertEquals("Bearer $token", call.getRequestProperty("Authorization"))
        assertNull(call.getRequestProperty("Cookie"))
        assertFalse(call.instanceFollowRedirects)
        assertFalse(call.useCaches)
        assertTrue(call.connectTimeout > 0 && call.readTimeout > 0)
        assertTrue(call.closed)
    }

    @Test fun v3KeyIsOnlySentToTmdbAndEnglishIsTriedAfterUnusableResults() = runBlocking {
        val calls = mutableListOf<Response>()
        val unusable = videos(
            russian.replace("YouTube", "Vimeo"), russian.replace("Trailer", "Teaser"),
            russian.replace("true", "false"), russian.replace("true", "\"true\""),
            russian.replace("ab_cd-EF123", "ab_cd-EF123&list=x"), russian.replace("ab_cd-EF123", "x")
        )
        val url = resolveTrailer(series, key) { uri ->
            Response(uri, if (calls.isEmpty()) unusable else videos(english)).also(calls::add)
        }
        assertEquals("https://www.youtube.com/watch?v=EN_trail-01", url)
        assertEquals(listOf("ru-RU", "en-US").map {
            "https://api.themoviedb.org/3/tv/42/videos?language=$it&api_key=$key"
        }, calls.map { it.url.toString() })
        assertTrue(calls.all { it.closed && it.getRequestProperty("Authorization") == null })
    }

    @Test fun englishPreferenceTriesEnglishBeforeRussian() = runBlocking {
        val englishCalls = mutableListOf<String>()
        val preferred = resolveTrailer(movie, token, preferEnglish = true) { uri ->
            englishCalls.add(uri.query)
            Response(uri, videos(russian, english))
        }
        assertEquals("https://www.youtube.com/watch?v=EN_trail-01", preferred)
        assertEquals(listOf("language=en-US"), englishCalls)

        val fallbackCalls = mutableListOf<String>()
        val fallback = resolveTrailer(movie, token, preferEnglish = true) { uri ->
            fallbackCalls.add(uri.query)
            Response(uri, videos(russian))
        }
        assertEquals("https://www.youtube.com/watch?v=ab_cd-EF123", fallback)
        assertEquals(listOf("language=en-US", "language=ru-RU"), fallbackCalls)
    }

    @Test fun missingTrailerTimeoutAndInvalidResponsesOpenTheTitlesVideosPage() = runBlocking {
        assertEquals(series.videosUrl, resolveTrailer(series, token) { Response(it, videos()) })
        assertEquals(series.videosUrl, resolveTrailer(series, token) { throw SocketTimeoutException() })
        for ((status, body) in listOf(
            302 to videos(russian), 401 to videos(russian), 429 to videos(russian),
            200 to "malformed", 200 to videos(russian).replace("42", "43"),
            200 to videos(russian).padEnd(256 * 1024 + 1)
        )) {
            val calls = mutableListOf<Response>()
            val url = resolveTrailer(series, token) { Response(it, body, status).also(calls::add) }
            assertEquals(series.videosUrl, url)
            assertTrue(calls.single().closed)
        }
    }

    @Test(expected = CancellationException::class)
    fun cancellationDoesNotOpenTheFallbackPage() {
        runBlocking { resolveTrailer(movie, key) { throw CancellationException() } }
    }
}
