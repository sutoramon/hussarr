package app.hussarr

import app.hussarr.data.ServerConfig
import app.hussarr.data.ServerType
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest

data class Call(val method: String, val path: String, val query: Map<String, String?>, val body: String, val cookie: String?)

/** Answers by path and remembers what it was asked. */
class FakeServer(private val answer: (Call) -> MockResponse) {
    val calls = java.util.concurrent.CopyOnWriteArrayList<Call>()
    val web = MockWebServer().apply {
        dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val url = request.requestUrl!!
                val call = Call(
                    request.method!!, url.encodedPath, url.queryParameterNames.associateWith(url::queryParameter),
                    request.body.readUtf8(), request.getHeader("Cookie"),
                )
                calls += call
                return answer(call)
            }
        }
    }

    fun config(type: ServerType) = ServerConfig(
        id = 1, type = type.name, name = "", baseUrl = web.url("/").toString().trimEnd('/'),
        apiKey = "key", username = "user", password = "p&ss",
    )
}

fun json(body: String) = MockResponse().setBody(body)
fun status(code: Int) = MockResponse().setResponseCode(code)
