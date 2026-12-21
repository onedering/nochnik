package app.torsher.androidtv

import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.SystemClock
import android.util.Log
import android.view.View
import android.view.ViewGroup
import androidx.compose.ui.platform.ComposeView
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.descendants
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

class PlayerWindowDeviceTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()

    @Test fun changingScaleKeepsThePausedFrameAndCentersTheSurface() = withVideo { activity ->
        val player = activity.player
        val surface = player.surface
        val viewport = surface.parent as ViewGroup
        main { player.handle(PlayerCommand.Pause) }
        await("paused frame") { !surface.keepScreenOn }
        var position = 0L
        main { position = checkNotNull(player.videoProgress()).positionMs }
        fun verify(mode: VideoScale) {
            main { player.changeScale(mode) }
            await("surface laid out in $mode") {
                val w = viewport.width
                val h = viewport.height
                val centered = abs(surface.left + surface.right - w) <= 1 && abs(surface.top + surface.bottom - h) <= 1
                val proportional = abs(surface.width * 9 - surface.height * 16) <= 16
                centered && !surface.isLayoutRequested && when (mode) {
                    VideoScale.Stretch -> surface.width == w && surface.height == h
                    VideoScale.Fill -> proportional && surface.width >= w && surface.height >= h
                    VideoScale.Fit -> proportional && surface.width <= w && surface.height <= h
                }
            }
            main {
                assertFalse(surface.keepScreenOn)
                assertEquals(position, checkNotNull(player.videoProgress()).positionMs)
                Log.i("PlayerWindowDeviceTest", "$mode ${surface.width}x${surface.height} in ${viewport.width}x${viewport.height}")
            }
        }
        val modes = listOf(VideoScale.Stretch, VideoScale.Fill, VideoScale.Fit)
        modes.forEach(::verify)
        // Android may ignore orientation locks on large screens. Rotate the phone fixture.
        if (activity.resources.configuration.smallestScreenWidthDp < 600) {
            val landscape = viewport.width > viewport.height
            val original = activity.requestedOrientation
            try {
                main {
                    activity.requestedOrientation = if (landscape) ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
                    else ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
                }
                await("rotated viewport") { (viewport.width > viewport.height) != landscape && viewport.width > 0 }
                modes.forEach(::verify)
            } finally {
                main { activity.requestedOrientation = original }
            }
        }
    }

    @Test fun playingVideoEntersPipOnHome() = withVideo { activity ->
        val surface = activity.player.surface
        val viewport = surface.parent as ViewGroup
        main { activity.player.changeScale(VideoScale.Stretch) }
        await("stretched video") { surface.width == viewport.width && surface.height == viewport.height }
        home()
        await("PiP entry") { activity.isInPictureInPictureMode }
        // A visible PiP window and keepScreenOn alone cannot detect a frozen surface.
        lateinit var start: VideoProgress
        // The PiP callback may precede the system resize animation and surface recreation.
        await("video layout in PiP") {
            assertTrue("PiP closed before playback", activity.isInPictureInPictureMode)
            if (surface.isLayoutRequested || abs(surface.width * 9 - surface.height * 16) > 16) return@await false
            val sample = activity.player.videoProgress() ?: return@await false
            start = sample
            activity.player.surface.keepScreenOn && sample.renderedFrames > 0
        }
        await("position and frames advancing in PiP", 5_000) {
            assertTrue("PiP closed during playback", activity.isInPictureInPictureMode)
            val sample = activity.player.videoProgress() ?: return@await false
            val elapsed = sample.positionMs - start.positionMs
            val frames = sample.renderedFrames - start.renderedFrames
            if (elapsed < 1_000 || frames < 3 || !surface.keepScreenOn) return@await false
            if (abs(surface.width * 9 - surface.height * 16) > 16) return@await false
            assertEquals(VideoScale.Stretch, activity.player.scale)
            Log.i("PlayerWindowDeviceTest", "PiP advancedMs=$elapsed renderedFrames=$frames")
            true
        }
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
                root.descendants.filterIsInstance<ComposeView>().forEach { view -> view.visibility = View.GONE }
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
