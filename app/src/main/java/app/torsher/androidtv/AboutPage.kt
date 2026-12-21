package app.torsher.androidtv

import android.annotation.SuppressLint
import android.content.Intent
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import androidx.core.net.toUri
import androidx.lifecycle.findViewTreeLifecycleOwner
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.compose.ui.graphics.toArgb
import androidx.core.content.res.ResourcesCompat
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import java.net.URL
import javax.net.ssl.HttpsURLConnection

private const val PROJECT = "https://github.com/onedering/torsher-touch"
private const val VERSION_COMPONENT = "(0|[1-9][0-9]{0,5})"
private val versionPattern = Regex(
    """v?$VERSION_COMPONENT\.$VERSION_COMPONENT\.$VERSION_COMPONENT-([0-9]{3})(?:-beta([1-9][0-9]?))?""",
)
private val legacyVersionPattern = Regex(
    """v?([0-9]{1,6})\.([0-9]{1,6})\.([0-9]{1,6})(?:-preview\.([0-9]{1,6}))?""",
)

internal data class TouchRelease(
    val tag: String,
    val major: Int,
    val minor: Int,
    val patch: Int,
    val revision: Int,
    val prerelease: Int?,
) : Comparable<TouchRelease> {
    override fun compareTo(other: TouchRelease) = compareValuesBy(
        this, other, { it.major }, { it.minor }, { it.patch }, { it.revision },
        { it.prerelease ?: Int.MAX_VALUE },
    )

    val label: String get() = tag.removePrefix("v")
}

internal fun touchRelease(tag: String): TouchRelease? {
    val version = versionPattern.matchEntire(tag)
    if (version != null) {
        val (major, minor, patch, revision, beta) = version.destructured
        val betaNumber = beta.toIntOrNull()
        if (revision == "000" || betaNumber == 99) return null
        return TouchRelease(tag, major.toInt(), minor.toInt(), patch.toInt(), revision.toInt(), betaNumber)
    }

    val (major, minor, patch, preview) = legacyVersionPattern.matchEntire(tag)?.destructured ?: return null
    return TouchRelease(tag, major.toInt(), minor.toInt(), patch.toInt(), 0, preview.toIntOrNull())
}

internal fun installedTouchRelease(version: String, code: Int): TouchRelease? {
    val release = touchRelease(version) ?: return null
    if (release.revision > 0 || release.prerelease != null) return release
    val number = code % 100
    return if (number in 1..98) touchRelease("$version-preview.$number") else release
}

internal fun newestRelease(releases: JSONArray, allowPreviews: Boolean): TouchRelease? =
    (0 until releases.length()).mapNotNull { i ->
        val item = releases.optJSONObject(i) ?: return@mapNotNull null
        if (item.optBoolean("draft") || (!allowPreviews && item.optBoolean("prerelease"))) return@mapNotNull null
        touchRelease(item.optString("tag_name"))?.takeIf { allowPreviews || it.prerelease == null }
    }.maxOrNull()

private fun latestTouchRelease(allowPreviews: Boolean): TouchRelease? {
    val url = URL("https://api.github.com/repos/onedering/torsher-touch/releases?per_page=100")
    val connection = url.openConnection() as HttpsURLConnection
    return try {
        connection.instanceFollowRedirects = false
        connection.useCaches = false
        connection.connectTimeout = 7000
        connection.readTimeout = 9000
        connection.setRequestProperty("Accept", "application/vnd.github+json")
        connection.setRequestProperty("User-Agent", "Torsher-Touch")
        if (connection.responseCode != 200) return null
        val releases = JSONArray(connection.inputStream.bufferedReader().use { it.readText() })
        newestRelease(releases, allowPreviews)
    } finally {
        connection.disconnect()
    }
}

@SuppressLint("SetTextI18n")
class AboutPage @JvmOverloads constructor(activity: android.content.Context, close: () -> Unit = {}) : ScrollView(activity) {
    private var request: Job? = null
    private val amber = Palette.accent.toArgb()
    private val muted = Palette.muted.toArgb()
    private val onest = ResourcesCompat.getFont(context, R.font.onest)
    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()

