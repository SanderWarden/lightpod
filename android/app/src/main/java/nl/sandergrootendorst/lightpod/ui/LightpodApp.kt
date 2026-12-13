package nl.sandergrootendorst.lightpod.ui

import androidx.activity.compose.BackHandler
import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsBottomHeight
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.flow.drop
import nl.sandergrootendorst.lightpod.Library
import nl.sandergrootendorst.lightpod.Playback
import nl.sandergrootendorst.lightpod.R

// Tegenhanger van ContentView.swift: de drie tabbladen.

private enum class Destination(@StringRes val title: Int, val icon: ImageVector) {
    Episodes(R.string.tab_episodes, LightpodIcons.Inbox),
    Podcasts(R.string.tab_podcasts, LightpodIcons.Antenna),
    Playlist(R.string.tab_playlist, LightpodIcons.QueueMusic),
}

@Composable
fun LightpodApp(library: Library, playback: Playback) {
    LightpodTheme {
        var destination by rememberSaveable { mutableStateOf(Destination.Episodes) }
        val scope = rememberCoroutineScope()
        val catalog = remember(library) { CatalogState(library, scope) }

        LaunchedEffect(library) { library.loadIfNeeded() }
        LaunchedEffect(catalog) {
            snapshotFlow { library.archiveVersion }.drop(1).collect { catalog.archiveChanged() }
        }

        fun select(item: Destination) {
            library.listDate = System.currentTimeMillis()
            destination = item
        }

        // Android-terugknop: op een podcastpagina terug naar de lijst; op een ander tabblad
        // eerst terug naar Episodes; op Episodes sluit de app.
        BackHandler(enabled = destination != Destination.Episodes) {
            if (destination == Destination.Podcasts && catalog.feedTitle != null) catalog.back()
            else select(Destination.Episodes)
        }

        // Het afspeelblad ligt over de tabbladen heen; de terugknop sluit het.
        var playerOpen by rememberSaveable { mutableStateOf(false) }
        val showsPlayer = playerOpen && playback.episode != null
        BackHandler(enabled = showsPlayer) { playerOpen = false }

        Box(
            Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background)
        ) {
            Column(
                Modifier
                    .fillMaxSize()
                    .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))
            ) {
                // Een kleine kop met de naam van het tabblad; op Episodes met de verversknop.
                // Op een podcastpagina heeft die pagina zijn eigen kop (terug).
                if (!(destination == Destination.Podcasts && catalog.feedTitle != null)) {
                    Header(destination, library)
                }
                Box(Modifier.weight(1f).fillMaxWidth()) {
                    when {
                        destination == Destination.Episodes ->
                            EpisodesScreen(library, playback, onAddPodcasts = { select(Destination.Podcasts) })
                        !library.isLoaded -> Box(Modifier.padding(top = 24.dp)) {
                            Progress(stringResource(R.string.loading_library))
                        }
                        // Na kiezen blijf je op dit tabblad; de spelerbalk onderaan laat zien wat speelt (iOS a1a3bff).
                        destination == Destination.Podcasts -> CatalogScreen(library, catalog, playback, playback::select)
                        // Vanuit de playlist kiezen: na afloop volgt de volgende.
                        else -> PlaylistScreen(library, playback) { episode -> playback.playFromPlaylist(episode, library) }
                    }
                }
                PlayerBar(playback, onOpen = { playerOpen = true })
                // De tabbladen onderaan, zoals in ontwerp B.
                Column(Modifier.fillMaxWidth().background(Color.Black)) {
                    Box(Modifier.fillMaxWidth().height(0.5.dp).background(TabBorder))
                    Row(Modifier.fillMaxWidth().padding(top = 4.dp).selectableGroup()) {
                        Destination.entries.forEach { item ->
                            TabButton(item, selected = item == destination) { select(item) }
                        }
                    }
                    Spacer(Modifier.windowInsetsBottomHeight(WindowInsets.safeDrawing))
                }
            }
            if (showsPlayer) PlayerSheet(playback, library, onClose = { playerOpen = false })
        }
    }
}

@Composable
private fun Header(destination: Destination, library: Library) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 52.dp).padding(start = 16.dp, end = 6.dp, top = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            stringResource(destination.title),
            fontSize = 22.sp,
            lineHeight = 28.sp,
            fontWeight = FontWeight.Bold,
            color = Color.White,
            modifier = Modifier.weight(1f).semantics { heading() },
        )
        if (destination == Destination.Episodes) {
            val label = stringResource(if (library.refreshing) R.string.stop_refreshing else R.string.check_for_new_episodes)
            val enabled = library.refreshing || library.follows.isNotEmpty()
            Box(
                Modifier
                    .size(48.dp)
                    .clip(CircleShape)
                    .clickable(enabled = enabled, role = Role.Button) { library.toggleRefresh() }
                    .semantics { contentDescription = label },
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    if (library.refreshing) LightpodIcons.Stop else LightpodIcons.Refresh,
                    contentDescription = null,
                    tint = if (enabled) Color.White else MetaGray,
                    modifier = Modifier.size(20.dp),
                )
            }
        }
    }
}

private val TabBorder = Color(0xFF2C2C2E)

// Ontwerp B: pictogram met het woord eronder, mint als het gekozen is.
@Composable
private fun RowScope.TabButton(destination: Destination, selected: Boolean, onClick: () -> Unit) {
    Column(
        modifier = Modifier
            .weight(1f)
            .heightIn(min = 52.dp)
            .selectable(selected = selected, role = Role.Tab, onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(3.dp, Alignment.CenterVertically),
    ) {
        val color = if (selected) Mint else MetaGray
        Icon(destination.icon, contentDescription = null, tint = color, modifier = Modifier.size(22.dp))
        Text(
            text = stringResource(destination.title),
            fontSize = 10.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            color = color,
        )
    }
}
