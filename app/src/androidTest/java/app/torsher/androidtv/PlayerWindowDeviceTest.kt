package app.torsher.androidtv

import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import androidx.compose.ui.platform.ComposeView
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.children
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

class PlayerWindowDeviceTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()

    @Test fun playingVideoEntersPipOnHome() = withVideo { activity ->
        home()
        await("playing in PiP") { activity.isInPictureInPictureMode && activity.player.surface.keepScreenOn }
        SystemClock.sleep(800)
        main { assertTrue(activity.isInPictureInPictureMode && activity.player.surface.keepScreenOn) }
    }

    @Test fun pausedVideoStaysOutOfPipAndClosingRestoresNavigation() = withVideo { activity ->
        main { activity.player.handle(PlayerCommand.Pause) }
        await("paused") { !activity.player.surface.keepScreenOn }
        main { activity.player.release() }
        await("navigation restored") { navigationVisible(activity) == true }
        load(activity)
        main { activity.player.handle(PlayerCommand.Pause) }
        await("paused after reload") { !activity.player.surface.keepScreenOn }
        home()
        await("stopped") { activity.lifecycle.currentState == Lifecycle.State.CREATED }
        main { assertFalse(activity.isInPictureInPictureMode) }
    }

    private fun withVideo(block: (MainActivity) -> Unit) {
        assumeTrue(Build.VERSION.SDK_INT >= 26 && instrumentation.targetContext.packageManager
            .hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE))
        instrumentation.context.assets.open("playback/fixture.mkv").use { input ->
            fixture.outputStream().use { input.copyTo(it) }
        }
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            lateinit var activity: MainActivity
            scenario.onActivity {
                activity = it
                // The isolated debug install has no server. Hide only its connection form.
                val root = it.player.surface.parent as ViewGroup
                root.children.filterIsInstance<ComposeView>().forEach { view -> view.visibility = View.GONE }
            }
            try {
                await("active window") { activity.hasWindowFocus() }
                load(activity)
                block(activity)
            } finally {
                main { activity.player.release() }
            }
        }
    }

    private val fixture get() = File(instrumentation.targetContext.cacheDir, "window.mkv")

    private fun load(activity: MainActivity) {
        main {
            activity.player.handle(PlayerCommand.Load(Uri.fromFile(fixture).toString(), "window"))
            activity.player.handle(PlayerCommand.Play)
        }
        await("first frame", 45_000) { activity.player.firstFrameMs != null && activity.player.surface.keepScreenOn }
        await("immersive navigation") { navigationVisible(activity) == false }
    }

    private fun navigationVisible(activity: MainActivity) =
        ViewCompat.getRootWindowInsets(activity.window.decorView)?.isVisible(WindowInsetsCompat.Type.navigationBars())

    private fun home() {
        val result = instrumentation.uiAutomation.executeShellCommand("input keyevent KEYCODE_HOME")
        android.os.ParcelFileDescriptor.AutoCloseInputStream(result).use { it.readBytes() }
    }

    private fun main(action: () -> Unit) = instrumentation.runOnMainSync(action)

    private fun await(phase: String, timeoutMs: Long = 15_000, ready: () -> Boolean) {
        val deadline = SystemClock.elapsedRealtime() + timeoutMs
        var done = false
        while (!done && SystemClock.elapsedRealtime() < deadline) {
            main { done = ready() }
            if (!done) SystemClock.sleep(80)
        }
        assertTrue("Timeout waiting for $phase", done)
    }
}
