package app.nochnik

import android.net.Uri
import java.io.ByteArrayInputStream
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class TmdbCatalogTest {
    @Test fun searchEncodesInputAndKeepsMoviesAndSeries() = runBlocking {
        val key = "0123456789abcdef".repeat(2)
        lateinit var request: StubConnection
        val catalog = TmdbCatalog(key, "ru-RU") { url ->
            StubConnection(url, body = """
                {"results":[
                  {"media_type":"person","id":1,"name":"Actor"},
                  {"media_type":"movie","id":2,"title":"Фильм","original_title":"Movie",
                   "release_date":"2020-12-03","overview":"Описание","poster_path":"/film.jpg","vote_average":7.4},
                  {"media_type":"tv","id":2,"name":null,"original_name":"Series",
                   "first_air_date":null,"overview":null,"poster_path":"//example.invalid/poster.jpg"},
                  {"media_type":"tv","id":2,"name":"Duplicate series"},
                  {"media_type":"movie","id":3,"title":"Adult","adult":true},
                  {"media_type":"movie","title":"Missing ID"}
                ]}
            """.trimIndent()).also { request = it }
        }

        assertEquals(
            listOf(
                Title(2, false, "Фильм", "Movie", "2020", "Описание", "/film.jpg", 7.4),
                Title(2, true, "Series", "Series", "", "", null, 0.0),
            ),
            catalog.search("  название & year=2020 + 1  "),
        )
        val url = Uri.parse(request.url.toString())
        assertEquals("https", url.scheme)
        assertEquals("api.themoviedb.org", url.host)
        assertEquals("/3/search/multi", url.path)
        assertEquals("название & year=2020 + 1", url.getQueryParameter("query"))
        assertEquals("false", url.getQueryParameter("include_adult"))
        assertEquals("ru-RU", url.getQueryParameter("language"))
        assertEquals(key, url.getQueryParameter("api_key"))
        assertNull(request.getRequestProperty("Authorization"))
        assertFalse(request.instanceFollowRedirects)
        assertFalse(request.useCaches)
        assertTrue(request.disconnected)
    }

    @Test fun blankSearchUsesTrendingAndSendsBearerOnlyToTheApi() = runBlocking {
        val requests = mutableListOf<StubConnection>()
        val catalog = TmdbCatalog(" synthetic.read.token ", "en-US") { url ->
            val status = if (url.host == "image.tmdb.org") 404 else 200
            StubConnection(url, status).also { requests += it }
        }

        assertEquals(emptyList<Title>(), catalog.search("  "))
        assertNull(catalog.poster("//example.invalid/picture.jpg"))
        assertNull(catalog.poster("/../picture.jpg"))
        assertNull(catalog.poster("/picture.jpg"))

        assertEquals(2, requests.size)
        val api = requests[0]
        assertEquals("https://api.themoviedb.org/3/trending/all/week?language=en-US", api.url.toString())
        assertEquals("Bearer synthetic.read.token", api.getRequestProperty("Authorization"))
        val image = requests[1]
        assertEquals("https://image.tmdb.org/t/p/w185/picture.jpg", image.url.toString())
        assertNull(image.getRequestProperty("Authorization"))
        assertTrue(requests.all { it.disconnected })
    }

    @Test fun reportsUnauthorizedAndSanitizesOtherFailures() {
        val token = "fake.read.token"
        for (status in listOf(401, 302, 429)) {
            val catalog = TmdbCatalog(token, "en-US") { StubConnection(it, status) }
            val failure = assertThrows(IOException::class.java) { runBlocking { catalog.search("") } }
            assertEquals(status == 401, failure is TmdbUnauthorized)
            assertFalse(failure.toString().contains(token))
        }
        val malformed = TmdbCatalog(token, "en-US") { StubConnection(it, body = "{}") }
        assertThrows(IOException::class.java) { runBlocking { malformed.search("") } }
        val invalidCredential = TmdbCatalog("bad\r\nheader", "en-US") { error("Unexpected request") }
        assertThrows(TmdbUnauthorized::class.java) { runBlocking { invalidCredential.search("") } }
    }

    @Test fun cancellingPosterClosesConnectionAndPropagatesCancellation() = runBlocking {
        lateinit var cancelDownload: () -> Unit
        lateinit var request: StubConnection
        val catalog = TmdbCatalog("fake.read.token", "en-US") { url ->
            StubConnection(url, onInputStream = { cancelDownload() }).also { request = it }
        }
        val download = async(start = CoroutineStart.LAZY) { catalog.poster("/picture.jpg") }
        cancelDownload = { download.cancel() }

        try {
            download.await()
            error("Download completed after cancellation")
        } catch (_: CancellationException) {
            assertTrue(request.disconnected)
        }
    }

    private class StubConnection(
        url: URL,
        private val status: Int = 200,
        private val body: String = """{"results":[]}""",
        private val onInputStream: () -> Unit = {},
    ) : HttpURLConnection(url) {
        var disconnected = false
            private set

        override fun connect() = Unit

        override fun disconnect() {
            disconnected = true
        }

        override fun usingProxy() = false

        override fun getResponseCode() = status

        override fun getInputStream(): InputStream {
            onInputStream()
            return ByteArrayInputStream(body.toByteArray(Charsets.UTF_8))
        }
    }
}
