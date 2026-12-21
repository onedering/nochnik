package app.torsher.androidtv

import android.content.Context
import android.view.View
import androidx.media3.common.C
import androidx.media3.common.TrackSelectionParameters
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class CatalogStageTest {
    @Test fun highBitrateReadAheadLeavesRoomForCatalogOnSmallHeaps() {
        val mib = 1024 * 1024
        assertEquals(16 * mib, playbackBufferTarget(48L * mib))
        assertEquals(64 * mib, playbackBufferTarget(192L * mib))
        assertNull(playbackBufferTarget(512L * mib))
    }

    private val context = ApplicationProvider.getApplicationContext<Context>()

    @Test fun initialHomeHistoryCannotCancelTheFirstTitleOrHideALoginRedirect() {
        val stage = CatalogStage(View(context), View(context))
        assertFalse(stage.ignoreHistoryUpdate("/"))
        stage.prepareTitle()
        assertTrue(stage.ignoreHistoryUpdate("/"))
        assertTrue(stage.ignoreHistoryUpdate("/?scroll=10"))
        for (page in listOf("/profiles", "/connect", "/guest/login", "/title/movie:1")) {
            assertFalse(stage.ignoreHistoryUpdate(page))
        }
        stage.showTitle()
        assertFalse(stage.ignoreHistoryUpdate("/"))
        stage.prepareTitle()
        stage.cancelTransition()
        assertFalse(stage.ignoreHistoryUpdate("/"))
    }

    @Test fun previousCatalogRemainsVisibleUntilTheWebTitleIsReady() {
        val catalog = View(context)
        val web = View(context)
        val stage = CatalogStage(catalog, web)
        stage.prepareTitle()
        assertTrue(stage.waiting)
        assertEquals(View.VISIBLE, catalog.visibility)
        assertEquals(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS, catalog.importantForAccessibility)
        assertTrue(stage.view.indexOfChild(web) < stage.view.indexOfChild(catalog))
        assertEquals(View.VISIBLE, web.visibility)
        assertEquals(1f, web.alpha)
        assertEquals(1f, catalog.alpha)
        stage.showTitle()
        assertFalse(stage.waiting)
        stage.cancelTransition()
        assertEquals(View.GONE, catalog.visibility)
        assertEquals(1f, web.alpha)
    }

    @Test fun cancellingForAnotherTabRestoresFocusAndIgnoresLateReveal() {
        val catalog = View(context)
        val web = View(context)
        val stage = CatalogStage(catalog, web)
        repeat(5) {
            stage.prepareTitle()
            stage.cancelTransition()
            catalog.visibility = View.VISIBLE
            web.visibility = View.GONE
            stage.showTitle()
            assertFalse(stage.waiting)
            assertEquals(View.VISIBLE, catalog.visibility)
            assertEquals(1f, catalog.alpha)
            assertEquals(View.IMPORTANT_FOR_ACCESSIBILITY_AUTO, catalog.importantForAccessibility)
            assertEquals(View.GONE, web.visibility)
        }
    }

    @Test fun noAutomaticEmbeddedTextTrackWithoutChangingVideoOrAudio() {
        val before = TrackSelectionParameters.DEFAULT.buildUpon().setPreferredAudioLanguage("ru").build()
        val after = playbackTracks(before)
        assertTrue(C.TRACK_TYPE_TEXT in after.disabledTrackTypes)
        assertFalse(C.TRACK_TYPE_VIDEO in after.disabledTrackTypes)
        assertFalse(C.TRACK_TYPE_AUDIO in after.disabledTrackTypes)
        assertEquals(before.preferredAudioLanguages, after.preferredAudioLanguages)
    }
}
