package app.nochnik

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "ru-w360dp-h640dp-port")
class NightPlayerGesturesTest {
    @get:Rule val ui = createAndroidComposeRule<ComponentActivity>()

    @Test fun sideDoubleTapsSkipAndCenterTapTogglesControls() {
        val seeks = mutableListOf<Long>()
        var toggles = 0
        ui.setContent {
            Box(Modifier.fillMaxSize().testTag("video")) {
                NightVideoGestures(
                    visible = false,
                    canSkip = true,
                    toggleControls = { toggles++ },
                    skip = { seeks.add(it) },
                    startAdjustment = { null },
                    onAdjusting = {},
                )
            }
        }

        ui.onNodeWithTag("video").performTouchInput {
            val left = Offset(width * 0.2f, center.y)
            click(left)
            click(left)
            val right = Offset(width * 0.8f, center.y)
            click(right)
            click(right)
            click(center)
        }

        ui.runOnIdle {
            assertEquals(listOf(-10_000L, 10_000L), seeks)
            assertEquals(1, toggles)
        }
    }
}
