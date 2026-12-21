package app.torsher.androidtv

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.drawable.AdaptiveIconDrawable
import androidx.activity.ComponentActivity
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import java.io.File
import kotlin.math.abs
import org.json.JSONObject
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "ru-w360dp-h640dp-port-mdpi")
class VisualRegressionTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    @Test fun phoneAddress() = shell("phone-address", ShellScreen.Address(""))

    @Test fun themedLauncherPreservesNegativeSpaceAroundPlay() {
        val icon = compose.activity.getDrawable(R.mipmap.ic_launcher) as AdaptiveIconDrawable
        val mask = requireNotNull(icon.monochrome)
        val mono = Bitmap.createBitmap(324, 324, Bitmap.Config.ARGB_8888)
        mask.setBounds(0, 0, 324, 324)
        mask.draw(Canvas(mono))
        fun alpha(x: Int, y: Int) = Color.alpha(mono.getPixel(x * 3, y * 3))
        check(alpha(27, 54) > 240 && alpha(54, 54) > 240)
        check(alpha(38, 54) == 0 && alpha(72, 54) == 0 && alpha(54, 39) == 0)

        // Inspect both launcher treatments under a 72 dp round mask in the local test report.
        val preview = Bitmap.createBitmap(480, 240, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(preview)
        for (center in listOf(120f, 360f)) {
            canvas.save()
            canvas.translate(center - 162, -42f)
            canvas.clipPath(Path().apply { addCircle(162f, 162f, 108f, Path.Direction.CW) })
            if (center < 240) {
                canvas.drawColor(compose.activity.getColor(R.color.touch_icon_background))
                canvas.drawBitmap(mono, 0f, 0f, Paint())
            } else {
                canvas.drawColor(Color.DKGRAY)
                mask.setTint(Color.LTGRAY)
                mask.draw(canvas)
            }
            canvas.restore()
        }
        val reports = File(requireNotNull(System.getProperty("visual.reportDir"))).apply { mkdirs() }
        preview.writePng(File(reports, "launcher-round.actual.png"))
    }

    @Test fun phonePlayerStats() {
        compose.runOnIdle {
            val menu = PlayerMenuView(compose.activity)
            compose.activity.setContentView(menu)
            menu.show(stats = { PlaybackStats(true, 3840, 2160, 7250, 2381, 2, 975, VideoProgress(56000, 1272, 9)) })
        }
        compose.onNodeWithText("Статистика").performClick()
        compose.onNodeWithText("Скопировать сводку").assertExists()
        checkImage("phone-player-stats")
    }

    @Config(qualifiers = "ru-w640dp-h240dp-land-mdpi")
    @Test fun compactError() = shell(
        "compact-error",
        ShellScreen.Address("example.invalid", compose.activity.getString(R.string.shell_errors_invalid)),
    )

    @Config(qualifiers = "ru-w1024dp-h768dp-land-mdpi")
    @Test fun tabletServers() = shell(
        "tablet-servers",
        ShellScreen.Address("", servers = listOf("https://one.invalid", "https://two.invalid")),
    )

    @Test fun phoneTitle() {
        val catalog = NativeCatalog(
            base = "https://example.invalid",
            cookieFor = { null },
            jsonLoader = { uri ->
                when (uri.path) {
                    "/api/profiles" -> JSONObject(
                        """{"selected":true,"currentId":"test","items":[{"id":"test","language":"ru-RU"}]}"""
                    )
                    "/api/catalog/titles/1" -> JSONObject(
                        """{"title":"Дорога к звёздам","hasSources":true,"year":2026,"overview":"Путешествие к далёкой планете."}"""
                    )
                    "/api/catalog/titles/1/extras" -> JSONObject()
                    else -> error("Unexpected request ${uri.path}")
                }
            },
        )
        compose.setContent { NativeTitle(catalog, "1", {}, {}, {}) {} }
        compose.waitUntil(timeoutMillis = 5_000) {
            compose.onAllNodesWithText("Смотреть").fetchSemanticsNodes().isNotEmpty()
        }
        checkImage("phone-title")
    }

    private fun shell(name: String, screen: ShellScreen) {
        compose.setContent { ShellApp(screen, {}, {}, {}) }
        checkImage(name)
    }

    private fun checkImage(name: String) {
        val actual = compose.onRoot().captureToImage().asAndroidBitmap()
        val reports = File(requireNotNull(System.getProperty("visual.reportDir"))).apply { mkdirs() }
        actual.writePng(File(reports, "$name.actual.png"))
        val resource = requireNotNull(javaClass.getResourceAsStream("/visual/$name.png")) {
            "Missing baseline for $name. Inspect the actual image before adding it."
        }
        val expected = resource.use { requireNotNull(BitmapFactory.decodeStream(it)) }
        val width = actual.width
        val height = actual.height
        expected.writePng(File(reports, "$name.expected.png"))
        val pixels = width * height
        val diff = IntArray(pixels)
        var changed = 0
        if (width != expected.width || height != expected.height) {
            diff.fill(Color.MAGENTA)
            changed = pixels
        } else {
            val before = IntArray(pixels)
            expected.getPixels(before, 0, width, 0, 0, width, height)
            actual.getPixels(diff, 0, width, 0, 0, width, height)
            for (i in diff.indices) {
                val a = before[i]
                val b = diff[i]
                val different = abs(Color.red(a) - Color.red(b)) > 3 ||
                    abs(Color.green(a) - Color.green(b)) > 3 ||
                    abs(Color.blue(a) - Color.blue(b)) > 3 ||
                    abs(Color.alpha(a) - Color.alpha(b)) > 3
                if (different) changed++
                diff[i] = if (different) Color.MAGENTA else Color.TRANSPARENT
            }
        }
        Bitmap.createBitmap(diff, width, height, Bitmap.Config.ARGB_8888)
            .writePng(File(reports, "$name.diff.png"))
        check(width == expected.width && height == expected.height) {
            "$name size changed from ${expected.width}x${expected.height} to ${width}x$height"
        }
        check(changed <= pixels / 2000) {
            "$name changed $changed of $pixels pixels (limit ${pixels / 2000}). See visual reports."
        }
    }

    private fun Bitmap.writePng(file: File) {
        file.outputStream().use { check(compress(Bitmap.CompressFormat.PNG, 100, it)) }
    }
}
