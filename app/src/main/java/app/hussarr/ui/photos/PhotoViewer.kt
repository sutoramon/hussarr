package app.hussarr.ui.photos

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.hussarr.R
import app.hussarr.data.ServerConfig
import app.hussarr.net.ImmichClient
import app.hussarr.net.ImmichImage
import app.hussarr.net.Photo
import app.hussarr.net.PhotoDetails
import app.hussarr.net.PhotoSize
import app.hussarr.ui.common.AppIcon
import app.hussarr.ui.common.FactRow
import app.hussarr.ui.common.formatBytes
import coil.compose.AsyncImage
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

/** One photo at a time on black, whatever the theme. Swiping goes on through every month. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun PhotoViewer(server: ServerConfig, state: PhotosUiState, start: Int, actions: PhotosActions) {
    BackHandler(onBack = actions.onCloseViewer)
    val timeline = state.current
    val pager = rememberPagerState(start) { timeline.total }
    var bars by remember { mutableStateOf(true) }
    var info by remember { mutableStateOf(false) }
    /** The video that is playing. */
    var playing by remember { mutableStateOf<String?>(null) }
    var unplayable by remember { mutableStateOf<String?>(null) }
    var slideshow by remember { mutableStateOf(false) }
    val photo = timeline.photoAt(pager.currentPage)

    LightStatusIcons()
    LaunchedEffect(pager.settledPage) { playing = null }
    if (timeline.next != null && pager.currentPage >= timeline.total - 3) LaunchedEffect(timeline.next) { actions.onMore() }
    if (slideshow) {
        KeepScreenOn()
        val current by rememberUpdatedState(timeline)
        LaunchedEffect(Unit) {
            while (true) {
                // The time starts when the photo is there and no finger moves it.
                snapshotFlow { current.photoAt(pager.currentPage) != null && !pager.isScrollInProgress }.first { it }
                val page = pager.currentPage
                delay(SLIDE_MILLIS)
                if (pager.isScrollInProgress || pager.currentPage != page) continue
                if (page >= current.total - 1) break
                pager.animateScrollToPage(page + 1)
            }
            slideshow = false
            bars = true
        }
    }

    CompositionLocalProvider(LocalContentColor provides Color.White) {
        Box(Modifier.fillMaxSize().background(Color.Black)) {
            HorizontalPager(pager, Modifier.fillMaxSize(), beyondViewportPageCount = 1) { page ->
                Box(Modifier.fillMaxSize()) {
                    val month = timeline.monthAt(page)
                    if (month != null) LaunchedEffect(month) { actions.onNeed(month) }
                    val shown = timeline.photoAt(page)
                    if (shown == null) {
                        CircularProgressIndicator(Modifier.align(Alignment.Center), Color.White)
                    } else {
                        ZoomablePhoto(server, shown, active = page == pager.currentPage) {
                            bars = slideshow || !bars
                            slideshow = false
                        }
                        if (shown.isVideo && page == pager.settledPage) {
                            if (playing == shown.id) {
                                val source = remember(shown.id) { runCatching { ImmichClient(server).video(shown.id) }.getOrNull() }
                                if (source != null) {
                                    VideoPlayer(source, Modifier.fillMaxSize().background(Color.Black), { bars = it }) { playing = null; unplayable = shown.id }
                                }
                            } else {
                                IconButton({ playing = shown.id; unplayable = null; slideshow = false }, Modifier.align(Alignment.Center).size(88.dp)) {
                                    AppIcon(R.drawable.ic_play_circle, stringResource(R.string.play), Modifier.size(80.dp), Color.White)
                                }
                            }
                        }
                    }
                }
            }
            if (bars) {
                Row(
                    Modifier.fillMaxWidth().background(Color.Black.copy(alpha = 0.5f)).statusBarsPadding().padding(4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(actions.onCloseViewer) { AppIcon(R.drawable.ic_arrow_back, stringResource(R.string.back)) }
                    Column(Modifier.weight(1f).padding(horizontal = 4.dp)) {
                        Text(
                            photo?.takenAt?.format(DateTimeFormatter.ofLocalizedDateTime(FormatStyle.LONG, FormatStyle.SHORT)).orEmpty(),
                            style = MaterialTheme.typography.titleSmall,
                        )
                        if (!photo?.place.isNullOrBlank()) Text(photo!!.place, style = MaterialTheme.typography.bodySmall)
                    }
                    if (timeline.total > 1) {
                        IconButton({ slideshow = true; playing = null; bars = false }) {
                            AppIcon(R.drawable.ic_slideshow, stringResource(R.string.slideshow))
                        }
                    }
                    IconButton({ if (photo != null) { actions.onDetails(photo); info = true } }) {
                        AppIcon(R.drawable.ic_info, stringResource(R.string.details))
                    }
                }
                if (photo != null && photo.id == unplayable) {
                    VideoNote(server, photo, Modifier.align(Alignment.BottomCenter))
                }
            }
        }
    }
    if (info && photo != null) {
        ModalBottomSheet({ info = false }) { Details(server, photo, state.details[photo.id]) }
    }
}

