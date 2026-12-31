package app.hussarr.background

import org.json.JSONArray
import org.json.JSONObject

sealed interface Alert {
    data class Finished(val title: String) : Alert
    data class Failed(val title: String) : Alert
    data class Stuck(val title: String, val reason: String) : Alert
    data class ServerDown(val name: String) : Alert
    data class ServerUp(val name: String) : Alert
    data class Trouble(val server: String, val title: String, val text: String) : Alert
    /** What was reported as [Trouble] is fine again. */
    data class Recovered(val server: String, val title: String) : Alert
    /** No longer stuck: its notification is out of date, and what became of it is told by the others. */
    data class Cleared(val title: String) : Alert
}

/** Something that ended, as told by one server. [source] is that server's id. */
data class Ended(val source: Long, val downloadId: String, val title: String, val at: Long, val failed: Boolean)

data class Stuck(val key: String, val title: String, val reason: String)

/** Something that a server itself warns about. */
data class Trouble(
    val key: String,
    val title: String,
    val text: String,
    /** Whether the server would also tell that it is over, see [Observation.fine]. */
    val ends: Boolean = false,
)

/** What one look at the servers showed. */
data class Observation(
    /** Name and reachability of every server, by id. */
    val servers: Map<Long, Pair<String, Boolean>>,
    /** Events of Sonarr and Radarr. */
    val imports: List<Ended> = emptyList(),
    /** Events of the download clients. */
    val downloads: List<Ended> = emptyList(),
    /** Downloads that Sonarr or Radarr looks after, including those still in their queue. */
    val managedIds: Set<String> = emptySet(),
    val stuck: List<Stuck> = emptyList(),
    /** By server; one that could not be asked is missing. */
    val troubles: Map<Long, List<Trouble>> = emptyMap(),
    /** Keys of what is known to be well, by server. */
    val fine: Map<Long, Set<String>> = emptyMap(),
    /** Servers whose queue was seen; [stuck] says nothing about the others. */
    val queues: Set<Long> = emptySet(),
)

/** What has to be remembered between two looks. */
data class Memory(
    /** Time of the newest event seen, by server; the server's own clock. */
    val newest: Map<Long, Long> = emptyMap(),
    /** Unreachable once, so not reported yet. */
    val suspected: Set<Long> = emptySet(),
    val down: Set<Long> = emptySet(),
    /** Titles by key. */
    val stuck: Map<String, String> = emptyMap(),
    /** What each server warned about last time. */
    val troubles: Map<Long, Set<String>> = emptyMap(),
    /** Reported troubles whose end is waited for: titles by key, by server. */
    val open: Map<Long, Map<String, String>> = emptyMap(),
) {
    fun toJson(): String = JSONObject()
        .put("newest", JSONObject(newest.mapKeys { it.key.toString() }))
        .put("suspected", JSONArray(suspected)).put("down", JSONArray(down)).put("stuck", JSONObject(stuck))
        .put("troubles", JSONObject(troubles.map { (id, keys) -> "$id" to JSONArray(keys) }.toMap()))
        .put("open", JSONObject(open.map { (id, titles) -> "$id" to JSONObject(titles) }.toMap()))
        .toString()

    companion object {
        fun fromJson(text: String): Memory? = runCatching {
            val o = JSONObject(text)
            val newest = o.getJSONObject("newest")
            fun ids(name: String) = o.getJSONArray(name).let { a -> (0 until a.length()).map { a.getLong(it) }.toSet() }
            Memory(
                newest = newest.keys().asSequence().associate { it.toLong() to newest.getLong(it) },
                suspected = ids("suspected"),
                down = ids("down"),
                // An earlier version of the app remembered only the keys.
                stuck = o.optJSONObject("stuck")?.titles() ?: o.getJSONArray("stuck").let { a -> (0 until a.length()).associate { a.getString(it) to "" } },
                // Missing in what an earlier version of the app remembered.
                troubles = o.optJSONObject("troubles")?.let { t ->
                    t.keys().asSequence().associate { id -> id.toLong() to t.getJSONArray(id).let { a -> (0 until a.length()).map(a::getString).toSet() } }
                }.orEmpty(),
                open = o.optJSONObject("open")?.let { t -> t.keys().asSequence().associate { id -> id.toLong() to t.getJSONObject(id).titles() } }.orEmpty(),
            )
        }.getOrNull()

        private fun JSONObject.titles(): Map<String, String> = keys().asSequence().associateWith(::getString)
    }
}

