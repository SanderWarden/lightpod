package nl.sandergrootendorst.lightpod.ui

import android.graphics.BitmapFactory
import android.text.format.DateFormat
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import nl.sandergrootendorst.lightpod.Episode
import nl.sandergrootendorst.lightpod.Library
import nl.sandergrootendorst.lightpod.Playback
import nl.sandergrootendorst.lightpod.R
import nl.sandergrootendorst.lightpod.SleepTimer
import java.io.File
import java.util.Date
import java.util.Locale

// De minispeler (ontwerp A, "zwevende kaart") en de volledige speler. Nieuw ten opzichte van iOS
// (tot en met 86c484e): daar staan slaaptimer, 15 seconden en de schuifbalk in de minispeler zelf.
// Hier staan die in de volledige speler, die opent als je op de kaart tikt. De voortgang loopt
// alleen mee zolang de app in beeld is (Playback.setVisible); op de achtergrond niet.

/** Hoeveel ruimte de lijsten onderaan vrijhouden voor de zwevende minispeler (0 zonder speler). */
val LocalPlayerInset = staticCompositionLocalOf { 0.dp }

/** Hoogte van de kaart plus de marge eronder: de lijsten lopen eronderdoor, maar hun laatste regel blijft vrij. */
val MiniPlayerSpace = 64.dp + 20.dp + 16.dp

/**
 * De minispeler: een losse kaart onderaan elk tabblad, zodra er een aflevering gekozen is. Hoesje,
 * titel, podcast met resterende tijd of status, en één knop (afspelen/pauze, of Retry na een fout).
 * Onderin een dunne voortgangslijn. Tikken op de kaart opent de volledige speler.
 */
