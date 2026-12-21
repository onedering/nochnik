package app.torsher.androidtv

import org.json.JSONArray
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MobileTest {
    @Test fun stableUpdatesIgnoreDraftsAndPrereleases() {
        val releases = JSONArray("""[
            {"tag_name":"v2.0.0-001","draft":true},
            {"tag_name":"v1.13.0-001","prerelease":true},
            {"tag_name":"v1.12.0-preview.1"},
            {"tag_name":"v1.12.1-102-beta1"},
            {"tag_name":"v1.11.10-002-beta99"},
            {"tag_name":"v1.11.0-002"},
            {"tag_name":"v1.11.0"}
        ]""")
        assertEquals("1.11.0-002", newestRelease(releases, allowPreviews = false)?.label)
        assertEquals("1.13.0-001", newestRelease(releases, allowPreviews = true)?.label)
    }

    @Test fun releaseOrderingUsesServerVersionRevisionAndBetaNumber() {
        val tags = listOf(
            "v1.9.9-999",
            "v1.11.0-001",
            "v1.11.0-002",
            "v1.11.0-003-beta1",
            "v1.11.0-003-beta9",
            "v1.11.0-003-beta10",
            "v1.11.0-003-beta98",
            "v1.11.0-003",
            "v1.11.0-099",
            "v1.11.0-100",
            "v1.11.0-999",
            "v1.11.1-001-beta1",
            "v1.12.0-001",
            "v2.0.0-001",
        )
        val ordered = tags.reversed().map { touchRelease(it)!! }.sorted()
        assertEquals(tags, ordered.map { it.tag })
    }

    @Test fun installedVersionUsesTheCodeOnlyForLegacyBareNames() {
        val legacyPreview = installedTouchRelease("1.11.0", 101100010)!!
        val legacyStable = installedTouchRelease("1.11.0", 101100099)!!
        val firstRevision = installedTouchRelease("1.11.0-001", 101100100)!!
        val nextRevision = installedTouchRelease("1.11.0-002", 101100101)!!
        val beta = installedTouchRelease("1.11.0-003-beta1", 101100199)!!
        assertEquals(touchRelease("1.11.0-preview.10"), legacyPreview)
        assertEquals(touchRelease("1.11.0-preview.10"), installedTouchRelease("1.11.0-preview.10", 101100099))
        assertEquals(touchRelease("1.11.0"), legacyStable)
        assertTrue(touchRelease("v1.11.0-preview.9")!! < legacyPreview)
        assertTrue(legacyPreview < legacyStable)
        assertTrue(legacyStable < firstRevision)
        assertTrue(firstRevision < nextRevision)
        assertNull(nextRevision.prerelease)
        assertEquals(1, beta.prerelease)
        assertEquals("1.11.0-002", nextRevision.label)
        assertEquals("1.11.0-003-beta1", beta.label)
        assertEquals("1.11.0-003-beta1", touchRelease("v1.11.0-003-beta1")?.label)
    }

    @Test fun malformedReleaseTagsAreRejected() {
        val invalidTags = listOf(
            "v01.11.0-001",
            "v1.011.0-001",
            "v1.11.00-001",
            "v1.11.0-000",
            "v1.11.0-1",
            "v1.11.0-0001",
            "v1.11.0-001-beta",
            "v1.11.0-001-beta0",
            "v1.11.0-001-beta01",
            "v1.11.0-001-beta99",
            "v1.11.0-001-beta100",
            "v1.11.0-001-preview.1",
            "v1.11.0-001-beta1/other",
            "v1.11.0-preview.5/other",
        )
        invalidTags.forEach { assertNull(it, touchRelease(it)) }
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
