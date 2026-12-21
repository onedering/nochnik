package app.torsher.androidtv

import androidx.media3.common.Player
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PlaybackMetricsTest {
    private var now = 1_000L
    private val reports = mutableListOf<String>()
    private fun load(hls: Boolean = false) = PlaybackMetrics(hls, { now }) { reports += it }

    @Test fun liveStatsSeparateStartupAndOpenStallsEvenWithoutLogging() {
        val metrics = PlaybackMetrics(true, { now }, report = null)
        fun read() = metrics.snapshot(0, 0, -1, null)
        metrics.update(Player.STATE_BUFFERING, true)
        now += 800
        assertEquals(PlaybackStats(true, 0, 0, 0, null, 0, 0, null), read())
        metrics.onRenderedFirstFrame()
        metrics.update(Player.STATE_READY, true)
        metrics.update(Player.STATE_BUFFERING, true)
        now += 500
        assertEquals(500L, read().stallMs)
        now += 400
        metrics.update(Player.STATE_READY, true)
        now += 1_000
        assertEquals(PlaybackStats(true, 0, 0, 0, 800, 1, 900, null), read())
    }

    @Test fun releaseReportsVideoCountersOnceWithoutPlaybackPosition() {
        val metrics = load()
        metrics.finish(video = VideoProgress(positionMs = 123456, renderedFrames = 245, droppedFrames = 2))
        metrics.finish(video = VideoProgress(positionMs = 234567, renderedFrames = 268, droppedFrames = 4))
        assertEquals(
            "mode=direct event=release firstFrameMs=none startupBufferMs=0 stalls=0 stallMs=0 " +
                "renderedFrames=245 droppedFrames=2",
            reports.single(),
        )
    }

    @Test fun directMeasuresFirstRenderOnceAndClosesAnOpenStallOnRelease() {
        val metrics = load()
        now = 1_008
        metrics.update(Player.STATE_BUFFERING, true)
        now = 1_035
        metrics.update(Player.STATE_READY, true)
        assertNull(metrics.firstFrameMs)
        now = 1_060
        metrics.onRenderedFirstFrame()
        now = 1_080
        metrics.onRenderedFirstFrame()
        now = 1_100
        metrics.update(Player.STATE_BUFFERING, true)
        now = 1_120
        metrics.update(Player.STATE_BUFFERING, true)
        now = 1_140
        metrics.update(Player.STATE_READY, true)
        now = 1_200
        metrics.update(Player.STATE_BUFFERING, true)
        now = 1_255
        metrics.finish()

        assertEquals(60L, metrics.firstFrameMs)
        assertEquals(
            listOf(
                "mode=direct event=firstFrame firstFrameMs=60 startupBufferMs=27",
                "mode=direct event=release firstFrameMs=60 startupBufferMs=27 stalls=2 stallMs=95",
            ),
            reports,
        )
    }

    @Test fun hlsRenderingBeforeReadyDoesNotTurnInitialBufferingIntoAStall() {
        val metrics = load(hls = true)
        metrics.update(Player.STATE_BUFFERING, false)
        now = 1_030
        metrics.update(Player.STATE_BUFFERING, true)
        now = 1_080
        metrics.onRenderedFirstFrame()
        metrics.update(Player.STATE_BUFFERING, true)
        now = 1_100
        metrics.update(Player.STATE_READY, true)
        metrics.finish()

        assertEquals(
            "mode=hls event=release firstFrameMs=80 startupBufferMs=50 stalls=0 stallMs=0",
            reports.last(),
        )
    }

    @Test fun pauseAndSeekEndStallsAndWaitingToResumeIsExcluded() {
        val metrics = load()
        metrics.onRenderedFirstFrame()
        metrics.update(Player.STATE_READY, true)
        now = 1_010
        metrics.update(Player.STATE_BUFFERING, true)
        now = 1_020
        metrics.update(Player.STATE_BUFFERING, false)
        now = 1_300
        metrics.update(Player.STATE_BUFFERING, true)
        now = 1_400
        metrics.update(Player.STATE_READY, true)
        now = 1_410
        metrics.update(Player.STATE_BUFFERING, true)
        now = 1_450
        metrics.seek()
        metrics.update(Player.STATE_BUFFERING, true)
        now = 1_800
        metrics.update(Player.STATE_READY, true)
        metrics.seek()
        metrics.update(Player.STATE_BUFFERING, true)
        now = 2_000
        metrics.onRenderedFirstFrame()
        metrics.finish()

        assertEquals(2, reports.size)
        assertEquals(
            "mode=direct event=release firstFrameMs=0 startupBufferMs=0 stalls=2 stallMs=50",
            reports.last(),
        )
    }

    @Test fun earlySeekExcludesItsWaitButKeepsElapsedTimeToFirstRender() {
        val metrics = load()
        metrics.update(Player.STATE_BUFFERING, true)
        now = 1_050
        metrics.seek()
        metrics.update(Player.STATE_BUFFERING, true)
        now = 1_250
        metrics.onRenderedFirstFrame()

        assertEquals("mode=direct event=firstFrame firstFrameMs=250 startupBufferMs=50", reports.single())
    }

    @Test fun reportResumeReadinessSeparatelyFromFrameZeroAndIgnoreLateConfirmation() {
        val metrics = load(hls = true)
        now = 1_100
        metrics.onRenderedFirstFrame()
        now = 1_300
        metrics.seek()
        now = 1_780
        metrics.seekReady(1_300)
        assertEquals("mode=hls event=seekReady seekMs=480 fromLoadMs=780", reports.last())
        assertEquals(100L, metrics.firstFrameMs)
        metrics.finish()
        metrics.seekReady(1_300)
        assertEquals(3, reports.size)
    }

    @Test fun staleCallbacksCannotReportForAReplacedLoadAndErrorEndsNewLoadOnce() {
        val old = load()
        old.update(Player.STATE_BUFFERING, true)
        now = 1_100
        old.finish()
        val next = load(hls = true)
        now = 1_150
        old.update(Player.STATE_READY, true)
        old.onRenderedFirstFrame()
        old.finish(error = true)
        assertNull(old.firstFrameMs)
        next.onRenderedFirstFrame()
        next.update(Player.STATE_READY, true)
        now = 1_200
        next.update(Player.STATE_BUFFERING, true)
        now = 1_275
        next.finish(error = true)
        next.finish()
        assertEquals(
            listOf(
                "mode=direct event=release firstFrameMs=none startupBufferMs=100 stalls=0 stallMs=0",
                "mode=hls event=firstFrame firstFrameMs=50 startupBufferMs=0",
                "mode=hls event=error firstFrameMs=50 startupBufferMs=0 stalls=1 stallMs=75",
            ),
            reports,
        )
    }
}
