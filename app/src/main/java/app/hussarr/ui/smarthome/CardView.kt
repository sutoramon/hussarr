package app.hussarr.ui.smarthome

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.hussarr.R
import app.hussarr.data.CardKind
import app.hussarr.data.CardSize
import app.hussarr.data.HomeCard
import app.hussarr.net.HaControl
import app.hussarr.net.HaEntity
import app.hussarr.net.HaPoint
import app.hussarr.ui.common.AppIcon
import app.hussarr.ui.common.ConfirmDialog
import kotlin.math.roundToInt

/** What the cards show, however it was loaded. [charts] go by entity and hours. */
data class CardData(val entities: Map<String, HaEntity> = emptyMap(), val charts: Map<Pair<String, Int>, List<HaPoint>> = emptyMap()) {
    constructor(list: List<HaEntity>, charts: Map<Pair<String, Int>, List<HaPoint>> = emptyMap()) : this(list.associateBy { it.id }, charts)
}

internal val CARD_HEIGHT = 128.dp

@Composable
fun CardView(card: HomeCard, data: CardData, actions: SmartHomeActions, modifier: Modifier = Modifier, busy: Set<String> = emptySet(), enabled: Boolean = true) {
    val members = card.entities.mapNotNull { data.entities[it] }
    val e = members.firstOrNull()
    val tone = card.color.tone
    var asking by remember { mutableStateOf(false) }
    val room = if (card.kind == CardKind.ROOM) data.entities.values.filter { it.area == card.room } else emptyList()
    val on = when (card.kind) {
        CardKind.BUTTON -> e?.isOn == true
        CardKind.GROUP -> members.any { it.isOn }
        CardKind.ROOM -> room.any { it.domain == "light" && it.isOn }
        else -> false
    }
    val tap: (() -> Unit)? = when {
        !enabled -> null
        card.kind == CardKind.ROOM -> ({ actions.onRoom(card.room) })
        e == null -> null
        card.kind == CardKind.GROUP -> ({ members.filter { it.available && it.isOn == on }.forEach { actions.onSet(it, !on) } })
        card.kind != CardKind.BUTTON -> ({ actions.onDetails(e) })
        e.state == "unavailable" || e.id in busy -> null
        e.control == HaControl.PRESS -> ({ actions.onPress(e) })
        e.isEntrance && !e.isOn -> ({ asking = true })
        else -> ({ actions.onSet(e, !e.isOn) })
    }
    val title = card.title.ifBlank { if (card.kind == CardKind.ROOM) card.room else if (card.kind == CardKind.GROUP) stringResource(R.string.card_group) else e?.label.orEmpty() }
    Surface(
        modifier.fillMaxWidth().heightIn(min = if (card.size == CardSize.LARGE) CARD_HEIGHT * 2 + 12.dp else CARD_HEIGHT)
            .then(if (tap != null) Modifier.clickable(onClick = tap) else Modifier),
        MaterialTheme.shapes.large,
        // Things that are on stand out without reading.
        if (on && card.kind != CardKind.ROOM) tone.copy(alpha = 0.22f) else MaterialTheme.colorScheme.surfaceContainer,
    ) {
        when {
            card.kind != CardKind.ROOM && e == null -> Missing(title.ifBlank { stringResource(card.kind.label) }, stringResource(if (card.entities.isEmpty()) R.string.choose_entity else R.string.entity_missing))
            card.kind == CardKind.BUTTON -> ButtonCard(card, e!!, title, on, tone, actions, enabled)
            card.kind == CardKind.VALUE -> ValueCard(card, e!!, title, tone)
            card.kind == CardKind.CHART -> ChartCard(card, e!!, title, tone, data.charts[e.id to card.hours])
            card.kind == CardKind.GAUGE -> GaugeCard(card, e!!, title, tone)
            card.kind == CardKind.CLIMATE -> ClimateCard(card, e!!, title, tone, actions, enabled && e.id !in busy)
            card.kind == CardKind.GROUP -> GroupCard(card, members, title, on, tone)
            else -> RoomCard(card, room, title, tone, actions, enabled)
        }
    }
    if (asking && e != null) OpenDialog(e, { asking = false }) { actions.onSet(e, true) }
}

