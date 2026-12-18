package nl.sandergrootendorst.lightpod.ui

import android.animation.ValueAnimator
import androidx.activity.BackEventCompat
import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.ui.graphics.graphicsLayer
import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import kotlin.math.abs
import nl.sandergrootendorst.lightpod.Library
import nl.sandergrootendorst.lightpod.Message
import nl.sandergrootendorst.lightpod.Playback
import nl.sandergrootendorst.lightpod.PlaybackSource
import nl.sandergrootendorst.lightpod.R
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.role
import androidx.compose.ui.unit.sp

// Tegenhanger van ContentView.swift: de drie tabbladen, in Ralfs ontwerp (op iOS en Android gelijk).

private enum class Destination(@StringRes val title: Int, val icon: ImageVector) {
    Episodes(R.string.tab_episodes, LightpodIcons.Inbox),
    Podcasts(R.string.tab_shows, LightpodIcons.Antenna),
    Playlist(R.string.tab_playlists, LightpodIcons.QueueMusic),
}

@Composable
fun LightpodApp(library: Library, playback: Playback) {
    LightpodTheme {
        var destination by rememberSaveable { mutableStateOf(Destination.Episodes) }
        val scope = rememberCoroutineScope()
        val context = androidx.compose.ui.platform.LocalContext.current
        val catalog = remember(library) {
            CatalogState(library, scope, context.getSharedPreferences("catalog", android.content.Context.MODE_PRIVATE))
        }

        LaunchedEffect(library) { library.loadIfNeeded() }
        LaunchedEffect(catalog) {
            snapshotFlow { library.archiveVersion }.drop(1).collect { catalog.archiveChanged() }
        }

        val focus = LocalFocusManager.current

        fun select(item: Destination) {
            library.listDate = System.currentTimeMillis()
            // Van tabblad wisselen sluit het toetsenbord (sinds iOS c73fe4c).
            if (item != destination) focus.clearFocus()
            destination = item
        }

        // Android-terugknop: op een podcastpagina terug naar de lijst; op een ander tabblad
        // eerst terug naar Episodes; op Episodes sluit de app.
        var backProgress by remember { mutableFloatStateOf(0f) }
        PredictiveBackHandler(enabled = destination != Destination.Episodes) { events ->
            val motionEnabled = ValueAnimator.areAnimatorsEnabled()
            try {
                events.collect { event ->
                    if (motionEnabled) {
                        val direction = if (event.swipeEdge == BackEventCompat.EDGE_RIGHT) -1 else 1
                        backProgress = direction * event.progress
                    }
                }
                if (destination == Destination.Podcasts && catalog.feedTitle != null) catalog.back()
                else select(Destination.Episodes)
            } finally {
                backProgress = 0f
            }
        }

        // Edit op de playlist (sinds iOS 3704d72): alleen op dat tabblad en vanaf twee afleveringen.
        var playlistEditing by rememberSaveable { mutableStateOf(false) }
        val canEditPlaylist = destination == Destination.Playlist && library.playlist.size > 1
        LaunchedEffect(canEditPlaylist) { if (!canEditPlaylist) playlistEditing = false }

        // "Downloads (n)" in de kop van Episodes: alleen de downloads (sinds iOS b29ff40). Zijn er geen downloads
        // meer, dan gaat het weer uit.
        var onlyDownloads by rememberSaveable { mutableStateOf(false) }
        LaunchedEffect(library.saved.isEmpty()) { if (library.saved.isEmpty()) onlyDownloads = false }

        // Het afspeelblad ligt over de tabbladen heen; de terugknop sluit het eerst.
        var playerOpen by rememberSaveable { mutableStateOf(false) }
        val showsPlayer = playerOpen && playback.episode != null
        BackHandler(enabled = showsPlayer) { playerOpen = false }

        // "Recently played" (sinds iOS 66903e2): een blad over alles heen; de terugknop sluit het eerst.
        var recentPlaysOpen by rememberSaveable { mutableStateOf(false) }
        BackHandler(enabled = recentPlaysOpen) { recentPlaysOpen = false }

        Box(
            Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background)
        ) {
            Column(
                Modifier
                    .fillMaxSize()
                    .dismissKeyboardOnSwipeDown(enabled = catalog.searching) { focus.clearFocus() }
            ) {
                Column(
                    Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal)),
                ) {
                    // Een kleine kop met de naam van het tabblad; op Episodes met de verversknop.
                    // Een podcastpagina heeft zijn eigen kop (Terug, Follow).
                    if (!(destination == Destination.Podcasts && catalog.feedTitle != null)) {
                        Header(
                            destination,
                            library,
                            editing = if (canEditPlaylist) playlistEditing else null,
                            onEdit = { playlistEditing = !playlistEditing },
                            onlyDownloads = onlyDownloads,
                            onToggleDownloads = { onlyDownloads = !onlyDownloads },
                            onRecentlyPlayed = { recentPlaysOpen = true },
                        )
                    }
                    Box(
                        Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .graphicsLayer { translationX = backProgress * 36.dp.toPx() },
                    ) {
                        val loadError = library.loadError
                        when {
                            // Kon de bibliotheek niet open, dan de melding met "Try again", op elk tabblad (sinds iOS f81db92).
                            loadError != null -> LibraryUnavailable(loadError) { scope.launch { library.loadIfNeeded() } }
                            destination == Destination.Episodes ->
                                EpisodesScreen(library, playback, onlyDownloads, onAddPodcasts = { select(Destination.Podcasts) })
                            // Shows en Playlists wachten niet tot de downloads op het toestel nagekeken zijn (sinds iOS f81db92).
                            !library.collectionsReady -> Box(Modifier.padding(top = 24.dp)) {
                                Progress(stringResource(R.string.loading_library))
                            }
                            // Na kiezen blijf je op dit tabblad; de spelerbalk onderaan laat zien wat speelt (iOS a1a3bff).
                            destination == Destination.Podcasts -> CatalogScreen(library, catalog, playback)
                            // Vanuit de playlist kiezen: na afloop volgt de volgende.
                            else -> PlaylistScreen(library, playback, editing = playlistEditing && canEditPlaylist) { episode ->
                                playback.select(episode, PlaybackSource.Playlist)
                            }
                        }
                    }
                }
                // De platte spelerbalk, en daaronder de tabbladen met pictogram en naam (ontwerp B).
                PlayerBar(playback, onOpen = { playerOpen = true })
                // De tabbladen zorgen voor de ruimte onderaan: de navigatiebalk, of het toetsenbord als dat open is.
                Column(
                    Modifier
                        .fillMaxWidth()
                        .background(Color.Black)
                        .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal)),
                ) {
                    Box(Modifier.fillMaxWidth().height(0.5.dp).background(BarBorder))
                    Row(Modifier.fillMaxWidth().padding(top = 4.dp).selectableGroup()) {
                        Destination.entries.forEach { item ->
                            TabButton(item, selected = item == destination) { select(item) }
                        }
                    }
                }
            }
            if (showsPlayer) {
                PlayerSheet(playback, library, onClose = { playerOpen = false }, onOpenShow = { episode ->
                    // Tikken op de podcast in het afspeelblad opent zijn pagina op Shows (requestedShow op iOS, sinds b29ff40).
                    val feed = episode.feedURL ?: return@PlayerSheet
                    playerOpen = false
                    select(Destination.Podcasts)
                    focus.clearFocus()
                    catalog.open(feed, episode.show)
                })
            }
            if (recentPlaysOpen) {
                RecentlyPlayedSheet(playback, library, onClose = { recentPlaysOpen = false })
            }
        }
    }
}

