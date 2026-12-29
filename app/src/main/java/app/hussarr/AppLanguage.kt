package app.hussarr

import android.content.Context
import android.content.res.Configuration
import android.content.res.Resources
import app.hussarr.data.LanguageChoice
import app.hussarr.data.SettingsStore
import java.util.Locale

/** The app is English unless the user picks another language in its settings, whatever the phone uses. */
object AppLanguage {
    /** [base] with the texts and formats of the chosen language. */
    fun wrap(base: Context): Context {
        val locale = locale(SettingsStore.language(base))
        // Dates and numbers are formatted with the default locale.
        Locale.setDefault(locale)
        // Only the language is set, so everything else still follows the phone.
        return base.createConfigurationContext(Configuration().apply { setLocale(locale) })
    }

    /** Keeps the region of a phone in the same language; elsewhere English means day before month and 24 hours. */
    private fun locale(choice: LanguageChoice): Locale {
        val phone = Resources.getSystem().configuration.locales[0]
        return when {
            phone.language == choice.tag -> phone
            choice == LanguageChoice.ENGLISH -> Locale.UK
            else -> Locale.forLanguageTag(choice.tag)
        }
    }
}
