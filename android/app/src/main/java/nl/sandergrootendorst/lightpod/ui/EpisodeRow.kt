package nl.sandergrootendorst.lightpod.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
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
import kotlin.math.max
import kotlin.math.roundToInt

// Ralfs ontwerp "Lightpod – compact redesign", A (lijst), op iOS en Android gelijk:
// - een regel heeft het hoesje van de podcast (sinds iOS 939ce3c), de titel, daaronder podcast en datum
//   (of de resterende tijd voor wat nu speelt), met kleine tekens voor "gedownload" en "in de playlist".
//   Wat nu speelt is mint, met balkjes;
// - tikken speelt, of pauzeert wat nu speelt;
// - naar links vegen toont de knoppen Playlist en Download (of Remove voor een download). In Recent
//   Episodes staat daar ook Dismiss, dat de aflevering uit die lijst haalt (sinds iOS 21645f8);
// - in de playlist staat in plaats van Playlist de rode knop "Remove from playlist". In Edit staat rechts
//   een greep om te slepen (iOS 3704d72);
// - helemaal doorvegen voert meteen de buitenste knop uit, zonder Undo: in de playlist eruit halen
//   (iOS 3704d72), en sinds iOS a2cdfa2 ook Dismiss in Recent Episodes en Remove in een lijst met downloads.
// TalkBack biedt dezelfde knoppen als acties op de regel aan, en in Edit "Move up" en "Move down".
// Sinds iOS b29ff40:
// - ingedrukt houden toont "Play next" (het contextmenu op iOS), niet bij wat er nu speelt;
// - een aflevering met een bewaarde plek toont "Resume · N min in" (of "Resume" binnen de eerste minuut) in
//   plaats van de datum; wat speelt toont nog steeds de resterende minuten, maar alleen zolang hij speelt;
// - na een mislukte download heet de knop "Retry download".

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
private val ActionWidth = 68.dp

