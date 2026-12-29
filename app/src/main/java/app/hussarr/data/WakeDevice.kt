package app.hussarr.data

import org.json.JSONArray
import org.json.JSONObject

/** A computer that a packet over the home network can switch on. */
data class WakeDevice(
    val name: String,
    /** Like "AA:BB:CC:DD:EE:FF". */
    val mac: String,
    /** Where to send it, or empty for the whole network that the phone is in. */
    val address: String = "",
) {
    companion object {
        private val HEX = Regex("[0-9A-F]{12}")

        /** Takes any usual way of writing it; null when it is none. */
        fun mac(text: String): String? =
            text.uppercase().filter { it !in ":-. " }.takeIf { HEX.matches(it) }?.chunked(2)?.joinToString(":")

        fun encode(list: List<WakeDevice>): String =
            JSONArray(list.map { JSONObject().put("name", it.name).put("mac", it.mac).put("address", it.address) }).toString()

        fun decode(text: String?): List<WakeDevice> = runCatching {
            val list = JSONArray(text)
            (0 until list.length()).map { list.getJSONObject(it) }.map { WakeDevice(it.getString("name"), it.getString("mac"), it.optString("address")) }
        }.getOrDefault(emptyList())
    }
}
