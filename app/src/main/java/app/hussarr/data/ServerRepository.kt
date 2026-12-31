package app.hussarr.data

import android.content.Context
import app.hussarr.demo.DemoServer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext

/** The only place that sees encrypted credentials; everything above works with plain values. */
class ServerRepository(
    private val dao: ServerDao,
    private val cipher: SecretCipher = KeystoreCipher,
) {
    val servers: Flow<List<ServerConfig>> = dao.observeAll()
        .map { rows ->
            rows.forEach { row -> if (row.hasPlainSecret()) dao.upsert(row.encrypted()) }
            rows.map { it.copy(apiKey = cipher.decrypt(it.apiKey), password = cipher.decrypt(it.password), headers = cipher.decrypt(it.headers)) }
        }
        .distinctUntilChanged()
        .flowOn(Dispatchers.IO)

    /** Returns its id. */
    suspend fun save(server: ServerConfig) = withContext(Dispatchers.IO) {
        dao.upsert(server.copy(apiKey = cipher.encrypt(server.apiKey), password = cipher.encrypt(server.password), headers = cipher.encrypt(server.headers)))
    }

    suspend fun delete(server: ServerConfig) = dao.delete(server)

    suspend fun startDemo() = DemoServer.servers().forEach { save(it) }

    suspend fun endDemo() = servers.first().filter { it.isDemo }.forEach { delete(it) }

    private fun ServerConfig.hasPlainSecret() = !cipher.isEncrypted(apiKey) || !cipher.isEncrypted(password) || !cipher.isEncrypted(headers)

    private fun ServerConfig.encrypted() = copy(
        apiKey = cipher.encrypt(cipher.decrypt(apiKey)),
        password = cipher.encrypt(cipher.decrypt(password)),
        headers = cipher.encrypt(cipher.decrypt(headers)),
    )

    companion object {
        fun from(context: Context) = ServerRepository(AppDatabase.get(context).serverDao())
    }
}
