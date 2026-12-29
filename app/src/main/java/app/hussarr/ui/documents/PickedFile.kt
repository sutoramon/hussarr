package app.hussarr.ui.documents

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import java.io.InputStream

/** A file that the user chose from the phone. It is read while it is sent, and no copy is made. */
class PickedFile(val name: String, val mime: String, val size: Long, val open: () -> InputStream)

/** Throws when the app that has the file does not hand it over. */
fun pickedFile(context: Context, uri: Uri): PickedFile {
    val resolver = context.contentResolver
    fun open() = resolver.openInputStream(uri) ?: throw java.io.FileNotFoundException()
    val name = resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
        if (c.moveToFirst()) c.getString(0) else null
    }
    // Some apps report no size or a wrong one, and the server is told exactly how much will come.
    val size = open().use { stream ->
        val buffer = ByteArray(64 * 1024)
        generateSequence { stream.read(buffer) }.takeWhile { it >= 0 }.sumOf { it.toLong() }
    }
    return PickedFile(name?.ifBlank { null } ?: "document", resolver.getType(uri) ?: "application/octet-stream", size, ::open)
}
