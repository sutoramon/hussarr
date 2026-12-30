package app.hussarr.ui.smarthome

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.hussarr.R
import app.hussarr.data.CardColor
import app.hussarr.data.CardIcon
import app.hussarr.data.CardKind
import app.hussarr.data.CardSize
import app.hussarr.data.HomeCard
import app.hussarr.net.HaEntity
import app.hussarr.ui.common.ActionIcon
import app.hussarr.ui.common.AppIcon
import app.hussarr.ui.common.AppScaffold
import app.hussarr.ui.common.EmptyState
import app.hussarr.ui.common.SwitchRow

/** [page] is where a new card goes. */
data class CardDraft(val card: HomeCard, val page: Int, val isNew: Boolean)

/** Puts a card together, with the result on top. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun CardEditor(draft: CardDraft, data: CardData, onChange: (HomeCard) -> Unit, onSave: () -> Unit, onCancel: () -> Unit) {
    val card = draft.card
    var picking by rememberSaveable { mutableStateOf(false) }
    val all = remember(data.entities) { data.entities.values.toList() }
    if (picking) {
        EntityPicker(card, all, { onChange(it.fitted(data)) }) { picking = false }
        return
    }
    BackHandler(onBack = onCancel)
    AppScaffold(
        stringResource(if (draft.isNew) R.string.new_card else R.string.edit_card), {}, onBack = onCancel,
        actions = { TextButton(onSave, enabled = card.complete) { Text(stringResource(R.string.save)) } },
    ) { padding ->
        Column(
            Modifier.padding(padding).fillMaxSize().imePadding().verticalScroll(rememberScrollState()).padding(start = 16.dp, end = 16.dp, bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Box(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainerLow, MaterialTheme.shapes.large).padding(16.dp), Alignment.Center) {
                CardView(card, data, SmartHomeActions(), Modifier.fillMaxWidth(if (card.size == CardSize.SMALL) 0.55f else 1f), enabled = false)
            }
            Heading(R.string.card_kind)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                CardKind.entries.filter { k -> k != CardKind.ROOM || all.any { it.area.isNotBlank() } }.forEach { k ->
                    // Entities that the new kind can't use are dropped.
                    FilterChip(k == card.kind, { onChange(card.withKind(k, data)) }, { Text(stringResource(k.label)) })
                }
            }
            Text(stringResource(card.kind.hint), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            OutlinedButton({ picking = true }, Modifier.fillMaxWidth()) {
                AppIcon(R.drawable.ic_list, null, Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                val chosen = if (card.kind == CardKind.ROOM) card.room else card.entities.joinToString(", ") { data.entities[it]?.name ?: it }
                Text(chosen.ifBlank { stringResource(if (card.kind == CardKind.ROOM) R.string.choose_room else R.string.choose_entity) }, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            val thermometers = if (card.kind == CardKind.ROOM) thermometers(all.filter { it.area == card.room }) else emptyList()
            if (thermometers.isNotEmpty()) {
                Heading(R.string.room_thermometer)
                Text(stringResource(R.string.room_thermometer_body), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Choice(stringResource(R.string.automatic), "", card.entities.isEmpty(), false) { onChange(card.copy(entities = emptyList())) }
                thermometers.forEach { e -> Choice(e.name, stateText(e), e.id in card.entities, false) { onChange(card.copy(entities = listOf(e.id))) } }
            }
            OutlinedTextField(
                card.title, { onChange(card.copy(title = it.take(40))) }, Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.field_name)) }, singleLine = true,
            )
            Heading(R.string.card_size)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                CardSize.entries.forEach { s ->
                    FilterChip(s == card.size, { onChange(card.copy(size = s)) }, { Text(stringResource(when (s) { CardSize.SMALL -> R.string.size_small; CardSize.WIDE -> R.string.size_wide; CardSize.LARGE -> R.string.size_large })) })
                }
            }
            if (card.kind == CardKind.CHART) {
                Heading(R.string.chart_period)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { Periods(card.hours) { onChange(card.copy(hours = it)) } }
            }
            if (card.kind == CardKind.GAUGE) {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    NumberField(R.string.gauge_min, card.min, Modifier.weight(1f)) { v -> v?.let { onChange(card.copy(min = it)) } }
                    NumberField(R.string.gauge_max, card.max, Modifier.weight(1f)) { v -> v?.let { onChange(card.copy(max = it)) } }
                }
            }
            if (card.kind == CardKind.GAUGE || card.kind == CardKind.VALUE || card.kind == CardKind.CHART) {
                Heading(R.string.red_limits)
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    NumberField(R.string.red_below, card.low, Modifier.weight(1f)) { onChange(card.copy(low = it)) }
                    NumberField(R.string.red_above, card.high, Modifier.weight(1f)) { onChange(card.copy(high = it)) }
                }
            }
            Heading(R.string.card_color)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                CardColor.entries.forEach { c ->
                    val label = stringResource(c.label)
                    Box(
                        Modifier.size(44.dp).clickable { onChange(card.copy(color = c)) }.padding(4.dp).background(c.tone, CircleShape)
                            .then(if (c == card.color) Modifier.border(3.dp, MaterialTheme.colorScheme.onSurface, CircleShape) else Modifier)
                            .semantics { contentDescription = label; selected = c == card.color },
                    )
                }
            }
            Heading(R.string.card_icon)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                CardIcon.entries.forEach { i ->
                    val on = i == card.icon
                    if (i == CardIcon.AUTO) {
                        FilterChip(on, { onChange(card.copy(icon = i)) }, { Text(stringResource(R.string.automatic)) })
                    } else {
                        Surface(
                            { onChange(card.copy(icon = i)) }, Modifier.size(44.dp).semantics { selected = on }, shape = CircleShape,
                            color = if (on) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainer,
                        ) { Box(contentAlignment = Alignment.Center) { AppIcon(i.drawable(null), i.name.lowercase(), Modifier.size(22.dp)) } }
                    }
                }
            }
            SwitchRow(stringResource(R.string.card_on_home), card.onHome, { onChange(card.copy(onHome = it)) }, body = stringResource(R.string.card_on_home_body))
            Button(onSave, Modifier.fillMaxWidth(), enabled = card.complete) { Text(stringResource(R.string.save)) }
        }
    }
}

@Composable
internal fun Periods(hours: Int, onSelect: (Int) -> Unit) {
    listOf(24 to R.string.period_day, 168 to R.string.period_week).forEach { (h, label) -> FilterChip(h == hours, { onSelect(h) }, { Text(stringResource(label)) }) }
}

@Composable
private fun Heading(text: Int) = Text(stringResource(text), style = MaterialTheme.typography.titleSmall)

@Composable
private fun NumberField(label: Int, value: Double?, modifier: Modifier, onChange: (Double?) -> Unit) {
    // Kept as text, or "-" and "1," could not be typed.
    var text by remember { mutableStateOf(value?.let(::formatNumber).orEmpty()) }
    val wrong = text.isNotBlank() && parse(text) == null
    OutlinedTextField(
        text, { text = it; if (it.isBlank() || parse(it) != null) onChange(parse(it)) }, modifier, label = { Text(stringResource(label)) }, singleLine = true, isError = wrong,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Text, autoCorrectEnabled = false),
    )
}

internal fun parse(text: String): Double? = text.trim().filter { it != ' ' && it != '\u00a0' }.replace(',', '.').toDoubleOrNull()?.takeIf { it.isFinite() }

/** Another kind keeps whatever it can use. */
internal fun HomeCard.withKind(new: CardKind, data: CardData): HomeCard {
    val usable = entities.filter { id -> data.entities[id]?.let(new::takes) == true }
    return copy(
        kind = new, entities = if (new == CardKind.ROOM) emptyList() else if (new == CardKind.GROUP) usable else usable.take(1), room = if (new == CardKind.ROOM) room else "",
        size = if (new == CardKind.CHART && size == CardSize.SMALL) CardSize.WIDE else size,
    ).fitted(data)
}

