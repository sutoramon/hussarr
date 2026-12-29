package app.hussarr.ui.documents

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import app.hussarr.R
import app.hussarr.data.ServerConfig
import app.hussarr.net.LabelKind
import app.hussarr.net.PaperDocument
import app.hussarr.net.PaperFile
import app.hussarr.net.PaperThumbnail
import app.hussarr.ui.common.ActionIcon
import app.hussarr.ui.common.AppScaffold
import app.hussarr.ui.common.EmptyState
import app.hussarr.ui.common.FactRow
import app.hussarr.ui.common.Loading
import app.hussarr.ui.common.Zoomable
import app.hussarr.ui.common.formatDate
import app.hussarr.ui.common.text
import coil.compose.AsyncImage
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.withContext

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun DocumentViewer(server: ServerConfig, state: DocumentsUiState, opened: OpenDocument, actions: DocumentsActions) {
    BackHandler(onBack = actions.onClose)
    val document = opened.document
    var info by remember { mutableStateOf(false) }
    AppScaffold(
        document.title.ifBlank { stringResource(R.string.no_title) },
        {},
        onBack = actions.onClose,
        message = state.message,
        onMessageShown = actions.onMessageShown,
        actions = {
            if (state.canChange && document.canChange) {
                ActionIcon(R.drawable.ic_edit, stringResource(R.string.edit), { actions.onStartEdit(document) })
            }
            ActionIcon(R.drawable.ic_info, stringResource(R.string.details), { info = true })
        },
    ) { padding ->
        Box(Modifier.padding(padding).fillMaxSize()) {
            when (val file = opened.file) {
                is PaperFile.Pdf -> Pdf(server, document, file)
                PaperFile.TooLarge -> FirstPage(server, document, R.string.document_too_large)
                PaperFile.OtherFormat -> FirstPage(server, document, R.string.document_no_pdf)
                null -> if (opened.error == null) {
                    Loading(stringResource(R.string.loading_document))
                } else {
                    EmptyState(
                        R.drawable.ic_error,
                        stringResource(R.string.load_failed),
                        body = opened.error.text(),
                        action = stringResource(R.string.retry),
                        onAction = { actions.onOpen(document) },
                    )
                }
            }
        }
    }
    if (info) ModalBottomSheet({ info = false }) { DocumentDetails(server, document, state) }
}

@Composable
private fun Pdf(server: ServerConfig, document: PaperDocument, file: PaperFile.Pdf) {
    val context = LocalContext.current
    var pages by remember(file) { mutableStateOf<PdfPages?>(null) }
    var failed by remember(file) { mutableStateOf(false) }
    LaunchedEffect(file) {
        // Not cancelled half-way, so that whatever was opened is also closed.
        val opened = withContext(NonCancellable) { PdfPages.open(context, file.bytes) }
        pages = opened
        failed = opened == null
        try {
            awaitCancellation()
        } finally {
            opened?.close()
        }
    }
    val ready = pages
    when {
        failed -> FirstPage(server, document, R.string.document_unreadable)
        ready == null -> Loading(stringResource(R.string.loading_document))
        else -> PageList(ready)
    }
}

/** One page at a time; swiping turns it. */
@Composable
private fun PageList(pages: PdfPages) {
    val pager = rememberPagerState { pages.count }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        // Sharper than the screen, so that small print can be read after zooming in.
        val width = constraints.maxWidth * 2
        HorizontalPager(pager, Modifier.fillMaxSize(), beyondViewportPageCount = 1) { index ->
            val page by produceState<Result<ImageBitmap?>?>(null, pages, index, width) { value = Result.success(pages.page(index, width)) }
            val result = page
            val picture = result?.getOrNull()
            when {
                result == null -> Box(Modifier.fillMaxSize(), Alignment.Center) { CircularProgressIndicator() }
                picture == null -> EmptyState(R.drawable.ic_error, stringResource(R.string.document_unreadable))
                else -> Zoomable(index, index == pager.currentPage, {}) { fit ->
                    Image(picture, stringResource(R.string.page_of, index + 1, pages.count), fit, contentScale = ContentScale.Fit)
                }
            }
        }
        if (pages.count > 1) {
            Surface(
                Modifier.align(Alignment.BottomCenter).padding(16.dp),
                MaterialTheme.shapes.extraLarge,
                MaterialTheme.colorScheme.inverseSurface,
                MaterialTheme.colorScheme.inverseOnSurface,
            ) {
                Text(
                    stringResource(R.string.page_of, pager.currentPage + 1, pages.count),
                    Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
                    style = MaterialTheme.typography.labelLarge,
                )
            }
        }
    }
}

/** What there is to see of a document that can't be opened here. */
@Composable
private fun FirstPage(server: ServerConfig, document: PaperDocument, note: Int) {
    Column(Modifier.fillMaxSize().padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        AsyncImage(PaperThumbnail(server, document.id), null, Modifier.weight(1f).fillMaxWidth(), contentScale = ContentScale.Fit)
        Text(stringResource(note), style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center)
        val uris = LocalUriHandler.current
        // The demo has no web page behind it.
        if (!server.isDemo) Button({ runCatching { uris.openUri(webAddress(server, document)) } }) { Text(stringResource(R.string.open_in_paperless)) }
    }
}

private fun webAddress(server: ServerConfig, document: PaperDocument) = "${server.baseUrl.trimEnd('/')}/documents/${document.id}/details"

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun DocumentDetails(server: ServerConfig, d: PaperDocument, state: DocumentsUiState) {
    val uris = LocalUriHandler.current
    Column(Modifier.fillMaxWidth().padding(start = 24.dp, end = 24.dp, bottom = 32.dp)) {
        Text(d.title, Modifier.padding(bottom = 8.dp), style = MaterialTheme.typography.titleLarge)
        FactRow(stringResource(R.string.correspondent), state.label(LabelKind.CORRESPONDENT, d.correspondent)?.name.orEmpty())
        FactRow(stringResource(R.string.type), state.label(LabelKind.TYPE, d.type)?.name.orEmpty())
        FactRow(stringResource(R.string.document_date), d.created?.let(::formatDate).orEmpty())
        FactRow(stringResource(R.string.added), d.added?.let(::formatDate).orEmpty())
        FactRow(stringResource(R.string.pages), if (d.pages > 0) "${d.pages}" else "")
        FactRow(stringResource(R.string.archive_number), d.archiveNumber?.toString().orEmpty())
        FactRow(stringResource(R.string.file), d.fileName)
        FlowRow(
            Modifier.padding(top = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            d.tags.mapNotNull { state.label(LabelKind.TAG, it) }.forEach { TagLabel(it) }
        }
        if (!server.isDemo) {
            TextButton({ runCatching { uris.openUri(webAddress(server, d)) } }, Modifier.align(Alignment.End)) {
                Text(stringResource(R.string.open_in_paperless))
            }
        }
    }
}
