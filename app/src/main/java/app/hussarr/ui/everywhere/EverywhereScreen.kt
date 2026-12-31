package app.hussarr.ui.everywhere

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import app.hussarr.R
import app.hussarr.data.ServerType
import app.hussarr.net.ImmichImage
import app.hussarr.net.PaperThumbnail
import app.hussarr.net.PhotoSize
import app.hussarr.ui.common.ActionIcon
import app.hussarr.ui.common.AppIcon
import app.hussarr.ui.common.AppScaffold
import app.hussarr.ui.common.EmptyState
import app.hussarr.ui.common.ErrorBanner
import app.hussarr.ui.common.Poster
import app.hussarr.ui.common.SectionHeader
import app.hussarr.ui.common.formatDate
import app.hussarr.ui.photos.photoLabel
import app.hussarr.ui.plex.facts
import app.hussarr.ui.plex.image
import app.hussarr.ui.proxmox.icon
import app.hussarr.ui.proxmox.kind
import app.hussarr.ui.smarthome.stateText
import coil.compose.AsyncImage

@Composable
fun EverywhereScreen(onClose: () -> Unit, onOpen: (Hit) -> Unit, vm: EverywhereViewModel = viewModel()) {
    val state by vm.state.collectAsStateWithLifecycle()
    EverywhereContent(state, vm::search, onClose, onOpen)
}

@Composable
fun EverywhereContent(state: EverywhereUiState, onSearch: (String) -> Unit, onClose: () -> Unit, onOpen: (Hit) -> Unit) {
    BackHandler(onBack = onClose)
    val focus = remember { FocusRequester() }
    // Not when coming back from something that was found.
    LaunchedEffect(Unit) { if (state.text.isEmpty()) focus.requestFocus() }
    AppScaffold(stringResource(R.string.search_everywhere), {}, onBack = onClose) { padding ->
        Column(Modifier.padding(padding)) {
            OutlinedTextField(
                state.text, onSearch, Modifier.fillMaxWidth().padding(horizontal = 16.dp).focusRequester(focus),
                placeholder = { Text(stringResource(R.string.search_everywhere_hint), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                leadingIcon = { AppIcon(R.drawable.ic_search, null) },
                trailingIcon = { if (state.text.isNotEmpty()) ActionIcon(R.drawable.ic_close, stringResource(R.string.clear), { onSearch("") }) },
                singleLine = true, shape = MaterialTheme.shapes.extraLarge, keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            )
            if (state.waiting > 0) LinearProgressIndicator(Modifier.fillMaxWidth().padding(horizontal = 32.dp, vertical = 6.dp)) else Spacer(Modifier.size(16.dp))
            Results(state, onOpen)
        }
    }
}

@Composable
private fun Results(state: EverywhereUiState, onOpen: (Hit) -> Unit) {
    when {
        state.types.isEmpty() -> return EmptyState(R.drawable.ic_search, stringResource(R.string.nothing_to_search), body = stringResource(R.string.nothing_to_search_body))
        state.shownFor.isEmpty() -> return
        state.hits.isEmpty() && state.failed.isEmpty() && state.waiting == 0 -> return EmptyState(R.drawable.ic_search, stringResource(R.string.no_matches))
    }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
        val side = Modifier.padding(horizontal = 16.dp)
        fun section(title: Int, list: List<Hit>) {
            if (list.isEmpty()) return
            item("title-$title") { SectionHeader(stringResource(title), side.padding(top = 8.dp)) }
            items(list) { HitRow(it) { onOpen(it) } }
        }
        val titles = state.hits.filterIsInstance<Hit.Title>()
        section(R.string.nav_series, titles.filter { it.server.serverType == ServerType.SONARR })
        section(R.string.nav_movies, titles.filter { it.server.serverType == ServerType.RADARR })
        section(R.string.nav_music, state.hits.filterIsInstance<Hit.Music>())
        section(R.string.nav_plex, state.hits.filterIsInstance<Hit.Plex>())
        section(R.string.nav_documents, state.hits.filterIsInstance<Hit.Document>())
        val pictures = state.hits.filterIsInstance<Hit.Picture>()
        if (pictures.isNotEmpty()) {
            item("pictures") {
                SectionHeader(stringResource(R.string.nav_photos), side.padding(top = 8.dp), stringResource(R.string.see_all)) { onOpen(pictures.first()) }
                LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(pictures) { p ->
                        AsyncImage(
                            ImmichImage(p.server, p.photo.id, PhotoSize.THUMBNAIL), photoLabel(p.photo),
                            Modifier.size(108.dp).clip(MaterialTheme.shapes.small).background(MaterialTheme.colorScheme.surfaceContainerHigh).clickable { onOpen(p) },
                            contentScale = ContentScale.Crop,
                        )
                    }
                }
            }
        }
        section(R.string.nav_smart_home, state.hits.filterIsInstance<Hit.Device>())
        section(R.string.nav_proxmox, state.hits.filterIsInstance<Hit.Guest>())
        items(state.failed) { s -> ErrorBanner(stringResource(R.string.search_failed_at, s.displayName), side.padding(top = 8.dp)) }
    }
}

@Composable
private fun HitRow(hit: Hit, onClick: () -> Unit) {
    val (title, text) = when (hit) {
        is Hit.Title -> hit.item.title to listOf(hit.item.year.takeIf { it > 0 }?.toString().orEmpty(), hit.item.studio).filter { it.isNotBlank() }.joinToString(" · ")
        is Hit.Music -> hit.artist.name to stringResource(R.string.tracks_of, hit.artist.tracks, hit.artist.tracksExpected)
        is Hit.Plex -> hit.item.title to hit.item.facts()
        is Hit.Document -> hit.document.title.ifBlank { stringResource(R.string.no_title) } to hit.document.created?.let(::formatDate).orEmpty()
        is Hit.Device -> hit.entity.name to listOf(hit.entity.area, stateText(hit.entity)).filter { it.isNotBlank() }.joinToString(" · ")
        is Hit.Guest -> hit.guest.name to hit.guest.kind()
        is Hit.Picture -> return
    }
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        when (hit) {
            is Hit.Title -> Poster(hit.item.poster, "", Modifier.width(44.dp).aspectRatio(2f / 3f), 6.dp)
            is Hit.Music -> Poster(hit.artist.poster, "", Modifier.size(44.dp), 6.dp)
            is Hit.Plex -> Poster(hit.item.image(hit.server), "", Modifier.width(44.dp).aspectRatio(2f / 3f), 6.dp)
            is Hit.Document -> AsyncImage(
                PaperThumbnail(hit.server, hit.document.id), null,
                Modifier.size(44.dp, 58.dp).clip(MaterialTheme.shapes.extraSmall).background(MaterialTheme.colorScheme.surfaceContainerHigh), contentScale = ContentScale.Crop,
            )
            else -> Box(Modifier.size(44.dp), Alignment.Center) { AppIcon(if (hit is Hit.Guest) hit.guest.icon else R.drawable.ic_lightbulb, null, tint = MaterialTheme.colorScheme.primary) }
        }
        Spacer(Modifier.width(14.dp))
        Column {
            Text(title, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (text.isNotBlank()) Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}