/** Vanaf welk deel van de breedte helemaal doorvegen de buitenste knop uitvoert. */
private const val FULL_SWIPE = 0.6f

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
    /** Een lijst met alleen downloads (downloadList op iOS, sinds a2cdfa2): doorvegen verwijdert de download. */
    downloadList: Boolean = false,
    inPlaylist: Boolean = false,
    removeRecent: (() -> Unit)? = null,
    reorder: ReorderControls? = null,
) {
    val isActive = playback.active && playback.episode?.id == episode.id
    val isCurrent = playback.episode?.id == episode.id
    val added = episode.id in library.playlistIDs
    val saved = episode.id in library.savedIDs
    val busy = episode.id in library.busy
    val failed = episode.id in library.failedDownloads

    // De bewaarde plek opzoeken zodra de regel in beeld komt (onAppear op iOS).
    LaunchedEffect(episode.id) { playback.requestPosition(episode.id) }
    var menuOpen by remember { mutableStateOf(false) }

    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val offset = remember { Animatable(0f) }
    val actions = if (removeRecent != null && !inPlaylist) 3 else 2
    val reveal = with(density) { (ActionWidth * actions).toPx() }
    var width by remember { mutableIntStateOf(0) }
    // Helemaal doorvegen voert de buitenste knop uit (allowsFullSwipe op iOS): in de playlist, in
    // Recent Episodes en, voor een download, in een lijst met downloads (sinds iOS a2cdfa2).
    val fullSwipeAllowed = inPlaylist || removeRecent != null || (downloadList && saved)
    val fullSwipe = fullSwipeAllowed && width * FULL_SWIPE > reveal
    val limit = if (fullSwipe) width.toFloat() else reveal
    fun close() = scope.launch { offset.animateTo(0f, tween(180)) }

    val playlistLabel = stringResource(if (added) R.string.remove_from_playlist else R.string.add_to_playlist)
    val removeFromPlaylistLabel = stringResource(R.string.remove_from_playlist)
    val downloadLabel = stringResource(
        when {
            saved -> R.string.remove_download
            failed -> R.string.retry_download
            else -> R.string.download_episode
        }
    )
    val recentLabel = stringResource(R.string.remove_from_recent)
    val moveUpLabel = stringResource(R.string.move_up)
    val moveDownLabel = stringResource(R.string.move_down)
    val togglePlaylist = { library.startTogglePlaylist(episode) }
    val toggleDownload = { if (saved) library.startRemove(episode) else library.startDownload(episode) }
    /** De regel schuift helemaal weg terwijl [work] loopt; staat hij er daarna nog ([stillShown]), dan komt hij terug. */
    fun swipeAway(stillShown: () -> Boolean, work: suspend () -> Unit) = scope.launch {
        if (width > 0) offset.animateTo(-width.toFloat(), tween(180))
        work()
        // Lukt het niet, dan komt de regel terug (met een melding).
        if (stillShown()) offset.animateTo(0f, tween(180))
    }
    fun removeFromPlaylist() = swipeAway({ episode.id in library.playlistIDs }) { library.startRemoveFromPlaylist(episode).join() }
    fun removeDownload() = swipeAway({ episode.id in library.savedIDs }) { library.startRemove(episode).join() }
    // Dismiss haalt de regel meteen uit de lijst (sinds iOS a2cdfa2); daarna staat de schuif weer op nul.
    fun dismiss(remove: () -> Unit) = scope.launch {
        if (width > 0) offset.animateTo(-width.toFloat(), tween(180))
        remove()
        offset.snapTo(0f)
    }
    // Bij doorvegen groeit de buitenste knop mee over de vrijgekomen ruimte.
    val stretched = if (!fullSwipe) ActionWidth
    else with(density) { max(ActionWidth.toPx(), -offset.value - ActionWidth.toPx() * (actions - 1)).toDp() }

    // In Edit kun je niet vegen; een open regel gaat dicht.
    LaunchedEffect(reorder != null) { if (reorder != null) offset.snapTo(0f) }

    Box(
        Modifier
            .fillMaxWidth()
            .onSizeChanged { width = it.width }
            .clipToBounds()
    ) {
        // De knoppen achter de regel, zichtbaar na naar links vegen.
        Row(Modifier.matchParentSize(), horizontalArrangement = Arrangement.End) {
            if (!inPlaylist) {
                SwipeAction(
                    label = stringResource(R.string.playlist),
                    icon = if (added) LightpodIcons.ListCheck else LightpodIcons.ListAdd,
                    background = BarBorder,
                    content = Color.White,
                ) {
                    togglePlaylist()
                    close()
                }
            }
            if (saved) {
                // In een lijst met downloads is dit de buitenste knop.
                val outermost = !inPlaylist && removeRecent == null
                SwipeAction(
                    stringResource(R.string.remove),
                    LightpodIcons.Trash,
                    BarBorder,
                    Color.White,
                    width = if (outermost) stretched else ActionWidth,
                ) {
                    toggleDownload()
                    close()
                }
            } else {
                // Pas als de bibliotheek geladen is (sinds iOS f81db92).
                SwipeAction(
                    stringResource(if (failed) R.string.retry_download else R.string.download),
                    LightpodIcons.DownloadLine,
                    Mint,
                    Color.Black,
                    busy = busy,
                    enabled = library.isLoaded,
                ) {
                    if (!busy) toggleDownload()
                    close()
                }
            }
            if (inPlaylist) {
                SwipeAction(
                    stringResource(R.string.remove_from_playlist),
                    LightpodIcons.ListRemove,
                    Destructive,
                    Color.White,
                    width = stretched,
                ) { removeFromPlaylist() }
            } else if (removeRecent != null) {
                SwipeAction(stringResource(R.string.dismiss), LightpodIcons.Close, Destructive, Color.White, width = stretched) {
                    dismiss(removeRecent)
                }
            }
        }
        // De regel zelf.
        Row(
            Modifier
                .offset { IntOffset(offset.value.roundToInt(), 0) }
                .fillMaxWidth()
                .background(MaterialTheme.colorScheme.background)
                .then(
                    if (reorder != null) Modifier
                    else Modifier.pointerInput(reveal, limit, fullSwipe) {
                        detectHorizontalDragGestures(
                            onDragEnd = {
                                if (fullSwipe && offset.value < -width * FULL_SWIPE) {
                                    when {
                                        inPlaylist -> removeFromPlaylist()
                                        removeRecent != null -> dismiss(removeRecent)
                                        else -> removeDownload()
                                    }
                                } else {
                                    scope.launch { offset.animateTo(if (offset.value < -reveal / 2) -reveal else 0f, tween(180)) }
                                }
                            },
                            onDragCancel = { close() },
                        ) { change, amount ->
                            change.consume()
                            scope.launch { offset.snapTo((offset.value + amount).coerceIn(-limit, 0f)) }
                        }
                    }
                ),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                Modifier
                    .weight(1f)
                    .semantics {
                        customActions = if (reorder != null) {
                            listOfNotNull(
                                reorder.moveUp?.let { up -> CustomAccessibilityAction(moveUpLabel) { up(); true } },
                                reorder.moveDown?.let { down -> CustomAccessibilityAction(moveDownLabel) { down(); true } },
                            )
                        } else {
                            listOfNotNull(
                                if (inPlaylist) {
                                    CustomAccessibilityAction(removeFromPlaylistLabel) { library.startRemoveFromPlaylist(episode); true }
                                } else {
                                    CustomAccessibilityAction(playlistLabel) { togglePlaylist(); true }
                                },
                                CustomAccessibilityAction(downloadLabel) { if (!busy) toggleDownload(); true }
                                    .takeIf { library.isLoaded },
                                removeRecent?.takeIf { !inPlaylist }?.let { remove -> CustomAccessibilityAction(recentLabel) { remove(); true } },
                            )
                        }
                    }
                    .combinedClickable(
                        role = Role.Button,
                        onClickLabel = stringResource(if (isActive) R.string.pauses_episode else R.string.plays_episode),
                        // Ingedrukt houden: "Play next", niet bij wat er nu speelt (sinds iOS b29ff40).
                        onLongClickLabel = if (!isCurrent) stringResource(R.string.play_next) else null,
                        onLongClick = if (!isCurrent) {
                            { if (offset.value == 0f) menuOpen = true else close() }
                        } else null,
                    ) {
                        when {
                            offset.value != 0f -> close()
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

/** Een knop achter de regel: pictogram met een kort woord eronder. */
@Composable
private fun SwipeAction(
    label: String,
    icon: ImageVector,
    background: Color,
    content: Color,
    busy: Boolean = false,
    enabled: Boolean = true,
    width: Dp = ActionWidth,
    onClick: () -> Unit,
) {
    Column(
        Modifier
            .width(width)
            .fillMaxHeight()
            .background(background)
            .clickable(enabled = enabled, onClick = onClick)
            .alpha(if (enabled) 1f else 0.4f)
            // TalkBack gebruikt de acties op de regel zelf; deze knoppen zijn alleen voor vegen.
            .clearAndSetSemantics {},
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterVertically),
    ) {
        if (busy) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp, color = content)
        else Icon(icon, contentDescription = null, tint = content, modifier = Modifier.size(18.dp))
        Text(
            label,
            fontSize = 11.sp,
            lineHeight = 13.sp,
            fontWeight = FontWeight.Medium,
            color = content,
            textAlign = TextAlign.Center,
            maxLines = 2,
            modifier = Modifier.padding(horizontal = 4.dp),
        )
    }
}
