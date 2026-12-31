package app.hussarr.net

import app.hussarr.data.ServerConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.EventListener
import okhttp3.FormBody
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.IOException
import java.io.InterruptedIOException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLHandshakeException
import javax.net.ssl.SSLPeerUnverifiedException

/** Blocking HTTP calls against one configured server; failures are always [ApiException]s. */
internal class RestClient(
    private val server: ServerConfig,
    private val headers: Map<String, String> = emptyMap(),
) {
    fun get(path: String, query: Map<String, Any?> = emptyMap(), timeoutSec: Long = 0): String =
        raw(path, query, timeoutSec = timeoutSec) { it.textOrThrow() }

    fun postJson(path: String, json: JSONObject, timeoutSec: Long = 0): String =
        raw(path, body = json.toString().toRequestBody(JSON), timeoutSec = timeoutSec) { it.textOrThrow() }

    fun putJson(path: String, json: JSONObject): String =
        raw(path, body = json.toString().toRequestBody(JSON), method = "PUT") { it.textOrThrow() }

    fun patchJson(path: String, json: JSONObject): String =
        raw(path, body = json.toString().toRequestBody(JSON), method = "PATCH") { it.textOrThrow() }

    fun send(method: String, path: String, query: Map<String, Any?> = emptyMap(), timeoutSec: Long = 0) {
        raw(path, query, method = method, timeoutSec = timeoutSec) { it.textOrThrow() }
    }

    /** Runs a request and hands over the raw response, whatever its status. */
    fun <T> raw(
        path: String,
        query: Map<String, Any?> = emptyMap(),
        extraHeaders: Map<String, String> = emptyMap(),
        body: RequestBody? = null,
        method: String = if (body == null) "GET" else "POST",
        timeoutSec: Long = 0,
        read: (Response) -> T,
    ): T {
        val routes = Routes.inOrder(server.addresses).flatMap { address ->
            val detour = Http.parseUrl(address.url)?.let { PhoneNetwork.detour(it.host) }
            listOfNotNull(address to null, detour?.let { address to it })
        }
        var firstFailure: ApiException? = null
        routes.forEachIndexed { i, (address, sockets) ->
            val last = i == routes.lastIndex
            val base = Http.parseUrl(address.url) ?: throw firstFailure ?: ApiException.InvalidUrl()
            val request = Request.Builder().url(
                base.newBuilder()
                    .addPathSegments(path)
                    .apply { query.forEach { (k, v) -> if (v != null) addQueryParameter(k, v.toString()) } }
                    .build(),
            ).apply {
                server.extraHeaders.forEach { (k, v) -> header(k, v) }
                // The service's own come last, so that they win.
                (headers + extraHeaders).forEach { (k, v) ->
                    // Header values are ASCII only; a pasted key can hold anything.
                    if (v.isNotBlank()) runCatching { header(k, v.trim()) }.getOrElse { throw ApiException.Unauthorized() }
                }
                method(method, body ?: if (method == "GET" || method == "DELETE") null else EMPTY)
            }.build()

            // Another address may only be tried while the server cannot have seen the request.
            var sent = false
            val client = Http.clientFor(address.certFingerprint).newBuilder().apply {
                if (timeoutSec > 0) readTimeout(timeoutSec, TimeUnit.SECONDS)
                if (!last) connectTimeout(3, TimeUnit.SECONDS)
                if (sockets != null) socketFactory(sockets)
                eventListener(object : EventListener() {
                    override fun requestHeadersStart(call: Call) {
                        sent = true
                    }
                })
            }.build()
            try {
                val result = client.newCall(request).execute().use(read)
                Routes.worked(server.addresses, address)
                return result
            } catch (e: IOException) {
                val failure = e.toApiException()
                if (firstFailure == null) firstFailure = failure
                if (sent || last) throw if (sent) failure else firstFailure!!
            }
        }
        throw firstFailure ?: ApiException.InvalidUrl()
    }

    companion object {
        private val EMPTY = ByteArray(0).toRequestBody()
        val JSON = "application/json".toMediaType()

        fun form(vararg fields: Pair<String, String>): RequestBody =
            FormBody.Builder().apply { fields.forEach { (k, v) -> add(k, v) } }.build()
    }
}

/** Remembers which of a server's addresses answered last, so the other one is not tried first every time. */
object Routes {
    private val preferred = ConcurrentHashMap<List<ServerConfig.Address>, ServerConfig.Address>()

    internal fun inOrder(addresses: List<ServerConfig.Address>): List<ServerConfig.Address> {
        val first = preferred[addresses] ?: return addresses
        return listOf(first) + (addresses - first)
    }

    internal fun worked(addresses: List<ServerConfig.Address>, address: ServerConfig.Address) {
        if (addresses.size > 1) preferred[addresses] = address
    }

    /** Called when the phone changes networks, so the usual address gets the first try again. */
    fun reset() = preferred.clear()
}

private fun IOException.toApiException(): ApiException = when (this) {
    is ApiException -> this
    is SSLHandshakeException, is SSLPeerUnverifiedException -> ApiException.UntrustedCertificate(this)
    is InterruptedIOException -> ApiException.Timeout(this)
    else -> ApiException.Unreachable(this)
}

internal fun Response.textOrThrow(): String {
    val text = body?.string().orEmpty()
    return when (code) {
        in 200..299 -> text
        in 300..399 -> throw ApiException.Redirected(header("Location").orEmpty())
        401, 403 -> throw ApiException.Unauthorized()
        else -> throw errorDetail(text)?.let { ApiException.Server(it) } ?: ApiException.Http(code)
    }
}

/** Sonarr and Radarr explain failures as {"message": …} or [{"errorMessage": …}]. */
private fun errorDetail(body: String): String? = runCatching {
    if (body.trimStart().startsWith("[")) {
        JSONArray(body).getJSONObject(0).optString("errorMessage")
    } else {
        JSONObject(body).optString("message")
    }
}.getOrNull()?.takeIf { it.isNotBlank() }?.take(200)

/** Runs a blocking client call off the main thread; no exception escapes except cancellation. */
suspend fun <T> apiCall(block: () -> T): Result<T> = withContext(Dispatchers.IO) {
    try {
        Result.success(block())
    } catch (e: CancellationException) {
        throw e
    } catch (e: ApiException) {
        Result.failure(e)
    } catch (e: JSONException) {
        Result.failure(ApiException.BadResponse(e))
    } catch (e: Exception) {
        Result.failure(ApiException.BadResponse(e))
    }
}

internal fun <T> JSONArray.mapObjects(transform: (JSONObject) -> T): List<T> =
    (0 until length()).mapNotNull { optJSONObject(it) }.map(transform)

internal fun String.toBody(): RequestBody = toRequestBody(RestClient.JSON)

internal fun JSONArray?.strings(): List<String> =
    if (this == null) emptyList() else (0 until length()).map { optString(it) }

/** optString() turns JSON null into the text "null"; this does not. */
internal fun JSONObject.text(name: String): String = if (isNull(name)) "" else optString(name)
