package app.hussarr.ui.bookmarks

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.hussarr.R
import app.hussarr.data.Bookmark
import app.hussarr.data.SettingsStore
import app.hussarr.ui.common.ActionIcon
import app.hussarr.ui.common.AppIcon
import app.hussarr.ui.common.AppScaffold
import app.hussarr.ui.common.EmptyState

@Composable
fun BookmarksScreen(onMenu: () -> Unit) {
    val context = LocalContext.current
    val store = remember { SettingsStore.get(context) }
    val settings by store.settings.collectAsStateWithLifecycle()
    BookmarksContent(settings.bookmarks, onMenu) { list -> store.update { it.copy(bookmarks = list) } }
}

@Composable
fun BookmarksContent(bookmarks: List<Bookmark>, onMenu: () -> Unit, onChange: (List<Bookmark>) -> Unit) {
    // The place in the list that is being edited, or its size for a new one.
    var editing by rememberSaveable { mutableStateOf<Int?>(null) }
    val open = opener()
    AppScaffold(
        stringResource(R.string.nav_bookmarks),
        onMenu,
        floatingActionButton = { FloatingActionButton({ editing = bookmarks.size }) { AppIcon(R.drawable.ic_add, stringResource(R.string.add_bookmark)) } },
    ) { padding ->
        if (bookmarks.isEmpty()) {
            EmptyState(R.drawable.ic_bookmark, stringResource(R.string.no_bookmarks), Modifier.padding(padding), stringResource(R.string.bookmarks_body), stringResource(R.string.add_bookmark)) { editing = 0 }
        } else {
            LazyColumn(
                Modifier.padding(padding).fillMaxSize(),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 96.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                itemsIndexed(bookmarks) { i, b ->
                    fun move(by: Int) = onChange(bookmarks.toMutableList().apply { add(i + by, removeAt(i)) })
                    Surface({ open(b) }, Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.surfaceContainer) {
                        Row(Modifier.padding(start = 16.dp, top = 10.dp, bottom = 10.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                            Initial(b, 36.dp)
                            Spacer(Modifier.width(14.dp))
                            Column(Modifier.weight(1f)) {
                                Text(b.title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(b.url, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            Box {
                                var menu by remember { mutableStateOf(false) }
                                ActionIcon(R.drawable.ic_more_vert, stringResource(R.string.more), { menu = true })
                                DropdownMenu(menu, { menu = false }) {
                                    DropdownMenuItem({ Text(stringResource(R.string.edit)) }, { menu = false; editing = i })
                                    if (i > 0) DropdownMenuItem({ Text(stringResource(R.string.move_up)) }, { menu = false; move(-1) })
                                    if (i < bookmarks.lastIndex) DropdownMenuItem({ Text(stringResource(R.string.move_down)) }, { menu = false; move(1) })
                                    DropdownMenuItem({ Text(stringResource(R.string.delete)) }, { menu = false; onChange(bookmarks.filterIndexed { n, _ -> n != i }) })
                                }
                            }
                        }
                    }
                }
            }
        }
    }
    editing?.let { i ->
        BookmarkDialog(bookmarks.getOrNull(i), { editing = null }) { new ->
            editing = null
            onChange(if (i < bookmarks.size) bookmarks.mapIndexed { n, b -> if (n == i) new else b } else bookmarks + new)
        }
    }
}

/** Opens it in the browser; a phone without one does nothing. */
@Composable
fun opener(): (Bookmark) -> Unit {
    val uris = LocalUriHandler.current
    return { b -> runCatching { uris.openUri(b.url) } }
}

/** Stands for a logo, which would have to be fetched from somewhere. */
@Composable
fun Initial(b: Bookmark, size: Dp) {
    Box(Modifier.size(size).background(MaterialTheme.colorScheme.primaryContainer, CircleShape), contentAlignment = Alignment.Center) {
        Text(
            b.title.take(1).uppercase(), color = MaterialTheme.colorScheme.onPrimaryContainer,
            style = if (size < 30.dp) MaterialTheme.typography.labelSmall else MaterialTheme.typography.titleMedium,
        )
    }
}

@Composable
private fun BookmarkDialog(old: Bookmark?, onDismiss: () -> Unit, onSave: (Bookmark) -> Unit) {
    var name by rememberSaveable { mutableStateOf(old?.name.orEmpty()) }
    var url by rememberSaveable { mutableStateOf(old?.url.orEmpty()) }
    val address = Bookmark.address(url)
    val wrong = url.isNotBlank() && address == null
    AlertDialog(
        onDismiss,
        { TextButton({ address?.let { onSave(Bookmark(name.trim(), it)) } }, enabled = address != null) { Text(stringResource(R.string.save)) } },
        dismissButton = { TextButton(onDismiss) { Text(stringResource(R.string.cancel)) } },
        title = { Text(stringResource(if (old == null) R.string.add_bookmark else R.string.edit_bookmark)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(name, { name = it }, Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.field_name)) }, singleLine = true)
                OutlinedTextField(
                    url, { url = it }, Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.field_url)) }, placeholder = { Text("192.168.1.10:9000") }, isError = wrong, singleLine = true,
                    supportingText = if (wrong) ({ Text(stringResource(R.string.error_url)) }) else null,
                    keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, keyboardType = KeyboardType.Uri),
                )
            }
        },
    )
}
