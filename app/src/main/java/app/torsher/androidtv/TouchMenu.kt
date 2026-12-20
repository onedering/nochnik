package app.torsher.androidtv

import android.annotation.SuppressLint
import android.app.AlertDialog
import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.MotionEvent
import android.view.ViewConfiguration
import android.widget.FrameLayout
import android.widget.TextView
import kotlin.math.abs
import kotlin.math.roundToInt

enum class TouchAction(val label: Int, val path: String? = null, val key: Int? = null) {
    Home(R.string.touch_home, "/"),
    Search(R.string.touch_search, "/search"),
    Library(R.string.nav_library, "/library"),
    Mine(R.string.touch_mine, "/mine"),
    Discover(R.string.nav_discover),
    More(R.string.nav_more),
    Movies(R.string.nav_movies, "/movies"),
    Series(R.string.nav_series, "/series"),
    Catalog(R.string.nav_catalog, "/catalog"),
    Videos(R.string.nav_videos, "/home-video"),
    Settings(R.string.nav_settings, "/settings"),
    Profiles(R.string.nav_profiles, "/profiles"),
    Panel(R.string.touch_panel),
    Server(R.string.shell_change_address),
    Toggle(R.string.touch_toggle, key = 179),
    Rewind(R.string.touch_rewind, key = 227),
    Forward(R.string.touch_forward, key = 228),
    Back(R.string.touch_leave, key = 166),
}

@SuppressLint("ClickableViewAccessibility", "SetTextI18n")
class TouchMenu(context: Context, private val choose: (TouchAction) -> Unit) : TextView(context) {
    private val dp = resources.displayMetrics.density
    private val slop = ViewConfiguration.get(context).scaledTouchSlop
    private var startX = 0f
    private var startY = 0f
    private var moving = false
    private val fade = Runnable { if (playing) animate().alpha(.16f).setDuration(350).start() }
    var playing = false
        set(value) {
            field = value
            reveal()
        }

    private fun reveal() {
        removeCallbacks(fade)
        animate().cancel()
        alpha = 1f
        if (playing) postDelayed(fade, 2800)
    }

    fun showOptions() {
        val actions = if (playing) {
            listOf(TouchAction.Toggle, TouchAction.Rewind, TouchAction.Forward, TouchAction.Back, TouchAction.Panel)
        } else {
            listOf(TouchAction.Panel, TouchAction.Library, TouchAction.Movies, TouchAction.Series, TouchAction.Catalog,
                TouchAction.Videos, TouchAction.Profiles, TouchAction.Settings, TouchAction.Server)
        }
        AlertDialog.Builder(context, android.R.style.Theme_Material_Dialog_Alert)
            .setItems(actions.map { context.getString(it.label) }.toTypedArray()) { _, which -> choose(actions[which]) }
            .show()
    }

    init {
        val size = (48 * dp).roundToInt()
        val margin = (12 * dp).roundToInt()
        layoutParams = FrameLayout.LayoutParams(size, size, Gravity.END or Gravity.CENTER_VERTICAL).apply {
            marginEnd = margin
        }
        gravity = Gravity.CENTER
        text = "•••"
        textSize = 17f
        letterSpacing = .06f
        includeFontPadding = false
        contentDescription = context.getString(R.string.touch_menu)
        setTextColor(Color.rgb(255, 207, 100))
        background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(Color.argb(230, 22, 26, 34))
            setStroke(dp.roundToInt(), Color.argb(140, 232, 184, 74))
        }
        elevation = 5 * dp
        setOnClickListener { reveal(); showOptions() }
        setOnTouchListener { _, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    reveal()
                    moving = false
                    startX = e.rawX - translationX
                    startY = e.rawY - translationY
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = e.rawX - startX
                    val dy = e.rawY - startY
                    if (abs(dx - translationX) > slop || abs(dy - translationY) > slop) moving = true
                    if (moving) {
                        val frame = parent as FrameLayout
                        translationX = dx.coerceIn((frame.paddingLeft - left).toFloat(),
                            maxOf(0, frame.width - frame.paddingRight - right).toFloat())
                        translationY = dy.coerceIn(minOf(0, frame.paddingTop - top).toFloat(),
                            maxOf(0, frame.height - frame.paddingBottom - bottom).toFloat())
                    }
                }
                MotionEvent.ACTION_UP -> if (!moving) performClick()
            }
            true
        }
        addOnLayoutChangeListener { _, l, t, _, _, oldL, oldT, _, _ ->
            if (l != oldL || t != oldT) {
                translationX = 0f
                translationY = 0f
            }
        }
    }
}
