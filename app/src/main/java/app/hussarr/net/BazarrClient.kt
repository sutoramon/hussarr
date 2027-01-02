package app.hussarr.net

import app.hussarr.data.ServerConfig
import org.json.JSONObject

data class SubtitleLanguage(val name: String, val code: String, val forced: Boolean, val hearingImpaired: Boolean)

/** An episode or, when [seriesId] is null, a movie without some of its subtitles. */
data class MissingSubtitles(
    val id: Long,
    val seriesId: Long?,
    val title: String,
    val detail: String,
    val languages: List<SubtitleLanguage>,
)

class BazarrClient(server: ServerConfig) {
    private val rest = RestClient(server, mapOf("X-API-KEY" to server.apiKey))

    fun version(): String =
        JSONObject(rest.get("api/system/status")).optJSONObject("data")?.text("bazarr_version").orEmpty()

    fun missing(limit: Int = 100): List<MissingSubtitles> {
        val page = mapOf("start" to 0, "length" to limit)
        val movies = data("api/movies/wanted", page) { o ->
            MissingSubtitles(o.optLong("radarrId"), null, o.text("title"), "", o.languages())
        }
        val episodes = data("api/episodes/wanted", page) { o ->
            MissingSubtitles(
                id = o.optLong("sonarrEpisodeId"),
                seriesId = o.optLong("sonarrSeriesId"),
                title = o.text("seriesTitle"),
                detail = listOf(o.text("episode_number"), o.text("episodeTitle")).filter { it.isNotBlank() }.joinToString("  "),
                languages = o.languages(),
            )
        }
        return movies + episodes
    }

    /** What is missing for a movie, or for each episode of a series, by id. What Bazarr does not know is left out. */
    fun missingOf(id: Long, tv: Boolean): Map<Long, List<SubtitleLanguage>> =
        if (tv) {
            data("api/episodes", mapOf("seriesid[]" to id)) { o -> o.optLong("sonarrEpisodeId") to o.languages() }.toMap()
        } else {
            data("api/movies", mapOf("radarrid[]" to id)) { o -> o.optLong("radarrId") to o.languages() }.toMap()
        }

    /** Bazarr searches its providers while the request waits, hence the long timeout. */
    fun download(item: MissingSubtitles, language: SubtitleLanguage) {
        val common = mapOf(
            "language" to language.code,
            "forced" to language.forced.python(),
            "hi" to language.hearingImpaired.python(),
        )
        if (item.seriesId == null) {
            rest.send("PATCH", "api/movies/subtitles", common + ("radarrid" to item.id), timeoutSec = 120)
        } else {
            val ids = mapOf("seriesid" to item.seriesId, "episodeid" to item.id)
            rest.send("PATCH", "api/episodes/subtitles", common + ids, timeoutSec = 120)
        }
    }

    private fun <T> data(path: String, query: Map<String, Any?>, parse: (JSONObject) -> T): List<T> =
        JSONObject(rest.get(path, query, timeoutSec = 30)).optJSONArray("data")?.mapObjects(parse).orEmpty()

    private fun JSONObject.languages() = optJSONArray("missing_subtitles")?.mapObjects { l ->
        SubtitleLanguage(l.text("name"), l.text("code2"), l.optBoolean("forced"), l.optBoolean("hi"))
    }.orEmpty()

    private fun Boolean.python() = if (this) "True" else "False"
}
