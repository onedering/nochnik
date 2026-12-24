package app.nochnik

import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.PlaybackException
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.BaseDataSource
import androidx.media3.datasource.DataSourceException
import androidx.media3.datasource.DataSpec
import java.io.EOFException
import java.io.InterruptedIOException
import java.net.SocketTimeoutException
import java.util.concurrent.TimeUnit

internal interface VideoBytes {
    val length: Long
    val offset: Long
    val pieceSize: Int
    fun prioritize(first: Int, last: Int)
    fun hasPiece(index: Int): Boolean
    fun readAt(position: Long, buffer: ByteArray, start: Int, count: Int): Int
    val stopped: Boolean
}

@OptIn(UnstableApi::class)
internal class PieceSource(private val video: VideoBytes) : BaseDataSource(false) {
    private var openedUri: Uri? = null
    private var position = 0L
    private var bytesRemaining = 0L
    private var prioritizedPiece = -1

    override fun open(dataSpec: DataSpec): Long {
        transferInitializing(dataSpec)
        checkCanceled()
        if (dataSpec.position > video.length) {
            throw DataSourceException(PlaybackException.ERROR_CODE_IO_READ_POSITION_OUT_OF_RANGE)
        }

        position = dataSpec.position
        val available = video.length - position
        bytesRemaining = if (dataSpec.length == C.LENGTH_UNSET.toLong()) {
            available
        } else {
            minOf(dataSpec.length, available)
        }
        prioritizedPiece = -1
        openedUri = dataSpec.uri
        transferStarted(dataSpec)
        return if (dataSpec.length == C.LENGTH_UNSET.toLong()) available else dataSpec.length
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (length == 0) return 0
        if (bytesRemaining == 0L) return C.RESULT_END_OF_INPUT
        checkCanceled()

        val torrentPosition = video.offset + position
        val piece = (torrentPosition / video.pieceSize).toInt()
        if (prioritizedPiece != piece) {
            val windowSize = minOf(video.length - position, LOOKAHEAD_BYTES)
            val lastPiece = ((torrentPosition + windowSize - 1) / video.pieceSize).toInt()
            video.prioritize(piece, lastPiece)
            prioritizedPiece = piece
        }

        // Recheck verification before crossing from the last byte of one piece to the next.
        val bytesInPiece = video.pieceSize - torrentPosition % video.pieceSize
        val count = minOf(length.toLong(), bytesRemaining, bytesInPiece).toInt()
        val waitStarted = System.nanoTime()
        while (true) {
            checkCanceled()
            if (video.hasPiece(piece)) {
                val read = try {
                    video.readAt(position, buffer, offset, count)
                } catch (_: EOFException) {
                    C.RESULT_END_OF_INPUT
                }
                checkCanceled()
                if (read > 0) {
                    position += read
                    bytesRemaining -= read
                    bytesTransferred(read)
                    return read
                }
            }

            val elapsed = System.nanoTime() - waitStarted
            if (elapsed >= WAIT_TIMEOUT_NS) {
                throw SocketTimeoutException("Timed out reading torrent piece $piece")
            }
            val waitMs = TimeUnit.NANOSECONDS.toMillis(WAIT_TIMEOUT_NS - elapsed) + 1
            try {
                Thread.sleep(minOf(POLL_INTERVAL_MS, waitMs))
            } catch (_: InterruptedException) {
                Thread.currentThread().interrupt()
                throw InterruptedIOException("Torrent video read interrupted")
            }
        }
    }

    override fun getUri(): Uri? = openedUri

    override fun close() {
        val opened = openedUri != null
        openedUri = null
        position = 0
        bytesRemaining = 0
        prioritizedPiece = -1
        if (opened) transferEnded()
    }

    private fun checkCanceled() {
        if (Thread.currentThread().isInterrupted || video.stopped) {
            throw InterruptedIOException("Torrent video read interrupted")
        }
    }

    private companion object {
        const val LOOKAHEAD_BYTES = 4L * 1024 * 1024
        const val POLL_INTERVAL_MS = 50L
        val WAIT_TIMEOUT_NS = TimeUnit.SECONDS.toNanos(20)
    }
}
