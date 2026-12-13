package nl.sandergrootendorst.lightpod.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import nl.sandergrootendorst.lightpod.Episode
import nl.sandergrootendorst.lightpod.Library
import nl.sandergrootendorst.lightpod.Playback
import nl.sandergrootendorst.lightpod.R
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale
import kotlin.math.roundToInt

// Ontwerp "Lightpod – compact redesign", A (lijst). Nieuw ten opzichte van iOS (EpisodeRow in
// ContentView.swift): een regel is alleen tekst, titel met daaronder podcast en datum, plus kleine
// tekens voor "gedownload" en "in de playlist". Tikken speelt (of pauzeert wat nu speelt). Naar links
// vegen toont de knoppen Playlist en Download (of Remove voor een download). TalkBack biedt dezelfde
// knoppen als acties aan.

private val dateFormat: DateTimeFormatter =
    DateTimeFormatter.ofLocalizedDate(FormatStyle.LONG).withLocale(Locale.ENGLISH)
private val shortDate: DateTimeFormatter = DateTimeFormatter.ofPattern("d MMM", Locale.ENGLISH)
private val shortDateYear: DateTimeFormatter = DateTimeFormatter.ofPattern("d MMM yyyy", Locale.ENGLISH)

fun episodeDate(milliseconds: Long): String =
    Instant.ofEpochMilli(milliseconds).atZone(ZoneId.systemDefault()).format(dateFormat)

/** Korte datum voor in de lijst: "11 Dec", of met jaar als het niet dit jaar is. */
fun shortEpisodeDate(milliseconds: Long): String {
    val date = Instant.ofEpochMilli(milliseconds).atZone(ZoneId.systemDefault()).toLocalDate()
    return date.format(if (date.year == LocalDate.now().year) shortDate else shortDateYear)
}

/** Grijs uit het ontwerp voor bijzaken. */
val MetaGray = Color(0xFF8E8E93)
private val RowDivider = Color(0xFF232325)
private val ActionGray = Color(0xFF2C2C2E)
private val ActionWidth = 68.dp

