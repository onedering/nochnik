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

// Only rewrite public sizes supported by Torsher's /api/img route. Never alter signed URLs.
private val thumbnail = Regex("""^(/api/img/)(w342|w780|w1280)(/[\w-]+\.(?:jpg|jpeg|webp|png))$""")
internal fun previewPath(path: String): String? {
    val (_, size, file) = thumbnail.matchEntire(path)?.destructured ?: return null
    return "/api/img/" + (if (size == "w342") "w185" else "w300") + file
}

/** One instance per normalized Torsher server. The WebView owns login and session renewal. */
class NativeCatalog internal constructor(
    val base: String,
    private val jsonLoader: (suspend (URI) -> JSONObject)? = null,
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
    private val imageSlots = Semaphore(3)
    // Same URL waits for the first decoder. A fixed number of locks bounds memory.
    private val imageLocks = Array(32) { Mutex() }
    private val artwork = object : LruCache<String, Bitmap>(16 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap) = value.allocationByteCount
    }
    internal data class Viewer(val id: String, val language: String, val epoch: Long)
    internal data class Home(val viewer: Viewer, val payload: JSONObject)
    private data class CachedHome(val page: Home, val expires: Long)
    private val homes = mutableMapOf<String, CachedHome>()
    private var rowVersion = 0L

    /** Playback changes resume positions but does not invalidate artwork. */
    @Synchronized
    fun invalidateRows() {
        rowVersion++
        homes.clear()
    }

    /** Invalidate pending responses and drop per-viewer memory on a session change. */
    @Synchronized
    fun clear() {
        epoch.incrementAndGet()
        homes.clear()
        artwork.evictAll()
    }

    private fun checkEpoch(version: Long) {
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

    // Only the validated URL receives its own WebView cookies, never a redirect target.
    private suspend fun read(uri: URI, image: Boolean): ByteArray {
        val url = uri.toASCIIString()
        val connection = uri.toURL().openConnection() as HttpURLConnection
        val limit = if (image) 6 * 1024 * 1024 else 4 * 1024 * 1024
        try {
            connection.instanceFollowRedirects = false
            connection.useCaches = false
            connection.connectTimeout = 5_000
            connection.readTimeout = if (image) 10_000 else 15_000
            connection.setRequestProperty("Accept", if (image) "image/*" else "application/json")
            cookieFor(url)?.takeIf { it.isNotBlank() }?.let {
                connection.setRequestProperty("Cookie", it)
            }
            val status = connection.responseCode
            if (status !in 200..299) throw Failure(status)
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

    suspend fun get(path: String, params: Map<String, String> = emptyMap()): JSONObject =
        withContext(Dispatchers.IO) {
            val version = epoch.get()
            require(path.startsWith("/api/") && '?' !in path && '#' !in path)
            val query = params.entries.joinToString("&") { (k, v) -> encode(k) + "=" + encode(v) }
            val uri = resolve(path.drop(1) + if (query.isEmpty()) "" else "?$query")
            require(uri.rawPath.startsWith(root.rawPath + "api/"))
            val result = jsonLoader?.invoke(uri) ?: JSONObject(read(uri, false).toString(Charsets.UTF_8))
            val expected = params["expectedProfileId"]
            if (expected != null && result.has("profileId") && result.optString("profileId") != expected) {
                throw Failure(409)
            }
            checkEpoch(version)
            result
        }

    internal suspend fun viewer(): Viewer {
        val version = epoch.get()
        val profiles = get("/api/profiles")
        val id = profiles.optString("currentId")
        if (!profiles.optBoolean("selected") || id.isBlank() || profiles.isNull("currentId")) throw Failure(403)
        val items = profiles.optJSONArray("items") ?: throw Failure(403)
        val current = (0 until items.length()).firstNotNullOfOrNull { index ->
            items.optJSONObject(index)?.takeIf { it.optString("id") == id }
        } ?: throw Failure(409)
        val locale = current.optString("language").replace('_', '-')
        val fallback = when (Locale.getDefault().language) {
            "ru" -> "ru-RU"
            "zh" -> "zh-CN"
            else -> "en-US"
        }
        checkEpoch(version)
        return Viewer(id, locale.takeIf { it.matches(Regex("[a-z]{2}-[A-Z]{2}")) } ?: fallback, version)
    }

    internal suspend fun home(mode: String): Home {
        require(mode in setOf("all", "movies", "series", "library"))
        val version = epoch.get()
        val active = viewer()
        val revision = synchronized(this) {
            checkEpoch(version)
            homes[mode]?.takeIf {
                it.page.viewer == active && it.expires > SystemClock.elapsedRealtime()
            }?.let { return it.page }
            rowVersion
        }
        val payload = get("/api/home", mapOf(
            "mode" to mode, "language" to active.language,
            "personalContinue" to "1", "expectedProfileId" to active.id,
        ))
        val page = Home(active, payload)
        synchronized(this) {
            checkEpoch(version)
            if (revision != rowVersion) throw CancellationException("Playback changed")
            if (payload.optJSONArray("rows") != null && payload.isNull("catalogError")) {
                homes[mode] = CachedHome(page, SystemClock.elapsedRealtime() + 30_000)
            }
        }
        return page
    }

    suspend fun search(query: String): List<JSONObject> {
        val text = query.trim()
        if (text.isEmpty()) return emptyList()
        val version = epoch.get()
        val response = get("/api/catalog/search", mapOf("query" to text, "language" to viewer().language))
        checkEpoch(version)
        val items = response.getJSONArray("items")
        return (0 until items.length()).mapNotNull { items.optJSONObject(it) }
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

    suspend fun image(path: String): Bitmap? {
        if (path.isBlank()) return null
        val version = epoch.get()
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
                    val bytes = read(resolve(path), true)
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
                        artwork.put(path, bitmap)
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
