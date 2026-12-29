package app.hussarr.ui.documents

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import app.hussarr.R
import app.hussarr.Shared
import app.hussarr.data.ServerConfig
import app.hussarr.net.LabelKind
import app.hussarr.net.PaperDocument
import app.hussarr.net.PaperFilter
import app.hussarr.net.PaperLabel
import app.hussarr.net.PaperSort
import app.hussarr.net.PaperThumbnail
import app.hussarr.ui.common.ActionIcon
import app.hussarr.ui.common.AppIcon
import app.hussarr.ui.common.AppScaffold
import app.hussarr.ui.common.CheckItem
import app.hussarr.ui.common.EmptyState
import app.hussarr.ui.common.ErrorBanner
import app.hussarr.ui.common.Loading
import app.hussarr.ui.common.MenuChip
import app.hussarr.ui.common.ServerPicker
import app.hussarr.ui.common.Tag
import app.hussarr.ui.common.formatCount
import app.hussarr.ui.common.formatDate
import app.hussarr.ui.common.text
import app.hussarr.ui.everywhere.Hit
import coil.compose.AsyncImage

data class DocumentsActions(
    val onMenu: () -> Unit = {},
    val onSelectServer: (ServerConfig) -> Unit = {},
    val onRefresh: () -> Unit = {},
    val onSearch: (PaperFilter) -> Unit = {},
    val onMore: () -> Unit = {},
    val onOpen: (PaperDocument) -> Unit = {},
    val onClose: () -> Unit = {},
    val onPick: () -> Unit = {},
    val onChangeUpload: (UploadForm) -> Unit = {},
    val onUpload: () -> Unit = {},
    val onCancelUpload: () -> Unit = {},
    val onMessageShown: () -> Unit = {},
    val onStartEdit: (PaperDocument) -> Unit = {},
    val onChangeEdit: (EditForm) -> Unit = {},
    val onSaveEdit: () -> Unit = {},
    val onCancelEdit: () -> Unit = {},
    val onScan: () -> Unit = {},
    val onChangeScan: (Scan) -> Unit = {},
    val onTurnScan: () -> Unit = {},
    val onNextScan: () -> Unit = {},
    val onFinishScan: () -> Unit = {},
    val onCancelScan: () -> Unit = {},
)

@Composable
fun DocumentsScreen(onMenu: () -> Unit, shared: Shared? = null, onSharedTaken: () -> Unit = {}, open: Hit.Document? = null, onOpened: () -> Unit = {}, vm: DocumentsViewModel = viewModel()) {
    LaunchedEffect(open) {
        if (open == null) return@LaunchedEffect
        if (vm.state.value.server != open.server) vm.selectServer(open.server)
        vm.open(open.document)
        onOpened()
    }
    LaunchedEffect(shared) {
        if (shared == null) return@LaunchedEffect
        vm.close()
        shared.files.firstOrNull()?.let(vm::pick)
        onSharedTaken()
    }
    val state by vm.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val camera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { if (it) vm.photoTaken() }
    val scan = { runCatching { camera.launch(scanTarget(context)) }.onFailure { vm.noCamera() }.let {} }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { if (it != null) vm.pick(it) }
    DocumentsContent(
        state,
        DocumentsActions(
            onMenu, vm::selectServer, vm::refresh, vm::search, vm::more, vm::open, vm::close,
            // Which files Paperless takes depends on how it is set up, so it decides.
            onPick = { runCatching { picker.launch(arrayOf("*/*")) }.onFailure { vm.noPicker() } },
            vm::changeUpload, vm::upload, vm::cancelUpload, vm::messageShown,
            vm::startEdit, vm::changeEdit, vm::saveEdit, vm::cancelEdit,
            onScan = scan, vm::changeScan, vm::turnScan, onNextScan = { vm.nextScan(scan) }, vm::finishScan, vm::cancelScan,
        ),
    )
}

