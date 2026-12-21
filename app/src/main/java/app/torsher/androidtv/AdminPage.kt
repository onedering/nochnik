package app.torsher.androidtv

import androidx.core.view.isVisible

import android.annotation.SuppressLint
import android.content.ActivityNotFoundException
import android.content.res.ColorStateList
import android.net.Uri
import android.view.Gravity
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Button
import android.widget.FrameLayout
import android.widget.ProgressBar
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.ui.graphics.toArgb
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import org.json.JSONObject
import java.util.UUID

/** The unmodified server UI is also a fallback if a Torsher update changes its API or selectors. */
internal fun allowsStockUrl(base: String, target: String): Boolean = runCatching {
    val url = java.net.URI(target).normalize()
    url.rawUserInfo == null && originOf(target) == originOf(base) &&
        url.rawPath.trimEnd('/') == java.net.URI(base).rawPath.trimEnd('/')
}.getOrDefault(false)

/** Both pages are isolated from the native player bridge. */
@SuppressLint("SetJavaScriptEnabled")
class AdminPage @JvmOverloads constructor(
    context: android.content.Context,
    private val stock: Boolean = false,
    private val close: () -> Unit = {},
) : FrameLayout(context), DefaultLifecycleObserver {
    private val activity = requireNotNull(context as? androidx.activity.ComponentActivity)
    private val base = ServerStore(activity).load()
    private val web = WebView(activity)
    private var disposed = false
    private var pendingFile: ValueCallback<Array<Uri>>? = null

    // A result from a closed panel must never go to another server or a later file request.
    private val picker = activity.activityResultRegistry.register(
        "admin-file-" + UUID.randomUUID(), ActivityResultContracts.OpenDocument(),
    ) { uri ->
        val trusted = !disposed && base != null && allowsPanelUrl(base, web.url.orEmpty())
        finishFile(uri?.takeIf { trusted && it.scheme == "content" })
    }

    private fun finishFile(uri: Uri?) {
        val callback = pendingFile
        pendingFile = null
        callback?.onReceiveValue(uri?.let { arrayOf(it) })
    }

    init {
        setBackgroundColor(Palette.bg.toArgb())
        val dp = resources.displayMetrics.density
        val height = (48 * dp).toInt()
        addView(web, LayoutParams(MATCH_PARENT, MATCH_PARENT).apply { topMargin = height })
        val bar = android.widget.LinearLayout(context).apply {
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(Palette.bg.toArgb())
        }
        val onest = androidx.core.content.res.ResourcesCompat.getFont(context, R.font.onest)
        bar.addView(android.widget.TextView(context).apply {
            typeface = onest
            text = context.getString(R.string.touch_back_label, context.getString(R.string.nav_profile))
            textSize = 16f
            gravity = Gravity.CENTER_VERTICAL
            setTextColor(Palette.accent.toArgb())
            setPadding((16*dp).toInt(),0,(16*dp).toInt(),0)
            isFocusable = true
            setOnClickListener { close() }
        }, WRAP_CONTENT, MATCH_PARENT)
        bar.addView(android.widget.TextView(context).apply {
            typeface = onest
            text = base?.let(::displayAddress).orEmpty()
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
            gravity = Gravity.CENTER_VERTICAL or Gravity.END
            setTextColor(Palette.muted.toArgb())
            setPadding(0,0,(16*dp).toInt(),0)
            textSize = 13f
        }, MATCH_PARENT,MATCH_PARENT)
        addView(bar, MATCH_PARENT, height)
        activity.lifecycle.addObserver(this)
        if (base != null) open(base) else post { if (!disposed) close() }
    }

    private fun open(server: String) {
        val destination = if (stock) showcaseUrl(server) else panelUrl(server)
        val line = ProgressBar(context, null, android.R.attr.progressBarStyleHorizontal).apply {
            progressTintList = ColorStateList.valueOf(Palette.accent.toArgb())
            max = 100
        }
        addView(line, LayoutParams(MATCH_PARENT, (2 * resources.displayMetrics.density).toInt(), Gravity.TOP))
        val retry = Button(context).apply {
            setText(R.string.touch_reload)
            isAllCaps = false
            backgroundTintList = ColorStateList.valueOf(Palette.accentFill.toArgb())
            setTextColor(Palette.accentInk.toArgb())
            visibility = GONE
            setOnClickListener {
                visibility = GONE
                web.visibility = VISIBLE
                web.loadUrl(destination)
            }
        }
        addView(retry, LayoutParams(WRAP_CONTENT, WRAP_CONTENT, Gravity.CENTER))

        // Keep panel login separate from the showcase's player bridge.
        web.setBackgroundColor(Palette.bg.toArgb())
        web.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            allowFileAccess = false
            allowContentAccess = false
        }
        web.webChromeClient = object : WebChromeClient() {
            override fun onProgressChanged(view: WebView, newProgress: Int) {
                line.progress = newProgress
                line.isVisible = newProgress in 1..99 && view.isVisible
            }

            override fun onShowFileChooser(
                view: WebView, callback: ValueCallback<Array<Uri>>, params: FileChooserParams,
            ): Boolean {
                if (stock || disposed || pendingFile != null || !allowsPanelUrl(server, view.url.orEmpty())) return false
                pendingFile = callback
                try {
                    picker.launch(arrayOf("*/*"))
                } catch (_: ActivityNotFoundException) {
                    finishFile(null)
                }
                return true
            }
        }
        web.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest) =
                if (stock) !allowsStockUrl(server, request.url.toString())
                else !allowsPanelUrl(server, request.url.toString())

            override fun onPageFinished(view: WebView, url: String) {
                if (stock || disposed || !allowsPanelUrl(server, url)) return
                val current = view.url.orEmpty()
                if (!allowsPanelUrl(server, current)) return
                // Use the panel's own color classes without changing the server's saved preferences.
                val light = TouchTheme.isLight
                view.evaluateJavascript("""
                    if (window === window.top && location.href === ${JSONObject.quote(current)}) {
                      document.documentElement.classList.toggle('dark', ${!light});
                      document.documentElement.classList.toggle('light', $light);
                    }
                """.trimIndent(), null)
            }

            override fun onRenderProcessGone(view: WebView, detail: android.webkit.RenderProcessGoneDetail): Boolean {
                if (!disposed) close()
                return true
            }

            override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
                if (!request.isForMainFrame || disposed) return
                view.visibility = INVISIBLE
                line.visibility = GONE
                retry.visibility = VISIBLE
            }
        }
        web.loadUrl(destination)
    }

    fun back() {
        if (disposed) return
        if (web.isVisible && web.canGoBack()) web.goBack() else close()
    }

    override fun onPause(owner: LifecycleOwner) = web.onPause()
    override fun onResume(owner: LifecycleOwner) = web.onResume()
    override fun onDestroy(owner: LifecycleOwner) = dispose()

    fun dispose() {
        if (disposed) return
        disposed = true
        activity.lifecycle.removeObserver(this)
        picker.unregister()
        finishFile(null)
        web.stopLoading()
        removeView(web)
        web.destroy()
        flushSessionCookies()
    }
}