    private fun label(title: String, size: Float, color: Int = Palette.text.toArgb()) = TextView(context).apply {
        text = title
        typeface = onest
        textSize = size
        setTextColor(color)
        gravity = Gravity.CENTER_VERTICAL
    }

    private fun button(title: String, primary: Boolean = false, action: () -> Unit) =
        label(title, 16f, (if (primary) Palette.accentInk else Palette.text).toArgb()).apply {
            isFocusable = true
            setPadding(dp(16), dp(12), dp(16), dp(12))
            minimumHeight = dp(52)
            background = GradientDrawable().apply {
                setColor((if (primary) Palette.accentFill else Palette.surface).toArgb())
                cornerRadius = dp(16).toFloat()
            }
            if (primary) gravity = Gravity.CENTER
            setOnClickListener { action() }
            layoutParams = LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply {
                topMargin = dp(10)
            }
        }

    private fun open(url: String) {
        try {
            context.startActivity(Intent(Intent.ACTION_VIEW, url.toUri()).addCategory(Intent.CATEGORY_BROWSABLE))
        } catch (_: RuntimeException) {
            Toast.makeText(context, "Не удалось открыть ссылку в браузере", Toast.LENGTH_SHORT).show()
        }
    }

    init {
        isFillViewport = true
        setBackgroundColor(Palette.bg.toArgb())
        val page = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(12), dp(20), dp(32))
        }
        addView(page, MATCH_PARENT, WRAP_CONTENT)
        page.addView(label("‹  Профиль", 16f, amber).apply {
            minimumHeight = dp(48)
            isFocusable = true
            setOnClickListener { close() }
        })
        page.addView(label(context.getString(R.string.app_name), 26f).apply {
            typeface = Typeface.create(onest, Typeface.BOLD)
            setCompoundDrawablesWithIntrinsicBounds(R.drawable.brand_mark, 0, 0, 0)
            compoundDrawablePadding = dp(10)
            setPadding(0, dp(18), 0, dp(4))
        })
        val version = BuildConfig.VERSION_NAME
        val current = installedTouchRelease(version, BuildConfig.VERSION_CODE)
        val allowPreviews = current?.prerelease != null
        page.addView(label(current?.label ?: version, 16f, muted))
        val hint = if (allowPreviews) "Проверка через GitHub включает предварительные сборки."
            else "Проверяются стабильные выпуски на GitHub."
        val status = label(hint, 14f, muted).apply {
            setPadding(0, dp(18), 0, dp(6))
            accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        }
        page.addView(status)
        val check = button("Проверить обновления", true) {
            if (request?.isActive == true) return@button
            status.text = "Проверяем выпуски на GitHub…"
            request = findViewTreeLifecycleOwner()?.lifecycleScope?.launch {
                val latest = withContext(Dispatchers.IO) {
                    runCatching { latestTouchRelease(allowPreviews) }.getOrNull()
                }
                when {
                    latest == null || current == null -> status.text = "Не удалось проверить обновления. Попробуй позже."
                    latest <= current -> status.text = "Установлена актуальная версия."
                    else -> {
                        status.text = "Доступно обновление до ${latest.label}."
                        open("$PROJECT/releases/tag/${latest.tag}")
                    }
                }
            }
        }
        page.addView(check)
        page.addView(button("Все выпуски  ↗") { open("$PROJECT/releases") })
        page.addView(label("О приложении", 19f).apply {
            typeface = Typeface.create(onest, Typeface.BOLD)
            setPadding(0, dp(28), 0, dp(4))
        })
        page.addView(label("Неофициальный клиент для Android на основе Torsher для Android TV.", 15f, muted))
        if (activity is ComponentActivity) {
            page.addView(button("Конфиденциальность") { activity.showPrivacyNotice() })
        }
        page.addView(button("Автор адаптации · onedering  ↗") { open("https://github.com/onedering") })
        page.addView(button("Исходный код · Torsher Touch  ↗") { open(PROJECT) })
        page.addView(button("Оригинальный проект · Torsher  ↗") { open("https://github.com/torsher-app/torsher") })
    }

    fun dispose() {
        request?.cancel()
        request = null
    }
}
