package nl.sandergrootendorst.lightpod.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import nl.sandergrootendorst.lightpod.Episode
import nl.sandergrootendorst.lightpod.Library
import nl.sandergrootendorst.lightpod.Message
import nl.sandergrootendorst.lightpod.Playback
import nl.sandergrootendorst.lightpod.R
import nl.sandergrootendorst.lightpod.description

/** De inhoud is hooguit 520 punten breed, zoals op iOS (voor tablets). */
fun Modifier.content(): Modifier = widthIn(max = 520.dp).fillMaxWidth()

/** Tegenhanger van RecentRows in ContentView.swift. */
private class RecentRows {
    var rows by mutableStateOf<List<Episode>>(emptyList())
    var more by mutableStateOf(false)
    var pages by mutableIntStateOf(1)

    suspend fun load(library: Library, date: Long, page: Int) {
        val offset = (page - 1) * 50
        try {
            val after = if (page == 1) null else rows.lastOrNull()
            val result = withContext(Dispatchers.IO) { library.archive.recent(now = date, limit = 51, after = after) }
            if (page == 1) rows = result.take(50)
            else if (rows.size == offset) rows = rows + result.take(50)
            more = result.size > 50
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            library.message = Message.Error(error.description)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EpisodesScreen(library: Library, playback: Playback, onAddPodcasts: () -> Unit) {
    val recent = remember { RecentRows() }
    val showsRecent = library.isLoaded && library.follows.isNotEmpty()
    val version = library.archiveVersion
    val date = library.listDate
    val history = playback.historyVersion
    LaunchedEffect(version, date, history, showsRecent) {
        recent.pages = 1
        // Volg je niets, dan is de lijst leeg (hasFollows op iOS, sinds 21645f8).
        if (!showsRecent) {
            recent.rows = emptyList()
            recent.more = false
            return@LaunchedEffect
        }
        recent.load(library, date, 1)
    }
    LaunchedEffect(recent.pages) {
        if (showsRecent && recent.pages > 1) recent.load(library, date, recent.pages)
    }

    // Sinds iOS 5185960: volg je niets, dan staat er een grote uitnodiging in plaats van de lijst.
    // Zijn er ook geen downloads, dan staat die midden op het scherm.
    val invitation = library.isLoaded && library.follows.isEmpty()
    val centered = invitation && library.saved.isEmpty()

    PullToRefreshBox(
        isRefreshing = library.refreshing,
        onRefresh = { if (showsRecent && !library.refreshing) library.toggleRefresh() },
        modifier = Modifier.fillMaxSize(),
    ) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp, if (centered) Alignment.CenterVertically else Alignment.Top),
        ) {
            if (invitation) {
                item { AddPodcastsInvitation(onAddPodcasts) }
            } else {
                item {
                    Row(Modifier.content(), verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            stringResource(R.string.recent_episodes),
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.weight(1f),
                        )
                        val label = stringResource(if (library.refreshing) R.string.stop_refreshing else R.string.check_for_new_episodes)
                        IconButton(
                            onClick = { library.toggleRefresh() },
                            enabled = library.refreshing || library.follows.isNotEmpty(),
                            colors = IconButtonDefaults.iconButtonColors(
                                containerColor = secondary(0.12f),
                                contentColor = MaterialTheme.colorScheme.onBackground,
                                disabledContainerColor = secondary(0.06f),
                            ),
                            modifier = Modifier.size(48.dp),
                        ) {
                            Icon(if (library.refreshing) LightpodIcons.Stop else LightpodIcons.Refresh, contentDescription = label)
                        }
                    }
                }
                if (library.refreshing) {
                    item { Progress(stringResource(R.string.checking_for_new_episodes)) }
                }
                if (!library.isLoaded) {
                    item { Progress(stringResource(R.string.loading_library)) }
                } else {
                    items(recent.rows, key = { "recent:" + it.id }) { episode ->
                        Column(Modifier.content()) {
                            // Wegvegen of de prullenbak haalt hem uit deze lijst (sinds iOS 21645f8).
                            val removeRecent = { playback.removeFromRecent(episode) }
                            SwipeToRemove(stringResource(R.string.remove_from_recent), removeRecent) {
                                EpisodeRow(episode, playback, library, removeRecent = removeRecent, select = { selected ->
                                    playback.select(selected, library.nextRecent(library.listDate))
                                })
                            }
                            HorizontalDivider(Modifier.padding(top = 8.dp))
                        }
                    }
                    if (recent.more) {
                        item {
                            Row(Modifier.content()) {
                                TextButton(
                                    onClick = { recent.pages += 1 },
                                    enabled = recent.pages <= (recent.rows.size + 49) / 50,
                                    colors = ButtonDefaults.textButtonColors(contentColor = Mint),
                                ) { Text(stringResource(R.string.show_more_episodes)) }
                            }
                        }
                    } else if (recent.rows.isEmpty()) {
                        item { Text(stringResource(R.string.recent_empty), color = Secondary, modifier = Modifier.content()) }
                    }
                }
            }
            // Alle downloads, nieuwste eerst (sinds iOS a1a3bff), ook als je niets volgt.
            if (library.saved.isNotEmpty()) {
                item {
                    Text(
                        stringResource(R.string.downloads),
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.content().padding(top = 16.dp),
                    )
                }
                items(library.saved, key = { "download:" + it.id }) { episode ->
                    SwipeToRemove(stringResource(R.string.remove_download), { library.startRemove(episode) }, Modifier.content()) {
                        Box(Modifier.padding(vertical = 8.dp)) {
                            EpisodeRow(episode, playback, library, select = { selected -> playback.select(selected, library.nextDownload) })
                        }
                    }
                }
            }
            library.message?.let { message ->
                item { Text(message.text(), color = Secondary, modifier = Modifier.content().padding(top = 16.dp)) }
            }
            playback.message?.let { message ->
                item { Text(message.text(), color = Secondary, modifier = Modifier.content().padding(top = 16.dp)) }
            }
        }
    }
}

/**
 * Tegenhanger van addPodcastsInvitation in ContentView.swift (sinds iOS 5185960): een grote,
 * tikbare uitnodiging met een vage antenne erachter. Tikken opent het tabblad Podcasts.
 */
@Composable
private fun AddPodcastsInvitation(onClick: () -> Unit) {
    Box(
        Modifier
            .content()
            .heightIn(min = 180.dp)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(16.dp),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            LightpodIcons.Antenna,
            contentDescription = null,
            tint = Mint.copy(alpha = 0.13f),
            modifier = Modifier.size(134.dp),
        )
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                // Mint op 60%, wat rustiger (iOS 0497cbe).
                Icon(LightpodIcons.Add, contentDescription = null, tint = Mint.copy(alpha = 0.6f), modifier = Modifier.size(32.dp))
                Spacer(Modifier.width(6.dp))
                Text(
                    stringResource(R.string.add_podcasts),
                    style = MaterialTheme.typography.headlineLarge,
                    fontWeight = FontWeight.Bold,
                    color = Mint.copy(alpha = 0.6f),
                    textAlign = TextAlign.Center,
                )
            }
            Text(
                stringResource(R.string.not_following_yet),
                style = MaterialTheme.typography.bodyMedium,
                color = Secondary,
                textAlign = TextAlign.Center,
            )
        }
    }
}

@Composable
fun Progress(label: String, modifier: Modifier = Modifier) {
    Row(
        modifier.content().padding(vertical = 8.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp, color = Secondary)
        Spacer(Modifier.width(10.dp))
        Text(label, color = Secondary)
    }
}
