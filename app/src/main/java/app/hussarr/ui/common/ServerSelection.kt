package app.hussarr.ui.common

import android.content.Context
import app.hussarr.data.ServerConfig
import app.hussarr.data.ServerType

/** Remembers which server of a type the user looked at last. */
class ServerSelection(context: Context, private val key: String) {
    constructor(context: Context, type: ServerType) : this(context, type.name)

    private val prefs = context.getSharedPreferences("selection", Context.MODE_PRIVATE)

    fun pick(servers: List<ServerConfig>): ServerConfig? {
        val saved = prefs.getLong(key, -1)
        return servers.firstOrNull { it.id == saved } ?: servers.firstOrNull()
    }

    fun remember(server: ServerConfig) = prefs.edit().putLong(key, server.id).apply()
}
