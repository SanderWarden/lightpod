package nl.sandergrootendorst.lightpod.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import nl.sandergrootendorst.lightpod.Episode
import nl.sandergrootendorst.lightpod.Library
import nl.sandergrootendorst.lightpod.Playback
import nl.sandergrootendorst.lightpod.R
import kotlin.math.roundToInt

// Tegenhanger van RecentlyPlayedList in ContentView.swift (sinds iOS 66903e2, build 26): een blad met de laatste
// tien afleveringen die je hebt afgespeeld, nieuwste eerst. Het opent met de klok in de kop van Episodes.
// - tikken speelt de aflevering, met de rest van deze lijst (van oud naar nieuw) als vervolg, en sluit het blad;
// - naar rechts vegen toont "Add to playlist" (of "Download"): in de playlist en downloaden (EpisodeSwipe);
//   naar links vegen doet hier niets. Sinds iOS 4a16bcc met het hoesje ervoor, alleen als dat al op het toestel staat;
// - de lijst laadt opnieuw zodra er iets bijkomt (recentPlaysVersion), en leest de opslag niet op de hoofdthread.
// Op iOS is het een systeemblad met de titel en "Done" in een navigatiebalk; hier een eigen blad zoals het
// afspeelblad: "Done", tikken boven het blad, omlaag vegen aan de kop en de terugknop sluiten het.

@Composable
fun RecentlyPlayedSheet(playback: Playback, library: Library, onClose: () -> Unit) {
    var episodes by remember { mutableStateOf<List<Episode>>(emptyList()) }
    var loaded by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    LaunchedEffect(playback.recentPlaysVersion) {
        try {
            episodes = withContext(Dispatchers.IO) { library.archive.recentlyPlayed() }
            loaded = true
            failed = false
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            failed = true
        }
    }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        // Het donkere deel boven het blad.
        Box(
            Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.72f))
                .pointerInput(Unit) { detectTapGestures { onClose() } }
                .clearAndSetSemantics {}
        )
        val sheet = RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp)
        var drag by remember { mutableFloatStateOf(0f) }
        Column(
            Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .height(maxHeight * 0.9f)
                .offset { IntOffset(0, drag.roundToInt().coerceAtLeast(0)) }
                .clip(sheet)
                .background(Color.Black)
                .border(0.5.dp, SheetBorder, sheet)
                .pointerInput(Unit) {}
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal)),
        ) {
            // De kop: de titel in het midden en "Done" rechts. Omlaag vegen aan de kop sluit het blad.
            Box(
                Modifier
                    .fillMaxWidth()
                    .heightIn(min = 52.dp)
                    .pointerInput(Unit) {
                        detectVerticalDragGestures(
                            onDragEnd = { if (drag > 100.dp.toPx()) onClose() else drag = 0f },
                            onDragCancel = { drag = 0f },
                        ) { change, amount ->
                            change.consume()
                            drag = (drag + amount).coerceAtLeast(0f)
                        }
                    },
            ) {
                Text(
                    stringResource(R.string.recently_played),
                    fontSize = 17.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = Color.White,
                    modifier = Modifier.align(Alignment.Center).semantics { heading() },
                )
                TextButton(
                    onClick = onClose,
                    colors = ButtonDefaults.textButtonColors(contentColor = Mint),
                    modifier = Modifier.align(Alignment.CenterEnd).padding(end = 6.dp),
                ) { Text(stringResource(R.string.done), fontSize = 17.sp) }
            }
            Box(Modifier.weight(1f).fillMaxWidth()) {
                LazyColumn(Modifier.fillMaxSize()) {
                    items(episodes, key = { it.id }) { episode ->
                        RecentlyPlayedRow(episode, library) {
                            playback.selectPreview(episode, episodes.reversed())
                            onClose()
                        }
                    }
                }
                when {
                    failed -> Text(
                        stringResource(R.string.history_not_opened),
                        textAlign = TextAlign.Center,
                        modifier = Modifier.align(Alignment.Center).padding(16.dp),
                    )
                    loaded && episodes.isEmpty() ->
                        EmptyTabMessage(LightpodIcons.History, stringResource(R.string.no_recently_played))
                }
            }
        }
    }
}

/**
 * Een regel: het hoesje (sinds iOS 4a16bcc, 44 punten, alleen als het al op het toestel staat), de titel (hooguit
 * twee regels) en de podcast eronder. Naar rechts vegen zet hem in de playlist en downloadt hem; naar links niets.
 */
@Composable
private fun RecentlyPlayedRow(episode: Episode, library: Library, onClick: () -> Unit) {
    val added = episode.id in library.playlistIDs
    val addLabel = stringResource(if (added) R.string.download else R.string.add_to_playlist)
    val leading = if (library.canAddAndDownload(episode)) {
        RowAction(addLabel, if (added) LightpodIcons.DownloadLine else LightpodIcons.ListAdd, destructive = false) {
            library.startQueueForListening(episode)
        }
    } else null
    val swipe = rememberRowSwipeState()
    Box(Modifier.fillMaxWidth()) {
        SwipeActionsRow(swipe, leading, trailing = null) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .semantics {
                        customActions = listOfNotNull(
                            leading?.let { action -> CustomAccessibilityAction(action.label) { action.run(); true } },
                        )
                    }
                    .clickable(role = Role.Button) { if (swipe.isOpen) swipe.close() else onClick() }
                    .heightIn(min = 44.dp)
                    .padding(horizontal = 16.dp, vertical = 11.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                CoverThumbnail(library, episode.coverFile, episode.coverURL, size = 44.dp, localOnly = true)
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        episode.title,
                        fontSize = 17.sp,
                        lineHeight = 22.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = Color.White,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(episode.show, fontSize = 12.sp, lineHeight = 16.sp, color = MetaGray)
                }
            }
        }
        Box(
            Modifier
                .align(Alignment.BottomStart)
                .padding(start = 16.dp)
                .fillMaxWidth()
                .height(0.5.dp)
                .background(Separator)
        )
    }
}
