package nl.sandergrootendorst.lightpod.ui

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitHorizontalTouchSlopOrCancellation
import androidx.compose.foundation.gestures.horizontalDrag
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import nl.sandergrootendorst.lightpod.Episode
import nl.sandergrootendorst.lightpod.Library
import kotlin.math.abs

// Tegenhanger van EpisodeSwipe in ContentView.swift (sinds iOS 7b86d24, build 27). Er staan geen knoppen meer achter
// een regel; doorvegen doet meteen iets, zonder dat de regel meeschuift (zoals op iOS):
// - naar rechts: achteraan in de playlist en downloaden (in iOS 66903e2 eerst alleen "Add to playlist");
// - naar links: weghalen, als de lijst dat kent (Dismiss, uit de playlist, of de download verwijderen).
// Het telt pas als je minstens de halve breedte veegt, en duidelijk meer opzij dan omhoog of omlaag.

/**
 * Naar rechts vegen mag (canAdd op iOS): de bibliotheek is geladen, en de aflevering staat nog niet in de playlist,
 * of wel maar is nog niet gedownload en wordt ook niet gedownload.
 */
fun Library.canAddAndDownload(episode: Episode): Boolean =
    isLoaded && (episode.id !in playlistIDs || (episode.id !in savedIDs && episode.id !in busy))

/**
 * Het veeggebaar op een regel (de DragGesture van EpisodeSwipe op iOS). [left] en [right] worden pas na het vegen
 * aangeroepen; geef functies die de actuele toestand lezen (bijvoorbeeld via rememberUpdatedState), want het gebaar
 * wordt niet opnieuw opgezet als de regel opnieuw getekend wordt. Uit in Edit ([enabled] is dan false).
 */
fun Modifier.episodeSwipe(enabled: Boolean, left: () -> Unit, right: () -> Unit): Modifier =
    if (!enabled) this
    else pointerInput(Unit) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false)
            var end = down.position
            // Eerst opzij voorbij de aanraakdrempel; gaat het eerst omhoog of omlaag, dan scrolt de lijst.
            val drag = awaitHorizontalTouchSlopOrCancellation(down.id) { change, _ ->
                change.consume()
                end = change.position
            } ?: return@awaitEachGesture
            end = drag.position
            val finished = horizontalDrag(drag.id) { change ->
                change.consume()
                end = change.position
            }
            if (!finished) return@awaitEachGesture
            val dx = end.x - down.position.x
            val dy = end.y - down.position.y
            if (size.width > 0 && abs(dx) >= size.width * 0.5f && abs(dx) > 2 * abs(dy)) {
                if (dx < 0) left() else right()
            }
        }
    }
