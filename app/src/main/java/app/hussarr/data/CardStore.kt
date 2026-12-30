package app.hussarr.data

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

/** The cards of every server. They stay on this phone; Home Assistant never learns of them. */
class CardStore private constructor(context: Context) {
    private val prefs = context.getSharedPreferences("cards", Context.MODE_PRIVATE)
    private val _all = MutableStateFlow(prefs.all.mapNotNull { (id, text) -> id.toLongOrNull()?.let { it to CardPages.decode("$text") } }.toMap())
    val all = _all.asStateFlow()

    fun of(server: Long): CardPages = _all.value[server] ?: CardPages()

    fun set(server: Long, pages: CardPages) {
        prefs.edit().putString("$server", pages.encode()).apply()
        _all.value = _all.value + (server to pages)
    }

    /** Removes what belongs to servers that are gone. */
    fun keepOnly(servers: Set<Long>) {
        val gone = _all.value.keys - servers
        if (gone.isEmpty()) return
        prefs.edit().apply { gone.forEach { remove("$it") } }.apply()
        _all.value = _all.value - gone
    }

    companion object {
        @Volatile private var instance: CardStore? = null

        fun get(context: Context): CardStore = instance ?: synchronized(this) {
            instance ?: CardStore(context.applicationContext).also { instance = it }
        }
    }
}
