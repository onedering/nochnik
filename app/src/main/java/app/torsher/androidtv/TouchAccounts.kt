package app.torsher.androidtv

import android.content.Context
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.webkit.CookieManager
import android.webkit.WebView
import androidx.activity.ComponentActivity
import androidx.activity.ComponentDialog
import androidx.compose.ui.platform.ComposeView
import androidx.core.content.edit
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import java.util.UUID
import org.json.JSONArray
import org.json.JSONObject

internal data class TouchAccount(val id: String, val name: String)

/** Only local labels and opaque WebView names. Login and server profile selection stay in Torsher. */
internal class TouchAccounts(context: Context, private val base: String) {
    private val prefs = context.getSharedPreferences("touch-accounts", Context.MODE_PRIVATE)
    private val primary = TouchAccount("primary", context.getString(R.string.account_primary))
    private val state = JSONObject(prefs.getString(base, null) ?: "{}")
    val accounts = buildList {
        add(primary)
        val items = state.optJSONArray("accounts") ?: return@buildList
        for (index in 0 until items.length()) {
            val item = items.getJSONObject(index)
            add(TouchAccount(item.getString("id"), item.getString("name")))
        }
    }
    val current = accounts.firstOrNull { it.id == state.optString("current") } ?: primary
    val default = accounts.firstOrNull { it.id == state.optString("default") }

    fun add(name: String, remember: Boolean) {
        val id = "touch-" + UUID.randomUUID()
        val items = state.optJSONArray("accounts") ?: JSONArray()
        state.put("accounts", items.put(JSONObject().put("id", id).put("name", name.trim())))
        save(id, remember)
    }

    fun choose(id: String, remember: Boolean) {
        require(accounts.any { it.id == id })
        save(id, remember)
    }

    private fun save(id: String, remember: Boolean) {
        state.put("current", id).put("default", if (remember) id else null)
        prefs.edit { putString(base, state.toString()) }
    }

    // Keep pre-upgrade cookies in WebView's default profile. Never copy them into a new account.
    fun attach(web: WebView): CookieManager {
        if (current == primary) return CookieManager.getInstance()
        if (WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE)) {
            WebViewCompat.setProfile(web, current.id)
            return WebViewCompat.getProfile(web).cookieManager
        }
        error("Isolated WebView profile unavailable")
    }
}

internal fun supportsAccounts() = WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE)

/** Only cold launches and an explicit switch enter here. Returning from PiP or sleep is a resume. */
internal fun ComponentActivity.selectAccount(base: String, startup: Boolean, connect: () -> Unit) {
    val store = TouchAccounts(this, base)
    if (!supportsAccounts()) {
        // If a WebView downgrade makes an isolated session unavailable, don't open the owner session.
        if (store.current == store.accounts.first()) connect()
        else {
            android.widget.Toast.makeText(this, R.string.accounts_webview, android.widget.Toast.LENGTH_LONG).show()
            finish()
        }
        return
    }
    if (startup && store.default != null) {
        connect()
        return
    }
    val dialog = ComponentDialog(this, android.R.style.Theme_Material_NoActionBar)
    dialog.setOnCancelListener { if (startup) finish() }
    dialog.setContentView(ComposeView(dialog.context).apply {
        fitDevice()
        setContent {
            AccountChooser(
                accounts = store.accounts, currentId = store.current.id, defaultId = store.default?.id,
                onChoose = { id, remember ->
                    if (dialog.isShowing) {
                        store.choose(id, remember)
                        dialog.dismiss()
                        if (startup || id != store.current.id) connect()
                    }
                },
                onAdd = { name, remember ->
                    if (dialog.isShowing) {
                        store.add(name, remember)
                        dialog.dismiss()
                        connect()
                    }
                },
                onCancel = { dialog.cancel() },
            )
        }
    })
    dialog.show()
    dialog.window?.setLayout(MATCH_PARENT, MATCH_PARENT)
}
