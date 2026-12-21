package app.torsher.androidtv

import org.junit.Assert.assertEquals
import org.junit.Test

class ContainSizeTest {
    @Test fun fillCropsOnlyTheExcessAndStretchMatchesBothDimensions() {
        assertEquals(2560 to 1440, videoSurfaceSize(1920f, 1080f, 2560, 1080, VideoScale.Fill))
        assertEquals(1920 to 1080, videoSurfaceSize(1920f, 1080f, 1080, 1080, VideoScale.Fill))
        assertEquals(1422 to 800, videoSurfaceSize(1920f, 1080f, 360, 800, VideoScale.Fill))
        assertEquals(360 to 800, videoSurfaceSize(1920f, 1080f, 360, 800, VideoScale.Stretch))
        assertEquals(2560 to 1080, videoSurfaceSize(1920f, 1080f, 2560, 1080, VideoScale.Stretch))
    }

    @Test
    fun widerVideoGetsBarsAboveAndBelow() {
        assertEquals(1920 to 803, videoSurfaceSize(1920f, 803f, 1920, 1080))
    }

    @Test
    fun narrowerVideoGetsBarsOnTheSides() {
        assertEquals(1440 to 1080, videoSurfaceSize(1440f, 1080f, 1920, 1080))
    }

    @Test
    fun anamorphicVideoUsesPixelAspect() {
        // DVD 720×576 с пикселем 16:11 — кадр 16:9
        assertEquals(1920 to 1080, videoSurfaceSize(720f * 64f / 45f, 576f, 1920, 1080))
    }
}
