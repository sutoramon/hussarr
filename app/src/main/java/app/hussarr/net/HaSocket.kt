package app.hussarr.net

import app.hussarr.data.ServerConfig
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.buffer
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.filterIsInstance
import kotlinx.coroutines.flow.mapNotNull
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit

/** What Home Assistant knows about an entity besides its state. */
data class HaPlace(
    val area: String = "",
    val device: String = "",
    val deviceName: String = "",
    /** The name without that of the device; empty for the main thing a device does. */
    val short: String = "",
    /** Settings and diagnostics, which Home Assistant itself keeps apart. */
    val minor: Boolean = false,
    val hidden: Boolean = false,
    /** Chosen in Home Assistant as the thermometer or hygrometer of its room. */
    val ofRoom: Boolean = false,
)

/**
 * The WebSocket of Home Assistant. It tells changes as they happen, and it is the only way to learn
 * rooms and devices without an administrator's token.
 */
class HaSocket(private val server: ServerConfig) {
    private sealed interface Message {
        /** [id] is the place of its command. */
        data class Answer(val id: Int, val body: JSONObject) : Message
        data class Event(val body: JSONObject) : Message
    }

    /** By entity id. */
    suspend fun places(): Map<String, HaPlace> {
        val answers = messages("config/entity_registry/list_for_display", "config/device_registry/list", "config/area_registry/list")
            .filterIsInstance<Message.Answer>().take(3).toList().associate { it.id to it.body }
        fun list(id: Int, inside: String? = null): List<JSONObject> {
            val body = answers.getValue(id)
            if (!body.optBoolean("success")) throw ApiException.Forbidden()
            val list: JSONArray? = if (inside == null) body.optJSONArray("result") else body.optJSONObject("result")?.optJSONArray(inside)
            return list?.mapObjects { it }.orEmpty()
        }
        val areas = list(3).associate { it.text("area_id") to it.text("name") }
        val chosen = list(3).flatMap { listOf(it.text("temperature_entity_id"), it.text("humidity_entity_id")) }.toSet()
        val devices = list(2).associateBy { it.text("id") }
        return list(1, "entities").associate { e ->
            val device = devices[e.text("di")]
            val name = device?.text("name_by_user").orEmpty().ifBlank { device?.text("name").orEmpty() }
            e.text("ei") to HaPlace(
                // An entity can be in another room than its device.
                area = areas[e.text("ai").ifBlank { device?.text("area_id").orEmpty() }].orEmpty(),
                device = e.text("di"),
                deviceName = name,
                short = e.text("en"),
                minor = e.has("ec"),
                hidden = e.optBoolean("hb"),
                ofRoom = e.text("ei") in chosen,
            )
        }
    }

    /** New states until the connection ends, which is an error. */
    fun changes(): Flow<HaEntity> = messages("subscribe_events").mapNotNull { message ->
        val data = (message as? Message.Event)?.body?.optJSONObject("event")?.optJSONObject("data")
        data?.optJSONObject("new_state")?.let(HomeAssistantClient::entity)
    }.buffer(Channel.UNLIMITED)

    private fun messages(vararg commands: String): Flow<Message> = callbackFlow {
        val address = Routes.inOrder(server.addresses).first()
        val url = (Http.parseUrl(address.url) ?: throw ApiException.InvalidUrl()).newBuilder().addPathSegments("api/websocket").build()
        val client = Http.clientFor(address.certFingerprint).newBuilder().apply {
            // Tells when the connection is gone although nobody closed it.
            pingInterval(30, TimeUnit.SECONDS)
            PhoneNetwork.detour(url.host)?.let { socketFactory(it) }
        }.build()
        val listener = object : WebSocketListener() {
            override fun onMessage(webSocket: WebSocket, text: String) {
                val o = runCatching { JSONObject(text) }.getOrNull() ?: return
                when (o.optString("type")) {
                    "auth_required" -> webSocket.send(JSONObject().put("type", "auth").put("access_token", HomeAssistantClient.token(server)).toString())
                    "auth_ok" -> commands.forEachIndexed { i, type ->
                        val body = JSONObject().put("id", i + 1).put("type", type)
                        if (type == "subscribe_events") body.put("event_type", "state_changed")
                        webSocket.send(body.toString())
                    }
                    "auth_invalid" -> close(ApiException.Unauthorized())
                    "result" -> trySend(Message.Answer(o.optInt("id"), o))
                    "event" -> trySend(Message.Event(o))
                }
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                close(ApiException.Unreachable(t as? IOException ?: IOException(t)))
            }

            override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                webSocket.close(code, null)
                close(ApiException.Unreachable(IOException(reason)))
            }
        }
        val socket = client.newWebSocket(Request.Builder().url(url).apply { server.extraHeaders.forEach { (k, v) -> header(k, v) } }.build(), listener)
        awaitClose { socket.cancel() }
    }.buffer(Channel.UNLIMITED)
}
