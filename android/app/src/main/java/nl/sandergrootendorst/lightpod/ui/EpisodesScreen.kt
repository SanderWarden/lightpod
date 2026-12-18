package nl.sandergrootendorst.lightpod.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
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
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import nl.sandergrootendorst.lightpod.Library
import nl.sandergrootendorst.lightpod.Playback
import nl.sandergrootendorst.lightpod.PlaybackSource
import nl.sandergrootendorst.lightpod.R
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.sp

/** De inhoud is hooguit 520 punten breed, zoals op iOS (voor tablets). */
fun Modifier.content(): Modifier = widthIn(max = 520.dp).fillMaxWidth()

/** Waar Recent Episodes van afhangt (Query in EpisodesList op iOS). */
private data class RecentQuery(val version: Int, val date: Long, val history: Int, val hasFollows: Boolean)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EpisodesScreen(library: Library, playback: Playback, onlyDownloads: Boolean, onAddPodcasts: () -> Unit) {
    val recent = remember { RecentRows() }
    val showsRecent = library.isLoaded && library.follows.isNotEmpty()
    val date = library.listDate
    val query = RecentQuery(library.archiveVersion, date, playback.historyVersion, showsRecent)
    val currentQuery by rememberUpdatedState(query)
    val scope = rememberCoroutineScope()
    LaunchedEffect(query) {
        // Volg je niets, dan is de lijst leeg (hasFollows op iOS, sinds 21645f8).
        if (!showsRecent) {
            recent.rows = emptyList()
            recent.more = false
            return@LaunchedEffect
        }
        recent.load(library, playback, date) { currentQuery == query }
    }

    // Volg je niets, dan geen Recent Episodes. Sinds iOS b29ff40 toont "Downloads (n)" in de kop alleen de downloads.
    val showsRecentList = !onlyDownloads && !(library.isLoaded && library.follows.isEmpty())

    // Eén teken dat er ververst wordt (sinds iOS 12b5d1c): na omlaag trekken het trekrondje bovenaan, na de
    // knop in de kop een los wieltje midden in beeld. Omlaag trekken tijdens verversen neemt het over.
    var pulling by remember { mutableStateOf(false) }
    LaunchedEffect(library.refreshing) { if (!library.refreshing) pulling = false }

