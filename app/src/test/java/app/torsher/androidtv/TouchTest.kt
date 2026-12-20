package app.torsher.androidtv

import org.junit.Assert.*
import org.junit.Test

class TouchTest {
    @Test fun panelLinks() {
        val base = "https://media.example:8443/torsher"
        assertEquals(base, normalizeAddress("$base/panel/"))
        assertEquals("$base/panel/", panelUrl(base))
        assertTrue(allowsPanelUrl(base, "$base/panel/settings?tab=1"))
        assertFalse(allowsPanelUrl(base, "$base/panel/../private"))
        assertFalse(allowsPanelUrl(base, "$base/panel-test"))
        assertFalse(allowsPanelUrl(base, "https://media.example/torsher/panel/"))
        assertFalse(allowsPanelUrl(base, "javascript:alert(1)"))
        assertFalse(allowsPanelUrl(base, "https://media.example:8443@evil.example/torsher/panel/"))
        assertFalse(allowsPanelUrl(base, "https://media.example.evil.example:8443/torsher/panel/"))
        assertNull(normalizeAddress("https://user:pass@media.example"))
    }
}
