package app.hussarr.ui.common

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.hussarr.R
import app.hussarr.net.PlayingSession

/** What is being watched; the buttons are there only if the server offers them. */
@Composable
fun NowPlaying(sessions: List<PlayingSession>, onControl: (PlayingSession, Boolean) -> Unit) {
    var stopping by remember { mutableStateOf<PlayingSession?>(null) }
    stopping?.let { s ->
        ConfirmDialog(
            stringResource(R.string.stop_playing_title), listOf(s.title, s.user, s.device).filter { it.isNotBlank() }.joinToString(" · "), stringResource(R.string.stop),
            { stopping = null },
        ) { onControl(s, true) }
    }
    Column {
        SectionHeader(stringResource(R.string.now_playing))
        Group {
            sessions.forEachIndexed { i, s ->
                if (i > 0) GroupDivider()
                Row(Modifier.padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    AppIcon(
                        if (s.paused) R.drawable.ic_pause else R.drawable.ic_play_arrow,
                        stringResource(if (s.paused) R.string.paused else R.string.now_playing),
                        tint = MaterialTheme.colorScheme.primary,
                    )
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(s.title, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(
                            listOf(s.detail, s.user, s.device).filter { it.isNotBlank() }.joinToString(" · "),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        LinearProgressIndicator({ s.progress }, Modifier.fillMaxWidth().padding(top = 8.dp), drawStopIndicator = {})
                    }
                    if (s.controllable && s.pausable) {
                        ActionIcon(
                            if (s.paused) R.drawable.ic_play_arrow else R.drawable.ic_pause,
                            stringResource(if (s.paused) R.string.resume_playing else R.string.pause_playing),
                            { onControl(s, false) },
                        )
                    }
                    if (s.controllable) ActionIcon(R.drawable.ic_close, stringResource(R.string.stop_playing), { stopping = s })
                }
            }
        }
    }
}

@Composable
fun Group(content: @Composable () -> Unit) {
    Card(colors = CardDefaults.cardColors(MaterialTheme.colorScheme.surfaceContainer)) {
        Column(Modifier.fillMaxWidth().padding(vertical = 4.dp)) { content() }
    }
}

@Composable
fun GroupDivider() =
    HorizontalDivider(Modifier.padding(horizontal = 16.dp), color = MaterialTheme.colorScheme.outlineVariant)
