package nl.sandergrootendorst.lightpod.ui

import android.text.format.DateFormat
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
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
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.fromHtml
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import nl.sandergrootendorst.lightpod.Episode
import nl.sandergrootendorst.lightpod.Library
import nl.sandergrootendorst.lightpod.Playback
import nl.sandergrootendorst.lightpod.PlaybackSource
import nl.sandergrootendorst.lightpod.R
import nl.sandergrootendorst.lightpod.SleepTimer
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

// Ralfs ontwerp "Lightpod – compact redesign", A, op iOS en Android gelijk. In plaats van de minispeler
// met slaaptimer, 15 seconden en schuifbalk:
// - de spelerbalk onderaan is plat: een dunne voortgangslijn, titel met podcast en resterende tijd,
//   één knop afspelen/pauze (of Retry na een fout). 15 seconden terug en vooruit staan in het
//   afspeelblad, de melding en op het vergrendelscherm. Tikken op de titel opent het afspeelblad;
// - het afspeelblad schuift van onderen over de lijst: podcast en datum, titel, de schuifbalk,
//   één rij knoppen (slaaptimer, 15 s terug, afspelen/pauze, 15 s vooruit, meer). Onder "meer" staan
//   de shownotes, die in een eigen blad openen, en de playlist en de download.
// De voortgang loopt alleen mee zolang de app in beeld is (Playback.setVisible); op de achtergrond niet.
// Sinds iOS b29ff40:
// - mislukt een download op het toestel, dan opent Retry een menu met "Download again" en "Stream episode";
// - onder de knoppen staat wat er daarna speelt ("Up next: …"), of "Stops after this episode" bij de slaaptimer.
//   Is dat een "Play next", dan opent tikken "Cancel play next";
// - tikken op de podcast boven de titel opent zijn pagina op Shows.

