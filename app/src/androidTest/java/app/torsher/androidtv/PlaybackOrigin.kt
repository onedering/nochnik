package app.torsher.androidtv

import android.net.Uri
import java.io.Closeable
import java.io.File
import java.io.RandomAccessFile
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketException
import java.net.SocketTimeoutException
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
    @Volatile private var activeClient: Socket? = null
    @Volatile var failures = 0
        private set
    @Volatile var playlists = 0
        private set
    @Volatile var segmentResumeOffset: Long? = null
        private set
    private var segmentTruncated = false
    private val worker = FutureTask {
        while (!listener.isClosed) {
            val client = try {
                listener.accept()
            } catch (e: SocketException) {
                if (listener.isClosed) break else throw e
            }
            activeClient = client
            try {
                client.use { if (!listener.isClosed) serve(it) }
            } catch (_: SocketException) {
                // A seek or release can cancel a partially read response.
            } catch (_: SocketTimeoutException) {
                // A client can disconnect before sending its full request.
            } finally {
                activeClient = null
            }
        }
    }.also { thread(isDaemon = true, name = "Test playback origin") { it.run() } }

    fun uri(name: String): Uri = Uri.parse("http://127.0.0.1:${listener.localPort}/$name")

    private fun serve(client: Socket) {
        client.soTimeout = 5000
        val reader = client.getInputStream().bufferedReader(Charsets.US_ASCII)
        val request = reader.readLine() ?: return
        val name = Regex("GET /(fixture[.]mkv|playlist[.]m3u8|segment[.]ts|next[.]ts) HTTP/1[.]1")
            .matchEntire(request)?.groupValues?.get(1) ?: error("Unexpected request")
        val headers = generateSequence { reader.readLine() }.takeWhile { it.isNotEmpty() }.toList()
        val out = client.getOutputStream()
        if (name == unavailable && failures < 4) {
            failures++
            out.write("HTTP/1.1 503 Unavailable\r\nConnection: close\r\nContent-Length: 0\r\n\r\n".toByteArray())
            return
        }
        val file = File(files, if (name == "next.ts") "segment.ts" else name)
        if (name == "playlist.m3u8") playlists++
        // The second-segment failure test reuses the TS with an explicit timestamp reset.
        val extendedPlaylist = if (name == "playlist.m3u8" && unavailable == "next.ts") {
            file.readText().replace(
                "#EXT-X-ENDLIST", "#EXT-X-DISCONTINUITY\n#EXTINF:12.027,\nnext.ts\n#EXT-X-ENDLIST",
            ).toByteArray()
        } else null
        val size = extendedPlaylist?.size?.toLong() ?: file.length()
        val rangeHeader = headers.firstOrNull { it.startsWith("Range:", true) }?.substringAfter(':')?.trim()
        val range = if (rangeHeader == null) 0L until size else byteRange(rangeHeader, size)
        if (range == null) {
            val head = "HTTP/1.1 416 Range Not Satisfiable\r\nConnection: close\r\n" +
                "Content-Range: bytes */$size\r\nContent-Length: 0\r\n\r\n"
            out.write(head.toByteArray(Charsets.US_ASCII))
            return
        }
        val type = when (name) {
            "playlist.m3u8" -> "application/vnd.apple.mpegurl"
            "segment.ts", "next.ts" -> "video/mp2t"
            else -> "video/x-matroska"
        }
        val status = if (rangeHeader == null) "200 OK" else
            "206 Partial Content\r\nContent-Range: bytes ${range.first}-${range.last}/$size"
        val length = range.last - range.first + 1
        val head = "HTTP/1.1 $status\r\nConnection: close\r\nCache-Control: no-store\r\n" +
            "Accept-Ranges: bytes\r\nContent-Type: $type\r\nContent-Length: $length\r\n\r\n"
        out.write(head.toByteArray(Charsets.US_ASCII))
        val truncate = name == "segment.ts" && truncateSegmentAt != null && !segmentTruncated
        val bodyLength = if (truncate) {
            val cutoff = checkNotNull(truncateSegmentAt).toLong()
            check(range.first == 0L && cutoff in 1L until length)
            // Leave Content-Length intact so the client sees a premature end of the body.
            cutoff
        } else length
        if (name == "segment.ts" && segmentTruncated && segmentResumeOffset == null) {
            segmentResumeOffset = range.first
        }
        if (extendedPlaylist != null) {
            out.write(extendedPlaylist, range.first.toInt(), bodyLength.toInt())
        } else {
            RandomAccessFile(file, "r").use { input ->
                input.seek(range.first)
                val buffer = ByteArray(64 * 1024)
                var remaining = bodyLength
                while (remaining > 0) {
                    val count = minOf(remaining, buffer.size.toLong()).toInt()
                    input.readFully(buffer, 0, count)
                    out.write(buffer, 0, count)
                    remaining -= count
                }
            }
        }
        if (truncate) {
            client.shutdownOutput()
            segmentTruncated = true
        }
    }

    private fun byteRange(header: String, size: Long): LongRange? {
        val match = Regex("bytes=([0-9]*)-([0-9]*)", RegexOption.IGNORE_CASE).matchEntire(header) ?: return null
        val (first, last) = match.destructured
        if (first.isEmpty()) {
            val suffix = last.toLongOrNull()?.takeIf { it > 0 && size > 0 } ?: return null
            return (size - suffix).coerceAtLeast(0L) until size
        }
        val start = first.toLongOrNull() ?: return null
        if (start >= size) return null
        val end = if (last.isEmpty()) size - 1 else last.toLongOrNull()?.coerceAtMost(size - 1) ?: return null
        return (start..end).takeUnless { it.isEmpty() }
    }

    override fun close() {
        listener.close()
        activeClient?.close()
        worker.get(6, TimeUnit.SECONDS)
    }
}
