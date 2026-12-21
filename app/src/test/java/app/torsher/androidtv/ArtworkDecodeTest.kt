package app.torsher.androidtv

import android.graphics.Bitmap
import com.sun.net.httpserver.HttpServer
import java.io.ByteArrayOutputStream
import java.net.InetSocketAddress
import java.util.concurrent.CopyOnWriteArrayList
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ArtworkDecodeTest {
    @Test fun coalescesOnlyPublicImagesWithoutSharingPrivateArtwork() = runBlocking {
        val png = ByteArrayOutputStream().also {
            Bitmap.createBitmap(2, 2, Bitmap.Config.ARGB_8888).compress(Bitmap.CompressFormat.PNG, 100, it)
        }.toByteArray()
        val requests = CopyOnWriteArrayList<Boolean>()
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/") { exchange ->
            requests += exchange.requestHeaders.containsKey("Cookie")
            exchange.responseHeaders.set("Content-Type", "image/png")
            exchange.sendResponseHeaders(200, png.size.toLong())
            exchange.responseBody.use { it.write(png) }
        }
        server.start()
        try {
            val api = NativeCatalog("http://127.0.0.1:" + server.address.port) { "viewer=test" }
            val public = "/api/img/w342/p.png"
            val images = List(4) { async { api.image(public) } }.awaitAll()
            assertNotNull(images.first())
            for (image in images) assertSame(api.cachedImage(public), image)
            assertEquals(listOf(false), requests.toList())
            for (privatePath in listOf("$public?signature=test", "/api/files/p.png")) {
                repeat(2) { assertNotNull(api.image(privatePath)) }
                assertNull(api.cachedImage(privatePath))
            }
            assertEquals(listOf(false, true, true, true, true), requests.toList())
        } finally {
            server.stop(0)
        }
    }
}
