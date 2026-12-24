package app.torsher.androidtv

import android.util.Base64
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.Socket
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class HyperHdrTest {
    @Test fun onlyAcceptsPrivateIpv4Literals() {
        for (ip in listOf("10.0.0.1", "172.16.0.1", "172.31.0.1", "192.168.1.30"))
            assertTrue(ip, isHyperHdrHost(ip))
        for (ip in listOf("172.15.0.1", "172.32.0.1", "127.0.0.1", "8.8.8.8", "169.254.0.2",
            "host.local", "10.1", "10.0.0.300", "10.01.0.1", "10.0.0.1:19444", "10.0.0.-1", "10.1.2.3\n"))
            assertFalse(ip, isHyperHdrHost(ip))
    }

    private val sys = """{"success":true,"command":"sysinfo","tan":1,"info":{"hyperhdr":{"version":"22.0.0"}}}"""
    private val server = """{"success":true,"command":"serverinfo","tan":2,"info":{"priorities":[]}}"""
    private class Peer(vararg replies: String) : Socket() {
        private val responses = (replies.joinToString("\n") + "\n").byteInputStream()
        private val sent = ByteArrayOutputStream()
        override fun getInputStream() = responses
        override fun getOutputStream() = sent
        fun messages() = sent.toString("UTF-8").lineSequence().filter { it.isNotBlank() }.map { JSONObject(it) }.toList()
    }

    @Test fun readOnlyCheckDoesNotTouchTheLedStrip() {
        val peer = Peer(sys, server)
        HyperHdrConnection(peer).apply { handshake(); clear() }
        assertEquals(listOf("sysinfo", "serverinfo"), peer.messages().map { it.getString("command") })
    }

    @Test fun refusesUnrelatedServiceWrongTransactionAndOccupiedPriority() {
        val occupied = server.replace("[]", """[{"priority":150,"active":true}]""")
        for (peer in listOf(Peer(sys.replace("hyperhdr", "other")), Peer(sys, occupied),
            Peer(sys, server.replace(":2,", ":9,")), Peer("""{"success":false,"error":"No Authorization"}"""))) {
            assertThrows(IOException::class.java) { HyperHdrConnection(peer).handshake() }
            assertTrue(peer.messages().none { it.has("imagedata") })
        }
    }

    @Test fun sendsPackedRgbWithALeaseAndClearsOnlyItsOwnPriority() {
        val peer = Peer(sys, server, """{"success":true,"command":"image","tan":3}""",
            """{"success":true,"command":"clear","tan":4}""")
        val client = HyperHdrConnection(peer)
        val pixels = IntArray(HDR_WIDTH * HDR_HEIGHT) { 0xff01a2fe.toInt() }
        val rgb = ByteArray(pixels.size * 3)
        packRgb(pixels, rgb)
        assertArrayEquals(byteArrayOf(1, 0xa2.toByte(), 0xfe.toByte()), rgb.copyOf(3))
        client.handshake()
        client.image(rgb)
        client.clear()
        val messages = peer.messages()
        assertEquals(listOf("sysinfo","serverinfo","image","clear"), messages.map { it.getString("command") })
        val image = messages[2]
        assertEquals(150, image.getInt("priority"))
        assertEquals(1000, image.getInt("duration"))
        assertEquals("rgb", image.getString("format"))
        assertEquals(HDR_WIDTH, image.getInt("imagewidth"))
        assertEquals(HDR_HEIGHT, image.getInt("imageheight"))
        assertArrayEquals(rgb, Base64.decode(image.getString("imagedata"), Base64.NO_WRAP))
        assertEquals(150, messages.last().getInt("priority"))
    }
}
