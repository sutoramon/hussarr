package app.hussarr.data

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "servers")
data class ServerConfig(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val type: String,
    val name: String,
    val baseUrl: String,
    /** Encrypted at rest, see [ServerRepository]. */
    val apiKey: String = "",
    val username: String = "",
    /** Encrypted at rest, see [ServerRepository]. */
    val password: String = "",
    /** SHA-256 of the certificate the user chose to trust, or empty for normal validation. */
    @ColumnInfo(defaultValue = "") val certFingerprint: String = "",
    /** Second address of the same server, for example over a VPN; empty when there is none. */
    @ColumnInfo(defaultValue = "") val altUrl: String = "",
    @ColumnInfo(defaultValue = "") val altCertFingerprint: String = "",
    /**
     * Headers that a gateway in front of the server asks for, one "Name: value" on each line.
     * Encrypted at rest, see [ServerRepository].
     */
    @ColumnInfo(defaultValue = "") val headers: String = "",
) {
    val serverType: ServerType
        get() = runCatching { ServerType.valueOf(type) }.getOrDefault(ServerType.SONARR)

    /** Invented data that is answered inside the app, see DemoServer. */
    val isDemo: Boolean get() = baseUrl.startsWith(DEMO_URL)

    val displayName: String
        get() = name.ifBlank { serverType.displayName }

    /** The addresses to try, the first being the usual one. */
    val addresses: List<Address>
        get() = listOfNotNull(
            Address(baseUrl, certFingerprint),
            Address(altUrl, altCertFingerprint).takeIf { altUrl.isNotBlank() },
        )

    /** Only those that can be sent; what belongs to the connection itself is not for the user to set. */
    val extraHeaders: Map<String, String>
        get() = headerRows.map { it.first.trim() to it.second.trim() }.filter { isHeader(it.first, it.second) }.toMap()

    /** As they are being edited, also half finished. */
    val headerRows: List<Pair<String, String>>
        get() = if (headers.isEmpty()) emptyList() else headers.split('\n').map { it.substringBefore(':') to it.substringAfter(':', "").removePrefix(" ") }

    fun withHeaders(rows: List<Pair<String, String>>) = copy(
        headers = rows.joinToString("\n") { (name, value) -> "${name.filter { it != ':' && it != '\n' }}: ${value.filter { it != '\n' && it != '\r' }}" },
    )

    data class Address(val url: String, val certFingerprint: String)

    companion object {
        /** Names below .invalid never exist, so nothing could be sent there by mistake. */
        const val DEMO_URL = "https://demo.invalid/"

        private val OWN = setOf("host", "connection", "content-length", "content-type", "transfer-encoding", "upgrade")

        fun isHeader(name: String, value: String) =
            name.isNotEmpty() && name.all { it in '!'..'~' && it !in "()<>@,;:\\\"/[]?={}" } && name.lowercase() !in OWN && value.isNotEmpty() && value.all { it in ' '..'~' }
    }

    /** Keeps credentials out of logs and crash reports. */
    override fun toString() = "ServerConfig(id=$id, type=$type, name=$name)"
}