/** Ends of a gauge that suit what it measures. */
internal fun HomeCard.fitted(data: CardData): HomeCard {
    if (kind != CardKind.GAUGE) return this
    val e = data.entities[entities.firstOrNull()] ?: return this
    return when {
        e.deviceClass == "battery" -> copy(min = 0.0, max = 100.0, low = low ?: 20.0)
        e.unit == "%" -> copy(min = 0.0, max = 100.0)
        e.deviceClass == "temperature" -> copy(min = -10.0, max = 40.0)
        else -> copy(min = 0.0, max = listOf(10.0, 100.0, 1000.0, 10_000.0, 100_000.0).firstOrNull { it > (e.number ?: 0.0) } ?: 1_000_000.0)
    }
}

/** All entities that suit the card, with those a person looks for first. */
@Composable
private fun EntityPicker(card: HomeCard, all: List<HaEntity>, onChange: (HomeCard) -> Unit, onClose: () -> Unit) {
    BackHandler(onBack = onClose)
    var text by rememberSaveable { mutableStateOf("") }
    val many = card.kind == CardKind.GROUP
    AppScaffold(
        stringResource(if (card.kind == CardKind.ROOM) R.string.choose_room else R.string.choose_entity), {}, onBack = onClose,
        actions = { if (many) TextButton(onClose) { Text(stringResource(R.string.done)) } },
    ) { padding ->
        if (card.kind == CardKind.ROOM) {
            LazyColumn(Modifier.padding(padding), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(all.map { it.area }.filter { it.isNotBlank() }.distinct().sortedBy { it.lowercase() }) { room ->
                    Choice(room, stringResource(R.string.entity_count, all.count { it.area == room }), room == card.room, false) { onChange(if (room == card.room) card else card.copy(room = room, entities = emptyList())); onClose() }
                }
            }
            return@AppScaffold
        }
        val words = text.trim().lowercase().split(' ').filter { it.isNotEmpty() }
        val shown = all.filter { e -> card.kind.takes(e) && words.all { it in "${e.name} ${e.area} ${e.deviceName} ${e.id}".lowercase() } }
            .sortedWith(compareBy({ it.id !in card.entities }, { it.minor }, { !it.available }, { it.area.isBlank() }, { it.area.lowercase() }, { it.name.lowercase() }))
        Column(Modifier.padding(padding)) {
            OutlinedTextField(
                text, { text = it }, Modifier.fillMaxWidth().padding(horizontal = 16.dp), placeholder = { Text(stringResource(R.string.search_devices)) }, leadingIcon = { AppIcon(R.drawable.ic_search, null) },
                trailingIcon = { if (text.isNotEmpty()) ActionIcon(R.drawable.ic_close, stringResource(R.string.clear), { text = "" }) }, singleLine = true, shape = MaterialTheme.shapes.extraLarge,
            )
            if (shown.isEmpty()) return@Column EmptyState(R.drawable.ic_search, stringResource(R.string.no_matches))
            LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(shown, key = { it.id }) { e ->
                    val on = e.id in card.entities
                    Choice(e.name, listOf(e.area, stateText(e)).filter { it.isNotBlank() }.joinToString(" · "), on, many) {
                        if (many) onChange(card.copy(entities = if (on) card.entities - e.id else card.entities + e.id)) else { onChange(card.copy(entities = listOf(e.id))); onClose() }
                    }
                }
            }
        }
    }
}

@Composable
private fun Choice(title: String, text: String, on: Boolean, many: Boolean, onClick: () -> Unit) {
    Surface(onClick, Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.medium, color = if (on) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainer) {
        Row(Modifier.padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (text.isNotBlank()) Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (many) Checkbox(on, null) else if (on) AppIcon(R.drawable.ic_check, null)
        }
    }
}
