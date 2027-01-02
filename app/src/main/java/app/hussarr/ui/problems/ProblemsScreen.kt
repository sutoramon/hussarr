package app.hussarr.ui.problems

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
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import app.hussarr.R
import app.hussarr.data.ServerConfig
import app.hussarr.ui.Destination
import app.hussarr.ui.common.ActionIcon
import app.hussarr.ui.common.AppIcon
import app.hussarr.ui.common.AppScaffold
import app.hussarr.ui.common.EmptyState
import app.hussarr.ui.common.UiText
import app.hussarr.ui.common.formatAgo
import app.hussarr.ui.common.text
import app.hussarr.ui.dashboard.DashboardViewModel
import app.hussarr.ui.journey.JourneyTarget
import app.hussarr.ui.settings.DiagnosisScreen
import app.hussarr.ui.theme.StatusColors

/** Where a fix leads, when it is not done on the spot. */
data class FixTargets(val onOpen: (Destination) -> Unit = {}, val onQueue: () -> Unit = {}, val onEdit: (ServerConfig) -> Unit = {}, val onFollow: (JourneyTarget) -> Unit = {})

/** Does what a button of a problem says; the same on the home page and on the page of problems. */
@Composable
fun fixer(vm: DashboardViewModel, targets: FixTargets, onDiagnose: () -> Unit): (SeenProblem, Fix) -> Unit {
    val uris = LocalUriHandler.current
    return { seen, fix ->
        when (fix) {
            is Fix.Open -> targets.onOpen(fix.page)
            Fix.Queue -> targets.onQueue()
            is Fix.Follow -> targets.onFollow(fix.target)
            is Fix.EditServer -> targets.onEdit(fix.server)
            is Fix.Help -> runCatching { uris.openUri(fix.url) }
            Fix.Diagnose -> onDiagnose()
            Fix.Retry -> vm.refresh()
            is Fix.StartContainer, is Fix.Archive -> vm.fix(seen.problem, fix)
        }
    }
}

