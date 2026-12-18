package nl.sandergrootendorst.lightpod.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import nl.sandergrootendorst.lightpod.Episode
import nl.sandergrootendorst.lightpod.Library
import nl.sandergrootendorst.lightpod.Playback
import nl.sandergrootendorst.lightpod.R
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale

// Ralfs ontwerp "Lightpod – compact redesign", A (lijst), op iOS en Android gelijk:
// - een regel heeft het hoesje van de podcast (sinds iOS 939ce3c), de titel, daaronder podcast en datum
//   (of de resterende tijd voor wat nu speelt), met kleine tekens voor "gedownload" en "in de playlist".
//   Wat nu speelt is mint, met balkjes;
// - tikken speelt, of pauzeert wat nu speelt;
// - in Edit op de playlist staat rechts een greep om te slepen (iOS 3704d72).
// Vegen (EpisodeSwipe op iOS, sinds 7b86d24; zie EpisodeSwipe.kt) heeft geen knoppen meer achter de regel:
// - helemaal naar rechts zet de aflevering achteraan in de playlist en downloadt hem;
// - helemaal naar links haalt hem weg: Dismiss in Recent Episodes, uit de playlist op het tabblad Playlists,
//   en elders de download (of, zonder download, uit de playlist). Zonder Undo.
// TalkBack biedt hetzelfde aan als acties op de regel, en in Edit ook "Move up" en "Move down".
// Sinds iOS b29ff40:
// - ingedrukt houden toont "Play next" (het contextmenu op iOS), niet bij wat er nu speelt;
// - een aflevering met een bewaarde plek toont "Resume · N min in" (of "Resume" binnen de eerste minuut) in
//   plaats van de datum; wat speelt toont nog steeds de resterende minuten, maar alleen zolang hij speelt.

private val dateFormat: DateTimeFormatter =
    DateTimeFormatter.ofLocalizedDate(FormatStyle.LONG).withLocale(Locale.ENGLISH)
private val shortDate: DateTimeFormatter = DateTimeFormatter.ofPattern("d MMM", Locale.ENGLISH)
private val shortDateYear: DateTimeFormatter = DateTimeFormatter.ofPattern("d MMM yyyy", Locale.ENGLISH)

fun episodeDate(milliseconds: Long): String =
    Instant.ofEpochMilli(milliseconds).atZone(ZoneId.systemDefault()).format(dateFormat)

/** Korte datum voor in de lijst: "11 Dec", of met jaar als het niet dit jaar is. */
fun shortEpisodeDate(milliseconds: Long): String {
    val date = Instant.ofEpochMilli(milliseconds).atZone(ZoneId.systemDefault()).toLocalDate()
    return date.format(if (date.year == LocalDate.now().year) shortDate else shortDateYear)
}

private val RowDivider = Color(0xFF232325)

