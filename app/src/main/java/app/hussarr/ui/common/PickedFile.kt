package app.hussarr.ui.common

import android.content.Context
import android.database.Cursor
import android.net.Uri
import android.provider.OpenableColumns
import java.io.FileNotFoundException
import java.io.InputStream
import java.security.MessageDigest
import java.time.Instant

/** A file that the user chose from the phone. It is read while it is sent, and no copy is made. */
class PickedFile(
    val name: String,
    val mime: String,
    val size: Long,
    /** When a photo was taken or a file changed, as far as the phone knows. */
    val time: Instant?,
    /** In hexadecimal. */
    val sha1: String,
    val open: () -> InputStream,
)

/** Throws when the app that has the file does not hand it over. */
fun pickedFile(context: Context, uri: Uri): PickedFile {
    val resolver = context.contentResolver
    fun open() = resolver.openInputStream(uri) ?: throw FileNotFoundException()
    var name: String? = null
    var time: Instant? = null
    // Every app offers other columns, and asking for an unknown one can fail.
    runCatching { resolver.query(uri, null, null, null, null) }.getOrNull()?.use { c ->
        if (!c.moveToFirst()) return@use
        name = c.column(OpenableColumns.DISPLAY_NAME) { c.getString(it) }
        time = c.millis("datetaken") ?: c.millis("last_modified") ?: c.millis("date_modified")?.let { Instant.ofEpochSecond(it.toEpochMilli()) }
    }
    // Some apps report no size or a wrong one, and the server is told exactly how much will come.
    val digest = MessageDigest.getInstance("SHA-1")
    var size = 0L
    open().use { stream ->
        val buffer = ByteArray(64 * 1024)
        while (true) {
            val n = stream.read(buffer)
            if (n < 0) break
            digest.update(buffer, 0, n)
            size += n
        }
    }
    val sha1 = digest.digest().joinToString("") { "%02x".format(it) }
    return PickedFile(name?.ifBlank { null } ?: "file", resolver.getType(uri) ?: "application/octet-stream", size, time, sha1, ::open)
}

private fun <T> Cursor.column(name: String, read: (Int) -> T): T? = getColumnIndex(name).takeIf { it >= 0 && !isNull(it) }?.let(read)

private fun Cursor.millis(name: String): Instant? = column(name) { getLong(it) }?.takeIf { it > 0 }?.let(Instant::ofEpochMilli)
