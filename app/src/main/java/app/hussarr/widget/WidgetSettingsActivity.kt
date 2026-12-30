package app.hussarr.widget

import android.appwidget.AppWidgetManager
import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.hussarr.AppLanguage
import app.hussarr.R
import app.hussarr.background.WatchWorker
import app.hussarr.data.CardStore
import app.hussarr.data.ServerRepository
import app.hussarr.data.ServerType
import app.hussarr.data.SettingsStore
import app.hussarr.data.ThemeChoice
import app.hussarr.ui.common.AppScaffold
import app.hussarr.ui.theme.HussarrTheme
import kotlinx.coroutines.flow.first
import kotlin.math.roundToInt

/** Opened by the launcher when a widget is added or its settings are asked for. */
class WidgetSettingsActivity : ComponentActivity() {
    override fun attachBaseContext(newBase: Context) = super.attachBaseContext(AppLanguage.wrap(newBase))

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        val id = intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
        val widget = BaseWidget.ALL.firstOrNull { it.javaClass.name == AppWidgetManager.getInstance(this).getAppWidgetInfo(id)?.provider?.className }
        // Leaving without saving means that a new widget is not added.
        setResult(RESULT_CANCELED, Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id))
        if (widget == null) return finish()
        val prefs = WidgetPrefs(this)
        setContent {
            val settings by SettingsStore.get(this).settings.collectAsStateWithLifecycle()
            val dark = when (settings.theme) {
                ThemeChoice.SYSTEM -> isSystemInDarkTheme()
                ThemeChoice.LIGHT -> false
                ThemeChoice.DARK -> true
            }
            val pages by produceState<List<Pair<Long, String>>?>(null) {
                value = if (widget !is HomeWidget) null else ServerRepository.from(applicationContext).servers.first().filter { it.serverType == ServerType.HOME_ASSISTANT }
                    .flatMap { s -> CardStore.get(applicationContext).of(s.id).pages.map { s.id to it.name } }
            }
            HussarrTheme(dark) {
                WidgetSettings(prefs.transparency(id), prefs.page(id), pages, ::finish) { transparency, page ->
                    prefs.set(id, transparency, page)
                    widget.draw(this, id)
                    WatchWorker.runNow(this)
                    setResult(RESULT_OK, Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id))
                    finish()
                }
            }
        }
    }
}

/** [pages] is null for a widget that has none. */
@Composable
internal fun WidgetSettings(transparency: Int, page: Pair<Long, String>?, pages: List<Pair<Long, String>>?, onBack: () -> Unit, onSave: (Int, Pair<Long, String>?) -> Unit) {
    var see by rememberSaveable { mutableFloatStateOf(transparency.toFloat()) }
    var chosen by rememberSaveable { mutableStateOf<Int?>(null) }
    val index = chosen ?: pages.orEmpty().indexOf(page).coerceAtLeast(0)
    AppScaffold(stringResource(R.string.widget_settings), {}, onBack = onBack) { padding ->
        Column(Modifier.padding(padding).verticalScroll(rememberScrollState()).padding(horizontal = 24.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (pages != null) {
                Text(stringResource(R.string.widget_page), style = MaterialTheme.typography.titleMedium)
                Text(stringResource(if (pages.isEmpty()) R.string.widget_no_pages else R.string.widget_page_body), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                pages.forEachIndexed { i, (_, name) ->
                    Row(Modifier.fillMaxWidth().selectable(i == index, role = Role.RadioButton) { chosen = i }.padding(vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                        RadioButton(i == index, null)
                        Text(name, Modifier.padding(start = 12.dp))
                    }
                }
            }
            val label = stringResource(R.string.widget_transparency)
            Text(label, style = MaterialTheme.typography.titleMedium)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Slider(see, { see = it }, Modifier.weight(1f).semantics { contentDescription = label }, valueRange = 0f..100f)
                Text("${see.roundToInt()}%", Modifier.width(56.dp).padding(start = 12.dp))
            }
            Button({ onSave(see.roundToInt(), pages.orEmpty().getOrNull(index)) }, Modifier.fillMaxWidth()) { Text(stringResource(R.string.save)) }
        }
    }
}
