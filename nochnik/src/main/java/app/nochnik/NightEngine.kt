package app.nochnik

import java.io.Closeable
import java.io.File
import java.io.IOException
import java.io.InterruptedIOException
import java.io.RandomAccessFile
import java.util.UUID
import org.libtorrent4j.*
import org.libtorrent4j.swig.error_code
import org.libtorrent4j.swig.int_string_map
import org.libtorrent4j.swig.libtorrent
import org.libtorrent4j.swig.load_torrent_limits
import org.libtorrent4j.swig.settings_pack

internal data class VideoEntry(val index: Int, val name: String, val length: Long)

internal class SourceProblem(val reason: Int) : IOException()

internal const val MAX_METADATA = 8 * 1024 * 1024
private const val RESERVE = 512L * 1024 * 1024
private val formats = setOf("mp4", "m4v", "mkv", "webm", "mov", "ts", "m2ts")

// One engine owns one private scratch directory. All native calls run on IO threads.
internal class NightEngine(root: File, private val loopback: Boolean = false) : Closeable {
    private val dir = File(root, UUID.randomUUID().toString())
    private var params: AddTorrentParams? = null
    private var entries = emptyList<VideoEntry>()
    private var session: SessionManager? = null
    private var input: RandomAccessFile? = null
    @Volatile private var closed = false

    private fun checkActive() {
        if (closed || Thread.currentThread().isInterrupted) throw InterruptedIOException()
    }

    private fun openSession(dht: Boolean): SessionManager {
        checkActive()
        val settings = SettingsPack().apply {
            setEnableDht(dht && !loopback)
            setEnableLsd(false)
            setMaxMetadataSize(MAX_METADATA)
            listenInterfaces(if (loopback) "127.0.0.1:0" else "0.0.0.0:0")
            if (!dht || loopback) setDhtBootstrapNodes("")
            if (loopback) setString(settings_pack.string_types.outgoing_interfaces.swigValue(), "127.0.0.1")
            connectionsLimit(50)
            downloadRateLimit(20_000_000)
            uploadRateLimit(1_000_000)
            stopTrackerTimeout(1)
            setBoolean(settings_pack.bool_types.enable_upnp.swigValue(), false)
            setBoolean(settings_pack.bool_types.enable_natpmp.swigValue(), false)
            setBoolean(settings_pack.bool_types.ssrf_mitigation.swigValue(), true)
        }
        val manager = SessionManager(false)
        session = manager
        manager.start(SessionParams(settings))
        return manager
    }

    @Synchronized
    fun resolve(uri: String): List<VideoEntry> {
        require(params == null)
        if (loopback) require(Regex("magnet:[?]xt=urn:btih:[a-fA-F0-9]{40}&x[.]pe=127[.]0[.]0[.]1:[0-9]+").matches(uri))
        if (!uri.startsWith("magnet:?") || uri.length > 8192) throw SourceProblem(R.string.bad_magnet)
        val magnet = try {
            AddTorrentParams.parseMagnetUri(uri)
        } catch (_: IllegalArgumentException) {
            throw SourceProblem(R.string.bad_magnet)
        }
        check(dir.mkdirs())
        val data = try {
            openSession(true).fetchMagnet(uri, 45, dir)
        } finally {
            // Release the metadata-only handle before adding the same hash for playback.
            session?.stop()
            session = null
        }
        checkActive()
        val videos = inspect(data ?: throw SourceProblem(R.string.no_peers))
        if (magnet.trackers.isNotEmpty()) params!!.trackers = magnet.trackers
        params!!.peers(magnet.peers())
        return videos
    }

