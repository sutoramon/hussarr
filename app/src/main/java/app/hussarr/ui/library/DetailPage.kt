package app.hussarr.ui.library

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.hussarr.R
import app.hussarr.net.ArrItem
import app.hussarr.net.ArrRelease
import app.hussarr.net.ArrSeason
import app.hussarr.net.MediaFile
import app.hussarr.net.SeasonEpisode
import app.hussarr.ui.common.ActionIcon
import app.hussarr.ui.common.AppIcon
import app.hussarr.ui.common.AppScaffold
import app.hussarr.ui.common.ConfirmDialog
import app.hussarr.ui.common.ErrorBanner
import app.hussarr.ui.common.Poster
import app.hussarr.ui.common.SectionHeader
import app.hussarr.ui.common.Tag
import app.hussarr.ui.common.formatBytes
import app.hussarr.ui.common.formatDate
import app.hussarr.ui.common.formatRating
import app.hussarr.ui.common.text
import app.hussarr.ui.theme.StatusColors
import coil.compose.AsyncImage
import java.time.LocalDate

@Composable
internal fun DetailPage(item: ArrItem, state: LibraryUiState, actions: LibraryActions) {
    BackHandler(onBack = actions.onClose)
    var confirm by remember { mutableStateOf<ArrRelease?>(null) }
    val isSeries = item.seasons.isNotEmpty()

    AppScaffold(
        title = item.title,
        immersive = true,
        onMenu = actions.onMenu,
        onBack = actions.onClose,
        message = state.message,
        onMessageShown = actions.onMessageShown,
        actions = {
            MonitorIcon(item.monitored, actions.onMonitor)
            ItemMenu(item, state.extras.profiles, actions)
        },
    ) { padding ->
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(bottom = padding.calculateBottomPadding() + 24.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            item("header") { Header(item) }
            if (item.about.genres.isNotEmpty()) item("genres") { Genres(item.about.genres) }
            item("overview") { Overview(item.overview) }
            item("actions") {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Button(actions.onAutomaticSearch, Modifier.weight(1f), contentPadding = PaddingValues(horizontal = 12.dp)) {
                        Text(stringResource(R.string.automatic_search), maxLines = 1)
                    }
                    if (!isSeries) {
                        OutlinedButton({ actions.onFindReleases(ReleaseTarget()) }, Modifier.weight(0.7f)) {
                            Text(stringResource(R.string.browse_releases), maxLines = 1)
                        }
                    }
                }
            }
            if (item.missing) {
                item("journey") {
                    OutlinedButton(actions.onFollow, Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
                        AppIcon(R.drawable.ic_walk, null, Modifier.size(20.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(stringResource(R.string.journey), maxLines = 1)
                    }
                }
            }
            val search = state.releases
            if (isSeries) {
                item("seasons") {
                    SectionHeader(stringResource(R.string.seasons), Modifier.padding(horizontal = 16.dp))
                }
                item.seasons.forEach { season ->
                    val open = state.episodes?.takeIf { it.season == season.number }
                    item("season-${season.number}") { SeasonRow(season, open != null, actions) }
                    if (search != null && search.target == ReleaseTarget(season.number)) {
                        releases(search, actions.onGrab) { confirm = it }
                    }
                    if (open != null) episodes(open, search, actions) { confirm = it }
                }
            } else if (search != null) {
                item("releases-title") {
                    SectionHeader(stringResource(R.string.releases), Modifier.padding(horizontal = 16.dp))
                }
                releases(search, actions.onGrab) { confirm = it }
            }
            about(item, state, actions)
        }
    }

    confirm?.let { release ->
        AlertDialog(
            onDismissRequest = { confirm = null },
            title = { Text(stringResource(R.string.grab_rejected_title)) },
            text = { Text(release.rejections.joinToString("\n")) },
            confirmButton = {
                TextButton({ confirm = null; actions.onGrab(release) }) { Text(stringResource(R.string.grab_anyway)) }
            },
            dismissButton = { TextButton({ confirm = null }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}

private fun androidx.compose.foundation.lazy.LazyListScope.releases(
    search: ReleaseSearch,
    onGrab: (ArrRelease) -> Unit,
    onConfirm: (ArrRelease) -> Unit,
) {
    val side = Modifier.padding(horizontal = 16.dp)
    when {
        search.loading -> item("releases-loading") {
            Row(side.padding(vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 3.dp)
                Spacer(Modifier.width(16.dp))
                Text(stringResource(R.string.searching_indexers), color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        search.error != null -> item("releases-error") { ErrorBanner(search.error.text(), side) }
        search.results.isEmpty() -> item("releases-empty") {
            Text(
                stringResource(R.string.no_releases),
                side.padding(vertical = 12.dp),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        else -> items(search.results) { r ->
            ReleaseCard(r, r.guid in search.grabbing, r.guid in search.grabbed, side) {
                if (r.rejections.isEmpty()) onGrab(r) else onConfirm(r)
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Header(item: ArrItem) {
    Box {
        Box(Modifier.fillMaxWidth().height(300.dp).background(MaterialTheme.colorScheme.surfaceContainer)) {
            AsyncImage(item.fanart.ifBlank { null }, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            Box(
                Modifier.fillMaxSize().background(
                    // The bar's icons need contrast at the top, the text at the bottom.
                    Brush.verticalGradient(
                        0f to MaterialTheme.colorScheme.background.copy(alpha = 0.65f),
                        0.35f to Color.Transparent,
                        1f to MaterialTheme.colorScheme.background,
                    ),
                ),
            )
        }
        Row(Modifier.padding(start = 16.dp, end = 16.dp, top = 200.dp), verticalAlignment = Alignment.Bottom) {
            Poster(item.poster, item.title, Modifier.width(104.dp).aspectRatio(2f / 3f))
            Spacer(Modifier.width(16.dp))
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    item.title,
                    style = MaterialTheme.typography.titleLarge,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    listOfNotNull(
                        item.year.takeIf { it > 0 }?.toString(),
                        item.studio.takeIf { it.isNotBlank() },
                        item.runtimeMinutes.takeIf { it > 0 }?.let { stringResource(R.string.minutes, it) },
                    ).joinToString(" · "),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    if (item.rating > 0) Tag("★ ${formatRating(item.rating)}", color = StatusColors.warning)
                    if (item.missing) {
                        Tag(stringResource(R.string.tag_missing), color = MaterialTheme.colorScheme.primary)
                    } else if (item.files > 0) {
                        Tag(stringResource(R.string.downloaded), color = StatusColors.ok)
                    }
                    if (!item.monitored) Tag(stringResource(R.string.filter_unmonitored))
                    if (item.about.certification.isNotBlank()) Tag(item.about.certification)
                    if (item.sizeOnDisk > 0) Tag(formatBytes(item.sizeOnDisk))
                }
            }
        }
    }
}

@Composable
private fun Overview(text: String) {
    if (text.isBlank()) return
    var expanded by rememberSaveable { mutableStateOf(false) }
    Text(
        text,
        Modifier.clickable { expanded = !expanded }.padding(horizontal = 16.dp, vertical = 8.dp),
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        maxLines = if (expanded) Int.MAX_VALUE else 4,
        overflow = TextOverflow.Ellipsis,
    )
}

/** Filled when the server looks for new releases by itself. */
@Composable
internal fun MonitorIcon(monitored: Boolean, onChange: (Boolean) -> Unit) {
    IconButton({ onChange(!monitored) }) {
        AppIcon(
            if (monitored) R.drawable.ic_bookmark_filled else R.drawable.ic_bookmark,
            stringResource(if (monitored) R.string.stop_monitoring else R.string.start_monitoring),
            tint = if (monitored) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun SeasonRow(season: ArrSeason, open: Boolean, actions: LibraryActions) {
    val complete = season.episodes > 0 && season.episodeFiles >= season.episodes
    Surface(
        { actions.onToggleSeason(season.number) },
        Modifier.fillMaxWidth().padding(horizontal = 16.dp),
        shape = MaterialTheme.shapes.medium,
        color = if (open) MaterialTheme.colorScheme.surfaceContainerHigh else MaterialTheme.colorScheme.surfaceContainer,
    ) {
        Row(Modifier.padding(start = 16.dp, end = 4.dp, top = 4.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        if (season.number == 0) stringResource(R.string.specials) else stringResource(R.string.season, season.number),
                        Modifier.weight(1f),
                        style = MaterialTheme.typography.titleSmall,
                    )
                    Text(
                        "${season.episodeFiles}/${season.episodes}",
                        style = MaterialTheme.typography.bodySmall,
                        color = if (complete) StatusColors.ok else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (season.episodes > 0) {
                    LinearProgressIndicator(
                        { season.episodeFiles.toFloat() / season.episodes },
                        Modifier.fillMaxWidth().padding(top = 8.dp),
                        color = if (complete) StatusColors.ok else MaterialTheme.colorScheme.primary,
                        gapSize = 0.dp,
                        drawStopIndicator = {},
                    )
                }
            }
            Spacer(Modifier.width(4.dp))
            MonitorIcon(season.monitored) { actions.onMonitorSeason(season.number, it) }
            IconButton({ actions.onFindReleases(ReleaseTarget(season.number)) }) {
                AppIcon(R.drawable.ic_search, stringResource(R.string.browse_season_releases, season.number))
            }
        }
    }
}

private fun androidx.compose.foundation.lazy.LazyListScope.episodes(
    open: SeasonEpisodes,
    search: ReleaseSearch?,
    actions: LibraryActions,
    onConfirm: (ArrRelease) -> Unit,
) {
    val side = Modifier.padding(horizontal = 16.dp)
    when {
        open.error != null -> item("episodes-error") { ErrorBanner(open.error.text(), side) }
        open.list == null -> item("episodes-loading") {
            CircularProgressIndicator(side.padding(vertical = 12.dp).size(24.dp), strokeWidth = 3.dp)
        }
        else -> open.list.forEach { episode ->
            item("episode-${episode.id}") { EpisodeRow(episode, actions, Modifier.padding(start = 32.dp, end = 20.dp)) }
            if (search?.target?.episodeId == episode.id) releases(search, actions.onGrab, onConfirm)
        }
    }
}

@Composable
private fun EpisodeRow(episode: SeasonEpisode, actions: LibraryActions, modifier: Modifier) {
    var menu by remember { mutableStateOf(false) }
    var open by rememberSaveable(episode.id) { mutableStateOf(false) }
    var deleting by remember { mutableStateOf<MediaFile?>(null) }
    val aired = episode.airDate != null && !episode.airDate.isAfter(LocalDate.now())
    Column(modifier.fillMaxWidth()) {
        Row(Modifier.clickable { open = !open }, verticalAlignment = Alignment.CenterVertically) {
            Text(
                "${episode.number}",
                Modifier.width(28.dp),
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Column(Modifier.weight(1f)) {
                Text(
                    episode.title.ifBlank { stringResource(R.string.no_title) },
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                val (label, color) = when {
                    episode.hasFile -> stringResource(R.string.downloaded) to StatusColors.ok
                    aired -> stringResource(R.string.tag_missing) to MaterialTheme.colorScheme.primary
                    else -> stringResource(R.string.not_aired) to MaterialTheme.colorScheme.onSurfaceVariant
                }
                Row {
                    Text(label, style = MaterialTheme.typography.bodySmall, color = color)
                    episode.airDate?.let {
                        Text(
                            " · ${formatDate(it)}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
            MonitorIcon(episode.monitored) { actions.onMonitorEpisode(episode, it) }
            Box {
                ActionIcon(R.drawable.ic_more_vert, stringResource(R.string.more_for_episode, episode.number), { menu = true })
                DropdownMenu(menu, { menu = false }) {
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.automatic_search)) },
                        leadingIcon = { AppIcon(R.drawable.ic_download, null) },
                        onClick = { menu = false; actions.onSearchEpisode(episode) },
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.browse_releases)) },
                        leadingIcon = { AppIcon(R.drawable.ic_list, null) },
                        onClick = { menu = false; actions.onFindReleases(ReleaseTarget(episodeId = episode.id)) },
                    )
                    episode.file?.let { file ->
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.delete_file)) },
                            leadingIcon = { AppIcon(R.drawable.ic_delete, null) },
                            onClick = { menu = false; deleting = file },
                        )
                    }
                }
            }
        }
        if (open) EpisodeDetails(episode, Modifier.padding(start = 28.dp, bottom = 12.dp))
    }
    deleting?.let { file ->
        ConfirmDialog(
            stringResource(R.string.delete_file_title), file.name, stringResource(R.string.delete), { deleting = null },
        ) { actions.onDeleteFile(file) }
    }
}

@Composable
private fun EpisodeDetails(episode: SeasonEpisode, modifier: Modifier) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            episode.overview.ifBlank { stringResource(R.string.no_overview) },
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        episode.file?.let { FileTags(it) }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ReleaseCard(r: ArrRelease, grabbing: Boolean, grabbed: Boolean, modifier: Modifier, onGrab: () -> Unit) {
    Surface(modifier.fillMaxWidth(), MaterialTheme.shapes.medium, MaterialTheme.colorScheme.surfaceContainer) {
        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(r.title, style = MaterialTheme.typography.bodyMedium, maxLines = 3, overflow = TextOverflow.Ellipsis)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    if (r.quality.isNotBlank()) {
                        Tag(
                            r.quality,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                            container = MaterialTheme.colorScheme.primaryContainer,
                        )
                    }
                    Tag(formatBytes(r.size))
                    r.seeders?.let { Tag(stringResource(R.string.seeders, it), color = if (it > 0) StatusColors.ok else MaterialTheme.colorScheme.error) }
                    Tag(stringResource(R.string.age_days, r.ageDays))
                    if (r.rejections.isNotEmpty()) Tag(stringResource(R.string.rejected), color = StatusColors.warning)
                }
                Text(
                    r.indexer,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Spacer(Modifier.width(8.dp))
            FilledTonalIconButton(onGrab, enabled = !grabbing && !grabbed) {
                when {
                    grabbing -> CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                    grabbed -> AppIcon(R.drawable.ic_check_circle, stringResource(R.string.grab_sent), tint = StatusColors.ok)
                    else -> AppIcon(R.drawable.ic_download, stringResource(R.string.grab))
                }
            }
        }
    }
}
