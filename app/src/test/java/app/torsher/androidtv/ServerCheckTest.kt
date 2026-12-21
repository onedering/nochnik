package app.torsher.androidtv

import java.io.IOException
import java.net.SocketTimeoutException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ServerCheckTest {
    private val base = "http://192.0.2.10:8080"

    private fun check(request: HealthRequest) = runBlocking { checkServer(base, request) }

    @Test
    fun okOnHealthyTorsher() {
        var asked: String? = null
        val result = check { url, _ ->
            asked = url
            200 to """{"status":"ok"}"""
        }

        assertEquals(CheckResult.Ok, result)
        assertEquals("http://192.0.2.10:8080/api/health", asked)
    }

    @Test
    fun notTorsherOnForeignResponse() {
        assertEquals(CheckResult.NotTorsher, check { _, _ -> 404 to "{}" })
        assertEquals(CheckResult.NotTorsher, check { _, _ -> 200 to """{"ok":true}""" })
        assertEquals(CheckResult.NotTorsher, check { _, _ -> 200 to "<html>" })
    }

    @Test
    fun unreachableWhenRequestFails() {
        assertEquals(CheckResult.Unreachable, check { _, _ -> throw IOException("refused") })
    }

    @Test
    fun timeoutWhenServerIsSilent() {
        assertEquals(CheckResult.Timeout, check { _, _ -> throw SocketTimeoutException() })
    }

    @Test fun savedServerRetriesTransientProxyOnceWithinOriginalBudget() = runBlocking {
        val budgets = mutableListOf<Int>()
        val result = checkServer(base, HealthRequest { _, timeout ->
            budgets.add(timeout)
            if (budgets.size == 1) 502 to "gateway" else 200 to """{"status":"ok"}"""
        }, reconnect = true)
        assertEquals(CheckResult.Ok, result)
        assertEquals(2, budgets.size)
        assertEquals(CHECK_TIMEOUT_MS, budgets.first())
        assertTrue(budgets.last() in 250 until CHECK_TIMEOUT_MS)
    }

    @Test fun reconnectNeverRetriesForeignPagesOrInvalidCredentials() = runBlocking {
        for (status in listOf(200, 302, 401, 403, 404)) {
            var calls = 0
            val result = checkServer(base, HealthRequest { _, _ -> calls++; status to "login" }, reconnect = true)
            assertEquals(CheckResult.NotTorsher, result)
            assertEquals(1, calls)
        }
    }
}
