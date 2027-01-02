package app.hussarr.ui.settings

import android.Manifest
import android.net.Uri
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import app.hussarr.BuildConfig
import app.hussarr.MainActivity
import app.hussarr.R
import app.hussarr.background.Notifier
import app.hussarr.data.AppSettings
import app.hussarr.data.LanguageChoice
import app.hussarr.data.ServerConfig
import app.hussarr.data.ServerType
import app.hussarr.data.ThemeChoice
import app.hussarr.net.ServerCertificate
import app.hussarr.net.ServiceFinder
import app.hussarr.ui.about.AboutPage
import app.hussarr.ui.about.AboutScreen
import app.hussarr.ui.common.ActionIcon
import app.hussarr.ui.common.AppIcon
import app.hussarr.ui.common.AppScaffold
import app.hussarr.ui.common.ChoiceField
import app.hussarr.ui.common.Panel
import app.hussarr.ui.common.SectionHeader
import app.hussarr.ui.common.SwitchRow
import app.hussarr.ui.common.icon
import app.hussarr.ui.common.text
import app.hussarr.ui.common.toUiText
import app.hussarr.ui.dashboard.statusText
import app.hussarr.ui.discovery.DiscoveryScreen
import app.hussarr.ui.theme.StatusColors

data class SettingsActions(
    val onMenu: () -> Unit = {},
    val onAdd: () -> Unit = {},
    val onEdit: (ServerConfig) -> Unit = {},
    val onDelete: (ServerConfig) -> Unit = {},
    val onChange: (ServerConfig) -> Unit = {},
    val onTest: () -> Unit = {},
    val onTrust: (AddressTest) -> Unit = {},
    val onSave: () -> Unit = {},
    val onCloseForm: () -> Unit = {},
    val onSettings: ((AppSettings) -> AppSettings) -> Unit = {},
    /** Turns notifications on; may have to ask for permission first. */
    val onNotify: ((AppSettings) -> AppSettings) -> Unit = {},
    val onExport: (String) -> Unit = {},
    val onImport: () -> Unit = {},
    val onMessageShown: () -> Unit = {},
)

@Composable
fun SettingsScreen(onMenu: () -> Unit, /** Id of a server to open at once. */ edit: Long? = null, onEditOpened: () -> Unit = {}, vm: SettingsViewModel = viewModel()) {
    val state by vm.state.collectAsStateWithLifecycle()
    LaunchedEffect(edit, state.servers) {
        val server = state.servers?.firstOrNull { it.id == edit } ?: return@LaunchedEffect
        vm.edit(server)
        onEditOpened()
    }
    val settings by vm.settings.collectAsStateWithLifecycle()
    val context = LocalContext.current

    var pendingNotify by remember { mutableStateOf<((AppSettings) -> AppSettings)?>(null) }
    val askPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) pendingNotify?.let(vm::changeSettings) else vm.permissionDenied()
        pendingNotify = null
    }
    var exportPassword by remember { mutableStateOf("") }
    val export = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) vm.export(uri, exportPassword)
        exportPassword = ""
    }
    var importFrom by remember { mutableStateOf<Uri?>(null) }
    val import = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { importFrom = it }

    SettingsContent(
        state,
        settings,
        SettingsActions(
            onMenu, vm::add, vm::edit, vm::delete, vm::change, vm::test, vm::trust, vm::save, vm::closeForm,
            onSettings = { change ->
                // Whoever turns the lock on is already in.
                MainActivity.startUnlocked()
                vm.changeSettings(change)
            },
            onNotify = { change ->
                if (Notifier.allowed(context)) {
                    vm.changeSettings(change)
                } else {
                    pendingNotify = change
                    if (Build.VERSION.SDK_INT >= 33) askPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
                }
            },
            onExport = { exportPassword = it; runCatching { export.launch("hussarr-backup.json") }.onFailure { vm.noPicker() } },
            // Some file managers do not know the JSON type.
            onImport = { runCatching { import.launch(arrayOf("*/*")) }.onFailure { vm.noPicker() } },
            onMessageShown = vm::messageShown,
        ),
        canLock = remember { MainActivity.canLock(context) },
    )
    importFrom?.let { uri ->
        PasswordDialog(R.string.backup_restore, R.string.backup_restore_body, new = false, { importFrom = null }) {
            importFrom = null
            vm.import(uri, it)
        }
    }
}

