package app.hussarr.ui.journey

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import app.hussarr.R
import app.hussarr.ui.common.AppIcon
import app.hussarr.ui.common.AppScaffold
import app.hussarr.ui.common.EmptyState
import app.hussarr.ui.common.ErrorBanner
import app.hussarr.ui.common.Loading
import app.hussarr.ui.common.Poster
import app.hussarr.ui.common.SectionHeader
import app.hussarr.ui.common.text
import app.hussarr.ui.theme.StatusColors

@Composable
fun JourneyScreen(target: JourneyTarget, onMenu: () -> Unit, onBack: () -> Unit, onQueue: () -> Unit, onDownloads: () -> Unit, vm: JourneyViewModel = viewModel()) {
    val state by vm.state.collectAsStateWithLifecycle()
    val owner = LocalLifecycleOwner.current
    val close = { vm.close(); onBack() }
    LaunchedEffect(target) { vm.open(target) }
    LaunchedEffect(owner) { owner.repeatOnLifecycle(Lifecycle.State.STARTED) { vm.watch() } }
    BackHandler(onBack = close)
    JourneyContent(state, onMenu, close, vm::refresh, vm::messageShown) { fix ->
        when (fix) {
            StepFix.Queue -> { vm.close(); onQueue() }
            StepFix.Downloads -> { vm.close(); onDownloads() }
            else -> vm.fix(fix)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun JourneyContent(state: JourneyUiState, onMenu: () -> Unit = {}, onBack: () -> Unit = {}, onRefresh: () -> Unit = {}, onMessageShown: () -> Unit = {}, onFix: (StepFix) -> Unit = {}) {
    val journey = state.journey
    val facts = state.facts
    var open by rememberSaveable(state.target) { mutableStateOf<Long?>((state.target as? JourneyTarget.Title)?.episodeId?.takeIf { it > 0 }) }
    AppScaffold(stringResource(R.string.journey), onMenu, onBack = onBack, message = state.message, onMessageShown = onMessageShown) { padding ->
        when {
            journey == null || facts == null -> if (state.error != null) {
                EmptyState(R.drawable.ic_error, stringResource(R.string.load_failed), Modifier.padding(padding), state.error.text(), stringResource(R.string.retry), onRefresh)
            } else {
                Loading(stringResource(R.string.checking), Modifier.padding(padding))
            }
            else -> PullToRefreshBox(state.loading, onRefresh, Modifier.padding(padding).fillMaxSize()) {
                LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    state.error?.let { item("error") { ErrorBanner(it.text()) } }
                    item("head") { Head(facts, journey) }
                    item("steps") {
                        Surface(Modifier.fillMaxWidth(), MaterialTheme.shapes.medium, MaterialTheme.colorScheme.surfaceContainer) { Steps(journey.steps, state.busy, onFix, Modifier.padding(16.dp)) }
                    }
                    if (journey.episodes.isNotEmpty()) {
                        item("episodes") { SectionHeader(stringResource(R.string.episodes_open)) }
                        items(journey.episodes.take(MOST), key = { it.episode.id }) { e ->
                            EpisodeCard(e, e.episode.id == open, { open = if (open == e.episode.id) null else e.episode.id }, state.busy, onFix)
                        }
                        if (journey.episodes.size > MOST) {
                            item("more") { Text(stringResource(R.string.and_more, journey.episodes.size - MOST), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                        }
                    }
                }
            }
        }
    }
}

private const val MOST = 40

/** What it is, and how things stand in one sentence. */
@Composable
private fun Head(facts: JourneyFacts, journey: Journey) {
    val step = journey.decisive
    Row(Modifier.padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Poster(facts.poster, "", Modifier.width(72.dp).aspectRatio(2f / 3f))
        Spacer(Modifier.width(16.dp))
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(facts.title, style = MaterialTheme.typography.titleLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (facts.tv && journey.expected > 0) {
                Text(stringResource(R.string.episodes_ready, journey.ready, journey.expected), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            } else if (facts.year.isNotBlank()) {
                Text(facts.year, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                StandIcon(step?.stand ?: Stand.DONE)
                Spacer(Modifier.width(8.dp))
                Text(verdict(step), style = MaterialTheme.typography.titleSmall)
            }
        }
    }
}

@Composable
private fun verdict(step: Step?): String = when (step?.stand) {
    Stand.STUCK -> stringResource(R.string.verdict_stuck, stringResource(step.stage.label))
    Stand.RUNNING -> stringResource(R.string.verdict_running, stringResource(step.stage.label))
    Stand.WAITING -> step.text.text()
    Stand.UNKNOWN -> stringResource(R.string.verdict_unknown)
    else -> stringResource(R.string.verdict_ready)
}

@Composable
private fun StandIcon(stand: Stand) {
    val (icon, color) = look(stand)
    if (stand == Stand.RUNNING) CircularProgressIndicator(Modifier.padding(2.dp).size(20.dp), strokeWidth = 2.dp) else AppIcon(icon, null, tint = color)
}

@Composable
private fun look(stand: Stand): Pair<Int, Color> = when (stand) {
    Stand.DONE -> R.drawable.ic_check_circle to StatusColors.ok
    Stand.RUNNING -> R.drawable.ic_refresh to MaterialTheme.colorScheme.primary
    Stand.WAITING -> R.drawable.ic_event to StatusColors.warning
    Stand.STUCK -> R.drawable.ic_error to MaterialTheme.colorScheme.error
    Stand.UNKNOWN -> R.drawable.ic_warning to StatusColors.warning
    Stand.LATER -> R.drawable.ic_remove to MaterialTheme.colorScheme.outline
}

/** The same in words, for those who can't see the icons. */
private val Stand.label: Int
    get() = when (this) {
        Stand.DONE -> R.string.stand_done
        Stand.RUNNING -> R.string.stand_running
        Stand.WAITING -> R.string.stand_waiting
        Stand.STUCK -> R.string.stand_stuck
        Stand.UNKNOWN -> R.string.stand_unknown
        Stand.LATER -> R.string.step_later
    }

@Composable
private fun Steps(steps: List<Step>, busy: StepFix?, onFix: (StepFix) -> Unit, modifier: Modifier = Modifier) {
    Column(modifier) {
        steps.forEachIndexed { i, step ->
            val spoken = stringResource(step.stand.label)
            Row(Modifier.height(IntrinsicSize.Min)) {
                // A line leads from one station to the next.
                Column(Modifier.width(24.dp).fillMaxHeight().semantics { contentDescription = spoken }, horizontalAlignment = Alignment.CenterHorizontally) {
                    StandIcon(step.stand)
                    if (i < steps.lastIndex) {
                        Box(Modifier.padding(vertical = 2.dp).width(2.dp).weight(1f).background(if (step.stand == Stand.DONE) StatusColors.ok else MaterialTheme.colorScheme.outlineVariant))
                    }
                }
                Spacer(Modifier.width(16.dp))
                StepText(step, busy, onFix, Modifier.padding(bottom = if (i < steps.lastIndex) 16.dp else 0.dp))
            }
        }
    }
}

@Composable
private fun StepText(step: Step, busy: StepFix?, onFix: (StepFix) -> Unit, modifier: Modifier) {
    val dim = step.stand == Stand.LATER
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
            listOf(stringResource(step.stage.label), step.service).filter { it.isNotBlank() }.joinToString(" · "),
            style = MaterialTheme.typography.titleSmall, color = if (dim) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
        )
        Text(step.text.text(), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 6, overflow = TextOverflow.Ellipsis)
        step.progress?.let { LinearProgressIndicator({ it }, Modifier.fillMaxWidth().padding(vertical = 4.dp), gapSize = 0.dp, drawStopIndicator = {}) }
        step.advice?.let { Text(it.text(), style = MaterialTheme.typography.bodyMedium) }
        step.fix?.let { fix ->
            if (busy == fix) {
                CircularProgressIndicator(Modifier.padding(vertical = 8.dp).size(24.dp), strokeWidth = 2.dp)
            } else {
                TextButton({ onFix(fix) }, enabled = busy == null, contentPadding = PaddingValues(horizontal = 0.dp, vertical = 8.dp)) { Text(stringResource(fix.label)) }
            }
        }
    }
}

private val StepFix.label: Int
    get() = when (this) {
        StepFix.Approve -> R.string.approve
        StepFix.RetryRequest -> R.string.retry
        is StepFix.Monitor -> R.string.start_monitoring
        is StepFix.Search -> R.string.automatic_search
        StepFix.Queue, StepFix.Downloads -> R.string.open_link
        is StepFix.Subtitles -> R.string.fix_subtitles
        is StepFix.Scan -> R.string.fix_scan
    }

@Composable
private fun EpisodeCard(e: EpisodeJourney, open: Boolean, onToggle: () -> Unit, busy: StepFix?, onFix: (StepFix) -> Unit) {
    val step = e.steps.decisive() ?: e.steps.first { it.stand != Stand.DONE }
    Surface(onToggle, Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.medium, color = if (open) MaterialTheme.colorScheme.surfaceContainerHigh else MaterialTheme.colorScheme.surfaceContainer) {
        Column(Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                StandIcon(step.stand)
                Spacer(Modifier.width(16.dp))
                Column(Modifier.weight(1f)) {
                    Text("${e.name}  ${e.episode.title}", style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (!open) {
                        Text(
                            "${stringResource(step.stage.label)}: ${step.text.text()}", style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                AppIcon(if (open) R.drawable.ic_expand_less else R.drawable.ic_expand_more, null)
            }
            if (open) Steps(e.steps, busy, onFix, Modifier.padding(top = 16.dp))
        }
    }
}
