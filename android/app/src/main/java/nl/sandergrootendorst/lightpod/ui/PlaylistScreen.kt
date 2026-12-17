package nl.sandergrootendorst.lightpod.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import kotlinx.coroutines.launch
import nl.sandergrootendorst.lightpod.Episode
import nl.sandergrootendorst.lightpod.Library
import nl.sandergrootendorst.lightpod.Playback
import nl.sandergrootendorst.lightpod.R

// Tegenhanger van de Playlist-tab in ContentView.swift: de afleveringen in de volgorde van de playlist.
// Kies je er een, dan speelt hij vanuit de playlist (na afloop volgt de volgende).
// Naar links vegen toont "Remove from playlist" en Download (of Remove voor een download).
// Met Edit in de kop (vanaf twee afleveringen) sleep je ze aan de greep in een andere volgorde
// (sinds iOS 3704d72). Bij loslaten wordt de nieuwe volgorde bewaard.

@Composable
fun PlaylistScreen(library: Library, playback: Playback, editing: Boolean, select: (Episode) -> Unit) {
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val edge = with(LocalDensity.current) { 56.dp.toPx() }
    val maximumStep = with(LocalDensity.current) { 12.dp.toPx() }

    // Tijdens het slepen een eigen volgorde; bij loslaten gaat die naar de bibliotheek.
    var working by remember { mutableStateOf<List<Episode>?>(null) }
    var dragged by remember { mutableStateOf<String?>(null) }
    var dragDelta by remember { mutableFloatStateOf(0f) }
    // De playlist bij het begin van het slepen (sinds iOS a2cdfa2).
    var base by remember { mutableStateOf<List<String>?>(null) }
    // Na loslaten schuift de regel nog even naar zijn plek.
    var settling by remember { mutableStateOf<String?>(null) }
    val settle = remember { Animatable(0f) }
    val rows = working ?: library.playlist

    /** Ruilt de gesleepte regel met de buur zodra hij er half overheen is. */
    fun follow() {
        val id = dragged ?: return
        val list = working ?: return
        val from = list.indexOfFirst { it.id == id }
        val visible = listState.layoutInfo.visibleItemsInfo
        val current = visible.firstOrNull { it.key == id } ?: return
        // Nog niet opnieuw uitgelegd na de vorige ruil: wachten.
        if (current.index != from) return
        val top = current.offset + dragDelta
        val bottom = top + current.size
        val below = visible.firstOrNull { it.index == from + 1 && it.key is String }
        val above = visible.firstOrNull { it.index == from - 1 && it.key is String }
        when {
            below != null && from + 1 < list.size && bottom > below.offset + below.size / 2f -> {
                working = list.toMutableList().apply { add(from + 1, removeAt(from)) }
                dragDelta = current.offset + dragDelta - (below.offset + below.size - current.size)
            }
            above != null && from > 0 && top < above.offset + above.size / 2f -> {
                working = list.toMutableList().apply { add(from - 1, removeAt(from)) }
                dragDelta = current.offset + dragDelta - above.offset
            }
        }
    }

    fun finish() {
        val id = dragged ?: return
        val list = working
        val start = base
        dragged = null
        working = null
        base = null
        // Is de playlist intussen veranderd, dan telt het slepen niet (sinds iOS a2cdfa2, zoals onMove daar).
        // Sinds iOS b29ff40 met wat er uit de playlist speelt: een "Play next" wordt dan de aflevering die erna staat.
        if (list != null && start == library.playlist.map { it.id }) library.reorderPlaylist(list, playback.playlistAnchor)
        val from = dragDelta
        dragDelta = 0f
        settling = id
        scope.launch {
            settle.snapTo(from)
            settle.animateTo(0f, tween(150))
            if (settling == id) settling = null
        }
    }

    // Edit gaat uit (Done, ander tabblad, minder dan twee): een lopende sleep stopt dan ook.
    LaunchedEffect(editing) { if (!editing) finish() }

    // Bij de rand van de lijst schuift hij mee, zodat je ook naar een plek buiten beeld kunt slepen.
    LaunchedEffect(dragged) {
        if (dragged == null) return@LaunchedEffect
        while (true) {
            withFrameNanos { }
            val id = dragged ?: break
            follow()
            val info = listState.layoutInfo
            val item = info.visibleItemsInfo.firstOrNull { it.key == id } ?: continue
            val top = item.offset + dragDelta
            val bottom = top + item.size
            val step = when {
                top < info.viewportStartOffset + edge -> -((info.viewportStartOffset + edge - top) / edge).coerceAtMost(1f) * maximumStep
                bottom > info.viewportEndOffset - edge -> ((bottom - info.viewportEndOffset + edge) / edge).coerceAtMost(1f) * maximumStep
                else -> 0f
            }
            if (step != 0f) dragDelta += listState.scrollBy(step)
        }
    }

    fun move(id: String, by: Int) {
        val list = library.playlist
        val from = list.indexOfFirst { it.id == id }
        val to = from + by
        if (from < 0 || to !in list.indices) return
        library.reorderPlaylist(list.toMutableList().apply { add(to, removeAt(from)) }, playback.playlistAnchor)
    }

    Box(Modifier.fillMaxSize()) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            state = listState,
            contentPadding = PaddingValues(start = 16.dp, top = 0.dp, end = 16.dp, bottom = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            itemsIndexed(rows, key = { _, episode -> episode.id }) { index, episode ->
                val moving = episode.id == dragged || episode.id == settling
                val reorder = if (editing) {
                    ReorderControls(
                        handle = Modifier.pointerInput(episode.id) {
                            detectDragGestures(
                                onDragStart = {
                                    working = library.playlist
                                    base = library.playlist.map { it.id }
                                    dragDelta = 0f
                                    dragged = episode.id
                                },
                                onDragEnd = { finish() },
                                onDragCancel = { finish() },
                            ) { change, amount ->
                                change.consume()
                                dragDelta += amount.y
                                follow()
                            }
                        },
                        moveUp = if (index > 0) { { move(episode.id, -1) } } else null,
                        moveDown = if (index < rows.size - 1) { { move(episode.id, 1) } } else null,
                    )
                } else null
                Box(
                    Modifier
                        .content()
                        .then(
                            if (moving) {
                                Modifier
                                    .zIndex(1f)
                                    .graphicsLayer {
                                        translationY = if (episode.id == dragged) dragDelta else settle.value
                                    }
                            } else {
                                Modifier.animateItem(fadeInSpec = null, fadeOutSpec = null)
                            }
                        )
                ) {
                    EpisodeRow(episode, playback, library, select, inPlaylist = true, reorder = reorder)
                }
            }
        }
        // Een lege playlist: de uitleg midden in beeld, met een pictogram (sinds iOS 806eda2; daarvoor een grijze regel
        // bovenaan de lijst).
        if (library.collectionsReady && rows.isEmpty()) {
            EmptyTabMessage(
                LightpodIcons.QueueMusic,
                stringResource(R.string.playlist_empty),
                modifier = Modifier.align(Alignment.Center),
            )
        }
    }
}
