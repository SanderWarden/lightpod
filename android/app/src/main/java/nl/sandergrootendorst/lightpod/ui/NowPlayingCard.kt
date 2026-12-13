package nl.sandergrootendorst.lightpod.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import nl.sandergrootendorst.lightpod.Playback
import nl.sandergrootendorst.lightpod.R

// Tegenhanger van de nu-spelend-kaart bovenaan Episodes in ContentView.swift, met de schuifbalk
// (PlaybackBar.kt). Die loopt alleen mee zolang de app in beeld is, zoals op iOS.

@Composable
fun NowPlayingCard(playback: Playback, modifier: Modifier = Modifier) {
    Row(
        modifier = modifier
            .background(CardGreen, RoundedCornerShape(16.dp))
            .padding(14.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        PodcastThumbnail()
        val episode = playback.episode
        if (episode == null) {
            Text(stringResource(R.string.choose_episode), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, color = Color.White)
        } else Column(verticalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.weight(1f)) {
            Text(episode.show, style = MaterialTheme.typography.bodyMedium, color = Color.White.copy(alpha = 0.8f))
            Text(episode.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, color = Color.White)
            PlaybackStatus(playback)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 4.dp)) {
                RoundButton(
                    label = stringResource(if (playback.active) R.string.pause else R.string.resume_playback),
                    background = Mint,
                    onClick = playback::toggle,
                ) {
                    Icon(if (playback.active) LightpodIcons.Pause else LightpodIcons.Play, contentDescription = null, tint = Color.Black)
                }
                RoundButton(
                    label = stringResource(R.string.back_15_seconds),
                    background = Color.White.copy(alpha = 0.13f),
                    onClick = playback::rewind,
                ) {
                    BackFifteen()
                }
                ForwardButton(playback)
            }
            key(episode.id) { PlaybackBar(playback) }
        }
    }
}

/** Het hoesje-vak van 52×52. Hoesjes komen in fase 4; tot dan het waveform-icoon, zoals op iOS zonder hoesje. */
@Composable
private fun PodcastThumbnail() {
    Box(
        Modifier
            .size(52.dp)
            .clip(RoundedCornerShape(9.dp))
            .background(Color.White.copy(alpha = 0.12f)),
        contentAlignment = Alignment.Center,
    ) {
        Icon(LightpodIcons.Waveform, contentDescription = null, tint = Mint)
    }
}

/** Een ronde knop van 44 punten, met een aanraakvlak van minstens 48 dp. */
@Composable
fun RoundButton(label: String, background: Color, onClick: () -> Unit, content: @Composable () -> Unit) {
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

/** gobackward.15: een pijl terug met het getal 15 erin. */
@Composable
fun BackFifteen() {
    Box(contentAlignment = Alignment.Center) {
        Icon(LightpodIcons.Replay, contentDescription = null, tint = Color.White, modifier = Modifier.size(28.dp))
        Text(
            "15",
            color = Color.White,
            fontSize = 8.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(top = 4.dp),
        )
    }
}
