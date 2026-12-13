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
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import nl.sandergrootendorst.lightpod.Episode
import nl.sandergrootendorst.lightpod.Playback
import nl.sandergrootendorst.lightpod.R
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale

// Tegenhanger van EpisodeRow in ContentView.swift: tikken speelt, tikken op wat nu speelt pauzeert.
// De knoppen voor playlist en downloaden komen in latere stappen.

private val dateFormat: DateTimeFormatter =
    DateTimeFormatter.ofLocalizedDate(FormatStyle.LONG).withLocale(Locale.ENGLISH)

fun episodeDate(milliseconds: Long): String =
    Instant.ofEpochMilli(milliseconds).atZone(ZoneId.systemDefault()).format(dateFormat)

@Composable
fun EpisodeRow(episode: Episode, playback: Playback, select: (Episode) -> Unit, podcastDetail: Boolean = false) {
    val isActive = playback.active && playback.episode?.id == episode.id
    Row(
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(if (podcastDetail) 16.dp else 0.dp))
            .clickable(
                role = Role.Button,
                onClickLabel = stringResource(if (isActive) R.string.pauses_episode else R.string.plays_episode),
            ) { if (isActive) playback.pause() else select(episode) }
            .then(
                if (podcastDetail) Modifier
                    .background(Secondary.copy(alpha = 0.065f))
                    .padding(12.dp)
                else Modifier
            )
            .heightIn(min = 48.dp),
    ) {
        if (podcastDetail) {
            Box(
                Modifier
                    .size(32.dp)
                    .background(Teal.copy(alpha = 0.14f), CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    if (isActive) LightpodIcons.Pause else LightpodIcons.Play,
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(14.dp),
                )
            }
        }
        Column(verticalArrangement = Arrangement.spacedBy(5.dp), modifier = Modifier.weight(1f)) {
            if (podcastDetail) {
                episode.published?.let {
                    Text(episodeDate(it), style = MaterialTheme.typography.bodySmall, color = Secondary)
                }
            }
            Text(
                episode.title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                color = if (isActive) Teal else Color.White,
            )
            if (!podcastDetail) {
                Text(episode.show, style = MaterialTheme.typography.bodySmall, color = Secondary)
            }
        }
    }
}
