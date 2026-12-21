package app.torsher.androidtv

import android.os.SystemClock
import android.util.Log
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player

internal data class VideoProgress(val positionMs: Long, val renderedFrames: Int, val droppedFrames: Int)
internal data class PlaybackStats(
    val hls: Boolean, val width: Int, val height: Int, val bufferMs: Long,
    val firstFrameMs: Long?, val stalls: Int, val stallMs: Long, val video: VideoProgress?,
)

/** One local sample per Media3 load. All callbacks run on the player application looper. */
internal class PlaybackMetrics(
    private val hls: Boolean,
    private val now: () -> Long = SystemClock::elapsedRealtime,
    private val report: ((String) -> Unit)? = if (BuildConfig.DEBUG || Log.isLoggable(TAG, Log.DEBUG)) {
        { message -> Log.i(TAG, message) }
    } else null,
) : Player.Listener {
    private val mode = if (hls) "hls" else "direct"
    private val startedAt = now()
    private var bufferingAt: Long? = null
    private var startupBufferMs = 0L
    private var stallMs = 0L
    private var stalls = 0
    private var wasPlaying = false
    private var seeking = false
    private var finished = false
    var firstFrameMs: Long? = null
        private set

    fun snapshot(width: Int, height: Int, bufferMs: Long, video: VideoProgress?): PlaybackStats {
        val openStallMs = if (firstFrameMs != null) bufferingAt?.let { now() - it } ?: 0L else 0L
        return PlaybackStats(hls, width, height, bufferMs.coerceAtLeast(0L), firstFrameMs, stalls, stallMs + openStallMs, video)
    }

    override fun onEvents(player: Player, events: Player.Events) {
        update(
            player.playbackState,
            player.playWhenReady && player.playbackSuppressionReason == Player.PLAYBACK_SUPPRESSION_REASON_NONE,
        )
    }

    fun update(state: Int, playRequested: Boolean) {
        if (finished) return
        if (state == Player.STATE_READY) seeking = false
        if (state == Player.STATE_BUFFERING && playRequested && !seeking) {
            // A stall must interrupt actual playback. Waiting after pause or seek doesn't qualify.
            if (bufferingAt == null && (firstFrameMs == null || wasPlaying)) {
                bufferingAt = now()
                if (firstFrameMs != null) stalls++
            }
        } else if (bufferingAt != null) {
            endBuffering(now())
        }
        wasPlaying = state == Player.STATE_READY && playRequested
    }

    fun seek() {
        if (finished) return
        endBuffering(now())
        wasPlaying = false
        seeking = true
    }

    // A resumed stream may render its first frame at zero before the showcase seeks.
    // Only the confirmed destination counts. Never include the requested position or source.
    fun seekReady(requestedAtMs: Long) {
        if (finished) return
        val at = now()
        report?.invoke("mode=$mode event=seekReady seekMs=${at - requestedAtMs} fromLoadMs=${at - startedAt}")
    }

    override fun onRenderedFirstFrame() {
        // Media3 can repeat this event after a seek or a surface change.
        if (finished || firstFrameMs != null) return
        val at = now()
        endBuffering(at)
        firstFrameMs = at - startedAt
        report?.invoke("mode=$mode event=firstFrame firstFrameMs=$firstFrameMs startupBufferMs=$startupBufferMs")
    }

    override fun onPlayerError(error: PlaybackException) {
        finish(error = true)
    }

    fun finish(error: Boolean = false, video: VideoProgress? = null) {
        if (finished) return
        finished = true
        endBuffering(now())
        if (report == null) return
        val event = if (error) "error" else "release"
        // Playback position stays on the device and is never part of the diagnostic log.
        val frames = video?.let { " renderedFrames=${it.renderedFrames} droppedFrames=${it.droppedFrames}" }.orEmpty()
        report(
            "mode=$mode event=$event firstFrameMs=${firstFrameMs ?: "none"} " +
                "startupBufferMs=$startupBufferMs stalls=$stalls stallMs=$stallMs$frames",
        )
    }

    private fun endBuffering(at: Long) {
        val start = bufferingAt ?: return
        if (firstFrameMs == null) startupBufferMs += at - start else stallMs += at - start
        bufferingAt = null
    }

    companion object {
        const val TAG = "TouchPlayback"
    }
}
