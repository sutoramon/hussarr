package app.hussarr.net

import app.hussarr.data.ServerConfig
import app.hussarr.data.WakeDevice
import java.time.Instant
import org.json.JSONArray
import org.json.JSONObject

data class UnraidStorage(val state: String, val usedBytes: Long, val totalBytes: Long) {
    val usedFraction: Float get() = fraction(usedBytes, totalBytes)
}

data class UnraidSystem(
    val hostname: String,
    val version: String,
    val apiVersion: String,
    val kernel: String,
    val board: String,
    val cpu: String,
    val cores: Int,
    val threads: Int,
    val bootedAt: Instant?,
)

/** Changes from second to second. Null where the server's version does not report it. */
data class UnraidLoad(
    val cpuPercent: Float?,
    val memoryPercent: Float?,
    val memoryUsed: Long,
    val memoryTotal: Long,
    val hottestName: String,
    val hottestCelsius: Float?,
    val network: Speeds?,
)

data class UnraidUps(val name: String, val status: String, val charge: Int, val runtimeSeconds: Int, val loadPercent: Int)

enum class DiskKind { PARITY, DATA, CACHE, BOOT }

data class UnraidDisk(
    val name: String,
    val kind: DiskKind,
    val device: String,
    val status: String,
    /** Null while the disk is spun down. */
    val celsius: Int?,
    val spinning: Boolean,
    val sizeBytes: Long,
    val usedBytes: Long,
    val fsBytes: Long,
    val fsType: String,
    val errors: Long,
) {
    val healthy: Boolean get() = status == "DISK_OK" && errors == 0L
    val usedFraction: Float get() = fraction(usedBytes, fsBytes)
}

enum class ParityState { NEVER, RUNNING, PAUSED, COMPLETED, CANCELLED, FAILED }

data class UnraidParity(
    val state: ParityState,
    val progress: Int,
    val speed: String,
    val errors: Int,
    val date: String,
    val durationSeconds: Long,
)

data class UnraidArray(val storage: UnraidStorage, val disks: List<UnraidDisk>, val parity: UnraidParity?) {
    val started: Boolean get() = storage.state == "STARTED"
}

data class UnraidShare(val name: String, val comment: String, val usedBytes: Long, val freeBytes: Long)

enum class RunState { RUNNING, PAUSED, STOPPED }

data class UnraidContainer(
    val id: String,
    val name: String,
    val image: String,
    val state: RunState,
    /** Docker's own words, for example "Up 3 days (healthy)". */
    val status: String,
    val icon: String,
    val webUi: String,
    val updateAvailable: Boolean,
    val autoStart: Boolean,
)

data class ContainerPlace(val image: String, val addresses: List<String>)

data class UnraidVm(val id: String, val name: String, val state: RunState)

data class UnraidNotice(val id: String, val title: String, val text: String, val severity: Severity, val time: String) {
    enum class Severity { ALERT, WARNING, INFO }
}

enum class ContainerAction(internal val api: String) {
    START("start"), STOP("stop"), RESTART("restart"), PAUSE("pause"), RESUME("unpause"), UPDATE("updateContainer")
}

enum class VmAction(internal val api: String) {
    START("start"), STOP("stop"), REBOOT("reboot"), PAUSE("pause"), RESUME("resume"), FORCE_STOP("forceStop")
}

enum class ParityAction(internal val api: String) {
    CHECK("start(correct: false)"), CORRECT("start(correct: true)"), PAUSE("pause"), RESUME("resume"), CANCEL("cancel")
}

private fun fraction(part: Long, whole: Long): Float =
    if (whole > 0) (part.toDouble() / whole).toFloat().coerceIn(0f, 1f) else 0f

/**
 * Unraid's GraphQL API, on the port of its web interface.
 *
 * The schema grows with every release and a query is refused as a whole when it names one unknown
 * field. So queries ask for everything, and drop what an older server says it does not know.
 */
class UnraidClient(private val server: ServerConfig) {
    private val rest = RestClient(server, mapOf("x-api-key" to server.apiKey))

    /** Array state, or empty when the server does not report one. */
    fun arrayState(): String = query("{ array { state } }").optJSONObject("array")?.text("state").orEmpty()

    fun storage(): UnraidStorage =
        parseStorage(query("{ array { state capacity { kilobytes { used total } } } }").obj("array"))

