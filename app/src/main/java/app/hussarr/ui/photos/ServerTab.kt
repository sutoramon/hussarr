package app.hussarr.ui.photos

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.hussarr.R
import app.hussarr.net.ImmichQueue
import app.hussarr.net.ImmichStorage
import app.hussarr.net.ImmichUser
import app.hussarr.net.PhotoRights
import app.hussarr.ui.common.AppIcon
import app.hussarr.ui.common.EmptyState
import app.hussarr.ui.common.ErrorBanner
import app.hussarr.ui.common.Loading
import app.hussarr.ui.common.Panel
import app.hussarr.ui.common.SectionHeader
import app.hussarr.ui.common.formatBytes
import app.hussarr.ui.common.formatCount
import app.hussarr.ui.common.text
import app.hussarr.ui.theme.StatusColors

@Composable
internal fun ServerTab(info: ImmichServerInfo, can: PhotoRights, onRetry: () -> Unit) {
    if (info.version == null) {
        return if (info.error == null) {
            Loading(stringResource(R.string.loading))
        } else {
            EmptyState(R.drawable.ic_error, stringResource(R.string.load_failed), body = info.error.text(), action = stringResource(R.string.retry), onAction = onRetry)
        }
    }
    LazyColumn(
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        info.error?.let { item { ErrorBanner(it.text()) } }
        item("version") { VersionPanel(info) }
        info.counts?.let { counts ->
            item("counts") {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    CountTile(R.string.photos, counts.images, Modifier.weight(1f))
                    CountTile(R.string.videos, counts.videos, Modifier.weight(1f))
                }
            }
        }
        info.storage?.let { item("storage") { StoragePanel(it) } }
        if (can.trashIsOff) item("trash") { KeyNote(R.string.trash_off, stringResource(R.string.trash_off_body)) }
        item("rights") { Rights(can) }
        if (info.missingPermissions.isNotEmpty()) {
            item("key") { KeyNote(R.string.key_lacks, stringResource(R.string.key_lacks_body, info.missingPermissions.joinToString(", "))) }
        }
        val users = info.users.orEmpty()
        if (users.isNotEmpty()) {
            item("users") {
                Column {
                    SectionHeader(stringResource(R.string.users))
                    Panel { Users(users) }
                }
            }
        }
        info.queues?.let { queues ->
            item("queues") {
                Column {
                    SectionHeader(stringResource(R.string.background_jobs))
                    Panel { Queues(queues) }
                }
            }
        }
    }
}

