package app.nochnik

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NightPlayerControlsTest {
    @Test fun sideTapsUseTheOuterFortyPercentOnEachSide() {
        assertEquals(NightSide.Left, nightTapSide(0.39f))
        assertEquals(NightSide.Center, nightTapSide(0.4f))
        assertEquals(NightSide.Center, nightTapSide(0.6f))
        assertEquals(NightSide.Right, nightTapSide(0.61f))
    }

    @Test fun volumeAndBrightnessRequireAnIntentionalVerticalSwipe() {
        assertFalse(isNightAdjustment(1f, 19f, 20f))
        assertFalse(isNightAdjustment(26f, 29f, 20f))
        assertTrue(isNightAdjustment(10f, -23f, 20f))
        assertTrue(isNightAdjustment(-11f, 24f, 20f))
    }

    @Test fun timelineAndSkipClampToTheAvailableDuration() {
        assertEquals(0L, playerTimelineTarget(-0.2f, 90_000L))
        assertEquals(22_500L, playerTimelineTarget(0.25f, 90_000L))
        assertEquals(90_000L, playerTimelineTarget(1.05f, 90_000L))
        assertEquals(0L, playerTimelineTarget(0.5f, -1L))
        assertEquals(0L, playerSeekTarget(-1_000L, 90_000L))
        assertEquals(90_000L, playerSeekTarget(93_000L, 90_000L))
        assertEquals(22_000L, playerSeekTarget(22_000L, -1L))
    }

    @Test fun timestampsIncludeHoursForLongVideos() {
        assertEquals("00:00", nightFormatPosition(-1))
        assertEquals("01:05", nightFormatPosition(65_999))
        assertEquals("1:01:05", nightFormatPosition(3_665_000))
    }
}
