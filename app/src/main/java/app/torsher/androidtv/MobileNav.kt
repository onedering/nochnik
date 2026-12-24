package app.torsher.androidtv

import android.animation.ObjectAnimator
import android.animation.PropertyValuesHolder
import android.animation.StateListAnimator
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import androidx.compose.ui.graphics.toArgb

internal fun tabFor(route: String): TouchAction = when (route.substringBefore('?').trimEnd('/')) {
    "", "/movies", "/series", "/catalog" -> TouchAction.Home
    "/discover" -> TouchAction.Discover
    "/search" -> TouchAction.Search
    "/library", "/home-video" -> TouchAction.Profile
    "/play" -> TouchAction.Player
    "/mine" -> if (route.contains("section=watchlist") || route.contains("section=watched"))
        TouchAction.Profile else TouchAction.Player
    "/profiles", "/settings", "/profile", "/guest/devices" -> TouchAction.Profile
    else -> if (route.startsWith("/play/")) TouchAction.Player else TouchAction.Home
}

/** Animate the pressed view in place. Navigation never has to wait for an animation. */
internal fun View.pressFeedback(scale: Float = .985f, radius: Int = 16) {
    val mask = GradientDrawable().apply {
        setColor(android.graphics.Color.WHITE)
        cornerRadius = radius * resources.displayMetrics.density
    }
    foreground = RippleDrawable(ColorStateList.valueOf(Palette.accentFill.copy(alpha = .24f).toArgb()), null, mask)
    fun zoom(value: Float, millis: Long) = ObjectAnimator.ofPropertyValuesHolder(
        this, PropertyValuesHolder.ofFloat(View.SCALE_X, value), PropertyValuesHolder.ofFloat(View.SCALE_Y, value)
    ).setDuration(millis)
    stateListAnimator = StateListAnimator().apply {
        addState(intArrayOf(android.R.attr.state_pressed), zoom(scale, 80))
        addState(intArrayOf(), zoom(1f, 140))
    }
}

/** Separate Android views keep navigation out of the web page and the video surface. */
class MobileNav @JvmOverloads constructor(context: Context, select: (TouchAction) -> Unit = {}) : LinearLayout(context) {
    private val tabs = listOf(
        TouchAction.Home to R.drawable.nav_home,
        TouchAction.Discover to R.drawable.nav_discover,
        TouchAction.Player to R.drawable.nav_player,
        TouchAction.Search to R.drawable.nav_search,
        TouchAction.Profile to R.drawable.nav_profile,
    )

    init {
        orientation = HORIZONTAL
        val dp = resources.displayMetrics.density
        elevation = 6 * dp
        for ((action, icon) in tabs) {
            addView(TextView(context).apply {
                setText(action.label)
                textSize = 12f
                typeface = androidx.core.content.res.ResourcesCompat.getFont(context, R.font.onest)
                gravity = Gravity.CENTER
                maxLines = 1
                minLines = 1
                includeFontPadding = false
                contentDescription = context.getString(action.label).replace('\n', ' ')
                ellipsize = TextUtils.TruncateAt.END
                isFocusable = true
                val padding = (8 * dp).toInt()
                setPadding(0, padding, 0, padding)
                minHeight = (60 * dp).toInt()
                compoundDrawablePadding = (4 * dp).toInt()
                setCompoundDrawablesWithIntrinsicBounds(null, context.getDrawable(icon)?.mutate(), null, null)
                pressFeedback(scale = .94f)
                setOnClickListener { select(action) }
            }, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
        }
        update("/")
    }

    fun update(route: String) = updateColors(route, Palette.bg.toArgb(), Palette.accent.toArgb(), Palette.muted.toArgb())

    fun updateColors(route: String, background: Int, active: Int, inactive: Int) {
        setBackgroundColor(background)
        val selected = tabFor(route)
        tabs.forEachIndexed { index, (action, _) ->
            val item = getChildAt(index) as TextView
            item.isSelected = action == selected || (action == TouchAction.Home && selected == TouchAction.Library)
            val color = if (item.isSelected) active else inactive
            item.setTextColor(color)
            item.compoundDrawables[1]?.setTint(color)
        }
    }
}