    fun system(): UnraidSystem {
        val info = query(
            "{ info { os { hostname uptime kernel } cpu { manufacturer brand cores threads } " +
                "baseboard { manufacturer model } versions { core { unraid api kernel } } } }",
        ).obj("info")
        val os = info.optJSONObject("os")
        val cpu = info.optJSONObject("cpu")
        val board = info.optJSONObject("baseboard")
        val core = info.optJSONObject("versions")?.optJSONObject("core")
        return UnraidSystem(
            hostname = os?.text("hostname").orEmpty(),
            version = core?.text("unraid").orEmpty(),
            apiVersion = core?.text("api").orEmpty(),
            kernel = core?.text("kernel").orEmpty().ifBlank { os?.text("kernel").orEmpty() },
            board = listOf(board?.text("manufacturer").orEmpty(), board?.text("model").orEmpty()).joined(),
            cpu = listOf(cpu?.text("manufacturer").orEmpty(), cpu?.text("brand").orEmpty()).joined(),
            cores = cpu?.optInt("cores") ?: 0,
            threads = cpu?.optInt("threads") ?: 0,
            bootedAt = runCatching { Instant.parse(os?.text("uptime")) }.getOrNull(),
        )
    }

    /**
     * The processor's temperature, or the highest one when that is unknown. Unraid lists everything
     * its sensors measure as °C, so the speed of a fan is among them, and voltages. Their ids tell
     * them apart: those of temperatures end like ":temp1_input".
     */
    private fun mainTemperature(sensors: JSONArray): Pair<String, Float>? {
        val real = sensors.mapObjects { o ->
            val current = o.optJSONObject("current")
            val value = current?.optDouble("value") ?: Double.NaN
            val celsius = when (current?.text("unit")) {
                "FAHRENHEIT" -> (value - 32) / 1.8
                "KELVIN" -> value - 273.15
                "RANKINE" -> value / 1.8 - 273.15
                else -> value
            }
            Triple(o, o.text("name"), celsius.toFloat())
        }.filter { (o, _, celsius) ->
            val source = o.text("id").substringAfterLast(':')
            // Inputs of the board without a sensor often read as 127 degrees.
            (!source.endsWith("_input") || source.startsWith("temp")) && celsius > 0 && celsius < 120
        }
        val processor = real.filter { (o, _, _) -> o.text("type") == "CPU_PACKAGE" }
            .ifEmpty { real.filter { (o, name, _) -> o.text("type") == "CPU_CORE" || CPU_SENSORS.any { it in name.lowercase() } } }
        return processor.ifEmpty { real }.maxByOrNull { it.third }?.let { it.second to it.third }
    }

    fun load(): UnraidLoad {
        val metrics = query(
            "{ metrics { cpu { percentTotal } memory { total available percentTotal } " +
                "temperature { sensors { id name type current { value unit } } } " +
                "network { name operstate rxSec txSec } } }",
        ).obj("metrics")
        val memory = metrics.optJSONObject("memory")
        val total = memory?.optLong("total") ?: 0
        val hottest = metrics.optJSONObject("temperature")?.optJSONArray("sensors")?.let(::mainTemperature)
        return UnraidLoad(
            cpuPercent = metrics.optJSONObject("cpu")?.optDouble("percentTotal")?.toFloat(),
            memoryPercent = memory?.optDouble("percentTotal")?.toFloat(),
            memoryUsed = (total - (memory?.optLong("available") ?: 0)).coerceAtLeast(0),
            memoryTotal = total,
            hottestName = hottest?.first.orEmpty(),
            hottestCelsius = hottest?.second,
            network = metrics.optJSONArray("network")?.let(::mainInterface),
        )
    }

    /** Bridges and bonds repeat the traffic of the ports below them, so one interface has to speak for all. */
    private fun mainInterface(list: JSONArray): Speeds? {
        val interfaces = list.mapObjects { it }.filter { it.text("operstate") != "down" }
        val main = listOf("br0", "bond0", "eth0").firstNotNullOfOrNull { name -> interfaces.firstOrNull { it.text("name") == name } }
            ?: interfaces.filter { it.text("name") != "lo" }.maxByOrNull { it.optDouble("rxSec", 0.0) }
        return main?.let { Speeds(it.optDouble("rxSec", 0.0).toLong(), it.optDouble("txSec", 0.0).toLong()) }
    }