/**
 * De kop bovenaan: de naam van het tabblad, op Episodes de klok voor "Recently played", "Downloads (n)" en de knop
 * om te verversen of te stoppen, en op Playlists vanaf twee afleveringen Edit/Done ([editing] is dan niet null).
 */
@Composable
private fun Header(
    destination: Destination,
    library: Library,
    editing: Boolean?,
    onEdit: () -> Unit,
    onlyDownloads: Boolean,
    onToggleDownloads: () -> Unit,
    onRecentlyPlayed: () -> Unit,
) {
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
        if (editing != null) {
            TextButton(onClick = onEdit, colors = ButtonDefaults.textButtonColors(contentColor = Mint)) {
                Text(
                    stringResource(if (editing) R.string.done else R.string.edit),
                    fontSize = 17.sp,
                    fontWeight = if (editing) FontWeight.SemiBold else FontWeight.Normal,
                )
            }
        }
        // Sinds iOS 66903e2: een kleine grijze klok opent "Recently played".
        if (destination == Destination.Episodes) {
            val label = stringResource(R.string.recently_played)
            Box(
                Modifier
                    .size(48.dp)
                    .clickable(role = Role.Button, onClick = onRecentlyPlayed)
                    .semantics { contentDescription = label },
                contentAlignment = Alignment.Center,
            ) {
                Icon(LightpodIcons.History, contentDescription = null, tint = MetaGray, modifier = Modifier.size(14.dp))
            }
        }
        // Sinds iOS b29ff40: "Downloads (n)" zet de lijst op alleen downloads; aan is mint.
        if (destination == Destination.Episodes && library.saved.isNotEmpty()) {
            Box(
                Modifier
                    .heightIn(min = 48.dp)
                    .selectable(selected = onlyDownloads, role = Role.Button, onClick = onToggleDownloads)
                    .padding(horizontal = 8.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    stringResource(R.string.downloads_count, library.saved.size),
                    fontSize = 12.sp,
                    color = if (onlyDownloads) Mint else MetaGray,
                )
            }
        }
        // Sinds iOS b29ff40 tekst in plaats van het pictogram: "Pull to refresh", of "Cancel" tijdens verversen. De knop
        // staat er alleen als er iets te verversen is; TalkBack noemt hem zoals voorheen.
        if (destination == Destination.Episodes && (library.refreshing || library.follows.isNotEmpty())) {
            val label = stringResource(if (library.refreshing) R.string.stop_refreshing else R.string.check_for_new_episodes)
            Box(
                Modifier
                    .heightIn(min = 48.dp)
                    .widthIn(min = 48.dp)
                    .clickable(role = Role.Button) { library.toggleRefresh() }
                    .padding(horizontal = 10.dp)
                    .clearAndSetSemantics {
                        contentDescription = label
                        role = Role.Button
                    },
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    stringResource(if (library.refreshing) R.string.cancel else R.string.pull_to_refresh),
                    fontSize = 12.sp,
                    color = MetaGray,
                )
            }
        }
    }
}

