package app.torsher.androidtv

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class TouchAccountsTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private fun load(server: String = "https://one.invalid") = TouchAccounts(context, server)

    @Test fun startupAsksUntilChosenAndDefaultCanBeClearedWithoutLosingAccounts() {
        val first = load()
        val primary = first.current
        assertNull(first.default)
        first.add(" Second ", remember = true)
        val reopened = load()
        assertEquals("Second", reopened.current.name)
        assertEquals(reopened.current, reopened.default)
        assertNotEquals(primary.id, reopened.current.id)
        assertFalse(reopened.current.id.contains("Second"))
        reopened.choose(primary.id, remember = false)
        val next = load()
        assertEquals(primary, next.current)
        assertNull(next.default)
        assertEquals(listOf(primary, reopened.current), next.accounts)
    }

    @Test fun accountNamesNeverSelectSessionsAcrossServers() {
        load().add("Same", remember = true)
        val other = load("https://two.invalid")
        assertNull(other.default)
        assertEquals(1, other.accounts.size)
        assertThrows(IllegalArgumentException::class.java) { other.choose(load().current.id, true) }
        other.add("Same", remember = false)
        assertNotEquals(load().current.id, load("https://two.invalid").current.id)
        assertEquals("Same", load().default?.name)
    }
}
