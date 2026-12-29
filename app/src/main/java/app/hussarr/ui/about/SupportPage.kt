package app.hussarr.ui.about

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.hussarr.BuildConfig
import app.hussarr.R
import app.hussarr.installedFromPlay
import app.hussarr.shareText
import app.hussarr.ui.common.AppIcon
import app.hussarr.ui.common.Panel

/** Addresses come from gradle.properties; what has none is not offered. */
@Composable
internal fun Support() {
    val context = LocalContext.current
    val uris = LocalUriHandler.current
    val fromPlay = remember { installedFromPlay(context) }
    val open = { address: String -> runCatching { uris.openUri(address) }; Unit }
    val source = BuildConfig.SOURCE_URL.trimEnd('/')
    val store = "https://play.google.com/store/apps/details?id=${BuildConfig.APPLICATION_ID}"

    Text(stringResource(R.string.support_intro), style = MaterialTheme.typography.bodyLarge)
    if (BuildConfig.DONATION_URL.isNotEmpty()) {
        Panel {
            Text(stringResource(R.string.donate), Modifier.padding(top = 8.dp), style = MaterialTheme.typography.titleMedium)
            // Rewards of any kind would turn the gift into a sale; Google Play then asks for its own billing.
            Text(
                stringResource(R.string.donate_body),
                Modifier.padding(vertical = 8.dp),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Button({ open(BuildConfig.DONATION_URL) }, Modifier.fillMaxWidth().padding(bottom = 8.dp)) {
                AppIcon(R.drawable.ic_volunteer_activism, null)
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.donate_button))
            }
        }
    }
    if (fromPlay) Way(R.drawable.ic_star, R.string.rate, R.string.rate_body) { open(store) }
    if (source.isNotEmpty()) {
        Way(R.drawable.ic_code, R.string.source_code, R.string.source_code_body) { open(source) }
        Way(R.drawable.ic_bug_report, R.string.report, R.string.report_body) { open("$source/issues") }
        Way(R.drawable.ic_translate, R.string.translate, R.string.translate_body) { open("$source#contributing") }
    }
    if (BuildConfig.CONTACT_EMAIL.isNotEmpty()) {
        Way(R.drawable.ic_mail, R.string.write_email, R.string.write_email_body) { open("mailto:${BuildConfig.CONTACT_EMAIL}?subject=Hussarr%20${BuildConfig.VERSION_NAME}") }
    }
    val link = if (fromPlay) store else source
    if (link.isNotEmpty()) {
        val text = stringResource(R.string.share_text, link)
        Way(R.drawable.ic_share, R.string.share_app, R.string.share_app_body) { shareText(context, text) }
    }
}

@Composable
private fun Way(icon: Int, title: Int, body: Int, onClick: () -> Unit) {
    Surface(onClick, Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.surfaceContainer) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            AppIcon(icon, null, tint = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.width(16.dp))
            Column {
                Text(stringResource(title), style = MaterialTheme.typography.titleSmall)
                Text(stringResource(body), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}
