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
    "/library", "/home-video" -> TouchAction.Library
    "/mine" -> TouchAction.Mine
    else -> TouchAction.More
}

/** Separate Android views keep navigation out of the web page and the video surface. */
class MobileNav(context: Context, select: (TouchAction) -> Unit) : LinearLayout(context) {
    private val tabs = listOf(
        TouchAction.Home to R.drawable.nav_home,
        TouchAction.Discover to R.drawable.nav_discover,
        TouchAction.Search to R.drawable.nav_search,
        TouchAction.Mine to R.drawable.nav_mine,
        TouchAction.More to R.drawable.nav_more,
    )

    init {
        orientation = HORIZONTAL
        setBackgroundColor(Color.rgb(18, 21, 29))
        val dp = resources.displayMetrics.density
        elevation = 6 * dp
        for ((action, icon) in tabs) {
            addView(TextView(context).apply {
                setText(action.label)
                textSize = 11f
                gravity = Gravity.CENTER
                isSingleLine = true
                ellipsize = TextUtils.TruncateAt.END
                isFocusable = true
                val padding = (8 * dp).toInt()
                setPadding(0, padding, 0, padding)
                minHeight = (60 * dp).toInt()
                compoundDrawablePadding = (4 * dp).toInt()
                setCompoundDrawablesWithIntrinsicBounds(null, context.getDrawable(icon)?.mutate(), null, null)
                setOnClickListener { select(action) }
            }, LayoutParams(0, LayoutParams.WRAP_CONTENT, if (action == TouchAction.Discover) 1.82f else 1f))
        }
        update("/")
    }

    fun update(route: String) {
        val selected = tabFor(route)
        tabs.forEachIndexed { index, (action, _) ->
            val item = getChildAt(index) as TextView
            item.isSelected = action == selected || (action == TouchAction.Home && selected == TouchAction.Library)
            val color = if (item.isSelected) Color.rgb(255, 204, 97) else Color.rgb(163, 172, 190)
            item.setTextColor(color)
            item.compoundDrawables[1]?.setTint(color)
        }
    }
}