@Composable
fun MiniPlayer(playback: Playback, library: Library, onOpen: () -> Unit, modifier: Modifier = Modifier) {
    val episode = playback.episode ?: return
    Box(
        modifier
            .fillMaxWidth()
            // Een zachte overgang naar zwart, zodat de lijst onder de kaart wegloopt.
            .background(Brush.verticalGradient(0f to Color.Transparent, 0.6f to Color.Black))
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal))
            .padding(start = 12.dp, end = 12.dp, top = 36.dp, bottom = 20.dp),
        contentAlignment = Alignment.Center,
    ) {
        val openLabel = stringResource(R.string.open_player)
        Box(
            Modifier
                .widthIn(max = 560.dp)
                .fillMaxWidth()
                .height(64.dp)
                .clip(RoundedCornerShape(16.dp))
                .background(CardDark)
                .border(1.dp, Color.White.copy(alpha = 0.07f), RoundedCornerShape(16.dp)),
        ) {
            Row(
                Modifier.fillMaxSize().padding(horizontal = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .clickable(role = Role.Button, onClickLabel = openLabel, onClick = onOpen),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Cover(episode, library, size = 44.dp, corner = 10.dp)
                    Column(Modifier.weight(1f)) {
                        Text(
                            episode.title,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = Color.White,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            statusLine(playback, episode.show),
                            fontSize = 13.sp,
                            color = if (playback.playbackFailed) Color.White else CardSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(top = 2.dp),
                        )
                    }
                }
                if (playback.playbackFailed) {
                    // Na een fout: alleen opnieuw proberen.
                    OutlinedButton(
                        onClick = playback::play,
                        colors = ButtonDefaults.outlinedButtonColors(containerColor = secondary(0.15f), contentColor = Mint),
                        border = null,
                        modifier = Modifier.heightIn(min = 44.dp),
                    ) { Text(stringResource(R.string.retry)) }
                } else {
                    PlayPauseButton(playback, size = 44.dp, icon = 18.dp)
                }
            }
            ProgressLine(playback, Modifier.align(Alignment.BottomCenter))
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

/** De dunne voortgangslijn onderin de kaart: alleen om te zien, schuiven gaat in de volledige speler. */
@Composable
private fun ProgressLine(playback: Playback, modifier: Modifier) {
    val duration = playback.durationMs
    val fraction = if (duration != null && duration > 0) (playback.elapsedMs.toFloat() / duration).coerceIn(0f, 1f) else 0f
    Canvas(modifier.fillMaxWidth().height(2.dp).clearAndSetSemantics {}) {
        drawRect(Color.White.copy(alpha = 0.08f))
        drawRect(Mint, size = Size(size.width * fraction, size.height))
    }
}

/** De ronde mint knop voor afspelen/pauze. */
@Composable
private fun PlayPauseButton(playback: Playback, size: Dp, icon: Dp) {
    RoundButton(
        label = stringResource(if (playback.active) R.string.pause else R.string.resume_playback),
        background = Mint,
        onClick = playback::toggle,
        size = size,
    ) {
        Icon(
            if (playback.active) LightpodIcons.Pause else LightpodIcons.Play,
            contentDescription = null,
            tint = Color.Black,
            modifier = Modifier.size(icon),
        )
    }
}

/**
 * Het hoesje van de podcast uit de cache (fase 4), of anders de eerste letters van de podcast op
 * donkergroen. Het hoesje is 160 pixels, zoals op iOS; groot getoond is het dus wat zacht.
 */
@Composable
fun Cover(episode: Episode, library: Library, size: Dp, corner: Dp) {
    val context = LocalContext.current
    val file = library.follows.firstOrNull { show ->
        episode.feedURL?.let { it == show.url } ?: (show.title == episode.show)
    }?.episodes?.firstOrNull()?.coverFile ?: episode.coverFile
    // Opnieuw kijken zodra er een hoesje bij komt.
    val ready = file != null && file in library.availableCovers
    val image by produceState<ImageBitmap?>(null, file, ready) {
        value = file?.let { name ->
            withContext(Dispatchers.IO) {
                val path = File(context.cacheDir, name)
                if (path.exists()) BitmapFactory.decodeFile(path.path)?.asImageBitmap() else null
            }
        }
    }
    val shape = RoundedCornerShape(corner)
    val picture = image
    if (picture != null) {
        Image(
            picture,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            filterQuality = FilterQuality.High,
            modifier = Modifier.size(size).clip(shape),
        )
    } else {
        Box(
            Modifier.size(size).clip(shape).background(CoverGreen).clearAndSetSemantics {},
            contentAlignment = Alignment.Center,
        ) {
            Text(
                initials(episode.show),
                color = Mint,
                fontWeight = FontWeight.Bold,
                fontSize = (size.value * 0.3f).sp,
            )
        }
    }
}

/** Hooguit twee beginletters van de podcastnaam. */
fun initials(name: String): String =
    name.split(' ', '-', '_').filter { it.isNotBlank() }.take(2).joinToString("") { it.take(1) }.uppercase()

/**
 * De volledige speler, compact: sluiten, een klein hoesje met podcast, titel en datum, de schuifbalk
 * met verstreken en resterende tijd, één rij knoppen (slaaptimer, 15 seconden terug, afspelen/pauze,
 * 15 seconden vooruit, playlist) en daaronder de shownotes. Geen afspeelsnelheid: die zit bewust
 * niet in Lightpod (PLAN.md, "Bewust níet").
 */
@Composable
fun FullPlayer(playback: Playback, library: Library, onClose: () -> Unit) {
    val episode = playback.episode ?: return
    Column(
        Modifier
            .fillMaxSize()
            // Een eigen aanraakvlak, zodat tikken niet doorgaan naar de tabbladen eronder.
            .pointerInput(Unit) {}
            .background(Color.Black)
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .verticalScroll(rememberScrollState())
            .padding(start = 20.dp, end = 20.dp, top = 4.dp, bottom = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        val width = Modifier.widthIn(max = 520.dp).fillMaxWidth()
        Row(width) {
            RoundButton(stringResource(R.string.close_player), Color.Transparent, onClose, size = 44.dp) {
                Icon(LightpodIcons.ChevronDown, contentDescription = null, tint = Color.White, modifier = Modifier.size(28.dp))
            }
        }
        Row(
            width.padding(top = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Cover(episode, library, size = 64.dp, corner = 12.dp)
            Column(Modifier.weight(1f).semantics(mergeDescendants = true) {}) {
                Text(episode.show, fontSize = 13.sp, color = Gray, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    episode.title,
                    fontSize = 17.sp,
                    lineHeight = 22.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = Color.White,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(vertical = 2.dp),
                )
                episode.published?.let { Text(episodeDate(it), fontSize = 13.sp, color = Gray) }
            }
        }
        Spacer(Modifier.height(12.dp))
        key(episode.id) { PlaybackBar(playback, width) }
        PlaybackStatus(playback)
        Row(
            width.padding(top = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            SleepTimerButton(playback)
            if (playback.playbackFailed) {
                OutlinedButton(
                    onClick = playback::play,
                    colors = ButtonDefaults.outlinedButtonColors(containerColor = secondary(0.15f), contentColor = Mint),
                    border = null,
                    modifier = Modifier.heightIn(min = 48.dp),
                ) { Text(stringResource(R.string.retry)) }
            } else {
                RoundButton(stringResource(R.string.back_15_seconds), Color.Transparent, playback::rewind, size = 48.dp) {
                    Fifteen(forward = false, size = 30.dp)
                }
                PlayPauseButton(playback, size = 60.dp, icon = 24.dp)
                RoundButton(stringResource(R.string.forward_15_seconds), Color.Transparent, playback::forward, size = 48.dp) {
                    Fifteen(forward = true, size = 30.dp)
                }
            }
            PlaylistButton(episode, library)
        }
        episode.notes?.let { notes ->
            HorizontalDivider(width.padding(top = 16.dp, bottom = 16.dp))
            ShowNotes(notes, width)
        }
    }
}

/** De shownotes: de HTML uit de feed als gewone tekst, met tikbare links in mint. */
@Composable
private fun ShowNotes(html: String, modifier: Modifier) {
    val text = remember(html) {
        AnnotatedString.fromHtml(html, linkStyles = TextLinkStyles(style = SpanStyle(color = Mint)))
    }
    Column(modifier) {
        Text(
            stringResource(R.string.show_notes),
            fontSize = 15.sp,
            fontWeight = FontWeight.SemiBold,
            color = Color.White,
            modifier = Modifier.semantics { heading() },
        )
        Text(text, fontSize = 15.sp, lineHeight = 22.sp, color = LightGray, modifier = Modifier.padding(top = 8.dp))
    }
}

/** + / ✓ in de volledige speler, zoals in de afleveringsregels. */
@Composable
private fun PlaylistButton(episode: Episode, library: Library) {
    val added = episode.id in library.playlistIDs
    RoundButton(
        stringResource(if (added) R.string.remove_from_playlist else R.string.add_to_playlist),
        Color.Transparent,
        { library.startTogglePlaylist(episode) },
        size = 48.dp,
    ) {
        Icon(
            if (added) LightpodIcons.CheckCircle else LightpodIcons.AddCircle,
            contentDescription = null,
            tint = if (added) Teal else LightGray,
        )
    }
}

/** In de volledige speler: "Couldn’t play episode" na een fout, "Starting…" zolang het starten duurt. */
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
                tint = if (timer == null) LightGray else Mint,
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
        Icon(LightpodIcons.Replay, contentDescription = null, tint = LightGray, modifier = Modifier.size(size))
        // Het getal zelf niet spiegelen.
        Text(
            "15",
            color = LightGray,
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
            Text(stamp, style = style, color = Color(0xFF8C8C8C))
            Spacer(Modifier.weight(1f))
            Text("-" + timestamp(duration - position.toLong()), style = style, color = Color(0xFF8C8C8C))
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
        val line = 4.dp.toPx()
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

private val THUMB_RADIUS = 7.dp

// Het nog niet gespeelde deel van de schuifbalk.
private val TrackFill = Color(0xFF2A2A2A)

// Kleuren uit het ontwerp "Mini-player redesign".
private val CardDark = Color(0xFF121A1A)
private val CardSecondary = Color(0xFF8F9C9B)
private val CoverGreen = Color(0xFF0E3330)
private val LightGray = Color(0xFFCFCFCF)
private val Gray = Color(0xFF8C8C8C)

/** 4:05, of 1:02:05 vanaf een uur. */
fun timestamp(ms: Long): String {
    val total = maxOf(0, ms / 1000)
    return if (total >= 3600) String.format(Locale.ROOT, "%d:%02d:%02d", total / 3600, total / 60 % 60, total % 60)
    else String.format(Locale.ROOT, "%d:%02d", total / 60, total % 60)
}
