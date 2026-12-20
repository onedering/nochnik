package app.torsher.androidtv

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

// Цвета из @torsher/tokens
internal object Palette {
    val bg = Color(0xFF000000)
    val surface = Color(0xFF161A22)
    val text = Color(0xFFF2F4F8)
    val muted = Color(0xFF9AA3B2)
    val panel = Color(0xFF101218)
    val accent = Color(0xFFE8B84A)
    val accentInk = Color(0xFF231800)
    val glass = Color(0x1AF2F4F8)
    val focus = Color.White
    val bad = Color(0xFFFF7A7A)
}

internal val Onest = FontFamily(
    Font(R.font.onest, FontWeight.Normal),
    Font(R.font.onest, FontWeight.SemiBold),
)

internal val Gold = Palette.accent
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
