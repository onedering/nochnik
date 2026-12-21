package app.torsher.androidtv

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.ParserException
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.HttpDataSource.HttpDataSourceException
import androidx.media3.datasource.HttpDataSource.InvalidResponseCodeException
import androidx.media3.exoplayer.source.LoadEventInfo
import androidx.media3.exoplayer.source.MediaLoadData
import androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy.FallbackOptions
import androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy.LoadErrorInfo
import java.io.EOFException
import java.io.IOException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import javax.net.ssl.SSLHandshakeException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@OptIn(UnstableApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class PlaybackLoadPolicyTest {
    private val request = DataSpec.Builder().setUri("https://example.invalid/stream").build()
    private val alternatives = FallbackOptions(2, 0, 2, 0, false)

    private fun failure(
        error: IOException,
        count: Int = 1,
        type: Int = C.DATA_TYPE_MEDIA,
        spec: DataSpec = request,
    ) = LoadErrorInfo(LoadEventInfo.Builder(1, spec, 0).build(), MediaLoadData(type), error, count)

    private fun response(code: Int) = InvalidResponseCodeException(code, null, null, emptyMap(), request, byteArrayOf())

    @Test fun directAndHlsUseMedia3DelaysThenReturnTheErrorToThePlayer() {
        val timeout = HttpDataSourceException.createForIOException(
            SocketTimeoutException(), request, HttpDataSourceException.TYPE_READ,
        )
        val types = listOf(
            C.DATA_TYPE_MEDIA, C.DATA_TYPE_MEDIA_INITIALIZATION, C.DATA_TYPE_MANIFEST, C.DATA_TYPE_MEDIA_PROGRESSIVE_LIVE,
        )
        for (type in types) {
            assertEquals(6, PlaybackLoadPolicy.getMinimumLoadableRetryCount(type))
            for (error in listOf(timeout, UnknownHostException(), EOFException(), response(503))) {
                val delays = (1..7).map { PlaybackLoadPolicy.getRetryDelayMsFor(failure(error, it, type)) }
                assertEquals(listOf(0L, 1000L, 2000L, 3000L, 4000L, 5000L, C.TIME_UNSET), delays)
            }
        }
        assertNotNull(PlaybackLoadPolicy.getFallbackSelectionFor(alternatives, failure(response(503))))
        assertNull(PlaybackLoadPolicy.getFallbackSelectionFor(alternatives, failure(response(503), count = 7)))
    }

    @Test fun permanentResponsesAndWritesCannotRetryOrSwitchHlsRendition() {
        val post = request.buildUpon().setHttpMethod(DataSpec.HTTP_METHOD_POST).build()
        val errors = listOf(400, 401, 403, 404, 410, 416, 429, 501).map { failure(response(it)) } +
            listOf(failure(IOException(response(403))), failure(response(503), spec = post))
        for (error in errors) {
            assertEquals(C.TIME_UNSET, PlaybackLoadPolicy.getRetryDelayMsFor(error))
            assertNull(PlaybackLoadPolicy.getFallbackSelectionFor(alternatives, error))
        }
    }

    @Test fun permanentCausesTakePrecedenceAndUnrelatedErrorsKeepTheirDefaultLimit() {
        val malformed = ParserException.createForMalformedManifest("invalid", EOFException())
        val handshake = HttpDataSourceException.createForIOException(
            SSLHandshakeException("certificate"), request, HttpDataSourceException.TYPE_OPEN,
        )
        for (error in listOf(IOException(malformed), handshake)) {
            assertEquals(C.TIME_UNSET, PlaybackLoadPolicy.getRetryDelayMsFor(failure(error)))
        }
        assertEquals(2000L, PlaybackLoadPolicy.getRetryDelayMsFor(failure(IOException(), count = 3)))
        assertEquals(C.TIME_UNSET, PlaybackLoadPolicy.getRetryDelayMsFor(failure(IOException(), count = 4)))
        val file = request.buildUpon().setUri("file:///fixture.mkv").build()
        assertEquals(C.TIME_UNSET, PlaybackLoadPolicy.getRetryDelayMsFor(failure(EOFException(), count = 4, spec = file)))
        assertEquals(3, PlaybackLoadPolicy.getMinimumLoadableRetryCount(C.DATA_TYPE_DRM))
    }
}
