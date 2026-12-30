package app.hussarr.background

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import app.hussarr.data.ServerRepository
import app.hussarr.data.ServerType
import app.hussarr.net.HaEntity
import app.hussarr.net.HomeAssistantClient
import app.hussarr.net.apiCall
import app.hussarr.widget.HomeWidget
import app.hussarr.widget.WidgetTile
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first

/** Does what a button on a widget asks for; a broadcast alone would not live long enough for a slow server. */
class WidgetWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val servers = ServerRepository.from(applicationContext).servers.first()
        val tap = inputData.getString("tap")
        if (tap == null) {
            val store = StoppedStore(applicationContext)
            runCatching { switchDownloads(servers, store.value) }.onSuccess { store.value = it }
            // The clients need a moment before they tell the new state.
            delay(1_000)
            WatchWorker.runNow(applicationContext)
            return Result.success()
        }
        val server = HomeWidget.pageOf(applicationContext, inputData.getInt("widget", 0), servers.filter { it.serverType == ServerType.HOME_ASSISTANT })?.first ?: return Result.success()
        val client = HomeAssistantClient(server)
        coroutineScope {
            inputData.getStringArray("entities").orEmpty().map { id ->
                async {
                    val e = HaEntity(id, id, "")
                    apiCall { if (tap == WidgetTile.Tap.PRESS.name) client.press(e) else client.setOn(e, tap == WidgetTile.Tap.ON.name) }
                }
            }.awaitAll()
        }
        delay(1_000)
        HomeWidget().refresh(applicationContext)
        return Result.success()
    }

    companion object {
        fun switchDownloads(context: Context) =
            WorkManager.getInstance(context).enqueueUniqueWork("widget-downloads", ExistingWorkPolicy.KEEP, OneTimeWorkRequestBuilder<WidgetWorker>().build()).let {}

        fun tap(context: Context, widget: Int, tile: WidgetTile) {
            val data = workDataOf("tap" to tile.tap.name, "widget" to widget, "entities" to tile.entities.toTypedArray())
            WorkManager.getInstance(context).enqueueUniqueWork("widget-tap", ExistingWorkPolicy.APPEND_OR_REPLACE, OneTimeWorkRequestBuilder<WidgetWorker>().setInputData(data).build())
        }
    }
}
