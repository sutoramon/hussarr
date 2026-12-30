package app.hussarr.widget

import app.hussarr.net.ArrEpisode
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

/** Lines of a widget; stored, because the launcher can ask for them at any time. */
data class WidgetRows(val rows: List<Row>, val status: String) {
    data class Row(
        val title: String,
        val detail: String = "",
        /** A drawable of this version of the app. */
        val icon: Int = 0,
        val bad: Boolean = false,
        /** From 0 to 1000. */
        val progress: Int = 0,
        /** The day an episode airs; put into words when it is shown, because the day may have changed since. */
        val date: LocalDate? = null,
        /** The address of a poster. */
        val image: String = "",
        /** The page of the app that has more, by its name. */
        val page: String = "",
    )

    fun toJson(): String = JSONObject().put("status", status).put(
        "rows",
        JSONArray(
            rows.map {
                JSONObject().put("title", it.title).put("detail", it.detail).put("icon", it.icon).put("bad", it.bad).put("progress", it.progress)
                    .put("date", it.date?.toString().orEmpty()).put("image", it.image).put("page", it.page)
            },
        ),
    ).toString()

    companion object {
        fun now(): String = LocalTime.now().format(DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT))

        fun fromJson(text: String): WidgetRows? = runCatching {
            val o = JSONObject(text)
            val list = o.getJSONArray("rows")
            WidgetRows(
                (0 until list.length()).map { list.getJSONObject(it) }.map {
                    Row(
                        it.getString("title"), it.getString("detail"), it.getInt("icon"), it.getBoolean("bad"), it.getInt("progress"),
                        it.getString("date").takeIf { d -> d.isNotEmpty() }?.let(LocalDate::parse), it.getString("image"), it.getString("page"),
                    )
                },
                o.getString("status"),
            )
        }.getOrNull()

        /** What has not been downloaded yet, in the order it airs. */
        fun of(episodes: List<ArrEpisode>, page: String, now: String) = WidgetRows(
            episodes.filter { !it.hasFile }.sortedBy { it.airDate }.map {
                Row(it.seriesTitle, listOf("S%02dE%02d".format(it.season, it.episode), it.title).filter(String::isNotBlank).joinToString(" · "), date = it.airDate, image = it.poster, page = page)
            },
            now,
        )
    }
}
