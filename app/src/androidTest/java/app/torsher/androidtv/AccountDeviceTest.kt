package app.torsher.androidtv

import android.webkit.WebView
import androidx.activity.ComponentActivity
import androidx.test.core.app.ActivityScenario
import java.util.UUID
import org.junit.Assert.*
import org.junit.Test

class AccountDeviceTest {
    @Test fun selectedWebViewAndNativeCookiesStayWithTheirAccount() {
        ActivityScenario.launch(ComponentActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                val base = "https://accounts.invalid"
                val url = "$base/" + UUID.randomUUID()
                fun visit(expected: String?, set: String? = null) {
                    val view = WebView(activity)
                    try {
                        val cookies = TouchAccounts(activity, base).attach(view)
                        assertEquals(expected, cookies.getCookie(url))
                        if (set != null) {
                            cookies.setCookie(url, "$set; Path=/${url.substringAfterLast('/')}; Secure; HttpOnly")
                            assertEquals(set, cookies.getCookie(url))
                        }
                    } finally {
                        view.destroy()
                    }
                }
                val initial = TouchAccounts(activity, base)
                val primary = initial.accounts.first().id
                initial.choose(primary, false)
                visit(null, "viewer=one")
                if (!supportsAccounts()) return@onActivity
                if (initial.accounts.size == 1) initial.add("Second", true)
                val other = TouchAccounts(activity, base).accounts[1].id
                TouchAccounts(activity, base).choose(other, true)
                visit(null, "viewer=two")
                TouchAccounts(activity, base).choose(primary, false)
                visit("viewer=one")
                TouchAccounts(activity, base).choose(other, true)
                visit("viewer=two")
            }
        }
    }
}
