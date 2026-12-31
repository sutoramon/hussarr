package app.hussarr

import app.hussarr.data.SecretCipher
import app.hussarr.data.ServerConfig
import app.hussarr.data.ServerDao
import app.hussarr.data.ServerRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class ServerRepositoryTest {
    private object Reverse : SecretCipher {
        override fun encrypt(plain: String) = if (plain.isEmpty()) "" else "enc:" + plain.reversed()
        override fun decrypt(stored: String) =
            if (stored.startsWith("enc:")) stored.removePrefix("enc:").reversed() else stored
        override fun isEncrypted(stored: String) = stored.isEmpty() || stored.startsWith("enc:")
    }

    private class MemoryDao(vararg rows: ServerConfig) : ServerDao {
        val rows = MutableStateFlow(rows.toList())
        override fun observeAll() = rows
        override suspend fun upsert(server: ServerConfig): Long {
            rows.value = rows.value.filter { it.id != server.id } + server
            return server.id
        }
        override suspend fun delete(server: ServerConfig) {
            rows.value -= server
        }
    }

    @Test
    fun `plain credentials from version 0_1 are encrypted on first read`() = runBlocking {
        val dao = MemoryDao(ServerConfig(1, "SONARR", "TV", "http://nas:8989", apiKey = "secret"))
        val server = ServerRepository(dao, Reverse).servers.first().single()
        assertEquals("secret", server.apiKey)
        assertEquals("enc:terces", dao.rows.value.single().apiKey)
    }

    @Test
    fun `saved credentials never reach the database in plain text`() = runBlocking {
        val dao = MemoryDao()
        val config = ServerConfig(1, "QBITTORRENT", "", "http://nas", username = "u", password = "hunter2", headers = "X-Gate: hunter3")
        ServerRepository(dao, Reverse).save(config)
        assertEquals("enc:2retnuh", dao.rows.value.single().password)
        assertEquals("enc:3retnuh :etaG-X", dao.rows.value.single().headers)
        assertEquals("X-Gate: hunter3", ServerRepository(dao, Reverse).servers.first().single().headers)
        assertFalse(config.toString().contains("hunter"))
    }
}
