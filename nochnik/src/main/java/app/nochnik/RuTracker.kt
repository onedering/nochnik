package app.nochnik

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.InterruptedIOException
import java.net.CookieManager
import java.net.URI
import java.net.URISyntaxException
import java.net.URLEncoder
import java.nio.charset.Charset
import java.util.concurrent.TimeUnit
import java.util.zip.GZIPInputStream
import javax.net.ssl.HttpsURLConnection
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element

internal data class Release(val id: Long, val name: String, val size: String, val seeds: Int)

internal class TrackerLoginRequired : IOException()
internal class TrackerChallenge : IOException()

private const val ORIGIN = "https://rutracker.org"
private const val LOGIN_PATH = "/forum/login.php"
internal const val TRACKER_LOGIN_URL = ORIGIN + LOGIN_PATH
private const val SEARCH_PATH = "/forum/tracker.php"
private const val DOWNLOAD_PATH = "/forum/dl.php"
private const val TOPIC_PATH = "/forum/viewtopic.php"
private const val MAX_HTML_BYTES = 2 * 1024 * 1024
private const val REQUEST_TIMEOUT_MS = 15_000
private const val MAX_REDIRECTS = 4
private val LEGACY_CHARSET = Charset.forName("windows-1251")
private val REDIRECTS = setOf(301, 302, 303, 307, 308)
private val HTML_TYPES = setOf("text/html", "application/xhtml+xml")
private val TORRENT_TYPES = setOf("application/x-bittorrent", "application/octet-stream")
private val CHARSET_PARAMETER = Regex("(?:^|;)\\s*charset\\s*=\\s*[\"']?([\\w-]+)", RegexOption.IGNORE_CASE)
private val RESULT_COUNT_ZERO = Regex("Результатов поиска:\\s*0(?:\\D|$)", RegexOption.IGNORE_CASE)
private val NO_RESULTS = Regex("(?:ничего|раздач|подходящих тем или сообщений) не найдено[.!]?", RegexOption.IGNORE_CASE)

internal class RuTracker(private val username: String, private val password: String) {
    private val cookies = CookieManager()
    private val sessionLock = Mutex()
    private var signedIn = false
    private var loginDenied: IOException? = null

    suspend fun login(): Unit = withSession(explicitLogin = true) { }

    private fun authenticate() {
        cookies.cookieStore.removeAll()
        try {
            val page = request(LOGIN_PATH).html()
            requireNoChallenge(page)
            if (!page.hasLoginForm()) throw IOException("Unexpected tracker login page")

            val body = encodeLogin(username, password, page.charset())
            val result = try {
                request(LOGIN_PATH, body = body, referer = ORIGIN + LOGIN_PATH).html()
            } finally {
                body.fill(0)
            }
            requireTrackerSession(result)
            if (cookies.cookieStore.cookies.isEmpty()) throw TrackerLoginRequired()
            signedIn = true
        } finally {
            if (!signedIn) cookies.cookieStore.removeAll()
        }
    }

    suspend fun search(query: String): List<Release> = withSession {
        val term = query.trim()
        if (term.isEmpty()) return@withSession emptyList()
        if (term.length > 256) throw IOException("Tracker search query is too long")
        val path = "$SEARCH_PATH?nm=${URLEncoder.encode(term, Charsets.UTF_8.name())}"
        parseReleases(request(path).html())
    }

    suspend fun download(id: Long): ByteArray = withSession {
        if (id <= 0) throw IOException("Invalid tracker release ID")
        val response = request("$DOWNLOAD_PATH?t=$id", referer = "$ORIGIN$TOPIC_PATH?t=$id", limit = MAX_METADATA)
        if (response.mediaType in HTML_TYPES) requireTrackerSession(response.html())
        requireTorrentResponse(response.mediaType, response.bytes)
        response.bytes
    }

    private suspend fun <T> withSession(explicitLogin: Boolean = false, block: () -> T): T = sessionLock.withLock {
        if (explicitLogin) loginDenied = null
        loginDenied?.let { throw it }
        runInterruptible(Dispatchers.IO) {
            try {
                if (!signedIn) authenticate()
                block()
            } catch (error: IOException) {
                if (error is TrackerLoginRequired || error is TrackerChallenge) {
                    loginDenied = error
                    signedIn = false
                    cookies.cookieStore.removeAll()
                }
                throw error
            }
        }
    }

