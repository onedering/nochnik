package app.torsher.androidtv

import android.content.Context
import android.util.Base64
import androidx.core.content.edit
import java.io.EOFException
import java.io.IOException
import java.net.InetSocketAddress
import java.net.Socket
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.json.JSONException
import org.json.JSONObject

internal data class HyperHdrSettings(val enabled: Boolean, val host: String) {
    fun save(context: Context) {
        context.getSharedPreferences("hyperhdr", Context.MODE_PRIVATE).edit {
            putString("host", host)
            putBoolean("enabled", enabled && isHyperHdrHost(host))
        }
    }

    companion object {
        fun load(context: Context): HyperHdrSettings {
            val prefs = context.getSharedPreferences("hyperhdr", Context.MODE_PRIVATE)
            val host = prefs.getString("host", "").orEmpty()
            return HyperHdrSettings(prefs.getBoolean("enabled", false) && isHyperHdrHost(host), host)
        }
    }
}

// Never follow redirects or resolve a hostname supplied by a server page.
internal fun isHyperHdrHost(host: String): Boolean {
    val parts = host.split('.')
    if (parts.size != 4) return false
    val octets = parts.map {
        if (it.length !in 1..3 || it.any { c -> c !in '0'..'9' } ||
            (it.length > 1 && it.startsWith('0')) || it.toInt() > 255) return false
        it.toInt()
    }
    return octets[0] == 10 || (octets[0] == 172 && octets[1] in 16..31) ||
        (octets[0] == 192 && octets[1] == 168)
}

internal const val HDR_WIDTH = 96
internal const val HDR_HEIGHT = 54
private const val PRIORITY = 150
private const val TIMEOUT_MS = 1500

internal fun packRgb(pixels: IntArray, rgb: ByteArray) {
    require(rgb.size == pixels.size * 3)
    var index = 0
    for (pixel in pixels) {
        rgb[index++] = (pixel ushr 16).toByte()
        rgb[index++] = (pixel ushr 8).toByte()
        rgb[index++] = pixel.toByte()
    }
}

/** HyperHDR's newline-delimited JSON service. One request in flight, no frame queue. */
internal class HyperHdrConnection(socket: Socket) {
    private val input = socket.getInputStream().buffered()
    private val output = socket.getOutputStream()
    private var transaction = 0
    private var sent = false

    private fun request(command: String, data: JSONObject = JSONObject()): JSONObject {
        data.put("command", command).put("tan", ++transaction)
        output.write((data.toString() + "\n").toByteArray())
        val limit = System.nanoTime() + TIMEOUT_MS * 1_000_000L
        val bytes = java.io.ByteArrayOutputStream()
        while (true) {
            if (bytes.size() >= 256 * 1024 || (bytes.size() % 1024 == 0 && System.nanoTime() > limit)) {
                throw IOException("HyperHDR response limit")
            }
            when (val c = input.read()) {
                -1 -> throw EOFException()
                10 -> break
                else -> bytes.write(c)
            }
        }
        val response = JSONObject(bytes.toString("UTF-8"))
        if (!response.optBoolean("success") || response.optString("command") != command ||
            response.optInt("tan") != transaction) throw IOException("HyperHDR rejected request")
        return response
    }

    fun handshake() {
        val system = request("sysinfo").optJSONObject("info")?.optJSONObject("hyperhdr")
        if (system?.optString("version").isNullOrBlank()) throw IOException("Missing HyperHDR version")
        val sources = request("serverinfo").getJSONObject("info").getJSONArray("priorities")
        for (i in 0 until sources.length()) {
            val source = sources.getJSONObject(i)
            if (source.optInt("priority") == PRIORITY && source.optBoolean("active")) {
                throw IOException("HyperHDR priority occupied")
            }
        }
    }

    fun image(rgb: ByteArray) {
        require(rgb.size == HDR_WIDTH * HDR_HEIGHT * 3)
        request("image", JSONObject()
            .put("origin", "Torsher Touch TV").put("priority", PRIORITY).put("duration", 1000)
            .put("format", "rgb").put("imagewidth", HDR_WIDTH).put("imageheight", HDR_HEIGHT)
            .put("imagedata", Base64.encodeToString(rgb, Base64.NO_WRAP)))
        sent = true
    }

    fun clear() {
        if (sent) request("clear", JSONObject().put("priority", PRIORITY))
    }
}

internal suspend fun checkHyperHdr(host: String): Boolean = withHyperHdr(host) { }

internal suspend fun withHyperHdr(host: String, send: suspend (HyperHdrConnection) -> Unit): Boolean {
    if (!isHyperHdrHost(host)) return false
    return withContext(Dispatchers.IO) {
        try {
            Socket().use { socket ->
                socket.soTimeout = TIMEOUT_MS
                socket.tcpNoDelay = true
                socket.connect(InetSocketAddress(host, 19444), TIMEOUT_MS)
                val receiver = HyperHdrConnection(socket)
                receiver.handshake()
                currentCoroutineContext().ensureActive()
                try {
                    send(receiver)
                } finally {
                    receiver.clear()
                }
            }
            true
        } catch (_: IOException) {
            false
        } catch (_: JSONException) {
            false
        } catch (_: SecurityException) {
            false
        }
    }
}
