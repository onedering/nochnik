package app.torsher.androidtv

import android.content.Context
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.edit

/** One device preference for the shell, catalog and WebView, independent of server and profile. */
internal object TouchTheme {
    private const val KEY = "torsher.light"
    var isLight by mutableStateOf(false)
        private set

    private fun preferences(context: Context) =
        context.getSharedPreferences("torsher", Context.MODE_PRIVATE)

    fun restore(context: Context) {
        isLight = preferences(context).getBoolean(KEY, false)
    }

    fun setLight(context: Context, light: Boolean) {
        preferences(context).edit { putBoolean(KEY, light) }
        isLight = light
    }
}

@Immutable
internal class TouchColors(
    val bg: Color,
    val surface: Color,
    val panel: Color,
    val text: Color,
    val muted: Color,
    val accent: Color,
    val glass: Color,
    val focus: Color,
    val bad: Color,
) {
    // Gold works on a dark background. Use darker amber for text on light surfaces.
    val accentFill = Color(0xFFE8B84A)
    val accentInk = Color(0xFF231800)
}

private val dark = TouchColors(
    bg = Color.Black, surface = Color(0xFF161A22), panel = Color(0xFF101218),
    text = Color(0xFFF2F4F8), muted = Color(0xFF9AA3B2), accent = Color(0xFFE8B84A),
    glass = Color(0x1AF2F4F8), focus = Color.White, bad = Color(0xFFFF7A7A),
)

private val light = TouchColors(
    bg = Color.White, surface = Color(0xFFF3F4F7), panel = Color(0xFFE9EDF3),
    text = Color(0xFF161A22), muted = Color(0xFF515B6C), accent = Color(0xFF805500),
    glass = Color(0x1A161A22), focus = Color(0xFF161A22), bad = Color(0xFFAB2222),
)

internal val Palette get() = if (TouchTheme.isLight) light else dark

internal val Onest = FontFamily(
    Font(R.font.onest, FontWeight.Normal),
    Font(R.font.onest, FontWeight.SemiBold),
)

internal val Gold get() = Palette.accent
internal val ScreenInset = 16.dp
internal val CardRadius = 16.dp
internal const val EnterMillis = 180

/** Animate only the new layer. No outgoing composition or duplicate effects. */
@Composable
internal fun Modifier.enterContent(key: Any): Modifier {
    val progress = remember(key) { Animatable(0f) }
    LaunchedEffect(progress) { progress.animateTo(1f, tween(EnterMillis)) }
    return graphicsLayer {
        alpha = progress.value
        translationY = (1f - progress.value) * 6.dp.toPx()
    }
}
