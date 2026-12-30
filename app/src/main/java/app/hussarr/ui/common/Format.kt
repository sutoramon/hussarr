package app.hussarr.ui.common

import android.text.format.DateUtils
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import app.hussarr.R
import java.time.Instant
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.time.temporal.ChronoUnit
import java.util.Locale

private val BINARY = listOf("B", "KiB", "MiB", "GiB", "TiB")
private val DECIMAL = listOf("B", "kB", "MB", "GB", "TB")

/** [decimal] matches the TB figures Unraid shows; everything else counts in 1024s. */
fun formatBytes(bytes: Long, decimal: Boolean = false, locale: Locale = Locale.getDefault()): String {
    val units = if (decimal) DECIMAL else BINARY
    val step = if (decimal) 1000.0 else 1024.0
    var value = bytes.coerceAtLeast(0).toDouble()
    var unit = 0
    while (value >= step && unit < units.lastIndex) {
        value /= step
        unit++
    }
    val digits = if (unit < 2 || value >= 100) 0 else 1
    return String.format(locale, "%.${digits}f %s", value, units[unit])
}

fun formatSpeed(bytesPerSecond: Long): String = formatBytes(bytesPerSecond) + "/s"

fun formatCount(count: Int): String = java.text.NumberFormat.getIntegerInstance().format(count)

fun formatRating(rating: Double): String = String.format(Locale.getDefault(), "%.1f", rating)

fun parseInstant(value: String): Instant? = runCatching { Instant.parse(value) }.getOrNull()

fun relativeTime(iso: String): String {
    val at = parseInstant(iso) ?: return iso.take(10)
    return DateUtils.getRelativeTimeSpanString(
        at.toEpochMilli(),
        System.currentTimeMillis(),
        DateUtils.MINUTE_IN_MILLIS,
        DateUtils.FORMAT_ABBREV_RELATIVE,
    ).toString()
}

fun formatDate(date: LocalDate): String = date.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM))

/** "Today", "Tomorrow", or the weekday for the rest of the week. */
@Composable
fun dayLabel(date: LocalDate, today: LocalDate = LocalDate.now()): String =
    when (ChronoUnit.DAYS.between(today, date)) {
        0L -> stringResource(R.string.today)
        1L -> stringResource(R.string.tomorrow)
        else -> weekdayLabel(date, LocalConfiguration.current.locales[0])
    }

internal fun weekdayLabel(date: LocalDate, locale: Locale): String =
    date.format(DateTimeFormatter.ofPattern("EEEE", locale))
        .replaceFirstChar { it.titlecase(locale) }

/** qBittorrent reports 8640000 seconds for "never". */
@Composable
fun formatEta(seconds: Long): String? {
    val resources = LocalResources.current
    return formatEta(seconds) { text, values -> resources.getString(text, *values) }
}

fun formatEta(seconds: Long, say: (Int, Array<out Any>) -> String): String? = when {
    seconds <= 0 || seconds >= 8_640_000 -> null
    seconds < 60 -> say(R.string.eta_seconds, arrayOf(seconds))
    seconds < 3600 -> say(R.string.eta_minutes, arrayOf(seconds / 60))
    seconds < 86_400 -> say(R.string.eta_hours, arrayOf(seconds / 3600, seconds % 3600 / 60))
    else -> say(R.string.eta_days, arrayOf(seconds / 86_400))
}

/** How long ago something was, in the words of the phone. */
fun formatAgo(millis: Long, now: Long = System.currentTimeMillis()): String =
    android.text.format.DateUtils.getRelativeTimeSpanString(millis, now, android.text.format.DateUtils.MINUTE_IN_MILLIS).toString()