/**
 * Zoals het veeggebaar in ContentView.swift (sinds iOS c73fe4c): staat het toetsenbord open voor het
 * zoekveld en veeg je duidelijk naar beneden (meer dan 24 punten, en vooral verticaal), dan gaat het dicht.
 * Het gebaar wordt alleen bekeken, niet afgepakt: de lijst scrollt gewoon mee.
 */
private fun Modifier.dismissKeyboardOnSwipeDown(enabled: Boolean, dismiss: () -> Unit): Modifier =
    if (!enabled) this else pointerInput(Unit) {
        val threshold = 24.dp.toPx()
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            while (true) {
                val change = awaitPointerEvent(PointerEventPass.Initial).changes.firstOrNull { it.id == down.id } ?: break
                if (!change.pressed) break
                val delta = change.position - down.position
                if (delta.y > threshold && delta.y > 1.5f * abs(delta.x)) {
                    dismiss()
                    break
                }
            }
        }
    }

// Ontwerp B: pictogram met de naam eronder, mint als het gekozen is.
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

/** De bibliotheek kon niet geopend worden (loadError op iOS, sinds f81db92): de melding en "Try again". */
@Composable
private fun LibraryUnavailable(error: Message, onRetry: () -> Unit) {
    Column(
        Modifier.fillMaxWidth().padding(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(error.text(), textAlign = TextAlign.Center)
        TextButton(onClick = onRetry, colors = ButtonDefaults.textButtonColors(contentColor = Mint)) {
            Text(stringResource(R.string.try_again))
        }
    }
}