@Composable
fun EpisodeRow(
    episode: Episode,
    playback: Playback,
    library: Library,
    select: (Episode) -> Unit,
    podcastDetail: Boolean = false,
    inPlaylist: Boolean = false,
    divider: Boolean = true,
) {
    val isActive = playback.active && playback.episode?.id == episode.id
    val isCurrent = playback.episode?.id == episode.id
    val added = episode.id in library.playlistIDs
    val saved = episode.id in library.savedIDs
    val busy = episode.id in library.busy

    val scope = rememberCoroutineScope()
    val offset = remember { Animatable(0f) }
    val reveal = with(LocalDensity.current) { (ActionWidth * 2).toPx() }
    fun close() = scope.launch { offset.animateTo(0f, tween(180)) }

    val playlistLabel = stringResource(if (added) R.string.remove_from_playlist else R.string.add_to_playlist)
    val downloadLabel = stringResource(if (saved) R.string.remove_download else R.string.download_episode)
    val togglePlaylist = { library.startTogglePlaylist(episode) }
    val toggleDownload = { if (saved) library.startRemove(episode) else library.startDownload(episode) }

    Box(
        Modifier
            .fillMaxWidth()
            .clipToBounds()
            .semantics {
                customActions = listOf(
                    CustomAccessibilityAction(playlistLabel) { togglePlaylist(); true },
                    CustomAccessibilityAction(downloadLabel) { if (!busy) toggleDownload(); true },
                )
            }
    ) {
        // De knoppen achter de regel, zichtbaar na naar links vegen.
        Row(Modifier.matchParentSize(), horizontalArrangement = Arrangement.End) {
            SwipeAction(
                label = stringResource(R.string.tab_playlist),
                icon = if (added) LightpodIcons.ListCheck else LightpodIcons.ListAdd,
                background = ActionGray,
                content = Color.White,
            ) {
                togglePlaylist()
                close()
            }
            if (saved) {
                SwipeAction(stringResource(R.string.remove), LightpodIcons.Trash, ActionGray, Color.White) {
                    toggleDownload()
                    close()
                }
            } else {
                SwipeAction(stringResource(R.string.download), LightpodIcons.DownloadLine, Mint, Color.Black, busy = busy) {
                    if (!busy) toggleDownload()
                    close()
                }
            }
        }
        // De regel zelf.
        Column(
            Modifier
                .offset { IntOffset(offset.value.roundToInt(), 0) }
                .fillMaxWidth()
                .background(Color.Black)
                .pointerInput(reveal) {
                    detectHorizontalDragGestures(
                        onDragEnd = {
                            scope.launch { offset.animateTo(if (offset.value < -reveal / 2) -reveal else 0f, tween(180)) }
                        },
                        onDragCancel = { close() },
                    ) { change, amount ->
                        change.consume()
                        scope.launch { offset.snapTo((offset.value + amount).coerceIn(-reveal, 0f)) }
                    }
                }
                .clickable(
                    role = Role.Button,
                    onClickLabel = stringResource(if (isActive) R.string.pauses_episode else R.string.plays_episode),
                ) {
                    when {
                        offset.value != 0f -> close()
                        isActive -> playback.pause()
                        else -> select(episode)
                    }
                }
                .heightIn(min = 48.dp)
                .padding(vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            Text(
                episode.title,
                fontSize = 15.sp,
                lineHeight = 20.sp,
                fontWeight = FontWeight.Medium,
                color = if (isCurrent) Mint else Color.White,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
                if (isCurrent) Icon(LightpodIcons.Bars, contentDescription = null, tint = Mint, modifier = Modifier.size(12.dp))
                val parts = mutableListOf<String>()
                if (!podcastDetail) parts += episode.show
                val remaining = playback.remainingMinutes
                if (isCurrent && remaining != null) parts += stringResource(R.string.minutes_remaining, remaining)
                else episode.published?.let { parts += if (podcastDetail) episodeDate(it) else shortEpisodeDate(it) }
                Text(parts.joinToString(" · "), fontSize = 12.sp, lineHeight = 16.sp, color = MetaGray, maxLines = 1)
                if (busy) {
                    CircularProgressIndicator(Modifier.size(10.dp), strokeWidth = 1.5.dp, color = MetaGray)
                } else if (saved) {
                    Icon(LightpodIcons.DownloadLine, contentDescription = stringResource(R.string.downloaded), tint = Mint, modifier = Modifier.size(12.dp))
                }
                if (added) {
                    Icon(
                        LightpodIcons.ListCheck,
                        contentDescription = stringResource(R.string.in_playlist),
                        tint = MetaGray,
                        modifier = Modifier.size(12.dp),
                    )
                }
            }
        }
        if (divider) {
            Box(
                Modifier
                    .align(Alignment.BottomStart)
                    .fillMaxWidth()
                    .height(0.5.dp)
                    .background(RowDivider)
            )
        }
    }
}

/** Een knop achter de regel: pictogram met een kort woord eronder. */
@Composable
private fun SwipeAction(
    label: String,
    icon: ImageVector,
    background: Color,
    content: Color,
    busy: Boolean = false,
    onClick: () -> Unit,
) {
    Column(
        Modifier
            .width(ActionWidth)
            .fillMaxHeight()
            .background(background)
            .clickable(onClick = onClick)
            // TalkBack gebruikt de acties op de regel zelf; deze knoppen zijn alleen voor vegen.
            .clearAndSetSemantics {},
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterVertically),
    ) {
        if (busy) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp, color = content)
        else Icon(icon, contentDescription = null, tint = content, modifier = Modifier.size(18.dp))
        Text(label, fontSize = 11.sp, fontWeight = FontWeight.Medium, color = content)
    }
}
