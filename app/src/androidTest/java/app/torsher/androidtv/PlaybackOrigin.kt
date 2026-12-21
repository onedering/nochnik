package app.torsher.androidtv

import android.net.Uri
import java.io.Closeable
import java.io.File
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketException
import java.util.concurrent.FutureTask
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/** Loopback origin with one optional failure mode per test. */
internal class PlaybackOrigin(
    private val files: File,
    private val unavailable: String? = null,
    private val truncateSegmentAt: Int? = null,
) : Closeable {
    private val listener = ServerSocket(0, 4, InetAddress.getByName("127.0.0.1"))
    @Volatile var failures = 0
        private set
    @Volatile var playlists = 0
        private set
    @Volatile var segmentResumeOffset: Int? = null
        private set
    private var segmentTruncated = false
    private val worker = FutureTask {
        while (!listener.isClosed) {
            val client = try {
                listener.accept()
            } catch (e: SocketException) {
                if (listener.isClosed) break else throw e
            }
            client.use(::serve)
        }
    }.also { thread(isDaemon = true, name = "Test playback origin") { it.run() } }

    fun uri(name: String): Uri = Uri.parse("http://127.0.0.1:${listener.localPort}/$name")

    private fun serve(client: Socket) {
        client.soTimeout = 5000
        val reader = client.getInputStream().bufferedReader(Charsets.US_ASCII)
        val name = Regex("GET /(fixture[.]mkv|playlist[.]m3u8|segment[.]ts|next[.]ts) HTTP/1[.]1")
            .matchEntire(reader.readLine().orEmpty())?.groupValues?.get(1) ?: error("Unexpected request")
        val headers = generateSequence { reader.readLine() }.takeWhile { it.isNotEmpty() }.toList()
        val out = client.getOutputStream()
        if (name == unavailable && failures < 4) {
            failures++
            out.write("HTTP/1.1 503 Unavailable\r\nConnection: close\r\nContent-Length: 0\r\n\r\n".toByteArray())
            return
        }
        val bytes = when (name) {
            "playlist.m3u8" -> {
                playlists++
                val original = File(files, name).readText()
                // Reuse the same TS with an explicit timestamp reset at the segment boundary.
                if (unavailable == "next.ts") original.replace(
                    "#EXT-X-ENDLIST", "#EXT-X-DISCONTINUITY\n#EXTINF:12.027,\nnext.ts\n#EXT-X-ENDLIST",
                ).toByteArray() else original.toByteArray()
            }
            "next.ts" -> File(files, "segment.ts").readBytes()
            else -> File(files, name).readBytes()
        }
        val range = headers.firstOrNull { it.startsWith("Range:", true) }
        val start = range?.substringAfter("bytes=")?.substringBefore('-')?.toInt() ?: 0
        val end = range?.substringAfter('-')?.toIntOrNull()?.coerceAtMost(bytes.lastIndex) ?: bytes.lastIndex
        val type = when (name) {
            "playlist.m3u8" -> "application/vnd.apple.mpegurl"
            "segment.ts", "next.ts" -> "video/mp2t"
            else -> "video/x-matroska"
        }
        val status = if (range == null) "200 OK" else
            "206 Partial Content\r\nContent-Range: bytes $start-$end/${bytes.size}"
        val length = end - start + 1
        val head = "HTTP/1.1 $status\r\nConnection: close\r\nCache-Control: no-store\r\n" +
            "Accept-Ranges: bytes\r\nContent-Type: $type\r\nContent-Length: $length\r\n\r\n"
        out.write(head.toByteArray(Charsets.US_ASCII))
        if (name == "segment.ts" && truncateSegmentAt != null) {
            if (!segmentTruncated) {
                check(start == 0 && truncateSegmentAt in 1 until length)
                // Leave Content-Length intact so the client sees a premature end of the body.
                out.write(bytes, start, truncateSegmentAt)
                client.shutdownOutput()
                segmentTruncated = true
                return
            }
            if (segmentResumeOffset == null) segmentResumeOffset = start
        }
        out.write(bytes, start, length)
    }

    override fun close() {
        listener.close()
        worker.get(6, TimeUnit.SECONDS)
    }
}
