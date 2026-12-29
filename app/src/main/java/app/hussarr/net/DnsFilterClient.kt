package app.hussarr.net

import app.hussarr.data.ServerConfig
import app.hussarr.data.ServerType
import okhttp3.Credentials
import org.json.JSONObject
import java.util.concurrent.ConcurrentHashMap

data class DnsStatus(
    val enabled: Boolean,
    /** Seconds until blocking comes back by itself, or null. */
    val resumesIn: Long?,
    /** Of the last day, or of the period that is set on the server. */
    val queries: Int,
    val blocked: Int,
    val topBlocked: List<Pair<String, Int>> = emptyList(),
) {
    val share: Float get() = if (queries > 0) blocked.toFloat() / queries else 0f
}

/** A name server that keeps advertisements and trackers away from the whole home. */
interface DnsFilterClient {
    fun version(): String
    fun status(details: Boolean = true): DnsStatus

    /** [seconds] is how long it stays off, or null until it is switched on again. */
    fun setEnabled(on: Boolean, seconds: Long? = null)

    companion object {
        val TYPES = setOf(ServerType.ADGUARD, ServerType.PIHOLE)

        fun of(server: ServerConfig): DnsFilterClient = if (server.serverType == ServerType.PIHOLE) PiholeClient(server) else AdGuardClient(server)
    }
}

/** AdGuard Home. */
class AdGuardClient(server: ServerConfig) : DnsFilterClient {
    private val rest = RestClient(server, if (server.username.isBlank()) emptyMap() else mapOf("Authorization" to Credentials.basic(server.username, server.password)))

    override fun version(): String = JSONObject(rest.get("control/status")).getString("version").removePrefix("v")

    override fun status(details: Boolean): DnsStatus {
        val status = JSONObject(rest.get("control/status"))
        val stats = JSONObject(rest.get("control/stats"))
        val on = status.getBoolean("protection_enabled")
        return DnsStatus(
            enabled = on,
            resumesIn = (status.optLong("protection_disabled_duration") / 1000).takeIf { !on && it > 0 },
            queries = stats.optInt("num_dns_queries"),
            blocked = listOf("num_blocked_filtering", "num_replaced_safebrowsing", "num_replaced_parental").sumOf { stats.optInt(it) },
            topBlocked = stats.optJSONArray("top_blocked_domains")?.mapObjects { o -> o.keys().next().let { it to o.optInt(it) } }.orEmpty().take(TOP),
        )
    }

    override fun setEnabled(on: Boolean, seconds: Long?) {
        val body = JSONObject().put("enabled", on)
        if (!on && seconds != null) body.put("duration", seconds * 1000)
        rest.postJson("control/protection", body)
    }
}

/** Pi-hole from version 6 on; the ones before had another API. */
class PiholeClient(private val server: ServerConfig) : DnsFilterClient {
    private val rest = RestClient(server)

    override fun version(): String {
        val core = JSONObject(call("info/version")).getJSONObject("version").optJSONObject("core")
        return core?.optJSONObject("local")?.text("version").orEmpty().removePrefix("v")
    }

    override fun status(details: Boolean): DnsStatus {
        val blocking = JSONObject(call("dns/blocking"))
        val queries = JSONObject(call("stats/summary")).getJSONObject("queries")
        val top = if (details) JSONObject(call("stats/top_domains", mapOf("blocked" to true, "count" to TOP))).optJSONArray("domains") else null
        val on = blocking.text("blocking") == "enabled"
        return DnsStatus(
            enabled = on,
            resumesIn = blocking.optDouble("timer").takeIf { !on && it > 0 }?.toLong(),
            queries = queries.optInt("total"),
            blocked = queries.optInt("blocked"),
            topBlocked = top?.mapObjects { it.text("domain") to it.optInt("count") }.orEmpty(),
        )
    }

    override fun setEnabled(on: Boolean, seconds: Long?) {
        call("dns/blocking", body = JSONObject().put("blocking", on).put("timer", if (on || seconds == null) JSONObject.NULL else seconds))
    }

    private fun call(path: String, query: Map<String, Any?> = emptyMap(), body: JSONObject? = null): String {
        val cached = sessions[key]
        val first = send(path, query, body, cached ?: login())
        if (first != null) return first
        // The session is over; a fresh one that is refused as well means something else.
        sessions.remove(key)
        return (if (cached != null) send(path, query, body, login()) else null) ?: throw ApiException.Unauthorized()
    }

    /** Null when the session is not valid any more. */
    private fun send(path: String, query: Map<String, Any?>, body: JSONObject?, session: String): String? =
        rest.raw("api/$path", query, mapOf("X-FTL-SID" to session), body?.toString()?.toBody(), timeoutSec = 30) { r ->
            if (r.code == 401) null else if (r.code == 403) throw ApiException.Forbidden() else r.textOrThrow()
        }

    /** Pi-hole has room for a few sessions only, so one is used for as long as it lasts. */
    private fun login(): String {
        val body = JSONObject().put("password", server.apiKey).toString().toBody()
        val session = JSONObject(rest.raw("api/auth", body = body) { it.textOrThrow() }).getJSONObject("session")
        if (!session.optBoolean("valid")) throw ApiException.Unauthorized()
        // Empty when Pi-hole has no password.
        return session.text("sid").also { sessions[key] = it }
    }

    private val key = listOf(server.baseUrl, server.apiKey)

    private companion object {
        val sessions = ConcurrentHashMap<List<String>, String>()
    }
}

private const val TOP = 10
