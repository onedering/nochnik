package app.torsher.androidtv

import kotlinx.coroutines.delay
import java.io.EOFException
import java.io.IOException
import java.net.SocketException
import java.net.SocketTimeoutException
import java.net.UnknownHostException

internal fun Throwable.isTemporaryMineFailure() = when (this) {
    is NativeCatalog.Failure -> status in listOf(408, 500, 502, 503, 504)
    is SocketException, is SocketTimeoutException, is UnknownHostException, is EOFException -> true
    else -> false
}

// Share the retry budget across a page. A failed final viewer check must not reload the list.
internal class MineReads(private val pause: suspend (Long) -> Unit = { delay(it) }) {
    private val waits = listOf(350L, 1100L).iterator()

    suspend fun <T> read(load: suspend () -> T): T {
        while (true) {
            try {
                return load()
            } catch (e: IOException) {
                if (!e.isTemporaryMineFailure() || !waits.hasNext()) throw e
                pause(waits.next())
            }
        }
    }
}
