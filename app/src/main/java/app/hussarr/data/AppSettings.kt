package app.hussarr.data

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

/** How a page of photos is laid out. */
enum class PhotoLayout { SMALL, MEDIUM, LARGE, MOSAIC, LIST }

enum class ThemeChoice { SYSTEM, LIGHT, DARK }

/** Each language is written in itself, so it can be found from any other. */
enum class LanguageChoice(val tag: String, val label: String) { ENGLISH("en", "English"), HUNGARIAN("hu", "Magyar") }

data class AppSettings(
    val theme: ThemeChoice = ThemeChoice.SYSTEM,
    val lock: Boolean = false,
    val notifyFinished: Boolean = false,
    val notifyProblems: Boolean = false,
    val notifyServers: Boolean = false,
    val notifyUnraid: Boolean = false,
    val photoLayout: PhotoLayout = PhotoLayout.MEDIUM,
    val photosByDay: Boolean = false,
    val language: LanguageChoice = LanguageChoice.ENGLISH,
    val home: HomeLayout = HomeLayout(),
    val wake: List<WakeDevice> = emptyList(),
    val bookmarks: List<Bookmark> = emptyList(),
) {
    val notifies: Boolean get() = notifyFinished || notifyProblems || notifyServers || notifyUnraid
}

/** App-wide choices that are not tied to a server. */
class SettingsStore private constructor(context: Context) {
    private val prefs = prefs(context)
    private val _settings = MutableStateFlow(read())
    val settings = _settings.asStateFlow()

    fun update(change: (AppSettings) -> AppSettings) {
        val next = change(_settings.value)
        prefs.edit()
            .putString("theme", next.theme.name)
            .putBoolean("lock", next.lock)
            .putBoolean("notifyFinished", next.notifyFinished)
            .putBoolean("notifyProblems", next.notifyProblems)
            .putBoolean("notifyServers", next.notifyServers)
            .putBoolean("notifyUnraid", next.notifyUnraid)
            .putString("wake", WakeDevice.encode(next.wake))
            .putString("bookmarks", Bookmark.encode(next.bookmarks))
            .putString("photoLayout", next.photoLayout.name)
            .putBoolean("photosByDay", next.photosByDay)
            .putString("language", next.language.name)
            .putString("home", next.home.encode())
            .apply()
        _settings.value = next
    }

    private fun read() = AppSettings(
        theme = runCatching { ThemeChoice.valueOf(prefs.getString("theme", "")!!) }.getOrDefault(ThemeChoice.SYSTEM),
        lock = prefs.getBoolean("lock", false),
        notifyFinished = prefs.getBoolean("notifyFinished", false),
        notifyProblems = prefs.getBoolean("notifyProblems", false),
        notifyServers = prefs.getBoolean("notifyServers", false),
        notifyUnraid = prefs.getBoolean("notifyUnraid", false),
        wake = WakeDevice.decode(prefs.getString("wake", null)),
        bookmarks = Bookmark.decode(prefs.getString("bookmarks", null)),
        photoLayout = runCatching { PhotoLayout.valueOf(prefs.getString("photoLayout", "")!!) }.getOrDefault(PhotoLayout.MEDIUM),
        photosByDay = prefs.getBoolean("photosByDay", false),
        language = language(prefs),
        home = HomeLayout.decode(prefs.getString("home", null)),
    )

    companion object {
        private fun prefs(context: Context) = context.getSharedPreferences("settings", Context.MODE_PRIVATE)

        private fun language(prefs: SharedPreferences) =
            LanguageChoice.entries.firstOrNull { it.name == prefs.getString("language", null) } ?: LanguageChoice.ENGLISH

        /** For the moment when there is no application yet to hold the store. */
        fun language(context: Context): LanguageChoice = language(prefs(context))

        @Volatile private var instance: SettingsStore? = null

        fun get(context: Context): SettingsStore = instance ?: synchronized(this) {
            instance ?: SettingsStore(context.applicationContext).also { instance = it }
        }
    }
}