    private fun request(
        path: String,
        body: ByteArray? = null,
        referer: String? = null,
        limit: Int = MAX_HTML_BYTES,
    ): TrackerResponse {
        var uri = URI(ORIGIN + path)
        var payload = body
        val deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(REQUEST_TIMEOUT_MS.toLong())
        repeat(MAX_REDIRECTS + 1) {
            val remaining = TimeUnit.NANOSECONDS.toMillis(deadline - System.nanoTime())
            if (remaining <= 0) throw InterruptedIOException("Tracker request timed out")

            val connection = (uri.toURL().openConnection() as HttpsURLConnection).apply {
                instanceFollowRedirects = false
                useCaches = false
                connectTimeout = remaining.toInt()
                readTimeout = remaining.toInt()
                setRequestProperty("User-Agent", "Nochnik")
                setRequestProperty("Cache-Control", "no-store")
                setRequestProperty("Accept-Encoding", "gzip")
                if (referer != null) setRequestProperty("Referer", referer)
            }
            try {
                for ((header, values) in cookies.get(uri, emptyMap())) {
                    if (values.isNotEmpty()) connection.setRequestProperty(header, values.joinToString("; "))
                }
                payload?.let { form ->
                    connection.requestMethod = "POST"
                    connection.doOutput = true
                    connection.setRequestProperty("Content-Type", "application/x-www-form-urlencoded")
                    connection.setFixedLengthStreamingMode(form.size)
                    connection.outputStream.use { it.write(form) }
                }

                val status = connection.responseCode
                if (connection.getHeaderField("cf-mitigated").equals("challenge", ignoreCase = true)) {
                    throw TrackerChallenge()
                }
                cookies.put(uri, connection.headerFields)
                if (status in REDIRECTS) {
                    if (payload != null && (status == 307 || status == 308)) throw IOException("Unexpected tracker login redirect")
                    uri = safeRedirect(uri, connection.getHeaderField("Location"))
                    payload = null
                    return@repeat
                }
                if (status == 401) throw TrackerLoginRequired()
                if (status != 200) throw IOException("Tracker HTTP status $status")
                if (connection.contentLengthLong > limit) throw IOException("Tracker response is too large")

                val bytes = connection.inputStream.use { input ->
                    when (connection.contentEncoding?.lowercase()) {
                        null, "identity" -> input.readBounded(limit, deadline)
                        "gzip" -> GZIPInputStream(input).use { it.readBounded(limit, deadline) }
                        else -> throw IOException("Unsupported tracker response encoding")
                    }
                }
                return TrackerResponse(uri, connection.contentType, bytes)
            } finally {
                connection.disconnect()
            }
        }
        throw IOException("Too many tracker redirects")
    }
}

private class TrackerResponse(private val uri: URI, private val contentType: String?, val bytes: ByteArray) {
    val mediaType get() = contentType?.substringBefore(';')?.trim()?.lowercase()

    fun html(): Document {
        if (mediaType !in HTML_TYPES) {
            throw IOException("Expected an HTML tracker response")
        }
        val charsetName = CHARSET_PARAMETER.find(contentType.orEmpty())?.groupValues?.get(1)
        val charset = try {
            charsetName?.let(Charset::forName) ?: LEGACY_CHARSET
        } catch (_: IllegalArgumentException) {
            throw IOException("Unsupported tracker page encoding")
        }
        return Jsoup.parse(String(bytes, charset), uri.toString()).apply { charset(charset) }
    }
}

internal fun encodeLogin(username: String, password: String, charset: Charset): ByteArray {
    val encoder = charset.newEncoder()
    if (!encoder.canEncode(username) || !encoder.canEncode(password)) {
        throw IOException("Unsupported tracker credential characters")
    }
    val user = URLEncoder.encode(username, charset.name())
    val pass = URLEncoder.encode(password, charset.name())
    return "login_username=$user&login_password=$pass&login=Login".toByteArray(Charsets.US_ASCII)
}

