package app.hussarr.demo

/** One computer with a few machines on it, which can be started and stopped. */
internal object DemoProxmox {
    private class Machine(val number: Int, val name: String, val container: Boolean, val cores: Int, val gigabytes: Int, var since: Long?)

    private const val GB = 1L shl 30
    private fun now() = System.currentTimeMillis() / 1000

    private val machines = listOf(
        Machine(100, "home-assistant", false, 2, 4, now() - 12 * 86_400 - 7_300),
        Machine(101, "docker", false, 6, 16, now() - 12 * 86_400 - 7_200),
        Machine(102, "windows-11", false, 4, 8, null),
        Machine(110, "adguard", true, 1, 1, now() - 12 * 86_400 - 7_250),
        Machine(111, "nginx-proxy", true, 1, 1, now() - 3 * 86_400 - 9_000),
        Machine(112, "test", true, 2, 2, null),
    )

    fun answer(call: DemoCall): Any = when (call.path) {
        "api2/json/version" -> obj("data" to obj("version" to "9.1.4", "release" to "9.1"))
        "api2/json/cluster/resources" -> obj("data" to resources())
        else -> ORDER.matchEntire(call.path)?.takeIf { call.method == "POST" }?.let { match ->
            machines.first { it.number == match.groupValues[1].toInt() }.since = if (match.groupValues[2] in setOf("stop", "shutdown")) null else now()
            obj("data" to "UPID:pve:demo")
        } ?: if (call.path.endsWith("/status")) obj("data" to obj("status" to "stopped", "exitstatus" to "OK")) else Unit
    }

    private val ORDER = Regex("api2/json/nodes/pve/(?:qemu|lxc)/(\\d+)/status/(\\w+)")

    private fun resources() = arr(
        machines.map { m ->
            val on = m.since != null
            obj(
                "type" to if (m.container) "lxc" else "qemu", "vmid" to m.number, "name" to m.name, "node" to "pve", "status" to if (on) "running" else "stopped",
                "cpu" to if (on) 0.02 + m.number % 7 * 0.015 else 0, "maxcpu" to m.cores, "mem" to if (on) m.gigabytes * GB / 10 * (3 + m.number % 4) else 0, "maxmem" to m.gigabytes * GB,
                "uptime" to (m.since?.let { now() - it } ?: 0), "template" to 0,
            )
        } + listOf(
            obj("type" to "node", "node" to "pve", "status" to "online", "cpu" to 0.11, "maxcpu" to 12, "mem" to 21 * GB, "maxmem" to 64 * GB, "disk" to 18 * GB, "maxdisk" to 94 * GB, "uptime" to 12 * 86_400 + 7_400),
            obj("type" to "storage", "storage" to "local", "node" to "pve", "shared" to 0, "disk" to 18 * GB, "maxdisk" to 94 * GB),
            obj("type" to "storage", "storage" to "local-lvm", "node" to "pve", "shared" to 0, "disk" to 512 * GB, "maxdisk" to 794 * GB),
            obj("type" to "storage", "storage" to "backup", "node" to "pve", "shared" to 1, "disk" to 3_350 * GB, "maxdisk" to 3_700 * GB),
        ),
    )
}
