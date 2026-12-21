package app.torsher.androidtv

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import androidx.activity.ComponentActivity
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onRoot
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
