package app.hussarr.background

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import app.hussarr.MainActivity
import app.hussarr.R
import app.hussarr.data.AppSettings
import app.hussarr.ui.Destination

class Notifier(private val context: Context) {
    private val manager = NotificationManagerCompat.from(context)

    fun show(alerts: List<Alert>, settings: AppSettings) {
        if (!allowed(context)) return
        createChannels()
        alerts.filterIsInstance<Alert.Cleared>().forEach { manager.cancel("$PROBLEMS/${it.title}", 0) }
        if (settings.notifyFinished) {
            group(alerts.filterIsInstance<Alert.Finished>().map { it.title }, FINISHED, R.string.notify_finished_one, R.plurals.notify_finished)
        }
        if (settings.notifyProblems) {
            group(alerts.filterIsInstance<Alert.Failed>().map { it.title }, PROBLEMS, R.string.notify_failed_one, R.plurals.notify_failed)
            alerts.filterIsInstance<Alert.Stuck>().forEach {
                post(PROBLEMS, context.getString(R.string.notify_stuck), listOf(it.title, it.reason).filter(String::isNotBlank).joinToString("\n"), it.title, Destination.PROBLEMS)
            }
        }
        if (settings.notifyUnraid) {
            val troubles = alerts.filterIsInstance<Alert.Trouble>()
            if (troubles.size <= 3) {
                troubles.forEach { post(UNRAID, "${it.server}: ${it.title}", it.text, it.title, Destination.PROBLEMS) }
            } else {
                val title = context.resources.getQuantityString(R.plurals.notify_troubles, troubles.size, troubles.size)
                post(UNRAID, title, troubles.joinToString("\n") { it.title }, "group", Destination.PROBLEMS)
            }
            // Same tag, so it replaces the warning.
            val over = alerts.filterIsInstance<Alert.Recovered>()
            if (over.size <= 3) {
                over.forEach { post(UNRAID, context.getString(R.string.notify_recovered, it.title), it.server, it.title) }
            } else {
                over.forEach { manager.cancel("$UNRAID/${it.title}", 0) }
                post(UNRAID, context.getString(R.string.notify_recovered_many, over.size), over.joinToString("\n") { it.title }, "group")
            }
        }
        if (settings.notifyServers) {
            alerts.forEach {
                // Same tag, so "back" replaces "unreachable".
                if (it is Alert.ServerDown) post(SERVERS, context.getString(R.string.notify_down, it.name), context.getString(R.string.notify_down_body), it.name, Destination.PROBLEMS)
                if (it is Alert.ServerUp) post(SERVERS, context.getString(R.string.notify_up, it.name), "", it.name)
            }
        }
    }

    /** Up to three titles get a notification each; more are summed up in one. */
    private fun group(titles: List<String>, channel: String, one: Int, many: Int) {
        if (titles.size <= 3) {
            titles.forEach { post(channel, context.getString(one), it, it) }
        } else {
            post(channel, context.resources.getQuantityString(many, titles.size, titles.size), titles.joinToString("\n"), "group")
        }
    }

    private fun post(channel: String, title: String, text: String, tag: String, page: Destination? = null) {
        val open = PendingIntent.getActivity(
            context, page?.name.hashCode(), MainActivity.open(context, page?.name),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val notification = NotificationCompat.Builder(context, channel)
            .setSmallIcon(R.drawable.ic_stat_hussarr)
            .setColor(context.getColor(R.color.primary))
            .setContentTitle(title)
            .setContentText(text.lineSequence().first())
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setContentIntent(open)
            .setAutoCancel(true)
            .build()
        // allowed() was checked by the caller; the permission can still go away in between.
        try {
            manager.notify("$channel/$tag", 0, notification)
        } catch (_: SecurityException) {
        }
    }

    private fun createChannels() {
        listOf(
            FINISHED to R.string.notify_finished_setting,
            PROBLEMS to R.string.notify_problems_setting,
            SERVERS to R.string.notify_servers_setting,
            UNRAID to R.string.notify_unraid_setting,
        ).forEach { (id, name) ->
            manager.createNotificationChannel(
                NotificationChannel(id, context.getString(name), NotificationManager.IMPORTANCE_DEFAULT),
            )
        }
    }

    companion object {
        private const val FINISHED = "finished"
        private const val PROBLEMS = "problems"
        private const val SERVERS = "servers"
        private const val UNRAID = "unraid"

        fun allowed(context: Context): Boolean =
            Build.VERSION.SDK_INT < 33 ||
                context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
    }
}
