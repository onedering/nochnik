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
    @Test fun importCommandsUseOnlyTheSelectedServerAndNeverReplayOrFollowRedirects() = runBlocking {
        val requests = java.util.concurrent.CopyOnWriteArrayList<String>()
        val bodies = java.util.concurrent.CopyOnWriteArrayList<String>()
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        val path = "/api/profiles/p-1/imports"
        server.createContext("/") { exchange ->
            val method = exchange.requestMethod
            val route = exchange.requestURI.path
            requests.add("$method $route")
            bodies.add(exchange.requestBody.bufferedReader(Charsets.UTF_8).use { it.readText() })
            val status = when {
                exchange.requestHeaders.getFirst("Cookie") != "viewer=test" -> 401
                method == "DELETE" -> 204
                exchange.requestHeaders.getFirst("Content-Type") != "application/json; charset=utf-8" -> 415
                route.endsWith("/failed/apply") -> 503
                route.endsWith("/other/apply") -> {
                    exchange.responseHeaders.add("Location", "/redirect-target")
                    307
                }
                route.endsWith("/imports") -> 202
                else -> 200
            }
            val response = """{"id":"job"}""".toByteArray()
            exchange.sendResponseHeaders(status, if (status == 204) -1L else response.size.toLong())
            if (status != 204) exchange.responseBody.use { it.write(response) }
            exchange.close()
        }
        server.start()
        try {
            val base = "http://127.0.0.1:" + server.address.port + "/base"
            val api = NativeCatalog(base) { "viewer=test" }
            val preview = JSONObject("""{"files":[{"name":"Оценки.csv","data":"YQ=="}]}""")
            val apply = JSONObject("""{"conflicts":"keep"}""")
            assertEquals("job", api.post(path, preview).getString("id"))
            assertEquals("job", api.post("$path/job/apply", apply).getString("id"))
            api.delete("$path/job")
            for ((target, status) in listOf("other" to 307, "failed" to 503)) {
                val error = runCatching { api.post("$path/$target/apply", apply) }.exceptionOrNull()
                assertEquals(status, (error as NativeCatalog.Failure).status)
            }
            assertEquals(listOf(
                "POST /base$path", "POST /base$path/job/apply", "DELETE /base$path/job",
                "POST /base$path/other/apply", "POST /base$path/failed/apply",
            ), requests.toList())
            assertEquals(listOf(preview.toString(), apply.toString(), "", apply.toString(), apply.toString()), bodies.toList())
        } finally {
            server.stop(0)
        }
    }

    @Test fun invalidImportTargetsAndOversizedBodiesNeverReceiveCookies() = runBlocking {
        val path = "/api/profiles/p/imports"
        val api = NativeCatalog("https://media.example") { error("Unexpected cookie lookup") }
        for (invalid in listOf("//other.invalid$path", "/api/profiles/../imports", "/api/profiles/p%2Fx/imports",
            "$path/job?key=value", "$path#frag", "/api/profiles/p", "$path/../apply", "$path/job/other")) {
            assertTrue(runCatching { api.post(invalid, JSONObject()) }.exceptionOrNull() is IllegalArgumentException)
            assertTrue(runCatching { api.delete(invalid) }.exceptionOrNull() is IllegalArgumentException)
        }
        val large = JSONObject().put("data", "x".repeat(8 * 1024 * 1024))
        assertTrue(runCatching { api.post(path, large) }.exceptionOrNull() is IllegalArgumentException)
        val anonymous = NativeCatalog("https://media.example") { null }
        val error = runCatching { anonymous.post(path, JSONObject()) }.exceptionOrNull()
        assertEquals(401, (error as NativeCatalog.Failure).status)
    }

    private fun profile(id: String = "one", ageLimit: String = "null") = JSONObject(
        """{"selected":true,"currentId":"$id","items":[{"id":"$id","language":"zh_CN","ageLimit":$ageLimit}]}"""
    )

    @Test fun homeSharesRetriesAcrossProfileAndRowsButNeverReplaysTheWholePage() = runBlocking {
        val waits = mutableListOf<Long>()
        var profiles = 0
        var rows = 0
        val api = NativeCatalog("https://media.example", jsonLoader = { url ->
            when (url.path) {
                "/api/profiles" -> {
                    if (++profiles == 1) throw java.net.UnknownHostException()
                    profile()
                }
                "/api/home" -> {
                    assertEquals(setOf("language=zh-CN", "mode=movies", "personalContinue=1", "expectedProfileId=one"),
                        url.query.split('&').toSet())
                    if (++rows == 1) throw NativeCatalog.Failure(503)
                    // Torsher 1.11 validates the expected ID without echoing it.
                    JSONObject("""{"rows":[],"hasSources":true,"futureField":42}""")
                }
                else -> error(url.path)
            }
        })
        val page = api.home("movies", MineReads { waits.add(it) })
        assertEquals(2, profiles)
        assertEquals(listOf(350L, 1100L), waits)
        assertSame(page, api.home("movies"))
        assertEquals(2, rows)
        assertEquals(3, profiles)
    }

    @Test fun invalidatedHomeNeverRetriesWithTheNextSession() = runBlocking {
        var requests = 0
        val api = NativeCatalog("https://media.example", jsonLoader = { url ->
            if (url.path == "/api/profiles") profile() else {
                requests++
                throw NativeCatalog.Failure(502)
            }
        })
        val error = runCatching { api.home("all", MineReads { api.clear() }) }.exceptionOrNull()
        assertTrue(error is CancellationException)
        assertEquals(1, requests)
    }

    @Test fun explicitHomeReloadSkipsTheCacheAndLateResponsesCannotReplaceIt() = runBlocking {
        val pendingRead = CompletableDeferred<Unit>()
        val releaseRead = CompletableDeferred<Unit>()
        var calls = 0
        val api = NativeCatalog("https://media.example", jsonLoader = { url ->
            when (url.path) {
                "/api/profiles" -> profile()
                "/api/home" -> {
                    val n = ++calls
                    if (n == 2) {
                        pendingRead.complete(Unit)
                        releaseRead.await()
                    }
                    JSONObject("""{"rows":[],"n":$n}""")
                }
                else -> error(url.path)
            }
        })
        val first = api.home("all")
        assertSame(first, api.home("all"))
        val pending = async { api.home("all", fresh = true) }
        pendingRead.await()
        try {
            val recovered = api.home("all", fresh = true)
            assertEquals(3, recovered.payload.getInt("n"))
            assertSame(recovered, api.home("all"))
        } finally {
            releaseRead.complete(Unit)
        }
        assertTrue(runCatching { pending.await() }.exceptionOrNull() is CancellationException)
        assertEquals(3, api.home("all").payload.getInt("n"))
    }

    @Test fun homeRechecksTheViewerOnceOnConflictAndRejectsAnUnselectedProfile() = runBlocking {
        var selected = "one"
        var rows = 0
        val api = NativeCatalog("https://media.example", jsonLoader = { url ->
            when (url.path) {
                "/api/profiles" -> if (selected.isNotEmpty()) profile(selected) else
                    JSONObject("""{"selected":false,"currentId":"two","items":[{"id":"two"}]}""")
                "/api/home" -> {
                    assertTrue("expectedProfileId=$selected" in url.query)
                    if (++rows == 1) selected = "two"
                    JSONObject("""{"profileId":"$selected","rows":[]}""")
                }
                else -> error(url.path)
            }
        }, renewHomeSession = { error("A profile conflict cannot renew auth") })
        assertEquals("two", api.home("all").viewer.id)
        assertEquals(2, rows)
        selected = ""
        val failure = runCatching { api.home("all", fresh = true) }.exceptionOrNull()
        assertEquals(403, (failure as NativeCatalog.Failure).status)
        assertEquals(2, rows)
    }

    @Test fun homeRenewalAcceptsAnOwnerCookieAndSkipsGuestAndDeviceSessions() {
        assertTrue(hasOwnerRefreshCookie("custom_access_token=expired; custom_refresh_token=test"))
        for (header in listOf(null, "torsher_access_token=test", "torsher_guest=test",
            "torsher_refresh_token=test; torsher_guest=test", "torsher_device_token=test; torsher_refresh_token=test",
            "torsher_refresh_token=test; custom_refresh_token=test")) {
            assertFalse(hasOwnerRefreshCookie(header))
        }
    }

    @Test fun homeRetainsTheGuestAfterAnOutageAndReportsAnActualLogout() = runBlocking {
        var guestStatus = 200
        var rows = 0
        var expirations = 0
        val api = NativeCatalog("https://media.example", jsonLoader = { url ->
            when (url.path) {
                "/api/guests/me" -> {
                    if (guestStatus != 200) throw NativeCatalog.Failure(guestStatus)
                    JSONObject("""{"profileId":"guest","profile":{"id":"guest"}}""")
                }
                "/api/home" -> {
                    assertTrue("expectedProfileId=guest" in url.query)
                    rows++
                    JSONObject("""{"rows":[]}""")
                }
                else -> error("A guest session cannot fall back to ${url.path}")
            }
        }, renewHomeSession = { error("A guest session cannot renew the owner cookie") },
            onHomeSessionExpired = { expirations++ })
        api.useGuestRoute()
        val page = api.home("all")
        guestStatus = 503
        val waits = mutableListOf<Long>()
        val temporary = runCatching { api.home("all", MineReads { waits.add(it) }) }.exceptionOrNull()
        assertEquals(503, (temporary as NativeCatalog.Failure).status)
        assertEquals(listOf(350L, 1100L), waits)
        assertEquals(0, expirations)
        guestStatus = 200
        assertSame(page, api.home("all"))
        guestStatus = 401
        val denied = runCatching { api.home("all", MineReads { error("401 cannot be retried") }) }.exceptionOrNull()
        assertEquals(401, (denied as NativeCatalog.Failure).status)
        assertEquals(1, expirations)
        assertEquals(1, rows)
    }

    @Test fun ownerHomeDistinguishesInterruptedRenewalFromRejectedRenewal() = runBlocking {
        var signedIn = false
        var renewals = 0
        var expirations = 0
        val api = NativeCatalog("https://media.example", jsonLoader = { url ->
            when (url.path) {
                "/api/profiles" -> if (signedIn) profile("owner") else throw NativeCatalog.Failure(401)
                "/api/guests/me" -> throw NativeCatalog.Failure(404)
                "/api/home" -> JSONObject("""{"rows":[]}""")
                else -> error(url.path)
            }
        }, renewHomeSession = {
            when (++renewals) {
                1 -> throw java.net.SocketTimeoutException()
                2 -> { signedIn = true; true }
                else -> false
            }
        }, onHomeSessionExpired = { expirations++ })
        val temporary = runCatching { api.home("all") }.exceptionOrNull()
        assertTrue(temporary is java.net.SocketTimeoutException)
        assertEquals(0, expirations)
        assertEquals("owner", api.home("all").viewer.id)
        signedIn = false
        val denied = runCatching { api.home("all") }.exceptionOrNull()
        assertEquals(401, (denied as NativeCatalog.Failure).status)
        assertEquals(1, expirations)
    }

    @Test fun staleHomeRenewalCannotExpireANewerSession() = runBlocking {
        val renewing = CompletableDeferred<Unit>()
        val rejectRenewal = CompletableDeferred<Unit>()
        val api = NativeCatalog("https://media.example", jsonLoader = { throw NativeCatalog.Failure(401) },
            renewHomeSession = {
                renewing.complete(Unit)
                rejectRenewal.await()
                false
            }, onHomeSessionExpired = { error("Expired the wrong session") })
        val pending = async { api.home("all") }
        renewing.await()
        api.clear()
        rejectRenewal.complete(Unit)
        assertTrue(runCatching { pending.await() }.exceptionOrNull() is CancellationException)
    }

    @Test fun ageFiltersAndPartialOrIncompatibleHomeResponsesInvalidateTheCache() = runBlocking {
        var age = "null"
        var calls = 0
        val api = NativeCatalog("https://media.example", jsonLoader = { url ->
            when (url.path) {
                "/api/profiles" -> profile(ageLimit = age)
                "/api/home" -> when (++calls) {
                    1 -> JSONObject("""{"rows":[]}""")
                    2 -> JSONObject("""{"rows":[],"catalogError":"unavailable"}""")
                    3 -> JSONObject("""{"shelves":[]}""")
                    else -> JSONObject("""{"rows":[],"hasSources":false}""")
                }
                else -> error(url.path)
            }
        })
        val unrestricted = api.home("all")
        age = "12"
        val partial = api.home("all")
        assertNotSame(unrestricted, partial)
        assertEquals("unavailable", partial.payload.getString("catalogError"))
        assertTrue(runCatching { api.home("all") }.exceptionOrNull() is org.json.JSONException)
        val recovered = api.home("all")
        assertSame(recovered, api.home("all"))
        assertEquals(4, calls)
    }

    @Test fun recheckGridWithoutRereadingCardsOrMixingViewers() = runBlocking {
        var profiles = 0
        var id = "one"
        val reads = mutableListOf<String>()
        val waits = mutableListOf<Long>()
        val api = NativeCatalog("https://media.example", jsonLoader = { url ->
            when (url.path) {
                "/api/profiles" -> {
                    if (++profiles == 2) throw java.net.SocketTimeoutException()
                    profile(id)
                }
                "/api/catalog/trending", "/api/catalog/search", "/api/catalog/discover" -> {
                    reads.add(url.path)
                    assertTrue("language=zh-CN" in url.query)
                    if (url.path.endsWith("discover")) {
                        assertEquals(setOf("language=zh-CN", "page=2", "type=series", "sort=popularity"),
                            url.query.split('&').toSet())
                        id = "two"
                    }
                    JSONObject("""{"items":[{"id":"a","title":"A","ownRating":7}],"totalPages":2}""")
                }
                else -> error(url.path)
            }
        })
        val first = api.grid("", reads = MineReads { waits.add(it) })
        assertEquals("one", first.viewer.id)
        assertEquals(listOf(350L), waits)
        val next = api.grid("A", previous = first.viewer)
        assertEquals("a", next.items.single().getString("id"))
        val error = runCatching { api.grid(null, "series", 2, next.viewer) }.exceptionOrNull()
        assertEquals(409, (error as NativeCatalog.Failure).status)
        assertEquals(5, profiles)
        assertEquals(listOf("/api/catalog/trending", "/api/catalog/search", "/api/catalog/discover"), reads)
    }

    @Test fun guestChecksReuseOnlyTheRouteAndForgetItAtLogout() = runBlocking {
        var id = "a"
        var guest = true
        var checks = 0
        val api = NativeCatalog("https://media.example", jsonLoader = { url ->
            when (url.path) {
                "/api/profiles" -> {
                    checks++
                    if (guest) throw NativeCatalog.Failure(401)
                    profile()
                }
                "/api/guests/me" -> {
                    if (!guest) throw NativeCatalog.Failure(401)
                    JSONObject("""{"profileId":"$id","profile":{"id":"$id"}}""")
                }
                else -> error(url.path)
            }
        })
        assertEquals("a", api.viewer().id)
        id = "b"
        assertEquals("b", api.viewer().id)
        assertEquals(1, checks)
        guest = false
        assertFalse(api.viewer().guest)
        guest = true
        assertTrue(api.viewer().guest)
        api.clear()
        assertTrue(api.viewer().guest)
        assertEquals(4, checks)
    }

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
            assertTrue(requests.any { it.contains("query=Клан Сопрано") })
            assertEquals("/media/api/profiles", requests.last())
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
            """{"selected":"true","currentId":"a","items":[{"id":"a"}]}""" to 403,
            """{"selected":true,"currentId":"1","items":[{"id":1}]}""" to 409,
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
