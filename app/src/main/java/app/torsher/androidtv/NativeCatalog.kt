package app.torsher.androidtv

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import java.net.URLEncoder
import android.os.SystemClock
import android.util.LruCache
import android.webkit.CookieManager
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URI
import java.util.Locale
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import org.json.JSONObject

private const val IMPORT_PATH = "/api/profiles/[A-Za-z0-9_-]{1,100}/imports"
private const val IMPORT_JOB = "$IMPORT_PATH/[A-Za-z0-9_-]{1,100}"
private const val MAX_IMPORT_JSON = 8 * 1024 * 1024

// Match Torsher's anonymous image route on the original path, before URL normalization.
private val publicArtwork = Regex("""/api/img/(w185|w300|w342|w500|w780|w1280|original)/([A-Za-z0-9_-]+\.(?:jpg|jpeg|webp|png))""")
internal fun previewPath(path: String): String? {
    val (size, file) = publicArtwork.matchEntire(path)?.destructured ?: return null
    val preview = when (size) {
        "w342" -> "w185"
        "w780", "w1280" -> "w300"
        else -> return null
    }
    return "/api/img/$preview/$file"
}

internal fun displayArtworkPath(path: String, width: Int, height: Int): String {
    val (size, file) = publicArtwork.matchEntire(path)?.destructured ?: return path
    // Account for ContentScale.Crop on portrait posters and landscape backdrops.
    val displaySize = when (size) {
        "w342" -> if (width <= 185 && height <= 277) "w185" else size
        "w780", "w1280" -> when {
            width <= 300 && height <= 168 -> "w300"
            width <= 780 && height <= 438 -> "w780"
            else -> size
        }
        else -> size
    }
    return if (displaySize == size) path else "/api/img/$displaySize/$file"
}