@Composable
fun ProblemsScreen(onMenu: () -> Unit, targets: FixTargets, vm: DashboardViewModel = viewModel()) {
    val state by vm.state.collectAsStateWithLifecycle()
    val problems by vm.problems.collectAsStateWithLifecycle()
    var diagnosing by rememberSaveable { mutableStateOf(false) }
    val owner = LocalLifecycleOwner.current
    LaunchedEffect(owner) { owner.repeatOnLifecycle(Lifecycle.State.STARTED) { vm.watch() } }
    val fix = fixer(vm, targets) { diagnosing = true }
    if (diagnosing) {
        DiagnosisScreen({ diagnosing = false })
    } else {
        ProblemsContent(problems, onMenu, state.refreshing, vm::refresh, state.message, vm::messageShown, fix, vm::hide)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProblemsContent(
    state: ProblemsUiState,
    onMenu: () -> Unit,
    refreshing: Boolean = false,
    onRefresh: () -> Unit = {},
    message: UiText? = null,
    onMessageShown: () -> Unit = {},
    onFix: (SeenProblem, Fix) -> Unit = { _, _ -> },
    /** Until when; null to show it again. */
    onHide: (SeenProblem, Long?) -> Unit = { _, _ -> },
) {
    var showHidden by rememberSaveable { mutableStateOf(false) }
    AppScaffold(stringResource(R.string.nav_problems), onMenu, message = message, onMessageShown = onMessageShown) { padding ->
        PullToRefreshBox(refreshing, onRefresh, Modifier.padding(padding).fillMaxSize()) {
            LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (state.open.isEmpty()) {
                    item("none") {
                        if (state.checking) {
                            EmptyState(R.drawable.ic_search, stringResource(R.string.checking), Modifier.fillParentMaxHeight(0.7f))
                        } else {
                            EmptyState(
                                R.drawable.ic_check_circle, stringResource(R.string.all_fine), Modifier.fillParentMaxHeight(0.7f),
                                if (state.checked > 0) pluralStringResource(R.plurals.all_fine_body, state.checked, state.checked) else "",
                            )
                        }
                    }
                }
                items(state.open, key = { it.problem.key }) { ProblemCard(it, it.problem.key in state.busy, { fix -> onFix(it, fix) }) { until -> onHide(it, until) } }
                if (state.hidden.isNotEmpty()) {
                    item("hidden") {
                        TextButton({ showHidden = !showHidden }) {
                            Text(pluralStringResource(if (showHidden) R.plurals.hidden_problems_close else R.plurals.hidden_problems, state.hidden.size, state.hidden.size))
                        }
                    }
                    if (showHidden) items(state.hidden, key = { it.problem.key }) { ProblemCard(it, it.problem.key in state.busy, { fix -> onFix(it, fix) }) { until -> onHide(it, until) } }
                }
            }
        }
    }
}

@Composable
private fun LevelIcon(serious: Boolean) =
    AppIcon(if (serious) R.drawable.ic_error else R.drawable.ic_warning, null, tint = if (serious) MaterialTheme.colorScheme.error else StatusColors.warning)

@Composable
private fun ProblemCard(seen: SeenProblem, busy: Boolean, onFix: (Fix) -> Unit, onHide: (Long?) -> Unit) {
    val p = seen.problem
    Surface(Modifier.fillMaxWidth(), MaterialTheme.shapes.medium, MaterialTheme.colorScheme.surfaceContainer) {
        Column(Modifier.padding(start = 16.dp, top = 4.dp, bottom = 4.dp, end = 4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                LevelIcon(p.serious)
                Spacer(Modifier.width(12.dp))
                Text(p.title.text(), Modifier.weight(1f).padding(vertical = 8.dp), style = MaterialTheme.typography.titleSmall)
                Hide(seen, onHide)
            }
            Column(Modifier.padding(end = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                p.detail?.let { Text(it.text(), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 6, overflow = TextOverflow.Ellipsis) }
                p.advice?.let { Text(it.text(), style = MaterialTheme.typography.bodyMedium) }
                Text(
                    if (seen.hiddenUntil == null || seen.hiddenUntil == Long.MAX_VALUE) stringResource(R.string.noticed, formatAgo(seen.since))
                    else stringResource(R.string.hidden_until, formatAgo(seen.hiddenUntil)),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Fixes(p.fixes, busy, onFix)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Fixes(fixes: List<Fix>, busy: Boolean, onFix: (Fix) -> Unit) {
    if (busy) {
        Box(Modifier.padding(12.dp)) { CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp) }
    } else {
        FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) { fixes.forEach { f -> TextButton({ onFix(f) }) { Text(stringResource(f.label)) } } }
    }
}

private val Fix.label: Int
    get() = when (this) {
        is Fix.Open, Fix.Queue -> R.string.open_link
        is Fix.Follow -> R.string.journey
        is Fix.EditServer -> R.string.fix_settings
        is Fix.StartContainer -> R.string.fix_start
        is Fix.Archive -> R.string.fix_archive
        is Fix.Help -> R.string.fix_help
        Fix.Diagnose -> R.string.check_connection
        Fix.Retry -> R.string.retry
    }

@Composable
private fun Hide(seen: SeenProblem, onHide: (Long?) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        ActionIcon(R.drawable.ic_more_vert, stringResource(R.string.more), { open = true })
        DropdownMenu(open, { open = false }) {
            @Composable
            fun choice(label: Int, until: Long?) = DropdownMenuItem({ Text(stringResource(label)) }, { open = false; onHide(until) })
            if (seen.hiddenUntil != null) {
                choice(R.string.hide_undo, null)
            } else {
                val now = System.currentTimeMillis()
                choice(R.string.hide_day, now + DAY)
                choice(R.string.hide_week, now + 7 * DAY)
                choice(R.string.hide_solved, Long.MAX_VALUE)
            }
        }
    }
}

private const val DAY = 86_400_000L
private const val MOST = 3

/** On top of the home page: whether there is anything to do, and if so, what. */
@Composable
fun ProblemSummary(state: ProblemsUiState, onOpen: () -> Unit, onFix: (SeenProblem, Fix) -> Unit) {
    val open = state.open
    if (open.isEmpty()) {
        Surface(onOpen, Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.surfaceContainer) {
            Row(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                if (state.checking) {
                    CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                } else {
                    AppIcon(R.drawable.ic_check_circle, null, tint = StatusColors.ok)
                }
                Spacer(Modifier.width(12.dp))
                Text(stringResource(if (state.checking) R.string.checking else R.string.all_fine), Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
                if (state.hidden.isNotEmpty() && !state.checking) {
                    Text(pluralStringResource(R.plurals.hidden_count, state.hidden.size, state.hidden.size), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        return
    }
    val serious = open.any { it.problem.serious }
    Surface(
        onOpen, Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.medium,
        color = if (serious) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.surfaceContainerHigh,
    ) {
        Column(Modifier.padding(start = 16.dp, top = 14.dp, end = 16.dp, bottom = if (open.size == 1) 4.dp else 14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row {
                Text(pluralStringResource(R.plurals.things_to_see, open.size, open.size), Modifier.weight(1f), style = MaterialTheme.typography.labelLarge)
                Text(stringResource(R.string.details), style = MaterialTheme.typography.labelLarge)
            }
            open.take(MOST).forEach { seen ->
                Row {
                    LevelIcon(seen.problem.serious)
                    Spacer(Modifier.width(12.dp))
                    Column {
                        Text(seen.problem.title.text(), style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        // With one problem there is room for what to do about it.
                        val more = if (open.size == 1) listOfNotNull(seen.problem.detail, seen.problem.advice) else listOfNotNull(seen.problem.detail)
                        more.forEach { Text(it.text(), style = MaterialTheme.typography.bodySmall, maxLines = if (open.size == 1) 4 else 2, overflow = TextOverflow.Ellipsis) }
                    }
                }
            }
            if (open.size > MOST) Text(stringResource(R.string.and_more, open.size - MOST), style = MaterialTheme.typography.bodySmall)
            open.singleOrNull()?.let { seen -> Fixes(seen.problem.fixes, seen.problem.key in state.busy) { onFix(seen, it) } }
        }
    }
}
