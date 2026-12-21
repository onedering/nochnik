package app.torsher.androidtv

import android.app.Activity
import android.media.AudioManager
import android.media.AudioManager.STREAM_MUSIC
import android.os.Looper
import android.provider.Settings
import android.view.MotionEvent
import android.view.MotionEvent.ACTION_CANCEL
import android.view.MotionEvent.ACTION_DOWN
import android.view.MotionEvent.ACTION_MOVE
import android.view.MotionEvent.ACTION_POINTER_DOWN
import android.view.MotionEvent.ACTION_UP
import android.widget.FrameLayout
import android.widget.TextView
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w800dp-h600dp-land-mdpi")
class PlayerAdjustmentsTest {
    private val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
    private val root = FrameLayout(activity).also {
        activity.setContentView(it)
        it.layout(0, 0, 800, 600)
    }
    private val controls = PlayerAdjustments(activity, root)
    private var cancels = 0
    private var hit: ((Boolean) -> Unit)? = null

    private fun touch(action: Int, x: Float = 600f, y: Float = 300f): Boolean {
        val event = MotionEvent.obtain(0, 0, action, x, y, 0)
        return try {
            controls.handle(event, { hit = it }) {
                assertEquals(ACTION_CANCEL, it.action)
                cancels++
            }
        } finally {
            event.recycle()
        }
    }

    @Test fun rightSwipeUsesOnlyTheWindowThenRestoresItsOriginalBrightness() {
        val window = activity.window
        val original = window.attributes.screenBrightness
        fun systemLevel() = Settings.System.getInt(activity.contentResolver, Settings.System.SCREEN_BRIGHTNESS, 128)
        val system = systemLevel()
        assertFalse(touch(ACTION_DOWN))
        assertFalse(touch(ACTION_MOVE, y = 250f))
        hit!!(true)
        assertTrue(touch(ACTION_MOVE, y = 150f))
        val brighter = window.attributes.screenBrightness
        assertTrue(brighter in 0.33f..1f)
        assertTrue(touch(ACTION_MOVE, y = 500f))
        assertTrue(window.attributes.screenBrightness < brighter)
        assertTrue(touch(ACTION_UP))
        assertEquals(1, cancels)
        val label = root.getChildAt(0) as TextView
        assertFalse(label.isClickable)
        assertTrue(label.text.endsWith("%"))
        shadowOf(Looper.getMainLooper()).idleFor(1, TimeUnit.SECONDS)
        assertEquals(0, root.childCount)
        controls.reset()
        assertEquals(original, window.attributes.screenBrightness, 0f)
        assertEquals(system, systemLevel())
    }

    @Test fun leftSwipeControlsMusicAndKeepsItsSideWhenCrossingTheMiddle() {
        val audio = checkNotNull(activity.applicationContext.getSystemService(AudioManager::class.java))
        val initial = audio.getStreamMaxVolume(STREAM_MUSIC) / 2
        audio.setStreamVolume(STREAM_MUSIC, initial, 0)
        val brightness = activity.window.attributes.screenBrightness
        assertFalse(touch(ACTION_DOWN, x = 200f))
        hit!!(true)
        assertTrue(touch(ACTION_MOVE, x = 200f, y = 100f))
        assertTrue(audio.getStreamVolume(STREAM_MUSIC) > initial)
        assertTrue(touch(ACTION_MOVE, x = 600f, y = 500f))
        val quieter = audio.getStreamVolume(STREAM_MUSIC)
        assertTrue(quieter < initial)
        assertTrue(touch(ACTION_POINTER_DOWN))
        assertTrue(touch(ACTION_MOVE, x = 200f, y = 100f))
        assertTrue(touch(ACTION_UP))
        assertEquals(quieter, audio.getStreamVolume(STREAM_MUSIC))
        assertEquals(brightness, activity.window.attributes.screenBrightness, 0f)
        assertEquals(1, cancels)
    }

    @Test fun lateHitTestsControlsTapsEdgesAndHorizontalMovesCannotClaimASwipe() {
        assertFalse(touch(ACTION_DOWN, x = 1f))
        assertNull(hit)
        assertFalse(touch(ACTION_DOWN))
        val late = hit!!
        assertFalse(touch(ACTION_UP))
        assertFalse(touch(ACTION_DOWN))
        hit!!(false)
        late(true)
        assertFalse(touch(ACTION_MOVE, y = 100f))
        assertFalse(touch(ACTION_UP))
        assertFalse(touch(ACTION_DOWN))
        hit!!(true)
        assertFalse(touch(ACTION_MOVE, x = 350f))
        assertFalse(touch(ACTION_MOVE, y = 100f))
        assertFalse(touch(ACTION_CANCEL))
        assertFalse(touch(ACTION_DOWN))
        controls.reset()
        hit!!(true)
        assertFalse(touch(ACTION_MOVE, y = 100f))
        assertEquals(0, cancels)
        assertEquals(0, root.childCount)
    }
}