/** Cards in rows, for places that scroll already. */
@Composable
fun CardRows(cards: List<HomeCard>, data: CardData, actions: SmartHomeActions, modifier: Modifier = Modifier) {
    BoxWithConstraints(modifier) {
        val columns = (maxWidth / 170.dp).toInt().coerceAtLeast(2)
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            rows(cards, columns).forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    row.forEach { CardView(it, data, actions, Modifier.weight(it.span.toFloat())) }
                    val left = columns - row.sumOf { it.span }
                    if (left > 0) Spacer(Modifier.weight(left.toFloat()))
                }
            }
        }
    }
}

private val HomeCard.span get() = if (size == CardSize.SMALL) 1 else 2

internal fun rows(cards: List<HomeCard>, columns: Int): List<List<HomeCard>> = buildList<MutableList<HomeCard>> {
    cards.forEach { c -> if (isEmpty() || last().sumOf { it.span } + c.span > columns) add(mutableListOf(c)) else last() += c }
}

/** Letting someone into the house takes a second tap. */
@Composable
internal fun OpenDialog(e: HaEntity, onDismiss: () -> Unit, onOpen: () -> Unit) = ConfirmDialog(
    stringResource(R.string.open_entrance, e.name), stringResource(R.string.open_entrance_body),
    stringResource(if (e.control == HaControl.LOCK) R.string.unlock_door else R.string.open_cover), onDismiss, onConfirm = onOpen,
)