/** The phone can't decode every format that a camera records. */
@Composable
private fun VideoNote(server: ServerConfig, photo: Photo, modifier: Modifier) {
    val uris = LocalUriHandler.current
    Row(
        modifier.fillMaxWidth().background(Color.Black.copy(alpha = 0.5f)).navigationBarsPadding().padding(start = 16.dp, end = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            stringResource(R.string.video_failed),
            Modifier.weight(1f),
            style = MaterialTheme.typography.bodyMedium,
        )
        TextButton({ runCatching { uris.openUri(webAddress(server, photo)) } }) {
            Text(stringResource(R.string.open_in_immich), color = Color.White)
        }
    }
}

private fun webAddress(server: ServerConfig, photo: Photo) = "${server.baseUrl.trimEnd('/')}/photos/${photo.id}"

/** Fingers zoom and move the photo; a plain swipe is left to the pager while it is not enlarged. */
@Composable
private fun ZoomablePhoto(server: ServerConfig, photo: Photo, active: Boolean, onTap: () -> Unit) {
    var scale by remember { mutableFloatStateOf(1f) }
    var offset by remember { mutableStateOf(Offset.Zero) }
    LaunchedEffect(active) {
        if (!active) {
            scale = 1f
            offset = Offset.Zero
        }
    }

    fun PointerInputScope.zoomTo(target: Float, centre: Offset, pan: Offset) {
        val next = target.coerceIn(1f, MAX_ZOOM)
        val middle = Offset(size.width / 2f, size.height / 2f)
        // Keep the point under the fingers where it is.
        val moved = (offset - (centre - middle)) * (next / scale) + (centre - middle) + pan
        val limit = Offset(size.width * (next - 1) / 2, size.height * (next - 1) / 2)
        offset = Offset(moved.x.coerceIn(-limit.x, limit.x), moved.y.coerceIn(-limit.y, limit.y))
        scale = next
    }

    Box(
        Modifier.fillMaxSize()
            .pointerInput(photo.id) {
                detectTapGestures(
                    onTap = { onTap() },
                    onDoubleTap = { if (scale > 1f) zoomTo(1f, it, Offset.Zero) else zoomTo(2.5f, it, Offset.Zero) },
                )
            }
            .pointerInput(photo.id) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    var moved = Offset.Zero
                    var moving = false
                    do {
                        val event = awaitPointerEvent()
                        if (event.changes.size > 1 || scale > 1f) {
                            // A finger that barely moves is a tap, which must still arrive.
                            moved += event.calculatePan()
                            moving = moving || event.changes.size > 1 || moved.getDistance() > viewConfiguration.touchSlop
                            val centre = event.calculateCentroid()
                            if (moving) {
                                if (centre != Offset.Unspecified) zoomTo(scale * event.calculateZoom(), centre, event.calculatePan())
                                event.changes.forEach { it.consume() }
                            }
                        }
                    } while (event.changes.any { it.pressed })
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        val fit = Modifier.fillMaxSize().graphicsLayer {
            scaleX = scale
            scaleY = scale
            translationX = offset.x
            translationY = offset.y
        }
        // The thumbnail is already in memory and fills the wait for the larger picture.
        AsyncImage(ImmichImage(server, photo.id, PhotoSize.THUMBNAIL), null, fit, contentScale = ContentScale.Fit)
        AsyncImage(ImmichImage(server, photo.id, PhotoSize.PREVIEW), photoLabel(photo), fit, contentScale = ContentScale.Fit)
    }
}

private const val MAX_ZOOM = 6f
private const val SLIDE_MILLIS = 4_000L

@Composable
internal fun Details(server: ServerConfig, photo: Photo, details: PhotoDetails?) {
    val uris = LocalUriHandler.current
    Column(Modifier.fillMaxWidth().padding(start = 24.dp, end = 24.dp, bottom = 32.dp)) {
        Text(stringResource(R.string.details), Modifier.padding(bottom = 8.dp), style = MaterialTheme.typography.titleLarge)
        if (details == null) {
            CircularProgressIndicator(Modifier.align(Alignment.CenterHorizontally).padding(24.dp))
            return@Column
        }
        FactRow(stringResource(R.string.description), details.description)
        FactRow(stringResource(R.string.taken), photo.takenAt?.format(DateTimeFormatter.ofLocalizedDateTime(FormatStyle.LONG, FormatStyle.SHORT)).orEmpty())
        FactRow(stringResource(R.string.place), details.place)
        FactRow(stringResource(R.string.people), details.people.joinToString(", "))
        FactRow(stringResource(R.string.camera), listOf(details.camera, details.lens).filter { it.isNotBlank() }.joinToString("\n"))
        FactRow(stringResource(R.string.exposure), details.exposure.joinToString("   ") { it.replace(' ', '\u00a0') })
        FactRow(
            stringResource(R.string.file),
            listOfNotNull(
                details.fileName,
                "${details.width} × ${details.height}".takeIf { details.width > 0 },
                formatBytes(details.sizeBytes).takeIf { details.sizeBytes > 0 },
            ).joinToString("\n"),
        )
        TextButton({ runCatching { uris.openUri(webAddress(server, photo)) } }, Modifier.align(Alignment.End)) {
            Text(stringResource(R.string.open_in_immich))
        }
    }
}
