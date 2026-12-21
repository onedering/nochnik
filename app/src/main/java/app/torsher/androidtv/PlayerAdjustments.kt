package app.torsher.androidtv

import android.app.Activity
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.media.AudioManager
import android.media.AudioManager.STREAM_MUSIC
import android.os.Build
import android.provider.Settings
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.webkit.WebView
import android.widget.FrameLayout
import android.widget.TextView
import androidx.annotation.StringRes
import androidx.core.content.res.ResourcesCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import kotlin.math.abs
import kotlin.math.roundToInt

/** Enabled by the activity only for the mobile player. The page can veto a touch, never adjust a level. */
internal class PlayerAdjustments(private val activity: Activity, private val root: FrameLayout) {
    private class Swipe(val x: Float, val y: Float) {
        var allowed = false
        var adjust: ((Float) -> Unit)? = null
    }

    private val slop = ViewConfiguration.get(activity).scaledTouchSlop * 2
    private var swipe: Swipe? = null
    private var captured = false
    private var previousBrightness: Float? = null
    private var indicator: TextView? = null
    private val hide = Runnable { indicator?.let(root::removeView) }

    /** Convert the initial Android touch into CSS viewport coordinates, including window insets. */
    fun checkVideoPoint(view: WebView, x: Float, y: Float, result: (Boolean) -> Unit) {
        if (!view.isShown || view.width == 0 || view.height == 0) return result(false)
        val offset = IntArray(2)
        view.getLocationInWindow(offset)
        val left = (x - offset[0]) / view.width
        val top = (y - offset[1]) / view.height
        if (left !in 0f..1f || top !in 0f..1f) return result(false)
        view.evaluateJavascript(
            "window.ttPlayerCanAdjust?.($left * innerWidth, $top * innerHeight)",
        ) { result(it == "true") }
    }

    fun handle(
        event: MotionEvent,
        hitTest: ((Boolean) -> Unit) -> Unit,
        cancelTouch: (MotionEvent) -> Unit,
    ): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                captured = false
                swipe = null
                val edge = dp(24)
                val bars = ViewCompat.getRootWindowInsets(root)?.getInsets(WindowInsetsCompat.Type.systemGestures())
                if (event.x < maxOf(edge, bars?.left ?: 0) || root.width - event.x < maxOf(edge, bars?.right ?: 0) ||
                    event.y < maxOf(edge, bars?.top ?: 0) || root.height - event.y < maxOf(edge, bars?.bottom ?: 0)) return false
                val start = Swipe(event.x, event.y)
                swipe = start
                hitTest { if (swipe === start) start.allowed = it }
            }
            MotionEvent.ACTION_POINTER_DOWN -> swipe = null
            MotionEvent.ACTION_MOVE -> swipe?.let { start ->
                val dy = start.y - event.y
                if (!captured) {
                    val dx = abs(event.x - start.x)
                    if (maxOf(dx, abs(dy)) < slop) return false
                    if (abs(dy) < dx * 1.5f) {
                        swipe = null
                        return false
                    }
                    if (!start.allowed) return false
                    start.adjust = if (start.x < root.width / 2f) volume() else brightness()
                    if (start.adjust == null) {
                        swipe = null
                        return false
                    }
                    captured = true
                    val cancel = MotionEvent.obtain(event)
                    try {
                        cancel.action = MotionEvent.ACTION_CANCEL
                        cancelTouch(cancel)
                    } finally {
                        cancel.recycle()
                    }
                }
                if (root.height > 0) start.adjust?.invoke(dy / (root.height * 0.75f))
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                swipe = null
                val consumed = captured
                captured = false
                if (consumed) root.postDelayed(hide, 800)
                return consumed
            }
        }
        return captured
    }

    private fun volume(): ((Float) -> Unit)? {
        val audio = activity.applicationContext.getSystemService(AudioManager::class.java) ?: return null
        if (audio.isVolumeFixed) return null
        val min = if (Build.VERSION.SDK_INT >= 28) audio.getStreamMinVolume(STREAM_MUSIC) else 0
        val max = audio.getStreamMaxVolume(STREAM_MUSIC)
        if (max <= min) return null
        val initial = audio.getStreamVolume(STREAM_MUSIC)
        var last: Int? = null
        return { delta ->
            val level = (initial + delta * (max - min)).roundToInt().coerceIn(min, max)
            if (level != last) {
                last = level
                try {
                    audio.setStreamVolume(STREAM_MUSIC, level, 0)
                } catch (_: SecurityException) {
                    // Device policy may disallow a change. Report only the actual level.
                }
                val actual = audio.getStreamVolume(STREAM_MUSIC)
                show(R.string.player_volume_percent, ((actual - min) * 100f / (max - min)).roundToInt())
            }
        }
    }

    private fun brightness(): (Float) -> Unit {
        val window = activity.window
        val current = window.attributes.screenBrightness
        if (previousBrightness == null) previousBrightness = current
        val initial = if (current >= 0f) current else
            Settings.System.getInt(activity.contentResolver, Settings.System.SCREEN_BRIGHTNESS, 128) / 255f
        var last: Int? = null
        return { delta ->
            val percent = ((initial + delta) * 100).roundToInt().coerceIn(2, 100)
            if (percent != last) {
                last = percent
                window.attributes = window.attributes.apply { screenBrightness = percent / 100f }
                show(R.string.player_brightness_percent, percent)
            }
        }
    }

    private fun dp(value: Int) = (value * root.resources.displayMetrics.density).roundToInt()

    private fun show(@StringRes label: Int, percent: Int) {
        root.removeCallbacks(hide)
        val view = indicator ?: TextView(activity).apply {
            typeface = ResourcesCompat.getFont(context, R.font.onest)
            textSize = 16f
            setTextColor(Color.WHITE)
            setPadding(dp(16), dp(8), dp(16), dp(8))
            background = GradientDrawable().apply {
                setColor(0xDB000000.toInt())
                cornerRadius = dp(20).toFloat()
            }
            accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
            indicator = this
        }
        view.text = activity.getString(label, percent)
        if (view.parent == null) root.addView(view, FrameLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT, Gravity.CENTER))
    }

    fun reset() {
        swipe = null
        captured = false
        root.removeCallbacks(hide)
        hide.run()
        previousBrightness?.let { initial ->
            activity.window.attributes = activity.window.attributes.apply { screenBrightness = initial }
            previousBrightness = null
        }
    }
}
