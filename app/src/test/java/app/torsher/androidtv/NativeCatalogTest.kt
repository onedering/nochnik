package app.torsher.androidtv

import com.sun.net.httpserver.HttpServer
import java.net.InetSocketAddress
import java.net.URLDecoder
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class NativeCatalogTest {
    @Test fun profileAndListShareTwoRetriesAndNeverRetrySessionErrors() = runBlocking {
        val waits = mutableListOf<Long>()
        val reads = MineReads { waits.add(it) }
        var calls = 0
        val name = reads.read {
            if (++calls == 1) throw java.net.SocketTimeoutException()
            "profile"
        }
        assertEquals("profile", name)
        val exhausted = runCatching { reads.read<Unit> { calls++; throw NativeCatalog.Failure(503) } }
        assertEquals(503, (exhausted.exceptionOrNull() as NativeCatalog.Failure).status)
        assertEquals(4, calls)
        assertEquals(listOf(350L, 1100L), waits)
        for (code in listOf(401, 403, 409)) {
            val fresh = MineReads { fail("unexpected retry") }
            val failure = runCatching { fresh.read<Unit> { throw NativeCatalog.Failure(code) } }
            assertEquals(code, (failure.exceptionOrNull() as NativeCatalog.Failure).status)
        }
    }

    @Test fun thumbnailsRespectServerSizesAndSignedUrls() {
        assertEquals("/api/img/w185/p.jpg", previewPath("/api/img/w342/p.jpg"))
        assertEquals("/api/img/w300/background-1.webp", previewPath("/api/img/w1280/background-1.webp"))
        for (path in listOf("/api/img/w185/p.jpg", "/api/img/w342/p.jpg?signature=test",
            "https://example.invalid/api/img/w342/p.jpg", "/api/img/w342/../x.jpg", "/api/files/1")) {
            assertNull(previewPath(path))
        }
    }

    @Test fun delayedResponseCannotRestoreOldResumePosition() = runBlocking {
        val started = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        var requests = 0
        val api = NativeCatalog("https://media.example", jsonLoader = { url ->
            when (url.path) {
                "/api/profiles" -> JSONObject("""{"selected":true,"currentId":"a","items":[{"id":"a"}]}""")
                "/api/home" -> {
                    val n = ++requests
                    if (n == 1) {
                        started.complete(Unit)
                        release.await()
                    }
                    JSONObject("""{"rows":[],"position":$n}""")
                }
                else -> error("Unexpected request")
            }
        })
        val pending = async { api.home("all") }
        started.await()
        api.invalidateRows()
        assertEquals(2, api.home("all").payload.getInt("position"))
        release.complete(Unit)
        assertTrue(runCatching { pending.await() }.exceptionOrNull() is CancellationException)
        assertEquals(2, api.home("all").payload.getInt("position"))
    }

    @Test fun sessionAndCache() = runBlocking {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1",0),0)
        val requests = java.util.concurrent.CopyOnWriteArrayList<String>()
        server.createContext("/media/api/") { exchange ->
            val route=exchange.requestURI
            requests.add(URLDecoder.decode(route.toString(),"UTF-8"))
            val result = when(route.path.removePrefix("/media/api/")) {
                "profiles" -> """{"selected":true,"currentId":"test","items":[{"id":"test","language":"ru_RU"}]}"""
                "home" -> """{"rows":[{"name":"Today","items":[]}]}"""
                "catalog/search" -> """{"items":[{"id":"tmdb:movie:1"}]}"""
                "catalog/titles/tmdb:movie:1" -> """{"title":"Test"}"""
                "catalog/titles/tmdb:movie:1/extras" -> """{"similar":[]}"""
                else -> """{"profileId":"someone-else"}"""
            }.toByteArray()
            exchange.sendResponseHeaders(if(exchange.requestHeaders.getFirst("Cookie")=="viewer=test")200 else 401,result.size.toLong())
            exchange.responseBody.use { it.write(result) }
        }
        server.start()
        try {
            val api=NativeCatalog("http://127.0.0.1:"+server.address.port+"/media") { "viewer=test" }
            for(mode in listOf("all","series","movies","all","series")) assertEquals(1,api.home(mode).payload.getJSONArray("rows").length())
            assertEquals(3,requests.count { it.startsWith("/media/api/home?") })
            assertTrue(requests.any { it.contains("language=ru-RU") && it.contains("expectedProfileId=test") })
            val id=api.search("Клан Сопрано").single().getString("id")
            assertTrue(requests.last().contains("query=Клан Сопрано"))
            val start = requests.size
            val viewer = api.viewer()
            assertEquals("Test",api.title(id, viewer).getString("title"))
            assertTrue(api.title(id, viewer, extras = true).has("similar"))
            assertEquals(1, requests.drop(start).count { it == "/media/api/profiles" })
            val e = runCatching { api.get("/api/mine",mapOf("expectedProfileId" to "test")) }.exceptionOrNull()
            assertEquals(409,(e as NativeCatalog.Failure).status)
            api.clear()
            api.home("all")
            assertEquals(4,requests.count { it.startsWith("/media/api/home?") })
        } finally { server.stop(0) }
    }

    @Test fun changingProfileAndPlaybackInvalidateRows() = runBlocking {
        var current = "a"
        var count = 0
        val api = NativeCatalog("https://media.example", jsonLoader = { url ->
            when (url.path) {
                "/api/profiles" -> JSONObject("""{"selected":true,"currentId":"$current","items":[{"id":"$current","language":"ru_RU"}]}""")
                "/api/home" -> JSONObject("""{"rows":[],"n":${++count},"profileId":"$current"}""")
                else -> error("Unexpected request")
            }
        })
        assertEquals(1,api.home("all").payload.getInt("n"))
        assertEquals(1,api.home("all").payload.getInt("n"))
        api.invalidateRows()
        assertEquals(2,api.home("all").payload.getInt("n"))
        val old = api.viewer()
        current = "b"
        assertEquals(3,api.home("all").payload.getInt("n"))
        api.clear()
        val failure = runCatching { api.title("test",old,true) }.exceptionOrNull()
        assertTrue(failure is kotlinx.coroutines.CancellationException)
    }

    @Test fun invalidViewerDoesNotReadPersonalData() = runBlocking {
        for ((payload,status) in listOf(
            """{"selected":false}""" to 403,
            """{"selected":true,"currentId":"missing","items":[]}""" to 409
        )) {
            val api = NativeCatalog("https://media.example", jsonLoader = { url ->
                assertEquals("/api/profiles",url.path)
                JSONObject(payload)
            })
            val error = runCatching { api.home("all") }.exceptionOrNull()
            assertEquals(status,(error as NativeCatalog.Failure).status)
        }
    }
}
