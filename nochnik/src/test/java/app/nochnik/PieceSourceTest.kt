package app.nochnik

import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSourceException
import androidx.media3.datasource.DataSpec
import java.io.EOFException
import java.io.InterruptedIOException
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@OptIn(UnstableApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class PieceSourceTest {
    @Test
    fun seekRangeStopsAtPieceBoundariesAndUsesFileRelativePositions() {
        val video = FakeVideo()
        val source = PieceSource(video)
        val buffer = ByteArray(9)
        try {
            val spec = dataSpec(position = 1, length = 6)
            assertEquals(6L, source.open(spec))
            assertEquals(spec.uri, source.getUri())
            assertEquals(1, source.read(buffer, 1, 8))
            assertEquals(2, source.read(buffer, 2, 2))
            assertEquals(3, source.read(buffer, 4, 5))
            assertEquals(C.RESULT_END_OF_INPUT, source.read(buffer, 0, 1))
            assertArrayEquals(byteArrayOf(0, 1, 2, 3, 4, 5, 6, 0, 0), buffer)
            assertEquals(listOf(0 to 2, 1 to 2), video.priorities)
            assertEquals(listOf(1L to 1, 2L to 2, 4L to 3), video.diskReads)
        } finally {
            source.close()
        }
        assertNull(source.getUri())
    }

    @Test
    fun explicitLengthIsReportedWhileReadsStopAtFileEnd() {
        val video = FakeVideo()
        val source = PieceSource(video)
        val buffer = ByteArray(8)
        try {
            assertEquals(8L, source.open(dataSpec(position = 10, length = 8)))
            assertEquals(2, source.read(buffer, 0, 8))
            assertEquals(C.RESULT_END_OF_INPUT, source.read(buffer, 0, 8))
            assertEquals(0, source.read(buffer, 0, 0))
            assertEquals(listOf(2 to 2), video.priorities)
            assertEquals(listOf(10L to 2), video.diskReads)
        } finally {
            source.close()
        }
    }

    @Test
    fun unboundedOpenAtEndReturnsZeroAndPastEndHasPositionError() {
        val video = FakeVideo()
        val source = PieceSource(video)
        try {
            assertEquals(2L, source.open(dataSpec(position = 10)))
        } finally {
            source.close()
        }
        try {
            assertEquals(0L, source.open(dataSpec(position = 12)))
            assertEquals(C.RESULT_END_OF_INPUT, source.read(ByteArray(1), 0, 1))
        } finally {
            source.close()
        }
        try {
            val error = assertThrows(DataSourceException::class.java) {
                source.open(dataSpec(position = 13))
            }
            assertTrue(DataSourceException.isCausedByPositionOutOfRange(error))
            assertTrue(video.diskReads.isEmpty())
        } finally {
            source.close()
        }
    }

    @Test
    fun prioritizationLooksAheadFourMebibytesAndResetsAfterReopening() {
        val mebibyte = 1024 * 1024
        val video = FakeVideo(length = 12L * mebibyte, offset = 128, pieceSize = mebibyte)
        val source = PieceSource(video)
        repeat(2) {
            try {
                source.open(dataSpec(position = 20))
                val buffer = ByteArray(1)
                assertEquals(1, source.read(buffer, 0, 1))
                assertEquals(1, source.read(buffer, 0, 1))
            } finally {
                source.close()
            }
        }
        assertEquals(listOf(0 to 4, 0 to 4), video.priorities)
    }

    @Test
    fun readWaitsForVerificationAndRetriesStaleDiskReadsAtTheSamePosition() {
        val video = FakeVideo()
        val source = PieceSource(video)
        var verificationChecks = 0
        video.pieceCheck = { video.diskReads.isNotEmpty() || ++verificationChecks >= 2 }
        video.onRead = {
            assertTrue(verificationChecks >= 2)
            when (video.diskReads.size) {
                1 -> 0
                2 -> throw EOFException()
                else -> it
            }
        }
        try {
            source.open(dataSpec(position = 3))
            val buffer = ByteArray(3)
            assertEquals(3, source.read(buffer, 0, 3))
            assertArrayEquals(byteArrayOf(3, 4, 5), buffer)
            assertEquals(listOf(3L to 3, 3L to 3, 3L to 3), video.diskReads)
            assertEquals(listOf(1 to 2), video.priorities)
        } finally {
            source.close()
        }
    }

    @Test
    fun stoppingWhileWaitingDoesNotTouchDisk() {
        val video = FakeVideo()
        val source = PieceSource(video)
        video.pieceCheck = {
            video.stopped = true
            false
        }
        try {
            source.open(dataSpec(position = 3))
            assertThrows(InterruptedIOException::class.java) { source.read(ByteArray(1), 0, 1) }
            assertTrue(video.diskReads.isEmpty())
        } finally {
            source.close()
        }
    }

    @Test
    fun interruptionWhileWaitingPreservesInterruptStatus() {
        val video = FakeVideo()
        val source = PieceSource(video)
        video.pieceCheck = {
            Thread.currentThread().interrupt()
            false
        }
        try {
            source.open(dataSpec(position = 3))
            assertThrows(InterruptedIOException::class.java) { source.read(ByteArray(1), 0, 1) }
            assertTrue(Thread.currentThread().isInterrupted)
            assertTrue(video.diskReads.isEmpty())
        } finally {
            Thread.interrupted()
            source.close()
        }
    }

    private fun dataSpec(position: Long, length: Long = C.LENGTH_UNSET.toLong()): DataSpec =
        DataSpec.Builder()
            .setUri(Uri.parse("torsher://video"))
            .setUriPositionOffset(23)
            .setPosition(position)
            .setLength(length)
            .build()

    private class FakeVideo(
        override val length: Long = 12,
        override val offset: Long = 6,
        override val pieceSize: Int = 8,
    ) : VideoBytes {
        override var stopped = false
        val priorities = mutableListOf<Pair<Int, Int>>()
        val diskReads = mutableListOf<Pair<Long, Int>>()
        var pieceCheck: (Int) -> Boolean = { true }
        var onRead: (Int) -> Int = { it }

        override fun prioritize(first: Int, last: Int) {
            priorities += first to last
        }

        override fun hasPiece(index: Int): Boolean = pieceCheck(index)

        override fun readAt(position: Long, buffer: ByteArray, start: Int, count: Int): Int {
            diskReads += position to count
            val read = onRead(count)
            repeat(read) { index -> buffer[start + index] = (position + index).toByte() }
            return read
        }
    }
}
