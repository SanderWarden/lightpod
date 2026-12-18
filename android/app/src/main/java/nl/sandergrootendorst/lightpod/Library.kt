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
 * Kijkt of een opgehaald bestand audio is die af te spelen valt (Downloads.validate op iOS, sinds b29ff40).
 * Op de telefoon Androids MediaExtractor (AndroidAudioCheck.kt); in de tests zonder controle of een nep.
 */
fun interface AudioCheck {
    fun isPlayableAudio(file: File): Boolean
}

/**
 * Waar downloads staan (Downloads.location op iOS): in [directory] (de map Podcasts in de opslag van
 * de app), met als naam de SHA-256 van de audiolink plus de extensie uit de link, of mp3.
 * [temporary] is de plek voor halve downloads en voor het verwijderen (URL.temporaryDirectory op iOS).
 */
class Downloads(val directory: File, private val temporary: File, private val audioCheck: AudioCheck? = null) {
    fun location(url: String): File = File(directory, name(url))

    /**
     * Sinds iOS b29ff40: een download telt alleen als het audio is die af te spelen valt, en niet bijvoorbeeld
     * een foutpagina van de server. Anders geeft hij een fout, en blijft het oude bestand (als dat er is) staan.
     */
    fun validate(part: File) {
        if (audioCheck?.isPlayableAudio(part) == false) throw java.io.IOException("not playable audio")
    }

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

    /** De playlist en de downloads zijn gelezen en nagekeken; Shows en Playlist kunnen al open (sinds iOS f81db92). */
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
            val pick: EpisodeArchive.NextPick?
            val available: List<Episode>
            val migrated: List<Episode>
            try {
                follows = withContext(io) { archive.start() }
                restored = withContext(io) { archive.restoreCollections() }
                pick = withContext(io) { archive.nextPick() }
                available = withContext(io) { availableDownloads(restored.first) }
                // Sinds iOS 4a16bcc horen downloads in de playlist: eenmalig komen alle downloads die er nog niet
                // in stonden achteraan erbij (migratie 5).
                migrated = withContext(io) { archive.migrateDownloadedPlaylistItems(available) }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                loadError = Message.LibraryUnavailable(error.description)
                return
            }
            // Sinds iOS f81db92 staat de playlist er voordat de bibliotheek helemaal geladen is; sinds iOS 4a16bcc pas
            // nadat de downloads op het toestel nagekeken zijn, omdat de omzetting hierboven die nodig heeft.
            playlist = restored.second + migrated
            playlistIDs = playlist.mapTo(HashSet()) { it.id }
            nextPick = pick
            collectionsReady = true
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

    /**
     * Om te gaan luisteren (queueForListening op iOS, sinds 4a16bcc): achteraan in de playlist en daarna downloaden,
     * als hij in de playlist staat. Voor naar rechts vegen en "Add to playlist" in het afspeelblad.
     */
    suspend fun queueForListening(episode: Episode) {
        addToPlaylist(episode)
        if (episode.id in playlistIDs) download(episode)
    }

    /** [queueForListening] in de bibliotheek zelf, zodat het doorgaat als de regel van het scherm verdwijnt. */
    fun startQueueForListening(episode: Episode): Job = scope.launch { queueForListening(episode) }

    /** Afleveringen die nu gedownload worden, en welke daarvan intussen zijn afgelopen (sinds iOS 4a16bcc). */
    private val downloading = HashSet<String>()
    private val finishedWhileDownloading = HashSet<String>()

    /**
     * Na afloop van een aflevering (finishListening op iOS, sinds 4a16bcc): uit de playlist, en de download gaat weg.
     * Wordt hij nog gedownload, dan gaat de download weg zodra die klaar is, en komt hij niet opnieuw in de playlist.
     */
    suspend fun finishListening(episode: Episode) {
        if (episode.id in downloading) finishedWhileDownloading += episode.id
        removeFromPlaylist(episode)
        if (episode.id in savedIDs) remove(episode)
    }

    /** Voor de prullenbak, en helemaal doorvegen in een lijst met downloads (sinds iOS a2cdfa2). */
    fun startRemove(episode: Episode): Job = scope.launch { remove(episode) }

    /** Afleveringen waarvan de laatste download mislukte: de knop heet dan "Retry download" (sinds iOS b29ff40). */
    var failedDownloads by mutableStateOf<Set<String>>(emptySet())
        private set

