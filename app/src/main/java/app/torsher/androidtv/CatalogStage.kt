package app.torsher.androidtv

import android.view.Gravity
import android.view.View
import android.view.View.GONE
import android.view.View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
import android.view.View.VISIBLE
import android.widget.FrameLayout
import android.widget.FrameLayout.LayoutParams
import android.widget.ProgressBar
import androidx.core.view.isVisible

/** Leave the current catalog in place until the WebView can draw the requested title. */
internal class CatalogStage(private val catalog: View, private val web: View) {
    private val cover = FrameLayout(web.context).apply {
        isClickable = true
        visibility = GONE
        addView(ProgressBar(context).apply { isIndeterminate = true },
            LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.CENTER))
    }
    val waiting get() = cover.isVisible
    fun ignoreHistoryUpdate(route: String) = waiting && route.substringBefore('?') == "/"
    private var generation = 0L
    private var transitioning = false
    private val catalogAccessibility = catalog.importantForAccessibility
    private val webAccessibility = web.importantForAccessibility

    // Keep WebView drawable while waiting for its visual state callback. The opaque
    // catalog hides its old frame without relying on drawing a zero-alpha View.
    val view = FrameLayout(web.context).apply {
        addView(web)
        addView(catalog)
        addView(cover)
    }

    fun prepareTitle() {
        cancelTransition()
        transitioning = true
        catalog.visibility = VISIBLE
        catalog.importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        web.importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        web.visibility = VISIBLE
        catalog.alpha = 1f
        cover.visibility = VISIBLE
        cover.alpha = 0f
        cover.animate().alpha(1f).setStartDelay(EnterMillis.toLong()).setDuration(120).start()
    }

    fun showTitle() {
        if (!waiting) return
        val ticket = generation
        cover.animate().cancel()
        cover.visibility = GONE
        web.importantForAccessibility = webAccessibility
        catalog.animate().alpha(0f).setDuration(EnterMillis.toLong()).withEndAction {
            if (ticket == generation) complete()
        }.start()
    }

    fun cancelTransition() {
        if (!transitioning) return
        generation++
        cover.animate().cancel()
        cover.visibility = GONE
        catalog.animate().cancel()
        complete()
    }

    private fun complete() {
        transitioning = false
        catalog.visibility = GONE
        catalog.alpha = 1f
        catalog.importantForAccessibility = catalogAccessibility
        web.importantForAccessibility = webAccessibility
    }
}
