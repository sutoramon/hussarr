package app.hussarr.ui

import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import app.hussarr.R
import app.hussarr.ui.common.EmptyState

@Composable
fun LockScreen(onUnlock: () -> Unit) {
    Surface {
        EmptyState(
            R.drawable.ic_fingerprint,
            stringResource(R.string.locked_title),
            action = stringResource(R.string.unlock),
            onAction = onUnlock,
        )
    }
}
