package app.hussarr.ui.photos

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.hussarr.R
import app.hussarr.data.ServerConfig
import app.hussarr.net.ImmichImage
import app.hussarr.net.Photo
import app.hussarr.net.PhotoAlbum
import app.hussarr.net.PhotoPerson
import app.hussarr.net.PhotoPlace
import app.hussarr.net.PhotoSize
import app.hussarr.ui.common.ActionIcon
import app.hussarr.ui.common.AppIcon
import app.hussarr.ui.common.ConfirmDialog
import coil.compose.AsyncImage
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneOffset

private enum class PhotoDialog { ALBUM, PLACE, TRASH, SHARE }

/**
 * What can be done with [photos], as icons in a bar: only what the server allows. The same for a
 * selection and for the photo that is open.
 */
@Composable
internal fun RowScope.PhotoButtons(server: ServerConfig, state: PhotosUiState, photos: List<Photo>, actions: PhotosActions) {
    val can = state.can
    val source = state.current.source
    var dialog by remember { mutableStateOf<PhotoDialog?>(null) }
    if (photos.isEmpty()) return
    if (source == PhotoSource.Trash) {
        if (can.trash) TextButton({ actions.onRestore(photos) }, enabled = !state.working) { Text(stringResource(R.string.restore)) }
        return
    }
    if (can.edit) {
        val all = photos.all { it.favorite }
        ActionIcon(
            if (all) R.drawable.ic_favorite_filled else R.drawable.ic_favorite,
            stringResource(if (all) R.string.remove_favorite else R.string.make_favorite),
            { actions.onFavorite(photos, !all) },
        )
    }
    if (can.addToAlbum) ActionIcon(R.drawable.ic_playlist_add, stringResource(R.string.add_to_album), { dialog = PhotoDialog.ALBUM })
    if (can.trash) ActionIcon(R.drawable.ic_delete, stringResource(R.string.move_to_trash), { dialog = PhotoDialog.TRASH })
    val album = (source as? PhotoSource.Album)?.album?.takeIf { can.removeFromAlbum }
    if (can.edit || can.share || album != null) {
        var more by remember { mutableStateOf(false) }
        Box {
            ActionIcon(R.drawable.ic_more_vert, stringResource(R.string.more), { more = true })
            DropdownMenu(more, { more = false }) {
                if (can.share) DropdownMenuItem({ Text(stringResource(R.string.share_link)) }, { more = false; dialog = PhotoDialog.SHARE })
                if (can.edit) {
                    val archived = source == PhotoSource.Archive
                    DropdownMenuItem(
                        { Text(stringResource(if (archived) R.string.unarchive else R.string.archive)) },
                        { more = false; actions.onArchive(photos, !archived) },
                    )
                    DropdownMenuItem({ Text(stringResource(R.string.set_place)) }, { more = false; dialog = PhotoDialog.PLACE })
                }
                if (album != null) {
                    DropdownMenuItem({ Text(stringResource(R.string.remove_from_album)) }, { more = false; actions.onRemoveFromAlbum(photos, album) })
                }
            }
        }
    }
    when (dialog) {
        PhotoDialog.ALBUM -> AlbumSheet(server, state, photos, actions) { dialog = null }
        PhotoDialog.SHARE -> ShareLinkDialog({ dialog = null }) { days, download -> actions.onShare(photos, null, days, download) }
        PhotoDialog.PLACE -> PlaceDialog(state, photos, actions) { dialog = null }
        PhotoDialog.TRASH -> ConfirmDialog(
            stringResource(R.string.trash_title, photos.size),
            can.trashDays?.let { stringResource(R.string.trash_body_days, it) } ?: stringResource(R.string.trash_body),
            stringResource(R.string.move_to_trash),
            { dialog = null },
        ) { actions.onTrash(photos) }
        null -> Unit
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AlbumSheet(server: ServerConfig, state: PhotosUiState, photos: List<Photo>, actions: PhotosActions, onDismiss: () -> Unit) {
    var naming by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { actions.onNeedAlbums() }
    ModalBottomSheet(onDismiss) {
        Text(stringResource(R.string.add_to_album), Modifier.padding(horizontal = 24.dp, vertical = 8.dp), style = MaterialTheme.typography.titleLarge)
        LazyColumn(contentPadding = PaddingValues(bottom = 24.dp)) {
            if (state.can.createAlbum) {
                item {
                    PickRow(stringResource(R.string.new_album), { naming = true }) { AppIcon(R.drawable.ic_add, null) }
                }
            }
            val albums = state.albums
            if (albums == null && state.albumsError == null) {
                item { Box(Modifier.fillMaxWidth().padding(24.dp), Alignment.Center) { CircularProgressIndicator() } }
            }
            items(albums.orEmpty(), key = { it.id }) { album ->
                PickRow(album.name.ifBlank { stringResource(R.string.no_title) }, { onDismiss(); actions.onAddToAlbum(photos, album) }) {
                    if (album.coverId.isNotBlank()) {
                        AsyncImage(ImmichImage(server, album.coverId, PhotoSize.THUMBNAIL), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                    }
                }
            }
        }
    }
    if (naming) NameDialog(R.string.new_album, "", R.string.create, { naming = false }) { onDismiss(); actions.onCreateAlbum(it, photos) }
}

@Composable
private fun PickRow(label: String, onClick: () -> Unit, picture: @Composable () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 24.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(48.dp).clip(MaterialTheme.shapes.small).background(MaterialTheme.colorScheme.surfaceContainerHighest), Alignment.Center) { picture() }
        Spacer(Modifier.width(16.dp))
        Text(label, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** Asks for a name, or for any other text when [allowEmpty] is set. */
@Composable
internal fun NameDialog(
    title: Int, initial: String, confirm: Int, onDismiss: () -> Unit, allowEmpty: Boolean = false, onConfirm: (String) -> Unit,
) {
    var text by rememberSaveable { mutableStateOf(initial) }
    AlertDialog(
        onDismiss,
        { TextButton({ onDismiss(); onConfirm(text.trim()) }, enabled = allowEmpty || text.isNotBlank()) { Text(stringResource(confirm)) } },
        dismissButton = { TextButton(onDismiss) { Text(stringResource(R.string.cancel)) } },
        title = { Text(stringResource(title)) },
        text = {
            OutlinedTextField(
                text, { text = it }, Modifier.fillMaxWidth(), singleLine = !allowEmpty, maxLines = 6,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
            )
        },
    )
}

/** Immich knows the towns of the world, so nobody has to type coordinates. */
@Composable
internal fun PlaceDialog(state: PhotosUiState, photos: List<Photo>, actions: PhotosActions, onDismiss: () -> Unit) {
    var text by rememberSaveable { mutableStateOf("") }
    fun close() {
        actions.onFindPlaces("")
        onDismiss()
    }
    AlertDialog(
        ::close,
        {},
        dismissButton = { TextButton(::close) { Text(stringResource(R.string.cancel)) } },
        title = { Text(stringResource(R.string.set_place)) },
        text = {
            Column {
                OutlinedTextField(
                    text, { text = it; actions.onFindPlaces(it) }, Modifier.fillMaxWidth(), singleLine = true,
                    placeholder = { Text(stringResource(R.string.find_town)) },
                    leadingIcon = { AppIcon(R.drawable.ic_search, null) },
                )
                val places = state.places
                if (places?.isEmpty() == true) Text(stringResource(R.string.no_matches), Modifier.padding(vertical = 16.dp))
                LazyColumn(Modifier.heightIn(max = 280.dp)) {
                    items(places.orEmpty()) { place -> PlaceRow(place) { onDismiss(); actions.onPlace(photos, place) } }
                }
            }
        },
    )
}

@Composable
private fun PlaceRow(place: PhotoPlace, onClick: () -> Unit) {
    Column(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 10.dp, horizontal = 4.dp)) {
        Text(place.name, style = MaterialTheme.typography.bodyLarge)
        if (place.region.isNotBlank()) {
            Text(place.region, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** First the day, then the time. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun DateDialog(initial: LocalDateTime?, onDismiss: () -> Unit, onSelect: (LocalDateTime) -> Unit) {
    val start = initial ?: LocalDateTime.now()
    var day by remember { mutableStateOf<LocalDate?>(null) }
    // The picker counts days in UTC.
    val date = rememberDatePickerState(start.toLocalDate().atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli())
    val time = rememberTimePickerState(start.hour, start.minute, true)
    val chosen = day
    if (chosen == null) {
        DatePickerDialog(
            onDismiss,
            {
                TextButton({ day = Instant.ofEpochMilli(date.selectedDateMillis!!).atZone(ZoneOffset.UTC).toLocalDate() }, enabled = date.selectedDateMillis != null) {
                    Text(stringResource(R.string.next))
                }
            },
            dismissButton = { TextButton(onDismiss) { Text(stringResource(R.string.cancel)) } },
        ) { DatePicker(date) }
    } else {
        AlertDialog(
            onDismiss,
            {
                TextButton({
                    onDismiss()
                    // The seconds keep photos of the same minute in their order.
                    onSelect(chosen.atTime(LocalTime.of(time.hour, time.minute, start.second)))
                }) { Text(stringResource(R.string.save)) }
            },
            dismissButton = { TextButton(onDismiss) { Text(stringResource(R.string.cancel)) } },
            text = { TimePicker(time) },
        )
    }
}

/** Rename or delete the album that is open. */
@Composable
internal fun AlbumMenu(album: PhotoAlbum, state: PhotosUiState, actions: PhotosActions) {
    if (!state.can.editAlbum && !state.can.deleteAlbum && !state.can.share) return
    var sharing by remember { mutableStateOf(false) }
    if (sharing) ShareLinkDialog({ sharing = false }) { days, download -> actions.onShare(emptyList(), album, days, download) }
    var open by remember { mutableStateOf(false) }
    var renaming by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf(false) }
    Box {
        ActionIcon(R.drawable.ic_more_vert, stringResource(R.string.more), { open = true })
        DropdownMenu(open, { open = false }) {
            if (state.can.share) DropdownMenuItem({ Text(stringResource(R.string.share_link)) }, { open = false; sharing = true })
            if (state.can.editAlbum) DropdownMenuItem({ Text(stringResource(R.string.rename)) }, { open = false; renaming = true })
            if (state.can.deleteAlbum) DropdownMenuItem({ Text(stringResource(R.string.delete_album)) }, { open = false; deleting = true })
        }
    }
    if (renaming) NameDialog(R.string.rename, album.name, R.string.save, { renaming = false }) { actions.onRenameAlbum(album, it) }
    if (deleting) {
        ConfirmDialog(
            stringResource(R.string.delete_album_title, album.name), stringResource(R.string.delete_album_body), stringResource(R.string.delete_album),
            { deleting = false },
        ) { actions.onDeleteAlbum(album) }
    }
}

/** Name the person whose photos are open, or say that someone else is the same person. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun PersonMenu(server: ServerConfig, person: PhotoPerson, state: PhotosUiState, actions: PhotosActions) {
    if (!state.can.renamePerson && !state.can.mergePeople) return
    var open by remember { mutableStateOf(false) }
    var renaming by remember { mutableStateOf(false) }
    var choosing by remember { mutableStateOf(false) }
    var other by remember { mutableStateOf<PhotoPerson?>(null) }
    Box {
        ActionIcon(R.drawable.ic_more_vert, stringResource(R.string.more), { open = true })
        DropdownMenu(open, { open = false }) {
            if (state.can.renamePerson) DropdownMenuItem({ Text(stringResource(R.string.name_person)) }, { open = false; renaming = true })
            if (state.can.mergePeople) DropdownMenuItem({ Text(stringResource(R.string.merge_person)) }, { open = false; choosing = true })
        }
    }
    if (renaming) NameDialog(R.string.name_person, person.name, R.string.save, { renaming = false }) { actions.onRenamePerson(person, it) }
    val unnamed = stringResource(R.string.unnamed_person)
    if (choosing) {
        ModalBottomSheet({ choosing = false }) {
            Text(stringResource(R.string.merge_person), Modifier.padding(horizontal = 24.dp, vertical = 8.dp), style = MaterialTheme.typography.titleLarge)
            LazyColumn(contentPadding = PaddingValues(bottom = 24.dp)) {
                items(state.people.orEmpty().filter { it.id != person.id }, key = { it.id }) { p ->
                    PickRow(p.name.ifBlank { unnamed }, { choosing = false; other = p }) {
                        AsyncImage(ImmichImage(server, p.id, PhotoSize.FACE), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                    }
                }
            }
        }
    }
    other?.let { o ->
        ConfirmDialog(
            stringResource(R.string.merge_title),
            stringResource(R.string.merge_body),
            stringResource(R.string.merge),
            { other = null },
            extra = {
                Row(Modifier.fillMaxWidth().padding(top = 16.dp), Arrangement.Center, Alignment.CenterVertically) {
                    listOf(person, o).forEachIndexed { i, p ->
                        if (i > 0) Text("+", Modifier.padding(horizontal = 12.dp), style = MaterialTheme.typography.headlineSmall)
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            AsyncImage(ImmichImage(server, p.id, PhotoSize.FACE), null, Modifier.size(72.dp).clip(CircleShape), contentScale = ContentScale.Crop)
                            Text(p.name.ifBlank { unnamed }, Modifier.padding(top = 4.dp), style = MaterialTheme.typography.labelLarge, maxLines = 1)
                        }
                    }
                }
            },
        ) { actions.onMergePeople(person, o) }
    }
}

/** Shown while photos are on their way. */
@Composable
internal fun UploadBanner(upload: UploadProgress, onCancel: () -> Unit) {
    Surface(Modifier.fillMaxWidth(), color = MaterialTheme.colorScheme.surfaceContainerHigh) {
        Column(Modifier.padding(start = 16.dp, end = 8.dp, bottom = 10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    stringResource(R.string.uploading_photos, (upload.done + 1).coerceAtMost(upload.total), upload.total),
                    Modifier.weight(1f),
                    style = MaterialTheme.typography.titleSmall,
                )
                TextButton(onCancel) { Text(stringResource(R.string.cancel)) }
            }
            LinearProgressIndicator({ upload.done.toFloat() / upload.total }, Modifier.fillMaxWidth().padding(end = 8.dp), drawStopIndicator = {})
        }
    }
}