    @Synchronized
    fun inspect(data: ByteArray): List<VideoEntry> {
        checkActive()
        check(params == null)
        if (data.isEmpty() || data.size > MAX_METADATA) throw SourceProblem(R.string.bad_file)
        check(dir.isDirectory || dir.mkdirs())
        val meta = File(dir, "source.torrent")
        meta.writeBytes(data)
        val ec = error_code()
        val limits = load_torrent_limits().apply {
            setMax_buffer_size(MAX_METADATA)
            setMax_pieces(400_000)
            setMax_decode_depth(64)
        }
        val p = AddTorrentParams(libtorrent.load_torrent_file(meta.absolutePath, ec, limits))
        if (ec.failed()) throw SourceProblem(R.string.bad_file)
        val info = p.torrentInfo ?: throw SourceProblem(R.string.bad_file)
        if (!info.isValid || info.numFiles() !in 1..5000 || info.pieceLength() < 16384) {
            throw SourceProblem(R.string.bad_file)
        }
        val files = info.files()
        val names = int_string_map()
        val videos = buildList {
            for (i in 0 until info.numFiles()) {
                if (files.fileAbsolutePath(i) || files.fileFlags(i).and_(FileStorage.FLAG_SYMLINK).non_zero()) {
                    throw SourceProblem(R.string.bad_file)
                }
                // Never use a peer-provided name as a filesystem path.
                names[i] = "$i.bin"
                val name = files.fileName(i)
                if (!files.padFileAt(i) && files.fileSize(i) > 0 &&
                    name.substringAfterLast('.', "").lowercase() in formats) {
                    add(VideoEntry(i, name, files.fileSize(i)))
                }
            }
        }
        if (videos.isEmpty()) throw SourceProblem(R.string.no_video)
        p.swig().set_renamed_files(names)
        p.urlSeeds = emptyList()
        p.savePath = dir.absolutePath
        params = p
        entries = videos
        return videos
    }

    @Synchronized
    fun start(index: Int, peers: List<TcpEndpoint> = emptyList()): VideoBytes {
        checkActive()
        check(session == null)
        val entry = entries.first { it.index == index }
        if (entry.length > dir.usableSpace - RESERVE) throw SourceProblem(R.string.low_space)
        val p = checkNotNull(params)
        val info = p.torrentInfo
        p.filePriorities(Array(info.numFiles()) { if (it == index) Priority.DEFAULT else Priority.IGNORE })
        p.flags = p.flags.and_(TorrentFlags.PAUSED.inv()).and_(TorrentFlags.AUTO_MANAGED.inv())
        if (loopback) p.trackers = emptyList()
        if (peers.isNotEmpty()) p.peers(peers)
        val manager = openSession(!info.isPrivate)
        val ec = error_code()
        val handle = TorrentHandle(manager.swig().add_torrent(p.swig(), ec))
        if (ec.failed() || !handle.isValid) throw SourceProblem(R.string.bad_file)
        handle.resume()
        val file = File(dir, "$index.bin")
        return object : VideoBytes {
            override val offset = info.files().fileOffset(index)
            override val length = entry.length
            override val pieceSize = info.pieceLength()
            override val stopped get() = closed
            private var window = IntRange.EMPTY

            override fun prioritize(first: Int, last: Int) = synchronized(this@NightEngine) {
                checkActive()
                val next = first..last
                for (i in window) if (i !in next) handle.resetPieceDeadline(i)
                for (i in next) if (i !in window || i == first) {
                    handle.setPieceDeadline(i, (i - first) * 80)
                }
                window = next
            }

            override fun hasPiece(index: Int): Boolean = synchronized(this@NightEngine) {
                checkActive()
                if (handle.havePiece(index)) return true
                if (handle.status().errorCode().isError) throw IOException("Torrent storage error")
                false
            }

            override fun readAt(position: Long, buffer: ByteArray, start: Int, count: Int): Int =
                synchronized(this@NightEngine) {
                    checkActive()
                    if (!file.isFile) return 0
                    val reader = input ?: RandomAccessFile(file, "r").also { input = it }
                    reader.seek(position)
                    reader.read(buffer, start, count)
                }
        }
    }

    @Synchronized
    fun setVisible(visible: Boolean) {
        if (closed) return
        if (visible) session?.resume() else session?.pause()
    }

    fun cancel() { closed = true }

    override fun close() {
        cancel()
        synchronized(this) {
            try {
                input?.close()
            } finally {
                session?.stop()
                session = null
                dir.deleteRecursively()
            }
        }
    }
}
