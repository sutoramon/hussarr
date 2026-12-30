package app.hussarr.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.view.View
import android.widget.RemoteViews
import androidx.annotation.ColorRes
import app.hussarr.BuildConfig
import app.hussarr.MainActivity
import app.hussarr.R
import app.hussarr.background.WatchWorker
import app.hussarr.ui.Destination
import kotlin.math.roundToInt

/** What all widgets have in common: a heading with the time, a button to refresh, and settings of their own. */
abstract class BaseWidget(protected val heading: Int) : AppWidgetProvider() {
    protected abstract fun views(context: Context, id: Int): RemoteViews

    protected abstract fun hasContent(context: Context, id: Int): Boolean

    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        ids.forEach { draw(context, it) }
        // Nothing is kept from an older version of the app.
        if (ids.any { !hasContent(context, it) }) WatchWorker.runNow(context)
    }

    override fun onAppWidgetOptionsChanged(context: Context, manager: AppWidgetManager, id: Int, options: Bundle?) = draw(context, id)

    override fun onEnabled(context: Context) {
        WatchWorker.sync(context)
        WatchWorker.runNow(context)
    }

    override fun onDisabled(context: Context) = WatchWorker.sync(context)

    override fun onDeleted(context: Context, ids: IntArray) = WidgetPrefs(context).forget(ids)

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        if (intent.action == REFRESH) WatchWorker.runNow(context)
    }

    fun ids(context: Context): IntArray = AppWidgetManager.getInstance(context).getAppWidgetIds(ComponentName(context, javaClass))

    fun exists(context: Context): Boolean = ids(context).isNotEmpty()

    fun redraw(context: Context) = ids(context).forEach { draw(context, it) }

    fun draw(context: Context, id: Int) = AppWidgetManager.getInstance(context).updateAppWidget(id, views(context, id))

    /** The parts every widget has. */
    protected fun frame(context: Context, id: Int, layout: Int, status: String?, empty: Int?, page: Destination) = RemoteViews(context.packageName, layout).apply {
        // Texts in the layout itself would be in the language of the phone.
        setTextViewText(R.id.heading, context.getString(heading))
        setTextViewText(R.id.status, status.orEmpty())
        setContentDescription(R.id.refresh, context.getString(R.string.refresh))
        setInt(R.id.background, "setImageAlpha", 255 - (WidgetPrefs(context).transparency(id) * 2.55f).roundToInt())
        setViewVisibility(R.id.empty, if (status == null || empty != null) View.VISIBLE else View.GONE)
        setTextViewText(R.id.empty, context.getString(empty.takeIf { status != null } ?: R.string.widget_loading))
        setOnClickPendingIntent(R.id.widget, open(context, page.name))
        setOnClickPendingIntent(R.id.heading, open(context, page.name))
        setOnClickPendingIntent(R.id.refresh, send(context, REFRESH))
    }

    protected fun open(context: Context, page: String): PendingIntent =
        PendingIntent.getActivity(context, page.hashCode(), MainActivity.open(context, page), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)

    /** Two of them are different only if their addresses are. */
    protected fun send(context: Context, action: String, address: Uri? = null): PendingIntent =
        PendingIntent.getBroadcast(context, 0, Intent(context, javaClass).setAction(action).setData(address), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)

    companion object {
        private const val REFRESH = "app.hussarr.widget.REFRESH"
        val ALL: List<BaseWidget> get() = listOf(UpcomingWidget(), ServersWidget(), DownloadsWidget(), HomeWidget())
    }
}

/** From Android 12 on, the launcher picks light or dark itself, also when that changes later. */
internal fun RemoteViews.tint(context: Context, view: Int, @ColorRes color: Int, method: String = "setColorFilter") {
    if (Build.VERSION.SDK_INT >= 31) setColor(view, method, color) else setInt(view, method, context.getColor(color))
}

/** Settings and content of the widgets. */
internal class WidgetPrefs(private val context: Context) {
    private val prefs = context.getSharedPreferences("widget", Context.MODE_PRIVATE)

    /** In percent. */
    fun transparency(id: Int): Int = prefs.getInt("transparency-$id", 0)

    /** The page of cards on a smart home widget: the server and the name of the page. */
    fun page(id: Int): Pair<Long, String>? = prefs.getString("page-$id", null)?.split('/', limit = 2)?.let { (it[0].toLongOrNull() ?: return null) to it[1] }

    fun set(id: Int, transparency: Int, page: Pair<Long, String>?) = prefs.edit().putInt("transparency-$id", transparency).apply {
        if (page != null) putString("page-$id", "${page.first}/${page.second}")
    }.apply()

    /** Icons have other numbers in another version of the app, so that content is not taken over. */
    fun content(key: String): String? = prefs.getString("content-$key", null)?.takeIf { it.startsWith(VERSION) }?.removePrefix(VERSION)

    fun setContent(key: String, text: String) = prefs.edit().putString("content-$key", VERSION + text).apply()

    fun forget(ids: IntArray) = prefs.edit().apply {
        ids.forEach { remove("transparency-$it").remove("page-$it").remove("content-home-$it") }
    }.apply()

    private companion object {
        const val VERSION = "${BuildConfig.VERSION_CODE}:"
    }
}
