package nl.sandergrootendorst.lightpod

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.net.URI
import java.net.URL
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import java.util.UUID

// Tegenhanger van Library en Downloads in AudioCache.swift: volgen, verversen, de playlist,
// downloads en hoesjes.

/**
 * Waar downloads staan (Downloads.location op iOS): in [directory] (de map Podcasts in de opslag van
 * de app), met als naam de SHA-256 van de audiolink plus de extensie uit de link, of mp3.
 * [temporary] is de plek voor halve downloads en voor het verwijderen (URL.temporaryDirectory op iOS).
 */
class Downloads(val directory: File, private val temporary: File) {
    fun location(url: String): File = File(directory, name(url))

    /** Haalt de audio op in een tijdelijk bestand. Lukt het niet, dan blijft er niets staan. */
    suspend fun fetch(url: String): File {
        temporary.mkdirs()
        val part = File(temporary, UUID.randomUUID().toString())
        try {
            Catalog.save(url, part)
            return part
        } catch (error: Throwable) {
            part.delete()
            throw error
        }
    }

    /** Zet een opgehaald bestand op zijn plek (Downloads.install op iOS, sinds f81db92); een oud bestand wordt vervangen. */
    fun install(part: File, url: String) {
        directory.mkdirs()
        Files.move(part.toPath(), location(url).toPath(), StandardCopyOption.REPLACE_EXISTING)
    }

    /** Zet een download opzij, zodat hij terug kan als de database niet meewerkt. */
    fun stage(file: File): File {
        temporary.mkdirs()
        val staging = File(temporary, UUID.randomUUID().toString())
        Files.move(file.toPath(), staging.toPath())
        return staging
    }

    fun restore(staging: File, file: File) {
        Files.move(staging.toPath(), file.toPath())
    }

    companion object {
        fun name(url: String): String {
            val key = MessageDigest.getInstance("SHA-256").digest(url.toByteArray()).joinToString("") { "%02x".format(it) }
            return key + "." + extension(url).ifEmpty { "mp3" }
        }

        /** Zoals URL.pathExtension op iOS: de extensie van het laatste deel van het pad, zonder ? of #. */
        fun extension(url: String): String {
            val path = try {
                URI(url).path
            } catch (_: Exception) {
                null
            } ?: return ""
            val last = path.trimEnd('/').substringAfterLast('/')
            val dot = last.lastIndexOf('.')
            return if (dot <= 0 || dot == last.length - 1) "" else last.substring(dot + 1)
        }
    }
}

