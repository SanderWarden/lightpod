package nl.sandergrootendorst.lightpod

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.net.URL

// Tegenhanger van Library in AudioCache.swift: volgen, verversen en de playlist.
// Downloads komen in fase 4.

class Library(
    val archive: EpisodeArchive,
    private val scope: CoroutineScope,
    private val io: CoroutineDispatcher = Dispatchers.IO,
) {
    var follows by mutableStateOf<List<FollowedPodcast>>(emptyList())
        private set
    var archiveVersion by mutableIntStateOf(0)
        private set
    var message by mutableStateOf<Message?>(null)
    var refreshing by mutableStateOf(false)
        private set
    var isLoaded by mutableStateOf(false)
        private set

    /** De playlist, in de volgorde waarin je de afleveringen toevoegde. */
    var playlist by mutableStateOf<List<Episode>>(emptyList())
        private set
    var playlistIDs by mutableStateOf<Set<String>>(emptySet())
        private set

    /** Het moment waarop de lijsten gelden; wordt bijgewerkt bij openen van de app en wisselen van tabblad (listDate op iOS). */
    var listDate by mutableLongStateOf(System.currentTimeMillis())

    private var loading = false

    suspend fun loadIfNeeded() {
        if (isLoaded || loading) return
        loading = true
        val restored: List<Episode>
        try {
            follows = withContext(io) { archive.start() }
            restored = withContext(io) { archive.restoreCollections() }.second
        } catch (error: Exception) {
            message = Message.LibraryUnavailable(error.description)
            loading = false
            return
        }
        playlist = restored
        playlistIDs = restored.mapTo(HashSet()) { it.id }
        isLoaded = true
        loading = false
    }

    private val changingPlaylist = HashSet<String>()

    /**
     * Voor de knop + / ✓ / – (Task { await library.togglePlaylist(…) } op iOS). Het opslaan loopt
     * in de bibliotheek zelf, zodat het doorgaat als de regel intussen van het scherm verdwijnt.
     */
    fun startTogglePlaylist(episode: Episode) {
        scope.launch { togglePlaylist(episode) }
    }

    /** De knop + / ✓ / –: zet de aflevering achteraan in de playlist, of haalt hem eruit. */
    suspend fun togglePlaylist(episode: Episode) {
        if (!changingPlaylist.add(episode.id)) return
        try {
            if (episode.id in playlistIDs) {
                withContext(io) { archive.removeItem(episode.id, EpisodeArchive.Collection.Playlist) }
                playlistIDs = playlistIDs - episode.id
                playlist = playlist.filter { it.id != episode.id }
            } else {
                withContext(io) { archive.insertItem(episode, EpisodeArchive.Collection.Playlist) }
                playlistIDs = playlistIDs + episode.id
                playlist = playlist + episode
            }
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            message = Message.PlaylistNotSaved
        } finally {
            changingPlaylist.remove(episode.id)
        }
    }

    suspend fun toggle(url: String, title: String, episodes: List<Episode>, validators: FeedValidators = FeedValidators()) {
        val follow = follows.none { it.url == url }
        try {
            follows = withContext(io) { archive.setFollowed(follow, FollowedPodcast(title, url, episodes), validators) }
            archiveVersion += 1
        } catch (error: Exception) {
            message = Message.Error(error.description)
        }
    }

    private var stopRefresh: Job? = null

    /** De verversknop: start, of stopt een lopende verversing. Nooit automatisch. */
    fun toggleRefresh() {
        stopRefresh?.let {
            it.cancel()
            return
        }
        refreshing = true
        message = null
        val stop = SupervisorJob()
        stopRefresh = stop
        scope.launch {
            refresh(stop) { url, headers -> Catalog.episodes(url, headers) }
            refreshing = false
            stopRefresh = null
        }
    }

    private class RefreshResult(val podcast: FollowedPodcast, val feed: FeedContent?, val failed: Boolean)

    /**
     * Zoals Library.refresh op iOS: hooguit 3 feeds tegelijk en 1 per server, met de opgeslagen
     * validators (304 = niets nieuws), en opslaan in groepjes van 5. Na stoppen wordt wat al binnen is nog bewaard.
     */
    suspend fun refresh(stop: Job = SupervisorJob(), fetch: suspend (String, FeedValidators) -> FeedContent?) {
        val headers = try {
            withContext(io) { archive.validators() }
        } catch (error: Exception) {
            message = Message.Error(error.description)
            return
        }
        val pending = LinkedHashMap<String, MutableList<FollowedPodcast>>()
        for (podcast in follows) pending.getOrPut(host(podcast.url)) { mutableListOf() }.add(podcast)
        val hosts = pending.keys.toMutableList()
        val batches = mutableListOf<Pair<String, FeedContent>>()
        val results = Channel<RefreshResult>(Channel.UNLIMITED)
        val fetches = CoroutineScope(stop + io)
        var running = 0

        while (true) {
            while (running < 3 && !stop.isCancelled && hosts.isNotEmpty()) {
                val host = hosts.removeAt(hosts.size - 1)
                val list = pending[host]
                if (list.isNullOrEmpty()) continue
                val podcast = list.removeAt(list.size - 1)
                running += 1
                var outcome: RefreshResult? = null
                val job = fetches.launch {
                    outcome = try {
                        RefreshResult(podcast, fetch(podcast.url, headers[podcast.url] ?: FeedValidators()), false)
                    } catch (_: Exception) {
                        RefreshResult(podcast, null, failed = !stop.isCancelled)
                    }
                }
                // Ook als het ophalen gestopt wordt voordat het begon, komt er een uitslag.
                job.invokeOnCompletion { results.trySend(outcome ?: RefreshResult(podcast, null, false)) }
            }
            if (running == 0) break
            val result = results.receive()
            running -= 1
            val url = result.podcast.url
            val host = host(url)
            if (pending[host]?.isNotEmpty() == true) hosts.add(host)
            if (result.failed) message = Message.RefreshFailed(result.podcast.title)
            result.feed?.let { batches.add(url to it) }
            if (batches.size == 5) {
                commitRefresh(batches.toList())
                batches.clear()
            }
        }
        if (batches.isNotEmpty()) commitRefresh(batches.toList())
    }

    private suspend fun commitRefresh(batches: List<Pair<String, FeedContent>>) {
        try {
            if (withContext(io) { archive.apply(batches) } > 0) archiveVersion += 1
        } catch (error: Exception) {
            message = Message.Error(error.description)
        }
    }

    private fun host(url: String): String = try {
        URL(url).host?.lowercase().orEmpty()
    } catch (_: Exception) {
        ""
    }
}

internal val Throwable.description: String get() = localizedMessage ?: toString()
