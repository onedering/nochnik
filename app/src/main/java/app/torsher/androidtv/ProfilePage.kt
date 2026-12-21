package app.torsher.androidtv

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.StateListDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.Button
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.core.graphics.toColorInt
import androidx.core.text.buildSpannedString
import androidx.core.text.color
import androidx.core.text.scale
import androidx.core.view.ViewCompat
import androidx.core.view.doOnNextLayout
import androidx.core.view.isVisible
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.findViewTreeLifecycleOwner
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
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
    var onThemeChanged: () -> Unit = {}
    private var statsJob: Job? = null
    private val ownerControls = mutableListOf<View>()
    private val guestControls = mutableListOf<View>()
    var guestMode = false
        set(value) {
            if (field != value) {
                field = value
                stopStats()
                bind("{}")
            }
            ownerControls.forEach { it.isVisible = !value }
            guestControls.forEach { it.isVisible = value }
        }

    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()
    private val onest = androidx.core.content.res.ResourcesCompat.getFont(context, R.font.onest)

    // Keep focus, scroll and pending viewer/stat requests when the theme changes.
    private val colors = mutableListOf<() -> Unit>()
    private fun <T : View> T.themed(paint: T.() -> Unit): T = apply {
        colors.add { paint() }
    }

    private fun rounded(color: Int, radius: Int) = GradientDrawable().apply {
        setColor(color)
        cornerRadius = dp(radius).toFloat()
    }
    private fun label(id: Int, size: Float, color: (TouchColors) -> Color = TouchColors::text) = TextView(context).apply {
        setText(id)
        textSize = size
        typeface = onest
        gravity = Gravity.CENTER_VERTICAL
    }.themed { setTextColor(color(Palette).toArgb()) }

    private val avatar = ImageView(context).apply {
        setImageResource(R.drawable.nav_profile)
        setPadding(dp(18), dp(18), dp(18), dp(18))
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
    }.themed {
        imageTintList = ColorStateList.valueOf(Palette.accent.toArgb())
        background = rounded(Palette.surface.toArgb(), 50).apply { setStroke(dp(3), Palette.bg.toArgb()) }
    }
    private val ring = LinearLayout(context).apply {
        setPadding(dp(2), dp(2), dp(2), dp(2))
        addView(avatar, MATCH_PARENT, MATCH_PARENT)
    }
    private val name = label(R.string.nav_viewer, 26f).apply {
        typeface = Typeface.create(onest, Typeface.BOLD)
        maxLines = 2
    }
    private val guestBadge = label(R.string.guest_badge, 16f, TouchColors::accent).apply {
        typeface = Typeface.create(onest, Typeface.BOLD)
    }

    private class Stat(val card: LinearLayout, val title: Int, val total: TextView) {
        fun update(count: Long?) {
            val label = card.context.getString(title)
            total.text = count?.toString() ?: card.context.getString(R.string.stats_missing)
            card.contentDescription = if (count == null) label else card.context.getString(R.string.stats_value, label, total.text)
        }
    }

    private fun stat(title: Int, action: TouchAction): Stat {
        val total = label(R.string.stats_missing, 23f).apply {
            typeface = Typeface.create(onest, Typeface.BOLD)
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }
        val card = object : LinearLayout(context) {
            override fun getAccessibilityClassName(): CharSequence = Button::class.java.name
        }.apply {
            orientation = LinearLayout.VERTICAL
            isFocusable = true
            setPadding(dp(14), dp(10), dp(14), dp(12))
            minimumHeight = dp(80)
            contentDescription = context.getString(title)
            addView(LinearLayout(context).apply {
                gravity = Gravity.CENTER_VERTICAL
                addView(total, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
                addView(chevron(TouchColors::accent))
            }, MATCH_PARENT, WRAP_CONTENT)
            addView(label(title, 14f, TouchColors::muted).apply {
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            })
            pressFeedback(scale = .965f)
            setOnClickListener { if (!guestMode) select(action) }
        }.themed { background = rounded(Palette.surface.toArgb(), 16) }
        return Stat(card, title, total)
    }

    private fun chevron(tint: (TouchColors) -> Color) = TextView(context).apply {
        text = "›"
        textSize = 22f
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
    }.themed { setTextColor(tint(Palette).toArgb()) }

    private val watched = stat(R.string.stats_watched, TouchAction.Watched)
    private val watchlist = stat(R.string.stats_watchlist, TouchAction.Mine)
    private val runtime = TextView(context).apply {
        typeface = onest
        textSize = 13f
        minLines = 1
        setPadding(0, dp(6), 0, 0)
    }.themed { setTextColor(Palette.muted.toArgb()) }
    private val metrics = LinearLayout(context).apply {
        ownerControls.add(this)
        orientation = LinearLayout.VERTICAL
        setPadding(0, dp(12), 0, 0)
        addView(LinearLayout(context).apply {
            minimumHeight = dp(84)
            addView(watched.card, LinearLayout.LayoutParams(0, MATCH_PARENT, 1f))
            addView(View(context), dp(10), 1)
            addView(watchlist.card, LinearLayout.LayoutParams(0, MATCH_PARENT, 1f))
        }, MATCH_PARENT, WRAP_CONTENT)
        addView(runtime)
    }

    private fun stopStats() {
        statsJob?.cancel()
        statsJob = null
        bindStats(ProfileStats())
    }

    override fun onDetachedFromWindow() {
        stopStats()
        super.onDetachedFromWindow()
    }

    fun bindStats(json: String) {
        if (guestMode) return
        val data = runCatching { JSONObject(json) }.getOrNull()
        bindStats(ProfileStats.counts(data).copy(
            minutes = data?.optLong("minutes", 0) ?: 0,
            partial = data?.optBoolean("partial") == true,
        ))
    }

    private fun bindStats(data: ProfileStats) {
        watched.update(data.watched)
        watchlist.update(data.watchlist)
        val minutes = data.minutes
        runtime.text = if (minutes > 0) {
            val time = if (minutes >= 60) context.getString(R.string.stats_hours, minutes / 60, minutes % 60)
                else context.getString(R.string.stats_minutes, minutes)
            val title = if (data.partial) R.string.stats_partial else R.string.stats_runtime
            context.getString(R.string.stats_value, context.getString(title), time)
        } else ""
    }

    fun refreshStats(api: NativeCatalog) {
        statsJob?.cancel()
        statsJob = null
        loadStats(api)
    }

    fun loadStats(api: NativeCatalog) {
        if (guestMode || !isAttachedToWindow || statsJob != null) return
        statsJob = findViewTreeLifecycleOwner()?.lifecycleScope?.launch {
            try {
                api.profileStats { stats ->
                    if (isActive && isAttachedToWindow && !guestMode) bindStats(stats)
                }
            } catch (e: CancellationException) {
                // A catalog reset can invalidate counts while the page itself is still active.
                if (isActive) bindStats(ProfileStats())
                throw e
            } catch (_: Exception) {
                if (isActive) bindStats(ProfileStats())
            }
        }
    }

    // evaluateJavascript cannot await a Promise. Only read results for this page instance.
    fun loadStats(web: android.webkit.WebView) {
        if (guestMode) return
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
            if (guestMode || !isAttachedToWindow || !web.isAttachedToWindow) return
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
        val fallback = context.getString(if (guestMode) R.string.guest_badge else R.string.nav_viewer)
        val title = viewer?.takeUnless { it.isNull("name") }?.optString("name")?.trim().orEmpty()
            .ifEmpty { fallback }
        name.text = title
        guestBadge.isVisible = guestMode && title != fallback
        val color = runCatching { viewer?.optString("color").orEmpty().toColorInt() }.getOrDefault(0xFFB97416.toInt())
        ring.background = GradientDrawable(GradientDrawable.Orientation.TL_BR,
            intArrayOf(Palette.accentFill.toArgb(), color)).apply { shape = GradientDrawable.OVAL }
    }

    private fun themeSelector() = RadioGroup(context).apply {
        orientation = LinearLayout.HORIZONTAL
        setPadding(dp(4), dp(4), dp(4), dp(4))
        this.themed { background = rounded(Palette.surface.toArgb(), 24) }
        fun option(title: Int): Int {
            val button = RadioButton(context).apply {
                id = View.generateViewId()
                setText(title)
                typeface = onest
                textSize = 16f
                minimumHeight = dp(48)
                gravity = Gravity.CENTER
                setPadding(dp(6), dp(8), dp(6), dp(8))
                pressFeedback(scale = .97f, radius = 20)
            }.themed {
                val ink = (if (isChecked) Palette.accentInk else Palette.text).toArgb()
                setTextColor(ink)
                buttonTintList = ColorStateList.valueOf(ink)
                val fill = (if (isChecked) Palette.accentFill else Color.Transparent).toArgb()
                background = StateListDrawable().apply {
                    addState(intArrayOf(android.R.attr.state_focused), rounded(fill, 20).apply {
                        setStroke(dp(2), ink)
                    })
                    addState(intArrayOf(), rounded(fill, 20))
                }
            }
            addView(button, RadioGroup.LayoutParams(0, WRAP_CONTENT, 1f))
            return button.id
        }
        val dark = option(R.string.theme_dark)
        val light = option(R.string.theme_light)
        check(if (TouchTheme.isLight) light else dark)
        setOnCheckedChangeListener { _, id ->
            val selectedLight = id == light
            if (selectedLight == TouchTheme.isLight) return@setOnCheckedChangeListener
            TouchTheme.setLight(context, selectedLight)
            applyColors()
            onThemeChanged()
        }
    }

    private fun playerGestures() = Switch(context).apply {
        typeface = onest
        textSize = 16f
        gravity = Gravity.CENTER_VERTICAL
        minimumHeight = dp(48)
        setSingleLine(false)
        switchPadding = dp(12)
        setPadding(dp(16), dp(12), dp(16), dp(12))
        pressFeedback(radius = 18)
        isChecked = PlayerPreferences.gesturesEnabled(context)
        setOnCheckedChangeListener { _, enabled -> PlayerPreferences.setGesturesEnabled(context, enabled) }
    }.themed {
        background = rounded(Palette.surface.toArgb(), 18)
        setTextColor(Palette.text.toArgb())
        text = buildSpannedString {
            append(context.getString(R.string.player_gestures)).append('\n')
            color(Palette.muted.toArgb()) {
                scale(.875f) { append(context.getString(R.string.player_gestures_hint)) }
            }
        }
        thumbTintList = ColorStateList.valueOf(Palette.surface.toArgb())
        trackTintList = ColorStateList(
            arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()),
            intArrayOf(Palette.accent.toArgb(), Palette.muted.toArgb()),
        )
    }

    private fun applyColors() {
        setBackgroundColor(Palette.bg.toArgb())
        colors.forEach { it() }
    }

    private fun section() = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(20), dp(24), dp(20), dp(28))
    }

    private val profile = section()
    private val settings = section()
    private var profileScroll = 0

    private fun showSection(section: LinearLayout, title: Int, scroll: Int) {
        removeAllViews()
        addView(section, MATCH_PARENT, WRAP_CONTENT)
        ViewCompat.setAccessibilityPaneTitle(this, context.getString(title))
        doOnNextLayout { if (section.parent === this) scrollTo(0, scroll) }
    }

    fun closeSettings(): Boolean {
        if (settings.parent !== this) return false
        showSection(profile, R.string.nav_profile, profileScroll)
        return true
    }

    init {
        isVerticalScrollBarEnabled = false
        isFillViewport = true
        addView(profile, MATCH_PARENT, WRAP_CONTENT)
        profile.addView(label(R.string.app_name, 20f).apply {
            typeface = Typeface.create(onest, Typeface.BOLD)
            setCompoundDrawablesWithIntrinsicBounds(R.drawable.brand_mark, 0, 0, 0)
            compoundDrawablePadding = dp(10)
            setPadding(0, 0, 0, dp(24))
        })
        val head = LinearLayout(context).apply { gravity = Gravity.CENTER_VERTICAL }
        head.addView(ring, dp(80), dp(80))
        head.addView(View(context), LinearLayout.LayoutParams(0, 1, 1f))
        head.addView(label(R.string.nav_switch, 13f).apply {
            ownerControls.add(this)
            setPadding(dp(14), 0, dp(14), 0)
            setOnClickListener { if (!guestMode) select(TouchAction.Profiles) }
            pressFeedback(scale = .97f, radius = 24)
            gravity = Gravity.CENTER
            isFocusable = true
        }.themed { background = rounded(Palette.surface.toArgb(), 24) }, WRAP_CONTENT, dp(48))
        head.addView(guestBadge, WRAP_CONTENT, dp(48))
        profile.addView(head, MATCH_PARENT, WRAP_CONTENT)
        name.setPadding(0, dp(12), 0, dp(3))
        profile.addView(name)
        profile.addView(metrics)
        bind("{}")
        fun LinearLayout.heading(title: Int) {
            addView(label(title, 17f, TouchColors::accent).apply {
                typeface = Typeface.create(onest, Typeface.BOLD)
                setPadding(0, dp(if (title == R.string.touch_theme) 8 else 22), 0, dp(10))
            })
        }
        fun LinearLayout.group(title: Int, vararg actions: TouchAction) {
            heading(title)
            val rows = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
                .themed { background = rounded(Palette.surface.toArgb(), 18) }
            if (title == R.string.touch_servers) {
                val store = ServerStore(context)
                for (address in store.servers()) {
                    val current = address == store.load()
                    val tint = if (current) TouchColors::accent else TouchColors::text
                    rows.addView(label(R.string.touch_servers, 15f, tint).apply {
                        val display = displayAddress(address)
                        text = if (current) context.getString(R.string.touch_current_server, display) else display
                        setPadding(dp(16), dp(12), dp(16), dp(12))
                        minimumHeight = dp(52)
                        if (!current) {
                            pressFeedback()
                            setOnClickListener { connect(address) }
                        }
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
                            TouchAction.Movies -> R.drawable.nav_movies
                            TouchAction.Series -> R.drawable.nav_series
                            TouchAction.Catalog -> R.drawable.nav_catalog
                            TouchAction.Videos -> R.drawable.nav_videos
                            TouchAction.Settings, TouchAction.ServerSettings -> R.drawable.nav_settings
                            TouchAction.Language -> R.drawable.nav_language
                            TouchAction.Panel -> R.drawable.nav_panel
                            TouchAction.Accounts -> R.drawable.nav_profile
                            TouchAction.Stock -> R.drawable.nav_home
                            TouchAction.Trailers -> R.drawable.nav_player
                            TouchAction.ImportRatings -> R.drawable.nav_mine
                            TouchAction.GuestDevices -> R.drawable.nav_devices
                            TouchAction.Server -> R.drawable.nav_server
                            else -> 0
                        }
                        if (icon != 0) {
                            setCompoundDrawablesRelativeWithIntrinsicBounds(icon, 0, 0, 0)
                            compoundDrawablePadding = dp(14)
                            this.themed { compoundDrawableTintList = ColorStateList.valueOf(Palette.muted.toArgb()) }
                        }
                    }
                    addView(titleView, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
                    addView(chevron(TouchColors::muted))
                    pressFeedback()
                    setOnClickListener {
                        if (!isVisible) return@setOnClickListener
                        if (action == TouchAction.Settings) {
                            profileScroll = this@ProfilePage.scrollY
                            showSection(settings, R.string.nav_settings, 0)
                        } else select(action)
                    }
                }
                when (action) {
                    TouchAction.Panel, TouchAction.ServerSettings, TouchAction.ImportRatings -> ownerControls.add(row)
                    TouchAction.GuestDevices -> guestControls.add(row)
                    else -> Unit
                }
                rows.addView(row, MATCH_PARENT, WRAP_CONTENT)
            }
            addView(rows, MATCH_PARENT, WRAP_CONTENT)
        }
        profile.group(R.string.nav_media, TouchAction.Mine, TouchAction.Library, TouchAction.Movies,
            TouchAction.Series, TouchAction.Catalog, TouchAction.Videos)
        if (supportsAccounts()) {
            profile.group(R.string.nav_manage, TouchAction.Accounts, TouchAction.Settings, TouchAction.Panel, TouchAction.GuestDevices)
        } else {
            profile.group(R.string.nav_manage, TouchAction.Settings, TouchAction.Panel, TouchAction.GuestDevices)
        }
        profile.group(R.string.touch_servers, TouchAction.Server)
        profile.addView(label(R.string.touch_about, 15f, TouchColors::muted).apply {
            gravity = Gravity.CENTER
            isFocusable = true
            pressFeedback()
            setOnClickListener { select(TouchAction.About) }
        }, MATCH_PARENT, dp(64))
        settings.addView(label(R.string.nav_profile, 16f, TouchColors::accent).apply {
            text = context.getString(R.string.touch_back_label, text)
            minimumHeight = dp(48)
            isFocusable = true
            pressFeedback()
            setOnClickListener { closeSettings() }
        }, WRAP_CONTENT, WRAP_CONTENT)
        settings.addView(label(R.string.nav_settings, 26f).apply {
            typeface = Typeface.create(onest, Typeface.BOLD)
            setPadding(0, dp(8), 0, dp(12))
        })
        settings.heading(R.string.touch_theme)
        settings.addView(themeSelector(), MATCH_PARENT, WRAP_CONTENT)
        settings.heading(R.string.nav_player)
        settings.addView(playerGestures(), MATCH_PARENT, WRAP_CONTENT)
        settings.group(R.string.nav_manage, TouchAction.Language, TouchAction.Stock, TouchAction.Trailers,
            TouchAction.ImportRatings, TouchAction.ServerSettings)
        guestMode = false
        applyColors()
    }
}
