package app.hussarr.data

import app.hussarr.net.Http
import org.json.JSONArray
import org.json.JSONObject

/** A web page to open in the browser, for services that the app has no page for. */
data class Bookmark(val name: String, val url: String) {
    val title: String get() = name.ifBlank { Http.parseUrl(url)?.host ?: url }

    companion object {
        /** What is typed without a scheme is most often an address at home; null when it is none at all. */
        fun address(text: String): String? {
            val url = text.trim()
            return (if ("://" in url) url else "http://$url").takeIf { url.isNotEmpty() && Http.parseUrl(it) != null }
        }

        fun encode(list: List<Bookmark>): String = JSONArray(list.map { JSONObject().put("name", it.name).put("url", it.url) }).toString()

        fun decode(text: String?): List<Bookmark> = runCatching {
            val list = JSONArray(text)
            // An address could come from a file, so it is checked again.
            (0 until list.length()).map { list.getJSONObject(it) }.mapNotNull { o -> address(o.getString("url"))?.let { Bookmark(o.optString("name"), it) } }
        }.getOrDefault(emptyList())
    }
}
