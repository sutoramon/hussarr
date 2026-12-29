package app.hussarr.ui.about

import androidx.activity.compose.BackHandler
import androidx.annotation.RawRes
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.hussarr.R
import app.hussarr.ui.common.AppScaffold

enum class AboutPage(@StringRes val title: Int) { SUPPORT(R.string.support), PRIVACY(R.string.privacy), LICENSES(R.string.licenses) }

/** Texts that have to be readable inside the app, also without a connection. */
@Composable
fun AboutScreen(page: AboutPage, onBack: () -> Unit) {
    BackHandler(onBack = onBack)
    AppScaffold(stringResource(page.title), {}, onBack = onBack) { padding ->
        SelectionContainer(Modifier.padding(padding)) {
            Column(
                Modifier.verticalScroll(rememberScrollState()).padding(start = 16.dp, end = 16.dp, bottom = 32.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                when (page) {
                    AboutPage.SUPPORT -> Support()
                    AboutPage.PRIVACY -> Privacy()
                    AboutPage.LICENSES -> Licenses()
                }
            }
        }
    }
}

@Composable
private fun Privacy() {
    listOf(
        null to R.string.privacy_summary,
        R.string.privacy_servers_title to R.string.privacy_servers,
        R.string.privacy_storage_title to R.string.privacy_storage,
        R.string.privacy_photos_title to R.string.privacy_photos,
        R.string.privacy_documents_title to R.string.privacy_documents,
        R.string.privacy_third_title to R.string.privacy_third,
        R.string.privacy_delete_title to R.string.privacy_delete,
    ).forEach { (title, body) ->
        if (title != null) Text(stringResource(title), Modifier.padding(top = 8.dp), style = MaterialTheme.typography.titleMedium)
        Text(stringResource(body), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** Both licenses require their text to come with the app. */
@Composable
private fun FullText(@RawRes file: Int) {
    var open by rememberSaveable { mutableStateOf(false) }
    val resources = LocalContext.current.resources
    TextButton({ open = !open }) { Text(stringResource(if (open) R.string.hide else R.string.full_text)) }
    if (open) {
        val text = remember(file) { resources.openRawResource(file).bufferedReader().use { it.readText() } }
        Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** Library to its copyright holder. All of them use the Apache License 2.0. */
private val LIBRARIES = listOf(
    "AndroidX, Jetpack Compose, Room, WorkManager, Media3" to "The Android Open Source Project",
    "Kotlin, kotlinx.coroutines" to "JetBrains s.r.o. and contributors",
    "OkHttp, Okio" to "Square, Inc.",
    "Coil" to "Coil Contributors",
    "Material Symbols" to "Google LLC",
)

@Composable
private fun Licenses() {
    Text(stringResource(R.string.licenses_app), style = MaterialTheme.typography.bodyMedium)
    FullText(R.raw.gpl_3_0)
    Text(stringResource(R.string.licenses_apache), Modifier.padding(top = 8.dp), style = MaterialTheme.typography.titleMedium)
    LIBRARIES.forEach { (name, owner) ->
        Column {
            Text(name, style = MaterialTheme.typography.titleSmall)
            Text(owner, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
    FullText(R.raw.apache_2_0)
    Text(stringResource(R.string.no_affiliation), Modifier.padding(top = 8.dp), style = MaterialTheme.typography.bodyMedium)
}
