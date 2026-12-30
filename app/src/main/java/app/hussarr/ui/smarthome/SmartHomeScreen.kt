package app.hussarr.ui.smarthome

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.PrimaryScrollableTabRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import app.hussarr.R
import app.hussarr.data.CardKind
import app.hussarr.data.CardPage
import app.hussarr.data.CardPages
import app.hussarr.data.CardSize
import app.hussarr.data.HomeCard
import app.hussarr.net.HaEntity
import app.hussarr.ui.common.ActionIcon
import app.hussarr.ui.common.AppIcon
import app.hussarr.ui.common.ConfirmDialog
import app.hussarr.ui.common.EmptyState
import app.hussarr.ui.common.ErrorBanner
import app.hussarr.ui.common.PageActions
import app.hussarr.ui.common.PageState
import app.hussarr.ui.common.PollWhileShown
import app.hussarr.ui.common.SectionHeader
import app.hussarr.ui.common.ServerPage
import app.hussarr.ui.common.text
import app.hussarr.ui.everywhere.Hit

data class CardActions(
    val onPages: (CardPages) -> Unit = {},
    val onDraft: (CardDraft?) -> Unit = {},
    val onSaveDraft: () -> Unit = {},
    val onCharts: (Set<Pair<String, Int>>) -> Unit = {},
    val onCloseDetails: () -> Unit = {},
    /** Name of the page and of the card for all lights. */
    val onStartWithRooms: (String, String) -> Unit = { _, _ -> },
)

