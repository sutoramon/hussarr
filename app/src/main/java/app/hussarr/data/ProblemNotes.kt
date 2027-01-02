package app.hussarr.data

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONObject

/** What the app remembers about problems, by their keys: when it saw them first, and which the user does not want to see. */
data class ProblemNotes(
    val seen: Map<String, Long> = emptyMap(),
    /** Until when; [Long.MAX_VALUE] for as long as the problem lasts. */
    val hidden: Map<String, Long> = emptyMap(),
) {
    fun isHidden(key: String, now: Long): Boolean = hidden[key]?.let { it > now } == true

    /**
     * After a look at the servers. [present] are the problems there are, [silent] the servers that did not answer:
     * what was wrong there may still be.
     */
    fun after(present: Set<String>, silent: Set<Long>, now: Long): ProblemNotes {
        fun stays(key: String) = key in present || serverOf(key) in silent
        return ProblemNotes(
            seen = seen.filterKeys(::stays) + present.filter { it !in seen }.associateWith { now },
            hidden = hidden.filter { (key, until) -> until > now && stays(key) },
        )
    }

    fun encode(): String = JSONObject().put("seen", JSONObject(seen)).put("hidden", JSONObject(hidden)).toString()

    companion object {
        fun decode(text: String?): ProblemNotes = runCatching {
            val o = JSONObject(text!!)
            fun times(name: String) = o.getJSONObject(name).let { t -> t.keys().asSequence().associateWith(t::getLong) }
            ProblemNotes(times("seen"), times("hidden"))
        }.getOrDefault(ProblemNotes())

        /** Keys look like "kind/server/…"; those of several servers at once have no number there. */
        private fun serverOf(key: String): Long = key.split('/').getOrNull(1)?.toLongOrNull() ?: -1
    }
}

class ProblemStore private constructor(context: Context) {
    private val prefs = context.getSharedPreferences("problems", Context.MODE_PRIVATE)
    private val _notes = MutableStateFlow(ProblemNotes.decode(prefs.getString("notes", null)))
    val notes = _notes.asStateFlow()

    fun update(change: (ProblemNotes) -> ProblemNotes) {
        val next = change(_notes.value)
        if (next == _notes.value) return
        prefs.edit().putString("notes", next.encode()).apply()
        _notes.value = next
    }

    companion object {
        @Volatile private var instance: ProblemStore? = null

        fun get(context: Context): ProblemStore = instance ?: synchronized(this) {
            instance ?: ProblemStore(context.applicationContext).also { instance = it }
        }
    }
}