/** One instance per normalized Torsher server. The WebView owns login and session renewal. */
class NativeCatalog internal constructor(
    val base: String,
    private val jsonLoader: (suspend (URI) -> JSONObject)? = null,
    private val renewHomeSession: suspend () -> Boolean = { false },
    private val onHomeSessionExpired: () -> Unit = {},
    private val languageOverride: String? = null,
    private val cookieFor: (String) -> String? = { CookieManager.getInstance().getCookie(it) }
) {
    private fun encode(value: String) = URLEncoder.encode(value,"UTF-8").replace("+","%20")
    class Failure(val status: Int) : IOException("Torsher HTTP $status") {
        val sessionChanged get() = status == 401 || status == 403 || status == 409
    }

    private val root = URI(base.trimEnd('/') + "/").also {
        require(it.scheme in setOf("http", "https") && !it.host.isNullOrEmpty())
        require(it.rawUserInfo == null && it.rawQuery == null && it.rawFragment == null)
    }
    private val epoch = AtomicLong()
    @Volatile private var guestRoute = false
    private val imageSlots = Semaphore(3)
    // Same URL waits for the first decoder. A fixed number of locks bounds memory.
    private val imageLocks = Array(32) { Mutex() }
    private val artwork = object : LruCache<String, Bitmap>(16 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap) = value.allocationByteCount
    }
    internal data class Viewer(
        val id: String, val language: String, val epoch: Long, val guest: Boolean = false,
        val ageLimit: Int? = null, val name: String = "",
    )
    internal class Home(val viewer: Viewer, val payload: JSONObject) {
        val extras = HomeCollections()
        // Keep only the visible hero fields for the lifetime of this profile's home page.
        var hero: Hero? = null
    }
    internal data class Hero(val id: String, val picture: String, val overview: String)
    private data class CachedHome(val page: Home, val expires: Long)
    private val homes = mutableMapOf<String, CachedHome>()
    private val homeRefreshes = mutableMapOf<String, Long>()
    private data class CachedFeed(val viewer: Viewer, val rows: List<DiscoveryShelf>, val expires: Long)
    private val feedLock = Mutex()
    private var feed: CachedFeed? = null
    private var rowVersion = 0L

    internal suspend fun suggestions(active: Viewer): List<DiscoveryShelf> = feedLock.withLock {
        val revision = synchronized(this) {
            checkEpoch(active.epoch)
            feed?.takeIf { it.viewer == active && it.expires > System.nanoTime() }?.let { return it.rows }
            rowVersion
        }
        val result = buildFeed(active)
        synchronized(this) {
            checkEpoch(active.epoch)
            if (revision != rowVersion) throw CancellationException("Playback changed")
            feed = CachedFeed(active, result, System.nanoTime() + 60_000_000_000L)
        }
        result
    }

    @Synchronized
    internal fun invalidateHome(mode: String) {
        homes.remove(mode)
        homeRefreshes[mode] = (homeRefreshes[mode] ?: 0L) + 1
    }

    /** Playback changes resume positions but does not invalidate artwork. */
    @Synchronized
    fun invalidateRows() {
        rowVersion++
        feed = null
        homes.clear()
    }

    /** Invalidate pending responses and drop per-viewer memory on a session change. */
    @Synchronized
    fun clear() {
        epoch.incrementAndGet()
        guestRoute = false
        feed = null
        homes.clear()
        artwork.evictAll()
    }

    internal fun checkEpoch(version: Long) {
        if (version != epoch.get()) throw CancellationException("Viewer changed")
    }

    private fun portOf(uri: URI): Int = when {
        uri.port >= 0 -> uri.port
        uri.scheme.equals("https", true) -> 443
        else -> 80
    }

    private fun resolve(path: String): URI {
        require(path.isNotBlank() && !path.startsWith("//") && '\\' !in path)
        val uri = root.resolve(path)
        require(uri.scheme.equals(root.scheme, true) && uri.host.equals(root.host, true))
        require(portOf(uri) == portOf(root) && uri.rawUserInfo == null && uri.rawFragment == null)
        return uri
    }

    private fun apiUri(path: String, params: Map<String, String> = emptyMap()): URI {
        require(path.startsWith("/api/") && '?' !in path && '#' !in path)
        val query = params.entries.joinToString("&") { (k, v) -> encode(k) + "=" + encode(v) }
        val uri = resolve(path.drop(1) + if (query.isEmpty()) "" else "?$query")
        require(uri.rawPath.startsWith(root.rawPath + "api/"))
        return uri
    }

    // Only the validated URL receives its own WebView cookies, never a redirect target.
    private suspend fun request(
        uri: URI, version: Long, imagePath: String? = null, method: String = "GET", body: ByteArray? = null,
    ): ByteArray {
        val image = imagePath != null
        val anonymous = imagePath != null && publicArtwork.matches(imagePath)
        val cache = anonymous && ArtworkCache.enabled()
        val url = uri.toASCIIString()
        val connection = uri.toURL().openConnection() as HttpURLConnection
        val limit = if (image) 6 * 1024 * 1024 else 4 * 1024 * 1024
        try {
            connection.instanceFollowRedirects = false
            connection.requestMethod = method
            connection.useCaches = cache
            connection.connectTimeout = 5_000
            connection.readTimeout = if (image) 10_000 else 15_000
            connection.setRequestProperty("Accept", if (image) "image/*" else "application/json")
            if (!anonymous) {
                val cookie = cookieFor(url)?.takeIf { it.isNotBlank() }
                if (method != "GET" && cookie == null) throw Failure(401)
                if (cookie != null) connection.setRequestProperty("Cookie", cookie)
            }
            currentCoroutineContext().ensureActive()
            checkEpoch(version)
            if (body != null) {
                connection.doOutput = true
                connection.setRequestProperty("Content-Type", "application/json; charset=utf-8")
                // Stream a known length. HttpURLConnection must not buffer and replay a mutation.
                connection.setFixedLengthStreamingMode(body.size)
                connection.outputStream.use { stream ->
                    currentCoroutineContext().ensureActive()
                    checkEpoch(version)
                    stream.write(body)
                }
            }
            val status = connection.responseCode
            if (status !in 200..299) throw Failure(status)
            if (method == "DELETE") {
                if (status != 204) throw Failure(status)
                return ByteArray(0)
            }
            if (connection.contentLengthLong > limit) throw IOException("Response too large")
            return connection.inputStream.use { input ->
                val output = ByteArrayOutputStream()
                val buffer = ByteArray(16384)
                while (true) {
                    currentCoroutineContext().ensureActive()
                    val count = input.read(buffer)
                    if (count < 0) break
                    if (output.size() + count > limit) throw IOException("Response too large")
                    output.write(buffer, 0, count)
                }
                output.toByteArray()
            }
        } finally {
            connection.disconnect()
        }
    }

    suspend fun get(path: String, params: Map<String, String> = emptyMap()): JSONObject {
        val version = epoch.get()
        return withContext(Dispatchers.IO) {
            checkEpoch(version)
            val uri = apiUri(path, params)
            val result = jsonLoader?.invoke(uri) ?: JSONObject(request(uri, version).toString(Charsets.UTF_8))
            checkEpoch(version)
            val expected = params["expectedProfileId"]
            if (expected != null && result.has("profileId") && result.opt("profileId") != expected) {
                throw Failure(409)
            }
            result
        }
    }

    // Owner-only profile imports. Native clients use the session cookie without browser fetch metadata.
    // Torsher may already have accepted a command when the connection drops. Never replay it here.
    internal suspend fun post(path: String, body: JSONObject): JSONObject {
        require(Regex("$IMPORT_PATH|$IMPORT_JOB/apply").matches(path))
        val version = epoch.get()
        return withContext(Dispatchers.IO) {
            val encoded = body.toString().toByteArray(Charsets.UTF_8)
            require(encoded.size <= MAX_IMPORT_JSON)
            val bytes = request(apiUri(path), version, method = "POST", body = encoded)
            val result = JSONObject(bytes.toString(Charsets.UTF_8))
            checkEpoch(version)
            result
        }
    }

    internal suspend fun delete(path: String) {
        require(Regex(IMPORT_JOB).matches(path))
        val version = epoch.get()
        withContext(Dispatchers.IO) {
            request(apiUri(path), version, method = "DELETE")
            checkEpoch(version)
        }
    }

    internal fun useGuestRoute() { guestRoute = true }

    internal suspend fun viewer(keepGuest: Boolean = false): Viewer {
        val version = epoch.get()
        // Remember the successful route only. Every check still fetches the actual profile.
        var guest = guestRoute
        suspend fun load() = get(if (guest) "/api/guests/me" else "/api/profiles")
        val result = try {
            load()
        } catch (e: Failure) {
            if ((keepGuest && guest) || e.status !in listOf(401, 403, 404)) throw e
            checkEpoch(version)
            guest = !guest
            try {
                load()
            } catch (other: Failure) {
                // A server without the alternate route can return 403 or 404 for this probe.
                if (keepGuest && other.status in listOf(401, 403, 404)) throw e
                throw other
            }
        }
        if (guest) {
            val profile = result.optJSONObject("profile") ?: throw Failure(403)
            val id = result.opt("profileId") as? String
            if (id.isNullOrBlank() || id != profile.opt("id")) throw Failure(409)
            return snapshot(profile, version, guest = true)
        }
        val id = result.opt("currentId") as? String
        if (result.opt("selected") != true || id.isNullOrBlank()) throw Failure(403)
        val items = result.optJSONArray("items") ?: throw Failure(403)
        val current = (0 until items.length()).firstNotNullOfOrNull { index ->
            items.optJSONObject(index)?.takeIf { it.opt("id") == id }
        } ?: throw Failure(409)
        return snapshot(current, version, guest = false)
    }

    @Synchronized
    private fun snapshot(current: JSONObject, version: Long, guest: Boolean): Viewer {
        val locale = current.optString("language").replace('_', '-')
        val fallback = when (Locale.getDefault().language) {
            "ru" -> "ru-RU"
            "zh" -> "zh-CN"
            else -> "en-US"
        }
        checkEpoch(version)
        val ageLimit = if (current.isNull("ageLimit")) null else current.getInt("ageLimit")
        guestRoute = guest
        return Viewer(current.getString("id"), languageOverride ?: locale.takeIf { it.matches(Regex("[a-z]{2}-[A-Z]{2}")) } ?: fallback,
            version, guest, ageLimit, (current.opt("name") as? String).orEmpty())
    }

    internal suspend fun home(mode: String, reads: MineReads = MineReads(), fresh: Boolean = false): Home {
        require(mode in setOf("all", "movies", "series", "library"))
        val version = epoch.get()
        val revision = synchronized(this) {
            checkEpoch(version)
            if (fresh) invalidateHome(mode)
            homeRefreshes[mode] to rowVersion
        }
        fun checkRevision() {
            checkEpoch(version)
            if (revision.first != homeRefreshes[mode] || revision.second != rowVersion) {
                throw CancellationException("Home rows invalidated")
            }
        }
        suspend fun load(bypassCache: Boolean): Home {
            val active = reads.read { checkEpoch(version); viewer(keepGuest = true) }
            synchronized(this) {
                checkRevision()
                if (!bypassCache) homes[mode]?.takeIf {
                    it.page.viewer == active && it.expires > SystemClock.elapsedRealtime()
                }?.let { return it.page }
            }
            // /home validates this pair before returning personal rows. It need not echo the ID.
            val params = mapOf(
                "mode" to mode, "language" to active.language,
                "personalContinue" to "1", "expectedProfileId" to active.id,
            )
            val payload = reads.read {
                checkEpoch(version)
                get("/api/home", params)
            }
            payload.getJSONArray("rows")
            if (bypassCache && reads.read { checkEpoch(version); viewer(keepGuest = true) } != active) throw Failure(409)
            currentCoroutineContext().ensureActive()
            val page = Home(active, payload)
            synchronized(this) {
                checkRevision()
                if (payload.isNull("catalogError")) {
                    homes[mode] = CachedHome(page, SystemClock.elapsedRealtime() + 30_000)
                }
            }
            return page
        }
        try {
            return load(fresh)
        } catch (e: Failure) {
            // Re-read the selected viewer once after a conflict or owner session renewal.
            synchronized(this) { checkRevision() }
            if (e.status == 409) return load(bypassCache = true)
            if (e.status != 401) throw e
            val expired = if (!guestRoute && renewHomeSession()) {
                try {
                    return load(bypassCache = true)
                } catch (retry: Failure) {
                    if (retry.status != 401) throw retry
                    retry
                }
            } else e
            currentCoroutineContext().ensureActive()
            synchronized(this) { checkRevision() }
            onHomeSessionExpired()
            throw expired
        }
    }

    suspend fun search(query: String): List<JSONObject> {
        val text = query.trim()
        if (text.isEmpty()) return emptyList()
        return grid(query = text).items
    }

    internal data class GridPage(val viewer: Viewer, val items: List<JSONObject>, val pages: Int)

    /** A null query opens the catalog. An empty search shows trending titles. */
    internal suspend fun grid(
        query: String?, type: String = "movies", page: Int = 1, previous: Viewer? = null,
        reads: MineReads = MineReads(), genre: String? = null,
    ): GridPage {
        val version = previous?.epoch ?: epoch.get()
        val active = previous ?: reads.read { checkEpoch(version); viewer() }
        val language = mapOf("language" to active.language)
        val response = reads.read {
            checkEpoch(version)
            when {
                query == null -> get("/api/catalog/discover", buildMap {
                    putAll(language)
                    put("type", type)
                    put("sort", "popularity")
                    put("page", page.toString())
                    if (genre != null) put("genre", genre)
                })
                query.isEmpty() -> get("/api/catalog/trending", language)
                else -> get("/api/catalog/search", language + ("query" to query))
            }
        }
        val items = response.getJSONArray("items")
        // These endpoints apply age filters and own ratings but ignore expectedProfileId.
        if (response.has("profileId") && response.opt("profileId") != active.id) throw Failure(409)
        if (reads.read { checkEpoch(version); viewer() } != active) throw Failure(409)
        checkEpoch(version)
        return GridPage(active, (0 until items.length()).mapNotNull { items.optJSONObject(it) },
            response.optInt("totalPages", 1).coerceIn(1, 500))
    }

    // Details and extras belong to one user action. Keep the snapshot local
    // to that action so a new screen still checks the current session.
    internal suspend fun title(id: String, active: Viewer, extras: Boolean = false): JSONObject {
        require(id.isNotBlank() && id != "." && id != "..")
        checkEpoch(active.epoch)
        val path = "/api/catalog/titles/" + encode(id).replace("%3A", ":") + if (extras) "/extras" else ""
        val response = get(path, mapOf("language" to active.language))
        checkEpoch(active.epoch)
        return response
    }

    internal fun cachedImage(path: String): Bitmap? = artwork.get(path)

    internal suspend fun imageForDisplay(path: String, displayPath: String): Bitmap? {
        val version = epoch.get()
        cachedImage(displayPath)?.let { return it }
        cachedImage(path)?.let { return it }
        image(displayPath, version)?.let { return it }
        val fallback = if (displayPath != path) path else previewPath(path)
        return fallback?.let { image(it, version) }
    }

    suspend fun image(path: String): Bitmap? = image(path, epoch.get())

    private suspend fun image(path: String, version: Long): Bitmap? {
        if (path.isBlank()) return null
        currentCoroutineContext().ensureActive()
        checkEpoch(version)
        artwork.get(path)?.let { return it }
        return imageLocks[path.hashCode().and(imageLocks.lastIndex)].withLock {
            checkEpoch(version)
            artwork.get(path) ?: decodeImage(path, version)
        }
    }

    private suspend fun decodeImage(path: String, version: Long): Bitmap? =
        imageSlots.withPermit {
            withContext(Dispatchers.IO) {
                checkEpoch(version)
                artwork.get(path)?.let { return@withContext it }
                try {
                    val bytes = request(resolve(path), version, imagePath = path)
                    val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
                    if (options.outWidth !in 1..32768 || options.outHeight !in 1..32768) {
                        return@withContext null
                    }
                    options.inJustDecodeBounds = false
                    options.inSampleSize = 1
                    while (maxOf(options.outWidth, options.outHeight) / options.inSampleSize > 1024) {
                        options.inSampleSize *= 2
                    }
                    currentCoroutineContext().ensureActive()
                    val bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
                        ?: return@withContext null
                    synchronized(this@NativeCatalog) {
                        checkEpoch(version)
                        if (publicArtwork.matches(path)) artwork.put(path, bitmap)
                    }
                    bitmap
                } catch (e: CancellationException) {
                    throw e
                } catch (_: IOException) {
                    null
                } catch (_: IllegalArgumentException) {
                    null
                }
            }
        }
}
