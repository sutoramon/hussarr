package app.hussarr.ui.photos

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.hussarr.R
import app.hussarr.data.AppSettings
import app.hussarr.data.ServerConfig
import app.hussarr.net.ImmichImage
import app.hussarr.net.Photo
import app.hussarr.net.PhotoSize
import app.hussarr.ui.common.AppIcon
import app.hussarr.ui.common.EmptyState
import app.hussarr.ui.common.ErrorBanner
import app.hussarr.ui.common.Loading
import app.hussarr.ui.common.text
import coil.compose.AsyncImage
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale

/** A page of photos in the layout that the user chose. [jump] scrolls to that month. */
@Composable
internal fun PhotoList(
    server: ServerConfig,
    timeline: Timeline,
    settings: AppSettings,
    list: LazyListState,
    actions: PhotosActions,
    state: PhotosUiState,
    jump: LocalDate? = null,
    onJumped: () -> Unit = {},
    top: @Composable () -> Unit = {},
) {
    val months = timeline.months
    when {
        months == null && timeline.error != null -> return EmptyState(
            R.drawable.ic_error, stringResource(R.string.load_failed), body = timeline.error.text(),
            action = stringResource(R.string.retry), onAction = actions.onRefresh,
        )
        months == null -> return Loading(stringResource(R.string.loading_photos))
        months.isEmpty() -> return EmptyState(
            R.drawable.ic_photo,
            stringResource(
                when (timeline.source) {
                    is PhotoSource.Search -> R.string.no_matches
                    PhotoSource.Trash -> R.string.trash_empty
                    PhotoSource.Archive -> R.string.archive_empty
                    else -> R.string.no_photos
                },
            ),
        )
    }
    // A long press starts a selection; after that a tap is enough.
    val selecting = state.selected.isNotEmpty()
    val selectable = state.can.any
    fun tap(index: Int) {
        val photo = timeline.photoAt(index) ?: return
        if (selecting) actions.onToggle(photo) else actions.onView(index)
    }
    fun press(index: Int) {
        if (selectable) timeline.photoAt(index)?.let(actions.onToggle)
    }
    /** Everything from [start] on, once it is all loaded. */
    fun group(start: Int, count: Int): List<Photo>? =
        if (selectable) (start until start + count).map { timeline.photoAt(it) ?: return null } else null
    fun selected(index: Int): Boolean? = if (selecting) timeline.photoAt(index)?.id in state.selected else null
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val width = maxWidth.value
        val layout = settings.photoLayout
        val byDay = settings.photosByDay
        val rows = remember(timeline.months, timeline.photos, layout, byDay, width) { photoRows(timeline, layout, byDay, width) }

        // Another layout has other rows: go to the one with the photo that was at the top.
        var anchor by remember { mutableIntStateOf(0) }
        var shown by remember { mutableIntStateOf(layout.ordinal * 2 + if (byDay) 1 else 0) }
        LaunchedEffect(layout, byDay) {
            val now = layout.ordinal * 2 + if (byDay) 1 else 0
            if (now == shown) return@LaunchedEffect
            shown = now
            if (anchor > 0) list.requestScrollToItem(TOP + rows.indexOfLast { it.start <= anchor && it.isPhotos }.coerceAtLeast(0))
        }
        LaunchedEffect(rows) {
            snapshotFlow { list.firstVisibleItemIndex }.collect { i -> anchor = rows.getOrNull(i - TOP)?.start ?: 0 }
        }
        LaunchedEffect(jump) {
            if (jump == null) return@LaunchedEffect
            val target = rows.indexOfFirst { it is PhotoRow.MonthTitle && it.month.date == jump }
            if (target >= 0) list.requestScrollToItem(TOP + target)
            onJumped()
        }

        LazyColumn(
            Modifier.fillMaxSize(),
            list,
            contentPadding = PaddingValues(bottom = 88.dp),
            verticalArrangement = Arrangement.spacedBy(PHOTO_GAP.dp),
        ) {
            item("top") {
                Column(Modifier.fillMaxWidth()) {
                    top()
                    timeline.error?.let { ErrorBanner(it.text(), Modifier.padding(16.dp)) }
                }
            }
            items(rows, key = { it.key }, contentType = { it::class }) { row ->
                when (row) {
                    is PhotoRow.MonthTitle -> GroupTitle(group(row.start, row.month.count), state, actions.onToggleAll, Modifier.padding(start = 16.dp, top = 18.dp, bottom = 8.dp)) {
                        Text(monthName(row.month.date), style = MaterialTheme.typography.titleMedium)
                    }
                    is PhotoRow.DayTitle -> GroupTitle(group(row.start, row.count), state, actions.onToggleAll, Modifier.padding(start = 16.dp, top = 8.dp, bottom = 6.dp)) {
                        Text(dayName(row.day), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    is PhotoRow.Strip -> {
                        LaunchedEffect(row.month) { actions.onNeed(row.month) }
                        Row(horizontalArrangement = Arrangement.spacedBy(PHOTO_GAP.dp)) {
                            row.widths.forEachIndexed { i, w ->
                                PhotoCell(server, timeline.photoAt(row.start + i), Modifier.size(w.dp, row.height.dp), selected(row.start + i), { press(row.start + i) }) { tap(row.start + i) }
                            }
                        }
                    }
                    is PhotoRow.Entry -> {
                        LaunchedEffect(row.month) { actions.onNeed(row.month) }
                        PhotoEntry(server, timeline.photoAt(row.start), selected(row.start), { press(row.start) }) { tap(row.start) }
                    }
                }
            }
            if (timeline.next != null) {
                item("more") {
                    LaunchedEffect(timeline.next) { actions.onMore() }
                    Box(Modifier.fillMaxWidth().padding(24.dp), Alignment.Center) { CircularProgressIndicator(Modifier.size(28.dp)) }
                }
            }
        }
    }
}

/** The title of a day or month, with a mark for all of its [photos] while photos are being selected. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun GroupTitle(photos: List<Photo>?, state: PhotosUiState, onToggle: (List<Photo>) -> Unit, modifier: Modifier, title: @Composable () -> Unit) {
    val selecting = state.selected.isNotEmpty()
    val label = stringResource(R.string.select_all)
    val all = photos != null && photos.all { it.id in state.selected }
    Row(
        Modifier.fillMaxWidth()
            .then(
                if (photos == null) Modifier else Modifier.combinedClickable(
                    selecting, label, Role.Button, label, { onToggle(photos) }, onClick = { onToggle(photos) },
                ).semantics { if (selecting) selected = all },
            )
            .then(modifier).padding(end = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.weight(1f)) { title() }
        if (selecting && photos != null) SelectionMark(all, Modifier)
    }
}

/** Items above the first row. */
private const val TOP = 1

private val PhotoRow.isPhotos: Boolean get() = this is PhotoRow.Strip || this is PhotoRow.Entry

private fun monthName(date: LocalDate): String =
    date.format(DateTimeFormatter.ofPattern(if (Locale.getDefault().language == "hu") "yyyy. MMMM" else "MMMM yyyy", Locale.getDefault()))
        .replaceFirstChar { it.titlecase(Locale.getDefault()) }

private fun dayName(date: LocalDate): String =
    date.format(DateTimeFormatter.ofPattern(if (Locale.getDefault().language == "hu") "MMMM d., EEEE" else "EEEE, MMMM d", Locale.getDefault()))
        .replaceFirstChar { it.titlecase(Locale.getDefault()) }

/** [selected] is null while nothing is being selected. */
@OptIn(ExperimentalFoundationApi::class)
private fun Modifier.photoClick(photo: Photo?, selected: Boolean?, open: String, select: String, onLongClick: () -> Unit, onClick: () -> Unit) =
    (if (selected == null) this else semantics { this.selected = selected })
        .combinedClickable(photo != null, if (selected == null) open else select, Role.Button, select, onLongClick, onClick = onClick)

@Composable
private fun SelectionMark(selected: Boolean, modifier: Modifier) = Box(
    modifier.size(24.dp).background(if (selected) MaterialTheme.colorScheme.primary else Color.Black.copy(alpha = 0.4f), CircleShape)
        .border(2.dp, Color.White, CircleShape),
    Alignment.Center,
) {
    if (selected) AppIcon(R.drawable.ic_check, null, Modifier.size(16.dp), MaterialTheme.colorScheme.onPrimary)
}

@Composable
private fun PhotoCell(server: ServerConfig, photo: Photo?, modifier: Modifier, selected: Boolean?, onLongClick: () -> Unit, onClick: () -> Unit) {
    Box(
        modifier.background(if (selected == true) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerHigh)
            .photoClick(photo, selected, stringResource(R.string.open_link), stringResource(R.string.select), onLongClick, onClick)
            .padding(if (selected == true) 5.dp else 0.dp),
    ) {
        if (photo == null) return@Box
        AsyncImage(
            ImmichImage(server, photo.id, PhotoSize.THUMBNAIL),
            photoLabel(photo),
            Modifier.fillMaxSize(),
            contentScale = ContentScale.Crop,
        )
        if (photo.isVideo) {
            Row(
                Modifier.align(Alignment.TopEnd).padding(4.dp).clip(MaterialTheme.shapes.small).background(Color.Black.copy(alpha = 0.6f))
                    .padding(horizontal = 5.dp, vertical = 1.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                AppIcon(R.drawable.ic_play_arrow, null, Modifier.size(14.dp), Color.White)
                Text(duration(photo.durationSeconds), style = MaterialTheme.typography.labelSmall, color = Color.White, maxLines = 1)
            }
        }
        if (photo.favorite) {
            AppIcon(
                R.drawable.ic_favorite, null,
                Modifier.align(Alignment.BottomStart).padding(4.dp).background(Color.Black.copy(alpha = 0.6f), CircleShape).padding(3.dp).size(14.dp),
                Color.White,
            )
        }
        if (selected != null) SelectionMark(selected, Modifier.align(Alignment.TopStart).padding(4.dp))
    }
}

@Composable
private fun PhotoEntry(server: ServerConfig, photo: Photo?, selected: Boolean?, onLongClick: () -> Unit, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().photoClick(photo, selected, stringResource(R.string.open_link), stringResource(R.string.select), onLongClick, onClick).padding(horizontal = 16.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(64.dp).clip(MaterialTheme.shapes.small).background(MaterialTheme.colorScheme.surfaceContainerHigh)) {
            if (photo != null) {
                AsyncImage(ImmichImage(server, photo.id, PhotoSize.THUMBNAIL), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            }
        }
        if (photo == null) return@Row
        Column(Modifier.weight(1f).padding(start = 14.dp)) {
            Text(
                photo.takenAt?.format(DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM, FormatStyle.SHORT)) ?: stringResource(R.string.unknown_date),
                style = MaterialTheme.typography.titleSmall,
            )
            val kind = if (photo.isVideo) "${stringResource(R.string.video)} ${duration(photo.durationSeconds)}" else ""
            val line = listOf(kind, photo.place).filter { it.isNotBlank() }.joinToString(" · ")
            if (line.isNotEmpty()) {
                Text(line, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        if (photo.favorite) AppIcon(R.drawable.ic_favorite, stringResource(R.string.favorite), Modifier.size(20.dp), MaterialTheme.colorScheme.primary)
        if (selected != null) SelectionMark(selected, Modifier.padding(start = 12.dp))
    }
}

/** Read out by screen readers in place of the picture. */
@Composable
internal fun photoLabel(photo: Photo): String = listOf(
    stringResource(if (photo.isVideo) R.string.video else R.string.photo),
    photo.takenAt?.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.LONG)).orEmpty(),
    photo.place,
).filter { it.isNotBlank() }.joinToString(", ")

internal fun duration(seconds: Int): String =
    if (seconds >= 3600) "%d:%02d:%02d".format(seconds / 3600, seconds / 60 % 60, seconds % 60) else "%d:%02d".format(seconds / 60, seconds % 60)
