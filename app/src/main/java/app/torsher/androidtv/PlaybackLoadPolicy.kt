package app.torsher.androidtv

import androidx.media3.common.C
import androidx.media3.common.PlaybackException
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.HttpDataSource.HttpDataSourceException
import androidx.media3.datasource.HttpDataSource.InvalidResponseCodeException
import androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy
import androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy.FallbackOptions
import androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy.FallbackSelection
import androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy.LoadErrorInfo
import java.io.EOFException
import java.net.SocketException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import javax.net.ssl.SSLHandshakeException
import javax.net.ssl.SSLPeerUnverifiedException

/** Keep retries inside the current Media3 load so a seek, source change or release cancels them. */
@UnstableApi
internal object PlaybackLoadPolicy : DefaultLoadErrorHandlingPolicy() {
    private val transientResponses = setOf(408, 500, 502, 503, 504)

    // Let Media3 wait through the same brief outage it tolerates for progressive live streams.
    override fun getMinimumLoadableRetryCount(dataType: Int): Int = when (dataType) {
        C.DATA_TYPE_MEDIA, C.DATA_TYPE_MEDIA_INITIALIZATION, C.DATA_TYPE_MANIFEST ->
            DEFAULT_MIN_LOADABLE_RETRY_COUNT_PROGRESSIVE_LIVE
        else -> super.getMinimumLoadableRetryCount(dataType)
    }

    override fun getRetryDelayMsFor(loadErrorInfo: LoadErrorInfo): Long =
        if (canRetry(loadErrorInfo)) super.getRetryDelayMsFor(loadErrorInfo) else C.TIME_UNSET

    // The default HLS policy can switch renditions on a 403 before asking for a retry delay.
    override fun getFallbackSelectionFor(options: FallbackOptions, loadErrorInfo: LoadErrorInfo): FallbackSelection? =
        if (canRetry(loadErrorInfo)) super.getFallbackSelectionFor(options, loadErrorInfo) else null

    private fun canRetry(info: LoadErrorInfo): Boolean {
        val spec = info.loadEventInfo.dataSpec
        if (spec.httpMethod != DataSpec.HTTP_METHOD_GET || spec.httpBody != null) return false
        val causes = generateSequence<Throwable>(info.exception) { it.cause }
        if (causes.any { it is SSLHandshakeException || it is SSLPeerUnverifiedException }) return false
        val response = causes.filterIsInstance<InvalidResponseCodeException>().firstOrNull()
        if (response != null && response.responseCode !in transientResponses) return false
        val network = response != null || causes.any {
            when (it) {
                is HttpDataSourceException -> it.reason == PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED ||
                    it.reason == PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT
                is SocketException, is SocketTimeoutException, is UnknownHostException -> true
                is EOFException -> spec.uri.scheme == "http" || spec.uri.scheme == "https"
                else -> false
            }
        }
        val type = info.mediaLoadData.dataType
        val limit = if (network) getMinimumLoadableRetryCount(type) else super.getMinimumLoadableRetryCount(type)
        return info.errorCount <= limit
    }
}
