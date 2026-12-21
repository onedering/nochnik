package app.torsher.androidtv

import java.io.IOException
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URL
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.json.JSONException
import org.json.JSONObject

enum class CheckResult { Ok, Timeout, Unreachable, NotTorsher }

const val CHECK_TIMEOUT_MS = 5_000

/** Тело ответа health: сервер Torsher отвечает `{ "status": "ok" }` */
fun isHealthBody(body: String): Boolean = try {
    JSONObject(body).optString("status") == "ok"
} catch (_: JSONException) {
    false
}

/** Ответ на запрос health или исключение, если запрос не дошёл */
fun interface HealthRequest {
    fun get(url: String, timeoutMs: Int): Pair<Int, String>
}

val httpHealthRequest = HealthRequest { url, timeoutMs ->
    val connection = URL(url).openConnection() as HttpURLConnection
    try {
        // Срок общий на соединение и ответ: чтению остаётся то, что не ушло на connect
        val startedAt = System.nanoTime()
        connection.useCaches = false
        connection.instanceFollowRedirects = false
        connection.connectTimeout = timeoutMs
        connection.readTimeout = timeoutMs
        connection.connect()
        val spentMs = ((System.nanoTime() - startedAt) / 1_000_000).toInt()
        connection.readTimeout = (timeoutMs - spentMs).coerceAtLeast(1)
        val status = connection.responseCode
        val text = if (status == 200) connection.inputStream.bufferedReader().use { reader ->
            val buf = CharArray(8192)
            var size = 0
            while (size < buf.size) {
                val count = reader.read(buf, size, buf.size - size)
                if (count < 0) break
                size += count
            }
            if (size == buf.size) "" else String(buf, 0, size)
        } else ""
        status to text
    } finally {
        connection.disconnect()
    }
}

/**
 * Сервер считается Torsher, если health ответил 200 и `{ status: 'ok' }`.
 * Ответ другого сервиса на том же адресе — `NotTorsher`, а не «недоступен»:
 * пользователю нужна другая подсказка.
 */
suspend fun checkServer(
    base: String,
    request: HealthRequest = httpHealthRequest,
    timeoutMs: Int = CHECK_TIMEOUT_MS,
    reconnect: Boolean = false,
): CheckResult = withContext(Dispatchers.IO) {
    fun attempt(budget: Int): CheckResult = try {
        val (status, body) = request.get(healthUrl(base), budget)
        when {
            status == 200 && isHealthBody(body) -> CheckResult.Ok
            status in listOf(408, 500, 502, 503, 504) -> CheckResult.Unreachable
            else -> CheckResult.NotTorsher
        }
    } catch (_: SocketTimeoutException) {
        CheckResult.Timeout
    } catch (_: IOException) {
        CheckResult.Unreachable
    }
    // Let a saved server recover from early DNS or gateway errors without penalizing slow servers.
    val start = System.nanoTime()
    val first = attempt(timeoutMs)
    if (!reconnect || (first != CheckResult.Timeout && first != CheckResult.Unreachable)) return@withContext first
    fun remaining() = timeoutMs - ((System.nanoTime() - start) / 1_000_000).toInt()
    if (remaining() < 850) return@withContext first
    delay(350)
    val budget = remaining()
    if (budget >= 250) attempt(budget) else first
}
