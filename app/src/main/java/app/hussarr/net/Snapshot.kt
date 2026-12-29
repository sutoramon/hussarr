package app.hussarr.net

import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import java.io.File
import java.io.IOException
import java.security.MessageDigest

/**
 * Keeps the last answers behind the home page, so that it has something to show before the servers
 * answer. Only what is asked for within [record] is kept: never photos, documents or credentials.
 */
object Snapshot : Interceptor {
    /** Set once at the start; without it nothing is kept. */
    @Volatile
    var folder: File? = null

    private enum class Mode { RECORD, REPLAY }

    private class Use(val server: Long, val mode: Mode)

    // Calls are blocking, so everything one call asks for happens on its own thread.
    private val use = ThreadLocal<Use>()

    fun <T> record(server: Long, call: () -> T): T = within(Use(server, Mode.RECORD), call)

    /** Fails like a server that can't be reached when nothing was kept. */
    fun <T> replay(server: Long, call: () -> T): T = within(Use(server, Mode.REPLAY), call)

    private fun <T> within(new: Use, call: () -> T): T {
        use.set(new)
        try {
            return call()
        } finally {
            use.remove()
        }
    }

    /** When something was last kept for this server. */
    fun time(server: Long): Long? = files(server).maxOfOrNull { it.lastModified() }

    fun forget(server: Long) = files(server).forEach { it.delete() }

    fun forgetAllBut(servers: Set<Long>) {
        folder?.listFiles().orEmpty().filter { it.name.toLongOrNull() !in servers }.forEach { it.deleteRecursively() }
    }

    private fun files(server: Long): List<File> = folder?.let { File(it, "$server").listFiles() }.orEmpty().toList()

    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val now = use.get()
        val dir = folder
        if (now == null || dir == null) return chain.proceed(request)
        val file = File(File(dir, "${now.server}"), key(request))
        if (now.mode == Mode.REPLAY) {
            val text = runCatching { file.readText() }.getOrNull() ?: throw IOException("Nothing kept")
            return Response.Builder().request(request).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                .body(text.toResponseBody(JSON)).build()
        }
        val response = chain.proceed(request)
        if (response.isSuccessful) {
            val text = response.peekBody(MAX_BYTES + 1).string()
            // Login pages and the like are no data.
            if (text.length <= MAX_BYTES && text.trimStart().firstOrNull() in setOf('{', '[')) {
                // A half-written file would be worse than none.
                runCatching {
                    file.parentFile?.mkdirs()
                    val new = File(file.path + ".new")
                    new.writeText(text)
                    new.renameTo(file)
                }
            }
        }
        return response
    }

    /** Without the values of the query, which can hold a date or a key. */
    private fun key(request: Request): String {
        val body = Buffer().also { request.body?.writeTo(it) }.readUtf8()
        val what = "${request.method} ${request.url.encodedPath} ${request.url.queryParameterNames} $body"
        return MessageDigest.getInstance("SHA-256").digest(what.toByteArray()).joinToString("") { "%02x".format(it) }
    }

    private const val MAX_BYTES = 4L * 1024 * 1024
    private val JSON = "application/json".toMediaType()
}
