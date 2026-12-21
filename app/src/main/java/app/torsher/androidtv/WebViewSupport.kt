package app.torsher.androidtv

import android.webkit.CookieManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

// CookieManager belongs to the WebView process. Its blocking disk flush must outlive
// an Activity that is finishing without holding up a transition or the next frame.
private val cookieWrites = CoroutineScope(SupervisorJob() + Dispatchers.IO.limitedParallelism(1))

internal fun flushSessionCookies() {
    val manager = CookieManager.getInstance()
    cookieWrites.launch { manager.flush() }
}

/** Минимальный Chromium витрины (webOS 5): ниже сборка не рассчитана */
const val MIN_WEBVIEW_MAJOR = 68

/**
 * Устарел ли WebView по `versionName` пакета (`120.0.6099.230`). Неизвестную
 * версию устаревшей не считаем: проверка — подсказка, а не запрет.
 */
fun isWebViewOutdated(versionName: String?): Boolean {
    val major = versionName?.substringBefore('.')?.toIntOrNull() ?: return false
    return major < MIN_WEBVIEW_MAJOR
}
