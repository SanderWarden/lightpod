package nl.sandergrootendorst.lightpod.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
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
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import nl.sandergrootendorst.lightpod.Episode
import nl.sandergrootendorst.lightpod.Library
import kotlin.math.max
import kotlin.math.roundToInt

// Tegenhanger van EpisodeSwipe in ContentView.swift. Sinds iOS 1b68762 (build 29) weer de gewone veegknoppen van het
// systeem (swipeActions), met aan elke kant hooguit één knop:
// - naar rechts (leading): "Add to playlist", of "Download" als hij al in de playlist staat. Zet hem in de playlist
//   en downloadt hem (queueForListening, sinds iOS 4a16bcc);
// - naar links (trailing): de rode knop om weg te halen (Dismiss, Remove from playlist of Remove download).
// Een stukje vegen toont de knop; helemaal doorvegen voert hem meteen uit (allowsFullSwipe). In Edit kun je niet
// vegen. Android heeft geen veegknoppen voor lijsten; dit tekent ze na, zoals de knoppen achter een regel vóór
// iOS 7b86d24.

/** Hoe breed een knop achter de regel is. */
private val ActionWidth = 68.dp

/** Vanaf welk deel van de breedte helemaal doorvegen de knop meteen uitvoert. */
private const val FULL_SWIPE = 0.6f

/**
 * Naar rechts vegen mag (canAdd op iOS): de bibliotheek is geladen, en de aflevering staat nog niet in de playlist,
 * of wel maar is nog niet gedownload en wordt ook niet gedownload.
 */
fun Library.canAddAndDownload(episode: Episode): Boolean =
    isLoaded && (episode.id !in playlistIDs || (episode.id !in savedIDs && episode.id !in busy))

/** Een knop achter de regel. [destructive] is rood en haalt de regel meestal weg (role: .destructive op iOS). */
class RowAction(
    val label: String,
    val icon: ImageVector,
    val destructive: Boolean,
    val run: () -> Unit,
)

/** De schuif van een regel: open (een knop in beeld) of dicht. Tikken op een open regel sluit hem. */
@Stable
class RowSwipeState internal constructor(
    internal val offset: Animatable<Float, AnimationVector1D>,
    private val scope: CoroutineScope,
) {
    val isOpen: Boolean get() = offset.value != 0f

    fun close() {
        scope.launch { offset.animateTo(0f, tween(180)) }
    }
}

@Composable
fun rememberRowSwipeState(): RowSwipeState {
    val scope = rememberCoroutineScope()
    return remember { RowSwipeState(Animatable(0f), scope) }
}

/**
 * Een regel met een veegknop links ([leading]) en/of rechts ([trailing]). Zonder knoppen kun je niet vegen; een open
 * kant zonder knop (bijvoorbeeld in Edit) gaat dicht.
 */
@Composable
fun SwipeActionsRow(
    state: RowSwipeState,
    leading: RowAction?,
    trailing: RowAction?,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val offset = state.offset
    val reveal = with(LocalDensity.current) { ActionWidth.toPx() }
    var width by remember { mutableIntStateOf(0) }
    val currentLeading by rememberUpdatedState(leading)
    val currentTrailing by rememberUpdatedState(trailing)

    LaunchedEffect(leading == null, trailing == null) {
        if ((offset.value > 0f && leading == null) || (offset.value < 0f && trailing == null)) offset.snapTo(0f)
    }

    /** Voert een knop uit: de regel schuift helemaal opzij en komt daarna terug, als hij er nog staat. */
    fun perform(action: RowAction, toRight: Boolean) = scope.launch {
        if (width > 0) offset.animateTo(if (toRight) width.toFloat() else -width.toFloat(), tween(150))
        action.run()
        // Weghalen haalt de regel meestal uit de lijst; blijft hij staan (bijvoorbeeld een download op een
        // podcastpagina), dan komt hij na een moment terug.
        if (action.destructive) delay(300)
        offset.animateTo(0f, tween(180))
    }

    Box(
        modifier
            .fillMaxWidth()
            .onSizeChanged { width = it.width }
            .clipToBounds()
    ) {
        val value = offset.value
        val density = LocalDensity.current
        // De knop achter de regel groeit mee over de vrijgekomen ruimte.
        val stretched = with(density) { max(ActionWidth.toPx(), kotlin.math.abs(value)).toDp() }
        if (value > 0f && leading != null) {
            Row(Modifier.matchParentSize(), horizontalArrangement = Arrangement.Start) {
                SwipeButton(leading, stretched, Mint, Color.Black) { perform(leading, toRight = true) }
            }
        } else if (value < 0f && trailing != null) {
            Row(Modifier.matchParentSize(), horizontalArrangement = Arrangement.End) {
                SwipeButton(trailing, stretched, Destructive, Color.White) { perform(trailing, toRight = false) }
            }
        }
        Box(
            Modifier
                .offset { IntOffset(offset.value.roundToInt(), 0) }
                .fillMaxWidth()
                .background(MaterialTheme.colorScheme.background)
                .then(
                    if (leading == null && trailing == null) Modifier
                    else Modifier.pointerInput(leading != null, trailing != null) {
                        detectHorizontalDragGestures(
                            onDragEnd = {
                                val end = offset.value
                                val right = currentLeading
                                val left = currentTrailing
                                when {
                                    right != null && end > width * FULL_SWIPE -> perform(right, toRight = true)
                                    left != null && end < -width * FULL_SWIPE -> perform(left, toRight = false)
                                    right != null && end > reveal / 2 -> scope.launch { offset.animateTo(reveal, tween(180)) }
                                    left != null && end < -reveal / 2 -> scope.launch { offset.animateTo(-reveal, tween(180)) }
                                    else -> state.close()
                                }
                            },
                            onDragCancel = { state.close() },
                        ) { change, amount ->
                            change.consume()
                            val most = if (currentLeading != null) width.toFloat() else 0f
                            val least = if (currentTrailing != null) -width.toFloat() else 0f
                            scope.launch { offset.snapTo((offset.value + amount).coerceIn(least, most)) }
                        }
                    }
                ),
        ) {
            content()
        }
    }
}

/** De knop achter de regel: pictogram met een kort woord eronder. TalkBack gebruikt de acties op de regel zelf. */
@Composable
private fun SwipeButton(action: RowAction, width: androidx.compose.ui.unit.Dp, background: Color, content: Color, onClick: () -> Unit) {
    Column(
        Modifier
            .width(width)
            .fillMaxHeight()
            .background(background)
            .clickable(onClick = onClick)
            .clearAndSetSemantics {},
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterVertically),
    ) {
        Icon(action.icon, contentDescription = null, tint = content, modifier = Modifier.size(18.dp))
        Text(
            action.label,
            fontSize = 11.sp,
            lineHeight = 13.sp,
            fontWeight = FontWeight.Medium,
            color = content,
            textAlign = TextAlign.Center,
            maxLines = 2,
            modifier = Modifier.padding(horizontal = 4.dp),
        )
    }
}
