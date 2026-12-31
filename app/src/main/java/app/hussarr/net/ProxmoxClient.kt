package app.hussarr.net

import app.hussarr.data.ServerConfig
import okhttp3.Response
import org.json.JSONArray
import org.json.JSONObject

/** A machine that Proxmox VE runs on. */
data class ProxmoxNode(
    val name: String,
    /** Null when the token has no right to see it. */
    val online: Boolean?,
    /** From 0 to 1. */
    val cpu: Float,
    val memory: Long,
    val maxMemory: Long,
    val disk: Long,
    val maxDisk: Long,
    val uptimeSeconds: Long,
)

/** A virtual machine or a container. */
data class ProxmoxGuest(
    val number: Int,
    val name: String,
    val node: String,
    val container: Boolean,
    /** Null when Proxmox does not know, because its node is away. */
    val running: Boolean?,
    val cpu: Float,
    val memory: Long,
    val maxMemory: Long,
    val uptimeSeconds: Long,
    /** What it is locked for: backup, migrate, snapshot… */
    val lock: String,
) {
    val id: String get() = "${if (container) "lxc" else "qemu"}/$number"
}

data class ProxmoxStorage(val name: String, /** Empty for one that all nodes share. */ val node: String, val used: Long, val total: Long)

data class ProxmoxCluster(val nodes: List<ProxmoxNode>, val guests: List<ProxmoxGuest>, val storages: List<ProxmoxStorage>) {
    val running: Int get() = guests.count { it.running == true }
}

enum class GuestAction(internal val path: String) {
    START("start"),
    /** Asks the guest to shut itself down. */
    SHUTDOWN("shutdown"),
    REBOOT("reboot"),
    /** Like pulling the plug. */
    STOP("stop"),
}

/**
 * Proxmox VE, with an API token: its id is the user name of the server, its secret the password.
 * One request tells about the whole cluster.
 */
class ProxmoxClient(server: ServerConfig, private val taskWaitMillis: Long = 10_000) {
    private val rest = RestClient(server, mapOf("Authorization" to "PVEAPIToken=${token(server)}"))

    fun version(): String = (ask("version") as? JSONObject)?.text("version").orEmpty()

    fun cluster(): ProxmoxCluster {
        val all = (ask("cluster/resources") as? JSONArray ?: throw ApiException.BadResponse()).mapObjects { it }
        fun of(vararg types: String) = all.filter { it.optString("type") in types }
        return ProxmoxCluster(
            nodes = of("node").map { o ->
                ProxmoxNode(
                    o.text("node"), when (o.text("status")) { "online" -> true; "offline" -> false; else -> null },
                    o.fraction("cpu"), o.optLong("mem"), o.optLong("maxmem"), o.optLong("disk"), o.optLong("maxdisk"), o.optLong("uptime"),
                )
            }.sortedBy { it.name },
            guests = of("qemu", "lxc").filter { it.optInt("template") != 1 }.map { o ->
                ProxmoxGuest(
                    o.optInt("vmid"), o.text("name").ifBlank { o.optString("vmid") }, o.text("node"), o.optString("type") == "lxc",
                    when (o.text("status")) { "running" -> true; "stopped" -> false; else -> null },
                    o.fraction("cpu"), o.optLong("mem"), o.optLong("maxmem"), o.optLong("uptime"), o.text("lock"),
                )
            }.sortedWith(compareBy({ it.running != true }, { it.name.lowercase() })),
            storages = of("storage").filter { it.optLong("maxdisk") > 0 }.map { o ->
                ProxmoxStorage(o.text("storage"), if (o.optInt("shared") == 1) "" else o.text("node"), o.optLong("disk"), o.optLong("maxdisk"))
            }.distinctBy { it.name to it.node }.sortedWith(compareBy({ it.name }, { it.node })),
        )
    }

    /** Waits a little for the outcome, since Proxmox only takes the order at first; a guest can need longer to shut down. */
    fun run(guest: ProxmoxGuest, action: GuestAction) {
        val task = ask("nodes/${guest.node}/${guest.id}/status/${action.path}", post = true) as? String ?: return
        val until = System.nanoTime() + taskWaitMillis * 1_000_000
        while (System.nanoTime() < until) {
            Thread.sleep(500)
            // The order was taken, so not being able to watch it is no failure.
            val state = try {
                ask("nodes/${guest.node}/tasks/$task/status") as? JSONObject
            } catch (_: ApiException) {
                null
            } ?: return
            if (state.text("status") != "stopped") continue
            val outcome = state.text("exitstatus")
            if (outcome != "OK" && !outcome.startsWith("WARNINGS")) throw ApiException.Server(outcome)
            return
        }
    }

    /** What is in "data", where Proxmox puts every answer. */
    private fun ask(path: String, post: Boolean = false): Any? = rest.raw("api2/json/$path", method = if (post) "POST" else "GET") { r ->
        when (r.code) {
            401 -> throw ApiException.Unauthorized()
            403 -> throw ApiException.Forbidden()
            in 400..599 -> throw reason(r)
            else -> JSONObject(r.textOrThrow()).opt("data")
        }
    }

    /** Proxmox explains itself in the status line: "500 VM 101 not running". */
    private fun reason(r: Response): ApiException =
        r.message.trim().takeIf { it.isNotEmpty() && it !in PLAIN }?.let { ApiException.Server(it.take(200)) } ?: ApiException.Http(r.code)

    private fun JSONObject.fraction(name: String) = optDouble(name, 0.0).toFloat().coerceIn(0f, 1f)

    companion object {
        private val PLAIN = setOf("Bad Gateway", "Service Unavailable", "Gateway Timeout", "Internal Server Error", "Not Found", "Server Error", "Client Error")

        /** The secret may also be pasted together with the id, the way the documentation of Proxmox writes it. */
        internal fun token(server: ServerConfig): String {
            val secret = server.password.trim().removePrefix("PVEAPIToken=")
            return if ('!' in secret && '=' in secret) secret else "${server.username.trim()}=$secret"
        }
    }
}
