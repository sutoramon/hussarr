package app.hussarr.ui.library

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.hussarr.R
import app.hussarr.net.ArrAbout
import app.hussarr.net.ArrHistoryEntry
import app.hussarr.net.ArrItem
import app.hussarr.net.ArrOption
import app.hussarr.net.CastMember
import app.hussarr.net.MediaFile
import app.hussarr.net.Rating
import app.hussarr.ui.common.ActionIcon
import app.hussarr.ui.common.AppIcon
import app.hussarr.ui.common.ConfirmDialog
import app.hussarr.ui.common.FactRow
import app.hussarr.ui.common.Panel
import app.hussarr.ui.common.Poster
import app.hussarr.ui.common.SectionHeader
import app.hussarr.ui.common.SwitchRow
import app.hussarr.ui.common.Tag
import app.hussarr.ui.common.formatBytes
import app.hussarr.ui.common.formatDate
import app.hussarr.ui.common.formatRating
import app.hussarr.ui.common.parseInstant
import app.hussarr.ui.common.relativeTime
import app.hussarr.ui.dashboard.HistoryRow
import app.hussarr.ui.theme.StatusColors
import java.time.ZoneId

private val side = Modifier.padding(horizontal = 16.dp)

/** Everything below the search and the seasons: what the title is, and what the server has of it. */
internal fun LazyListScope.about(item: ArrItem, state: LibraryUiState, actions: LibraryActions) {
    if (item.about.ratings.isNotEmpty()) item("ratings") { Ratings(item.about.ratings) }
    item("links") { Links(item.about, item.seasons.isNotEmpty()) }
    item.file?.let { file ->
        item("file") {
            Column(side) {
                SectionHeader(stringResource(R.string.file))
                FilePanel(file)
            }
        }
    }
    val cast = state.extras.cast.orEmpty()
    if (cast.isNotEmpty()) item("cast") { Cast(cast) }
    val collection = state.items.sameCollection(item)
    if (collection.isNotEmpty()) item("collection") { Shelf(item.about.collection, collection, actions.onOpen) }
    item("facts") {
        Column(side) {
            SectionHeader(stringResource(R.string.details))
            Facts(item, state.extras.profiles)
        }
    }
    val similar = state.items.similarTo(item)
    if (similar.isNotEmpty()) item("similar") { Shelf(stringResource(R.string.similar), similar, actions.onOpen) }
    val history = state.extras.history.orEmpty()
    if (history.isNotEmpty()) item("item-history") { ItemHistory(history) }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun Genres(genres: List<String>) {
    FlowRow(
        side.padding(top = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        genres.forEach {
            Tag(it, color = MaterialTheme.colorScheme.onSecondaryContainer, container = MaterialTheme.colorScheme.secondaryContainer)
        }
    }
}

@Composable
private fun Ratings(ratings: List<Rating>) {
    Row(
        Modifier.horizontalScroll(rememberScrollState()).then(side),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        ratings.forEach { r ->
            Surface(shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.surfaceContainer) {
                Column(Modifier.padding(horizontal = 16.dp, vertical = 10.dp)) {
                    Text(
                        if (r.percent) "${r.value.toInt()}%" else formatRating(r.value),
                        style = MaterialTheme.typography.titleLarge,
                        color = StatusColors.warning,
                    )
                    Text(r.source, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

@Composable
private fun Links(about: ArrAbout, isSeries: Boolean) {
    val links = listOfNotNull(
        about.youTubeId.takeIf { it.isNotBlank() }?.let { stringResource(R.string.trailer) to "https://www.youtube.com/watch?v=$it" },
        about.imdbId.takeIf { it.isNotBlank() }?.let { "IMDb" to "https://www.imdb.com/title/$it/" },
        about.tmdbId.takeIf { it > 0 }?.let { "TMDB" to "https://www.themoviedb.org/${if (isSeries) "tv" else "movie"}/$it" },
        about.tvdbId.takeIf { it > 0 }?.let { "TVDB" to "https://thetvdb.com/dereferrer/series/$it" },
    )
    if (links.isEmpty()) return
    val uris = LocalUriHandler.current
    Row(Modifier.horizontalScroll(rememberScrollState()).then(side), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        links.forEachIndexed { i, (name, url) ->
            val trailer = i == 0 && about.youTubeId.isNotBlank()
            AssistChip(
                // A phone without any browser has nothing to open it with.
                onClick = { runCatching { uris.openUri(url) } },
                label = { Text(name) },
                leadingIcon = { AppIcon(if (trailer) R.drawable.ic_play_arrow else R.drawable.ic_open_in_new, null, Modifier.size(18.dp)) },
            )
        }
    }
}

@Composable
private fun FilePanel(file: MediaFile) {
    Panel {
        FileTags(file, Modifier.padding(vertical = 6.dp))
        FactRow(stringResource(R.string.audio), file.audioLanguages.joinToString(", ") { languageName(it) })
        FactRow(stringResource(R.string.nav_subtitles), file.subtitles.joinToString(", ") { languageName(it) })
        FactRow(stringResource(R.string.release_group), file.releaseGroup)
        FactRow(stringResource(R.string.downloaded), if (file.added.isBlank()) "" else relativeTime(file.added))
        FactRow(stringResource(R.string.file_name), file.name)
    }
}

/** Quality, picture and sound at a glance. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun FileTags(file: MediaFile, modifier: Modifier = Modifier) {
    FlowRow(modifier, horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        if (file.quality.isNotBlank()) {
            Tag(file.quality, color = MaterialTheme.colorScheme.onPrimaryContainer, container = MaterialTheme.colorScheme.primaryContainer)
        }
        if (file.dynamicRange.isNotBlank()) Tag(file.dynamicRange, color = StatusColors.warning)
        listOf(file.resolution.replace("x", " × "), file.videoCodec, listOf(file.audioCodec, file.audioChannels).filter { it.isNotBlank() }.joinToString(" "))
            .filter { it.isNotBlank() }.forEach { Tag(it) }
        Tag(formatBytes(file.size))
    }
}

/** The servers use three-letter codes; codes nobody knows stay as they are. */
private fun languageName(code: String): String {
    val locale = java.util.Locale.getAvailableLocales().firstOrNull { l ->
        l.country.isEmpty() && l.language.isNotEmpty() && runCatching { l.isO3Language }.getOrNull() == (BIBLIOGRAPHIC[code] ?: code)
    }
    return locale?.displayLanguage?.ifBlank { null } ?: code
}

/** ISO 639-2 has a second set of codes for some languages. */
private val BIBLIOGRAPHIC = mapOf(
    "ger" to "deu", "fre" to "fra", "dut" to "nld", "cze" to "ces", "slo" to "slk", "rum" to "ron", "gre" to "ell", "chi" to "zho",
)

@Composable
private fun Cast(cast: List<CastMember>) {
    Column {
        SectionHeader(stringResource(R.string.cast), side)
        LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            items(cast) { c ->
                Column(Modifier.width(84.dp)) {
                    Poster(c.photo, c.name, Modifier.fillMaxWidth().aspectRatio(0.8f))
                    Spacer(Modifier.height(6.dp))
                    Text(c.name, style = MaterialTheme.typography.labelMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text(
                        c.role,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

@Composable
private fun Shelf(title: String, items: List<ArrItem>, onOpen: (Long) -> Unit) {
    Column {
        SectionHeader(title, side)
        LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            items(items, key = { it.id }) { item ->
                Column(Modifier.width(104.dp).clip(MaterialTheme.shapes.small).clickable { onOpen(item.id) }) {
                    Poster(item.poster, item.title, Modifier.fillMaxWidth().aspectRatio(2f / 3f))
                    Text(
                        item.title,
                        Modifier.padding(horizontal = 2.dp, vertical = 6.dp),
                        style = MaterialTheme.typography.labelMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

@Composable
private fun Facts(item: ArrItem, profiles: List<ArrOption>?) {
    val about = item.about
    Panel {
        FactRow(stringResource(R.string.status), statusName(about.status))
        about.nextAiring?.let { FactRow(stringResource(R.string.next_episode), formatDate(it)) }
        if (about.originalTitle != item.title) FactRow(stringResource(R.string.original_title), about.originalTitle)
        FactRow(stringResource(R.string.original_language), about.originalLanguage)
        about.firstAired?.let { FactRow(stringResource(R.string.first_aired), formatDate(it)) }
        about.inCinemas?.let { FactRow(stringResource(R.string.in_cinemas), formatDate(it)) }
        about.digitalRelease?.let { FactRow(stringResource(R.string.digital_release), formatDate(it)) }
        about.physicalRelease?.let { FactRow(stringResource(R.string.physical_release), formatDate(it)) }
        FactRow(stringResource(R.string.quality_profile), profiles?.firstOrNull { it.id == about.profileId }?.name.orEmpty())
        parseInstant(item.added)?.let { FactRow(stringResource(R.string.added), formatDate(it.atZone(ZoneId.systemDefault()).toLocalDate())) }
        FactRow(stringResource(R.string.folder), about.path)
    }
}

@Composable
private fun statusName(status: String): String = when (status) {
    "continuing" -> stringResource(R.string.status_continuing)
    "ended" -> stringResource(R.string.status_ended)
    "upcoming", "announced", "tba" -> stringResource(R.string.status_announced)
    "inCinemas" -> stringResource(R.string.status_in_cinemas)
    "released" -> stringResource(R.string.status_released)
    else -> status
}

@Composable
private fun ItemHistory(history: List<ArrHistoryEntry>) {
    var all by rememberSaveable { mutableStateOf(false) }
    Column(side) {
        val more = history.size > 4 && !all
        SectionHeader(stringResource(R.string.history), action = if (more) stringResource(R.string.see_all) else null, onAction = { all = true })
        Panel {
            (if (all) history.take(50) else history.take(4)).forEachIndexed { i, h ->
                if (i > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                HistoryRow(h, Modifier.padding(vertical = 10.dp))
            }
        }
    }
}

@Composable
internal fun ItemMenu(item: ArrItem, profiles: List<ArrOption>?, actions: LibraryActions) {
    var open by remember { mutableStateOf(false) }
    var choosing by remember { mutableStateOf(false) }
    var deletingFile by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf(false) }
    Box {
        ActionIcon(R.drawable.ic_more_vert, stringResource(R.string.more), { open = true })
        DropdownMenu(open, { open = false }) {
            DropdownMenuItem(
                { Text(stringResource(R.string.journey)) }, { open = false; actions.onFollow() },
                leadingIcon = { AppIcon(R.drawable.ic_walk, null) },
            )
            DropdownMenuItem(
                { Text(stringResource(R.string.rescan)) }, { open = false; actions.onRescan() },
                leadingIcon = { AppIcon(R.drawable.ic_refresh, null) },
            )
            if (!profiles.isNullOrEmpty()) {
                DropdownMenuItem(
                    { Text(stringResource(R.string.change_profile)) }, { open = false; choosing = true },
                    leadingIcon = { AppIcon(R.drawable.ic_star, null) },
                )
            }
            if (item.file != null) {
                DropdownMenuItem(
                    { Text(stringResource(R.string.delete_file)) }, { open = false; deletingFile = true },
                    leadingIcon = { AppIcon(R.drawable.ic_block, null) },
                )
            }
            DropdownMenuItem(
                { Text(stringResource(R.string.delete_title), color = MaterialTheme.colorScheme.error) }, { open = false; deleting = true },
                leadingIcon = { AppIcon(R.drawable.ic_delete, null, tint = MaterialTheme.colorScheme.error) },
            )
        }
    }
    if (choosing) {
        ProfileDialog(profiles.orEmpty(), item.about.profileId, { choosing = false }) {
            choosing = false
            actions.onProfile(it)
        }
    }
    if (deletingFile && item.file != null) {
        ConfirmDialog(stringResource(R.string.delete_file_title), item.file.name, stringResource(R.string.delete), { deletingFile = false }) {
            actions.onDeleteFile(item.file)
        }
    }
    if (deleting) {
        var files by remember { mutableStateOf(false) }
        ConfirmDialog(
            stringResource(R.string.delete_server_title, item.title),
            stringResource(R.string.delete_title_body),
            stringResource(R.string.delete),
            { deleting = false },
            extra = {
                if (item.sizeOnDisk > 0) {
                    SwitchRow(stringResource(R.string.delete_title_files, formatBytes(item.sizeOnDisk)), files, { files = it }, Modifier.padding(top = 8.dp))
                }
            },
        ) { actions.onDeleteTitle(files) }
    }
}

@Composable
private fun ProfileDialog(profiles: List<ArrOption>, current: Int, onDismiss: () -> Unit, onChoose: (ArrOption) -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.quality_profile)) },
        text = {
            Column {
                profiles.forEach { p ->
                    TextButton({ onChoose(p) }, Modifier.fillMaxWidth()) {
                        Text(p.name, Modifier.weight(1f), textAlign = TextAlign.Start, color = if (p.id == current) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface)
                        if (p.id == current) AppIcon(R.drawable.ic_check, null, Modifier.size(20.dp))
                    }
                }
            }
        },
        confirmButton = { TextButton(onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}