@Composable
fun SmartHomeScreen(onMenu: () -> Unit, open: Hit.Device? = null, onOpened: () -> Unit = {}, vm: SmartHomeViewModel = viewModel()) {
    val state by vm.state.collectAsStateWithLifecycle()
    LaunchedEffect(open) { open?.let { if (it.server != vm.state.value.server) vm.selectServer(it.server) } }
    val stored by vm.favorites.collectAsStateWithLifecycle()
    val cards by vm.cards.collectAsStateWithLifecycle()
    val view by vm.view.collectAsStateWithLifecycle()
    PollWhileShown(vm, 20)
    val owner = LocalLifecycleOwner.current
    LaunchedEffect(owner) { owner.repeatOnLifecycle(Lifecycle.State.STARTED) { vm.live() } }
    SmartHomeContent(
        state,
        cards[state.server?.id] ?: CardPages(),
        remember(stored, state.server) { vm.favoritesOf(state.server) },
        view,
        SmartHomeActions(
            PageActions(onMenu, vm::selectServer, vm::refresh, vm::messageShown), vm::set, vm::stop, vm::press, vm::setBrightness, vm::setTarget, vm::toggleFavorite, vm::showDetails,
        ),
        CardActions(vm::setPages, vm::setDraft, vm::saveDraft, vm::loadCharts, { vm.showDetails(null) }, vm::startWithRooms),
        find = open?.entity?.name,
        onFound = onOpened,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SmartHomeContent(
    state: PageState<List<HaEntity>>, pages: CardPages, favorites: List<String>, view: SmartHomeView, actions: SmartHomeActions, edit: CardActions,
    find: String? = null, onFound: () -> Unit = {}, startEditing: Boolean = false,
) {
    val entities = state.value.orEmpty()
    val data = remember(entities, view.charts) { CardData(entities, view.charts) }
    if (view.draft != null) {
        val key = view.draft.card.let { c -> c.entities.firstOrNull()?.takeIf { c.kind == CardKind.CHART }?.let { it to c.hours } }
        LaunchedEffect(key) { key?.let { edit.onCharts(setOf(it)) } }
        CardEditor(view.draft, data, { edit.onDraft(view.draft.copy(card = it)) }, edit.onSaveDraft) { edit.onDraft(null) }
        return
    }
    // The last tab has all devices.
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var editing by rememberSaveable { mutableStateOf(startEditing) }
    var text by rememberSaveable { mutableStateOf("") }
    var naming by remember { mutableStateOf<Int?>(null) }
    val shown = tab.coerceIn(0, pages.pages.size)
    val page = pages.pages.getOrNull(shown)
    LaunchedEffect(find) {
        if (find != null) {
            text = find
            tab = Int.MAX_VALUE
        }
        onFound()
    }
    val here = actions.copy(onRoom = { text = it; tab = Int.MAX_VALUE })
    var all by rememberSaveable { mutableStateOf(false) }
    ServerPage(
        stringResource(R.string.nav_smart_home), state, actions.page,
        buttons = {
            if (state.value == null) return@ServerPage
            if (page == null) {
                ActionIcon(if (all) R.drawable.ic_visibility_off else R.drawable.ic_visibility, stringResource(if (all) R.string.hide_details else R.string.show_details), { all = !all })
            } else {
                ActionIcon(if (editing) R.drawable.ic_check else R.drawable.ic_edit, stringResource(if (editing) R.string.done else R.string.arrange), { editing = !editing })
                PageMenu(pages, shown, edit.onPages, { tab = it }) { naming = shown }
            }
        },
        floatingActionButton = {
            if (page?.cards?.isNotEmpty() == true && state.value != null) {
                FloatingActionButton({ edit.onDraft(CardDraft(HomeCard(), shown, true)) }) { AppIcon(R.drawable.ic_add, stringResource(R.string.add_card)) }
            }
        },
    ) { list ->
        Column {
            if (pages.pages.isNotEmpty()) {
                PrimaryScrollableTabRow(shown, Modifier.fillMaxWidth(), edgePadding = 8.dp, divider = {}) {
                    pages.pages.forEachIndexed { i, p -> Tab(i == shown, { tab = i }, text = { Text(p.name, maxLines = 1) }) }
                    Tab(page == null, { tab = Int.MAX_VALUE }, text = { Text(stringResource(R.string.devices_tab), maxLines = 1) })
                    Tab(false, { naming = -1 }, icon = { AppIcon(R.drawable.ic_add, stringResource(R.string.add_page)) })
                }
            }
            if (page == null) {
                DeviceList(list, state, favorites, here, text, { text = it }, all, pages.pages.isEmpty(), { naming = -1 }, edit)
            } else {
                Cards(page, shown, pages, data, state, here, edit, editing)
            }
        }
    }
    naming?.let { index ->
        NameDialog(pages.pages.getOrNull(index)?.name.orEmpty(), index < 0, { naming = null }) { name ->
            naming = null
            if (index < 0) {
                edit.onPages(CardPages(pages.pages + CardPage(name)))
                tab = pages.pages.size
            } else {
                edit.onPages(pages.page(index) { it.copy(name = name) })
            }
        }
    }
    val details = view.details?.let { data.entities[it] }
    if (details != null) {
        ModalBottomSheet(edit.onCloseDetails) { EntityDetails(details, details.id in favorites, view.charts, edit.onCharts) { actions.onFavorite(details) } }
    }
}

@Composable
private fun Cards(page: CardPage, index: Int, pages: CardPages, data: CardData, state: PageState<List<HaEntity>>, actions: SmartHomeActions, edit: CardActions, editing: Boolean) {
    val charts = page.cards.filter { it.kind == CardKind.CHART }.mapNotNull { c -> c.entities.firstOrNull()?.let { it to c.hours } }.toSet()
    // With every load of the page; what is recent enough is not asked for again.
    LaunchedEffect(charts, state.value) { edit.onCharts(charts) }
    if (page.cards.isEmpty()) {
        return EmptyState(R.drawable.ic_grid, stringResource(R.string.empty_page), body = stringResource(R.string.empty_page_body), action = stringResource(R.string.add_card), onAction = { edit.onDraft(CardDraft(HomeCard(), index, true)) })
    }
    LazyVerticalGrid(
        GridCells.Adaptive(150.dp), Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 96.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        state.error?.let { item(span = { GridItemSpan(maxLineSpan) }) { ErrorBanner(it.text()) } }
        items(page.cards, key = { it.id }, span = { GridItemSpan(if (it.size == CardSize.SMALL) 1 else minOf(2, maxLineSpan)) }) { card ->
            Column(Modifier.animateItem()) {
                CardView(card, data, actions, busy = state.busy, enabled = !editing)
                if (editing) CardTools(card, index, page, pages, edit)
            }
        }
    }
}

/** Below a card while the page is being arranged. */
@Composable
private fun CardTools(card: HomeCard, index: Int, page: CardPage, pages: CardPages, edit: CardActions) {
    Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
        ActionIcon(R.drawable.ic_arrow_back, stringResource(R.string.card_earlier), { edit.onPages(pages.move(card.id, -1)) })
        ActionIcon(R.drawable.ic_edit, stringResource(R.string.edit_card), { edit.onDraft(CardDraft(card, index, false)) })
        Box {
            var open by remember { mutableStateOf(false) }
            ActionIcon(R.drawable.ic_more_vert, stringResource(R.string.more), { open = true })
            DropdownMenu(open, { open = false }) {
                if (page.cards.last() != card) DropdownMenuItem({ Text(stringResource(R.string.card_later)) }, { open = false; edit.onPages(pages.move(card.id, 1)) })
                pages.pages.forEachIndexed { i, p -> if (i != index) DropdownMenuItem({ Text(stringResource(R.string.card_to_page, p.name)) }, { open = false; edit.onPages(pages.send(card.id, i)) }) }
                DropdownMenuItem({ Text(stringResource(R.string.delete)) }, { open = false; edit.onPages(pages.remove(card.id)) })
            }
        }
    }
}

@Composable
private fun PageMenu(pages: CardPages, index: Int, onPages: (CardPages) -> Unit, onTab: (Int) -> Unit, onRename: () -> Unit) {
    var open by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf(false) }
    Box {
        ActionIcon(R.drawable.ic_more_vert, stringResource(R.string.more), { open = true })
        DropdownMenu(open, { open = false }) {
            DropdownMenuItem({ Text(stringResource(R.string.rename_page)) }, { open = false; onRename() })
            if (index > 0) DropdownMenuItem({ Text(stringResource(R.string.page_left)) }, { open = false; onPages(pages.movePage(index, -1)); onTab(index - 1) })
            if (index < pages.pages.lastIndex) DropdownMenuItem({ Text(stringResource(R.string.page_right)) }, { open = false; onPages(pages.movePage(index, 1)); onTab(index + 1) })
            DropdownMenuItem({ Text(stringResource(R.string.delete_page)) }, { open = false; deleting = true })
        }
    }
    if (deleting) {
        ConfirmDialog(stringResource(R.string.delete_page_title), stringResource(R.string.delete_page_body), stringResource(R.string.delete), { deleting = false }) {
            onPages(CardPages(pages.pages.filterIndexed { i, _ -> i != index }))
        }
    }
}