/** De platte spelerbalk boven de tabbladen, zodra er een aflevering gekozen is. */
@Composable
fun PlayerBar(playback: Playback, onOpen: () -> Unit) {
    val episode = playback.episode ?: return
    Column(Modifier.fillMaxWidth().background(Color.Black)) {
        Box(Modifier.fillMaxWidth().height(0.5.dp).background(BarBorder))
        ProgressLine(playback)
        Row(
            Modifier.fillMaxWidth().padding(start = 16.dp, end = 6.dp, top = 4.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(
                Modifier
                    .weight(1f)
                    .heightIn(min = 48.dp)
                    .clickable(role = Role.Button, onClickLabel = stringResource(R.string.open_player), onClick = onOpen),
                verticalArrangement = Arrangement.spacedBy(2.dp, Alignment.CenterVertically),
            ) {
                Text(
                    episode.title,
                    fontSize = 14.sp,
                    lineHeight = 18.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = Color.White,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    statusLine(playback, episode.show),
                    fontSize = 12.sp,
                    lineHeight = 16.sp,
                    color = if (playback.playbackFailed) Color.White else MetaGray,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (playback.playbackFailed) {
                PlaybackRetry(playback)
            } else {
                RoundButton(
                    stringResource(if (playback.active) R.string.pause else R.string.resume_playback),
                    Color.Transparent,
                    playback::toggle,
                ) {
                    Icon(
                        if (playback.active) LightpodIcons.Pause else LightpodIcons.Play,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(22.dp),
                    )
                }
            }
        }
    }
}

/** "Couldn’t play episode", "Starting…", of de podcast met de resterende minuten. */
@Composable
private fun statusLine(playback: Playback, show: String): String = when {
    playback.playbackFailed -> stringResource(R.string.couldnt_play_episode)
    playback.showsStarting -> stringResource(R.string.starting)
    else -> playback.remainingMinutes?.let { show + " · " + stringResource(R.string.minutes_remaining, it) } ?: show
}

/** De voortgangslijn van 2 dp bovenaan de balk: alleen om te zien, schuiven gaat in het afspeelblad. */
@Composable
private fun ProgressLine(playback: Playback) {
    val duration = playback.durationMs
    val fraction = if (duration != null && duration > 0) (playback.elapsedMs.toFloat() / duration).coerceIn(0f, 1f) else 0f
    Canvas(Modifier.fillMaxWidth().height(2.dp).clearAndSetSemantics {}) {
        drawRect(LineTrack)
        drawRect(Mint, size = Size(size.width * fraction, size.height))
    }
}

/**
 * Het afspeelblad: schuift van onderen over de lijst, die erachter donker wordt. Tikken op het donkere
 * deel, het pijltje, omlaag vegen of de terugknop sluit het.
 */
@Composable
fun PlayerSheet(playback: Playback, library: Library, onClose: () -> Unit, onOpenShow: (Episode) -> Unit) {
    val episode = playback.episode ?: return
    val pauseLabel = stringResource(R.string.pause)
    val resumeLabel = stringResource(R.string.resume_playback)
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val tallest = maxHeight * 0.9f
        // Het donkere deel boven het blad.
        Box(
            Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.72f))
                .pointerInput(Unit) { detectTapGestures { onClose() } }
                .clearAndSetSemantics {}
        )
        val sheet = RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp)
        var drag by remember { mutableStateOf(0f) }
        var notesOpen by remember(episode.id) { mutableStateOf(false) }
        Column(
            Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .heightIn(max = tallest)
                .offset { IntOffset(0, drag.roundToInt().coerceAtLeast(0)) }
                .clip(sheet)
                .background(Color.Black)
                .border(0.5.dp, SheetBorder, sheet)
                .pointerInput(Unit) {}
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal))
                // Met grote systeemletters past het blad soms niet meer: dan schuift de inhoud,
                // zodat de knoppen bereikbaar blijven (zoals iOS sinds fce986f).
                .verticalScroll(rememberScrollState())
                .padding(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 16.dp),
        ) {
            // Het greepje en de kop: omlaag vegen sluit het blad.
            Column(
                Modifier.pointerInput(Unit) {
                    detectVerticalDragGestures(
                        onDragEnd = { if (drag > 100.dp.toPx()) onClose() else drag = 0f },
                        onDragCancel = { drag = 0f },
                    ) { change, amount ->
                        change.consume()
                        drag = (drag + amount).coerceAtLeast(0f)
                    }
                },
            ) {
                Box(
                    Modifier
                        .align(Alignment.CenterHorizontally)
                        .size(width = 36.dp, height = 5.dp)
                        .clip(RoundedCornerShape(3.dp))
                        .background(SheetBorder)
                )
                Row(Modifier.padding(top = 18.dp), verticalAlignment = Alignment.Top) {
                    Column(Modifier.weight(1f)) {
                        val details = listOfNotNull(episode.show, episode.published?.let(::shortEpisodeDate)).joinToString(" · ")
                        // Tikken opent de pagina van de podcast op Shows (sinds iOS b29ff40), als bekend is welke feed het is.
                        Text(
                            details,
                            fontSize = 12.sp,
                            lineHeight = 16.sp,
                            color = MetaGray,
                            modifier = Modifier.clickable(enabled = episode.feedURL != null, role = Role.Button) { onOpenShow(episode) },
                        )
                        Text(
                            episode.title,
                            fontSize = 20.sp,
                            lineHeight = 25.sp,
                            fontWeight = FontWeight.Bold,
                            color = Color.White,
                            modifier = Modifier.padding(top = 4.dp).semantics { heading() },
                        )
                    }
                    RoundButton(stringResource(R.string.close_player), Color.Transparent, onClose) {
                        Icon(LightpodIcons.ChevronDown, contentDescription = null, tint = MetaGray, modifier = Modifier.size(24.dp))
                    }
                }
            }
            Spacer(Modifier.height(14.dp))
            key(episode.id) { PlaybackBar(playback) }
            PlaybackStatus(playback)
            Row(
                Modifier.fillMaxWidth().padding(top = 10.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                SleepTimerButton(playback)
                if (playback.playbackFailed) {
                    PlaybackRetry(playback)
                } else {
                    RoundButton(stringResource(R.string.back_15_seconds), Color.Transparent, playback::rewind, size = 52.dp) {
                        Fifteen(forward = false)
                    }
                    // Afspelen/pauze: een rondje met een mint rand.
                    Box(
                        Modifier
                            .size(60.dp)
                            .clip(CircleShape)
                            .border(1.5.dp, Mint, CircleShape)
                            .clickable(role = Role.Button, onClick = playback::toggle)
                            .semantics {
                                contentDescription = if (playback.active) pauseLabel else resumeLabel
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            if (playback.active) LightpodIcons.Pause else LightpodIcons.Play,
                            contentDescription = null,
                            tint = Mint,
                            modifier = Modifier.size(24.dp),
                        )
                    }
                    RoundButton(stringResource(R.string.forward_15_seconds), Color.Transparent, playback::forward, size = 52.dp) {
                        Fifteen(forward = true)
                    }
                }
                EpisodeActions(episode, library, onShowNotes = { notesOpen = true })
            }
            UpcomingEpisode(playback, library)
        }
        // De shownotes openen apart, via "…", zodat het afspeelblad klein blijft.
        val notes = episode.notes
        if (notesOpen && notes != null) {
            BackHandler { notesOpen = false }
            NotesSheet(notes, tallest, onClose = { notesOpen = false })
        }
    }
}