    fun ups(): List<UnraidUps> = query(
        "{ upsDevices { name model status battery { chargeLevel estimatedRuntime } power { loadPercentage } } }",
    ).optJSONArray("upsDevices")?.mapObjects { o ->
        val battery = o.optJSONObject("battery")
        UnraidUps(
            name = o.text("model").ifBlank { o.text("name") },
            status = o.text("status"),
            charge = battery?.optInt("chargeLevel") ?: 0,
            runtimeSeconds = battery?.optInt("estimatedRuntime") ?: 0,
            loadPercent = o.optJSONObject("power")?.optInt("loadPercentage") ?: 0,
        )
    }.orEmpty()

    fun array(): UnraidArray {
        val disk = "{ name device type status temp isSpinning size fsSize fsUsed fsType numErrors }"
        val array = query(
            "{ array { state capacity { kilobytes { used total } } parities $disk disks $disk caches $disk boot $disk " +
                "parityCheckStatus { status progress speed errors date duration } } }",
        ).obj("array")
        val disks = listOf("parities", "disks", "caches").flatMap { array.optJSONArray(it)?.mapObjects(::parseDisk).orEmpty() } +
            listOfNotNull(array.optJSONObject("boot")?.let(::parseDisk))
        return UnraidArray(
            storage = parseStorage(array),
            // Empty slots are listed as well.
            disks = disks.filter { it.status != "DISK_NP" && it.status != "DISK_NP_DSBL" }.distinctBy { it.name },
            parity = array.optJSONObject("parityCheckStatus")?.let(::parseParity),
        )
    }

    private fun parseStorage(array: JSONObject): UnraidStorage {
        val capacity = array.optJSONObject("capacity")?.optJSONObject("kilobytes")
        return UnraidStorage(array.text("state"), capacity.kib("used"), capacity.kib("total"))
    }

    private fun parseDisk(o: JSONObject) = UnraidDisk(
        name = o.text("name"),
        kind = when (o.text("type")) {
            "PARITY" -> DiskKind.PARITY
            "CACHE" -> DiskKind.CACHE
            "BOOT", "FLASH" -> DiskKind.BOOT
            else -> DiskKind.DATA
        },
        device = o.text("device"),
        status = o.text("status").ifBlank { "DISK_OK" },
        celsius = if (o.isNull("temp")) null else o.optInt("temp").takeIf { it > 0 },
        spinning = o.optBoolean("isSpinning", true),
        sizeBytes = o.kib("size"),
        usedBytes = o.kib("fsUsed"),
        fsBytes = o.kib("fsSize"),
        fsType = o.text("fsType"),
        errors = o.optLong("numErrors"),
    )

    private fun parseParity(o: JSONObject) = UnraidParity(
        state = when (o.text("status")) {
            "RUNNING" -> ParityState.RUNNING
            "PAUSED" -> ParityState.PAUSED
            "COMPLETED" -> ParityState.COMPLETED
            "CANCELLED" -> ParityState.CANCELLED
            "FAILED" -> ParityState.FAILED
            else -> ParityState.NEVER
        },
        progress = o.optInt("progress").coerceIn(0, 100),
        speed = o.text("speed").let { if (it.toDoubleOrNull() != null) "$it MB/s" else it },
        errors = o.optInt("errors"),
        date = o.text("date"),
        durationSeconds = o.optLong("duration"),
    )

    fun shares(): List<UnraidShare> = query("{ shares { name comment used free } }").optJSONArray("shares")?.mapObjects { o ->
        UnraidShare(o.text("name"), o.text("comment"), o.kib("used"), o.kib("free"))
    }.orEmpty().sortedBy { it.name.lowercase() }

