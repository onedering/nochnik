package app.torsher.androidtv

import com.sun.net.httpserver.HttpServer
import java.net.InetSocketAddress
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.io.encoding.Base64
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class KinopoiskImportTest {
    private val header = "\uFEFFTitle,Original Title,Year,Title Type,Your Rating,Rated At,Date Rated," +
        "Time Rated,Kinopoisk ID,URL,List Position,Page,Source File\r\n"
    private val first = "\"Лес, \"\"Озеро\"\"\",Forest,2004,movie,10,2005-01-02 12:00:00,2005-01-02," +
        "12:00,8888111,https://example.invalid,1,1,local.html\r\n"
    private val second = "Море,,2012,series,7,,,,8888222,,2,1,\r\n"
    private fun csv(rows: String) = readKinopoiskCsv((header + rows).byteInputStream())

    @Test fun onlyTypedTitlesYearsAndScoresAreSent() {
        val data = csv(first + first + second)
        assertEquals(1, data.duplicates)
        assertEquals(0, data.skipped)
        val file = data.request().getJSONArray("files").getJSONObject(0)
        assertEquals("ratings.json", file.getString("name"))
        val json = Base64.decode(file.getString("data")).decodeToString()
        val rows = JSONArray(json)
        assertEquals(2, rows.length())
        val movie = rows.getJSONObject(0)
        assertEquals(setOf("type", "movie", "rating"), movie.keys().asSequence().toSet())
        assertEquals("movie", movie.getString("type"))
        assertEquals(10, movie.getInt("rating"))
        assertEquals(setOf("title", "year"), movie.getJSONObject("movie").keys().asSequence().toSet())
        assertEquals("Лес, \"Озеро\"", movie.getJSONObject("movie").getString("title"))
        assertEquals(2004, movie.getJSONObject("movie").getInt("year"))
        assertEquals("show", rows.getJSONObject(1).getString("type"))
        assertEquals("Море", rows.getJSONObject(1).getJSONObject("show").getString("title"))
        for (privateField in listOf("Forest", "local.html", "8888111", "2005-01-02", "example.invalid")) {
            assertFalse(json.contains(privateField))
        }
    }

    @Test fun ambiguousAndInvalidRowsAreExcluded() {
        val conflict = csv(first + first.replace(",10,", ",1,") + second)
        assertEquals("Море", conflict.ratings.single().title)
        assertEquals(2, conflict.skipped)
        val collision = csv(first + first.replace("8888111", "8888333") + second)
        assertEquals("Море", collision.ratings.single().title)
        assertEquals(2, collision.skipped)
        val invalid = csv(first + second.replace("series", "episode") + second.replace(",7,", ",0,") +
            second.replace("2012", "unknown") + second.replace("8888222", "-1") + second.replace(",7,", ",11,"))
        assertEquals(5, invalid.skipped)
        assertEquals(10, invalid.ratings.single().score)
    }

    @Test fun rejectsBadFilesWithoutGuessingRatings() {
        for (input in listOf(
            "Title,Year,Rating\nА,1991,8", "", header + "\"open", header.replace("Your Rating", "Title") + second,
            header + second.repeat(20_001), " ".repeat(4 * 1024 * 1024 + 1),
        )) {
            assertThrows(KinopoiskProblem::class.java) { readKinopoiskCsv(input.byteInputStream()) }
        }
        assertThrows(KinopoiskProblem::class.java) {
            readKinopoiskCsv((header.toByteArray() + byteArrayOf(0x80.toByte())).inputStream())
        }
    }

    private val path = "/api/profiles/first/imports"
    private var profile = "first"
    private var overview = """{"job":null,"last":null,"unmatched":0}"""
    private var ready = """{"id":"job","state":"ready","progress":{"done":2,"total":2},"preview":{
        "sources":["trakt"],"ratings":{"new":1,"same":0,"conflicts":1},
        "watchlist":{"new":0,"same":0},"watched":{"new":0,"same":0},
        "unsure":0,"notFound":0,"skipped":0}}"""
    private val writes = CopyOnWriteArrayList<Pair<String, JSONObject>>()
    private val deletes = CopyOnWriteArrayList<String>()
    private var matching = false

    private fun testApi(test: suspend (NativeCatalog) -> Unit) = runBlocking {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/") { exchange ->
            val route = exchange.requestURI.path
            if (exchange.requestMethod == "DELETE") {
                deletes.add(route)
                exchange.sendResponseHeaders(204, -1)
                exchange.close()
                return@createContext
            }
            writes.add(route to JSONObject(exchange.requestBody.bufferedReader().use { it.readText() }))
            val preview = route == path
            val response = when {
                !preview -> """{"id":"applied","imported":1,"unchanged":1,"unmatched":0}"""
                matching -> """{"id":"job","state":"matching","progress":{"done":0,"total":2}}"""
                else -> ready
            }
            val bytes = response.toByteArray()
            exchange.sendResponseHeaders(if (preview) 202 else 200, bytes.size.toLong())
            exchange.responseBody.use { it.write(bytes) }
        }
        server.start()
        try {
            val api = NativeCatalog("http://127.0.0.1:" + server.address.port, jsonLoader = { url ->
                when (url.path) {
                    "/api/profiles" -> JSONObject("""{"selected":true,"currentId":"$profile",
                        "items":[{"id":"$profile","name":"Тест","language":"ru_RU"}]}""")
                    path -> JSONObject(overview)
                    "$path/job" -> JSONObject(ready)
                    else -> error("Unexpected GET")
                }
            }, cookieFor = { "test=1" })
            test(api)
        } finally {
            server.stop(0)
        }
    }

    @Test fun matchingNeverAppliesAndExplicitApplyAlwaysKeepsExistingRatings() = testApi { api ->
        val session = KinopoiskImport.open(api)
        assertTrue(writes.isEmpty())
        val review = session.match(csv(first + second)) { _, _ -> }
        assertEquals(1, review.fresh)
        assertEquals(1, review.conflicts)
        assertEquals(path, writes.single().first)
        assertEquals(KinopoiskResult(1, 1, 0), session.apply(review))
        assertEquals("$path/job/apply", writes.last().first)
        assertEquals("keep", writes.last().second.getString("conflicts"))
        assertFalse(session.hasJob)
        assertTrue(runCatching { session.apply(review) }.isFailure)
        assertEquals(2, writes.size)
    }

    @Test fun protectsExistingJobsAndRechecksAccessAfterPickingFile() = testApi { api ->
        val session = KinopoiskImport.open(api)
        overview = overview.replace("\"job\":null", "\"job\":{\"id\":\"other\"}")
        assertTrue(runCatching { session.match(csv(first)) { _, _ -> } }.isFailure)
        assertTrue(runCatching { KinopoiskImport.open(api) }.isFailure)
        overview = "{}"
        assertTrue(runCatching { KinopoiskImport.open(api) }.isFailure)
        assertTrue(writes.isEmpty())
    }

    @Test fun stoppingMatchingCancelsOnlyTheCurrentJobAndDoesNotApply() = testApi { api ->
        matching = true
        val session = KinopoiskImport.open(api)
        val error = runCatching {
            session.match(csv(first + second)) { _, _ -> throw kotlinx.coroutines.CancellationException() }
        }.exceptionOrNull()
        assertTrue(error is kotlinx.coroutines.CancellationException)
        assertTrue(session.hasJob)
        session.cancel()
        assertFalse(session.hasJob)
        assertEquals("$path/job", deletes.single())
        assertEquals(path, writes.single().first)
    }

    @Test fun changedPreviewOrViewerBlocksApply() = testApi { api ->
        val session = KinopoiskImport.open(api)
        val review = session.match(csv(first + second)) { _, _ -> }
        val original = ready
        for (response in listOf(
            ready.replace("trakt", "torsher"), ready.replace("\"job\"", "\"other\""),
            ready.replace("\"skipped\":0", "\"skipped\":1"), ready.replace("ready", "matching"),
            ready.replace("\"new\":1", "\"new\":2").replace("\"conflicts\":1", "\"conflicts\":0"),
        )) {
            ready = response
            assertTrue(runCatching { session.apply(review) }.isFailure)
        }
        ready = original
        profile = "second"
        assertTrue(runCatching { session.apply(review) }.isFailure)
        profile = "first"
        api.clear()
        assertTrue(runCatching { session.apply(review) }.isFailure)
        assertEquals(path, writes.single().first)
    }
}
