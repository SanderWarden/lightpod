package nl.sandergrootendorst.lightpod

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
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

// Tegenhanger van Library in AudioCache.swift. In deze stap: volgen en verversen.
// Playlist en downloads komen later.

class Library(
    val archive: EpisodeArchive,
    private val scope: CoroutineScope,
    private val io: CoroutineDispatcher = Dispatchers.IO,
) {
    var follows by mutableStateOf<List<FollowedPodcast>>(emptyList())
        private set
    var archiveVersion by mutableIntStateOf(0)
        private set
    var message by mutableStateOf<String?>(null)
    var refreshing by mutableStateOf(false)
        private set
    var isLoaded by mutableStateOf(false)
        private set

    /** Het moment waarop de lijsten gelden; wordt bijgewerkt bij openen van de app en wisselen van tabblad (listDate op iOS). */
    var listDate by mutableLongStateOf(System.currentTimeMillis())

    private var loading = false

    suspend fun loadIfNeeded() {
        if (isLoaded || loading) return
        loading = true
        try {
            follows = withContext(io) { archive.start() }
        } catch (error: Exception) {
            message = "Couldn’t open your episode library. " + error.description
            loading = false
            return
        }
        isLoaded = true
        loading = false
    }

    suspend fun toggle(url: String, title: String, episodes: List<Episode>, validators: FeedValidators = FeedValidators()) {
        val follow = follows.none { it.url == url }
        try {
            follows = withContext(io) { archive.setFollowed(follow, FollowedPodcast(title, url, episodes), validators) }
            archiveVersion += 1
        } catch (error: Exception) {
            message = error.description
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
            message = error.description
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
            if (result.failed) message = "Couldn’t refresh episodes for ${result.podcast.title}."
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
            message = error.description
        }
    }

    private fun host(url: String): String = try {
        URL(url).host?.lowercase().orEmpty()
    } catch (_: Exception) {
        ""
    }
}

internal val Throwable.description: String get() = localizedMessage ?: toString()