private fun InputStream.readBounded(limit: Int, deadline: Long): ByteArray {
    val buffer = ByteArray(8192)
    val data = ByteArrayOutputStream()
    while (true) {
        if (Thread.currentThread().isInterrupted || System.nanoTime() - deadline >= 0) {
            throw InterruptedIOException("Tracker request interrupted or timed out")
        }
        val count = read(buffer, 0, minOf(buffer.size, limit - data.size() + 1))
        if (count < 0) return data.toByteArray()
        if (count > limit - data.size()) throw IOException("Tracker response is too large")
        data.write(buffer, 0, count)
    }
}

internal fun safeRedirect(from: URI, location: String?): URI {
    val target = resolveTrackerUri(from, location.orEmpty())
    if (location.isNullOrBlank() || target == null) throw IOException("Unexpected tracker redirect")
    return target
}

private fun resolveTrackerUri(from: URI, link: String): URI? {
    val uri = try {
        from.resolve(URI(link)).normalize()
    } catch (_: URISyntaxException) {
        return null
    }
    return uri.takeIf {
        it.scheme.equals("https", ignoreCase = true) && it.host.equals("rutracker.org", ignoreCase = true) &&
            (it.port == -1 || it.port == 443) && it.rawUserInfo == null
    }
}

private fun Document.hasLoginForm(): Boolean = select("form").any { form ->
    form.selectFirst("input[name=login_username]") != null && form.selectFirst("input[name=login_password]") != null
}

private fun requireNoChallenge(page: Document) {
    if (page.selectFirst("input[name=cap_sid], input[name^=cap_code], img[src*=/captcha/], " +
            "form#challenge-form, input[name=cf-turnstile-response], .cf-turnstile, .g-recaptcha, .h-captcha") != null) {
        throw TrackerChallenge()
    }
}

internal fun requireTrackerSession(page: Document) {
    requireNoChallenge(page)
    if (page.selectFirst("#logged-in-username") == null) throw TrackerLoginRequired()
}

internal fun parseReleases(page: Document): List<Release> {
    requireTrackerSession(page)
    val table = page.selectFirst("table#tor-tbl")
    if (table == null) {
        val empty = page.select("p.med.bold, .msg-main").any { element ->
            val text = element.text().trim()
            RESULT_COUNT_ZERO.containsMatchIn(text) || NO_RESULTS.matches(text)
        }
        if (empty) return emptyList()
        throw IOException("Unexpected tracker search page")
    }

    val rows = table.select("tbody > tr").filter { it.selectFirst("td.tor-size > a.tr-dl") != null }
    val releases = rows.mapNotNull(::parseRelease).distinctBy { it.id }
    if (rows.isNotEmpty() && releases.isEmpty()) throw IOException("Unexpected tracker search results")
    return releases
}

private fun parseRelease(row: Element): Release? {
    val title = row.selectFirst("td.t-title-col a.tLink") ?: return null
    val download = row.selectFirst("td.tor-size > a.tr-dl") ?: return null
    val id = releaseId(title, TOPIC_PATH) ?: return null
    if (releaseId(download, DOWNLOAD_PATH) != id) return null

    val name = title.text().ifBlank { return null }
    val size = download.text().trim(' ', '↓').ifBlank { download.parent()?.attr("data-ts_text").orEmpty() }
    if (size.isBlank()) return null
    val seeds = row.selectFirst("td:nth-child(7) b")?.text()?.filterNot { it.isWhitespace() }
        ?.toIntOrNull()?.coerceAtLeast(0) ?: 0
    return Release(id, name, size, seeds)
}

private fun releaseId(anchor: Element, path: String): Long? {
    val uri = resolveTrackerUri(URI("$ORIGIN$SEARCH_PATH"), anchor.attr("href")) ?: return null
    if (uri.rawPath != path) return null
    val parameter = uri.rawQuery?.split('&')?.singleOrNull { it.startsWith("t=") } ?: return null
    return parameter.substring(2).toLongOrNull()?.takeIf { it > 0 }
}

internal fun requireTorrentResponse(mediaType: String?, bytes: ByteArray) {
    // NightEngine validates the complete torrent through libtorrent before starting it.
    if (mediaType !in TORRENT_TYPES || bytes.size !in 4..MAX_METADATA ||
        bytes.first() != 'd'.code.toByte() || bytes[1].toInt() !in '1'.code..'9'.code || bytes.last() != 'e'.code.toByte()) {
        throw IOException("Expected a torrent file from the tracker")
    }
}
