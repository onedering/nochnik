package app.torsher.androidtv

import org.junit.Assert.assertEquals
import org.junit.Test

class MobileTest {
    @Test fun tabsTrackNavigation() {
        assertEquals(TouchAction.Home, tabFor("/"))
        assertEquals(TouchAction.Search, tabFor("/search?q=moon"))
        assertEquals(TouchAction.Mine, tabFor("/mine/"))
        assertEquals(TouchAction.Library, tabFor("/library"))
        assertEquals(TouchAction.More, tabFor("/profiles"))
    }

    @Test fun videoFitsAfterRotation() {
        assertEquals(360 to 203, containSize(1920f, 1080f, 360, 800))
        assertEquals(640 to 360, containSize(1920f, 1080f, 800, 360))
    }
}
