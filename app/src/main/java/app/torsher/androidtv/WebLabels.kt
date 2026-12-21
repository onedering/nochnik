package app.torsher.androidtv

import android.content.Context
import org.json.JSONObject

// Only labels used by Touch overlays cross into the page. The server owns its own translations.
private val overlayLabels = intArrayOf(
    R.string.extras_close, R.string.nav_catalog, R.string.nav_library,
    R.string.nav_movies, R.string.nav_series, R.string.pick_all_years,
    R.string.pick_anime, R.string.pick_another, R.string.pick_any,
    R.string.pick_cartoon_series, R.string.pick_cartoons, R.string.pick_catalog_unavailable,
    R.string.pick_choosing, R.string.pick_decade, R.string.pick_format,
    R.string.pick_genre, R.string.pick_genres_unavailable, R.string.pick_heading,
    R.string.pick_min_rating, R.string.pick_movie, R.string.pick_no_results,
    R.string.pick_popular, R.string.pick_random, R.string.pick_rating,
    R.string.pick_reset, R.string.pick_searching_catalog, R.string.pick_series,
    R.string.pick_years, R.string.touch_home, R.string.touch_menu,
    R.string.web_backward, R.string.web_collection, R.string.web_forward,
    R.string.web_like, R.string.web_like_recent, R.string.web_open,
    R.string.web_pause, R.string.web_play, R.string.web_sections,
    R.string.web_sign_in, R.string.web_title, R.string.web_trailer,
    R.string.web_watch_trailer,
)

internal fun webLabels(context: Context): JSONObject = JSONObject().apply {
    val resources = context.resources
    for (id in overlayLabels) put(resources.getResourceEntryName(id), resources.getString(id))
    TouchLanguage.selected(context).metadata?.let { put("catalogLanguage", it) }
}