@Composable
fun DocumentsContent(state: DocumentsUiState, actions: DocumentsActions) {
    // Above the choice, so that closing a document leads back to the same place.
    val list = rememberLazyListState()
    if (state.edit != null) {
        EditPage(state, state.edit, actions)
        return
    }
    if (state.scan != null) {
        ScanScreen(state.scan, actions)
        return
    }
    val opened = state.opened
    if (opened != null && state.server != null) {
        DocumentViewer(state.server, state, opened, actions)
        return
    }
    if (state.upload != null) {
        UploadPage(state, state.upload, actions)
        return
    }
    AppScaffold(
        stringResource(R.string.nav_documents),
        actions.onMenu,
        message = state.message,
        onMessageShown = actions.onMessageShown,
        floatingActionButton = {
            if (state.canUpload) {
                var choosing by remember { mutableStateOf(false) }
                FloatingActionButton({ choosing = true }) {
                    AppIcon(R.drawable.ic_add, stringResource(R.string.upload_document))
                    DropdownMenu(choosing, { choosing = false }) {
                        DropdownMenuItem(
                            { Text(stringResource(R.string.choose_file)) }, { choosing = false; actions.onPick() },
                            leadingIcon = { AppIcon(R.drawable.ic_upload, null) },
                        )
                        DropdownMenuItem(
                            { Text(stringResource(R.string.scan_with_camera)) }, { choosing = false; actions.onScan() },
                            leadingIcon = { AppIcon(R.drawable.ic_photo_camera, null) },
                        )
                    }
                }
            }
        },
        subtitle = { ServerPicker(state.servers, state.server, actions.onSelectServer) },
        // The best match comes first in a text search, whatever the order is otherwise.
        actions = { if (state.filter.text.isBlank()) SortMenu(state.filter, actions.onSearch) },
    ) { padding ->
        Column(Modifier.padding(padding)) {
            SearchField(state.filter, actions.onSearch)
            FilterChips(state, actions.onSearch)
            Results(state, list, actions)
        }
    }
    // Another search starts at its top; coming back from a document does not.
    var shown by rememberSaveable { mutableStateOf("${state.filter}") }
    LaunchedEffect(state.filter) {
        if (shown != "${state.filter}") list.requestScrollToItem(0)
        shown = "${state.filter}"
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun Results(state: DocumentsUiState, list: LazyListState, actions: DocumentsActions) {
    val documents = state.documents
    when {
        documents == null && state.error != null -> EmptyState(
            R.drawable.ic_error,
            stringResource(R.string.load_failed),
            body = state.error.text(),
            action = stringResource(R.string.retry),
            onAction = actions.onRefresh,
        )
        documents == null -> Loading(stringResource(R.string.loading_documents))
        else -> PullToRefreshBox(state.loading, actions.onRefresh, Modifier.fillMaxSize()) {
            LazyColumn(
                Modifier.fillMaxSize(),
                list,
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = if (state.canUpload) 88.dp else 24.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                state.error?.let { item { ErrorBanner(it.text()) } }
                if (documents.isEmpty()) {
                    item {
                        EmptyState(
                            R.drawable.ic_description,
                            stringResource(if (state.filter.isEmpty) R.string.no_documents else R.string.no_matches),
                            Modifier.fillParentMaxSize(),
                            // A new user of Paperless sees nothing until documents are shared with them.
                            stringResource(R.string.no_documents_body).takeIf { state.filter.isEmpty },
                        )
                    }
                } else {
                    item {
                        Text(
                            pluralStringResource(R.plurals.document_count, state.total, formatCount(state.total)),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                items(documents, key = { it.id }) { d -> DocumentCard(d, state) { actions.onOpen(d) } }
                if (state.next != null) {
                    item(key = "more") {
                        LaunchedEffect(state.next) { actions.onMore() }
                        Box(Modifier.fillMaxWidth().padding(16.dp), Alignment.Center) { CircularProgressIndicator() }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DocumentCard(d: PaperDocument, state: DocumentsUiState, onClick: () -> Unit) {
    val server = state.server ?: return
    Surface(onClick, Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.surfaceContainer) {
        Row(Modifier.padding(12.dp)) {
            Box(
                Modifier.size(60.dp, 84.dp).clip(MaterialTheme.shapes.extraSmall).background(MaterialTheme.colorScheme.surfaceContainerHighest),
                Alignment.Center,
            ) {
                AppIcon(R.drawable.ic_description, null, tint = MaterialTheme.colorScheme.outline)
                AsyncImage(PaperThumbnail(server, d.id), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    d.title.ifBlank { stringResource(R.string.no_title) },
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    listOfNotNull(state.label(LabelKind.CORRESPONDENT, d.correspondent)?.name, d.created?.let(::formatDate)).joinToString(" · "),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                FlowRow(
                    Modifier.padding(top = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    state.label(LabelKind.TYPE, d.type)?.let { Tag(it.name) }
                    d.tags.mapNotNull { state.label(LabelKind.TAG, it) }.forEach { TagLabel(it) }
                }
            }
        }
    }
}

/** A tag in the color that it has in Paperless. */
@Composable
internal fun TagLabel(label: PaperLabel) {
    val color = label.color?.let { Color(0xFF000000 or it.toLong()) }
    if (color == null) Tag(label.name) else Tag(label.name, color = if (color.luminance() > 0.3f) Color.Black else Color.White, container = color)
}

@Composable
private fun SearchField(filter: PaperFilter, onChange: (PaperFilter) -> Unit) {
    val focus = LocalFocusManager.current
    OutlinedTextField(
        filter.text,
        { onChange(filter.copy(text = it)) },
        Modifier.fillMaxWidth().padding(horizontal = 16.dp),
        placeholder = { Text(stringResource(R.string.search_documents), maxLines = 1, overflow = TextOverflow.Ellipsis) },
        leadingIcon = { AppIcon(R.drawable.ic_search, null) },
        trailingIcon = {
            if (filter.text.isNotEmpty()) {
                IconButton({ onChange(filter.copy(text = "")) }) { AppIcon(R.drawable.ic_close, stringResource(R.string.clear)) }
            }
        },
        singleLine = true,
        shape = MaterialTheme.shapes.extraLarge,
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions(onSearch = { focus.clearFocus() }),
    )
}

internal val LabelKind.title: Int
    get() = when (this) {
        LabelKind.CORRESPONDENT -> R.string.correspondent
        LabelKind.TYPE -> R.string.type
        LabelKind.TAG -> R.string.tag
    }

@Composable
private fun FilterChips(state: DocumentsUiState, onChange: (PaperFilter) -> Unit) {
    val filter = state.filter
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        FilterChip(filter.inbox, { onChange(filter.copy(inbox = !filter.inbox)) }, { Text(stringResource(R.string.inbox)) })
        LabelKind.entries.forEach { kind ->
            val choices = state.labels[kind].orEmpty()
            val id = filter.labels[kind]
            // Nothing to choose from, or the user may not see them.
            if (choices.isEmpty() && id == null) return@forEach
            MenuChip(state.label(kind, id)?.name ?: stringResource(kind.title), id != null) { close ->
                CheckItem(stringResource(R.string.any), id == null) { close(); onChange(filter.with(kind, null)) }
                choices.forEach { c -> CheckItem(c.name, c.id == id) { close(); onChange(filter.with(kind, c.id)) } }
            }
        }
    }
}

@Composable
private fun SortMenu(filter: PaperFilter, onChange: (PaperFilter) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        ActionIcon(R.drawable.ic_sort, stringResource(R.string.sort), { open = true })
        DropdownMenu(open, { open = false }) {
            PaperSort.entries.forEach { sort ->
                val label = when (sort) {
                    PaperSort.CREATED -> R.string.sort_document_date
                    PaperSort.ADDED -> R.string.sort_added
                    PaperSort.TITLE -> R.string.sort_title
                }
                CheckItem(stringResource(label), sort == filter.sort) { open = false; onChange(filter.copy(sort = sort)) }
            }
        }
    }
}
