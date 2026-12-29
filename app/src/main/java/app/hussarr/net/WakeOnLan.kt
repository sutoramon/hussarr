package app.hussarr.net

import app.hussarr.data.WakeDevice
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.NetworkInterface

object WakeOnLan {
    private const val PORT = 9

    /** Six bytes of 255, then the address of the network card sixteen times. */
    fun packet(mac: String): ByteArray {
        val address = mac.split(':').map { it.toInt(16).toByte() }.toByteArray()
        return ByteArray(6) { -1 } + (1..16).map { address }.reduce(ByteArray::plus)
    }

    /** Nothing answers such a packet, so success only means that it was sent. */
    fun wake(device: WakeDevice) {
        val packet = packet(device.mac)
        val targets = if (device.address.isNotBlank()) listOf(InetAddress.getByName(device.address.trim())) else broadcasts()
        var sent = false
        var failure: Exception? = null
        targets.forEach { target ->
            try {
                DatagramSocket().use { socket ->
                    socket.broadcast = true
                    // With mobile data or a VPN in front, it would never reach the home network.
                    if (device.address.isBlank()) PhoneNetwork.state.value.wifi?.bind?.invoke(socket)
                    // One can get lost.
                    repeat(3) { socket.send(DatagramPacket(packet, packet.size, target, PORT)) }
                }
                sent = true
            } catch (e: Exception) {
                failure = e
            }
        }
        if (!sent) throw ApiException.Unreachable(failure ?: IllegalStateException("No network"))
    }

    private fun broadcasts(): List<InetAddress> {
        val own = runCatching {
            NetworkInterface.getNetworkInterfaces().asSequence().filter { it.isUp && !it.isLoopback }
                .flatMap { it.interfaceAddresses }.mapNotNull { it.broadcast }.toList()
        }.getOrDefault(emptyList())
        return (own + InetAddress.getByName("255.255.255.255")).distinct()
    }
}