class Library(
    val archive: EpisodeArchive,
    private val scope: CoroutineScope,
    private val downloads: Downloads,
    private val covers: Covers? = null,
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

    /** De playlist en de lijst downloads zijn gelezen; Shows en Playlists kunnen al open (sinds iOS f81db92). */
    var collectionsReady by mutableStateOf(false)
        private set

    /** De bibliotheek kon niet geopend worden; dan staat er "Try again" in plaats van de lijsten (sinds iOS f81db92). */
    var loadError by mutableStateOf<Message?>(null)
        private set

    /** De playlist: nieuwe afleveringen komen achteraan, en met Edit zet je ze in een andere volgorde. */
    var playlist by mutableStateOf<List<Episode>>(emptyList())
        private set
    var playlistIDs by mutableStateOf<Set<String>>(emptySet())
        private set

    /** Het moment waarop de lijsten gelden; wordt bijgewerkt bij openen van de app en wisselen van tabblad (listDate op iOS). */
    var listDate by mutableLongStateOf(System.currentTimeMillis())

    /** Alle downloads, nieuwste eerst (library.saved op iOS). */
    var saved by mutableStateOf<List<Episode>>(emptyList())
        private set
    var savedIDs by mutableStateOf<Set<String>>(emptySet())
        private set

    /** Afleveringen die nu gedownload of verwijderd worden: dan draait het wieltje. */
    var busy by mutableStateOf<Set<String>>(emptySet())
        private set

    /** De hoesjes die al in de cache staan (bestandsnamen, zie Catalog.coverName). */
    var availableCovers by mutableStateOf<Set<String>>(emptySet())
        private set
    private val pendingCovers = HashSet<String>()

    // Zoals op iOS: per feed de downloads in volgorde van downloaden, en apart de oude downloads
    // zonder feed (die Android zelf niet maakt, maar die de regels van iOS wel kennen).
    private val downloadsByFeed = HashMap<String, MutableList<Episode>>()
    private val legacyByShow = HashMap<String, MutableList<Episode>>()
    private val legacyByID = HashMap<String, Episode>()
    private val downloadOrder = HashMap<String, Int>()
    private var nextOrder = 0

    /** Gaat omhoog bij elke wijziging in de downloads, zodat het scherm downloads(for:) opnieuw vraagt. */
    private var downloadsVersion by mutableIntStateOf(0)

    private var loading = false

    suspend fun loadIfNeeded() {
        if (isLoaded || loading) return
        loading = true
        loadError = null
        try {
            val restored: Pair<List<Episode>, List<Episode>>
            try {
                follows = withContext(io) { archive.start() }
                restored = withContext(io) { archive.restoreCollections() }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                loadError = Message.LibraryUnavailable(error.description)
                return
            }
            // Sinds iOS f81db92 staat de playlist er al voordat de downloads op het toestel nagekeken zijn.
            playlist = restored.second
            playlistIDs = restored.second.mapTo(HashSet()) { it.id }
            collectionsReady = true
            val available = withContext(io) { availableDownloads(restored.first) }
            // Ontbrekende bestanden (bijvoorbeeld na het wissen van de opslag) uit de lijst halen. Lukt dat
            // niet, dan een melding, maar de bibliotheek opent gewoon (sinds iOS f81db92).
            val names = available.mapTo(HashSet()) { it.id }
            for (missing in restored.first) {
                if (missing.id in names) continue
                try {
                    withContext(io) { archive.removeItem(missing.id, EpisodeArchive.Collection.Downloads) }
                } catch (error: CancellationException) {
                    throw error
                } catch (_: Exception) {
                    message = Message.DownloadCleanupFailed
                }
            }
            saved = available
            savedIDs = available.mapTo(HashSet()) { it.id }
            for (item in available.asReversed()) indexDownload(item)
            downloadsVersion += 1
            isLoaded = true
        } finally {
            loading = false
        }
    }

    /**
     * Alleen de downloads waarvan het bestand er nog is (availableDownloads op iOS). Lukt het niet om de map
     * te lezen, dan per bestand, en sinds iOS f81db92 valt een download alleen af als zeker is dat het
     * bestand er niet is (niet bij bijvoorbeeld een leesfout).
     */
    private fun availableDownloads(entries: List<Episode>): List<Episode> {
        if (entries.isEmpty()) return entries
        val names = downloads.directory.list()?.toHashSet()
        return if (names != null) entries.filter { Downloads.name(it.url) in names }
        else entries.filterNot { Files.notExists(downloads.location(it.url).toPath()) }
    }

    private fun indexDownload(episode: Episode) {
        nextOrder += 1
        downloadOrder[episode.id] = nextOrder
        val feed = episode.feedURL
        if (feed != null) {
            downloadsByFeed.getOrPut(feed) { mutableListOf() }.add(episode)
        } else {
            legacyByShow.getOrPut(episode.show) { mutableListOf() }.add(episode)
            legacyByID[episode.id] = episode
        }
    }

    /** De downloads van één podcast, nieuwste eerst: voor de schakelaar "Downloaded (n)". */
    fun downloads(feed: String?, name: String, episodes: List<Episode>): List<Episode> {
        downloadsVersion // Compose tekent opnieuw als de downloads veranderen.
        val known = feed?.let { downloadsByFeed[it] }.orEmpty()
        if (legacyByID.isEmpty()) return known.asReversed().toList()
        val result = known.toMutableList()
        val seen = known.mapTo(HashSet()) { it.id }
        if (name.isNotEmpty()) {
            for (item in legacyByShow[name].orEmpty()) if (seen.add(item.id)) result.add(item)
        }
        for (episode in episodes) {
            val item = legacyByID[episode.id]
            if (item != null && seen.add(item.id)) result.add(item)
        }
        return result.sortedByDescending { downloadOrder[it.id] ?: 0 }
    }

    /** Voor de downloadknop. Loopt in de bibliotheek zelf, zodat hij doorgaat als de regel van het scherm verdwijnt. */
    fun startDownload(episode: Episode) {
        scope.launch { download(episode) }
    }

    /** Voor de prullenbak, en helemaal doorvegen in een lijst met downloads (sinds iOS a2cdfa2). */
    fun startRemove(episode: Episode): Job = scope.launch { remove(episode) }

    /**
     * Zoals Library.download op iOS: alleen bij antwoord 200, eerst naar een tijdelijk bestand, dan
     * in de lijst downloads. Lukt het opslaan in de database niet, dan gaat het bestand weer weg.
     */
    suspend fun download(episode: Episode, now: Long = System.currentTimeMillis()) {
        // Pas als de bibliotheek geladen is (sinds iOS f81db92): anders weet hij niet wat er al staat.
        if (!isLoaded || episode.id in savedIDs || episode.id in busy) return
        busy = busy + episode.id
        try {
            val item = episode.copy(firstSeen = episode.firstSeen ?: now)
            withContext(io) {
                val part = downloads.fetch(episode.url)
                try {
                    // Sinds iOS f81db92: eerst in de lijst, dan het bestand op zijn plek. Stopt de app daartussen,
                    // dan haalt het laden bij de volgende start de regel zonder bestand weer weg; er blijft
                    // nooit een bestand achter dat niet in de lijst staat.
                    val inserted = archive.insertItem(item, EpisodeArchive.Collection.Downloads)
                    try {
                        downloads.install(part, episode.url)
                    } catch (error: Exception) {
                        if (inserted > 0) archive.removeItem(item.id, EpisodeArchive.Collection.Downloads)
                        throw error
                    }
                } finally {
                    part.delete()
                }
            }
            savedIDs = savedIDs + episode.id
            saved = listOf(item) + saved
            indexDownload(item)
            downloadsVersion += 1
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            message = Message.DownloadFailed(episode.title)
        } finally {
            busy = busy - episode.id
        }
    }

    /**
     * Zoals Library.remove op iOS: het bestand gaat eerst naar een tijdelijke plek. Lukt het weghalen uit
     * de database niet, dan komt het bestand terug; anders wordt het echt verwijderd.
     */
    suspend fun remove(episode: Episode) {
        if (!isLoaded || episode.id in busy) return
        busy = busy + episode.id
        try {
            withContext(io) {
                val file = downloads.location(episode.url)
                val staging = if (file.exists()) downloads.stage(file) else null
                try {
                    archive.removeItem(episode.id, EpisodeArchive.Collection.Downloads)
                } catch (error: Exception) {
                    staging?.let { downloads.restore(it, file) }
                    throw error
                }
                staging?.delete()
            }
            saved.firstOrNull { it.id == episode.id }?.let { item ->
                val feed = item.feedURL
                if (feed != null) {
                    downloadsByFeed[feed]?.removeAll { it.id == item.id }
                } else {
                    legacyByShow[item.show]?.removeAll { it.id == item.id }
                    legacyByID.remove(item.id)
                }
                downloadOrder.remove(item.id)
                downloadsVersion += 1
            }
            savedIDs = savedIDs - episode.id
            saved = saved.filter { it.id != episode.id }
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            message = Message.DownloadNotRemoved
        } finally {
            busy = busy - episode.id
        }
    }

    /**
     * Zet het hoesje van een podcast klaar in de cache (prepareCover op iOS): hooguit 2 MB downloaden,
     * verkleinen tot 160 pixels en als PNG bewaren. Per hoesje één tegelijk; een bestaand hoesje wordt
     * niet opnieuw opgehaald.
     */
    fun prepareCover(url: String?) {
        val covers = covers ?: return
        if (url == null || !pendingCovers.add(url)) return
        scope.launch {
            try {
                withContext(io) { covers.thumbnail(url) }?.let { availableCovers = availableCovers + it }
            } finally {
                pendingCovers.remove(url)
            }
        }
    }

    private val coverLoads = HashMap<String, Deferred<File?>>()

    /**
     * Het hoesje als bestand in de cache, voor de kleine hoesjes in de lijsten (CoverImageCache op iOS,
     * sinds 21e6f63): [file] als het er al staat, anders [url] ophalen (hooguit 2 MB) en verkleinen.
     * Hetzelfde hoesje wordt maar één keer tegelijk opgehaald, ook als de rij intussen uit beeld schuift.
     */
    suspend fun cover(file: String?, url: String?): File? {
        val covers = covers ?: return null
        val name = file ?: url?.let(Catalog::coverName) ?: return null
        val load = coverLoads.getOrPut(name) {
            scope.async(start = CoroutineStart.LAZY) {
                try {
                    withContext(io) {
                        val local = covers.file(name)
                        val ready = local.exists() || (url != null && covers.thumbnail(url) != null)
                        local.takeIf { ready && it.exists() }
                    }
                } finally {
                    coverLoads.remove(name)
                }
            }
        }
        return load.await()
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

    private var orderWrite: Job? = null
    private var orderRevision = 0

    /**
     * Na slepen in Edit (sinds iOS 3704d72): de nieuwe volgorde staat meteen in beeld, en wordt daarna
     * opgeslagen, steeds na de vorige keer. Lukt opslaan niet, dan een melding, en als er intussen niet
     * opnieuw gesleept is, weer de opgeslagen volgorde.
     */
    fun reorderPlaylist(ordered: List<Episode>) {
        val ids = ordered.map { it.id }
        if (ids == playlist.map { it.id }) return
        playlist = ordered
        orderRevision += 1
        val revision = orderRevision
        val previous = orderWrite
        orderWrite = scope.launch {
            previous?.join()
            try {
                withContext(io) { archive.orderPlaylist(ids) }
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                message = Message.PlaylistOrderNotSaved
                if (revision == orderRevision) {
                    val stored = try {
                        withContext(io) { archive.playlistOrder() }
                    } catch (error: CancellationException) {
                        throw error
                    } catch (_: Exception) {
                        null
                    }
                    if (stored != null && revision == orderRevision) {
                        val ranks = stored.withIndex().associate { (rank, id) -> id to rank }
                        playlist = playlist.sortedBy { ranks[it.id] ?: Int.MAX_VALUE }
                    }
                }
            }
            if (revision == orderRevision) orderWrite = null
        }
    }

    /** Wacht tot de laatste volgorde is opgeslagen (voor de tests). */
    internal suspend fun awaitPlaylistOrder() {
        orderWrite?.join()
    }

    /** Vegen in de playlist: "Remove from playlist" (sinds iOS 3704d72). */
    fun startRemoveFromPlaylist(episode: Episode): Job = scope.launch { removeFromPlaylist(episode) }

    suspend fun removeFromPlaylist(episode: Episode) {
        if (episode.id !in playlistIDs) return
        togglePlaylist(episode)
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
            result.feed?.let {
                batches.add(url to it)
            }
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
