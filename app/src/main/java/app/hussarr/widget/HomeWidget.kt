package app.hussarr.widget

import android.appwidget.AppWidgetManager
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.net.Uri
import android.view.View
import android.widget.RemoteViews
import app.hussarr.R
import app.hussarr.background.WidgetWorker
import app.hussarr.data.CardColor
import app.hussarr.data.CardKind
import app.hussarr.data.CardPage
import app.hussarr.data.CardStore
import app.hussarr.data.HomeCard
import app.hussarr.data.ServerConfig
import app.hussarr.data.ServerRepository
import app.hussarr.data.ServerType
import app.hussarr.net.HaControl
import app.hussarr.net.HaEntity
import app.hussarr.net.HaPoint
import app.hussarr.net.HomeAssistantClient
import app.hussarr.net.apiCall
import app.hussarr.ui.Destination
import app.hussarr.ui.smarthome.degrees
import app.hussarr.ui.smarthome.deviceCount
import app.hussarr.ui.smarthome.drawable
import app.hussarr.ui.smarthome.label
import app.hussarr.ui.smarthome.roomTemperature
import app.hussarr.ui.smarthome.stateText
import kotlinx.coroutines.flow.first
import org.json.JSONArray
import org.json.JSONObject

/** One card as the widget shows it. */
data class WidgetTile(
    val card: String,
    val title: String,
    val state: String,
    val icon: Int,
    val color: CardColor,
    val on: Boolean,
    val tap: Tap,
    /** What a tap changes. */
    val entities: List<String> = emptyList(),
    val points: List<Double> = emptyList(),
) {
    enum class Tap { OPEN, ON, OFF, PRESS }

    fun toJson(): JSONObject = JSONObject().put("card", card).put("title", title).put("state", state).put("icon", icon).put("color", color.name).put("on", on)
        .put("tap", tap.name).put("entities", JSONArray(entities)).put("points", JSONArray(points))

    companion object {
        fun fromJson(o: JSONObject): WidgetTile {
            val entities = o.getJSONArray("entities")
            val points = o.getJSONArray("points")
            return WidgetTile(
                o.getString("card"), o.getString("title"), o.getString("state"), o.getInt("icon"), CardColor.valueOf(o.getString("color")), o.getBoolean("on"),
                Tap.valueOf(o.getString("tap")), (0 until entities.length()).map(entities::getString), (0 until points.length()).map(points::getDouble),
            )
        }
    }
}

/** The state of a card in a few words, and what a tap does. Whatever could let someone in only opens the app. */
internal fun HomeCard.tile(all: Map<String, HaEntity>, points: List<HaPoint>, say: (Int, Array<out Any>) -> String): WidgetTile {
    val members = entities.mapNotNull(all::get)
    val e = members.firstOrNull()
    fun tile(state: String, on: Boolean = false, tap: WidgetTile.Tap = WidgetTile.Tap.OPEN, changes: List<HaEntity> = emptyList()) = WidgetTile(
        id, title.ifBlank { if (kind == CardKind.ROOM) room else if (kind == CardKind.GROUP) say(R.string.card_group, emptyArray()) else e?.label.orEmpty() },
        state, drawable(e), color, on, tap, changes.map { it.id }, points.mapNotNull { it.value },
    )
    if (kind == CardKind.ROOM) {
        val here = all.values.filter { it.area == room }
        val lights = here.filter { it.domain == "light" && !it.minor }
        val lit = lights.count { it.isOn }
        val temperature = roomTemperature(here, e?.id)
        // Whether a light is on shows in the colour already.
        val state = temperature?.let(::degrees) ?: when {
            lights.isEmpty() -> say(R.string.devices_here, arrayOf(deviceCount(here)))
            lit == 0 -> say(R.string.lights_dark, emptyArray())
            lights.size == 1 -> say(R.string.light_on, emptyArray())
            else -> say(R.string.on_of, arrayOf(lit, lights.size))
        }
        return tile(state, lit > 0)
    }
    if (e == null) return tile("–")
    if (kind == CardKind.GROUP) {
        val on = members.any { it.isOn }
        val changes = members.filter { it.available && it.isOn == on && !it.isEntrance }
        return tile(say(R.string.on_of, arrayOf(members.count { it.isOn }, members.size)), on, if (on) WidgetTile.Tap.OFF else WidgetTile.Tap.ON, changes)
    }
    if (kind != CardKind.BUTTON) return tile(if (e.control == HaControl.CLIMATE && e.available && e.target != null) listOfNotNull(e.current, e.target).joinToString("→", transform = ::degrees) else stateText(e, say))
    val tap = when {
        e.state == "unavailable" -> WidgetTile.Tap.OPEN
        e.control == HaControl.PRESS -> WidgetTile.Tap.PRESS
        !e.available || (e.isEntrance && !e.isOn) -> WidgetTile.Tap.OPEN
        else -> if (e.isOn) WidgetTile.Tap.OFF else WidgetTile.Tap.ON
    }
    val text = stateText(e, say).ifBlank { say(R.string.tap_to_run, emptyArray()) }
    return tile(if (e.isOn && e.brightness != null) "${e.brightness}%" else text, e.isOn && e.control != HaControl.PRESS, tap, if (tap == WidgetTile.Tap.OPEN) emptyList() else listOf(e))
}