    fun containers(): List<UnraidContainer> = query(
        "{ docker { containers { id names image state status autoStart iconUrl webUiUrl isUpdateAvailable } } }",
    ).obj("docker").optJSONArray("containers")?.mapObjects { o ->
        UnraidContainer(
            id = o.text("id"),
            name = o.optJSONArray("names").strings().firstOrNull().orEmpty().trimStart('/'),
            image = o.text("image"),
            state = when (o.text("state")) {
                "RUNNING" -> RunState.RUNNING
                "PAUSED" -> RunState.PAUSED
                else -> RunState.STOPPED
            },
            status = o.text("status"),
            icon = o.text("iconUrl").takeIf { it.startsWith("http") }.orEmpty(),
            webUi = o.text("webUiUrl").takeIf { it.startsWith("http") }.orEmpty(),
            updateAvailable = o.optBoolean("isUpdateAvailable"),
            autoStart = o.optBoolean("autoStart"),
        )
    }.orEmpty().sortedBy { it.name.lowercase() }

    fun containerLog(id: String): List<String> {
        val variables = JSONObject().put("id", id)
        val docker = query("query(\$id: PrefixedID!) { docker { logs(id: \$id, tail: 300) { lines { message } } } }", variables).obj("docker")
        return docker.obj("logs").optJSONArray("lines")?.mapObjects { it.text("message").replace(ANSI, "").trimEnd() }.orEmpty()
    }

    fun run(action: ContainerAction, id: String) {
        try {
            mutateDocker(action.api, id)
        } catch (e: ApiException.Server) {
            // Older servers can only stop and start.
            if (action != ContainerAction.RESTART || unknownFields(e.detail).isEmpty()) throw e
            mutateDocker("stop", id)
            mutateDocker("start", id)
        }
    }

    private fun mutateDocker(name: String, id: String) {
        // Updating pulls an image, which can take minutes.
        val timeout = if (name == ContainerAction.UPDATE.api) 600L else 60L
        mutate("mutation(\$id: PrefixedID!) { docker { $name(id: \$id) { id } } }", JSONObject().put("id", id), timeout)
    }

    fun updateAllContainers() = mutate("mutation { docker { updateAllContainers { id } } }", timeoutSec = 900)

    fun vms(): List<UnraidVm> = query("{ vms { domains { id name state } } }").obj("vms").optJSONArray("domains")?.mapObjects { o ->
        UnraidVm(
            id = o.text("id"),
            name = o.text("name"),
            state = when (o.text("state")) {
                "RUNNING", "IDLE" -> RunState.RUNNING
                "PAUSED", "PMSUSPENDED" -> RunState.PAUSED
                else -> RunState.STOPPED
            },
        )
    }.orEmpty().sortedBy { it.name.lowercase() }

    fun run(action: VmAction, id: String) =
        mutate("mutation(\$id: PrefixedID!) { vm { ${action.api}(id: \$id) } }", JSONObject().put("id", id), 60)

    fun run(action: ParityAction) = mutate("mutation { parityCheck { ${action.api} } }")

    fun setArrayStarted(started: Boolean) =
        mutate("mutation { array { setState(input: { desiredState: ${if (started) "START" else "STOP"} }) { state } } }", timeoutSec = 180)

    /** The hardware address that wakes the server up over the network, or null when it does not tell. */
    fun mac(): String? {
        val info = query("{ info { primaryNetwork { macAddress } networkInterfaces { name macAddress operstate } } }").obj("info")
        val main = info.optJSONObject("primaryNetwork")?.text("macAddress")
        val others = info.optJSONArray("networkInterfaces")?.mapObjects { it }.orEmpty().filter { it.text("operstate") != "down" }
        return (listOfNotNull(main) + others.sortedBy { it.text("name") }.map { it.text("macAddress") })
            .firstNotNullOfOrNull { WakeDevice.mac(it)?.takeIf { m -> m != "00:00:00:00:00:00" } }
    }

    /** Unread notifications, the most important first. */
    fun notices(): List<UnraidNotice> = query(
        "{ notifications { list(filter: { type: UNREAD, offset: 0, limit: 50 }) " +
            "{ id title subject description importance timestamp } } }",
    ).obj("notifications").optJSONArray("list")?.mapObjects { o ->
        UnraidNotice(
            id = o.text("id"),
            title = o.text("subject").ifBlank { o.text("title") },
            text = o.text("description"),
            severity = runCatching { UnraidNotice.Severity.valueOf(o.text("importance")) }.getOrDefault(UnraidNotice.Severity.INFO),
            time = o.text("timestamp"),
        )
    }.orEmpty().sortedBy { it.severity }

