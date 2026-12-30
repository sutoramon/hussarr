package app.hussarr.ui.documents

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.hussarr.R
import app.hussarr.ui.common.ActionIcon
import app.hussarr.ui.common.AppScaffold
import app.hussarr.ui.common.ConfirmDialog
import app.hussarr.ui.common.EmptyState

/** Clockwise from the top left, as parts of the width and height. */
val WHOLE_PAGE = listOf(Offset(0.05f, 0.05f), Offset(0.95f, 0.05f), Offset(0.95f, 0.95f), Offset(0.05f, 0.95f))

/** A document that is being photographed page by page. */
data class Scan(
    val pages: List<JpegPage> = emptyList(),
    /** The page that was photographed last, until it is accepted. */
    val picture: ImageBitmap? = null,
    val corners: List<Offset> = WHOLE_PAGE,
    val whiten: Boolean = true,
    val working: Boolean = false,
)

@Composable
internal fun ScanScreen(scan: Scan, actions: DocumentsActions) {
    var leaving by remember { mutableStateOf(false) }
    BackHandler { leaving = true }
    AppScaffold(
        stringResource(R.string.scan_document),
        {},
        onBack = { leaving = true },
        actions = { if (scan.picture != null && !scan.working) ActionIcon(R.drawable.ic_refresh, stringResource(R.string.turn_page), actions.onTurnScan) },
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize()) {
            Box(Modifier.weight(1f).fillMaxWidth(), Alignment.Center) {
                when {
                    scan.working -> CircularProgressIndicator()
                    scan.picture != null -> Corners(scan.picture, scan.corners) { actions.onChangeScan(scan.copy(corners = it)) }
                    else -> EmptyState(R.drawable.ic_description, pluralStringResource(R.plurals.pages_scanned, scan.pages.size, scan.pages.size))
                }
            }
            Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (scan.picture != null) {
                    Text(stringResource(R.string.scan_hint), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(scan.whiten, { actions.onChangeScan(scan.copy(whiten = true)) }, { Text(stringResource(R.string.black_on_white)) })
                        FilterChip(!scan.whiten, { actions.onChangeScan(scan.copy(whiten = false)) }, { Text(stringResource(R.string.in_color)) })
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    OutlinedButton(actions.onNextScan, Modifier.weight(1f), enabled = !scan.working) { Text(stringResource(R.string.next_page), maxLines = 1) }
                    Button(actions.onFinishScan, Modifier.weight(1f), enabled = !scan.working && (scan.picture != null || scan.pages.isNotEmpty())) {
                        Text(stringResource(R.string.done), maxLines = 1)
                    }
                }
            }
        }
    }
    if (leaving) {
        ConfirmDialog(stringResource(R.string.discard_scan), stringResource(R.string.discard_scan_body), stringResource(R.string.discard), { leaving = false }) {
            actions.onCancelScan()
        }
    }
}

/** The photo with four handles; the one closest to the finger moves. */
@Composable
private fun Corners(picture: ImageBitmap, corners: List<Offset>, onChange: (List<Offset>) -> Unit) {
    val now by rememberUpdatedState(corners)
    val change by rememberUpdatedState(onChange)
    BoxWithConstraints(Modifier.fillMaxSize().padding(horizontal = 20.dp, vertical = 12.dp), Alignment.Center) {
        val ratio = picture.width.toFloat() / picture.height
        val width = if (maxWidth / maxHeight > ratio) maxHeight * ratio else maxWidth
        val color = MaterialTheme.colorScheme.primary
        Box(Modifier.size(width, width / ratio)) {
            Image(picture, stringResource(R.string.photo), Modifier.fillMaxSize(), contentScale = ContentScale.FillBounds)
            var held by remember { mutableIntStateOf(0) }
            // From the finger to the dot, so that the dot follows without a jump and without falling behind.
            var apart by remember { mutableStateOf(Offset.Zero) }
            Canvas(
                Modifier.fillMaxSize().pointerInput(picture) {
                    detectDragGestures(
                        onDragStart = { at ->
                            fun dot(i: Int) = Offset(now[i].x * size.width, now[i].y * size.height)
                            held = now.indices.minBy { i -> (dot(i) - at).getDistanceSquared() }
                            apart = dot(held) - at
                        },
                    ) { pointer, _ ->
                        pointer.consume()
                        val place = pointer.position + apart
                        val moved = Offset(
                            (place.x / size.width).coerceIn(0f, 1f),
                            (place.y / size.height).coerceIn(0f, 1f),
                        )
                        change(now.mapIndexed { i, c -> if (i == held) moved else c })
                    }
                },
            ) {
                val points = corners.map { Offset(it.x * size.width, it.y * size.height) }
                val outline = Path().apply {
                    moveTo(points[0].x, points[0].y)
                    points.drop(1).forEach { lineTo(it.x, it.y) }
                    close()
                }
                drawPath(outline, color.copy(alpha = 0.15f))
                drawPath(outline, color, style = Stroke(2.dp.toPx()))
                points.forEach {
                    drawCircle(Color.White, 13.dp.toPx(), it)
                    drawCircle(color, 10.dp.toPx(), it)
                }
            }
        }
    }
}
