package app.hussarr.data

import org.json.JSONArray
import org.json.JSONObject
import java.security.GeneralSecurityException
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/** Server list as a file, encrypted with a password because it holds every API key. */
object Backup {
    class WrongPassword : Exception()
    class NotABackup : Exception()

    private const val FORMAT = "hussarr-backup"
    private const val ITERATIONS = 310_000

    /** [cards] are those a server has, by its id. */
    fun write(servers: List<ServerConfig>, password: String, cards: Map<Long, CardPages> = emptyMap(), bookmarks: List<Bookmark> = emptyList()): String {
        val random = SecureRandom()
        val salt = ByteArray(16).also(random::nextBytes)
        val iv = ByteArray(12).also(random::nextBytes)
        val list = servers.map { s -> toJson(s).apply { cards[s.id]?.let { put("cards", it.encode()) } } }
        // With the first server, so that earlier versions of the app can still read the file.
        if (bookmarks.isNotEmpty()) list.firstOrNull()?.put("bookmarks", Bookmark.encode(bookmarks))
        val plain = JSONArray(list).toString().toByteArray()
        val data = cipher(Cipher.ENCRYPT_MODE, password, salt, iv, ITERATIONS).doFinal(plain)
        return JSONObject()
            .put("format", FORMAT).put("version", 1).put("iterations", ITERATIONS)
            .put("salt", encode(salt)).put("iv", encode(iv)).put("data", encode(data))
            .toString(2)
    }

    class Entry(val server: ServerConfig, val cards: CardPages?, val bookmarks: List<Bookmark> = emptyList())

    fun read(text: String, password: String): List<Entry> {
        val file = runCatching { JSONObject(text) }.getOrNull()
        if (file?.optString("format") != FORMAT) throw NotABackup()
        val plain = try {
            // The count comes from the file; cap it so that a crafted one cannot hang the app.
            val iterations = file.getInt("iterations").coerceIn(1, 2_000_000)
            cipher(Cipher.DECRYPT_MODE, password, decode(file, "salt"), decode(file, "iv"), iterations).doFinal(decode(file, "data"))
        } catch (_: GeneralSecurityException) {
            throw WrongPassword()
        } catch (_: Exception) {
            throw NotABackup()
        }
        val list = JSONArray(String(plain))
        return (0 until list.length()).map(list::getJSONObject).map { o -> Entry(fromJson(o), o.optString("cards").takeIf { it.isNotEmpty() }?.let(CardPages::decode), Bookmark.decode(o.optString("bookmarks"))) }
    }

    private fun cipher(mode: Int, password: String, salt: ByteArray, iv: ByteArray, iterations: Int): Cipher {
        val spec = PBEKeySpec(password.toCharArray(), salt, iterations, 256)
        val key = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
        return Cipher.getInstance("AES/GCM/NoPadding").apply {
            init(mode, SecretKeySpec(key, "AES"), GCMParameterSpec(128, iv))
        }
    }

    private fun encode(bytes: ByteArray) = Base64.getEncoder().encodeToString(bytes)
    private fun decode(file: JSONObject, name: String) = Base64.getDecoder().decode(file.getString(name))

    private fun toJson(s: ServerConfig) = JSONObject()
        .put("type", s.type).put("name", s.name).put("url", s.baseUrl).put("certificate", s.certFingerprint)
        .put("altUrl", s.altUrl).put("altCertificate", s.altCertFingerprint)
        .put("apiKey", s.apiKey).put("username", s.username).put("password", s.password).put("headers", s.headers)

    private fun fromJson(o: JSONObject) = ServerConfig(
        type = ServerType.valueOf(o.getString("type")).name,
        name = o.optString("name"),
        baseUrl = o.getString("url"),
        certFingerprint = o.optString("certificate"),
        altUrl = o.optString("altUrl"),
        altCertFingerprint = o.optString("altCertificate"),
        apiKey = o.optString("apiKey"),
        username = o.optString("username"),
        password = o.optString("password"),
        headers = o.optString("headers"),
    )
}
