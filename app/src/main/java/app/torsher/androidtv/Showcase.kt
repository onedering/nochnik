package app.torsher.androidtv

import androidx.core.net.toUri
import androidx.compose.ui.graphics.toArgb

import android.annotation.SuppressLint
import androidx.activity.ComponentActivity
import android.graphics.Color
import android.net.Uri
import android.view.KeyEvent
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.webkit.JavaScriptReplyProxy
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import java.net.URI
import java.net.SocketException
import java.net.SocketTimeoutException
import kotlin.coroutines.resume
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject

internal fun hasOwnerRefreshCookie(header: String?): Boolean {
    val names = header.orEmpty().split(';').map { it.trim().substringBefore('=') }
    return names.count { it.endsWith("_refresh_token") } == 1 &&
        names.none { it.endsWith("_guest") || it.endsWith("_device_token") }
}

/**
 * Витрина сервера в WebView: переход верхнего уровня на origin сервера,
 * как у обёртки webOS. Мост виден только страницам этого origin — iframe
 * трейлеров и чужие страницы его не получают.
 */
class Showcase(
    context: ComponentActivity,
    private val base: String,
    version: String,
    deviceProfile: JSONObject,
    private val events: Events,
    private val tv: Boolean = false,
) {
    interface Events {
        fun onMessage(message: ShowcaseMessage)

        /** Главная страница не загрузилась: сервер пропал или сменил адрес */
        fun onLoadFailed()

        /** Началась новая страница: прежняя больше не управляет плеером */
        fun onRoute(route: String)
        fun onTouchReady(source: Showcase)
        fun onPageStarted()

        /** Процесс рендера WebView завершился: этот WebView больше не жилец */
        fun onRenderProcessGone()
    }

    val view = WebView(context)
    internal val cookies = TouchAccounts(context, base).attach(view)
    private val trailers = TrailerLaunch(context)

    fun openTrailer(): Boolean {
        val uri = view.url?.toUri() ?: return false
        if (!view.isShown || !isServerPage(uri) || inPanel) return false
        val title = trailerRoute(uri.encodedFragment) ?: return false
        trailers.open(title) { view.isShown && view.url == uri.toString() }
        return true
    }

    private fun asset(name: String) = view.context.assets.open(name).bufferedReader().use { it.readText() }
    private val touchScript = if (tv) asset("recovery.js") else listOf("touch.js", "discover.js", "navigation.js", "shelf.js", "covers.js", "stats.js", "recovery.js", "player.js", "sheet.js")
        .joinToString("\n") { asset(it) }
        .replace("\"/*MOBILE_CSS*/\"", JSONObject.quote(
            listOf("mobile.css", "pixel.css", "appearance.css").joinToString("\n", transform = ::asset)
        ))
        .let { script -> "((ttText) => {\n$script\n})(${webLabels(view.context)});" }
    private val origin = originOf(base)
    private var reply: JavaScriptReplyProxy? = null
    private val sessionRenewal = Mutex()
    private var destroyed = false

    init {
        // DevTools через chrome://inspect — только в отладочной сборке
        WebView.setWebContentsDebuggingEnabled(BuildConfig.DEBUG)
        view.settings.apply {
            configureServerPage()
            cacheMode = android.webkit.WebSettings.LOAD_DEFAULT
            // Compose will render Home. Its hidden TV counterpart must not queue the
            // same posters ahead of the router's profile check on slow connections.
            blockNetworkImage = !tv
            // Плеер стартует сам после выбора файла, без отдельного жеста
            mediaPlaybackRequiresUserGesture = false
        }
        view.setBackgroundColor(Palette.bg.toArgb())
        view.isFocusable = true
        view.isFocusableInTouchMode = true
        view.webViewClient = Client()
        // Медиакнопки WebView в страницу не передаёт: они уходят витрине через
        // мост. Back так не ловим — его разбирает OnBackPressedDispatcher
        view.setOnKeyListener { _, keyCode, event ->
            val showcaseKey = showcaseKeyCode(keyCode)
            if (showcaseKey == null || keyCode == KeyEvent.KEYCODE_BACK || !connected) {
                false
            } else {
                if (event.action == KeyEvent.ACTION_DOWN) sendKey(showcaseKey)
                true
            }
        }

        if (WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) {
            WebViewCompat.addDocumentStartJavaScript(view, documentStartScript(version, deviceProfile), setOf(origin))
            if (!tv) WebViewCompat.addDocumentStartJavaScript(view, asset("covers.js"), setOf(origin))
            WebViewCompat.addDocumentStartJavaScript(view, asset("recovery.js"), setOf(origin))
        }
        if (WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_LISTENER)) {
            WebViewCompat.addWebMessageListener(view, BRIDGE_OBJECT, setOf(origin)) { _, message, _, isMainFrame, replyProxy ->
                val parsed = message.data?.let(::parseShowcaseMessage)
                if (!destroyed && isMainFrame && parsed != null) {
                    if (parsed == ShowcaseMessage.Ready) reply = replyProxy
                    events.onMessage(parsed)
                }
            }
        }
    }

    fun load() {
        view.post { view.requestFocus() }
        view.loadUrl(showcaseUrl(base, tv))
    }

    fun deferImages(defer: Boolean) {
        if (view.settings.blockNetworkImage != defer) view.settings.blockNetworkImage = defer
    }

    /** Подключила ли текущая страница мост: клавиши уходят ей событиями */
    val connected get() = reply != null

    /** Клавиша для витрины; `false` — мост не подключён */
    fun sendKey(keyCode: Int): Boolean = send(ShellEvent.key(keyCode))

    /** Сообщение витрине; `false` — мост не подключён */
    // reply появляется только из слушателя, а его без WEB_MESSAGE_LISTENER нет
    @SuppressLint("RequiresFeature")
    fun send(message: String): Boolean {
        val bridge = reply ?: return false
        bridge.postMessage(message)
        return true
    }

    /** Под нативным видео WebView прозрачный: кадр виден сквозь страницу */
    fun setTransparent(transparent: Boolean) {
        view.setBackgroundColor(if (transparent) Color.TRANSPARENT else Palette.bg.toArgb())
    }

    val inPanel get() = view.url?.let { allowsPanelUrl(base, it) } == true

    private val themeScript get() =
        "document.documentElement.classList.toggle('tt-light', ${TouchTheme.isLight});"

    fun applyTheme(playing: Boolean) {
        setTransparent(playing)
        if (view.url?.toUri()?.let(::isServerPage) == true && !inPanel) {
            view.evaluateJavascript(themeScript, null)
        }
    }

    /**
     * Back пульта. С мостом его разбирает витрина, как 461 на webOS; без
     * моста (панель, старый сервер) — история WebView. `false` — назад некуда.
     */
    fun back(): Boolean {
        if (sendKey(showcaseKeyCode(KeyEvent.KEYCODE_BACK)!!)) return true
        if (view.canGoBack()) {
            view.goBack()
            return true
        }
        return false
    }

    fun pause() {
        trailers.cancel()
        view.onPause()
    }

    fun resume() {
        view.onResume()
        if (view.isShown && view.isAttachedToWindow) {
            view.postInvalidateOnAnimation()
            view.postVisualStateCallback(0L, object : WebView.VisualStateCallback() {
                override fun onComplete(requestId: Long) {
                    if (view.isShown && view.isAttachedToWindow) view.invalidate()
                }
            })
        }
        view.evaluateJavascript("window.touchResume && window.touchResume()", null)
    }

    internal suspend fun renewHomeSession(): Boolean = withContext(Dispatchers.Main.immediate) {
        sessionRenewal.withLock {
            if (tv) return@withLock false
            if (destroyed) throw CancellationException("Showcase closed")
            val page = view.url ?: throw CancellationException("Showcase closed")
            val root = URI("$base/")
            val current = serverPage(base, page) ?: throw CancellationException("Showcase navigated")
            if (current.rawPath != root.rawPath || current.fragment?.substringBefore('?') in
                setOf("/connect", "/profiles", "/guest/login")) throw CancellationException("Showcase navigated")
            val refreshUrl = root.resolve("api/auth/refresh").toASCIIString()
            val owner = withContext(Dispatchers.IO) {
                hasOwnerRefreshCookie(cookies.getCookie(refreshUrl))
            }
            if (destroyed || view.url != page) throw CancellationException("Showcase navigated")
            if (!owner) return@withLock false

            // WebView owns the HttpOnly cookies. Probe first in case it already renewed the owner session.
            val start = """
                (() => {
                    const refresh = new URL(${JSONObject.quote(refreshUrl)});
                    if (location.origin !== refresh.origin || location.pathname !== ${JSONObject.quote(root.rawPath)} ||
                        ['/connect', '/profiles', '/guest/login'].includes(location.hash.slice(1).split('?')[0])) return false;
                    const controller = new AbortController();
                    const state = window.touchHomeSessionRenewal = {controller, result: null};
                    const timer = setTimeout(() => controller.abort(), 6000);
                    const options = {credentials: 'same-origin', cache: 'no-store', redirect: 'error', signal: controller.signal};
                    fetch(${JSONObject.quote(root.resolve("api/profiles").toASCIIString())}, options).then(response =>
                        response.status === 401 ? fetch(refresh, {...options, method: 'POST'}) : response
                    ).then(response => state.result = response.status, () => state.result = 0)
                        .finally(() => clearTimeout(timer));
                    return true;
                })()
            """.trimIndent()
            val status = try {
                withTimeoutOrNull(7_000) {
                    if (evaluate(start) != "true") throw CancellationException("Showcase navigated")
                    while (!destroyed && view.url == page) {
                        evaluate("window.touchHomeSessionRenewal && window.touchHomeSessionRenewal.result")
                            ?.toIntOrNull()?.let { return@withTimeoutOrNull it }
                        delay(125)
                    }
                    throw CancellationException("Showcase navigated")
                } ?: throw SocketTimeoutException("Session check timed out")
            } finally {
                if (!destroyed && view.url == page) view.evaluateJavascript(
                    "window.touchHomeSessionRenewal && window.touchHomeSessionRenewal.controller.abort()", null,
                )
            }
            when (status) {
                in 200..299 -> true
                401 -> false
                0 -> throw SocketException("Session check interrupted")
                else -> throw NativeCatalog.Failure(status)
            }
        }
    }

    internal fun recheckExpiredSession() {
        // Let the stock guard choose the login route for the current viewer.
        view.evaluateJavascript(
            "if (window.touchNavigate && !window.touchCheckingSession) {" +
                "window.touchCheckingSession = true;" +
                "window.touchNavigate('/connect').finally(() => window.touchCheckingSession = false);" +
                "}", null,
        )
    }

    private suspend fun evaluate(script: String): String? = suspendCancellableCoroutine { result ->
        view.evaluateJavascript(script) { result.resume(it) }
    }

    fun destroy() {
        destroyed = true
        flushSessionCookies(cookies)
        trailers.cancel()
        view.destroy()
    }

    private fun isServerPage(url: Uri) = serverPage(base, url.toString()) != null

    private inner class Client : WebViewClient() {
        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
            if (request.url.toString() == TRAILER_LINK) {
                if (request.isForMainFrame && request.hasGesture()) openTrailer()
                return true
            }
            // Браузера на ТВ нет: чужие страницы не открываем вовсе
            return !isServerPage(request.url)
        }

        override fun onPageStarted(view: WebView, url: String, favicon: android.graphics.Bitmap?) {
            // Новая страница — новый документ: мост подключится заново, когда она пришлёт ready
            reply = null
            events.onPageStarted()
        }

        override fun doUpdateVisitedHistory(view: WebView, url: String, isReload: Boolean) {
            if (isServerPage(url.toUri())) events.onRoute(url.substringAfter('#', "/"))
        }

        override fun onPageFinished(view: WebView, url: String) {
            // Клавиши пульта получает только WebView в фокусе: до прикрепления к
            // окну requestFocus не срабатывает, поэтому просим его после загрузки
            if (!view.hasFocus()) view.requestFocus()
            if (!isServerPage(url.toUri()) || allowsPanelUrl(base, url)) {
                deferImages(false)
                return
            }
            if (tv) {
                view.evaluateJavascript(touchScript, null)
                return
            }
            view.evaluateJavascript(touchScript + "\n;" + themeScript + "\n!!(window.touchNavigate && window.touchPick)") { ready ->
                if (ready == "true") events.onTouchReady(this@Showcase)
                else deferImages(false)
            }
        }

        override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
            events.onRenderProcessGone()
            return true
        }

        override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
            if (request.isForMainFrame) events.onLoadFailed()
        }
    }
}
