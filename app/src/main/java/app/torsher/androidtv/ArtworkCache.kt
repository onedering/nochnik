package app.torsher.androidtv

import android.content.Context
import android.net.http.HttpResponseCache
import java.io.File
import java.io.IOException
import java.net.CookieHandler
import java.net.ResponseCache
import java.net.URI

internal object ArtworkCache {
    private const val MAX_BYTES = 64L * 1024 * 1024
    @Volatile private var disk: Lazy<ResponseCache?>? = null

    /** Call before creating any health-check or Media3 connections. */
    @Synchronized
    fun install(context: Context) {
        if (disk != null) return
        val app = context.applicationContext
        disk = optInCache {
            HttpResponseCache.install(File(app.cacheDir, "public-artwork"), MAX_BYTES)
        }
    }

    // Called on Dispatchers.IO before opening a public image connection.
    fun enabled(): Boolean = disk?.value?.let {
        it === ResponseCache.getDefault() && CookieHandler.getDefault() == null
    } == true

    internal fun optInCache(install: () -> Unit): Lazy<ResponseCache?> {
        // HttpResponseCache is process-wide. Set URLConnection's shared default
        // without connecting, before any stream or private request can inherit it.
        val ready = optional {
            if (ResponseCache.getDefault() != null) return@optional false
            URI("file:/").toURL().openConnection().defaultUseCaches = false
            true
        }
        if (ready != true) return lazyOf(null)
        return lazy {
            optional {
                // A protocol-specific default may override the shared setting.
                // Creating these probes never connects them.
                for (scheme in listOf("http", "https")) {
                    if (URI("$scheme://localhost/").toURL().openConnection().useCaches) return@optional null
                }
                if (ResponseCache.getDefault() != null) return@optional null
                install()
                ResponseCache.getDefault()
            }
        }
    }

    private inline fun <T> optional(block: () -> T): T? = try {
        block()
    } catch (_: IOException) {
        null
    } catch (_: SecurityException) {
        null
    }
}
