package app.torsher.androidtv

import org.junit.Assert.assertEquals
import org.junit.Test

class MobileTest {
    @Test fun stableUpdatesReplacePreviewsAndIgnoreNewBetaBuilds() {
        val stable = installedTouchRelease("1.11.0", 101100099)!!
        assertEquals("1.11.0", stable.label)
        org.junit.Assert.assertTrue(stable > installedTouchRelease("1.11.0", 101100010)!!)
        org.junit.Assert.assertTrue(stable < installedTouchRelease("1.11.1", 101100101)!!)
        val releases = org.json.JSONArray("""[
            {"tag_name":"v1.13.0","draft":true},
            {"tag_name":"v1.12.1","prerelease":true},
            {"tag_name":"v1.12.0-preview.1"},
            {"tag_name":"v1.11.0"}, {"tag_name":"v1.11.0-preview.10","prerelease":true}
        ]""")
        assertEquals(stable.label, newestRelease(releases, allowPreviews = false)?.label)
        assertEquals("1.12.1", newestRelease(releases, allowPreviews = true)?.label)
    }

    @Test fun releaseOrdering() {
        val current = touchRelease("v1.11.0-preview.4")!!
        org.junit.Assert.assertTrue(current > touchRelease("v1.11.0-preview.3")!!)
        org.junit.Assert.assertTrue(current < touchRelease("v1.11.0-preview.10")!!)
        org.junit.Assert.assertTrue(current < touchRelease("v1.11.0")!!)
        org.junit.Assert.assertTrue(current > touchRelease("v1.10.9")!!)
        org.junit.Assert.assertNull(touchRelease("v1.11.0-preview.5/other"))
    }
    @Test fun tabsTrackNavigation() {
        assertEquals(TouchAction.Home, tabFor("/"))
        assertEquals(TouchAction.Search, tabFor("/search?q=moon"))
        assertEquals(TouchAction.Player, tabFor("/mine/"))
        assertEquals(TouchAction.Profile, tabFor("/mine?section=watchlist"))
        assertEquals(TouchAction.Profile, tabFor("/library"))
        assertEquals(TouchAction.Profile, tabFor("/profiles"))
        assertEquals(TouchAction.Player, tabFor("/mine?section=continue"))
        assertEquals(TouchAction.Player, tabFor("/play/library/1"))
        assertEquals(TouchAction.Profile, tabFor("/profile"))
    }

    @Test fun videoFitsAfterRotation() {
        assertEquals(360 to 203, videoSurfaceSize(1920f, 1080f, 360, 800))
        assertEquals(640 to 360, videoSurfaceSize(1920f, 1080f, 800, 360))
    }
}
