package app.torsher.androidtv

import com.sun.net.httpserver.HttpServer
import java.io.IOException
import java.net.CacheRequest
import java.net.CacheResponse
import java.net.InetSocketAddress
import java.net.ResponseCache
import java.net.URI
import java.net.URLConnection
import java.util.concurrent.CopyOnWriteArrayList
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class ArtworkCacheTest {
    private val probe = object : ResponseCache() {
        override fun get(uri: URI, method: String, headers: Map<String, List<String>>): CacheResponse? = null
        override fun put(uri: URI, connection: URLConnection): CacheRequest? = null
    }

    private fun withFreshDefaults(test: () -> Unit) {
        val settings = URI("file:/").toURL().openConnection()
        val previous = ResponseCache.getDefault()
        val useCaches = settings.defaultUseCaches
        try {
            ResponseCache.setDefault(null)
            settings.defaultUseCaches = true
            test()
        } finally {
            ResponseCache.setDefault(previous)
            settings.defaultUseCaches = useCaches
        }
    }

    @Test fun streamsAndHealthChecksStayUncachedBeforeAndAfterLazyInstall() = withFreshDefaults {
        var opens = 0
        val cache = ArtworkCache.optInCache {
            opens++
            ResponseCache.setDefault(probe)
        }
        fun checkDefaults() {
            for (url in listOf("https://media.example/stream/movie.mkv", "http://media.example/api/health")) {
                assertFalse(URI(url).toURL().openConnection().useCaches)
            }
        }
        checkDefaults()
        assertEquals(0, opens)
        assertSame(probe, cache.value)
        assertSame(probe, cache.value)
        assertEquals(1, opens)
        checkDefaults()
    }

    @Test fun existingCacheIsNeverReplacedEvenIfInstalledLater() = withFreshDefaults {
        val late = ArtworkCache.optInCache { fail("unexpected install") }
        ResponseCache.setDefault(probe)
        assertNull(late.value)
        assertNull(ArtworkCache.optInCache { fail("unexpected install") }.value)
        assertSame(probe, ResponseCache.getDefault())
    }

    @Test fun diskFailureDisablesCachingForTheProcess() = withFreshDefaults {
        var opens = 0
        val cache = ArtworkCache.optInCache {
            opens++
            throw IOException("unavailable")
        }
        assertNull(cache.value)
        assertNull(cache.value)
        assertEquals(1, opens)
    }

    @Test fun onlyExactPublicImageRequestsSkipSessionCookies() = runBlocking {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        val authenticated = CopyOnWriteArrayList<Boolean>()
        server.createContext("/") { exchange ->
            authenticated.add(exchange.requestHeaders.getFirst("Cookie") != null)
            exchange.sendResponseHeaders(404, -1)
            exchange.close()
        }
        server.start()
        try {
            val base = "http://127.0.0.1:" + server.address.port
            val api = NativeCatalog(base) { "viewer=test" }
            val publicPaths = listOf("w185", "w300", "w342", "w500", "w780", "w1280", "original")
                .map { "/api/img/$it/a_1-B.jpg" } +
                listOf("/api/img/w342/b.jpeg", "/api/img/w500/c.png", "/api/img/w780/d.webp")
            for (path in publicPaths) api.image(path)
            assertEquals(List(publicPaths.size) { false }, authenticated.toList())

            authenticated.clear()
            val privatePaths = listOf("/api/img/w185/p.jpg?signature=test", "/api/img/w600/p.jpg",
                "/api/files/p.jpg", "/api/img/w342/extra/p.jpg", "/api/img/w342/%70.jpg",
                "/api/img/w342/p.svg", "/api/img/w342/p.1.jpg")
            for (path in privatePaths) api.image(path)
            // Even a JSON request to a public-looking path must retain its session.
            assertTrue(runCatching { api.get(publicPaths.first()) }.exceptionOrNull() is NativeCatalog.Failure)
            assertEquals(List(privatePaths.size + 1) { true }, authenticated.toList())
        } finally {
            server.stop(0)
        }
    }
}
