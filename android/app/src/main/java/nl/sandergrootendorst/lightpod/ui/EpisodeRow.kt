package nl.sandergrootendorst.lightpod.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import nl.sandergrootendorst.lightpod.Episode
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale

// Tegenhanger van EpisodeRow in ContentView.swift, voorlopig alleen de tekst.
// Afspelen, playlist en downloaden komen in latere stappen.

private val dateFormat: DateTimeFormatter =
    DateTimeFormatter.ofLocalizedDate(FormatStyle.LONG).withLocale(Locale.ENGLISH)

fun episodeDate(milliseconds: Long): String =
    Instant.ofEpochMilli(milliseconds).atZone(ZoneId.systemDefault()).format(dateFormat)

@Composable
fun EpisodeRow(episode: Episode, podcastDetail: Boolean = false) {
    Column(
        verticalArrangement = Arrangement.spacedBy(5.dp),
        modifier = Modifier
            .fillMaxWidth()
            .then(
                if (podcastDetail) Modifier
                    .background(Secondary.copy(alpha = 0.065f), RoundedCornerShape(16.dp))
                    .padding(12.dp)
                else Modifier
            )
            .heightIn(min = 48.dp),
    ) {
        if (podcastDetail) {
            episode.published?.let {
                Text(episodeDate(it), style = MaterialTheme.typography.bodySmall, color = Secondary)
            }
        }
        Text(episode.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
        if (!podcastDetail) {
            Text(episode.show, style = MaterialTheme.typography.bodySmall, color = Secondary)
        }
    }
}
