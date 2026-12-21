package app.torsher.androidtv

import android.content.ActivityNotFoundException
import android.content.Intent
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.core.net.toUri
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

internal const val TRAILER_LINK = "torsher-touch://trailer"

internal fun trailerRoute(fragment: String?): TrailerTitle? {
    val path = fragment?.substringBefore('?') ?: return null
    if (!path.startsWith("/title/")) return null
    return TrailerTitle.parse(path.removePrefix("/title/").replace("%3A", ":", ignoreCase = true))
}

/** An external activity never receives the server address, cookies or TMDB credential. */
internal class TrailerLaunch(private val activity: ComponentActivity) {
    private var request: Job? = null

    fun cancel() { request?.cancel() }

    fun open(title: TrailerTitle, stillVisible: () -> Boolean) {
        if (request?.isActive == true || !stillVisible()) return
        request = activity.lifecycleScope.launch {
            val preferEnglish = activity.resources.configuration.locales[0]?.language == "en"
            val url = trailerUrl(title, trailerCredential(activity), preferEnglish)
            if (!activity.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED) || !stillVisible()) return@launch
            try {
                activity.startActivity(Intent(Intent.ACTION_VIEW, url.toUri()).addCategory(Intent.CATEGORY_BROWSABLE))
            } catch (_: ActivityNotFoundException) {
                Toast.makeText(activity, R.string.trailer_install_browser, Toast.LENGTH_LONG).show()
            } catch (_: SecurityException) {
                Toast.makeText(activity, R.string.trailer_link_blocked, Toast.LENGTH_LONG).show()
            }
        }
    }
}
