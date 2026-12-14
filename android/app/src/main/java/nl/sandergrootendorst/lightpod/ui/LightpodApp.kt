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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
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
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.flow.drop
import kotlin.math.abs
import nl.sandergrootendorst.lightpod.Library
import nl.sandergrootendorst.lightpod.Playback
import nl.sandergrootendorst.lightpod.R

// Tegenhanger van ContentView.swift: de drie tabbladen.

private enum class Destination(@StringRes val title: Int) {
    Episodes(R.string.tab_episodes),
    Podcasts(R.string.tab_shows),
    Playlist(R.string.tab_playlists),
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

        Column(
            Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background)
                .dismissKeyboardOnSwipeDown(enabled = catalog.searching) { focus.clearFocus() }
        ) {
            Column(
                Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal)),
            ) {
                // De naam van het tabblad als grote titel bovenaan (sinds iOS 21e6f63).
                Box(Modifier.fillMaxWidth().padding(start = 24.dp, end = 24.dp, top = 12.dp), contentAlignment = Alignment.TopCenter) {
                    Text(
                        stringResource(destination.title),
                        style = MaterialTheme.typography.headlineMedium,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.content().semantics { heading() },
                    )
                }
                Box(
                    Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .graphicsLayer { translationX = backProgress * 36.dp.toPx() },
                ) {
                    when {
                        destination == Destination.Episodes ->
                            EpisodesScreen(library, playback, onAddPodcasts = { select(Destination.Podcasts) })
                        !library.isLoaded -> Box(Modifier.padding(top = 24.dp)) {
                            Progress(stringResource(R.string.loading_library))
                        }
                        // Na kiezen blijf je op dit tabblad; de minispeler onderaan laat zien wat speelt (iOS a1a3bff).
                        destination == Destination.Podcasts -> CatalogScreen(library, catalog, playback)
                        // Vanuit de playlist kiezen: na afloop volgt de volgende.
                        else -> PlaylistScreen(library, playback) { episode -> playback.playFromPlaylist(episode, library) }
                    }
                }
            }
            // De minispeler onder elk tabblad, en daaronder de tabbladen (sinds iOS 5185960).
            MiniPlayer(playback)
            HorizontalDivider()
            // De tabbladen zorgen voor de ruimte onderaan: de navigatiebalk, of het toetsenbord als dat open is.
            Row(
                Modifier
                    .fillMaxWidth()
                    .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal))
                    .selectableGroup(),
            ) {
                Destination.entries.forEach { item ->
                    TabButton(item, selected = item == destination) { select(item) }
                }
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

// Zoals tabButton in ContentView.swift: lichte teal achtergrond en een teal streep van 3 punten boven het gekozen tabblad
// (sinds iOS 5185960 staan de tabbladen onderaan, met de streep aan de bovenkant).
@Composable
private fun RowScope.TabButton(destination: Destination, selected: Boolean, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .weight(1f)
            .heightIn(min = 48.dp)
            .background(if (selected) Teal.copy(alpha = 0.10f) else Color.Transparent)
            .drawBehind {
                if (selected) {
                    val line = 3.dp.toPx()
                    drawRect(Teal, topLeft = Offset.Zero, size = Size(size.width, line))
                }
            }
            .selectable(selected = selected, role = Role.Tab, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = stringResource(destination.title),
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
            color = if (selected) MaterialTheme.colorScheme.onBackground
            else Secondary,
        )
    }
}
