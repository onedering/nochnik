package app.torsher.androidtv

import android.net.Uri
import android.os.Debug
import android.os.SystemClock
import android.util.Log
import android.view.SurfaceHolder
import androidx.activity.ComponentActivity
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaybackDeviceTest {
    @Test fun playMkvThenHlsOnTheSameSurface() {
        val arguments = InstrumentationRegistry.getArguments()
        val benchmark = arguments.getString("playbackBench") == "true"
        withSurface(benchmark) { scenario, surface, files ->
            if (benchmark) {
                val names = when (arguments.getString("playbackMode")) {
                    null -> listOf("fixture.mkv", "playlist.m3u8")
                    "direct" -> listOf("fixture.mkv")
                    "hls" -> listOf("playlist.m3u8")
                    else -> error("playbackMode must be direct or hls")
                }
                for (name in names) {
                    assertTrue("Missing $name", File(files, name).length() > 0)
                    if (name == "playlist.m3u8") {
                        assertTrue("Missing segment.ts", File(files, "segment.ts").length() > 0)
                    }
                }
                PlaybackOrigin(files).use { origin ->
                    for (name in names) play(scenario, surface, origin.uri(name), benchmark = true)
                }
            } else {
                for (name in listOf("fixture.mkv", "playlist.m3u8")) {
                    val file = File(files, name)
                    assertTrue("Missing $name", file.length() > 0)
                    play(scenario, surface, Uri.fromFile(file))
                }
            }
        }
    }

    @Test fun resumeDirectAfterFourTransientFailures() = withSurface { scenario, surface, files ->
        PlaybackOrigin(files, "fixture.mkv").use { origin ->
            play(scenario, surface, origin.uri("fixture.mkv"))
            assertEquals(4, origin.failures)
        }
    }

    @Test fun resumeHlsAfterFourFailedSegmentReads() = withSurface { scenario, surface, files ->
        PlaybackOrigin(files, "segment.ts").use { origin ->
            play(scenario, surface, origin.uri("playlist.m3u8"))
            assertEquals(4, origin.failures)
        }
    }

    @Test fun continuePastAnUnavailableSecondSegmentWithoutRestartingHls() = withSurface { scenario, surface, files ->
        PlaybackOrigin(files, "next.ts").use { origin ->
            play(scenario, surface, origin.uri("playlist.m3u8"), playThroughSeconds = 13.0)
            assertEquals(4, origin.failures)
            assertEquals(1, origin.playlists)
        }
    }

    @Test fun resumeHlsFromTheByteOffsetOfATruncatedResponse() = withSurface { scenario, surface, files ->
        // The first 300 TS packets contain about four seconds of the 12-second fixture.
        val cutoff = 300 * 188
        PlaybackOrigin(files, truncateSegmentAt = cutoff).use { origin ->
            play(scenario, surface, origin.uri("playlist.m3u8"), playBeforeSeekingThroughSeconds = 8.0)
            assertEquals("First segment retry byte offset", cutoff.toLong(), origin.segmentResumeOffset)
            assertEquals(1, origin.playlists)
        }
    }

    private fun withSurface(
        benchmark: Boolean = false,
        block: (ActivityScenario<ComponentActivity>, VideoSurface, File) -> Unit,
    ) {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val directory = File(instrumentation.targetContext.cacheDir, if (benchmark) "bench" else "playback")
        if (!benchmark) {
            val assets = instrumentation.context.assets
            assertTrue(directory.isDirectory || directory.mkdirs())
            requireNotNull(assets.list("playback")).forEach { name ->
                assets.open("playback/$name").use { input ->
                    File(directory, name).outputStream().use { output -> input.copyTo(output) }
                }
            }
        }

        ActivityScenario.launch(ComponentActivity::class.java).use { scenario ->
            lateinit var surface: VideoSurface
            val created = CountDownLatch(1)
            scenario.onActivity { activity ->
                surface = VideoSurface(activity)
                surface.holder.addCallback(object : SurfaceHolder.Callback {
                    override fun surfaceCreated(holder: SurfaceHolder) = created.countDown()
                    override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) = Unit
                    override fun surfaceDestroyed(holder: SurfaceHolder) = Unit
                })
                activity.setContentView(surface)
            }
            assertTrue("No video surface", created.await(15, TimeUnit.SECONDS))
            block(scenario, surface, directory)
        }
    }

    private fun play(
        scenario: ActivityScenario<ComponentActivity>,
        surface: VideoSurface,
        uri: Uri,
        playThroughSeconds: Double = 0.0,
        playBeforeSeekingThroughSeconds: Double? = null,
        benchmark: Boolean = false,
    ) {
        val name = requireNotNull(uri.lastPathSegment)
        val hls = name.endsWith(".m3u8")
        val mode = if (hls) "hls" else "direct"
        val states = LinkedBlockingQueue<JSONObject>()
        var active = false
        var seekReadyAtMs = 0L
        lateinit var player: NativePlayer
        scenario.onActivity { activity ->
            player = NativePlayer(
                activity, surface,
                send = {
                    val state = JSONObject(it)
                    if (benchmark && seekReadyAtMs == 0L && state.optInt("seekId") == 1 &&
                        !state.getBoolean("seeking") && state.isNull("error")
                    ) {
                        seekReadyAtMs = SystemClock.elapsedRealtime()
                    }
                    states.add(state)
                },
                onActiveChanged = { active = it },
            )
        }

        fun describeState(state: JSONObject?): String =
            if (benchmark) state?.optJSONObject("error")?.optString("message") ?: "no error code" else "$state"

        fun await(phase: String, ready: (JSONObject) -> Boolean): JSONObject {
            val deadline = SystemClock.elapsedRealtime() + 45_000
            var last: JSONObject? = null
            while (SystemClock.elapsedRealtime() < deadline) {
                val next = states.poll(deadline - SystemClock.elapsedRealtime(), TimeUnit.MILLISECONDS) ?: break
                last = next
                assertTrue("$name $phase: ${describeState(last)}", last.isNull("error"))
                if (ready(last)) return next
            }
            throw AssertionError("$name timed out waiting for $phase, last state ${describeState(last)}")
        }

        fun benchmarkSample(): BenchmarkSample {
            lateinit var sample: BenchmarkSample
            scenario.onActivity {
                sample = BenchmarkSample(SystemClock.elapsedRealtime(), checkNotNull(player.playbackStats()))
            }
            return sample
        }

        fun reportBenchmark(event: String, sample: BenchmarkSample, timing: String) {
            val stats = sample.stats
            val video = checkNotNull(stats.video) { "Missing frame counters for $mode" }
            val memory = Debug.MemoryInfo()
            Debug.getMemoryInfo(memory)
            val runtime = Runtime.getRuntime()
            val usedHeapKiB = (runtime.totalMemory() - runtime.freeMemory()) / 1024
            Log.i(
                "PlaybackDeviceTest",
                "mode=$mode event=$event firstFrameMs=${checkNotNull(stats.firstFrameMs)} " +
                    "width=${stats.width} height=${stats.height} bufferMs=${stats.bufferMs} " +
                    "renderedFrames=${video.renderedFrames} droppedFrames=${video.droppedFrames} " +
                    "stalls=${stats.stalls} stallMs=${stats.stallMs} pssKiB=${memory.totalPss} " +
                    "usedHeapKiB=$usedHeapKiB $timing",
            )
        }

        try {
            val start = SystemClock.elapsedRealtime()
            scenario.onActivity {
                player.handle(PlayerCommand.Load(uri.toString(), name, hls))
                assertTrue(active)
                player.handle(PlayerCommand.Play)
            }
            await("frame metadata") { !it.isNull("frameTime") }
            await("playback") { it.getBoolean("playing") && it.getDouble("time") >= 0.5 }
            if (playBeforeSeekingThroughSeconds != null) {
                await("playback through ${playBeforeSeekingThroughSeconds}s before seeking") {
                    it.getBoolean("playing") && it.getDouble("time") >= playBeforeSeekingThroughSeconds &&
                        it.optDouble("frameTime") >= playBeforeSeekingThroughSeconds
                }
            }
            if (benchmark) {
                val sampleStart = benchmarkSample()
                SystemClock.sleep(2_000)
                val sampleEnd = benchmarkSample()
                val sampleMs = sampleEnd.atMs - sampleStart.atMs
                val mediaMs = checkNotNull(sampleEnd.stats.video).positionMs -
                    checkNotNull(sampleStart.stats.video).positionMs
                reportBenchmark(
                    "beforeSeek", sampleEnd, "sampleMs=$sampleMs playbackSpeed=${mediaMs.toDouble() / sampleMs}",
                )
            }
            var firstFrameMs = -1L
            scenario.onActivity {
                firstFrameMs = checkNotNull(player.firstFrameMs) { "Missing rendered frame for $name" }
                assertTrue(firstFrameMs in 0L..(SystemClock.elapsedRealtime() - start))
                if (!benchmark) Log.i("PlaybackDeviceTest", "${uri.scheme} $name firstFrameMs=$firstFrameMs")
                player.handle(PlayerCommand.Pause)
            }
            await("pause") { it.getBoolean("paused") && !it.getBoolean("playing") }
            var seekStartedAtMs = 0L
            scenario.onActivity {
                if (benchmark) seekStartedAtMs = SystemClock.elapsedRealtime()
                player.handle(PlayerCommand.Seek(6.0, seekId = 1))
            }
            val seek = await("paused seek") { it.optInt("seekId") == 1 && !it.getBoolean("seeking") }
            assertTrue(seek.getBoolean("paused"))
            assertEquals(6.0, seek.getDouble("time"), 0.5)
            assertEquals(6.0, seek.getDouble("frameTime"), 0.5)
            if (hls) assertTrue(seek.getDouble("tsOffset").isFinite())
            scenario.onActivity { player.handle(PlayerCommand.Play) }
            await("resumed playback") { it.getBoolean("playing") && it.getDouble("time") > 6.5 }
            if (benchmark) {
                reportBenchmark("afterSeek", benchmarkSample(), "seekMs=${seekReadyAtMs - seekStartedAtMs}")
            } else {
                scenario.onActivity {
                    player.pauseForBackground()
                    player.handle(PlayerCommand.Play)
                }
                val hidden = await("background") { !it.getBoolean("foreground") && it.getBoolean("paused") }
                scenario.onActivity { player.resumeToForeground() }
                val shown = await("foreground") { it.getBoolean("foreground") }
                assertTrue(shown.getBoolean("paused"))
                assertEquals(hidden.getDouble("time"), shown.getDouble("time"), 0.25)
                scenario.onActivity { player.handle(PlayerCommand.Play) }
                await("foreground playback") {
                    it.getBoolean("playing") && it.getDouble("time") > maxOf(shown.getDouble("time"), playThroughSeconds)
                }
            }
            scenario.onActivity { assertEquals(firstFrameMs, player.firstFrameMs) }
        } finally {
            scenario.onActivity {
                val count = states.size
                val started = SystemClock.elapsedRealtime()
                player.release()
                val elapsed = SystemClock.elapsedRealtime() - started
                Log.i("PlaybackDeviceTest", "$name releaseMs=$elapsed")
                assertNull(player.firstFrameMs)
                assertFalse(surface.keepScreenOn)
                assertEquals("Stale callback during release", count, states.size)
            }
        }
        assertFalse(active)
        for (state in states) assertTrue("$name release: ${describeState(state)}", state.isNull("error"))
    }

    private data class BenchmarkSample(val atMs: Long, val stats: PlaybackStats)
}
