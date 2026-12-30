package app.hussarr.data

import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

enum class CardKind { BUTTON, VALUE, CHART, GAUGE, CLIMATE, GROUP, ROOM }

/** Half of the width, all of it, or all of it and twice as high. */
enum class CardSize { SMALL, WIDE, LARGE }

enum class CardColor { ORANGE, BLUE, GREEN, YELLOW, PURPLE, RED }

enum class CardIcon { AUTO, HOME, LIGHT, POWER, TEMPERATURE, WATER, ENERGY, DOOR, LOCK, BED, SOFA, TV, MUSIC, CAMERA, STAR }

/** Something the user put together from entities of the smart home. */
data class HomeCard(
    val id: String = UUID.randomUUID().toString(),
    val kind: CardKind = CardKind.BUTTON,
    /** One, or several for a group. */
    val entities: List<String> = emptyList(),
    /** Only for a room: its name. */
    val room: String = "",
    /** Empty for the name of the entity. */
    val title: String = "",
    val icon: CardIcon = CardIcon.AUTO,
    val color: CardColor = CardColor.ORANGE,
    val size: CardSize = CardSize.SMALL,
    /** What a chart covers. */
    val hours: Int = 24,
    /** The ends of a gauge. */
    val min: Double = 0.0,
    val max: Double = 100.0,
    /** Outside of these, a value is shown in red. */
    val low: Double? = null,
    val high: Double? = null,
    /** Also on the first page of the app. */
    val onHome: Boolean = false,
) {
    val complete: Boolean get() = if (kind == CardKind.ROOM) room.isNotBlank() else entities.isNotEmpty() && (kind != CardKind.GAUGE || max > min)

    fun isOff(value: Double): Boolean = (low != null && value < low) || (high != null && value > high)
}

data class CardPage(val name: String, val cards: List<HomeCard> = emptyList())

/** All pages of one server. */
data class CardPages(val pages: List<CardPage> = emptyList()) {
    val cards: List<HomeCard> get() = pages.flatMap { it.cards }

    fun page(index: Int, change: (CardPage) -> CardPage) = CardPages(pages.mapIndexed { i, p -> if (i == index) change(p) else p })

    /** Replaces the card where it is, or adds it to the page. */
    fun put(index: Int, card: HomeCard) = page(index) { p ->
        if (p.cards.any { it.id == card.id }) p.copy(cards = p.cards.map { if (it.id == card.id) card else it }) else p.copy(cards = p.cards + card)
    }

    fun remove(id: String) = CardPages(pages.map { p -> p.copy(cards = p.cards.filter { it.id != id }) })

    fun move(id: String, by: Int) = CardPages(pages.map { p -> p.copy(cards = p.cards.moved(p.cards.indexOfFirst { it.id == id }, by)) })

    fun movePage(index: Int, by: Int) = CardPages(pages.moved(index, by))

    fun send(id: String, to: Int): CardPages {
        val card = cards.firstOrNull { it.id == id } ?: return this
        return remove(id).page(to) { it.copy(cards = it.cards + card) }
    }

    fun encode(): String = JSONArray(pages.map { p -> JSONObject().put("name", p.name).put("cards", JSONArray(p.cards.map(::write))) }).toString()

    companion object {
        fun decode(text: String?): CardPages = runCatching {
            CardPages(JSONArray(text).objects().map { o -> CardPage(o.getString("name"), o.getJSONArray("cards").objects().mapNotNull { runCatching { read(it) }.getOrNull() }) })
        }.getOrDefault(CardPages())

        private fun JSONArray.objects() = (0 until length()).map(::getJSONObject)

        private fun write(c: HomeCard) = JSONObject().put("id", c.id).put("kind", c.kind.name).put("entities", JSONArray(c.entities)).put("room", c.room)
            .put("title", c.title).put("icon", c.icon.name).put("color", c.color.name).put("size", c.size.name).put("hours", c.hours)
            .put("min", c.min).put("max", c.max).put("low", c.low ?: JSONObject.NULL).put("high", c.high ?: JSONObject.NULL).put("onHome", c.onHome)

        private fun read(o: JSONObject): HomeCard {
            fun limit(name: String) = if (o.isNull(name)) null else o.getDouble(name)
            val ids = o.getJSONArray("entities")
            return HomeCard(
                o.getString("id"), CardKind.valueOf(o.getString("kind")), (0 until ids.length()).map(ids::getString), o.optString("room"), o.optString("title"),
                // A look that a later version of the app knows is no reason to lose the card.
                runCatching { CardIcon.valueOf(o.getString("icon")) }.getOrDefault(CardIcon.AUTO), runCatching { CardColor.valueOf(o.getString("color")) }.getOrDefault(CardColor.ORANGE),
                runCatching { CardSize.valueOf(o.getString("size")) }.getOrDefault(CardSize.SMALL), o.optInt("hours", 24), o.optDouble("min", 0.0), o.optDouble("max", 100.0),
                limit("low"), limit("high"), o.optBoolean("onHome"),
            )
        }
    }
}

internal fun <T> List<T>.moved(index: Int, by: Int): List<T> {
    val to = index + by
    if (index !in indices || to !in indices) return this
    return toMutableList().apply { add(to, removeAt(index)) }
}
