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
import app.hussarr.net.ArrEpisode
import app.hussarr.ui.common.formatSpeed
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.time.temporal.ChronoUnit
import java.util.Locale

/** What the widget shows; stored, because the launcher can ask for it at any time. */
data class WidgetContent(val episodes: List<Row>, val downSpeed: Long, val updated: String) {
    data class Row(val title: String, val date: LocalDate)

    fun toJson(): String = JSONObject()
        .put("speed", downSpeed).put("updated", updated)
        .put("episodes", JSONArray(episodes.map { JSONObject().put("title", it.title).put("date", it.date.toString()) }))
        .toString()

    companion object {
        fun of(episodes: List<ArrEpisode>, downSpeed: Long) = WidgetContent(
            episodes.filter { !it.hasFile }.sortedBy { it.airDate }
                .map { Row("${it.seriesTitle}  S%02dE%02d".format(it.season, it.episode), it.airDate) },
            downSpeed,
            LocalTime.now().format(DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT)),
        )

        fun fromJson(text: String): WidgetContent? = runCatching {
            val o = JSONObject(text)
            val list = o.getJSONArray("episodes")
            WidgetContent(
                (0 until list.length()).map { list.getJSONObject(it) }
                    .map { Row(it.getString("title"), LocalDate.parse(it.getString("date"))) },
                o.getLong("speed"),
                o.getString("updated"),
            )
        }.getOrNull()
    }
}

class UpcomingWidget : AppWidgetProvider() {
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

    companion object {
        private const val REFRESH = "app.hussarr.widget.REFRESH"
        private val ROWS = listOf(R.id.row1, R.id.row2, R.id.row3, R.id.row4)
        private val TITLES = listOf(R.id.title1, R.id.title2, R.id.title3, R.id.title4)
        private val DAYS = listOf(R.id.day1, R.id.day2, R.id.day3, R.id.day4)

        fun exists(context: Context): Boolean = ids(context).isNotEmpty()

        fun show(context: Context, content: WidgetContent) {
            prefs(context).edit().putString("content", content.toJson()).apply()
            redraw(context)
        }

        fun redraw(context: Context) {
            if (!exists(context)) return
            AppWidgetManager.getInstance(context).updateAppWidget(ComponentName(context, UpcomingWidget::class.java), views(context))
        }

        private fun ids(context: Context) =
            AppWidgetManager.getInstance(context).getAppWidgetIds(ComponentName(context, UpcomingWidget::class.java))

        private fun prefs(context: Context) = context.getSharedPreferences("widget", Context.MODE_PRIVATE)

        private fun views(context: Context): RemoteViews {
            val views = RemoteViews(context.packageName, R.layout.widget_upcoming)
            val content = prefs(context).getString("content", null)?.let(WidgetContent::fromJson)
            val today = LocalDate.now()
            // The day may have changed since the content was saved.
            val rows = content?.episodes.orEmpty().filter { it.date >= today }.take(ROWS.size)
            ROWS.forEachIndexed { i, id ->
                val row = rows.getOrNull(i)
                views.setViewVisibility(id, if (row == null) View.GONE else View.VISIBLE)
                if (row != null) {
                    views.setTextViewText(TITLES[i], row.title)
                    views.setTextViewText(DAYS[i], day(context, row.date, today))
                }
            }
            views.setViewVisibility(R.id.empty, if (rows.isEmpty()) View.VISIBLE else View.GONE)
            // Texts in the layout itself would be in the language of the phone.
            views.setTextViewText(R.id.heading, context.getString(R.string.upcoming))
            views.setContentDescription(R.id.refresh, context.getString(R.string.refresh))
            views.setTextViewText(
                R.id.empty,
                context.getString(if (content == null) R.string.widget_loading else R.string.widget_empty),
            )
            views.setTextViewText(
                R.id.status,
                if (content == null) "" else "↓ ${formatSpeed(content.downSpeed)} · ${content.updated}",
            )
            val flags = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            val open = Intent(context, MainActivity::class.java)
            views.setOnClickPendingIntent(R.id.widget, PendingIntent.getActivity(context, 0, open, flags))
            val refresh = Intent(context, UpcomingWidget::class.java).setAction(REFRESH)
            views.setOnClickPendingIntent(R.id.refresh, PendingIntent.getBroadcast(context, 0, refresh, flags))
            return views
        }

        private fun day(context: Context, date: LocalDate, today: LocalDate): String =
            when (ChronoUnit.DAYS.between(today, date)) {
                0L -> context.getString(R.string.today)
                1L -> context.getString(R.string.tomorrow)
                else -> date.format(DateTimeFormatter.ofPattern("EEE", Locale.getDefault()))
            }
    }
}
