package app.torsher.androidtv

import android.content.Context
import android.graphics.Color
import android.text.TextUtils
import android.view.Gravity
import android.widget.LinearLayout
import android.widget.TextView

internal fun tabFor(route: String): TouchAction = when (route.substringBefore('?').trimEnd('/')) {
    "", "/movies", "/series", "/catalog" -> TouchAction.Home
    "/discover" -> TouchAction.Discover
    "/search" -> TouchAction.Search
    "/library", "/home-video" -> TouchAction.Profile
    "/play" -> TouchAction.Player
    "/mine" -> if (route.contains("section=watchlist")) TouchAction.Profile else TouchAction.Player
    "/profiles", "/settings", "/profile" -> TouchAction.Profile
    else -> if (route.startsWith("/play/")) TouchAction.Player else TouchAction.Home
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
        setBackgroundColor(Color.BLACK)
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
                setOnClickListener { select(action) }
            }, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
        }
        update("/")
    }

    fun update(route: String) {
        val selected = tabFor(route)
        tabs.forEachIndexed { index, (action, _) ->
            val item = getChildAt(index) as TextView
            item.isSelected = action == selected || (action == TouchAction.Home && selected == TouchAction.Library)
            val color = if (item.isSelected) Color.rgb(232, 184, 74) else Color.rgb(163, 172, 190)
            item.setTextColor(color)
            item.compoundDrawables[1]?.setTint(color)
        }
    }
}
