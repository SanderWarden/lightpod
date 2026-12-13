package nl.sandergrootendorst.lightpod.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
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
        contentPadding = PaddingValues(start = 16.dp, top = 0.dp, end = 16.dp, bottom = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        if (library.playlist.isEmpty()) {
            item { Text(stringResource(R.string.playlist_empty), color = Secondary, modifier = Modifier.content()) }
        }
        items(library.playlist, key = { it.id }) { episode ->
            Box(Modifier.content()) { EpisodeRow(episode, playback, library, select, inPlaylist = true) }
        }
    }
}