/** In Edit op de playlist: de greep (met de sleepgebaren) en de acties voor TalkBack. */
class ReorderControls(val handle: Modifier, val moveUp: (() -> Unit)?, val moveDown: (() -> Unit)?)

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun EpisodeRow(
    episode: Episode,
    playback: Playback,
    library: Library,
    select: (Episode) -> Unit,
    podcastDetail: Boolean = false,
    inPlaylist: Boolean = false,
    removeRecent: (() -> Unit)? = null,
    reorder: ReorderControls? = null,
) {
    val isActive = playback.active && playback.episode?.id == episode.id
    val isCurrent = playback.episode?.id == episode.id
    val added = episode.id in library.playlistIDs
    val saved = episode.id in library.savedIDs
    val busy = episode.id in library.busy

    // De bewaarde plek opzoeken zodra de regel in beeld komt (onAppear op iOS).
    LaunchedEffect(episode.id) { playback.requestPosition(episode.id) }
    var menuOpen by remember { mutableStateOf(false) }

    // Wat naar links vegen doet, met de naam voor TalkBack (removalAction en removalLabel op iOS, sinds 7b86d24).
    val removal: (() -> Unit)? = when {
        removeRecent != null -> removeRecent
        inPlaylist -> fun() { library.startRemoveFromPlaylist(episode) }
        saved -> fun() { library.startRemove(episode) }
        added -> fun() { library.startRemoveFromPlaylist(episode) }
        else -> null
    }
    val removalLabel = stringResource(
        when {
            removeRecent != null -> R.string.dismiss
            inPlaylist || !saved -> R.string.remove_from_playlist
            else -> R.string.remove_download
        }
    )
    val canAdd = library.canAddAndDownload(episode)
    val addAndDownloadLabel = stringResource(R.string.add_to_playlist_and_download)
    val moveUpLabel = stringResource(R.string.move_up)
    val moveDownLabel = stringResource(R.string.move_down)
    // Het veeggebaar leest steeds de actuele toestand.
    val swipeLeft by rememberUpdatedState(removal)
    val swipeRight by rememberUpdatedState(if (canAdd) fun() { library.startAddToPlaylistAndDownload(episode) } else null)

    Box(Modifier.fillMaxWidth()) {
        Row(
            Modifier
                .fillMaxWidth()
                .background(MaterialTheme.colorScheme.background)
                // In Edit kun je niet vegen (zoals iOS).
                .episodeSwipe(
                    enabled = reorder == null,
                    left = { swipeLeft?.invoke() },
                    right = { swipeRight?.invoke() },
                ),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                Modifier
                    .weight(1f)
                    .semantics {
                        customActions = listOfNotNull(
                            reorder?.moveUp?.let { up -> CustomAccessibilityAction(moveUpLabel) { up(); true } },
                            reorder?.moveDown?.let { down -> CustomAccessibilityAction(moveDownLabel) { down(); true } },
                            CustomAccessibilityAction(addAndDownloadLabel) {
                                library.startAddToPlaylistAndDownload(episode)
                                true
                            }.takeIf { canAdd },
                            removal?.let { remove -> CustomAccessibilityAction(removalLabel) { remove(); true } },
                        )
                    }
                    .combinedClickable(
                        role = Role.Button,
                        onClickLabel = stringResource(if (isActive) R.string.pauses_episode else R.string.plays_episode),
                        // Ingedrukt houden: "Play next", niet bij wat er nu speelt (sinds iOS b29ff40).
                        onLongClickLabel = if (!isCurrent) stringResource(R.string.play_next) else null,
                        onLongClick = if (!isCurrent) {
                            { menuOpen = true }
                        } else null,
                    ) {
                        when {
                            isActive -> playback.pause()
                            // De tijdmeting begint al bij de tik (handleRowTap, sinds iOS babe014).
                            else -> playback.handleRowTap(episode, select)
                        }
                    }
                    .padding(vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                // Het hoesje van de podcast, 56 punten (sinds iOS 939ce3c, build 18). Het menu van ingedrukt houden
                // hangt eraan vast.
                Box {
                    CoverThumbnail(library, episode.coverFile, episode.coverURL, size = 56.dp)
                    DropdownMenu(expanded = menuOpen && !isCurrent, onDismissRequest = { menuOpen = false }) {
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.play_next)) },
                            trailingIcon = { Icon(LightpodIcons.ListAdd, contentDescription = null) },
                            onClick = {
                                menuOpen = false
                                playback.startPlayNext(episode)
                            },
                        )
                    }
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    // Hooguit twee regels, met puntjes als de titel langer is (zoals iOS sinds c73fe4c).
                    Text(
                        episode.title,
                        fontSize = 15.sp,
                        lineHeight = 20.sp,
                        fontWeight = FontWeight.Medium,
                        color = if (isCurrent) Mint else Color.White,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
                        if (isCurrent) Icon(LightpodIcons.Bars, contentDescription = null, tint = Mint, modifier = Modifier.size(12.dp))
                        val parts = mutableListOf<String>()
                        if (!podcastDetail) parts += episode.show
                        val remaining = playback.remainingMinutes
                        val position = playback.resumePositions[episode.id] ?: 0L
                        when {
                            isActive && remaining != null -> parts += stringResource(R.string.minutes_remaining, remaining)
                            // Sinds iOS b29ff40: de bewaarde plek, in hele minuten naar beneden.
                            position > 0 -> {
                                val minutes = (position / 60_000).toInt()
                                parts += if (minutes == 0) stringResource(R.string.resume) else stringResource(R.string.resume_minutes_in, minutes)
                            }
                            else -> episode.published?.let { parts += if (podcastDetail) episodeDate(it) else shortEpisodeDate(it) }
                        }
                        Text(
                            parts.joinToString(" · "),
                            fontSize = 12.sp,
                            lineHeight = 16.sp,
                            color = MetaGray,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                        if (busy) {
                            CircularProgressIndicator(Modifier.size(10.dp), strokeWidth = 1.5.dp, color = MetaGray)
                        } else if (saved) {
                            Icon(LightpodIcons.DownloadLine, contentDescription = stringResource(R.string.downloaded), tint = Mint, modifier = Modifier.size(12.dp))
                        }
                        if (added) {
                            Icon(
                                LightpodIcons.ListCheck,
                                contentDescription = stringResource(R.string.in_playlist),
                                tint = MetaGray,
                                modifier = Modifier.size(12.dp),
                            )
                        }
                    }
                }
            }
            // In Edit: de greep om te slepen. TalkBack gebruikt "Move up" en "Move down" op de regel.
            if (reorder != null) {
                Box(
                    reorder.handle
                        .size(48.dp)
                        .clearAndSetSemantics {},
                    contentAlignment = Alignment.CenterEnd,
                ) {
                    Icon(LightpodIcons.DragHandle, contentDescription = null, tint = MetaGray, modifier = Modifier.size(22.dp))
                }
            }
        }
        Box(
            Modifier
                .align(Alignment.BottomStart)
                .fillMaxWidth()
                .height(0.5.dp)
                .background(RowDivider)
        )
    }
}
