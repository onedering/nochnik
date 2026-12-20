package app.torsher.androidtv

import android.content.Context
import androidx.core.content.edit

/** Адрес сервера между запусками: тот же ключ, что у обёртки webOS */
class ServerStore(context: Context) {
    private val preferences = context.getSharedPreferences("torsher", Context.MODE_PRIVATE)

    fun load(): String? = preferences.getString(KEY, null)

    fun servers(): List<String> = (listOfNotNull(load()) +
        preferences.getStringSet(SERVERS, emptySet()).orEmpty().sorted()).distinct()

    fun save(base: String) {
        val known = servers().toSet() + base
        preferences.edit {
            putString(KEY, base)
            putStringSet(SERVERS, known)
        }
    }

    private companion object {
        const val SERVERS = "torsher.servers"
        const val KEY = "torsher.server"
    }
}