/** De shownotes in een eigen blad over het afspeelblad: de HTML uit de feed als tekst, met tikbare links. */
@Composable
private fun BoxScope.NotesSheet(html: String, tallest: Dp, onClose: () -> Unit) {
    val text = remember(html) {
        AnnotatedString.fromHtml(html, linkStyles = TextLinkStyles(style = SpanStyle(color = Mint)))
    }
    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.5f))
            .pointerInput(Unit) { detectTapGestures { onClose() } }
            .clearAndSetSemantics {}
    )
    val sheet = RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp)
    Column(
        Modifier
            .align(Alignment.BottomCenter)
            .fillMaxWidth()
            .heightIn(max = tallest)
            .clip(sheet)
            .background(Color.Black)
            .border(0.5.dp, SheetBorder, sheet)
            .pointerInput(Unit) {}
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal))
            .padding(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 16.dp),
    ) {
        Box(
            Modifier
                .align(Alignment.CenterHorizontally)
                .size(width = 36.dp, height = 5.dp)
                .clip(RoundedCornerShape(3.dp))
                .background(SheetBorder)
        )
        Row(Modifier.padding(top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                stringResource(R.string.show_notes),
                fontSize = 17.sp,
                fontWeight = FontWeight.SemiBold,
                color = Color.White,
                modifier = Modifier.weight(1f).semantics { heading() },
            )
            RoundButton(stringResource(R.string.close_notes), Color.Transparent, onClose) {
                Icon(LightpodIcons.ChevronDown, contentDescription = null, tint = MetaGray, modifier = Modifier.size(24.dp))
            }
        }
        Text(
            text,
            fontSize = 15.sp,
            lineHeight = 22.sp,
            color = LightGray,
            modifier = Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()).padding(top = 6.dp),
        )
    }
}

/**
 * De knop "…" in het afspeelblad: shownotes, in of uit de playlist, en downloaden of de download verwijderen. Sinds
 * iOS 4a16bcc staat er alleen wat nu kan, in plaats van grijze knoppen:
 * - "Show notes" alleen als er shownotes zijn (niet alleen witruimte);
 * - zodra de playlist gelezen is: "Remove from playlist", of "Add to playlist" als de bibliotheek geladen is. Dat
 *   laatste downloadt de aflevering ook (queueForListening);
 * - als de bibliotheek geladen is en de aflevering niet bezig is: "Remove download", of "Download episode" ("Retry
 *   download" na een mislukte poging, sinds iOS b29ff40).
 */
@Composable
fun EpisodeActions(episode: Episode, library: Library, onShowNotes: () -> Unit) {
    var open by remember { mutableStateOf(false) }
    val added = episode.id in library.playlistIDs
    val saved = episode.id in library.savedIDs
    val busy = episode.id in library.busy
    Box {
        RoundButton(stringResource(R.string.episode_actions), Color.Transparent, { open = true }) {
            Icon(LightpodIcons.More, contentDescription = null, tint = MetaGray, modifier = Modifier.size(22.dp))
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            if (!episode.notes.isNullOrBlank()) {
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.show_notes)) },
                    trailingIcon = { Icon(LightpodIcons.Notes, contentDescription = null) },
                    onClick = {
                        open = false
                        onShowNotes()
                    },
                )
            }
            if (library.collectionsReady) {
                if (added) {
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.remove_from_playlist)) },
                        trailingIcon = { Icon(LightpodIcons.ListRemove, contentDescription = null) },
                        onClick = {
                            open = false
                            library.startRemoveFromPlaylist(episode)
                        },
                    )
                } else if (library.isLoaded) {
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.add_to_playlist)) },
                        trailingIcon = { Icon(LightpodIcons.ListAdd, contentDescription = null) },
                        onClick = {
                            open = false
                            library.startQueueForListening(episode)
                        },
                    )
                }
            }
            if (library.isLoaded && !busy) {
                if (saved) {
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.remove_download)) },
                        trailingIcon = { Icon(LightpodIcons.Trash, contentDescription = null) },
                        onClick = {
                            open = false
                            library.startRemove(episode)
                        },
                    )
                } else {
                    DropdownMenuItem(
                        text = { Text(stringResource(if (episode.id in library.failedDownloads) R.string.retry_download else R.string.download_episode)) },
                        trailingIcon = { Icon(LightpodIcons.DownloadLine, contentDescription = null) },
                        onClick = {
                            open = false
                            library.startDownload(episode)
                        },
                    )
                }
            }
        }
    }
}

