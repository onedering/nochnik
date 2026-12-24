package app.torsher.androidtv

import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import androidx.activity.ComponentActivity
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import java.util.concurrent.CountDownLatch
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Exercise the actual WebView coordinate conversion on an inset, scaled page. */
class PlayerTouchDeviceTest {
    @Test fun transparentTvOverlayKeepsRemoteFocusWithoutAWindowHighlight() {
        ActivityScenario.launch(ComponentActivity::class.java).use { scenario ->
            lateinit var browser: WebView
            scenario.onActivity { activity ->
                browser = WebView(activity).apply {
                    configureShowcaseFocus(tv = true)
                    setBackgroundColor(android.graphics.Color.TRANSPARENT)
                }
                activity.setContentView(browser)
            }
            InstrumentationRegistry.getInstrumentation().waitForIdleSync()
            scenario.onActivity {
                try {
                    assertTrue(browser.requestFocus())
                    assertTrue(browser.hasFocus())
                    if (android.os.Build.VERSION.SDK_INT >= 26) {
                        assertEquals(false, browser.defaultFocusHighlightEnabled)
                    }
                } finally {
                    (browser.parent as android.view.ViewGroup).removeView(browser)
                    browser.destroy()
                }
            }
        }
    }

    @Test fun adjustmentsOnlyStartOnEmptyVideo() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val script = context.assets.open("player.js").bufferedReader().use { it.readText() }
        val page = """
            <meta name="viewport" content="width=device-width,initial-scale=1">
            <style>
              body { margin: 0 }
              .player, .osd { position: absolute; inset: 0 }
              .timeline { position: absolute; bottom: 0; width: 100%; height: 25% }
              .tt-transport { display: none }
            </style>
            <div id="app"><main class="player"><video class="player__video"></video>
              <div class="osd osd--visible"><button class="timeline"></button></div>
            </main></div>
            <script>$script</script>
        """.trimIndent()
        val ready = CountDownLatch(1)
        val results = LinkedBlockingQueue<Boolean>()
        ActivityScenario.launch(ComponentActivity::class.java).use { scenario ->
            lateinit var browser: WebView
            lateinit var controls: PlayerAdjustments
            scenario.onActivity { activity ->
                val root = FrameLayout(activity).apply { setPadding(48, 96, 32, 96) }
                browser = WebView(activity).apply {
                    settings.configureServerPage()
                    webViewClient = object : WebViewClient() {
                        override fun onPageFinished(view: WebView, url: String) = ready.countDown()
                    }
                }
                root.addView(browser, -1, -1)
                activity.setContentView(root)
                controls = PlayerAdjustments(activity, root)
                browser.loadDataWithBaseURL(null, page, "text/html", "utf-8", null)
            }
            try {
                assertTrue(ready.await(30, TimeUnit.SECONDS))
                fun check(fraction: Float, expected: Boolean) {
                    scenario.onActivity {
                        val offset = IntArray(2)
                        browser.getLocationInWindow(offset)
                        controls.checkVideoPoint(browser, offset[0] + browser.width * .7f,
                            offset[1] + browser.height * fraction) { results.add(it) }
                    }
                    assertEquals(expected, results.poll(10, TimeUnit.SECONDS))
                }
                check(.45f, true)
                check(.9f, false)
                scenario.onActivity {
                    browser.evaluateJavascript(
                        "document.querySelector('#app').insertAdjacentHTML('beforeend','<div role=dialog></div>')",
                        null,
                    )
                }
                check(.45f, false)
            } finally {
                scenario.onActivity {
                    (browser.parent as FrameLayout).removeView(browser)
                    browser.destroy()
                }
            }
        }
    }
}