@Composable
private fun Head(icon: Int, title: String, tone: Color, modifier: Modifier = Modifier) {
    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        AppIcon(icon, null, Modifier.size(18.dp), tone)
        Spacer(Modifier.width(8.dp))
        Text(title, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun Missing(title: String, text: String) = Column(Modifier.padding(16.dp)) {
    Head(R.drawable.ic_error, title, MaterialTheme.colorScheme.onSurfaceVariant)
    Spacer(Modifier.height(8.dp))
    Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
private fun Bubble(icon: Int, on: Boolean, tone: Color) {
    Box(Modifier.size(42.dp).background(if (on) tone else MaterialTheme.colorScheme.surfaceContainerHighest, CircleShape), Alignment.Center) {
        AppIcon(icon, null, Modifier.size(24.dp), if (on) MaterialTheme.colorScheme.surface else MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun ButtonCard(card: HomeCard, e: HaEntity, title: String, on: Boolean, tone: Color, actions: SmartHomeActions, enabled: Boolean) {
    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        val texts: @Composable () -> Unit = {
            Column {
                Text(title, style = MaterialTheme.typography.titleSmall, maxLines = if (card.size == CardSize.SMALL) 1 else 2, overflow = TextOverflow.Ellipsis)
                val state = stateText(e).ifBlank { stringResource(R.string.tap_to_run) }
                Text(
                    if (on && e.brightness != null) "$state · ${e.brightness}%" else state, style = MaterialTheme.typography.bodySmall,
                    color = if (on) tone else MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (card.size == CardSize.SMALL) {
            Bubble(card.drawable(e), on, tone)
            texts()
        } else {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Bubble(card.drawable(e), on, tone)
                Spacer(Modifier.width(14.dp))
                texts()
            }
            if (e.dimmable && on) Brightness(e, tone, enabled, actions)
        }
    }
}

@Composable
internal fun Brightness(e: HaEntity, tone: Color, enabled: Boolean, actions: SmartHomeActions, modifier: Modifier = Modifier) {
    var value by remember(e.brightness) { mutableFloatStateOf((e.brightness ?: 100).toFloat()) }
    val label = stringResource(R.string.brightness)
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        Slider(
            value, { value = it }, Modifier.weight(1f).semantics { contentDescription = label }, enabled = enabled, valueRange = 1f..100f,
            onValueChangeFinished = { actions.onBrightness(e, value.roundToInt()) }, colors = SliderDefaults.colors(thumbColor = tone, activeTrackColor = tone),
        )
        Text("${value.roundToInt()}%", Modifier.width(48.dp).padding(start = 8.dp), style = MaterialTheme.typography.labelMedium)
    }
}

/** The number in the colour of the card, or in red when it is outside its limits. */
@Composable
private fun HomeCard.toneOf(e: HaEntity, tone: Color): Color = if (e.number?.let(::isOff) == true) MaterialTheme.colorScheme.error else tone

@Composable
private fun ValueCard(card: HomeCard, e: HaEntity, title: String, tone: Color) {
    Column(Modifier.padding(16.dp)) {
        Head(card.drawable(e), title, tone)
        Spacer(Modifier.height(14.dp))
        Text(
            stateText(e), style = if (card.size == CardSize.LARGE) MaterialTheme.typography.displayMedium else MaterialTheme.typography.headlineMedium,
            color = if (e.available) card.toneOf(e, MaterialTheme.colorScheme.onSurface) else MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun ChartCard(card: HomeCard, e: HaEntity, title: String, tone: Color, points: List<HaPoint>?) {
    Column(Modifier.padding(16.dp)) {
        Head(card.drawable(e), title, tone)
        Text(stateText(e), Modifier.padding(top = 4.dp), style = MaterialTheme.typography.titleLarge, color = card.toneOf(e, MaterialTheme.colorScheme.onSurface), maxLines = 1)
        Chart(points, tone, Modifier.fillMaxWidth().padding(top = 8.dp).height(if (card.size == CardSize.LARGE) 170.dp else 48.dp), labels = card.size == CardSize.LARGE)
    }
}

/** A line of the past, with its highest and lowest value. Gaps are times without a value. */
@Composable
internal fun Chart(points: List<HaPoint>?, tone: Color, modifier: Modifier, labels: Boolean) {
    val values = points.orEmpty().mapNotNull { it.value }
    if (values.size < 2) {
        Box(modifier, Alignment.CenterStart) {
            Text(stringResource(if (points == null) R.string.loading else R.string.no_history), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        return
    }
    val low = values.min()
    val high = values.max()
    Row(modifier) {
        Canvas(Modifier.weight(1f).fillMaxHeight()) {
            val all = points.orEmpty()
            val start = all.first().time
            val length = (all.last().time - start).coerceAtLeast(1)
            val edge = 3.dp.toPx()
            // A value that never changed is a line in the middle.
            fun y(v: Double) = if (high == low) size.height / 2 else edge + ((high - v) / (high - low)).toFloat() * (size.height - 2 * edge)
            fun x(t: Long) = (t - start).toFloat() / length * size.width
            var run = mutableListOf<Offset>()
            fun draw() {
                if (run.size > 1) {
                    val line = Path().apply {
                        moveTo(run[0].x, run[0].y)
                        run.drop(1).forEach { lineTo(it.x, it.y) }
                    }
                    val area = Path().apply {
                        addPath(line)
                        lineTo(run.last().x, size.height)
                        lineTo(run.first().x, size.height)
                        close()
                    }
                    drawPath(area, Brush.verticalGradient(listOf(tone.copy(alpha = 0.28f), tone.copy(alpha = 0f))))
                    drawPath(line, tone, style = Stroke(2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
                }
                run = mutableListOf()
            }
            all.forEach { p -> if (p.value == null) draw() else run += Offset(x(p.time), y(p.value)) }
            draw()
        }
        if (labels) {
            Column(Modifier.fillMaxHeight().padding(start = 8.dp), Arrangement.SpaceBetween, Alignment.End) {
                Text(formatNumber(high), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(formatNumber(low), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun GaugeCard(card: HomeCard, e: HaEntity, title: String, tone: Color) {
    val value = e.number
    val part = if (value == null) 0f else ((value - card.min) / (card.max - card.min)).toFloat().coerceIn(0f, 1f)
    val track = MaterialTheme.colorScheme.surfaceContainerHighest
    val color = card.toneOf(e, tone)
    Column(Modifier.padding(14.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Head(card.drawable(e), title, tone)
        val large = card.size == CardSize.LARGE
        Box(Modifier.padding(top = 6.dp).size(if (large) 190.dp else 84.dp, if (large) 170.dp else 74.dp), Alignment.Center) {
            Canvas(Modifier.fillMaxSize()) {
                val width = if (large) 16.dp.toPx() else 8.dp.toPx()
                val side = size.width - width
                val box = Size(side, side)
                drawArc(track, 150f, 240f, false, Offset(width / 2, width / 2), box, style = Stroke(width, cap = StrokeCap.Round))
                if (part > 0) drawArc(color, 150f, 240f * part, false, Offset(width / 2, width / 2), box, style = Stroke(width, cap = StrokeCap.Round))
            }
            Text(
                if (value == null) "–" else formatNumber(value) + e.unit.let { if (it == "%" || it.startsWith("°")) it.take(1) else "" },
                Modifier.padding(top = 6.dp), style = if (large) MaterialTheme.typography.headlineLarge else MaterialTheme.typography.titleMedium, color = card.toneOf(e, MaterialTheme.colorScheme.onSurface), maxLines = 1,
            )
        }
    }
}

@Composable
private fun ClimateCard(card: HomeCard, e: HaEntity, title: String, tone: Color, actions: SmartHomeActions, enabled: Boolean) {
    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Head(card.drawable(e), title, tone)
        Text(stateText(e), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            val usable = enabled && e.available && e.target != null
            FilledTonalIconButton({ actions.onTarget(e, e.target!! - e.step) }, Modifier.size(40.dp), usable) { AppIcon(R.drawable.ic_remove, stringResource(R.string.colder)) }
            Text(e.target?.let(::degrees) ?: "–", Modifier.weight(1f), textAlign = TextAlign.Center, maxLines = 1, softWrap = false, style = MaterialTheme.typography.run { if (card.size == CardSize.SMALL && LocalDensity.current.fontScale > 1.3f) titleMedium else titleLarge }, color = if (e.isOn) tone else MaterialTheme.colorScheme.onSurface)
            FilledTonalIconButton({ actions.onTarget(e, e.target!! + e.step) }, Modifier.size(40.dp), usable) { AppIcon(R.drawable.ic_add, stringResource(R.string.warmer)) }
        }
    }
}

@Composable
private fun GroupCard(card: HomeCard, members: List<HaEntity>, title: String, on: Boolean, tone: Color) {
    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Bubble(card.drawable(members.first()), on, tone)
        Column {
            Text(title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                stringResource(R.string.on_of, members.count { it.isOn }, members.size), style = MaterialTheme.typography.bodySmall,
                color = if (on) tone else MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (card.size == CardSize.LARGE) {
            members.take(5).forEach { m ->
                Row {
                    Text(m.label, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(stateText(m), style = MaterialTheme.typography.bodyMedium, color = if (m.isOn) tone else MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

@Composable
private fun RoomCard(card: HomeCard, room: List<HaEntity>, title: String, tone: Color, actions: SmartHomeActions, enabled: Boolean) {
    val lights = room.filter { it.domain == "light" && !it.minor }
    val lit = lights.filter { it.isOn }
    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Head(card.drawable(null), title, tone, Modifier.weight(1f))
            if (lights.isNotEmpty()) {
                val label = stringResource(if (lit.isEmpty()) R.string.lights_on else R.string.lights_off)
                Box(
                    Modifier.size(36.dp).background(if (lit.isEmpty()) MaterialTheme.colorScheme.surfaceContainerHighest else tone, CircleShape)
                        .then(if (enabled) Modifier.clickable(onClickLabel = label) { (lit.ifEmpty { lights.filter { it.available } }).forEach { actions.onSet(it, lit.isEmpty()) } } else Modifier)
                        .semantics { contentDescription = label },
                    Alignment.Center,
                ) { AppIcon(R.drawable.ic_lightbulb, null, Modifier.size(20.dp), if (lit.isEmpty()) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.surface) }
            }
        }
        val temperature = mean(room, "temperature") ?: room.firstNotNullOfOrNull { it.current }
        if (temperature != null) Text(degrees(temperature), style = MaterialTheme.typography.headlineMedium, maxLines = 1)
        // What there is to say about a room without a thermometer.
        val lamps = when {
            temperature != null || lights.isEmpty() -> null
            lit.isEmpty() -> stringResource(R.string.lights_dark)
            lights.size == 1 -> stringResource(R.string.light_on)
            else -> stringResource(R.string.on_of, lit.size, lights.size)
        }
        val facts = listOfNotNull(
            lamps,
            mean(room, "humidity")?.let { "${formatNumber(it)}%" },
            stringResource(R.string.motion).takeIf { room.any { it.deviceClass in MOTION && it.state == "on" } },
            room.count { it.deviceClass in OPENING && it.state == "on" }.takeIf { it > 0 }?.let { stringResource(R.string.open_count, it) },
        )
        val text = facts.joinToString(" · ").ifBlank { if (temperature == null) stringResource(R.string.all_quiet) else "" }
        Text(text, style = MaterialTheme.typography.run { if (temperature == null) bodyMedium else bodySmall }, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

internal val MOTION = setOf("motion", "occupancy", "presence")
internal val OPENING = setOf("door", "window", "garage_door", "opening")

/** Rooms with several sensors show what is between them. */
internal fun mean(room: List<HaEntity>, kind: String): Double? =
    room.filter { it.deviceClass == kind && it.domain == "sensor" && !it.minor }.mapNotNull { it.number }.takeIf { it.isNotEmpty() }?.average()?.let { (it * 10).roundToInt() / 10.0 }
