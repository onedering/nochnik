package app.torsher.androidtv

import android.webkit.WebSettings
import android.webkit.WebView
import androidx.core.net.toUri
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.fakes.RoboWebSettings

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class WebViewPolicyTest {
    private val base = "http://torsher.local:8080/media"

    @Test fun onlyTvDisablesTheWindowHighlight() {
        for (tv in listOf(true, false)) {
            val view = WebView(RuntimeEnvironment.getApplication())
            try {
                view.defaultFocusHighlightEnabled = true
                view.configureShowcaseFocus(tv)
                assertEquals(!tv, view.defaultFocusHighlightEnabled)
                assertTrue(view.isFocusable)
                assertTrue(view.isFocusableInTouchMode)
            } finally {
                view.destroy()
            }
        }
    }

    @Test fun serverPagesKeepStorageWithoutDirectFileOrContentAccess() {
        // Robolectric 4.18.1 ignores the Safe Browsing setter. Record the request explicitly.
        var safeBrowsingRequested = false
        val settings: WebSettings = object : RoboWebSettings() {
            override fun setSafeBrowsingEnabled(enabled: Boolean) {
                safeBrowsingRequested = enabled
            }
        }
        settings.configureServerPage()
        assertTrue(settings.javaScriptEnabled)
        assertTrue(settings.domStorageEnabled)
        assertFalse(settings.allowFileAccess)
        assertFalse(settings.allowContentAccess)
        assertEquals(WebSettings.MIXED_CONTENT_NEVER_ALLOW, settings.mixedContentMode)
        assertTrue(safeBrowsingRequested)
    }

    @Test fun localWebAndTvRoutesKeepTheSelectedServer() {
        for (tv in listOf(false, true)) {
            val route = showcaseUrl(base, tv) + "#/mine"
            assertNotNull(serverPage(base, route))
            assertTrue(allowsStockUrl(base, route))
            assertFalse(allowsPanelUrl(base, route))
        }
        assertTrue(allowsPanelUrl(base, "$base/panel/settings?tab=users"))
        for (target in listOf(
            "http://other.local:8080/media/", "http://torsher.local/media/",
            "https://torsher.local:8080/media/", "http://user@torsher.local:8080/media/",
            "torsher.local:8080/media/", "/media/", "content://documents/item",
        )) {
            assertNull(target, serverPage(base, target))
        }
    }

    @Test fun pickerOnlyReturnsASelectedDocumentToTheOpenServerPanel() {
        val file = "content://documents/ratings.csv".toUri()
        val panel = panelUrl(base)
        assertEquals(file, panelFileResult(base, panel, file)?.single())
        assertNull(panelFileResult(base, panel, null))
        assertNull(panelFileResult(base, null, file))
        assertNull(panelFileResult(base, showcaseUrl(base), file))
        assertNull(panelFileResult(base, panelUrl("http://other.local:8080/media"), file))
        assertNull(panelFileResult(base, panel, "file:///ratings.csv".toUri()))
    }
}
