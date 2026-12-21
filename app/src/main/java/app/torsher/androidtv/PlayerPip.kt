package app.torsher.androidtv

import android.app.Activity
import android.app.PictureInPictureParams
import android.content.pm.PackageManager
import android.graphics.Rect
import android.os.Build
import android.util.Rational
import android.view.SurfaceView
import androidx.annotation.RequiresApi
import kotlin.math.roundToInt

/** A loaded video can be paused. Only live playback should follow the user Home. */
internal class PlayerPip(
    private val activity: Activity, private val surface: SurfaceView, private val sourceRatio: () -> Float?,
) {
    private val supported = Build.VERSION.SDK_INT >= 26 &&
        activity.packageManager.hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE)
    private var running = false
    private var entering = false
    private var armed = false
    val deferPause get() = entering || armed || activity.isInPictureInPictureMode

    init {
        surface.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
            if (running && !activity.isInPictureInPictureMode) update()
        }
    }

    fun playbackChanged(playing: Boolean) {
        if (running == playing) return
        running = playing
        update()
    }

    fun modeChanged(small: Boolean) {
        entering = false
        if (!small) update()
    }

    fun leaving() {
        // Android 12+ handles the swipe animation and entry itself.
        if (Build.VERSION.SDK_INT < 31 && running && !entering && !activity.isFinishing) enter()
    }

    fun enter(): Boolean {
        if (Build.VERSION.SDK_INT < 26 || !supported || activity.isInPictureInPictureMode) return false
        entering = true
        val accepted = runCatching { activity.enterPictureInPictureMode(params()) }.getOrDefault(false)
        if (!accepted) entering = false
        return accepted
    }

    private fun update() {
        if (Build.VERSION.SDK_INT < 31 || !supported || activity.isDestroyed) return
        armed = runCatching { activity.setPictureInPictureParams(params()) }.isSuccess && running
    }

    @RequiresApi(26)
    private fun params(): PictureInPictureParams {
        val bounds = Rect()
        val builder = PictureInPictureParams.Builder()
        if (Build.VERSION.SDK_INT >= 31) builder.setAutoEnterEnabled(running)
        if (surface.getGlobalVisibleRect(bounds) && !activity.isInPictureInPictureMode) {
            builder.setSourceRectHint(bounds)
            val ratio = sourceRatio() ?: (16f / 9f)
            builder.setAspectRatio(Rational((ratio.coerceIn(0.43f, 2.38f) * 10_000).roundToInt(), 10_000))
        }
        return builder.build()
    }
}
