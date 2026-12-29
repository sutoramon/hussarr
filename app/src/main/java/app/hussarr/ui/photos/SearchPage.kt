package app.hussarr.ui.photos

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.DateRangePicker
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.rememberDateRangePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.hussarr.R
import app.hussarr.data.AppSettings
import app.hussarr.data.ServerConfig
import app.hussarr.net.PhotoFilter
import app.hussarr.net.TextMatch
import app.hussarr.ui.common.AppIcon
import app.hussarr.ui.common.AppScaffold
import app.hussarr.ui.common.EmptyState
import app.hussarr.ui.common.formatCount
import app.hussarr.ui.common.formatDate
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SearchPage(
    server: ServerConfig,
    state: PhotosUiState,
    results: Timeline,
    filter: PhotoFilter,
    settings: AppSettings,
    list: LazyListState,
    actions: PhotosActions,
) {
    BackHandler(onBack = actions.onClose)
    AppScaffold(
        // Usually opened from the page of people, where it stands for "photos of …".
        filter.person?.name?.ifBlank { null } ?: stringResource(R.string.search),
        {},
        onBack = actions.onClose,
        actions = {
            if (!filter.isEmpty) TextButton({ actions.onSearch(PhotoFilter()) }) { Text(stringResource(R.string.clear)) }
            LayoutMenu(settings, actions.onChangeSettings)
        },
    ) { padding ->
        Column(Modifier.padding(padding)) {
            SearchField(filter, actions.onSearch)
            FilterChips(filter, state, actions.onSearch)
            val count = results.matches
            if (count != null && !filter.isEmpty) {
                Text(
                    pluralStringResource(R.plurals.matches, count, formatCount(count)),
                    Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (filter.isEmpty) {
                EmptyState(R.drawable.ic_search, stringResource(R.string.search_photos), body = stringResource(R.string.search_photos_hint))
            } else {
                PullToRefreshBox(state.refreshing, actions.onRefresh, Modifier.fillMaxSize()) {
                    PhotoList(server, results, settings, list, actions)
                }
            }
        }
    }
}

@Composable
private fun SearchField(filter: PhotoFilter, onChange: (PhotoFilter) -> Unit) {
    val focus = LocalFocusManager.current
    OutlinedTextField(
        filter.text,
        { onChange(filter.copy(text = it)) },
        Modifier.fillMaxWidth().padding(horizontal = 16.dp),
        placeholder = {
            Text(
                stringResource(
                    when (filter.match) {
                        TextMatch.CONTENT -> R.string.match_content_example
                        TextMatch.FILE_NAME -> R.string.match_file_name_example
                        TextMatch.DESCRIPTION -> R.string.match_description_example
                        TextMatch.TEXT_IN_PHOTO -> R.string.match_text_example
                    },
                ),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        },
        leadingIcon = { AppIcon(R.drawable.ic_search, null) },
        trailingIcon = {
            if (filter.text.isNotEmpty()) {
                IconButton({ onChange(filter.copy(text = "")) }) { AppIcon(R.drawable.ic_close, stringResource(R.string.clear)) }
            }
        },
        singleLine = true,
        shape = MaterialTheme.shapes.extraLarge,
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions(onSearch = { focus.clearFocus() }),
    )
}

@Composable
private fun FilterChips(filter: PhotoFilter, state: PhotosUiState, onChange: (PhotoFilter) -> Unit) {
    val choices = state.choices
    val any = stringResource(R.string.any)
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        val matches = TextMatch.entries.associateWith {
            stringResource(
                when (it) {
                    TextMatch.CONTENT -> R.string.match_content
                    TextMatch.FILE_NAME -> R.string.match_file_name
                    TextMatch.DESCRIPTION -> R.string.description
                    TextMatch.TEXT_IN_PHOTO -> R.string.job_ocr
                },
            )
        }
        MenuChip(matches.getValue(filter.match), filter.text.isNotBlank()) { close ->
            matches.forEach { (match, label) -> CheckItem(label, match == filter.match) { close(); onChange(filter.copy(match = match)) } }
        }
        val kinds = listOf(null to any, false to stringResource(R.string.photos), true to stringResource(R.string.videos))
        MenuChip(if (filter.videos == null) stringResource(R.string.type) else kinds.first { it.first == filter.videos }.second, filter.videos != null) { close ->
            kinds.forEach { (value, label) -> CheckItem(label, value == filter.videos) { close(); onChange(filter.copy(videos = value)) } }
        }
        FilterChip(filter.favorites, { onChange(filter.copy(favorites = !filter.favorites)) }, { Text(stringResource(R.string.favorites)) })
        PeriodChip(filter, state.timeline.months.orEmpty().map { it.date.year }.distinct(), onChange)
        // Someone chosen on the people page may have no name.
        if (choices.people.isNotEmpty() || filter.person != null) {
            val label = filter.person?.name?.ifBlank { stringResource(R.string.unnamed_person) } ?: stringResource(R.string.person)
            MenuChip(label, filter.person != null) { close ->
                CheckItem(any, filter.person == null) { close(); onChange(filter.copy(person = null)) }
                choices.people.forEach { p -> CheckItem(p.name, p.id == filter.person?.id) { close(); onChange(filter.copy(person = p)) } }
            }
        }
        ValueChip(R.string.country, filter.country, choices.countries) { onChange(filter.copy(country = it, city = null)) }
        if (filter.country != null) ValueChip(R.string.city, filter.city, choices.cities) { onChange(filter.copy(city = it)) }
        ValueChip(R.string.camera, filter.camera, choices.cameras) { onChange(filter.copy(camera = it)) }
        FilterChip(filter.notInAlbum, { onChange(filter.copy(notInAlbum = !filter.notInAlbum)) }, { Text(stringResource(R.string.not_in_album)) })
    }
}

/** Hidden while the library has nothing to choose from. */
@Composable
private fun ValueChip(label: Int, value: String?, values: List<String>, onSelect: (String?) -> Unit) {
    if (values.isEmpty() && value == null) return
    MenuChip(value ?: stringResource(label), value != null) { close ->
        CheckItem(stringResource(R.string.any), value == null) { close(); onSelect(null) }
        values.forEach { v -> CheckItem(v, v == value) { close(); onSelect(v) } }
    }
}

@Composable
private fun MenuChip(label: String, selected: Boolean, items: @Composable (close: () -> Unit) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        FilterChip(
            selected,
            { open = true },
            { Text(label, maxLines = 1) },
            trailingIcon = { AppIcon(R.drawable.ic_expand_more, null, Modifier.size(18.dp)) },
        )
        DropdownMenu(open, { open = false }, Modifier.heightIn(max = 420.dp)) { items { open = false } }
    }
}

@Composable
private fun PeriodChip(filter: PhotoFilter, years: List<Int>, onChange: (PhotoFilter) -> Unit) {
    var custom by rememberSaveable { mutableStateOf(false) }
    val today = LocalDate.now()
    val monthAgo = today.minusDays(30)
    fun year(y: Int) = LocalDate.of(y, 1, 1) to LocalDate.of(y, 12, 31)
    val from = filter.from
    val to = filter.to
    val label = when {
        from == null && to == null -> stringResource(R.string.period)
        from == monthAgo && to == null -> stringResource(R.string.last_30_days)
        from != null && to != null && from to to == year(from.year) -> "${from.year}"
        else -> "${from?.let(::formatDate).orEmpty()} – ${to?.let(::formatDate).orEmpty()}".trim()
    }
    MenuChip(label, from != null || to != null) { close ->
        fun choose(first: LocalDate?, last: LocalDate?) {
            close()
            onChange(filter.copy(from = first, to = last))
        }
        CheckItem(stringResource(R.string.any), from == null && to == null) { choose(null, null) }
        CheckItem(stringResource(R.string.last_30_days), from == monthAgo && to == null) { choose(monthAgo, null) }
        DropdownMenuItem({ Text(stringResource(R.string.custom_period)) }, { close(); custom = true })
        years.forEach { y -> CheckItem("$y", from to to == year(y)) { choose(year(y).first, year(y).second) } }
    }
    if (custom) {
        PeriodDialog(from, to, { custom = false }) { first, last ->
            custom = false
            onChange(filter.copy(from = first, to = last))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PeriodDialog(from: LocalDate?, to: LocalDate?, onDismiss: () -> Unit, onSelect: (LocalDate, LocalDate) -> Unit) {
    // The picker counts days in UTC.
    fun LocalDate.millis() = atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
    fun Long.day() = Instant.ofEpochMilli(this).atZone(ZoneOffset.UTC).toLocalDate()
    val picker = rememberDateRangePickerState(from?.millis(), to?.millis())
    val first = picker.selectedStartDateMillis
    DatePickerDialog(
        onDismiss,
        // One tapped day is a period, too.
        { TextButton({ onSelect(first!!.day(), (picker.selectedEndDateMillis ?: first).day()) }, enabled = first != null) { Text(stringResource(R.string.show)) } },
        dismissButton = { TextButton(onDismiss) { Text(stringResource(R.string.cancel)) } },
    ) {
        DateRangePicker(picker, Modifier.weight(1f), title = null)
    }
}