/** Columns and rows of cards that fit; sizes are in dp and 0 when the launcher does not say. */
internal fun fitting(width: Int, height: Int): Pair<Int, Int> =
    if (width <= 0 || height <= 0) 2 to 3 else ((width - 20) / 140).coerceIn(1, 6) to ((height - 54) / 58).coerceIn(1, 8)

/** The user's own cards on the home screen. */
class HomeWidget : BaseWidget(R.string.nav_smart_home) {
    override fun hasContent(context: Context, id: Int) = load(context, id) != null

    private class Content(val name: String, val status: String, val tiles: List<WidgetTile>)

    private fun load(context: Context, id: Int): Content? = WidgetPrefs(context).content("home-$id")?.let { text ->
        runCatching {
            val o = JSONObject(text)
            val list = o.getJSONArray("tiles")
            Content(o.getString("name"), o.getString("status"), (0 until list.length()).map { WidgetTile.fromJson(list.getJSONObject(it)) })
        }.getOrNull()
    }

    private fun save(context: Context, id: Int, c: Content) {
        WidgetPrefs(context).setContent("home-$id", JSONObject().put("name", c.name).put("status", c.status).put("tiles", JSONArray(c.tiles.map { it.toJson() })).toString())
        draw(context, id)
    }

    override fun views(context: Context, id: Int): RemoteViews {
        val content = load(context, id)
        val views = frame(context, id, R.layout.widget_home, content?.status, R.string.widget_no_pages.takeIf { content?.tiles.isNullOrEmpty() }, Destination.SMART_HOME)
        if (content == null) return views
        if (content.name.isNotBlank()) views.setTextViewText(R.id.heading, content.name)
        val options = AppWidgetManager.getInstance(context).getAppWidgetOptions(id)
        val (columns, rows) = fitting(options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH), options.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT))
        views.removeAllViews(R.id.items)
        content.tiles.take(columns * rows).chunked(columns).forEach { line ->
            val row = RemoteViews(context.packageName, R.layout.widget_home_row)
            line.forEach { row.addView(R.id.tiles, tile(context, id, it)) }
            repeat(columns - line.size) { row.addView(R.id.tiles, RemoteViews(context.packageName, R.layout.widget_home_gap)) }
            views.addView(R.id.items, row)
        }
        return views
    }

    private fun tile(context: Context, id: Int, t: WidgetTile) = RemoteViews(context.packageName, R.layout.widget_home_tile).apply {
        val tone = t.color.widget
        setTextViewText(R.id.tile_title, t.title)
        setTextViewText(R.id.tile_state, t.state)
        setImageViewResource(R.id.tile_icon, t.icon)
        tint(context, R.id.tile_background, if (t.on) tone else R.color.widget_tile)
        setInt(R.id.tile_background, "setImageAlpha", if (t.on) 64 else 255)
        tint(context, R.id.tile_bubble, if (t.on) tone else R.color.widget_background)
        tint(context, R.id.tile_icon, if (t.on) R.color.widget_background else tone)
        if (t.points.size > 1) {
            setViewVisibility(R.id.tile_chart, View.VISIBLE)
            setImageViewBitmap(R.id.tile_chart, chart(t.points))
            tint(context, R.id.tile_chart, tone)
            setInt(R.id.tile_chart, "setImageAlpha", 110)
        }
        setOnClickPendingIntent(R.id.tile, if (t.tap == WidgetTile.Tap.OPEN) open(context, Destination.SMART_HOME.name) else send(context, TAP, Uri.parse("hussarr://tap/$id/${Uri.encode(t.card)}")))
    }

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        if (intent.action != TAP) return
        val (id, card) = intent.data?.pathSegments?.takeIf { it.size == 2 }?.let { (it[0].toIntOrNull() ?: return) to it[1] } ?: return
        val content = load(context, id) ?: return
        val tile = content.tiles.firstOrNull { it.card == card } ?: return
        // Shown at once; the next look at the server corrects it if need be.
        save(context, id, Content(content.name, "…", content.tiles.map { if (it.card != card || it.tap == WidgetTile.Tap.PRESS) it else it.copy(on = it.tap == WidgetTile.Tap.ON, state = "…") }))
        WidgetWorker.tap(context, id, tile)
    }

    /** Loads what all widgets of this kind show. */
    suspend fun refresh(context: Context) {
        val ids = ids(context)
        if (ids.isEmpty()) return
        val servers = ServerRepository.from(context).servers.first().filter { it.serverType == ServerType.HOME_ASSISTANT }
        val say = { text: Int, values: Array<out Any> -> context.getString(text, *values) }
        ids.toList().mapNotNull { id -> pageOf(context, id, servers).also { if (it == null) save(context, id, Content("", "", emptyList())) }?.let { id to it } }
            .groupBy { it.second.first }.forEach { (server, list) ->
                val client = HomeAssistantClient(server)
                val all = apiCall { client.entities() }.getOrNull()?.associateBy { it.id }
                list.forEach { (id, page) ->
                    if (all == null) {
                        val old = load(context, id)
                        save(context, id, Content(page.second.name, context.getString(R.string.widget_failed), old?.tiles.orEmpty()))
                    } else {
                        val tiles = page.second.cards.filter { it.complete }.take(MOST).map { card ->
                            val points = if (card.kind != CardKind.CHART) emptyList() else apiCall { client.history(card.entities.first(), card.hours) }.getOrDefault(emptyList())
                            card.tile(all, points, say)
                        }
                        save(context, id, Content(page.second.name, WidgetRows.now(), tiles))
                    }
                }
            }
    }

    companion object {
        private const val TAP = "app.hussarr.widget.TAP"
        private const val MOST = 48

        /** What was chosen for the widget, or the first page with cards. */
        internal fun pageOf(context: Context, id: Int, servers: List<ServerConfig>): Pair<ServerConfig, CardPage>? {
            val store = CardStore.get(context)
            val chosen = WidgetPrefs(context).page(id)
            val pages = servers.flatMap { s -> store.of(s.id).pages.map { s to it } }
            return pages.firstOrNull { (s, p) -> chosen == s.id to p.name } ?: pages.firstOrNull { it.second.cards.isNotEmpty() } ?: pages.firstOrNull()
        }

        /** White, so that the launcher can colour it for light and dark. */
        private fun chart(points: List<Double>): Bitmap {
            val width = 240
            val height = 80
            val low = points.min()
            val span = (points.max() - low).takeIf { it > 0 } ?: 1.0
            val line = Path()
            points.forEachIndexed { i, v ->
                val x = width * i / (points.size - 1f)
                val y = height - 3f - (height - 6f) * ((v - low) / span).toFloat()
                if (i == 0) line.moveTo(x, y) else line.lineTo(x, y)
            }
            return Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).also {
                val canvas = Canvas(it)
                val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = android.graphics.Color.WHITE }
                canvas.drawPath(line, paint.apply { style = Paint.Style.STROKE; strokeWidth = 3f; strokeJoin = Paint.Join.ROUND })
                line.lineTo(width.toFloat(), height.toFloat())
                line.lineTo(0f, height.toFloat())
                canvas.drawPath(line, paint.apply { style = Paint.Style.FILL; alpha = 60 })
            }
        }

        private val CardColor.widget: Int
            get() = when (this) {
                CardColor.ORANGE -> R.color.widget_orange
                CardColor.BLUE -> R.color.widget_blue
                CardColor.GREEN -> R.color.widget_green
                CardColor.YELLOW -> R.color.widget_yellow
                CardColor.PURPLE -> R.color.widget_purple
                CardColor.RED -> R.color.widget_red
            }
    }
}
