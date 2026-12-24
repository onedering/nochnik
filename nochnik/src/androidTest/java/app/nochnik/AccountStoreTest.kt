package app.nochnik

import androidx.test.platform.app.InstrumentationRegistry
import java.util.UUID
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AccountStoreTest {
    @Test
    fun savesReplacesAndClearsAccount() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val name = "test-account-${UUID.randomUUID()}"
        val store = AccountStore(context, name)
        try {
            assertNull(store.load())
            val original = Account("test-key", "тестовый пользователь", "test password 🔑")
            store.save(original)
            assertAccount(original, AccountStore(context, name).load())

            val replacement = Account("new-key", "new-user", "new-password")
            store.save(replacement)
            assertAccount(replacement, AccountStore(context, name).load())

            store.clear()
            assertNull(AccountStore(context, name).load())
        } finally {
            store.clear()
        }
    }

    private fun assertAccount(expected: Account, actual: Account?) {
        val loaded = requireNotNull(actual)
        assertEquals(expected.key, loaded.key)
        assertEquals(expected.user, loaded.user)
        assertEquals(expected.password, loaded.password)
    }
}
