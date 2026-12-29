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

    data class Address(val url: String, val certFingerprint: String)

    companion object {
        /** Names below .invalid never exist, so nothing could be sent there by mistake. */
        const val DEMO_URL = "https://demo.invalid/"
    }

    /** Keeps credentials out of logs and crash reports. */
    override fun toString() = "ServerConfig(id=$id, type=$type, name=$name)"
}