/** Compares a look with the previous one. The first look only sets the baseline. */
fun watch(before: Memory?, now: Observation): Pair<List<Alert>, Memory> {
    val unreachable = now.servers.filterValues { !it.second }.keys
    // Everything gone at once means that the phone is away from the servers' network.
    if (now.servers.isEmpty() || unreachable.size == now.servers.size) return emptyList<Alert>() to (before ?: Memory())

    val known = before ?: Memory()
    fun isNew(e: Ended) = known.newest[e.source]?.let { e.at > it } ?: false

    val managed = now.managedIds.map { it.lowercase() }.toSet()
    val ended = now.imports.filter(::isNew) + now.downloads.filter { isNew(it) && it.downloadId.lowercase() !in managed }
    val alerts = buildList {
        // A season pack is one download with an event for every episode.
        ended.distinctBy { it.downloadId.lowercase().ifBlank { it.title } to it.failed }
            .forEach { add(if (it.failed) Alert.Failed(it.title) else Alert.Finished(it.title)) }
        if (before != null) {
            now.stuck.filter { it.key !in known.stuck }.distinctBy { it.title }.forEach { add(Alert.Stuck(it.title, it.reason)) }
            val still = now.stuck.map { it.title }.toSet()
            known.stuck.filterKeys { serverOf(it) in now.queues }.values.toSet().filter { it.isNotBlank() && it !in still }.forEach { add(Alert.Cleared(it)) }
        }
        known.open.forEach { (id, titles) ->
            titles.filterKeys { it in now.fine[id].orEmpty() }.values.forEach { add(Alert.Recovered(now.servers[id]?.first.orEmpty(), it)) }
        }
        now.troubles.forEach { (id, list) ->
            // The first look at a server only shows what was there before.
            val old = known.troubles[id] ?: return@forEach
            list.filter { it.key !in old && it.key !in known.open[id].orEmpty() }.forEach { add(Alert.Trouble(now.servers[id]?.first.orEmpty(), it.title, it.text)) }
        }
        now.servers.forEach { (id, server) ->
            val (name, reachable) = server
            // Two looks in a row, so that a restart or a brief outage stays quiet.
            if (!reachable && id in known.suspected) add(Alert.ServerDown(name))
            if (reachable && id in known.down) add(Alert.ServerUp(name))
        }
    }
    val down = unreachable.filter { it in known.suspected || it in known.down }.toSet()
    val newest = known.newest.filterKeys { it in now.servers } + (now.imports + now.downloads).groupBy { it.source }
        .mapValues { (id, events) -> maxOf(events.maxOf { it.at }, known.newest[id] ?: 0) }
    // Servers without any event yet need a baseline too, or their first event would be missed.
    val baseline = now.servers.filterValues { it.second }.keys.associateWith { newest[it] ?: 0L }
    return alerts to Memory(
        newest = baseline + newest,
        suspected = unreachable - down,
        down = down,
        // A server that did not answer has not lost its queue.
        stuck = known.stuck.filterKeys { serverOf(it) !in now.queues && serverOf(it) in now.servers } + now.stuck.associate { it.key to it.title },
        troubles = known.troubles.filterKeys { it in now.servers } + now.troubles.mapValues { (_, list) -> list.map { it.key }.toSet() },
        open = now.servers.keys.associateWith { id ->
            // Only what was reported: what was there at the first look is not news when it ends either.
            val reported = now.troubles[id].orEmpty().filter { it.ends && id in known.troubles && it.key !in known.troubles[id].orEmpty() }
            known.open[id].orEmpty().filterKeys { it !in now.fine[id].orEmpty() } + reported.associate { it.key to it.title }
        }.filterValues { it.isNotEmpty() },
    )
}

/** Keys of stuck downloads begin with the server's id. */
private fun serverOf(key: String): Long? = key.substringBefore('/').toLongOrNull()
