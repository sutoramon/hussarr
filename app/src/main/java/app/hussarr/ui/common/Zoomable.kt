package app.hussarr.ui.common

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.pointerInput

/**
 * Fingers zoom and move the picture; a plain swipe is left to the pager while it is not enlarged.
 * What is not [active], such as the next page, goes back to its normal size.
 */
@Composable
fun Zoomable(key: Any, active: Boolean, onTap: () -> Unit, content: @Composable (Modifier) -> Unit) {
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
            .pointerInput(key) {
                detectTapGestures(
                    onTap = { onTap() },
                    onDoubleTap = { if (scale > 1f) zoomTo(1f, it, Offset.Zero) else zoomTo(2.5f, it, Offset.Zero) },
                )
            }
            .pointerInput(key) {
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
        content(
            Modifier.fillMaxSize().graphicsLayer {
                scaleX = scale
                scaleY = scale
                translationX = offset.x
                translationY = offset.y
            },
        )
    }
}

private const val MAX_ZOOM = 6f