/**
 * Retry na een fout (PlaybackRetry op iOS, sinds b29ff40). Mislukte een download op het toestel, dan een menu met
 * "Download again" (opnieuw ophalen en dan spelen) en "Stream episode" (van internet spelen).
 */
@Composable
private fun PlaybackRetry(playback: Playback) {
    var open by remember { mutableStateOf(false) }
    Box {
        TextButton(
            onClick = { if (playback.localFileFailed) open = true else playback.play() },
            colors = ButtonDefaults.textButtonColors(contentColor = Mint),
        ) {
            Text(stringResource(R.string.retry), fontWeight = FontWeight.SemiBold)
        }
        DropdownMenu(expanded = open && playback.localFileFailed, onDismissRequest = { open = false }) {
            DropdownMenuItem(
                text = { Text(stringResource(R.string.download_again)) },
                onClick = {
                    open = false
                    playback.startDownloadAgain()
                },
            )
            DropdownMenuItem(
                text = { Text(stringResource(R.string.stream_episode)) },
                onClick = {
                    open = false
                    playback.streamEpisode()
                },
            )
        }
    }
}

/** Waar "Up next" van afhangt (Query in UpcomingEpisode op iOS): verandert er iets, dan wordt hij opnieuw opgezocht. */
private data class UpcomingQuery(
    val current: String?,
    val source: PlaybackSource?,
    val queued: String?,
    val playlist: List<Episode>,
    val downloads: List<Episode>,
    val archive: Int,
    val history: Int,
    val stopping: Boolean,
)

/**
 * Onder de knoppen in het afspeelblad (UpcomingEpisode op iOS, sinds b29ff40): "Stops after this episode" bij de
 * slaaptimer aan het eind, anders "Up next: …" met de aflevering die daarna speelt. Is dat een "Play next", dan
 * opent tikken een menu met "Cancel play next".
 */
@Composable
private fun UpcomingEpisode(playback: Playback, library: Library) {
    val query = UpcomingQuery(
        current = playback.episode?.id,
        source = playback.source,
        queued = playback.queuedNextID,
        playlist = library.playlist,
        downloads = library.saved,
        archive = library.archiveVersion,
        history = playback.historyVersion,
        stopping = playback.sleepTimer == SleepTimer.EpisodeEnd,
    )
    var next by remember { mutableStateOf<Episode?>(null) }
    LaunchedEffect(query) {
        next = if (query.stopping) null else playback.upcomingEpisode()
    }
    // 12 punten ruimte boven de regel, alleen als die er staat (sinds iOS 806eda2).
    val style = Modifier.padding(top = 12.dp)
    val upcoming = next
    when {
        query.stopping -> Text(stringResource(R.string.stops_after_this_episode), fontSize = 12.sp, lineHeight = 16.sp, color = MetaGray, modifier = style)
        upcoming != null && upcoming.id == playback.queuedNextID -> {
            var open by remember { mutableStateOf(false) }
            Box(style) {
                Text(
                    stringResource(R.string.up_next, upcoming.title),
                    fontSize = 12.sp,
                    lineHeight = 16.sp,
                    color = MetaGray,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.clickable(role = Role.Button) { open = true },
                )
                DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.cancel_play_next)) },
                        onClick = {
                            open = false
                            library.clearPick(restoreOrder = true)
                        },
                    )
                }
            }
        }
        upcoming != null -> Text(
            stringResource(R.string.up_next, upcoming.title),
            fontSize = 12.sp,
            lineHeight = 16.sp,
            color = MetaGray,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = style,
        )
    }
}

