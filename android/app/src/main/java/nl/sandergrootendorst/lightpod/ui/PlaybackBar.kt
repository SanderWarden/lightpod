package nl.sandergrootendorst.lightpod.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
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
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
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
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import nl.sandergrootendorst.lightpod.Playback
import nl.sandergrootendorst.lightpod.R
import java.util.Locale

// Tegenhangers van playbackStatus, forwardButton, PlaybackBar en de minispeler onderaan
// (safeAreaInset) in ContentView.swift, sinds iOS-commit 01ac5ca. De balk loopt alleen mee
// zolang de app in beeld is (Playback.setVisible); op de achtergrond wordt hij niet bijgewerkt.

/** "Couldn’t play episode" na een fout, "Starting…" zolang het starten duurt, anders "N min remaining". */
@Composable
fun PlaybackStatus(playback: Playback) {
    if (playback.playbackFailed) {
        Text(stringResource(R.string.couldnt_play_episode), style = MaterialTheme.typography.bodySmall, color = Color.White)
    } else if (playback.showsStarting) {
        Text(stringResource(R.string.starting), style = MaterialTheme.typography.bodySmall, color = Color.White)
    } else {
        playback.remainingMinutes?.let {
            Text(stringResource(R.string.minutes_remaining, it), style = MaterialTheme.typography.bodySmall, color = Secondary)
        }
    }
}

/** goforward.15: 15 seconden vooruit. */
@Composable
fun ForwardButton(playback: Playback) {
    RoundButton(
        label = stringResource(R.string.forward_15_seconds),
        background = Color.White.copy(alpha = 0.13f),
        onClick = playback::forward,
    ) {
        // De pijl van "15 terug", gespiegeld.
        Box(Modifier.scale(scaleX = -1f, scaleY = 1f)) { BackFifteenArrow() }
    }
}

@Composable
private fun BackFifteenArrow() {
    Box(contentAlignment = Alignment.Center) {
        Icon(LightpodIcons.Replay, contentDescription = null, tint = Color.White, modifier = Modifier.size(28.dp))
        // Het getal zelf niet spiegelen.
        Text(
            "15",
            color = Color.White,
            fontSize = 8.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(top = 4.dp).scale(scaleX = -1f, scaleY = 1f),
        )
    }
}

/** De schuifbalk met de verstreken tijd en de lengte eronder. Pas zichtbaar als de lengte bekend is. */
@Composable
fun PlaybackBar(playback: Playback, modifier: Modifier = Modifier) {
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
 * Slepen verplaatst de knop; loslaten springt naar die plek.
 */
@Composable
private fun ScrubBar(
    fraction: Float,
    enabled: Boolean,
    onDrag: (Float) -> Unit,
    onRelease: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val drag by rememberUpdatedState(onDrag)
    val release by rememberUpdatedState(onRelease)
    val touch = if (!enabled) Modifier else Modifier.pointerInput(Unit) {
        val radius = THUMB_RADIUS.toPx()
        fun at(x: Float) = ((x - radius) / (size.width - 2 * radius)).coerceIn(0f, 1f)
        detectHorizontalDragGestures(
            onDragStart = { drag(at(it.x)) },
            onDragEnd = { release() },
            onDragCancel = { release() },
        ) { change, _ ->
            change.consume()
            drag(at(change.position.x))
        }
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

private val THUMB_RADIUS = 14.dp

// Apple's systemFill in de donkere stand (R120 G120 B128 op 36%): het nog niet gespeelde deel.
private val TrackFill = Color(0x5C787880)

/** 4:05, of 1:02:05 vanaf een uur. */
fun timestamp(ms: Long): String {
    val total = maxOf(0, ms / 1000)
    return if (total >= 3600) String.format(Locale.ROOT, "%d:%02d:%02d", total / 3600, total / 60 % 60, total % 60)
    else String.format(Locale.ROOT, "%d:%02d", total / 60, total % 60)
}

/**
 * De minispeler onderaan elk tabblad, zodra er een aflevering gekozen is: podcast, titel, status,
 * 15 seconden vooruit, afspelen/pauze en de schuifbalk. Hij loopt door tot onder de navigatiebalk.
 */
@Composable
fun MiniPlayer(playback: Playback) {
    val episode = playback.episode ?: return
    Column(
        Modifier
            .fillMaxWidth()
            .background(CardGreen)
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal)),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        HorizontalDivider()
        val width = Modifier.widthIn(max = 560.dp).fillMaxWidth().padding(horizontal = 20.dp)
        Row(
            width.padding(vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f).semantics(mergeDescendants = true) {}, verticalArrangement = Arrangement.spacedBy(2.dp)) {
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
                PlaybackStatus(playback)
            }
            if (playback.playbackFailed) {
                // Na een fout: alleen opnieuw proberen.
                OutlinedButton(
                    onClick = playback::play,
                    colors = ButtonDefaults.outlinedButtonColors(containerColor = secondary(0.15f), contentColor = Mint),
                    border = null,
                    modifier = Modifier.heightIn(min = 48.dp),
                ) { Text(stringResource(R.string.retry)) }
            } else {
                ForwardButton(playback)
                RoundButton(
                    label = stringResource(if (playback.active) R.string.pause else R.string.resume_playback),
                    background = Mint,
                    onClick = playback::toggle,
                ) {
                    Icon(if (playback.active) LightpodIcons.Pause else LightpodIcons.Play, contentDescription = null, tint = Color.Black)
                }
            }
        }
        key(episode.id) { PlaybackBar(playback, width) }
    }
}