@Composable
private fun NameDialog(old: String, new: Boolean, onDismiss: () -> Unit, onSave: (String) -> Unit) {
    var name by rememberSaveable { mutableStateOf(old) }
    AlertDialog(
        onDismiss,
        { TextButton({ onSave(name.trim()) }, enabled = name.isNotBlank()) { Text(stringResource(R.string.save)) } },
        dismissButton = { TextButton(onDismiss) { Text(stringResource(R.string.cancel)) } },
        title = { Text(stringResource(if (new) R.string.add_page else R.string.rename_page)) },
        text = { OutlinedTextField(name, { name = it.take(24) }, Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.page_name)) }, singleLine = true) },
    )
}

@Composable
private fun DeviceList(
    entities: List<HaEntity>, state: PageState<List<HaEntity>>, favorites: List<String>, actions: SmartHomeActions, text: String, onText: (String) -> Unit,
    all: Boolean, first: Boolean, onAddPage: () -> Unit, edit: CardActions,
) {
    var chosen by rememberSaveable { mutableStateOf(HaGroup.ALL) }
    val grouped = chosen == HaGroup.ALL && text.isBlank() && !all
    val byDevice = remember(entities, grouped) { if (grouped) devices(entities) else emptyList() }
    val flat = remember(entities, chosen, text, favorites, all, grouped) { if (grouped) emptyList() else pick(entities, chosen, text, favorites, all) }
    val side = Modifier.padding(horizontal = 16.dp)
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(top = 8.dp, bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item("head") {
            Column {
                OutlinedTextField(
                    text, onText, side.fillMaxWidth(), placeholder = { Text(stringResource(R.string.search_devices)) }, leadingIcon = { AppIcon(R.drawable.ic_search, null) },
                    trailingIcon = { if (text.isNotEmpty()) ActionIcon(R.drawable.ic_close, stringResource(R.string.clear), { onText("") }) }, singleLine = true, shape = MaterialTheme.shapes.extraLarge,
                )
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    // Only what there is.
                    HaGroup.entries.filter { g -> g.domains.isEmpty() || entities.any { it.domain in g.domains && (all || !it.minor) } }.forEach { g ->
                        FilterChip(g == chosen && text.isBlank(), { chosen = g; onText("") }, { Text(stringResource(g.label)) })
                    }
                }
            }
        }
        state.error?.let { item { ErrorBanner(it.text(), side) } }
        if (first && text.isBlank()) item("start") { StartCard(entities.any { it.area.isNotBlank() }, onAddPage, edit, side) }
        if (byDevice.isEmpty() && flat.isEmpty()) {
            item("empty") {
                val none = chosen == HaGroup.FAVORITES && text.isBlank()
                EmptyState(
                    if (none) R.drawable.ic_star else R.drawable.ic_lightbulb, stringResource(if (none) R.string.no_favorites else R.string.no_matches), Modifier.height(280.dp),
                    stringResource(R.string.no_favorites_body).takeIf { none },
                )
            }
        }
        val named = byDevice.size > 1 || byDevice.firstOrNull()?.first?.isNotBlank() == true
        byDevice.forEach { (area, list) ->
            if (named) item("area-$area") { SectionHeader(area.ifBlank { stringResource(R.string.no_room) }, side) }
            items(list, key = { "device-${it.area}-${it.key}" }) { DeviceCard(it, favorites, state.busy, actions, side) }
        }
        flat.forEach { (area, list) ->
            if (area != null) item("area-$area") { SectionHeader(area.ifBlank { stringResource(R.string.no_room) }, side) }
            items(list, key = { it.id }) { e -> EntityCard(e, e.id in favorites, e.id in state.busy, actions, side) }
        }
    }
}

/** Shown until there is a page of cards. */
@Composable
private fun StartCard(rooms: Boolean, onAddPage: () -> Unit, edit: CardActions, modifier: Modifier) {
    Surface(modifier.fillMaxWidth(), MaterialTheme.shapes.large, MaterialTheme.colorScheme.primaryContainer) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(R.string.make_page), style = MaterialTheme.typography.titleMedium)
            Text(stringResource(R.string.make_page_body), style = MaterialTheme.typography.bodyMedium)
            Row(verticalAlignment = Alignment.CenterVertically) {
                val page = stringResource(R.string.my_home)
                val lights = stringResource(R.string.all_lights)
                if (rooms) Button({ edit.onStartWithRooms(page, lights) }) { Text(stringResource(R.string.from_my_rooms)) }
                Spacer(Modifier.padding(4.dp))
                TextButton(onAddPage) { Text(stringResource(R.string.empty_start)) }
            }
        }
    }
}