/** In het afspeelblad: "Couldn’t play episode" na een fout, "Starting…" zolang het starten duurt. */
@Composable
private fun PlaybackStatus(playback: Playback) {
    val style = MaterialTheme.typography.bodySmall
    when {
        playback.playbackFailed -> Text(stringResource(R.string.couldnt_play_episode), style = style, color = Color.White)
        playback.showsStarting -> Text(stringResource(R.string.starting), style = style, color = Color.White)
    }
}

/**
 * Het maantje met de slaaptimer: 15, 30, 45 of 60 minuten, of aan het eind van de aflevering.
 * Staat er een timer, dan is het maantje gevuld en mint, en staat bovenaan het menu wanneer hij stopt.
 */
@Composable
private fun SleepTimerButton(playback: Playback) {
    var open by remember { mutableStateOf(false) }
    val timer = playback.sleepTimer
    val label = stringResource(R.string.sleep_timer)
    val value = stringResource(if (timer == null) R.string.timer_off else R.string.timer_on)
    Box {
        Box(
            Modifier
                .size(48.dp)
                .clip(CircleShape)
                .clickable { open = true }
                .clearAndSetSemantics {
                    contentDescription = label
                    stateDescription = value
                    role = Role.Button
                },
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                if (timer == null) LightpodIcons.Moon else LightpodIcons.MoonFilled,
                contentDescription = null,
                tint = if (timer == null) MetaGray else Mint,
            )
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            when (timer) {
                is SleepTimer.Deadline -> {
                    val time = DateFormat.getTimeFormat(LocalContext.current).format(Date(timer.at))
                    MenuNote(stringResource(R.string.stops_at, time))
                }
                SleepTimer.EpisodeEnd -> MenuNote(stringResource(R.string.stops_at_episode_end))
                null -> {}
            }
            for (minutes in listOf(15, 30, 45, 60)) {
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.minutes_short, minutes)) },
                    onClick = {
                        open = false
                        playback.setSleepTimer(minutes)
                    },
                )
            }
            DropdownMenuItem(
                text = { Text(stringResource(R.string.end_of_episode)) },
                onClick = {
                    open = false
                    playback.stopAtEpisodeEnd()
                },
            )
            if (timer != null) {
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.cancel_timer)) },
                    onClick = {
                        open = false
                        playback.cancelSleepTimer()
                    },
                )
            }
        }
    }
}

/** Een regel tekst bovenaan het menu, niet aan te tikken (Text in een Menu op iOS). */
@Composable
private fun MenuNote(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.bodySmall,
        color = Secondary,
        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
    )
}

/** Een ronde knop, met een aanraakvlak van minstens 48 dp. */
@Composable
private fun RoundButton(label: String, background: Color, onClick: () -> Unit, size: Dp = 44.dp, content: @Composable () -> Unit) {
    Box(
        Modifier
            .minimumInteractiveComponentSize()
            .size(size)
            .clip(CircleShape)
            .background(background)
            .clickable(role = Role.Button, onClick = onClick)
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) { content() }
}

/** gobackward.15 of goforward.15: een pijl met het getal 15 erin. Vooruit is de pijl gespiegeld. */
@Composable
private fun Fifteen(forward: Boolean, size: Dp = 28.dp) {
    val mirror = if (forward) -1f else 1f
    Box(Modifier.scale(scaleX = mirror, scaleY = 1f), contentAlignment = Alignment.Center) {
        Icon(LightpodIcons.Replay, contentDescription = null, tint = Color.White, modifier = Modifier.size(size))
        // Het getal zelf niet spiegelen.
        Text(
            "15",
            color = Color.White,
            fontSize = (size.value * 0.29f).sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(top = 4.dp).scale(scaleX = mirror, scaleY = 1f),
        )
    }
}

