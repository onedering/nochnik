package app.torsher.androidtv

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.core.graphics.toColorInt
import androidx.core.view.isNotEmpty
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import org.json.JSONObject

fun android.app.Activity.immersive() {
    val controls = WindowCompat.getInsetsController(window, window.decorView)
    controls.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
    controls.hide(WindowInsetsCompat.Type.systemBars())
}

class ProfilePage @JvmOverloads constructor(
    context: Context,
    private val select: (TouchAction) -> Unit = {},
    private val connect: (String) -> Unit = {},
) : ScrollView(context) {
    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()
    private val onest = androidx.core.content.res.ResourcesCompat.getFont(context, R.font.onest)
    private val amber = Color.rgb(232, 184, 74)
    private fun rounded(color: Int, radius: Int) = GradientDrawable().apply {
        setColor(color)
        cornerRadius = dp(radius).toFloat()
    }
    private fun label(id: Int, size: Float, color: Int = Color.WHITE) = TextView(context).apply {
        setText(id)
        textSize = size
        typeface = onest
        setTextColor(color)
        gravity = Gravity.CENTER_VERTICAL
    }
    private val initial = TextView(context).apply {
        gravity = Gravity.CENTER
        setTextColor(Color.WHITE)
        textSize = 34f
        typeface = Typeface.create(onest, Typeface.BOLD)
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
    }
    private val name = label(R.string.nav_viewer, 26f).apply {
        typeface = Typeface.create(onest, Typeface.BOLD)
        maxLines = 2
    }

    private val metrics = LinearLayout(context).apply {
        visibility = View.GONE
        setPadding(0, dp(12), 0, 0)
    }

    fun bindStats(json: String) {
        metrics.removeAllViews()
        metrics.visibility = View.GONE
        val data = runCatching { JSONObject(json) }.getOrNull() ?: return
        fun metric(title: Int, value: String) {
            val column = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(0, 0, dp(6), 0)
                addView(TextView(context).apply {
                    typeface = Typeface.create(onest, Typeface.BOLD)
                    textSize = 21f
                    setTextColor(Color.WHITE)
                    text = value
                })
                addView(label(title, 13f, Color.rgb(174, 182, 198)))
            }
            metrics.addView(column, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        }
        val watched = data.optInt("watched", -1)
        if (watched >= 0) metric(R.string.stats_watched, watched.toString())
        val minutes = data.optInt("minutes", -1)
        val watchlist = data.optInt("watchlist", -1)
        if (minutes > 0) {
            val time = if (minutes >= 60) context.getString(R.string.stats_hours, minutes / 60, minutes % 60)
                else context.getString(R.string.stats_minutes, minutes)
            metric(if (data.optBoolean("partial")) R.string.stats_partial else R.string.stats_runtime, time)
        } else if (watchlist >= 0) {
            metric(R.string.stats_watchlist, watchlist.toString())
        }
        if (metrics.isNotEmpty()) metrics.visibility = View.VISIBLE
    }

    // evaluateJavascript cannot await a Promise. Only read results for this page instance.
    fun loadStats(web: android.webkit.WebView) {
        val token = java.util.UUID.randomUUID().toString()
        val script = """
            (() => {
              if (!window.touchStats) return null;
              if (window.ttStatsToken !== '$token') {
                window.ttStatsToken = '$token';
                window.ttStatsValue = null;
                window.touchStats().then(value => {
                  if (window.ttStatsToken === '$token') window.ttStatsValue = value;
                });
              }
              return window.ttStatsValue;
            })()
        """.trimIndent()
        fun read(remaining: Int) {
            if (!isAttachedToWindow || !web.isAttachedToWindow) return
            web.evaluateJavascript(script) { result ->
                if (isAttachedToWindow) {
                    if (result != null && result != "null") bindStats(result)
                    else if (remaining > 0) postDelayed({ read(remaining - 1) }, 250)
                }
            }
        }
        post { read(30) }
    }

    fun bind(value: String) {
        val viewer = runCatching { JSONObject(value) }.getOrNull()
        val title = viewer?.optString("name")?.trim().orEmpty().ifEmpty { context.getString(R.string.nav_viewer) }
        name.text = title
        initial.text = title.substring(0, title.offsetByCodePoints(0, 1)).uppercase()
        val color = runCatching { viewer?.optString("color").orEmpty().toColorInt() }.getOrDefault(Color.rgb(85, 56, 149))
        initial.background = rounded(color, 50).apply { setStroke(dp(4), Color.BLACK) }
    }

    init {
        setBackgroundColor(Color.BLACK)
        isFillViewport = true
        val page = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(24), dp(20), dp(28))
        }
        addView(page, MATCH_PARENT, WRAP_CONTENT)
        page.addView(label(R.string.app_name, 20f).apply {
            typeface = Typeface.create(onest, Typeface.BOLD)
            setCompoundDrawablesWithIntrinsicBounds(R.drawable.brand_mark, 0, 0, 0)
            compoundDrawablePadding = dp(10)
            setPadding(0, 0, 0, dp(24))
        })
        val head = LinearLayout(context).apply { gravity = Gravity.CENTER_VERTICAL }
        val ring = LinearLayout(context).apply {
            background = GradientDrawable(GradientDrawable.Orientation.TL_BR,
                intArrayOf(0xFFE8B84A.toInt(), 0xFFE44890.toInt(), 0xFF775CFF.toInt())).apply {
                shape = GradientDrawable.OVAL
            }
            setPadding(dp(3), dp(3), dp(3), dp(3))
            addView(initial, MATCH_PARENT, MATCH_PARENT)
        }
        head.addView(ring, dp(88), dp(88))
        head.addView(View(context), LinearLayout.LayoutParams(0, 1, 1f))
        head.addView(label(R.string.nav_switch, 13f).apply {
            setPadding(dp(14), 0, dp(14), 0)
            background = rounded(0xFF161A22.toInt(), 24)
            setOnClickListener { select(TouchAction.Profiles) }
            gravity = Gravity.CENTER
            isFocusable = true
        }, WRAP_CONTENT, dp(48))
        page.addView(head, MATCH_PARENT, WRAP_CONTENT)
        name.setPadding(0, dp(12), 0, dp(3))
        page.addView(name)
        page.addView(metrics)
        bind("{}")
        fun group(title: Int, vararg actions: TouchAction) {
            page.addView(label(title, 17f, amber).apply {
                typeface = Typeface.create(onest, Typeface.BOLD)
                setPadding(0, dp(22), 0, dp(10))
            })
            val rows = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                background = rounded(0xFF11141B.toInt(), 18)
            }
            if (title == R.string.touch_servers) {
                val store = ServerStore(context)
                for (address in store.servers()) {
                    val current = address == store.load()
                    rows.addView(label(R.string.touch_servers, 15f, if (current) amber else Color.WHITE).apply {
                        val display = displayAddress(address)
                        text = if (current) context.getString(R.string.touch_current_server, display) else display
                        setPadding(dp(16), dp(12), dp(16), dp(12))
                        minimumHeight = dp(52)
                        if (!current) setOnClickListener { connect(address) }
                    }, MATCH_PARENT, WRAP_CONTENT)
                }
            }
            for (action in actions) {
                val row = LinearLayout(context).apply {
                    gravity = Gravity.CENTER_VERTICAL
                    isFocusable = true
                    setPadding(dp(16), dp(10), dp(16), dp(10))
                    minimumHeight = dp(54)
                    if (action == TouchAction.Library) contentDescription = context.getString(R.string.touch_library)
                    val titleView = label(action.label, 16f).apply {
                        val icon = when (action) {
                            TouchAction.Mine -> R.drawable.nav_mine
                            TouchAction.Library -> R.drawable.nav_library
                            else -> 0
                        }
                        if (icon != 0) {
                            setCompoundDrawablesRelativeWithIntrinsicBounds(icon, 0, 0, 0)
                            compoundDrawablePadding = dp(10)
                        }
                    }
                    addView(titleView, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
                    addView(TextView(context).apply {
                        text = "›"
                        textSize = 22f
                        setTextColor(Color.LTGRAY)
                        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                    })
                    setOnClickListener { select(action) }
                }
                rows.addView(row, MATCH_PARENT, WRAP_CONTENT)
            }
            page.addView(rows, MATCH_PARENT, WRAP_CONTENT)
        }
        group(R.string.nav_media, TouchAction.Mine, TouchAction.Library, TouchAction.Movies,
            TouchAction.Series, TouchAction.Catalog, TouchAction.Videos)
        group(R.string.nav_manage, TouchAction.Settings, TouchAction.Panel)
        group(R.string.touch_servers, TouchAction.Server)
        page.addView(label(R.string.touch_about, 15f, Color.LTGRAY).apply {
            gravity = Gravity.CENTER
            isFocusable = true
            setOnClickListener { select(TouchAction.About) }
        }, MATCH_PARENT, dp(64))
    }
}