    /**
     * Zoals Library.download op iOS: alleen bij antwoord 200, eerst naar een tijdelijk bestand, dan
     * in de lijst downloads. Lukt het opslaan in de database niet, dan gaat het bestand weer weg.
     * Sinds iOS b29ff40 moet het bestand af te spelen audio zijn, en kan [replacing] een bestaande download
     * vervangen ("Download again" na een download die niet speelt). Sinds iOS 4a16bcc komt een nieuwe download ook
     * achteraan in de playlist. Geeft true als het lukte.
     */
    suspend fun download(episode: Episode, replacing: Boolean = false, now: Long = System.currentTimeMillis()): Boolean {
        // Pas als de bibliotheek geladen is (sinds iOS f81db92): anders weet hij niet wat er al staat.
        if (!isLoaded || (!replacing && episode.id in savedIDs) || episode.id in busy) return false
        busy = busy + episode.id
        val shouldEnqueue = !replacing && episode.id !in playlistIDs
        downloading += episode.id
        try {
            val item = episode.copy(firstSeen = episode.firstSeen ?: now)
            withContext(io) {
                val part = downloads.fetch(episode.url)
                try {
                    downloads.validate(part)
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
            // Bij vervangen staat hij al in de lijst.
            if (episode.id !in savedIDs) {
                savedIDs = savedIDs + episode.id
                saved = listOf(item) + saved
                indexDownload(item)
                downloadsVersion += 1
            }
            // Downloads horen in de playlist (sinds iOS 4a16bcc), tenzij hij intussen is afgelopen.
            if (shouldEnqueue && episode.id !in finishedWhileDownloading) addToPlaylist(item)
            failedDownloads = failedDownloads - episode.id
            return true
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            failedDownloads = failedDownloads + episode.id
            message = Message.DownloadFailed(episode.title)
            return false
        } finally {
            downloading -= episode.id
            busy = busy - episode.id
            // Afgelopen terwijl hij gedownload werd: de download gaat alsnog weg (sinds iOS 4a16bcc).
            if (finishedWhileDownloading.remove(episode.id) && episode.id in savedIDs) scope.launch { remove(episode) }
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

    /**
     * Alleen een hoesje dat al in de cache staat, zonder iets op te halen (localOnly op iOS, sinds 4a16bcc): voor de
     * hoesjes in "Recently played".
     */
    suspend fun localCover(file: String?, url: String?): File? {
        val covers = covers ?: return null
        val name = file ?: url?.let(Catalog::coverName) ?: return null
        return withContext(io) { covers.file(name).takeIf { it.exists() } }
    }

    /**
     * De aflevering die met "Play next" als volgende staat (nextPick op iOS, sinds b29ff40). Hij staat ook in de
     * playlist, direct na wat er speelt; [EpisodeArchive.NextPick.originalIndex] is waar hij eerst stond.
     */
    var nextPick by mutableStateOf<EpisodeArchive.NextPick?>(null)
        private set

    /**
     * Wordt aangeroepen vlak voordat een aflevering uit de playlist gaat, met de aflevering die erna kwam
     * (willRemovePlaylistItem op iOS): zo weet Playback welke de volgende is als wat speelt eruit gaat.
     */
    var willRemovePlaylistItem: ((removed: String, next: String?) -> Unit)? = null

    private var orderWrite: Job? = null
    private var orderRevision = 0
    private var queueNeedsReload = false

    /**
     * Zet de playlist (applyQueue op iOS, sinds b29ff40): de nieuwe toestand staat meteen in beeld, en wordt daarna
     * in één keer bewaard, steeds na de vorige keer. Lukt bewaren niet, dan "Couldn’t save your playlist.", en
     * daarna weer de playlist en "Play next" zoals ze bewaard zijn (als er intussen niets nieuws kwam). Tot dat
     * gelukt is, wordt er niets meer bewaard. Lukt ook dat niet, dan "Couldn’t reload your playlist.".
     */
    private fun applyQueue(order: List<Episode>, pick: EpisodeArchive.NextPick?, adding: Episode? = null, removing: String? = null): Job {
        playlist = order
        playlistIDs = order.mapTo(HashSet()) { it.id }
        nextPick = pick
        orderRevision += 1
        val revision = orderRevision
        val previous = orderWrite
        val ids = order.map { it.id }
        val task = scope.launch {
            previous?.join()
            if (!queueNeedsReload) {
                try {
                    withContext(io) { archive.saveQueue(ids, pick, adding, removing) }
                } catch (error: CancellationException) {
                    throw error
                } catch (_: Exception) {
                    queueNeedsReload = true
                    message = Message.PlaylistNotSaved
                }
            }
            if (queueNeedsReload && revision == orderRevision) {
                try {
                    val stored = withContext(io) { archive.restoreCollections().second }
                    val storedPick = withContext(io) { archive.nextPick() }
                    if (revision != orderRevision) return@launch
                    playlist = stored
                    playlistIDs = stored.mapTo(HashSet()) { it.id }
                    nextPick = storedPick
                    queueNeedsReload = false
                } catch (error: CancellationException) {
                    throw error
                } catch (_: Exception) {
                    message = Message.PlaylistNotReloaded
                }
            }
            if (revision == orderRevision) orderWrite = null
        }
        orderWrite = task
        return task
    }

    /** Wacht tot de playlist bewaard is (flushQueueWrites op iOS; voor de tests). */
    internal suspend fun flushQueueWrites() {
        orderWrite?.join()
    }

    /**
     * Na slepen in Edit (sinds iOS 3704d72): de nieuwe volgorde staat meteen in beeld en wordt daarna bewaard.
     * Sinds iOS b29ff40: stond er een "Play next", dan wordt dat de aflevering die nu direct na [current]
     * (wat er uit de playlist speelt) staat, of de eerste.
     */
    fun reorderPlaylist(ordered: List<Episode>, current: String? = null) {
        if (ordered == playlist) return
        val index = current?.let { id -> ordered.indexOfFirst { it.id == id }.takeIf { it >= 0 } }
        val next = ordered.drop(index?.plus(1) ?: 0).firstOrNull()
        val pick = if (nextPick != null && next != null) EpisodeArchive.NextPick(next.id, null) else null
        applyQueue(ordered, pick)
    }

    /**
     * "Play next" (prioritize op iOS, sinds b29ff40): zet de aflevering direct na [current] (wat er uit de
     * playlist speelt), of vooraan, en onthoudt waar hij stond. Stond hij nog niet in de playlist, dan komt
     * hij erin; na "Cancel play next" gaat hij dan achteraan. Een eerdere "Play next" gaat terug naar zijn plek.
     */
    suspend fun prioritize(chosen: Episode, current: String?) {
        if (!collectionsReady || nextPick?.id == chosen.id) return
        val order = normalQueue().toMutableList()
        val original = order.indexOfFirst { it.id == chosen.id }.takeIf { it >= 0 }
        if (original != null) order.removeAt(original)
        val index = current?.let { id -> order.indexOfFirst { it.id == id }.takeIf { it >= 0 } }
        order.add(index?.plus(1) ?: 0, chosen)
        val adding = if (chosen.id in playlistIDs) null else chosen
        applyQueue(order, EpisodeArchive.NextPick(chosen.id, original ?: (order.size - 1)), adding = adding).join()
    }

    /** De playlist met de "Play next" terug op zijn eerdere plek (normalQueue op iOS). */
    private fun normalQueue(): List<Episode> {
        val order = playlist.toMutableList()
        val pick = nextPick
        val original = pick?.originalIndex
        if (pick != null && original != null) {
            val index = order.indexOfFirst { it.id == pick.id }
            if (index >= 0) {
                val item = order.removeAt(index)
                order.add(original.coerceIn(0, order.size), item)
            }
        }
        return order
    }

    /**
     * Haalt de "Play next" weg (clearPick op iOS). Met [restoreOrder] ("Cancel play next") gaat de aflevering terug
     * naar zijn eerdere plek; zonder (hij gaat nu spelen) blijft hij staan.
     */
    fun clearPick(restoreOrder: Boolean) {
        if (nextPick == null) return
        applyQueue(if (restoreOrder) normalQueue() else playlist, null)
    }

    /** De knop + / ✓ / –: zet de aflevering achteraan in de playlist, of haalt hem eruit. Pas als de playlist gelezen is. */
    suspend fun togglePlaylist(episode: Episode) {
        if (!collectionsReady) return
        if (episode.id in playlistIDs) removeFromPlaylist(episode)
        else addToPlaylist(episode)
    }

    /** Zet de aflevering achteraan in de playlist, als hij er nog niet in staat (addToPlaylist op iOS, sinds 66903e2). */
    suspend fun addToPlaylist(episode: Episode) {
        if (!collectionsReady || episode.id in playlistIDs) return
        applyQueue(playlist + episode, nextPick, adding = episode).join()
    }

    /** Vegen in de playlist: "Remove from playlist" (sinds iOS 3704d72). */
    fun startRemoveFromPlaylist(episode: Episode): Job = scope.launch { removeFromPlaylist(episode) }

    /**
     * Haalt een aflevering uit de playlist (sinds iOS b29ff40 ook na afloop). Was het de "Play next", dan vervalt
     * die; stond hij vóór de eerdere plek van de "Play next", dan schuift die plek één op.
     */
    suspend fun removeFromPlaylist(episode: Episode) {
        val index = playlist.indexOfFirst { it.id == episode.id }
        if (index < 0) return
        willRemovePlaylistItem?.invoke(episode.id, playlist.getOrNull(index + 1)?.id)
        val order = playlist.toMutableList().apply { removeAt(index) }
        var pick = if (nextPick?.id == episode.id) null else nextPick
        val kept = pick
        val original = kept?.originalIndex
        if (kept != null && original != null) {
            val removed = normalQueue().indexOfFirst { it.id == episode.id }
            if (removed in 0 until original) pick = EpisodeArchive.NextPick(kept.id, original - 1)
        }
        applyQueue(order, pick, removing = episode.id).join()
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