@Composable
fun SettingsContent(state: SettingsUiState, settings: AppSettings, actions: SettingsActions, canLock: Boolean = true) {
    var about by rememberSaveable { mutableStateOf<AboutPage?>(null) }
    var diagnosing by rememberSaveable { mutableStateOf(false) }
    var waking by rememberSaveable { mutableStateOf(false) }
    var finding by rememberSaveable { mutableStateOf(false) }
    val page = about
    when {
        finding -> DiscoveryScreen({ finding = false })
        diagnosing -> DiagnosisScreen({ diagnosing = false })
        waking -> WakeScreen({ waking = false })
        page != null -> AboutScreen(page) { about = null }
        state.form != null -> FormPage(state.form, actions)
        else -> ListPage(state, settings, actions, canLock, { diagnosing = true }, { waking = true }, { finding = true }) { about = it }
    }
}

@Composable
private fun ListPage(state: SettingsUiState, settings: AppSettings, actions: SettingsActions, canLock: Boolean, onDiagnose: () -> Unit, onWake: () -> Unit, onFind: () -> Unit, onAbout: (AboutPage) -> Unit) {
    var exporting by remember { mutableStateOf(false) }
    AppScaffold(
        stringResource(R.string.nav_settings),
        actions.onMenu,
        message = state.message,
        onMessageShown = actions.onMessageShown,
    ) { padding ->
        val servers = state.servers ?: return@AppScaffold
        LazyColumn(
            Modifier.padding(padding).fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            item { SectionHeader(stringResource(R.string.servers)) }
            if (servers.isEmpty()) {
                item { Text(stringResource(R.string.welcome_body), color = MaterialTheme.colorScheme.onSurfaceVariant) }
            }
            items(servers, key = { it.id }) { ServerRow(it) { actions.onEdit(it) } }
            item {
                Button(onFind, Modifier.fillMaxWidth()) {
                    AppIcon(R.drawable.ic_search, null, Modifier.size(20.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.find_services))
                }
            }
            item {
                OutlinedButton(actions.onAdd, Modifier.fillMaxWidth()) {
                    AppIcon(R.drawable.ic_add, null, Modifier.size(20.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.add_server))
                }
            }
            if (servers.isNotEmpty()) {
                item {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onDiagnose, Modifier.weight(1f)) { Text(stringResource(R.string.connections), maxLines = 1) }
                        OutlinedButton(onWake, Modifier.weight(1f)) { Text(stringResource(R.string.wake_on_lan), maxLines = 1) }
                    }
                }
            }
            item { SectionHeader(stringResource(R.string.appearance)) }
            item {
                ChoiceField(
                    stringResource(R.string.language),
                    LanguageChoice.entries,
                    settings.language,
                    { it.label },
                    { language -> actions.onSettings { it.copy(language = language) } },
                )
            }
            item {
                ChoiceField(
                    stringResource(R.string.theme),
                    ThemeChoice.entries,
                    settings.theme,
                    {
                        stringResource(
                            when (it) {
                                ThemeChoice.SYSTEM -> R.string.theme_system
                                ThemeChoice.LIGHT -> R.string.theme_light
                                ThemeChoice.DARK -> R.string.theme_dark
                            },
                        )
                    },
                    { theme -> actions.onSettings { it.copy(theme = theme) } },
                )
            }
            item { SectionHeader(stringResource(R.string.notifications)) }
            item {
                Panel {
                    val toggle = { on: Boolean, change: (AppSettings) -> AppSettings ->
                        if (on) actions.onNotify(change) else actions.onSettings(change)
                    }
                    SwitchRow(stringResource(R.string.notify_finished_setting), settings.notifyFinished, { on -> toggle(on) { it.copy(notifyFinished = on) } })
                    SwitchRow(stringResource(R.string.notify_problems_setting), settings.notifyProblems, { on -> toggle(on) { it.copy(notifyProblems = on) } })
                    SwitchRow(stringResource(R.string.notify_servers_setting), settings.notifyServers, { on -> toggle(on) { it.copy(notifyServers = on) } })
                    SwitchRow(
                        stringResource(R.string.notify_unraid_setting), settings.notifyUnraid, { on -> toggle(on) { it.copy(notifyUnraid = on) } },
                        body = stringResource(R.string.notify_unraid_body),
                    )
                    Text(
                        stringResource(R.string.notify_note),
                        Modifier.padding(bottom = 8.dp),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            item { SectionHeader(stringResource(R.string.security)) }
            item {
                Panel {
                    SwitchRow(
                        stringResource(R.string.app_lock),
                        settings.lock && canLock,
                        { on -> actions.onSettings { it.copy(lock = on) } },
                        body = stringResource(if (canLock) R.string.app_lock_body else R.string.app_lock_unavailable),
                        enabled = canLock,
                    )
                }
            }
            item { SectionHeader(stringResource(R.string.backup)) }
            item {
                Panel {
                    Text(
                        stringResource(R.string.backup_body),
                        Modifier.padding(vertical = 8.dp),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Row(Modifier.padding(bottom = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton({ exporting = true }, Modifier.weight(1f), servers.isNotEmpty() && !state.busy) {
                            Text(stringResource(R.string.backup_save), maxLines = 1)
                        }
                        OutlinedButton(actions.onImport, Modifier.weight(1f), !state.busy) {
                            Text(stringResource(R.string.backup_restore), maxLines = 1)
                        }
                    }
                }
            }
            item {
                OutlinedButton({ onAbout(AboutPage.SUPPORT) }, Modifier.fillMaxWidth().padding(top = 16.dp)) {
                    AppIcon(R.drawable.ic_volunteer_activism, null, Modifier.size(20.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.support))
                }
            }
            item {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
                    listOf(AboutPage.PRIVACY, AboutPage.LICENSES).forEach { p -> TextButton({ onAbout(p) }) { Text(stringResource(p.title)) } }
                }
            }
            item {
                Text(
                    stringResource(R.string.about, BuildConfig.VERSION_NAME),
                    Modifier.fillMaxWidth(),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
            }
        }
    }
    if (exporting) {
        PasswordDialog(R.string.backup_save, R.string.backup_password_body, new = true, { exporting = false }) {
            exporting = false
            actions.onExport(it)
        }
    }
}

@Composable
private fun PasswordDialog(title: Int, body: Int, new: Boolean, onDismiss: () -> Unit, onConfirm: (String) -> Unit) {
    var password by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(stringResource(body))
                SecretField(password, R.string.field_password) { password = it }
            }
        },
        confirmButton = {
            TextButton({ onConfirm(password) }, enabled = password.length >= if (new) 8 else 1) { Text(stringResource(R.string.next)) }
        },
        dismissButton = { TextButton(onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

@Composable
private fun ServerRow(server: ServerConfig, onClick: () -> Unit) {
    Surface(onClick, Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.surfaceContainer) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            AppIcon(server.serverType.icon, null, tint = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.width(16.dp))
            Column(Modifier.weight(1f)) {
                Text(server.displayName, style = MaterialTheme.typography.titleMedium)
                Text(
                    server.baseUrl,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            AppIcon(R.drawable.ic_edit, stringResource(R.string.edit), Modifier.size(20.dp), MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun FormPage(form: ServerForm, actions: SettingsActions) {
    val draft = form.draft
    val type = draft.serverType
    var confirmDelete by remember { mutableStateOf(false) }
    BackHandler(onBack = actions.onCloseForm)

    AppScaffold(
        stringResource(if (form.isNew) R.string.new_server else R.string.edit_server),
        actions.onMenu,
        onBack = actions.onCloseForm,
        actions = {
            if (!form.isNew) ActionIcon(R.drawable.ic_delete, stringResource(R.string.delete), { confirmDelete = true })
        },
    ) { padding ->
        Column(
            Modifier.padding(padding).imePadding().verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            ChoiceField(
                stringResource(R.string.field_type),
                ServerType.entries.sortedBy { it.displayName.lowercase() },
                type,
                { it.displayName },
                { actions.onChange(draft.copy(type = it.name)) },
                icon = { it.icon },
            )
            OutlinedTextField(
                draft.name,
                { actions.onChange(draft.copy(name = it)) },
                Modifier.fillMaxWidth(),
                label = { Text(stringResource(R.string.field_name)) },
                placeholder = { Text(type.displayName) },
                singleLine = true,
            )
            val urlWrong = draft.baseUrl.isNotBlank() && !form.urlValid
            OutlinedTextField(
                draft.baseUrl,
                { actions.onChange(draft.copy(baseUrl = it)) },
                Modifier.fillMaxWidth(),
                label = { Text(stringResource(R.string.field_url)) },
                placeholder = { Text("192.168.1.10:${type.defaultPort}${if (type == ServerType.SABNZBD) "/sabnzbd" else ""}") },
                supportingText = {
                    Text(
                        stringResource(
                            when {
                                urlWrong -> R.string.error_url
                                type == ServerType.PROXMOX && "://" !in draft.baseUrl -> R.string.proxmox_url_hint
                                draft.baseUrl.trim().startsWith("https://") -> R.string.url_https_hint
                                else -> R.string.url_http_hint
                            },
                        ),
                    )
                },
                isError = urlWrong,
                singleLine = true,
                keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, keyboardType = KeyboardType.Uri),
            )
            OutlinedTextField(
                draft.altUrl,
                { actions.onChange(draft.copy(altUrl = it)) },
                Modifier.fillMaxWidth(),
                label = { Text(stringResource(R.string.field_alt_url)) },
                supportingText = { Text(stringResource(if (form.altUrlValid) R.string.alt_url_hint else R.string.error_url)) },
                isError = !form.altUrlValid,
                singleLine = true,
                keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, keyboardType = KeyboardType.Uri),
            )
            Credentials(draft, form.urlValid, actions.onChange)
            Headers(draft, form.headersValid) { actions.onChange(it) }
            TestResult(form.test, actions.onTrust)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(actions.onTest, Modifier.weight(1f), form.valid && form.test != TestState.Running) {
                    Text(stringResource(R.string.test_connection), maxLines = 1)
                }
                Button(actions.onSave, Modifier.weight(1f), form.valid) { Text(stringResource(R.string.save)) }
            }
        }
    }
    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text(stringResource(R.string.delete_server_title, draft.displayName)) },
            text = { Text(stringResource(R.string.delete_server_body)) },
            confirmButton = {
                TextButton({ confirmDelete = false; actions.onDelete(draft) }) {
                    Text(stringResource(R.string.delete), color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = { TextButton({ confirmDelete = false }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}

/** What the service wants to know, and where to find it. */
@Composable
internal fun Credentials(draft: ServerConfig, urlValid: Boolean, onChange: (ServerConfig) -> Unit) {
    val type = draft.serverType
    val uris = LocalUriHandler.current
    // Its successor can only be asked from a coroutine, which is of no use for a button.
    @Suppress("DEPRECATION")
    val clipboard = LocalClipboardManager.current
    if (type.needsApiKey) {
        SecretField(draft.apiKey, if (type == ServerType.PIHOLE) R.string.field_password else R.string.field_api_key) { onChange(draft.copy(apiKey = it)) }
    } else {
        OutlinedTextField(
            draft.username,
            { onChange(draft.copy(username = it)) },
            Modifier.fillMaxWidth(),
            label = { Text(stringResource(if (type == ServerType.PROXMOX) R.string.field_token_id else R.string.field_username)) },
            placeholder = { if (type == ServerType.PROXMOX) Text("root@pam!hussarr") },
            singleLine = true,
            keyboardOptions = KeyboardOptions(autoCorrectEnabled = false),
        )
        SecretField(draft.password, if (type == ServerType.PROXMOX) R.string.field_token_secret else R.string.field_password) { onChange(draft.copy(password = it)) }
    }
    val page = if (urlValid) ServiceFinder.keyPage(draft.copy(baseUrl = normalizeUrl(draft.baseUrl, type))) else null
    // Proxmox has two things to copy; its secret is the one that nobody can type.
    val pasted = { text: String -> if (type.needsApiKey) draft.copy(apiKey = text) else draft.copy(password = text) }
    if (type.needsApiKey || type == ServerType.PROXMOX) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (page != null) {
                OutlinedButton({ runCatching { uris.openUri(page) } }, Modifier.weight(1f)) {
                    AppIcon(R.drawable.ic_open_in_new, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.open_key_page), maxLines = 1)
                }
            }
            OutlinedButton({ clipboard.getText()?.text?.trim()?.takeIf { it.isNotEmpty() }?.let { onChange(pasted(it)) } }, Modifier.weight(1f)) {
                Text(stringResource(R.string.paste), maxLines = 1)
            }
        }
    }
    Text(stringResource(keyHint(type)), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

private fun keyHint(type: ServerType): Int = when (type) {
    ServerType.SONARR, ServerType.RADARR, ServerType.LIDARR, ServerType.PROWLARR, ServerType.BAZARR, ServerType.SEERR -> R.string.general_key_hint
    ServerType.SABNZBD -> R.string.sabnzbd_key_hint
    ServerType.JACKETT -> R.string.jackett_key_hint
    ServerType.JELLYFIN, ServerType.EMBY -> R.string.media_server_key_hint
    ServerType.UNRAID -> R.string.unraid_key_hint
    ServerType.QBITTORRENT, ServerType.ADGUARD -> R.string.web_login_hint
    ServerType.IMMICH -> R.string.immich_key_hint
    ServerType.PAPERLESS -> R.string.paperless_key_hint
    ServerType.HOME_ASSISTANT -> R.string.home_assistant_key_hint
    ServerType.UPTIME_KUMA -> R.string.kuma_key_hint
    ServerType.PIHOLE -> R.string.pihole_key_hint
    ServerType.PLEX -> R.string.plex_key_hint
    ServerType.PROXMOX -> R.string.proxmox_key_hint
}

/** Closed unless there are any: only a gateway in front of the server needs them. */
@Composable
private fun Headers(draft: ServerConfig, valid: Boolean, onChange: (ServerConfig) -> Unit) {
    val rows = draft.headerRows
    if (rows.isNotEmpty()) {
        Text(stringResource(R.string.extra_headers), style = MaterialTheme.typography.titleSmall)
        Text(stringResource(R.string.extra_headers_body), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    rows.forEachIndexed { i, (name, value) ->
        fun change(new: Pair<String, String>) = onChange(draft.withHeaders(rows.mapIndexed { n, row -> if (n == i) new else row }))
        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                name, { change(it to value) }, Modifier.weight(1f), label = { Text(stringResource(R.string.header_name)) }, singleLine = true,
                keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, keyboardType = KeyboardType.Ascii),
            )
            ActionIcon(R.drawable.ic_delete, stringResource(R.string.delete), { onChange(if (rows.size == 1) draft.copy(headers = "") else draft.withHeaders(rows.filterIndexed { n, _ -> n != i })) })
        }
        SecretField(value, R.string.header_value) { change(name to it) }
    }
    if (!valid) Text(stringResource(R.string.header_wrong), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
    TextButton({ onChange(draft.withHeaders(rows + ("" to ""))) }) { Text(stringResource(if (rows.isEmpty()) R.string.extra_headers_add else R.string.header_another)) }
}

@Composable
private fun SecretField(value: String, label: Int, onChange: (String) -> Unit) {
    var visible by remember { mutableStateOf(false) }
    OutlinedTextField(
        value,
        onChange,
        Modifier.fillMaxWidth(),
        label = { Text(stringResource(label)) },
        singleLine = true,
        visualTransformation = if (visible) VisualTransformation.None else PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, keyboardType = KeyboardType.Password),
        trailingIcon = {
            if (visible) {
                ActionIcon(R.drawable.ic_visibility_off, stringResource(R.string.hide), { visible = false })
            } else {
                ActionIcon(R.drawable.ic_visibility, stringResource(R.string.show), { visible = true })
            }
        },
    )
}

@Composable
internal fun TestResult(state: TestState, onTrust: (AddressTest) -> Unit) {
    when (state) {
        TestState.Idle -> Unit
        TestState.Running -> Row(Modifier.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
            Spacer(Modifier.width(12.dp))
            Text(stringResource(R.string.testing), color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        is TestState.Done -> state.tests.forEach { test ->
            if (test.certificate != null) CertificateCard(test.certificate) { onTrust(test) } else Outcome(test, state.tests.size > 1)
        }
    }
}

@Composable
private fun Outcome(test: AddressTest, named: Boolean) {
    val ok = test.result.isSuccess
    val color = if (ok) StatusColors.ok else MaterialTheme.colorScheme.error
    Row(Modifier.padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        AppIcon(if (ok) R.drawable.ic_check_circle else R.drawable.ic_error, null, Modifier.size(20.dp), color)
        Spacer(Modifier.width(12.dp))
        Column {
            if (named) {
                Text(
                    stringResource(if (test.alternative) R.string.second_address else R.string.first_address),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Text(
                test.result.exceptionOrNull()?.toUiText()?.text() ?: stringResource(R.string.connected, statusText(test.result)),
                color = color,
            )
        }
    }
}

@Composable
private fun CertificateCard(certificate: ServerCertificate, onTrust: () -> Unit) {
    Surface(shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.surfaceContainerHigh) {
        Column(Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                AppIcon(R.drawable.ic_warning, null, tint = StatusColors.warning)
                Spacer(Modifier.width(12.dp))
                Text(stringResource(R.string.certificate_title), style = MaterialTheme.typography.titleSmall)
            }
            Spacer(Modifier.height(8.dp))
            Text(stringResource(R.string.certificate_body), style = MaterialTheme.typography.bodyMedium)
            Spacer(Modifier.height(12.dp))
            Text(certificate.subject, style = MaterialTheme.typography.bodySmall)
            Text(
                certificate.fingerprint,
                style = MaterialTheme.typography.bodySmall,
                fontFamily = FontFamily.Monospace,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            TextButton(onTrust, Modifier.align(Alignment.End)) {
                Text(stringResource(R.string.trust_certificate))
            }
        }
    }
}
