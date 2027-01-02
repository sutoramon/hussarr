package app.hussarr.demo

import org.json.JSONObject

/** Plex, with the same invented titles as Sonarr and Radarr, and one person listening. */
internal object DemoPlex {
    private var stopped = false

    private fun items(type: String, count: Int): List<JSONObject> = (0 until count).map { i ->
        obj(
            "ratingKey" to "${type.first()}$i", "type" to type, "title" to if (type == "artist") say("Band $i", "$i. zenekar") else DemoLibrary.titles[(i * 5 + type.length) % DemoLibrary.titles.size],
            "year" to 2025 - i, "thumb" to "/library/metadata/${i + type.length * 20}/thumb/1", "rating" to 6.2 + i * 0.3, "duration" to (90 + i * 7) * 60_000L, "leafCount" to 8 + i * 4,
            "summary" to say("An invented story for trying the app.", "Kitalált történet az alkalmazás kipróbálásához."),
        )
    }

    private val libraries get() = listOf(Triple("1", say("Movies", "Filmek"), "movie") to 412, Triple("2", say("TV shows", "Sorozatok"), "show") to 87, Triple("3", say("Music", "Zene"), "artist") to 156)

    fun answer(call: DemoCall, media: DemoPictures?): Any {
        val path = call.path
        return when {
            path.isBlank() -> container("version" to "1.43.0.10492-demo", "friendlyName" to "Tower")
            path == "library/sections" -> container("Directory" to arr(libraries.map { (l, _) -> obj("key" to l.first, "title" to l.second, "type" to l.third) }))
            path.endsWith("/allLeaves") -> container("Metadata" to arr(DemoLibrary.series.loaded(path.split('/')[2].removePrefix("demo").toLong() + 1).map { (s, e) -> obj("parentIndex" to s, "index" to e) }))
            path.endsWith("/refresh") -> obj()
            path.endsWith("/all") && call.query("includeGuids") != null -> container(
                "Metadata" to arr((if (path.split('/')[2] == "2") DemoLibrary.series else DemoLibrary.movies).withFiles().map { i -> obj("ratingKey" to "demo$i", "title" to DemoLibrary.title(i), "Guid" to arr(listOf(obj("id" to (if (path.split('/')[2] == "2") "tvdb" else "tmdb") + "://$i")))) }),
            )
            path.endsWith("/all") -> libraries.firstOrNull { it.first.first == path.split('/')[2] }?.let { (l, total) -> container("totalSize" to total, "Metadata" to arr(items(l.third, 8))) } ?: Unit
            path == "status/sessions/terminate" -> obj().also { stopped = true }
            path == "status/sessions" -> container(
                "Metadata" to arr(
                    if (stopped) emptyList() else listOf(
                        obj(
                            "type" to "movie", "title" to DemoLibrary.titles[4], "year" to 2024, "duration" to 1000, "viewOffset" to 610,
                            "User" to obj("title" to "Bence"), "Player" to obj("title" to say("Bedroom TV", "Hálószobai TV"), "state" to "playing"), "Session" to obj("id" to "demo"),
                        ),
                    ),
                ),
            )
            path == "hubs/search" -> {
                val text = call.query("query").orEmpty()
                container("Hub" to arr(listOf("movie", "show", "artist").map { t -> obj("type" to t, "Metadata" to arr(items(t, 8).filter { it.getString("title").contains(text, ignoreCase = true) })) }))
            }
            path == "photo/:/transcode" -> media?.landscape(call.query("url").orEmpty().split('/').getOrNull(3)?.toIntOrNull() ?: 0, 300, 450) ?: Unit
            else -> Unit
        }
    }

    private fun container(vararg fields: Pair<String, Any?>) = obj("MediaContainer" to obj(*fields))
}
