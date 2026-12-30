package app.hussarr.net

import app.hussarr.data.ServerConfig
import okhttp3.Credentials
import kotlin.math.roundToInt

enum class MonitorState { DOWN, PENDING, MAINTENANCE, UP }

data class Monitor(
    val id: String,
    val name: String,
    /** As Uptime Kuma puts it: http, ping, docker… */
    val type: String,
    val target: String,
    val state: MonitorState,
    val responseMillis: Int?,
    /** Of the last day, from 0 to 1. Uptime Kuma tells it since version 2. */
    val uptime: Float?,
    val certificateDays: Int?,
)

/**
 * Uptime Kuma. It has no official API for its monitors; what it offers to every program with an API
 * key is its metrics page, in the text format of Prometheus. That one can only be read.
 */
class KumaClient(server: ServerConfig) {
    private val rest = RestClient(server, mapOf("Authorization" to Credentials.basic("", server.apiKey.trim())))

    fun monitors(): List<Monitor> = parse(rest.get("metrics", timeoutSec = 30))

    fun check() {
        monitors()
    }

    companion object {
        // Android insists on the backslash before a closing brace, unlike the Java that the tests run on.
        private val LINE = Regex("""^(monitor_\w+)\{(.*)\}\s+(\S+)""")
        private val LABEL = Regex("""(\w+)="((?:[^"\\]|\\.)*)"""")

        internal fun parse(text: String): List<Monitor> {
            // Any web page answers something; only metrics start like this.
            if (!text.trimStart().startsWith("#")) throw ApiException.BadResponse()
            val values = mutableMapOf<String, MutableMap<String, Double>>()
            val labels = linkedMapOf<String, Map<String, String>>()
            text.lineSequence().mapNotNull { LINE.find(it) }.forEach { match ->
                val (name, inside, number) = match.destructured
                val about = LABEL.findAll(inside).associate { it.groupValues[1] to it.groupValues[2].replace("\\\"", "\"").replace("\\\\", "\\") }
                // Version 1 has no ids.
                val key = about["monitor_id"] ?: about["monitor_name"] ?: return@forEach
                if (name == "monitor_status") labels[key] = about
                val window = about["window"]?.let { "/$it" }.orEmpty()
                number.toDoubleOrNull()?.takeIf { it.isFinite() }?.let { values.getOrPut(key) { mutableMapOf() }[name + window] = it }
            }
            fun known(text: String?) = text?.takeIf { it.isNotBlank() && it != "null" && it != "https://" }
            return labels.map { (key, about) ->
                val v = values.getValue(key)
                Monitor(
                    id = key,
                    name = about["monitor_name"].orEmpty(),
                    type = about["monitor_type"].orEmpty(),
                    target = known(about["monitor_url"]) ?: listOfNotNull(known(about["monitor_hostname"]), known(about["monitor_port"])).joinToString(":"),
                    state = when (v["monitor_status"]?.toInt()) {
                        0 -> MonitorState.DOWN
                        1 -> MonitorState.UP
                        3 -> MonitorState.MAINTENANCE
                        else -> MonitorState.PENDING
                    },
                    responseMillis = v["monitor_response_time"]?.roundToInt()?.takeIf { it >= 0 },
                    uptime = v["monitor_uptime_ratio/1d"]?.toFloat(),
                    certificateDays = v["monitor_cert_days_remaining"]?.toInt(),
                )
            }.sortedWith(compareBy({ it.state }, { it.name.lowercase() }))
        }
    }
}
