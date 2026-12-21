package app.torsher.androidtv

import android.content.ContentResolver
import android.graphics.Color
import android.net.Uri
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import androidx.activity.result.contract.ActivityResultContracts
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat

fun panelUrl(base: String) = "$base/panel/"

fun allowsPanelUrl(base: String, target: String): Boolean = runCatching {
    val path = serverPage(base, target)?.path?.trimEnd('/') ?: return false
    val root = java.net.URI(panelUrl(base)).path.trimEnd('/')
    path == root || path.startsWith("$root/")
}.getOrDefault(false)

// The document picker can return after navigation or after the panel has closed.
internal fun panelFileResult(base: String?, page: String?, uri: Uri?): Array<Uri>? {
    if (uri == null || uri.scheme != ContentResolver.SCHEME_CONTENT || base == null || page == null) return null
    return if (allowsPanelUrl(base, page)) arrayOf(uri) else null
}

fun View.fitDevice(onKeyboard: (Boolean) -> Unit = {}) {
    ViewCompat.setOnApplyWindowInsetsListener(this) { v, insets ->
        val safe = insets.getInsets(
            WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout() or
                WindowInsetsCompat.Type.ime(),
        )
        v.setPadding(safe.left, safe.top, safe.right, safe.bottom)
        onKeyboard(insets.isVisible(WindowInsetsCompat.Type.ime()))
        WindowInsetsCompat.CONSUMED
    }
}

class PanelActivity : ComponentActivity() {
    override fun attachBaseContext(newBase: android.content.Context) =
        super.attachBaseContext(TouchLanguage.wrap(newBase))

    private var browser: WebView? = null
    private var cookies: android.webkit.CookieManager? = null
    private val server by lazy { ServerStore(this).load() }

    private var pendingFile: ValueCallback<Array<Uri>>? = null
    private val picker = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        val callback = pendingFile
        pendingFile = null
        callback?.onReceiveValue(panelFileResult(server, if (isFinishing) null else browser?.url, uri))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val base = server ?: return finish()
        // The panel handles its own login. No player bridge or external intents.
        val web = WebView(this).apply {
            cookies = TouchAccounts(this@PanelActivity, base).attach(this)
            settings.configureServerPage()
            setBackgroundColor(getColor(R.color.background))
            webChromeClient = object : WebChromeClient() {
                override fun onShowFileChooser(
                    view: WebView, callback: ValueCallback<Array<Uri>>, params: FileChooserParams,
                ): Boolean {
                    if (pendingFile != null || !allowsPanelUrl(base, view.url.orEmpty())) return false
                    pendingFile = callback
                    try {
                        picker.launch(arrayOf("*/*"))
                    } catch (_: android.content.ActivityNotFoundException) {
                        pendingFile = null
                        callback.onReceiveValue(null)
                    }
                    return true
                }
            }
            webViewClient = object : WebViewClient() {
                override fun onRenderProcessGone(view: WebView, detail: android.webkit.RenderProcessGoneDetail): Boolean {
                    if (browser === view) {
                        browser = null
                        (view.parent as? android.view.ViewGroup)?.removeView(view)
                        view.destroy()
                        finish()
                    }
                    return true
                }

                override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest) =
                    !allowsPanelUrl(base, request.url.toString())
            }
        }
        browser = web
        val bar = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(Color.BLACK)
            addView(Button(context).apply {
                setText(R.string.touch_close_panel)
                setTextColor(Color.rgb(238, 193, 91))
                setBackgroundColor(Color.TRANSPARENT)
                isAllCaps = false
                setOnClickListener { finish() }
            })
            addView(TextView(context).apply {
                text = displayAddress(base)
                setTextColor(Color.LTGRAY)
                gravity = Gravity.CENTER
                isSingleLine = true
                ellipsize = android.text.TextUtils.TruncateAt.MIDDLE
            }, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
            addView(Button(context).apply {
                setText(R.string.touch_reload)
                isAllCaps = false
                setBackgroundColor(Color.TRANSPARENT)
                setTextColor(Color.WHITE)
                setOnClickListener { web.reload() }
            })
        }
        setContentView(LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            fitDevice()
            addView(bar, MATCH_PARENT, WRAP_CONTENT)
            addView(web, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))
        })
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (web.canGoBack()) web.goBack() else finish()
            }
        })
        web.loadUrl(panelUrl(base))
    }

    override fun onPause() {
        browser?.onPause()
        cookies?.let(::flushSessionCookies)
        super.onPause()
    }

    override fun onResume() {
        super.onResume()
        immersive()
        browser?.onResume()
    }

    override fun onDestroy() {
        pendingFile?.onReceiveValue(null)
        pendingFile = null
        browser?.let {
            (it.parent as? LinearLayout)?.removeView(it)
            it.destroy()
        }
        super.onDestroy()
    }
}
