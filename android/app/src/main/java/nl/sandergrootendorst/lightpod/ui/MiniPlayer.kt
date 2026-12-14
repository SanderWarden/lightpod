package nl.sandergrootendorst.lightpod.ui

import android.text.format.DateFormat
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import nl.sandergrootendorst.lightpod.Playback
import nl.sandergrootendorst.lightpod.R
import nl.sandergrootendorst.lightpod.SleepTimer
import java.util.Date
import java.util.Locale

// Tegenhanger van de minispeler onderaan (boven de tabbladen), playbackStatus, sleepTimerMenu,
// forwardButton en PlaybackBar in ContentView.swift (iOS tot en met 0497cbe). De balk loopt
// alleen mee zolang de app in beeld is (Playback.setVisible); op de achtergrond niet.

/**
 * De minispeler onderaan elk tabblad, zodra er een aflevering gekozen is: bovenaan podcast en titel
 * over de volle breedte, daaronder status, slaaptimer, 15 seconden terug en vooruit, afspelen/pauze,
 * en dan de schuifbalk. Na een fout staat er alleen Retry. Sinds iOS 5185960 staan de tabbladen
 * eronder; die zorgen voor de ruimte boven de navigatiebalk.
 */
@Composable
fun MiniPlayer(playback: Playback) {
    val episode = playback.episode ?: return
    Column(
        Modifier
            .fillMaxWidth()
            .background(CardGreen)
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal)),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        HorizontalDivider()
        val width = Modifier.widthIn(max = 560.dp).fillMaxWidth().padding(horizontal = 20.dp)
        Column(width.padding(vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Column(Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}, verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    episode.show,
                    style = MaterialTheme.typography.bodySmall,
                    color = Secondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    episode.title,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Bold,
                    color = Color.White,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.weight(1f)) { PlaybackStatus(playback) }
                SleepTimerButton(playback)
                if (playback.playbackFailed) {
                    // Na een fout: alleen opnieuw proberen.
                    OutlinedButton(
                        onClick = playback::play,
                        colors = ButtonDefaults.outlinedButtonColors(containerColor = secondary(0.15f), contentColor = Mint),
                        border = null,
                        modifier = Modifier.heightIn(min = 48.dp),
                    ) { Text(stringResource(R.string.retry)) }
                } else {
                    // 15 terug zonder rondje, 15 vooruit met rondje, zoals op iOS.
                    RoundButton(stringResource(R.string.back_15_seconds), Color.Transparent, playback::rewind) { Fifteen(forward = false) }
                    RoundButton(stringResource(R.string.forward_15_seconds), Color.White.copy(alpha = 0.13f), playback::forward) {
                        Fifteen(forward = true)
                    }
                    RoundButton(
                        label = stringResource(if (playback.active) R.string.pause else R.string.resume_playback),
                        background = Mint,
                        onClick = playback::toggle,
                    ) {
                        Icon(if (playback.active) LightpodIcons.Pause else LightpodIcons.Play, contentDescription = null, tint = Color.Black)
                    }
                }
            }
        }
        key(episode.id) { PlaybackBar(playback, width) }
    }
}

/** "Couldn’t play episode" na een fout, "Starting…" zolang het starten duurt, anders "N min remaining". */
@Composable
private fun PlaybackStatus(playback: Playback) {
    val style = MaterialTheme.typography.bodySmall
    when {
        playback.playbackFailed -> Text(stringResource(R.string.couldnt_play_episode), style = style, color = Color.White)
        playback.showsStarting -> Text(stringResource(R.string.starting), style = style, color = Color.White)
        else -> playback.remainingMinutes?.let {
            Text(stringResource(R.string.minutes_remaining, it), style = style, color = Secondary)
        }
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
                .semantics {
                    contentDescription = label
                    stateDescription = value
                    role = Role.Button
                },
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                if (timer == null) LightpodIcons.Moon else LightpodIcons.MoonFilled,
                contentDescription = null,
                tint = if (timer == null) Secondary else Mint,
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

/** Een ronde knop van 44 punten, met een aanraakvlak van minstens 48 dp. */
@Composable
private fun RoundButton(label: String, background: Color, onClick: () -> Unit, content: @Composable () -> Unit) {
    Box(
        Modifier
            .minimumInteractiveComponentSize()
            .size(44.dp)
            .clip(CircleShape)
            .background(background)
            .clickable(role = Role.Button, onClick = onClick)
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) { content() }
}

/** gobackward.15 of goforward.15: een pijl met het getal 15 erin. Vooruit is de pijl gespiegeld. */
@Composable
private fun Fifteen(forward: Boolean) {
    val mirror = if (forward) -1f else 1f
    Box(Modifier.scale(scaleX = mirror, scaleY = 1f), contentAlignment = Alignment.Center) {
        Icon(LightpodIcons.Replay, contentDescription = null, tint = Color.White, modifier = Modifier.size(28.dp))
        // Het getal zelf niet spiegelen.
        Text(
            "15",
            color = Color.White,
            fontSize = 8.sp,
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
            val style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum")
            Text(stamp, style = style, color = Secondary)
            Spacer(Modifier.weight(1f))
            Text(timestamp(duration), style = style, color = Secondary)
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
        val x = radius + fraction.coerceIn(0f, 1f) * (size.width - 2 * radius)
        drawLine(TrackFill, Offset(radius, y), Offset(size.width - radius, y), line, StrokeCap.Round)
        drawLine(Mint, Offset(radius, y), Offset(x, y), line, StrokeCap.Round)
        drawCircle(Color.Black.copy(alpha = 0.25f), radius + 0.5.dp.toPx(), Offset(x, y + 1.dp.toPx()))
        drawCircle(Color.White, radius, Offset(x, y))
    }
}

/** Waar op de balk (0 tot 1) een vinger op x staat. */
private fun along(x: Float, width: Int, radius: Float): Float =
    ((x - radius) / (width - 2 * radius)).coerceIn(0f, 1f)

private val THUMB_RADIUS = 14.dp

// Apple's systemFill in de donkere stand (R120 G120 B128 op 36%): het nog niet gespeelde deel.
private val TrackFill = Color(0x5C787880)

/** 4:05, of 1:02:05 vanaf een uur. */
fun timestamp(ms: Long): String {
    val total = maxOf(0, ms / 1000)
    return if (total >= 3600) String.format(Locale.ROOT, "%d:%02d:%02d", total / 3600, total / 60 % 60, total % 60)
    else String.format(Locale.ROOT, "%d:%02d", total / 60, total % 60)
}