    PullToRefreshBox(
        isRefreshing = library.refreshing && pulling,
        onRefresh = {
            if (showsRecent) {
                pulling = true
                if (!library.refreshing) library.toggleRefresh()
            }
        },
        modifier = Modifier.fillMaxSize(),
    ) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, top = 0.dp, end = 16.dp, bottom = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            if (showsRecentList) {
                // De verversknop staat in de kop bovenaan (Ralfs ontwerp).
                if (!library.isLoaded) {
                    item { Progress(stringResource(R.string.loading_library)) }
                } else {
                    items(recent.rows, key = { "recent:" + it.id }) { episode ->
                        Box(Modifier.content()) {
                            // Naar links vegen (Dismiss) haalt hem uit deze lijst (sinds iOS 21645f8), meteen en
                            // zonder Undo (sinds iOS a2cdfa2).
                            EpisodeRow(episode, playback, library, removeRecent = { recent.dismiss(episode, playback) }, select = { selected ->
                                playback.select(selected, PlaybackSource.Recent)
                            })
                        }
                    }
                    if (recent.more) {
                        item {
                            Row(Modifier.content()) {
                                TextButton(
                                    onClick = { scope.launch { recent.loadNext(library, playback, date) { currentQuery == query } } },
                                    enabled = !recent.loadingNext,
                                    colors = ButtonDefaults.textButtonColors(contentColor = Mint),
                                ) { Text(stringResource(R.string.show_more_episodes), fontSize = 13.sp, fontWeight = FontWeight.Medium) }
                            }
                        }
                    }
                }
            }
            // Alle downloads, nieuwste eerst (sinds iOS a1a3bff), ook als je niets volgt.
            if (library.saved.isNotEmpty()) {
                // Een kleine kop met het aantal; naar links vegen verwijdert de download.
                item {
                    Row(Modifier.content().padding(top = 14.dp, bottom = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            stringResource(R.string.downloads),
                            fontSize = 15.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = Color.White,
                            modifier = Modifier.weight(1f).semantics { heading() },
                        )
                        Text(library.saved.size.toString(), fontSize = 12.sp, color = MetaGray)
                    }
                }
                items(library.saved, key = { "download:" + it.id }) { episode ->
                    Box(Modifier.content()) {
                        EpisodeRow(episode, playback, library, select = { selected ->
                            playback.select(selected, PlaybackSource.Downloads)
                        })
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
        // Over de lijst heen (de overlay op iOS), één van drie:
        // - verversen via de knop: alleen een wieltje midden in beeld, zonder tekst; tikken gaat erdoorheen naar de lijst;
        // - je volgt niets en hebt geen downloads: de uitnodiging (sinds iOS 5185960). Sinds iOS 806eda2 alleen
        //   dan; met downloads staat er geen uitnodiging meer boven de lijst;
        // - Recent Episodes is leeg en er is verder niets: "Episodes from podcasts you follow appear here." met
        //   een pictogram (sinds iOS 806eda2; daarvoor een grijze regel in de lijst).
        // De uitnodiging en de melding staan sinds iOS 7b86d24 op 39% van de hoogte (EmptyMessagePosition).
        when {
            library.refreshing && !pulling ->
                CircularProgressIndicator(Modifier.align(Alignment.Center).size(20.dp), strokeWidth = 2.dp, color = Secondary)
            library.isLoaded && library.follows.isEmpty() && library.saved.isEmpty() ->
                AddPodcastsInvitation(onAddPodcasts)
            library.isLoaded && !onlyDownloads && !pulling && recent.rows.isEmpty() && library.saved.isEmpty() &&
                library.message == null && playback.message == null ->
                EmptyTabMessage(LightpodIcons.Inbox, stringResource(R.string.recent_empty))
        }
    }
}

/**
 * Tegenhanger van addPodcastsInvitation in ContentView.swift (sinds iOS 5185960): een tikbare uitnodiging die het
 * tabblad Shows opent. Sinds iOS 66903e2 rustig, in dezelfde stijl als een leeg tabblad: een bakje, "+ Add podcasts"
 * en een regel uitleg, alles in wit op 25%. Sinds iOS 7b86d24 op dezelfde hoogte als de andere meldingen.
 */
@Composable
private fun AddPodcastsInvitation(onClick: () -> Unit) {
    EmptyMessagePosition {
        Column(
            Modifier
                .fillMaxWidth()
                .clickable(role = Role.Button, onClick = onClick)
                .padding(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(Modifier.height(44.dp), contentAlignment = Alignment.Center) {
                Icon(LightpodIcons.Inbox, contentDescription = null, tint = EmptyStateText, modifier = Modifier.size(36.dp))
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(LightpodIcons.Add, contentDescription = null, tint = EmptyStateText, modifier = Modifier.size(22.dp))
                Spacer(Modifier.width(6.dp))
                Text(
                    stringResource(R.string.add_podcasts),
                    fontSize = 22.sp,
                    lineHeight = 28.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = EmptyStateText,
                    textAlign = TextAlign.Center,
                )
            }
            Text(
                stringResource(R.string.not_following_yet),
                fontSize = 15.sp,
                lineHeight = 20.sp,
                color = EmptyStateText,
                textAlign = TextAlign.Center,
            )
        }
    }
}

/**
 * Waar een melding op een leeg scherm staat (EmptyMessagePosition op iOS, sinds 7b86d24): over de hele breedte,
 * met de bovenkant op 39% van de hoogte, zodat de meldingen op alle tabbladen even hoog staan.
 */
@Composable
fun EmptyMessagePosition(content: @Composable () -> Unit) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        Box(Modifier.fillMaxWidth().padding(top = maxHeight * 0.39f), contentAlignment = Alignment.TopCenter) {
            content()
        }
    }
}

/**
 * De melding bij een leeg tabblad (EmptyTabMessage op iOS, sinds 806eda2): een pictogram, een vette titel en
 * eventueel een regel uitleg, gecentreerd en hooguit 350 punten breed. Tikken gaat erdoorheen naar de lijst.
 * Sinds iOS 66903e2 in wit op 25%; sinds 7b86d24 op 39% van de hoogte, met het pictogram in een vak van 44 hoog.
 */
@Composable
fun EmptyTabMessage(icon: ImageVector, title: String, detail: String? = null) {
    EmptyMessagePosition {
        Column(
            Modifier.widthIn(max = 350.dp).padding(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(Modifier.height(44.dp), contentAlignment = Alignment.Center) {
                Icon(icon, contentDescription = null, tint = EmptyStateText, modifier = Modifier.size(36.dp))
            }
            Text(title, fontSize = 20.sp, lineHeight = 25.sp, fontWeight = FontWeight.Bold, color = EmptyStateText, textAlign = TextAlign.Center)
            if (detail != null) Text(detail, fontSize = 15.sp, lineHeight = 20.sp, color = EmptyStateText, textAlign = TextAlign.Center)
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