    fun archive(notice: UnraidNotice) =
        mutate("mutation(\$id: PrefixedID!) { archiveNotification(id: \$id) { id } }", JSONObject().put("id", notice.id))

    fun archiveAll() = mutate("mutation { archiveAll { unread { total } } }")

    private fun mutate(text: String, variables: JSONObject? = null, timeoutSec: Long = 30) {
        execute(text, variables, timeoutSec)
    }

    private fun query(text: String, variables: JSONObject? = null): JSONObject {
        var current = text
        repeat(MAX_RETRIES) {
            try {
                return execute(current, variables, 30)
            } catch (e: ApiException.Server) {
                val reduced = unknownFields(e.detail).fold(current, ::withoutField)
                if (reduced == current) throw e
                current = reduced
            }
        }
        throw ApiException.BadResponse()
    }

    private fun execute(text: String, variables: JSONObject?, timeoutSec: Long): JSONObject {
        val body = JSONObject().put("query", text).apply { if (variables != null) put("variables", variables) }
        // Refused queries come back as HTTP 400, with the explanation in the usual place.
        val reply = rest.raw("graphql", body = body.toString().toBody(), timeoutSec = timeoutSec) { r ->
            if (r.code == 400) r.body?.string().orEmpty() else r.textOrThrow()
        }.let(::JSONObject)
        val errors = reply.optJSONArray("errors")?.mapObjects { it.text("message") }.orEmpty()
        val data = reply.optJSONObject("data")
        // Some parts can fail alone, for example a sensor; the rest is still good.
        if (errors.isEmpty() || (data != null && data.keys().asSequence().any { !data.isNull(it) })) {
            return data ?: throw ApiException.BadResponse()
        }
        val message = errors.joinToString("\n")
        throw if (FORBIDDEN.any { it in message.lowercase() }) ApiException.Forbidden() else ApiException.Server(message)
    }

    private fun JSONObject.obj(name: String): JSONObject = optJSONObject(name) ?: throw ApiException.BadResponse()

    /** Running containers and where their web pages may be. */
    fun containerAddresses(): List<ContainerPlace> = query(
        "{ docker { containers { id image state webUiUrl lanIpPorts } } }",
    ).obj("docker").optJSONArray("containers")?.mapObjects { it }.orEmpty().filter { it.text("state") == "RUNNING" }.map { o ->
        // What its template says comes first, then its other open ports.
        ContainerPlace(o.text("image"), (listOf(o.text("webUiUrl")).filter { it.startsWith("http") } + o.optJSONArray("lanIpPorts").strings().map { "http://$it" }).distinct())
    }.filter { it.addresses.isNotEmpty() }

    /** Unraid counts storage in KiB. */
    private fun JSONObject?.kib(name: String): Long = if (this == null || isNull(name)) 0 else optLong(name) * 1024

    private fun List<String>.joined() = filter { it.isNotBlank() }.joinToString(" ")

    internal companion object {
        /** Drivers of AMD processors, and what boards call their own reading of the processor. */
        private val CPU_SENSORS = listOf("k10temp", "zenpower", "cputin", "cpu temp")

        private const val MAX_RETRIES = 6
        private val FORBIDDEN = listOf("forbidden", "permission", "unauthorized")
        private val UNKNOWN = Regex("Cannot query field \"(\\w+)\"")
        private val ANSI = Regex("\u001B\\[[0-9;]*[A-Za-z]")

        internal fun unknownFields(message: String): Set<String> = UNKNOWN.findAll(message).map { it.groupValues[1] }.toSet()

        /** Removes a field with everything selected below it, and selections that become empty. */
        internal fun withoutField(query: String, field: String): String {
            var text = query
            while (true) {
                val match = Regex("(?<![\\w$])$field(?![\\w:(])").find(text) ?: break
                var end = match.range.last + 1
                val brace = Regex("\\s*\\{").matchAt(text, end)
                if (brace != null) {
                    var depth = 0
                    var i = brace.range.last
                    do {
                        if (text[i] == '{') depth++
                        if (text[i] == '}') depth--
                        i++
                    } while (depth > 0)
                    end = i
                }
                text = text.removeRange(match.range.first, end)
            }
            val empty = Regex("\\w+\\s*\\{\\s*\\}")
            while (empty.containsMatchIn(text)) text = text.replace(empty, "")
            return text
        }
    }
}
