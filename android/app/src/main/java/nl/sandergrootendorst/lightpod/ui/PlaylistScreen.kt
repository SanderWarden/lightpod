package nl.sandergrootendorst.lightpod.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import nl.sandergrootendorst.lightpod.Episode
import nl.sandergrootendorst.lightpod.Library
import nl.sandergrootendorst.lightpod.Playback
import nl.sandergrootendorst.lightpod.R

// Tegenhanger van de Playlist-tab in ContentView.swift: de afleveringen in de volgorde waarin je ze
// toevoegde. Kies je er een, dan speelt hij vanuit de playlist (na afloop volgt de volgende).

@Composable
fun PlaylistScreen(library: Library, playback: Playback, select: (Episode) -> Unit) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        item {
            Text(
                stringResource(R.string.tab_playlist),
                style = MaterialTheme.typography.headlineLarge,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.content(),
            )
        }
        if (library.playlist.isEmpty()) {
            item { Text(stringResource(R.string.playlist_empty), color = Secondary, modifier = Modifier.content()) }
        }
        items(library.playlist, key = { it.id }) { episode ->
            Column(Modifier.content(), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                EpisodeRow(episode, playback, library, select, inPlaylist = true)
                HorizontalDivider()
            }
        }
    }
}
