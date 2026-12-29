package app.hussarr.data

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Devices of the smart home that the user wants at hand, by server, in the order they were chosen. */
class FavoriteStore private constructor(context: Context) {
    private val prefs = context.getSharedPreferences("favorites", Context.MODE_PRIVATE)
    private val _all = MutableStateFlow(prefs.all.mapNotNull { (id, list) -> id.toLongOrNull()?.let { it to "$list".split('\n').filter(String::isNotBlank) } }.toMap())
    val all = _all.asStateFlow()

    fun of(server: ServerConfig): List<String> =
        // The demo starts with a few, so that there is something to see.
        _all.value[server.id] ?: if (server.isDemo) DEMO else emptyList()

    fun toggle(server: ServerConfig, entity: String) {
        val old = of(server)
        val new = if (entity in old) old - entity else old + entity
        prefs.edit().putString("${server.id}", new.joinToString("\n")).apply()
        _all.value = _all.value + (server.id to new)
    }

    companion object {
        private val DEMO = listOf("light.living_room", "climate.living_room", "cover.bedroom")
        @Volatile private var instance: FavoriteStore? = null

        fun get(context: Context): FavoriteStore = instance ?: synchronized(this) {
            instance ?: FavoriteStore(context.applicationContext).also { instance = it }
        }
    }
}
