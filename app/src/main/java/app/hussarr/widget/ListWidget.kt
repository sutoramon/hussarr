package app.hussarr.widget

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.view.View
import android.widget.RemoteViews
import android.widget.RemoteViewsService
import androidx.core.graphics.drawable.toBitmap
import app.hussarr.MainActivity
import app.hussarr.R
import app.hussarr.background.StoppedStore
import app.hussarr.background.WidgetWorker
import app.hussarr.ui.Destination
import coil.imageLoader
import coil.request.ImageRequest
import coil.size.Scale
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale

/** A list that scrolls. Its lines come from [WidgetRowsService], one by one as the launcher needs them. */
abstract class ListWidget(heading: Int, private val empty: Int, private val layout: Int, private val page: Destination) : BaseWidget(heading) {
    fun show(context: Context, content: WidgetRows) {
        WidgetPrefs(context).setContent(javaClass.simpleName, content.toJson())
        redraw(context)
        @Suppress("DEPRECATION")
        android.appwidget.AppWidgetManager.getInstance(context).notifyAppWidgetViewDataChanged(ids(context), R.id.items)
    }

    /** What is still worth showing. */
    open fun content(context: Context): WidgetRows? = WidgetPrefs(context).content(javaClass.simpleName)?.let(WidgetRows::fromJson)

    override fun hasContent(context: Context, id: Int) = content(context) != null

    abstract fun row(context: Context, row: WidgetRows.Row): RemoteViews

    override fun views(context: Context, id: Int): RemoteViews {
        val content = content(context)
        return frame(context, id, layout, content?.status, empty.takeIf { content?.rows.isNullOrEmpty() }, page).apply {
            // The address makes the services of two widgets different ones.
            @Suppress("DEPRECATION")
            setRemoteAdapter(R.id.items, Intent(context, WidgetRowsService::class.java).setData(Uri.parse("hussarr://rows/${this@ListWidget.javaClass.name}/$id")))
            // Each line adds the page it leads to, which is why this one can be changed.
            setPendingIntentTemplate(
                R.id.items, PendingIntent.getActivity(context, "rows".hashCode(), MainActivity.open(context, null), PendingIntent.FLAG_UPDATE_CURRENT or if (android.os.Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0),
            )
        }
    }
}

class WidgetRowsService : RemoteViewsService() {
    override fun onGetViewFactory(intent: Intent): RemoteViewsFactory {
        val name = intent.data?.pathSegments?.firstOrNull()
        return Rows(applicationContext, BaseWidget.ALL.filterIsInstance<ListWidget>().first { it.javaClass.name == name })
    }

    private class Rows(private val context: Context, private val widget: ListWidget) : RemoteViewsFactory {
        @Volatile private var rows = emptyList<WidgetRows.Row>()

        override fun onCreate() = Unit
        override fun onDataSetChanged() {
            rows = widget.content(context)?.rows.orEmpty()
        }

        override fun onDestroy() = Unit
        override fun getCount() = rows.size
        override fun getViewAt(position: Int): RemoteViews? = rows.getOrNull(position)?.let { r ->
            widget.row(context, r).apply { setOnClickFillInIntent(R.id.row, MainActivity.page(Intent(), r.page)) }
        }

        override fun getLoadingView(): RemoteViews? = null
        override fun getViewTypeCount() = 1
        override fun getItemId(position: Int) = position.toLong()
        override fun hasStableIds() = false
    }
}

class ServersWidget : ListWidget(R.string.servers, R.string.widget_no_servers, R.layout.widget_grid, Destination.HOME) {
    override fun row(context: Context, row: WidgetRows.Row) = RemoteViews(context.packageName, R.layout.widget_server).apply {
        setTextViewText(R.id.title, row.title)
        setTextViewText(R.id.detail, row.detail)
        setImageViewResource(R.id.icon, row.icon)
        setImageViewResource(R.id.mark, if (row.bad) R.drawable.ic_error else R.drawable.ic_check)
        tint(context, R.id.mark, if (row.bad) R.color.widget_bad else R.color.widget_ok)
        tint(context, R.id.detail, if (row.bad) R.color.widget_bad else R.color.widget_text_secondary, "setTextColor")
    }
}

class DownloadsWidget : ListWidget(R.string.nav_downloads, R.string.no_downloads, R.layout.widget_list, Destination.DOWNLOADS) {
    override fun views(context: Context, id: Int) = super.views(context, id).apply {
        val stopped = StoppedStore(context).value.jobs.isNotEmpty()
        val running = content(context)?.rows.orEmpty().isNotEmpty()
        setViewVisibility(R.id.action, if (stopped || running) View.VISIBLE else View.GONE)
        setImageViewResource(R.id.action, if (stopped) R.drawable.ic_play_arrow else R.drawable.ic_pause)
        setContentDescription(R.id.action, context.getString(if (stopped) R.string.start_downloads else R.string.stop_all_downloads))
        setOnClickPendingIntent(R.id.action, send(context, SWITCH))
    }

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        if (intent.action != SWITCH) return
        content(context)?.let { show(context, it.copy(status = "…")) }
        WidgetWorker.switchDownloads(context)
    }

    override fun row(context: Context, row: WidgetRows.Row) = RemoteViews(context.packageName, R.layout.widget_download).apply {
        setTextViewText(R.id.title, row.title)
        setTextViewText(R.id.detail, row.detail)
        setProgressBar(R.id.progress, 1000, row.progress, false)
        tint(context, R.id.detail, if (row.bad) R.color.widget_bad else R.color.widget_text_secondary, "setTextColor")
    }

    private companion object {
        const val SWITCH = "app.hussarr.widget.SWITCH"
    }
}

class UpcomingWidget : ListWidget(R.string.upcoming, R.string.widget_empty, R.layout.widget_list, Destination.SERIES) {
    /** The day may have changed since the content was saved. */
    override fun content(context: Context) = super.content(context)?.let { c -> c.copy(rows = c.rows.filter { it.date == null || it.date >= LocalDate.now() }) }

    override fun row(context: Context, row: WidgetRows.Row) = RemoteViews(context.packageName, R.layout.widget_episode).apply {
        setTextViewText(R.id.title, row.title)
        setTextViewText(R.id.detail, row.detail)
        setTextViewText(R.id.value, row.date?.let { day(context, it, LocalDate.now()) }.orEmpty())
        val poster = row.image.takeIf { it.isNotBlank() }?.let { poster(context, it) }
        if (poster != null) setImageViewBitmap(R.id.icon, poster)
    }

    /** The launcher asks for lines away from the main thread, where waiting is allowed. */
    private fun poster(context: Context, url: String): Bitmap? = runCatching {
        runBlocking {
            withTimeoutOrNull(5_000) {
                context.imageLoader.execute(ImageRequest.Builder(context).data(url).size(102, 150).scale(Scale.FILL).allowHardware(false).build()).drawable?.toBitmap(102, 150)
            }
        }
    }.getOrNull()
}

internal fun day(context: Context, date: LocalDate, today: LocalDate): String = when (ChronoUnit.DAYS.between(today, date)) {
    0L -> context.getString(R.string.today)
    1L -> context.getString(R.string.tomorrow)
    else -> date.format(DateTimeFormatter.ofPattern("EEEE", Locale.getDefault()))
}