@Composable
private fun VersionPanel(info: ImmichServerInfo) {
    Panel {
        Row(Modifier.padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Immich ${info.version}", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
            when (info.latest) {
                "" -> Unit
                info.version -> Text(stringResource(R.string.up_to_date), style = MaterialTheme.typography.labelLarge, color = StatusColors.ok)
                else -> Text(stringResource(R.string.version_available, info.latest), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
            }
        }
    }
}

@Composable
private fun CountTile(label: Int, count: Int, modifier: Modifier) {
    Surface(modifier, MaterialTheme.shapes.medium, MaterialTheme.colorScheme.surfaceContainer) {
        Column(Modifier.padding(16.dp)) {
            Text(formatCount(count), style = MaterialTheme.typography.titleLarge)
            Text(stringResource(label), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun StoragePanel(storage: ImmichStorage) {
    Panel {
        Text(stringResource(R.string.storage), Modifier.padding(top = 4.dp), style = MaterialTheme.typography.titleMedium)
        Spacer(Modifier.height(10.dp))
        LinearProgressIndicator(
            { storage.usedFraction },
            Modifier.fillMaxWidth(),
            color = if (storage.usedFraction > 0.9f) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
            drawStopIndicator = {},
        )
        Row(Modifier.padding(vertical = 8.dp)) {
            Text(
                stringResource(R.string.storage_usage, formatBytes(storage.usedBytes), formatBytes(storage.totalBytes)),
                Modifier.weight(1f),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text("${(storage.usedFraction * 100).toInt()}%", style = MaterialTheme.typography.bodyMedium)
        }
    }
}

/** What the API key lets the app change; everything else has no buttons. */
@Composable
private fun Rights(can: PhotoRights) {
    Column {
        SectionHeader(stringResource(R.string.key_allows))
        Panel {
            listOf(
                R.string.right_edit to can.edit,
                R.string.right_trash to can.trash,
                R.string.right_upload to can.upload,
                R.string.right_albums to (can.createAlbum && can.editAlbum && can.deleteAlbum && can.addToAlbum && can.removeFromAlbum),
                R.string.right_people to (can.renamePerson && can.mergePeople),
                R.string.right_share to (can.share && can.seeLinks && can.deleteLinks),
            ).forEach { (label, allowed) ->
                Row(Modifier.padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    AppIcon(
                        if (allowed) R.drawable.ic_check else R.drawable.ic_close, stringResource(if (allowed) R.string.allowed else R.string.not_allowed),
                        Modifier.size(20.dp), if (allowed) StatusColors.ok else MaterialTheme.colorScheme.outline,
                    )
                    Spacer(Modifier.width(12.dp))
                    Text(stringResource(label), style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
    }
}

/** Something about the key or the server that takes away features. */
@Composable
private fun KeyNote(title: Int, body: String) {
    Surface(Modifier.fillMaxWidth(), MaterialTheme.shapes.medium, MaterialTheme.colorScheme.surfaceContainerHigh) {
        Row(Modifier.padding(16.dp)) {
            AppIcon(R.drawable.ic_shield, null, tint = StatusColors.warning)
            Spacer(Modifier.width(12.dp))
            Column {
                Text(stringResource(title), style = MaterialTheme.typography.titleSmall)
                Text(body, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun Users(users: List<ImmichUser>) {
    users.forEachIndexed { i, u ->
        if (i > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        Row(Modifier.padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(u.name, style = MaterialTheme.typography.titleSmall)
                Text(
                    stringResource(R.string.photos_and_videos, formatCount(u.photos), formatCount(u.videos)),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Text(formatBytes(u.bytes), style = MaterialTheme.typography.bodyMedium)
        }
    }
}

@Composable
private fun Queues(queues: List<ImmichQueue>) {
    val busy = queues.filter { it.active + it.waiting + it.failed > 0 || it.paused }
    if (busy.isEmpty()) {
        Row(Modifier.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            AppIcon(R.drawable.ic_check_circle, null, Modifier.size(20.dp), StatusColors.ok)
            Spacer(Modifier.width(12.dp))
            Text(stringResource(R.string.jobs_idle))
        }
    }
    busy.sortedByDescending { it.failed > 0 }.forEachIndexed { i, q ->
        if (i > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        Row(Modifier.padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(queueName(q.name), style = MaterialTheme.typography.titleSmall)
                Text(
                    listOfNotNull(
                        stringResource(R.string.paused).takeIf { q.paused },
                        stringResource(R.string.jobs_active, formatCount(q.active)).takeIf { q.active > 0 },
                        stringResource(R.string.jobs_waiting, formatCount(q.waiting)).takeIf { q.waiting > 0 },
                    ).joinToString(" · "),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (q.failed > 0) {
                Text(stringResource(R.string.jobs_failed, formatCount(q.failed)), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.error)
            }
        }
    }
}

/** A queue that a later version adds keeps its technical name. */
@Composable
private fun queueName(name: String): String = when (name) {
    "thumbnailGeneration" -> stringResource(R.string.job_thumbnails)
    "metadataExtraction" -> stringResource(R.string.job_metadata)
    "videoConversion" -> stringResource(R.string.job_video)
    "faceDetection" -> stringResource(R.string.job_faces)
    "facialRecognition" -> stringResource(R.string.job_recognition)
    "smartSearch", "search" -> stringResource(R.string.job_search)
    "duplicateDetection" -> stringResource(R.string.job_duplicates)
    "ocr" -> stringResource(R.string.job_ocr)
    "backgroundTask" -> stringResource(R.string.job_background)
    "storageTemplateMigration", "migration" -> stringResource(R.string.job_migration)
    "sidecar" -> stringResource(R.string.job_sidecar)
    "library" -> stringResource(R.string.job_library)
    "notifications" -> stringResource(R.string.notifications)
    "backupDatabase" -> stringResource(R.string.job_backup)
    "integrityCheck" -> stringResource(R.string.job_integrity)
    else -> name
}
