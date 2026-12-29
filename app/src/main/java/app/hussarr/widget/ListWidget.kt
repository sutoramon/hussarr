package app.hussarr.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.view.View
import android.widget.RemoteViews
import app.hussarr.MainActivity
import app.hussarr.R
import app.hussarr.background.WatchWorker
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

/** Lines of a widget; stored, because the launcher can ask for them at any time. */
data class WidgetRows(val rows: List<Row>, val status: String) {
    data class Row(val title: String, val value: String, val bad: Boolean = false)

    fun toJson(): String = JSONObject().put("status", status)
        .put("rows", JSONArray(rows.map { JSONObject().put("title", it.title).put("value", it.value).put("bad", it.bad) })).toString()

    companion object {
        fun now(): String = LocalTime.now().format(DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT))

        fun fromJson(text: String): WidgetRows? = runCatching {
            val o = JSONObject(text)
            val list = o.getJSONArray("rows")
            WidgetRows((0 until list.length()).map { list.getJSONObject(it) }.map { Row(it.getString("title"), it.getString("value"), it.getBoolean("bad")) }, o.getString("status"))
        }.getOrNull()
    }
}

/** A heading with lines below it, as many as the widget has room for. */
abstract class ListWidget(private val heading: Int, private val empty: Int) : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        ids.forEach { manager.updateAppWidget(it, views(context)) }
    }

    override fun onEnabled(context: Context) {
        WatchWorker.sync(context)
        WatchWorker.runNow(context)
    }

    override fun onDisabled(context: Context) = WatchWorker.sync(context)

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        if (intent.action == REFRESH) WatchWorker.runNow(context)
    }

    fun exists(context: Context): Boolean = AppWidgetManager.getInstance(context).getAppWidgetIds(ComponentName(context, javaClass)).isNotEmpty()

    fun show(context: Context, content: WidgetRows) {
        prefs(context).edit().putString(javaClass.simpleName, content.toJson()).apply()
        redraw(context)
    }

    fun redraw(context: Context) {
        if (exists(context)) AppWidgetManager.getInstance(context).updateAppWidget(ComponentName(context, javaClass), views(context))
    }

    private fun prefs(context: Context) = context.getSharedPreferences("widget", Context.MODE_PRIVATE)

    private fun views(context: Context): RemoteViews {
        val views = RemoteViews(context.packageName, R.layout.widget_list)
        val content = prefs(context).getString(javaClass.simpleName, null)?.let(WidgetRows::fromJson)
        ROWS.forEachIndexed { i, (row, title, value) ->
            val line = content?.rows?.getOrNull(i)
            views.setViewVisibility(row, if (line == null) View.GONE else View.VISIBLE)
            if (line != null) {
                views.setTextViewText(title, line.title)
                views.setTextViewText(value, line.value)
                views.setTextColor(value, context.getColor(if (line.bad) R.color.widget_bad else R.color.widget_accent))
            }
        }
        // Texts in the layout itself would be in the language of the phone.
        views.setTextViewText(R.id.heading, context.getString(heading))
        views.setContentDescription(R.id.refresh, context.getString(R.string.refresh))
        views.setViewVisibility(R.id.empty, if (content?.rows.isNullOrEmpty()) View.VISIBLE else View.GONE)
        views.setTextViewText(R.id.empty, context.getString(if (content == null) R.string.widget_loading else empty))
        views.setTextViewText(R.id.status, content?.status.orEmpty())
        val flags = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        views.setOnClickPendingIntent(R.id.widget, PendingIntent.getActivity(context, 0, Intent(context, MainActivity::class.java), flags))
        views.setOnClickPendingIntent(R.id.refresh, PendingIntent.getBroadcast(context, 0, Intent(context, javaClass).setAction(REFRESH), flags))
        return views
    }

    private companion object {
        const val REFRESH = "app.hussarr.widget.REFRESH"
        val ROWS = listOf(
            Triple(R.id.row1, R.id.title1, R.id.day1),
            Triple(R.id.row2, R.id.title2, R.id.day2),
            Triple(R.id.row3, R.id.title3, R.id.day3),
            Triple(R.id.row4, R.id.title4, R.id.day4),
            Triple(R.id.row5, R.id.title5, R.id.day5),
            Triple(R.id.row6, R.id.title6, R.id.day6),
            Triple(R.id.row7, R.id.title7, R.id.day7),
            Triple(R.id.row8, R.id.title8, R.id.day8),
            Triple(R.id.row9, R.id.title9, R.id.day9),
            Triple(R.id.row10, R.id.title10, R.id.day10),
        )
    }
}

class ServersWidget : ListWidget(R.string.servers, R.string.widget_no_servers)

class DownloadsWidget : ListWidget(R.string.nav_downloads, R.string.no_downloads)
