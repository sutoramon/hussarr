package app.hussarr.ui.dashboard

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.hussarr.R
import app.hussarr.data.HomeLayout
import app.hussarr.data.HomeSection
import app.hussarr.data.ServerConfig
import app.hussarr.data.ServerType
import app.hussarr.ui.common.AppScaffold
import app.hussarr.ui.common.Panel
import app.hussarr.ui.common.ReorderList
import app.hussarr.ui.common.SectionHeader
import app.hussarr.ui.common.SwitchRow

/** Order and visibility of everything on the first page. Changes apply at once. */
@Composable
fun CustomizeScreen(layout: HomeLayout, servers: List<ServerConfig>, onChange: ((HomeLayout) -> HomeLayout) -> Unit, onBack: () -> Unit) {
    BackHandler(onBack = onBack)
    val types = servers.map { it.serverType }.toSet()
    AppScaffold(
        stringResource(R.string.customize_home),
        {},
        onBack = onBack,
        actions = { TextButton({ onChange { HomeLayout() } }) { Text(stringResource(R.string.reset)) } },
    ) { padding ->
        Column(
            Modifier.padding(padding).verticalScroll(rememberScrollState()).padding(start = 16.dp, end = 16.dp, bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                stringResource(R.string.customize_hint),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            SectionHeader(stringResource(R.string.sections))
            Panel {
                ReorderList(
                    // Sections without a server for them would stay empty anyway.
                    layout.order.filter { it.needs == null || it.needs!!.any(types::contains) },
                    { it.name },
                    { stringResource(it.label) },
                    layout::shows,
                    { s -> onChange { it.toggle(s) } },
                    { s, by -> onChange { it.moveVisibly(s, by, types) } },
                )
            }
            SectionHeader(stringResource(R.string.services))
            Panel {
                SwitchRow(stringResource(R.string.compact_tiles), layout.compactTiles, { on -> onChange { it.copy(compactTiles = on) } })
            }
            Panel {
                ReorderList(
                    layout.arrange(servers),
                    { it.id },
                    { it.displayName },
                    { it.id !in layout.hiddenTiles },
                    { s -> onChange { it.toggleTile(s.id) } },
                    { s, by -> onChange { it.moveTile(servers, s.id, by) } },
                )
            }
        }
    }
}

/** One place up or down among the sections that are listed, jumping over those that are not. */
private fun HomeLayout.moveVisibly(section: HomeSection, by: Int, types: Set<ServerType>): HomeLayout {
    var next = move(section, by)
    while (true) {
        val passed = next.order.getOrNull(next.order.indexOf(section) - by) ?: return next
        val listed = passed.needs?.any(types::contains) ?: true
        val further = next.move(section, by)
        if (listed || passed == section || further == next) return next
        next = further
    }
}

internal val HomeSection.label: Int
    get() = when (this) {
        HomeSection.NEWEST -> R.string.newly_added
        HomeSection.PLAYING -> R.string.now_playing
        HomeSection.SERVICES -> R.string.services
        HomeSection.SYSTEM -> R.string.server_load
        HomeSection.WAKE -> R.string.wake_up
        HomeSection.BOOKMARKS -> R.string.nav_bookmarks
        HomeSection.SMART_HOME -> R.string.nav_smart_home
        HomeSection.DOWNLOADS -> R.string.active_downloads
        HomeSection.RECENT -> R.string.recently_added
        HomeSection.UPCOMING -> R.string.upcoming
        HomeSection.PHOTOS -> R.string.latest_photos
        HomeSection.STORAGE -> R.string.storage
        HomeSection.HISTORY -> R.string.history
    }

/** Services that can fill the section, or null for every one. */
internal val HomeSection.needs: Set<ServerType>?
    get() = when (this) {
        HomeSection.SERVICES, HomeSection.WAKE, HomeSection.BOOKMARKS -> null
        HomeSection.NEWEST, HomeSection.RECENT, HomeSection.HISTORY -> setOf(ServerType.SONARR, ServerType.RADARR)
        HomeSection.UPCOMING -> setOf(ServerType.SONARR)
        HomeSection.PLAYING -> setOf(ServerType.EMBY, ServerType.JELLYFIN, ServerType.PLEX)
        HomeSection.DOWNLOADS -> setOf(ServerType.QBITTORRENT, ServerType.SABNZBD)
        HomeSection.PHOTOS -> setOf(ServerType.IMMICH)
        HomeSection.SMART_HOME -> setOf(ServerType.HOME_ASSISTANT)
        HomeSection.SYSTEM, HomeSection.STORAGE -> setOf(ServerType.UNRAID)
    }
