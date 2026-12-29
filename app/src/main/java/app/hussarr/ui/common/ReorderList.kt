package app.hussarr.ui.common

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import app.hussarr.R

/**
 * A short list whose rows are dragged by their handle and switched on or off.
 * [onMove] gets the item and by how many places it goes down, or up when negative.
 */
@Composable
fun <T> ReorderList(
    items: List<T>,
    id: (T) -> Any,
    label: @Composable (T) -> String,
    checked: (T) -> Boolean,
    onToggle: (T) -> Unit,
    onMove: (T, Int) -> Unit,
) {
    var dragged by remember { mutableStateOf<Any?>(null) }
    var offset by remember { mutableFloatStateOf(0f) }
    var rowHeight by remember { mutableIntStateOf(1) }
    val latest by rememberUpdatedState(items)
    val move by rememberUpdatedState(onMove)
    val up = stringResource(R.string.move_up)
    val down = stringResource(R.string.move_down)
    val hint = stringResource(R.string.reorder)

    Column {
        items.forEach { item ->
            val itemId = id(item)
            key(itemId) {
                val active = dragged == itemId
                val name = label(item)
                Row(
                    Modifier.fillMaxWidth().onSizeChanged { rowHeight = it.height }
                        .zIndex(if (active) 1f else 0f)
                        .graphicsLayer { translationY = if (active) offset else 0f }
                        .background(
                            if (active) MaterialTheme.colorScheme.surfaceContainerHighest else MaterialTheme.colorScheme.surfaceContainer,
                            MaterialTheme.shapes.small,
                        )
                        .heightIn(min = 56.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    AppIcon(
                        R.drawable.ic_drag_handle,
                        null,
                        Modifier
                            // Screen readers can't drag; they get the same as actions.
                            .semantics {
                                contentDescription = "$hint: $name"
                                customActions = listOf(
                                    CustomAccessibilityAction(up) { move(item, -1); true },
                                    CustomAccessibilityAction(down) { move(item, 1); true },
                                )
                            }
                            .pointerInput(itemId) {
                                detectDragGestures(
                                    onDragStart = { dragged = itemId; offset = 0f },
                                    onDragEnd = { dragged = null },
                                    onDragCancel = { dragged = null },
                                ) { change, amount ->
                                    change.consume()
                                    offset += amount.y
                                    val at = latest.indexOfFirst { id(it) == itemId }
                                    val step = if (offset > rowHeight / 2) 1 else if (offset < -rowHeight / 2) -1 else 0
                                    if (at >= 0 && at + step in latest.indices && step != 0) {
                                        move(latest[at], step)
                                        offset -= step * rowHeight
                                    }
                                }
                            }
                            .padding(start = 4.dp, end = 12.dp, top = 16.dp, bottom = 16.dp),
                        MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        name,
                        Modifier.weight(1f).padding(end = 8.dp),
                        color = if (checked(item)) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Switch(checked(item), { onToggle(item) }, Modifier.semantics { contentDescription = name })
                }
            }
        }
    }
}
