package app.torsher.androidtv

import android.content.Context
import androidx.core.content.edit

internal object PlayerPreferences {
    private const val GESTURES = "torsher.player.gestures"

    private fun preferences(context: Context) =
        context.getSharedPreferences("torsher", Context.MODE_PRIVATE)

    fun gesturesEnabled(context: Context): Boolean = preferences(context).getBoolean(GESTURES, false)

    fun setGesturesEnabled(context: Context, enabled: Boolean) {
        preferences(context).edit { putBoolean(GESTURES, enabled) }
    }
}
