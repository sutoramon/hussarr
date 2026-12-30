package app.hussarr

import app.hussarr.ui.common.weekdayLabel
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate
import java.util.Locale

class WeekdayLabelTest {
    @Test
    fun usesTheSelectedLanguageForTheSameDate() {
        val thursday = LocalDate.of(2026, 12, 31)
        assertEquals("Thursday", weekdayLabel(thursday, Locale.UK))
        assertEquals("Csütörtök", weekdayLabel(thursday, Locale.forLanguageTag("hu")))
        assertEquals("Thursday", weekdayLabel(thursday, Locale.US))
    }
}
