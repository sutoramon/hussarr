package app.hussarr.net

import java.net.DatagramSocket
import javax.net.SocketFactory
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/** What is known about the phone's own connection; the application keeps it up to date. */
object PhoneNetwork {
    /** [default] when Wi-Fi is what everything uses anyway, so that trying it again is of no use. */
    data class Wifi(val sockets: SocketFactory, val default: Boolean, val bind: (DatagramSocket) -> Unit = {})

    data class State(val online: Boolean = true, val wifi: Wifi? = null, val vpn: Boolean = false, /** Own address and length of the prefix on Wi-Fi. */ val home: Pair<String, Int>? = null)

    private val _state = MutableStateFlow(State())
    val state = _state.asStateFlow()

    /** Counts changes, for pages that look again after each. */
    private val _changes = MutableStateFlow(0)
    val changes = _changes.asStateFlow()

    fun update(change: (State) -> State) = _state.update(change)

    /** Connections over the former network are dead, even if they do not know it yet. */
    fun changed() {
        Routes.reset()
        Http.forgetConnections()
        _changes.update { it + 1 }
    }

    /**
     * Wi-Fi as a second way to an address at home. While Wi-Fi is still being checked, or when it
     * has no internet, Android sends everything over mobile data, where such an address is unknown.
     */
    internal fun detour(host: String): SocketFactory? = _state.value.wifi?.takeIf { !it.default && isHomeAddress(host) }?.sockets

    /** Addresses that only exist within a home network. */
    fun isHomeAddress(host: String): Boolean {
        val parts = host.split('.').map { it.toIntOrNull()?.takeIf { n -> n in 0..255 } ?: return false }
        if (parts.size != 4) return false
        return parts[0] == 10 || (parts[0] == 192 && parts[1] == 168) || (parts[0] == 172 && parts[1] in 16..31)
    }
}
