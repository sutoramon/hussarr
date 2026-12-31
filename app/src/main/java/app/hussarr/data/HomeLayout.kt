package app.hussarr.data

/** Parts of the first page, in the order they have until the user changes it. */
enum class HomeSection(val shownAtFirst: Boolean = true) {
    NEWEST, PLAYING, SERVICES, SYSTEM(false), WAKE, BOOKMARKS, SMART_HOME, DOWNLOADS, RECENT, UPCOMING, PHOTOS(false), STORAGE, HISTORY
}

/**
 * What the first page shows. [order] and [tileOrder] may lack entries: a section that a later
 * version adds, and a server that was added since, then come at their usual place or at the end.
 */
data class HomeLayout(
    val order: List<HomeSection> = HomeSection.entries,
    val hidden: Set<HomeSection> = HomeSection.entries.filter { !it.shownAtFirst }.toSet(),
    val tileOrder: List<Long> = emptyList(),
    val hiddenTiles: Set<Long> = emptySet(),
    val compactTiles: Boolean = false,
) {
    val sections: List<HomeSection> get() = order.filter { it !in hidden }

    fun shows(section: HomeSection) = section !in hidden

    fun toggle(section: HomeSection) = copy(hidden = if (section in hidden) hidden - section else hidden + section)

    fun toggleTile(id: Long) = copy(hiddenTiles = if (id in hiddenTiles) hiddenTiles - id else hiddenTiles + id)

    fun move(section: HomeSection, by: Int) = copy(order = order.moved(section, by))

    /** All servers in the user's order, hidden ones included. */
    fun arrange(servers: List<ServerConfig>): List<ServerConfig> =
        servers.sortedBy { s -> tileOrder.indexOf(s.id).let { if (it < 0) Int.MAX_VALUE else it } }

    fun moveTile(servers: List<ServerConfig>, id: Long, by: Int) = copy(tileOrder = arrange(servers).map { it.id }.moved(id, by))

    fun encode(): String = listOf(
        order.joinToString(","), hidden.joinToString(","), tileOrder.joinToString(","), hiddenTiles.joinToString(","), "$compactTiles",
    ).joinToString(";")

    companion object {
        fun decode(text: String?): HomeLayout {
            val parts = text?.split(';')?.takeIf { it.size == 5 } ?: return HomeLayout()
            fun sections(part: String) = part.split(',').mapNotNull { name -> HomeSection.entries.firstOrNull { it.name == name } }.distinct()
            fun ids(part: String) = part.split(',').mapNotNull { it.toLongOrNull() }.distinct()
            val known = sections(parts[0])
            val order = known.toMutableList()
            // A new section goes behind the one that it usually follows.
            HomeSection.entries.filter { it !in known }.forEach { new ->
                val before = HomeSection.entries.take(new.ordinal).lastOrNull { it in order }
                order.add(if (before == null) 0 else order.indexOf(before) + 1, new)
            }
            val hidden = sections(parts[1]) + order.filter { it !in known && !it.shownAtFirst }
            return HomeLayout(order, hidden.toSet(), ids(parts[2]), ids(parts[3]).toSet(), parts[4].toBoolean())
        }

        private fun <T> List<T>.moved(item: T, by: Int): List<T> {
            val from = indexOf(item)
            val to = (from + by).coerceIn(indices)
            return if (from < 0 || from == to) this else toMutableList().apply { add(to, removeAt(from)) }
        }
    }
}
