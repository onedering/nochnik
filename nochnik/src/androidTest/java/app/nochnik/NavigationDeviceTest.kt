package app.nochnik

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.core.view.descendants
import app.torsher.androidtv.MobileNav
import app.torsher.androidtv.R as Touch
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/** Exercise the real Android navigation bar and Compose screens on a clean emulator. */
class NavigationDeviceTest {
    @get:Rule val ui = createAndroidComposeRule<NightActivity>()

    private fun tab(index: Int) {
        ui.runOnIdle {
            val root = ui.activity.window.decorView as android.view.ViewGroup
            val nav = root.descendants.filterIsInstance<MobileNav>().single()
            assertTrue(nav.getChildAt(index).performClick())
        }
    }

    private fun label(id: Int) = ui.onNodeWithText(ui.activity.getString(id))

    @Test fun tabsProfileAndConnectionForm() {
        val setup = ui.activity.getString(R.string.setup)
        ui.waitUntil(10_000) { ui.onAllNodesWithText(setup).fetchSemanticsNodes().isNotEmpty() }
        tab(3)
        label(R.string.search).assertIsDisplayed()
        tab(1)
        label(R.string.picks).assertIsDisplayed()
        tab(2)
        label(R.string.pick_file).performScrollTo().assertIsDisplayed()
        tab(4)
        label(Touch.string.stats_watchlist).performClick()
        label(R.string.empty_list).assertIsDisplayed()
        label(R.string.back).performClick()
        label(R.string.settings).performScrollTo().performClick()
        ui.onNodeWithText("RuTracker.org").performScrollTo().assertIsDisplayed()
        ui.runOnIdle { ui.activity.onBackPressedDispatcher.onBackPressed() }
        label(R.string.server).performScrollTo().assertIsDisplayed()
        tab(0)
        label(R.string.setup).assertIsDisplayed()
    }
}
