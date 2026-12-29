package app.hussarr.net

import app.hussarr.data.ServerConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket

/** How far a connection to one address of a server gets. */
data class Diagnosis(
    val server: ServerConfig,
    val address: String,
    /** Null when the name is unknown to the phone. */
    val ip: String?,
    /** Milliseconds until the port answered, or null when it did not. */
    val connect: Long?,
    /** Whether that needed Wi-Fi instead of what the phone uses by itself. */
    val detour: Boolean,
    val result: Result<ServiceInfo>,
    val total: Long,
)

suspend fun diagnose(server: ServerConfig): List<Diagnosis> = server.addresses.map { address ->
    val url = Http.parseUrl(address.url)
    val (ip, connect, detour) = withContext(Dispatchers.IO) {
        val found = url?.let { runCatching { InetAddress.getByName(it.host) }.getOrNull() }
        val direct = found?.let { reach(InetSocketAddress(it, url.port), Socket()) }
        val sockets = if (direct == null && url != null) PhoneNetwork.detour(url.host) else null
        val around = if (sockets != null) runCatching { sockets.createSocket() }.getOrNull()?.let { reach(InetSocketAddress(found, url!!.port), it) } else null
        Triple(found?.hostAddress, direct ?: around, direct == null && around != null)
    }
    val start = System.nanoTime()
    // One address at a time: otherwise a working one would hide a wrong one.
    val result = probe(server.copy(baseUrl = address.url, certFingerprint = address.certFingerprint, altUrl = ""))
    Diagnosis(server, address.url, ip, connect, detour, result, millisSince(start))
}

private fun reach(target: InetSocketAddress, socket: Socket): Long? {
    val start = System.nanoTime()
    return runCatching { socket.use { it.connect(target, 5_000) } }.getOrNull()?.let { millisSince(start) }
}

private fun millisSince(start: Long) = (System.nanoTime() - start) / 1_000_000
