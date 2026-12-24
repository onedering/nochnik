package app.torsher.androidtv

import android.annotation.SuppressLint
import android.os.Build
import android.webkit.CookieManager
import android.webkit.WebSettings
import android.webkit.WebView
import java.net.URI
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

internal fun WebView.configureShowcaseFocus(tv: Boolean) {
    isFocusable = true
    isFocusableInTouchMode = true
    // The TV page draws focus on its controls. A second Android highlight on the
    // full-window WebView stays over the video even after the controls fade out.
    if (tv && Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
        defaultFocusHighlightEnabled = false
    }
}

// Both server UIs require JavaScript and DOM storage. Imports use the system picker.
@SuppressLint("SetJavaScriptEnabled")
internal fun WebSettings.configureServerPage() {
    allowFileAccess = false
    allowContentAccess = false
    mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) safeBrowsingEnabled = true
    javaScriptEnabled = true
    domStorageEnabled = true
}

internal fun serverPage(base: String, target: String): URI? = runCatching {
    val page = URI(target)
    // Unlike manually entered addresses, WebView destinations must already be absolute.
    if (page.scheme == null || page.host == null) return null
    val normalized = normalizeAddress(target) ?: return null
    page.normalize().takeIf { originOf(normalized) == originOf(base) }
}.getOrNull()

// CookieManager belongs to the WebView process. Its blocking disk flush must outlive
// an Activity that is finishing without holding up a transition or the next frame.
private val cookieWrites = CoroutineScope(SupervisorJob() + Dispatchers.IO.limitedParallelism(1))

internal fun flushSessionCookies(manager: CookieManager) {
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
