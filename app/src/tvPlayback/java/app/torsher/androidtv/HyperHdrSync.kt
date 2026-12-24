package app.torsher.androidtv

import android.graphics.Bitmap
import android.os.Handler
import android.os.Looper
import android.view.PixelCopy
import android.view.SurfaceView
import androidx.core.graphics.createBitmap
import kotlin.coroutines.resume
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** Only sample the decoder's surface. Never copy the Activity, controls or system UI. */
internal class HyperHdrSync(private val surface: SurfaceView, private val scope: CoroutineScope) {
    private val session = Mutex()
    private var running: Job? = null
    private var playing = false
    private var foreground = false

    fun playback(active: Boolean) {
        playing = active
        reconcile()
    }

    fun foreground(active: Boolean) {
        foreground = active
        reconcile()
    }

    private fun reconcile() {
        if (!foreground || !playing) {
            running?.cancel()
            running = null
            return
        }
        if (running?.isActive == true) return
        val settings = HyperHdrSettings.load(surface.context)
        if (!settings.enabled) return
        running = scope.launch(Dispatchers.IO) {
            // A fast seek or resume must not let the previous session clear the new one.
            session.withLock {
                val bitmap = createBitmap(HDR_WIDTH, HDR_HEIGHT)
                val pixels = IntArray(HDR_WIDTH * HDR_HEIGHT)
                val rgb = ByteArray(pixels.size * 3)
                var backoff = 2000L
                while (isActive) {
                    withHyperHdr(settings.host) { receiver ->
                        while (isActive) {
                            if (copyVideoSample(surface, bitmap)) {
                                bitmap.getPixels(pixels, 0, HDR_WIDTH, 0, 0, HDR_WIDTH, HDR_HEIGHT)
                                packRgb(pixels, rgb)
                                currentCoroutineContext().ensureActive()
                                receiver.image(rgb)
                                backoff = 2000L
                                delay(100)
                            } else {
                                // No frame yet, protected content or a replaced surface.
                                delay(500)
                            }
                        }
                    }
                    delay(backoff)
                    backoff = (backoff * 2).coerceAtMost(30_000L)
                }
            }
        }
    }
}

internal suspend fun copyVideoSample(surface: SurfaceView, target: Bitmap): Boolean =
    withContext(Dispatchers.Main.immediate) {
        if (!surface.isShown || !surface.holder.surface.isValid) return@withContext false
        suspendCancellableCoroutine { result ->
            try {
                PixelCopy.request(surface, target, { status ->
                    result.resume(status == PixelCopy.SUCCESS)
                }, Handler(Looper.getMainLooper()))
            } catch (_: IllegalArgumentException) {
                // Surface may be destroyed between isValid and the request.
                result.resume(false)
            }
        }
    }
