package app.nochnik

import android.net.Uri
import android.os.SystemClock
import android.view.SurfaceHolder
import android.view.SurfaceView
import androidx.activity.ComponentActivity
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import java.io.ByteArrayOutputStream
import java.io.File
import java.security.MessageDigest
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.libtorrent4j.SessionManager
import org.libtorrent4j.SessionParams
import org.libtorrent4j.SettingsPack
import org.libtorrent4j.TcpEndpoint
import org.libtorrent4j.TorrentInfo
import org.libtorrent4j.swig.settings_pack

@UnstableApi
class StreamDeviceTest {
    @Test
    fun playAndSeekFromLoopbackSeed() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val fixture = instrumentation.context.assets.open("playback/$FIXTURE_NAME").use { it.readBytes() }
        val metadata = torrentMetadata(fixture)
        val root = File(instrumentation.targetContext.cacheDir, "nochnik-stream-${UUID.randomUUID()}")
        val seedDir = File(root, "seed")
        assertTrue(seedDir.mkdirs())

        val seed = SessionManager()
        try {
            File(seedDir, FIXTURE_NAME).writeBytes(fixture)
            val info = TorrentInfo(metadata)
            seed.start(SessionParams(loopbackSettings()))
            seed.download(info, seedDir)
            await("seed verified the fixture", 20_000) {
                seed.find(info.infoHash())?.status(true)?.isSeeding() == true
            }

            val scratch = File(root, "leecher")
            NightEngine(scratch, loopback = true).use { engine ->
                val selected = engine.inspect(metadata).single()
                assertEquals(fixture.size.toLong(), selected.length)
                val video = engine.start(selected.index, listOf(TcpEndpoint(LOOPBACK, SEED_PORT)))
                val uri = Uri.parse("torrent://fixture/$FIXTURE_NAME")
                verifyPlayback(video, uri)
                assertArrayEquals(fixture, readBytes(video, uri, 0, fixture.size))
                val offset = PIECE_SIZE - 3
                val count = 12
                assertArrayEquals(
                    fixture.copyOfRange(offset, offset + count),
                    readBytes(video, uri, offset.toLong(), count),
                )
            }
            assertTrue("Temporary files survived stop", scratch.listFiles().isNullOrEmpty())
            NightEngine(scratch, loopback = true).use { engine ->
                val magnet = "magnet:?xt=urn:btih:${info.infoHash().toHex()}&x.pe=$LOOPBACK:$SEED_PORT"
                val selected = engine.resolve(magnet).single()
                assertEquals(FIXTURE_NAME, selected.name)
                val video = engine.start(selected.index)
                assertArrayEquals(fixture, readBytes(video, Uri.parse("torrent://fixture"), 0, fixture.size))
            }
            assertTrue(scratch.listFiles().isNullOrEmpty())
        } finally {
            try {
                seed.stop()
            } finally {
                root.deleteRecursively()
            }
        }
    }

    private fun verifyPlayback(video: VideoBytes, uri: Uri) {
        ActivityScenario.launch(ComponentActivity::class.java).use { scenario ->
            lateinit var surface: SurfaceView
            val surfaceReady = CountDownLatch(1)
            scenario.onActivity { activity ->
                surface = SurfaceView(activity)
                surface.holder.addCallback(object : SurfaceHolder.Callback {
                    override fun surfaceCreated(holder: SurfaceHolder) = surfaceReady.countDown()

                    override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) = Unit

                    override fun surfaceDestroyed(holder: SurfaceHolder) = Unit
                })
                activity.setContentView(surface)
            }
            assertTrue("No video surface", surfaceReady.await(10, TimeUnit.SECONDS))

            lateinit var player: ExoPlayer
            var renderedFrames = 0
            scenario.onActivity { activity -> player = ExoPlayer.Builder(activity).build() }
            try {
                scenario.onActivity { activity ->
                    player.setVideoSurfaceView(surface)
                    player.addListener(object : Player.Listener {
                        override fun onRenderedFirstFrame() {
                            renderedFrames++
                        }
                    })
                    val source = ProgressiveMediaSource.Factory(DataSource.Factory { PieceSource(video) })
                        .createMediaSource(MediaItem.fromUri(uri))
                    player.setMediaSource(source)
                    player.prepare()
                }

                fun awaitFrame(phase: String, startingCount: Int) {
                    await(phase, 30_000) {
                        var rendered = false
                        scenario.onActivity {
                            player.playerError?.let { error: PlaybackException ->
                                throw AssertionError("$phase failed with ${error.errorCodeName}", error)
                            }
                            rendered = player.playbackState == Player.STATE_READY && renderedFrames > startingCount
                        }
                        rendered
                    }
                }

                awaitFrame("initial frame", 0)
                val seekMs = 6_000L
                var startingCount = 0
                scenario.onActivity {
                    assertTrue("Fixture must be seekable", player.isCurrentMediaItemSeekable)
                    assertTrue("Fixture must extend past the seek", player.duration > seekMs)
                    startingCount = renderedFrames
                    player.seekTo(seekMs)
                }
                awaitFrame("frame after seek", startingCount)
                scenario.onActivity {
                    assertEquals(seekMs, player.currentPosition)
                    player.play()
                }
                await("playback progressed after seek", 10_000) {
                    var advanced = false
                    scenario.onActivity {
                        player.playerError?.let { throw AssertionError("Playback after seek failed", it) }
                        advanced = player.currentPosition >= seekMs + 500L
                    }
                    advanced
                }
            } finally {
                scenario.onActivity { player.release() }
            }
        }
    }

    private fun readBytes(video: VideoBytes, uri: Uri, position: Long, length: Int): ByteArray {
        val source = PieceSource(video)
        try {
            val spec = DataSpec.Builder().setUri(uri).setPosition(position).setLength(length.toLong()).build()
            assertEquals(length.toLong(), source.open(spec))
            val bytes = ByteArray(length)
            var copied = 0
            while (copied < bytes.size) {
                val count = source.read(bytes, copied, bytes.size - copied)
                assertTrue("Read ended at byte ${position + copied}", count > 0)
                copied += count
            }
            assertEquals(C.RESULT_END_OF_INPUT, source.read(ByteArray(1), 0, 1))
            return bytes
        } finally {
            source.close()
        }
    }

    private fun loopbackSettings(): SettingsPack = SettingsPack()
        .listenInterfaces("$LOOPBACK:$SEED_PORT")
        .setString(settings_pack.string_types.outgoing_interfaces.swigValue(), LOOPBACK)
        .setBoolean(settings_pack.bool_types.enable_dht.swigValue(), false)
        .setBoolean(settings_pack.bool_types.enable_lsd.swigValue(), false)
        .setBoolean(settings_pack.bool_types.enable_upnp.swigValue(), false)
        .setBoolean(settings_pack.bool_types.enable_natpmp.swigValue(), false)
        .setBoolean(settings_pack.bool_types.listen_system_port_fallback.swigValue(), false)

    private fun torrentMetadata(fixture: ByteArray): ByteArray {
        val digest = MessageDigest.getInstance("SHA-1")
        val pieces = ByteArrayOutputStream()
        for (start in fixture.indices step PIECE_SIZE) {
            digest.update(fixture, start, minOf(PIECE_SIZE, fixture.size - start))
            pieces.write(digest.digest())
        }
        val fields = "d4:infod6:lengthi${fixture.size}e4:name${FIXTURE_NAME.length}:$FIXTURE_NAME" +
            "12:piece lengthi${PIECE_SIZE}e6:pieces${pieces.size()}:"
        return fields.toByteArray(Charsets.US_ASCII) + pieces.toByteArray() + "ee".toByteArray(Charsets.US_ASCII)
    }

    private fun await(phase: String, timeoutMs: Long, condition: () -> Boolean) {
        val deadline = SystemClock.elapsedRealtime() + timeoutMs
        while (SystemClock.elapsedRealtime() < deadline) {
            if (condition()) return
            SystemClock.sleep(50)
        }
        throw AssertionError("Timed out waiting for $phase")
    }

    private companion object {
        const val FIXTURE_NAME = "fixture.mkv"
        const val PIECE_SIZE = 16 * 1024
        const val LOOPBACK = "127.0.0.1"
        const val SEED_PORT = 39171
    }
}
