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
    private data class Request(val path: String, val authenticated: Boolean)

    private suspend fun withArtworkServer(
        unavailable: String? = null,
        test: suspend (NativeCatalog, List<Request>) -> Unit,
    ) {
        val png = ByteArrayOutputStream().also {
            Bitmap.createBitmap(2, 2, Bitmap.Config.ARGB_8888).compress(Bitmap.CompressFormat.PNG, 100, it)
        }.toByteArray()
        val requests = CopyOnWriteArrayList<Request>()
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/") { exchange ->
            val path = exchange.requestURI.toString()
            requests += Request(path, exchange.requestHeaders.containsKey("Cookie"))
            if (path == unavailable) {
                exchange.sendResponseHeaders(404, -1)
                exchange.close()
            } else {
                exchange.responseHeaders.set("Content-Type", "image/png")
                exchange.sendResponseHeaders(200, png.size.toLong())
                exchange.responseBody.use { it.write(png) }
            }
        }
        server.start()
        try {
            val api = NativeCatalog("http://127.0.0.1:" + server.address.port) { "viewer=test" }
            test(api, requests)
        } finally {
            server.stop(0)
        }
    }

    @Test fun coalescesOnlyPublicImagesWithoutSharingPrivateArtwork() = runBlocking {
        withArtworkServer { api, requests ->
            val public = "/api/img/w342/p.png"
            val images = List(4) { async { api.image(public) } }.awaitAll()
            assertNotNull(images.first())
            for (image in images) assertSame(api.cachedImage(public), image)
            assertEquals(listOf(Request(public, false)), requests.toList())
            for (privatePath in listOf("$public?signature=test", "/api/files/p.png")) {
                repeat(2) { assertNotNull(api.image(privatePath)) }
                assertNull(api.cachedImage(privatePath))
            }
            assertEquals(listOf(false, true, true, true, true), requests.map { it.authenticated })
        }
    }

    @Test fun eachDisplaySizeFetchesOnlyOneVariantAndReusesWarmArtwork() = runBlocking {
        withArtworkServer { api, requests ->
            val poster = "/api/img/w342/poster.png"
            val small = displayArtworkPath(poster, 136, 204)
            val thumbnail = api.imageForDisplay(poster, small)
            assertNotNull(thumbnail)
            assertEquals(listOf(Request("/api/img/w185/poster.png", false)), requests.toList())
            assertSame(thumbnail, api.imageForDisplay(poster, small))

            val large = displayArtworkPath(poster, 272, 408)
            val full = api.imageForDisplay(poster, large)
            assertNotNull(full)
            assertSame(full, api.imageForDisplay(poster, large))

            val backdrop = "/api/img/w1280/backdrop.png"
            val sizedBackdrop = displayArtworkPath(backdrop, 720, 405)
            assertNotNull(api.imageForDisplay(backdrop, sizedBackdrop))
            assertEquals(listOf(
                Request("/api/img/w185/poster.png", false),
                Request(poster, false),
                Request("/api/img/w780/backdrop.png", false),
            ), requests.toList())
        }
    }

    @Test fun unavailableVariantFallsBackToTheOriginalAndReusesIt() = runBlocking {
        val original = "/api/img/w342/poster.png"
        val small = displayArtworkPath(original, 100, 150)
        withArtworkServer(unavailable = small) { api, requests ->
            val bitmap = api.imageForDisplay(original, small)
            assertNotNull(bitmap)
            assertSame(bitmap, api.imageForDisplay(original, small))
            assertEquals(listOf(Request(small, false), Request(original, false)), requests.toList())
        }
    }

    @Test fun artworkSizingAccountsForCropAndPreservesPrivatePaths() {
        assertEquals("/api/img/w300/frame.png", displayArtworkPath("/api/img/w780/frame.png", 218, 123))
        assertEquals("/api/img/w780/frame.png", displayArtworkPath("/api/img/w1280/frame.png", 218, 400))
        assertEquals("/api/img/w1280/frame.png", displayArtworkPath("/api/img/w1280/frame.png", 900, 506))
        for (path in listOf("/api/img/w342/signed.png?signature=test", "/api/files/poster.png",
            "https://example.invalid/api/img/w342/poster.png", "/api/img/w342/%70oster.png")) {
            assertEquals(path, displayArtworkPath(path, 100, 150))
        }
    }
}
