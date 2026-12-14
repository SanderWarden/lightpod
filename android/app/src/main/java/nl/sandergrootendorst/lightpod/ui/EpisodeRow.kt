package nl.sandergrootendorst.lightpod.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import nl.sandergrootendorst.lightpod.Episode
import nl.sandergrootendorst.lightpod.Library
import nl.sandergrootendorst.lightpod.Playback
import nl.sandergrootendorst.lightpod.R
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale

// Tegenhanger van EpisodeRow in ContentView.swift: tikken speelt, tikken op wat nu speelt pauzeert.
// Links het hoesje met rechtsonder een klein afspeel-/pauzeteken (sinds iOS 21e6f63, 63 punten sinds c73fe4c).
// Rechts de knop + / ✓ / – voor de playlist, de downloadknop en de prullenbak.
// Vegen naar links haalt een regel weg in Recent Episodes en Downloads (SwipeToRemove, sinds iOS 21645f8).

private val dateFormat: DateTimeFormatter =
    DateTimeFormatter.ofLocalizedDate(FormatStyle.LONG).withLocale(Locale.ENGLISH)

fun episodeDate(milliseconds: Long): String =
    Instant.ofEpochMilli(milliseconds).atZone(ZoneId.systemDefault()).format(dateFormat)

@Composable
fun EpisodeRow(
    episode: Episode,
    playback: Playback,
    library: Library,
    select: (Episode) -> Unit,
    podcastDetail: Boolean = false,
    inPlaylist: Boolean = false,
    removeRecent: (() -> Unit)? = null,
) {
    val isActive = playback.active && playback.episode?.id == episode.id
    Box(
        Modifier
            .fillMaxWidth()
            .then(
                if (podcastDetail) Modifier
                    .clip(RoundedCornerShape(16.dp))
                    .background(secondary(0.065f))
                    .padding(12.dp)
                else Modifier
            )
    ) {
        TitleAndActions(
            title = {
                Title(episode, library, isActive, podcastDetail) { if (isActive) playback.pause() else select(episode) }
            },
            actions = { Actions(episode, library, inPlaylist, removeRecent) },
        )
    }
}

/**
 * Zoals ViewThatFits op iOS: de knoppen staan naast de titel als de titel dan nog minstens
 * 186 punten breed is (meegeschaald met de lettergrootte). Anders, bij grote letters, schuiven
 * de knoppen onder de titel, rechts uitgelijnd.
 */
@Composable
private fun TitleAndActions(title: @Composable () -> Unit, actions: @Composable () -> Unit) {
    Layout(contents = listOf(title, actions)) { (titleParts, actionParts), constraints ->
        val buttons = actionParts.first().measure(Constraints())
        val width = if (constraints.hasBoundedWidth) constraints.maxWidth else buttons.width + 186.dp.roundToPx()
        val gap = 20.dp.roundToPx()
        val minimumTitleWidth = (186.dp * fontScale).roundToPx()
        val room = width - buttons.width - gap
        if (room >= minimumTitleWidth) {
            val text = titleParts.first().measure(Constraints.fixedWidth(room))
            val height = maxOf(text.height, buttons.height)
            layout(width, height) {
                text.place(0, (height - text.height) / 2)
                buttons.place(width - buttons.width, (height - buttons.height) / 2)
            }
        } else {
            val text = titleParts.first().measure(Constraints.fixedWidth(width))
            val spacing = 6.dp.roundToPx()
            layout(width, text.height + spacing + buttons.height) {
                text.place(0, 0)
                buttons.place(width - buttons.width, text.height + spacing)
            }
        }
    }
}

@Composable
private fun Title(episode: Episode, library: Library, isActive: Boolean, podcastDetail: Boolean, onClick: () -> Unit) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.Top,
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clickable(
                role = Role.Button,
                onClickLabel = stringResource(if (isActive) R.string.pauses_episode else R.string.plays_episode),
                onClick = onClick,
            ),
    ) {
        Box {
            CoverThumbnail(library, episode.coverFile, episode.coverURL, size = 63.dp)
            Box(
                Modifier
                    .align(Alignment.BottomEnd)
                    .background(Color.Black.copy(alpha = 0.8f), CircleShape)
                    .padding(3.dp),
            ) {
                Icon(
                    if (isActive) LightpodIcons.Pause else LightpodIcons.Play,
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(9.dp),
                )
            }
        }
        Column(verticalArrangement = Arrangement.spacedBy(5.dp), modifier = Modifier.weight(1f)) {
            if (podcastDetail) {
                episode.published?.let {
                    Text(episodeDate(it), style = MaterialTheme.typography.bodySmall, color = Secondary)
                }
            }
            // Hooguit twee regels, met puntjes als de titel langer is (sinds iOS c73fe4c).
            Text(
                episode.title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                color = if (isActive) Teal else Color.White,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (!podcastDetail) {
                Text(episode.show, style = MaterialTheme.typography.bodySmall, color = Secondary)
            }
        }
    }
}

@Composable
private fun Actions(episode: Episode, library: Library, inPlaylist: Boolean, removeRecent: (() -> Unit)?) {
    val added = episode.id in library.playlistIDs
    val label = stringResource(if (added) R.string.remove_from_playlist else R.string.add_to_playlist)
    val saved = episode.id in library.savedIDs
    Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
        ActionButton(label, onClick = { library.startTogglePlaylist(episode) }) {
            Icon(
                when {
                    !added -> LightpodIcons.AddCircle
                    inPlaylist -> LightpodIcons.RemoveCircle
                    else -> LightpodIcons.CheckCircle
                },
                contentDescription = null,
                tint = if (added) Teal else Secondary,
            )
        }
        if (saved) {
            // Gedownload: een mint pijltje, geen knop (zoals op iOS).
            Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) {
                Icon(LightpodIcons.Downloaded, contentDescription = stringResource(R.string.downloaded), tint = Mint)
            }
        } else {
            val busy = episode.id in library.busy
            ActionButton(stringResource(R.string.download_episode), enabled = !busy, onClick = { library.startDownload(episode) }) {
                if (busy) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp, color = Secondary)
                else Icon(LightpodIcons.Download, contentDescription = null, tint = Mint)
            }
        }
        // In Recent Episodes haalt de prullenbak de aflevering uit die lijst (sinds iOS 21645f8); elders verwijdert hij de download.
        val trashEnabled = removeRecent != null || saved
        ActionButton(
            stringResource(if (removeRecent != null) R.string.remove_from_recent else R.string.remove_download),
            enabled = trashEnabled,
            onClick = { if (removeRecent != null) removeRecent() else library.startRemove(episode) },
        ) {
            Icon(LightpodIcons.Trash, contentDescription = null, tint = if (trashEnabled) Mint else secondary(0.5f))
        }
    }
}

/** Een ronde knop van 48 dp met een TalkBack-label, zoals de knoppen naast de titel op iOS. */
@Composable
private fun ActionButton(label: String, enabled: Boolean = true, onClick: () -> Unit, content: @Composable () -> Unit) {
    Box(
        Modifier
            .size(48.dp)
            .clip(CircleShape)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) { content() }
}
