package app.torsher.androidtv

import android.graphics.Bitmap
import android.net.http.HttpResponseCache
import android.os.SystemClock
import android.util.Log
import androidx.test.platform.app.InstrumentationRegistry
import java.io.ByteArrayOutputStream
import java.net.InetAddress
import java.net.ServerSocket
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class ArtworkDeviceTest {
    @Test fun publicArtworkSurvivesCatalogRecreationWithTheServerOffline(): Unit = runBlocking {
        ArtworkCache.install(InstrumentationRegistry.getInstrumentation().targetContext)
        val image = ByteArrayOutputStream().also {
            Bitmap.createBitmap(342, 513, Bitmap.Config.ARGB_8888)
                .compress(Bitmap.CompressFormat.PNG, 100, it)
        }.toByteArray()
        val path = "/api/img/w342/test" + SystemClock.elapsedRealtimeNanos() + ".png"
        val server = ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"))
        val base = "http://127.0.0.1:" + server.localPort
        val cold = NativeCatalog(base) { error("Public artwork must not request credentials") }
        val serving = async(Dispatchers.IO) {
            server.use {
                it.soTimeout = 10000
                it.accept().use { socket ->
                    socket.soTimeout = 5000
                    val reader = socket.getInputStream().bufferedReader()
                    assertEquals("GET $path HTTP/1.1", reader.readLine())
                    while (true) {
                        val line = reader.readLine() ?: error("Truncated HTTP request")
                        if (line.isEmpty()) break
                        assertFalse(line.startsWith("cookie:", ignoreCase = true))
                    }
                    socket.getOutputStream().use { out ->
                        val header = "HTTP/1.1 200 OK\r\nCache-Control: public, max-age=3600\r\n" +
                            "Content-Type: image/png\r\nContent-Length: ${image.size}\r\nConnection: close\r\n\r\n"
                        out.write(header.toByteArray(Charsets.US_ASCII))
                        out.write(image)
                    }
                }
            }
        }
        val start = SystemClock.elapsedRealtime()
        val first = cold.image(path)
        val coldMs = SystemClock.elapsedRealtime() - start
        assertNotNull(first)
        serving.await()
        val cache = checkNotNull(HttpResponseCache.getInstalled())
        cache.flush()
        val hits = cache.hitCount
        val warm = NativeCatalog(base) { error("No cookies") }
        assertNull(warm.cachedImage(path))
        val reload = SystemClock.elapsedRealtime()
        val second = warm.image(path)
        val warmMs = SystemClock.elapsedRealtime() - reload
        assertEquals(342, second?.width)
        assertTrue(cache.hitCount > hits)
        assertSame(second, warm.image(path))
        Log.i("ArtworkDeviceTest", "coldMs=$coldMs diskMs=$warmMs")
    }
}