/** De schuifbalk met de verstreken tijd en de lengte eronder. Pas zichtbaar als de lengte bekend is. */
@Composable
private fun PlaybackBar(playback: Playback, modifier: Modifier = Modifier) {
    val duration = playback.durationMs ?: return
    var draft by remember { mutableStateOf<Float?>(null) }
    val end = duration.toFloat()
    val position = minOf(draft ?: playback.elapsedMs.toFloat(), end)
    val label = stringResource(R.string.playback_position)
    val stamp = timestamp(position.toLong())
    val canScrub = playback.canScrub
    Column(modifier.fillMaxWidth().padding(bottom = 4.dp)) {
        ScrubBar(
            fraction = if (end > 0) position / end else 0f,
            enabled = canScrub,
            onDrag = { draft = it * end },
            onRelease = {
                draft?.let { playback.scrub(it.toLong()) }
                draft = null
            },
            onTap = { playback.scrub((it * end).toLong()) },
            // TalkBack: "Playback position", de tijd als waarde, en vegen gaat 15 seconden per stap (zoals iOS).
            modifier = Modifier.clearAndSetSemantics {
                contentDescription = label
                stateDescription = stamp
                progressBarRangeInfo = ProgressBarRangeInfo(position, 0f..end, steps = maxOf(0, (duration / 15_000).toInt() - 1))
                if (canScrub) {
                    setProgress { target ->
                        playback.scrub(target.toLong())
                        true
                    }
                }
            },
        )
        Row(Modifier.fillMaxWidth().clearAndSetSemantics {}) {
            val style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum")
            Text(stamp, style = style, color = MetaGray)
            Spacer(Modifier.weight(1f))
            Text("−" + timestamp(duration - position.toLong()), style = style, color = MetaGray)
        }
    }
}

/**
 * De schuifbalk zelf, zoals een iOS-slider: een dunne lijn (mint tot waar je bent) met een ronde
 * witte knop. Zelf getekend, zodat hij niet meeverandert met de stijl van Material.
 * Slepen verplaatst de knop en loslaten springt naar die plek; tikken springt meteen (iOS 86c484e).
 */
@Composable
private fun ScrubBar(
    fraction: Float,
    enabled: Boolean,
    onDrag: (Float) -> Unit,
    onRelease: () -> Unit,
    onTap: (Float) -> Unit,
    modifier: Modifier = Modifier,
) {
    val drag by rememberUpdatedState(onDrag)
    val release by rememberUpdatedState(onRelease)
    val tap by rememberUpdatedState(onTap)
    val touch = if (!enabled) Modifier else Modifier
        .pointerInput(Unit) {
            val radius = THUMB_RADIUS.toPx()
            detectHorizontalDragGestures(
                onDragStart = { drag(along(it.x, size.width, radius)) },
                onDragEnd = { release() },
                onDragCancel = { release() },
            ) { change, _ ->
                change.consume()
                drag(along(change.position.x, size.width, radius))
            }
        }
        .pointerInput(Unit) {
            val radius = THUMB_RADIUS.toPx()
            detectTapGestures(onTap = { tap(along(it.x, size.width, radius)) })
        }
    Canvas(
        modifier
            .fillMaxWidth()
            .height(44.dp)
            .alpha(if (enabled) 1f else 0.5f)
            .then(touch)
    ) {
        val radius = THUMB_RADIUS.toPx()
        val y = size.height / 2
        val line = 3.dp.toPx()
        // Het ontwerp: een donkergrijze lijn, mint tot waar je bent, en een klein wit bolletje.
        val x = radius + fraction.coerceIn(0f, 1f) * (size.width - 2 * radius)
        drawLine(TrackFill, Offset(radius, y), Offset(size.width - radius, y), line, StrokeCap.Round)
        drawLine(Mint, Offset(radius, y), Offset(x, y), line, StrokeCap.Round)
        drawCircle(Color.White, radius, Offset(x, y))
    }
}

/** Waar op de balk (0 tot 1) een vinger op x staat. */
private fun along(x: Float, width: Int, radius: Float): Float =
    ((x - radius) / (width - 2 * radius)).coerceIn(0f, 1f)

private val THUMB_RADIUS = 6.dp

// Het nog niet gespeelde deel van de schuifbalk.
private val TrackFill = Color(0xFF2C2C2E)

// Kleuren uit het ontwerp "Lightpod – compact redesign".
internal val SheetBorder = Color(0xFF3A3A3C)
private val LineTrack = Color(0xFF1C1C1E)
private val LightGray = Color(0xFFC7C7CC)

/** 4:05, of 1:02:05 vanaf een uur. */
fun timestamp(ms: Long): String {
    val total = maxOf(0, ms / 1000)
    return if (total >= 3600) String.format(Locale.ROOT, "%d:%02d:%02d", total / 3600, total / 60 % 60, total % 60)
    else String.format(Locale.ROOT, "%d:%02d", total / 60, total % 60)
}
