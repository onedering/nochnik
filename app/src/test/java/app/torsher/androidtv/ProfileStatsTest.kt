package app.torsher.androidtv

import java.net.URI
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.runBlocking
import org.json.JSONException
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class ProfileStatsTest {
    private val counts = ProfileStats(7, 0)
    private val personal = setOf("expectedProfileId=one", "language=ru-RU")

    private fun catalog(diary: suspend (URI) -> JSONObject) =
        NativeCatalog("https://example.invalid", jsonLoader = { uri ->
            when (uri.path) {
                "/api/profiles" -> JSONObject(
                    """{"selected":true,"currentId":"one","items":[{"id":"one","language":"ru_RU"}]}"""
                )
                "/api/mine/v1/section-counts" -> {
                    assertEquals(personal, uri.query.split("&").toSet())
                    JSONObject("""{"profileId":"one","counts":{"watched":7,"watchlist":0}}""")
                }
                "/api/mine/v1/diary" -> diary(uri)
                else -> throw AssertionError("Unexpected request $uri")
            }
        })

    @Test fun countsPrecedeDiaryAndRepeatedEntriesAreCountedOnce() = runBlocking {
        val updates = mutableListOf<ProfileStats>()
        val first = personal + "limit=40"
        var calls = 0
        val api = catalog { uri ->
            assertEquals(listOf(counts), updates)
            if (++calls == 1) {
                assertEquals(first, uri.query.split("&").toSet())
                JSONObject("""{"profileId":"one","entries":[
                    {"id":"a","metadata":{"runtimeMinutes":40.4}}
                ],"olderCursor":"next +/"}""")
            } else {
                assertEquals(first + setOf("cursor=next +/", "direction=older"), uri.query.split("&").toSet())
                JSONObject("""{"profileId":"one","entries":[
                    {"id":"a","metadata":{"runtimeMinutes":40.4}},
                    {"id":"b","metadata":{"runtimeMinutes":24.2}},
                    {"id":"c","metadata":{"runtimeMinutes":"10"}}
                ],"olderCursor":null}""")
            }
        }
        api.profileStats { updates.add(it) }
        assertEquals(2, calls)
        assertEquals(listOf(counts, counts.copy(minutes = 65, partial = true)), updates)
    }

    @Test fun repeatedCursorAndPageCapMarkOnlyTruncatedDiariesPartial() = runBlocking {
        for (case in listOf("repeated", "capped", "complete")) {
            var pages = 0
            var result: ProfileStats? = null
            catalog {
                pages++
                val next = when {
                    case == "repeated" -> "same"
                    case == "complete" && pages == 30 -> null
                    else -> pages.toString()
                }
                JSONObject("""{"profileId":"one","entries":[{"metadata":{"runtimeMinutes":1}}]}""")
                    .put("olderCursor", next)
            }.profileStats { result = it }
            assertEquals(if (case == "repeated") 2 else 30, pages)
            assertEquals(counts.copy(minutes = pages.toLong(), partial = case != "complete"), result)
        }
    }

    @Test fun invalidCountsAndMissingDurationsStayUnknown() = runBlocking {
        for (invalid in listOf(-1, 0.1, "7", 9_007_199_254_740_992L, JSONObject.NULL)) {
            val data = JSONObject().put("watched", invalid).put("watchlist", 0)
            assertEquals(ProfileStats(watchlist = 0), ProfileStats.counts(data))
        }
        val updates = mutableListOf<ProfileStats>()
        catalog { JSONObject("""{"profileId":"one","entries":[{"metadata":null}]}""") }
            .profileStats { updates.add(it) }
        assertEquals(listOf(counts), updates)
    }

    @Test fun unreadableDiaryKeepsCountsButInvalidDiaryShapeIsRejected() = runBlocking {
        val updates = mutableListOf<ProfileStats>()
        catalog { throw JSONException("Truncated response") }.profileStats { updates.add(it) }
        assertEquals(listOf(counts), updates)
        val invalid = catalog { JSONObject("""{"profileId":"one","entries":null}""") }
        val error = runCatching { invalid.profileStats {} }
        assertTrue(error.exceptionOrNull() is JSONException)
    }

    @Test fun retryBudgetIsSharedAndDiaryFailurePreservesCounts() = runBlocking {
        val waits = mutableListOf<Long>()
        val updates = mutableListOf<ProfileStats>()
        var calls = 0
        var pages = 0
        val api = NativeCatalog("https://example.invalid", jsonLoader = { uri ->
            when (uri.path) {
                "/api/profiles" -> {
                    if (++calls == 1) throw NativeCatalog.Failure(503)
                    JSONObject("""{"selected":true,"currentId":"one","items":[{"id":"one"}]}""")
                }
                "/api/mine/v1/section-counts" ->
                    JSONObject("""{"profileId":"one","counts":{"watched":7,"watchlist":0}}""")
                "/api/mine/v1/diary" -> {
                    pages++
                    throw NativeCatalog.Failure(502)
                }
                else -> throw AssertionError("Unexpected request $uri")
            }
        })
        api.profileStats(MineReads { waits.add(it) }) { updates.add(it) }
        assertEquals(listOf(350L, 1100L), waits)
        assertEquals(2, pages)
        assertEquals(listOf(counts), updates)
    }

    @Test fun guestNeverReadsCountsOrDiary() = runBlocking {
        val api = NativeCatalog("https://example.invalid", jsonLoader = { uri ->
            when (uri.path) {
                "/api/profiles" -> throw NativeCatalog.Failure(403)
                "/api/guests/me" -> JSONObject("""{"profileId":"guest","profile":{"id":"guest"}}""")
                else -> throw AssertionError("Unexpected guest request $uri")
            }
        })
        api.profileStats { fail("Guest received stats") }
    }

    @Test fun missingProfileAndSessionChangesRejectResultsWithoutRetry() = runBlocking {
        for (status in listOf(401, 403, 409)) {
            val api = catalog {
                if (status == 409) JSONObject("""{"entries":[]}""") else throw NativeCatalog.Failure(status)
            }
            val error = runCatching { api.profileStats(MineReads { fail("Unexpected retry") }) {} }
            assertEquals(status, (error.exceptionOrNull() as NativeCatalog.Failure).status)
        }
        var pages = 0
        val api = catalog { pages++; throw NativeCatalog.Failure(503) }
        val error = runCatching { api.profileStats(MineReads { api.clear() }) {} }
        assertTrue(error.exceptionOrNull() is CancellationException)
        assertEquals(1, pages)
    }

    @Test fun timeoutStopsDiaryButKeepsCounts() = runBlocking {
        val updates = mutableListOf<ProfileStats>()
        var cancelled = false
        catalog {
            try { awaitCancellation() } finally { cancelled = true }
        }.profileStats(timeoutMillis = 1_000) { updates.add(it) }
        assertTrue(cancelled)
        assertEquals(listOf(counts), updates)
    }
}
