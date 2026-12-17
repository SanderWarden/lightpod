package nl.sandergrootendorst.lightpod.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import nl.sandergrootendorst.lightpod.Episode
import nl.sandergrootendorst.lightpod.Library
import nl.sandergrootendorst.lightpod.Message
import nl.sandergrootendorst.lightpod.Playback
import nl.sandergrootendorst.lightpod.description

/**
 * Tegenhanger van de lijst in EpisodesList (ContentView.swift): Recent Episodes, 50 per keer.
 * Sinds iOS a2cdfa2:
 * - "Show More Episodes" laadt de volgende 50 na de laatste regel, en kan pas weer als dat klaar is;
 * - een geladen lijst telt niet als de vraag intussen veranderde, of als er nog een weggeveegde
 *   aflevering bewaard wordt (anders zou die even terugkomen);
 * - Dismiss haalt de regel meteen weg, zonder Undo.
 */
internal class RecentRows(private val io: CoroutineDispatcher = Dispatchers.IO) {
    var rows by mutableStateOf<List<Episode>>(emptyList())
    var more by mutableStateOf(false)

    /** De volgende 50 worden geladen; zolang kan "Show More Episodes" niet. */
    var loadingNext by mutableStateOf(false)
        private set

    /** Laadt de eerste 50 (opnieuw). [current] zegt of de vraag nog dezelfde is als bij het begin. */
    suspend fun load(library: Library, playback: Playback, date: Long, current: () -> Boolean) {
        fetch(library, playback, date, after = null, current)
    }

    /** "Show More Episodes": de volgende 50 na de laatste regel. */
    suspend fun loadNext(library: Library, playback: Playback, date: Long, current: () -> Boolean) {
        if (loadingNext) return
        loadingNext = true
        try {
            fetch(library, playback, date, after = rows.lastOrNull(), current)
        } finally {
            loadingNext = false
        }
    }

    /** Dismiss: de regel gaat meteen uit de lijst; de luistergeschiedenis verbergt hem daarna. */
    fun dismiss(episode: Episode, playback: Playback) {
        if (rows.none { it.id == episode.id }) return
        rows = rows.filterNot { it.id == episode.id }
        playback.removeFromRecent(episode)
    }

    private suspend fun fetch(library: Library, playback: Playback, date: Long, after: Episode?, current: () -> Boolean) {
        try {
            // Sinds iOS b29ff40 laadt opnieuw laden minstens zoveel regels als er al stonden, zodat de lijst niet
            // terugspringt naar 50 na "Show More Episodes".
            val count = if (after == null) maxOf(50, rows.size) else 50
            val result = withContext(io) { library.archive.recent(now = date, limit = count + 1, after = after) }
            if (!current() || playback.pendingDismissals.isNotEmpty()) return
            val visible = result.take(count)
            if (after != null) {
                // Alleen aanvullen als de lijst nog op dezelfde plek eindigt.
                if (rows.lastOrNull()?.id != after.id) return
                rows = rows + visible
            } else if (rows != visible) {
                // Alleen een nieuwe lijst als er iets veranderde (sinds iOS b29ff40).
                rows = visible
            }
            more = result.size > count
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            library.message = Message.Error(error.description)
        }
    }
}
