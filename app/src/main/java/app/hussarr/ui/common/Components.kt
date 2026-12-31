package app.hussarr.ui.common

import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.ExposedDropdownMenuAnchorType
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.hussarr.R
import app.hussarr.data.ServerConfig
import app.hussarr.data.ServerType
import coil.compose.AsyncImage

@Composable
fun AppIcon(
    @DrawableRes id: Int,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    tint: Color = androidx.compose.material3.LocalContentColor.current,
) = Icon(painterResource(id), contentDescription, modifier, tint)

@Composable
fun ActionIcon(@DrawableRes id: Int, label: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    IconButton(onClick = onClick, modifier = modifier) { AppIcon(id, label) }
}

/** Screen frame: one title, a menu or back button, and messages as snackbars. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AppScaffold(
    title: String,
    onMenu: () -> Unit,
    modifier: Modifier = Modifier,
    onBack: (() -> Unit)? = null,
    /** Lets the content run under a see-through bar, whose title fades in while scrolling. */
    immersive: Boolean = false,
    message: UiText? = null,
    onMessageShown: () -> Unit = {},
    subtitle: @Composable () -> Unit = {},
    actions: @Composable RowScope.() -> Unit = {},
    floatingActionButton: @Composable () -> Unit = {},
    content: @Composable (PaddingValues) -> Unit,
) {
    val snackbar = remember { SnackbarHostState() }
    val context = LocalContext.current
    LaunchedEffect(message) {
        if (message != null) {
            snackbar.showSnackbar(message.resolve(context))
            onMessageShown()
        }
    }
    val scroll = TopAppBarDefaults.pinnedScrollBehavior()
    Scaffold(
        modifier = if (immersive) modifier.nestedScroll(scroll.nestedScrollConnection) else modifier,
        topBar = {
            TopAppBar(
                title = {
                    Column(if (immersive) Modifier.graphicsLayer { alpha = scroll.state.overlappedFraction } else Modifier) {
                        Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        subtitle()
                    }
                },
                navigationIcon = {
                    if (onBack != null) {
                        ActionIcon(R.drawable.ic_arrow_back, stringResource(R.string.back), onBack)
                    } else {
                        ActionIcon(R.drawable.ic_menu, stringResource(R.string.menu), onMenu)
                    }
                },
                actions = actions,
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = if (immersive) Color.Transparent else MaterialTheme.colorScheme.surface,
                    scrolledContainerColor = MaterialTheme.colorScheme.surface,
                ),
                scrollBehavior = scroll.takeIf { immersive },
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
        floatingActionButton = floatingActionButton,
        content = content,
    )
}

@Composable
fun SectionHeader(title: String, modifier: Modifier = Modifier, action: String? = null, onAction: () -> Unit = {}) {
    Row(modifier.fillMaxWidth().height(40.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(title, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
        if (action != null) TextButton(onClick = onAction) { Text(action) }
    }
}

@Composable
fun Loading(label: String, modifier: Modifier = Modifier) {
    Column(
        modifier.fillMaxSize().padding(32.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        CircularProgressIndicator()
        Spacer(Modifier.height(16.dp))
        Text(label, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
    }
}

/** Empty or failed state that says what to do next. */
@Composable
fun EmptyState(
    @DrawableRes icon: Int,
    title: String,
    modifier: Modifier = Modifier,
    body: String? = null,
    action: String? = null,
    onAction: () -> Unit = {},
) {
    Column(
        modifier.fillMaxSize().padding(32.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        AppIcon(icon, null, Modifier.size(48.dp), MaterialTheme.colorScheme.outline)
        Spacer(Modifier.height(16.dp))
        Text(title, style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
        if (body != null) {
            Spacer(Modifier.height(4.dp))
            Text(
                body,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
        }
        if (action != null) {
            Spacer(Modifier.height(20.dp))
            Button(onClick = onAction) { Text(action) }
        }
    }
}

/** Shown above content that is still useful, for example a list that failed to refresh. */
@Composable
fun ErrorBanner(message: String, modifier: Modifier = Modifier) {
    Surface(modifier.fillMaxWidth(), MaterialTheme.shapes.small, MaterialTheme.colorScheme.errorContainer) {
        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            AppIcon(R.drawable.ic_error, null, Modifier.size(20.dp))
            Spacer(Modifier.width(12.dp))
            Text(message, style = MaterialTheme.typography.bodyMedium)
        }
    }
}

/** [url] is an address, or whatever else the image loader knows. */
@Composable
fun Poster(url: Any?, title: String, modifier: Modifier = Modifier, corner: Dp = 10.dp) {
    Box(
        modifier
            .clip(RoundedCornerShape(corner))
            .background(MaterialTheme.colorScheme.surfaceContainerHigh),
        contentAlignment = Alignment.Center,
    ) {
        // Sits under the image, so it shows while loading and when there is no artwork.
        Text(
            title,
            Modifier.padding(8.dp),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            maxLines = 4,
            overflow = TextOverflow.Ellipsis,
        )
        AsyncImage(
            model = url.takeIf { it != "" },
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier.matchParentSize(),
        )
    }
}

@Composable
fun Tag(
    text: String,
    modifier: Modifier = Modifier,
    color: Color = MaterialTheme.colorScheme.onSurfaceVariant,
    container: Color = MaterialTheme.colorScheme.surfaceContainerHighest,
) {
    Text(
        text,
        modifier.clip(RoundedCornerShape(6.dp)).background(container).padding(horizontal = 6.dp, vertical = 2.dp),
        style = MaterialTheme.typography.labelSmall,
        color = color,
        maxLines = 1,
    )
}

/** Lets the user switch between servers of the same type; hidden when there is only one. */
@Composable
fun ServerPicker(servers: List<ServerConfig>, selected: ServerConfig?, onSelect: (ServerConfig) -> Unit) {
    if (servers.size < 2) return
    var open by remember { mutableStateOf(false) }
    Box {
        Row(
            Modifier.clip(RoundedCornerShape(6.dp)).clickable { open = true },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                selected?.displayName.orEmpty(),
                Modifier.weight(1f, false),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            AppIcon(R.drawable.ic_expand_more, stringResource(R.string.choose_server), Modifier.size(20.dp))
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            servers.forEach { s ->
                DropdownMenuItem(text = { Text(s.displayName) }, onClick = { open = false; onSelect(s) })
            }
        }
    }
}

val ServerType.icon: Int
    @DrawableRes get() = when (this) {
        ServerType.SONARR -> R.drawable.ic_tv
        ServerType.RADARR -> R.drawable.ic_movie
        ServerType.JACKETT, ServerType.PROWLARR -> R.drawable.ic_search
        ServerType.EMBY, ServerType.JELLYFIN, ServerType.PLEX -> R.drawable.ic_live_tv
        ServerType.BAZARR -> R.drawable.ic_subtitles
        ServerType.SEERR -> R.drawable.ic_playlist_add
        ServerType.IMMICH -> R.drawable.ic_photo
        ServerType.PAPERLESS -> R.drawable.ic_description
        ServerType.UNRAID -> R.drawable.ic_storage
        ServerType.QBITTORRENT, ServerType.SABNZBD -> R.drawable.ic_download
        ServerType.LIDARR -> R.drawable.ic_music
        ServerType.HOME_ASSISTANT -> R.drawable.ic_lightbulb
        ServerType.UPTIME_KUMA -> R.drawable.ic_monitoring
        ServerType.ADGUARD, ServerType.PIHOLE -> R.drawable.ic_shield
        ServerType.PROXMOX -> R.drawable.ic_computer
    }

/** A filter whose values are in a menu. */
@Composable
fun MenuChip(label: String, selected: Boolean, items: @Composable (close: () -> Unit) -> Unit) {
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
fun CheckItem(label: String, checked: Boolean, onClick: () -> Unit) = DropdownMenuItem(
    { Text(label) },
    onClick,
    trailingIcon = { if (checked) AppIcon(R.drawable.ic_check, stringResource(R.string.selected), Modifier.size(20.dp)) },
)

/** A closed list to choose one value from. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun <T : Any> ChoiceField(
    label: String,
    options: List<T>,
    selected: T?,
    name: @Composable (T) -> String,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
    icon: ((T) -> Int)? = null,
) {
    var open by remember { mutableStateOf(false) }
    ExposedDropdownMenuBox(open, { open = it }, modifier) {
        OutlinedTextField(
            selected?.let { name(it) }.orEmpty(),
            {},
            Modifier.menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable).fillMaxWidth(),
            readOnly = true,
            singleLine = true,
            label = { Text(label) },
            leadingIcon = if (icon != null && selected != null) ({ AppIcon(icon(selected), null) }) else null,
            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(open) },
        )
        ExposedDropdownMenu(open, { open = false }) {
            options.forEach { option ->
                DropdownMenuItem(
                    text = { Text(name(option)) },
                    leadingIcon = if (icon != null) ({ AppIcon(icon(option), null) }) else null,
                    onClick = { open = false; onSelect(option) },
                )
            }
        }
    }
}

@Composable
fun SwitchRow(
    title: String,
    checked: Boolean,
    onChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    body: String? = null,
    enabled: Boolean = true,
) {
    Row(
        modifier.fillMaxWidth().toggleable(checked, enabled, Role.Switch, onValueChange = onChange).padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            if (body != null) {
                Text(body, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        Spacer(Modifier.width(16.dp))
        Switch(checked, null, enabled = enabled)
    }
}

/** Asks before something that is hard to undo. */
@Composable
fun ConfirmDialog(
    title: String,
    body: String,
    confirm: String,
    onDismiss: () -> Unit,
    dangerous: Boolean = true,
    extra: @Composable () -> Unit = {},
    onConfirm: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column {
                Text(body)
                extra()
            }
        },
        confirmButton = {
            TextButton({ onDismiss(); onConfirm() }) {
                Text(confirm, color = if (dangerous) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary)
            }
        },
        dismissButton = { TextButton(onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

/** One fact: what it is, and its value. */
@Composable
fun FactRow(label: String, value: String, modifier: Modifier = Modifier) {
    if (value.isBlank()) return
    Row(modifier.fillMaxWidth().padding(vertical = 6.dp)) {
        Text(
            label,
            Modifier.weight(0.4f),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.width(12.dp))
        Text(value, Modifier.weight(0.6f), style = MaterialTheme.typography.bodyMedium)
    }
}

/** A card with the app's usual look. */
@Composable
fun Panel(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Surface(modifier.fillMaxWidth(), MaterialTheme.shapes.medium, MaterialTheme.colorScheme.surfaceContainer) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) { content() }
    }
}
