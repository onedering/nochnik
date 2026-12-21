package app.torsher.androidtv

import android.os.Looper
import android.view.View
import androidx.activity.ComponentActivity
import androidx.core.view.descendants
import androidx.lifecycle.findViewTreeLifecycleOwner
import java.util.concurrent.CopyOnWriteArrayList
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.awaitCancellation
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "ru-w360dp-h640dp-port")
class ProfileStatsUiTest {
    private val calls = CopyOnWriteArrayList<String>()

    // View lifecycle callbacks resume on the Android main looper after each IO read.
    private fun await(condition: () -> Boolean) {
        val main = shadowOf(Looper.getMainLooper())
        repeat(500) {
            main.idle()
            if (condition()) return
            Thread.sleep(10)
        }
        fail("No profile update after requests $calls")
    }

    private fun ComponentActivity.attach(page: ProfilePage) {
        setContentView(page)
        await { page.isAttachedToWindow }
        assertSame(this, page.findViewTreeLifecycleOwner())
    }

    private fun catalog(diary: suspend () -> JSONObject) =
        NativeCatalog("https://example.invalid", jsonLoader = { uri ->
            calls.add(uri.path)
            when (uri.path) {
                "/api/profiles" -> JSONObject("""{"selected":true,"currentId":"one","items":[{"id":"one"}]}""")
                "/api/mine/v1/section-counts" ->
                    JSONObject("""{"profileId":"one","counts":{"watched":42,"watchlist":0}}""")
                "/api/mine/v1/diary" -> diary()
                else -> throw AssertionError("Unexpected request $uri")
            }
        })

    private fun ProfilePage.hasCounts() =
        descendants.any { it.contentDescription == "Просмотрено · 42" }

    @Test fun onlyAttachedOwnerLoadsOnceAndDetachCancelsDiary() {
        val started = CompletableDeferred<Unit>()
        val cancelled = CompletableDeferred<Unit>()
        val api = catalog {
            started.complete(Unit)
            try { awaitCancellation() } finally { cancelled.complete(Unit) }
        }
        Robolectric.buildActivity(ComponentActivity::class.java).setup().use { controller ->
            val activity = controller.get()
            val page = ProfilePage(activity)
            page.loadStats(api)
            activity.attach(page)
            page.guestMode = true
            page.loadStats(api)
            page.guestMode = false
            page.loadStats(api)
            page.loadStats(api)
            await { started.isCompleted }
            assertTrue(page.hasCounts())
            activity.setContentView(View(activity))
            assertFalse(page.hasCounts())
            page.loadStats(api)
            await { cancelled.isCompleted }
        }
        assertEquals(listOf("/api/profiles", "/api/mine/v1/section-counts", "/api/mine/v1/diary"), calls)
    }

    @Test fun mismatchedDiaryClearsCountsAlreadyVisible() {
        val release = CompletableDeferred<Unit>()
        val api = catalog {
            release.await()
            JSONObject("""{"profileId":"other","entries":[]}""")
        }
        Robolectric.buildActivity(ComponentActivity::class.java).setup().use { controller ->
            val activity = controller.get()
            val page = ProfilePage(activity)
            activity.attach(page)
            page.loadStats(api)
            await { calls.contains("/api/mine/v1/diary") }
            assertTrue(page.hasCounts())
            release.complete(Unit)
            await { !page.hasCounts() }
        }
    }
}
