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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.yield
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID
import kotlin.math.ceil

// Tegenhanger van Playback.swift: wat er speelt, en de keuzes daaromheen.
// De speler zelf (Media3) zit achter AudioPlayer, zodat deze keuzes zonder telefoon te testen zijn.
// Een gedownloade aflevering speelt van het toestel, de rest wordt gestreamd.

/** Wat Playback van de speler nodig heeft. Op de telefoon Media3 (PlaybackService.kt), in de tests een nepspeler. */
interface AudioPlayer {
    /** Er is een aflevering geladen (AVPlayer.currentItem op iOS). */
    val loaded: Boolean

    /** Speelt er nu echt geluid. */
    val playing: Boolean

    /** De positie in milliseconden; alleen zinvol als er iets geladen is. */
    val position: Long

    /** De lengte van de geladen aflevering in milliseconden, of null als die (nog) niet bekend is. */
    val duration: Long?

    var listener: Listener?

    /**
     * Laadt de aflevering en zet hem op de gegeven plek, zonder te spelen. [uri] is de audiolink, of
     * bij een download het bestand op het toestel (file:…).
     */
    fun load(episode: Episode, uri: String, startMs: Long)
    fun play()
    fun pause()
    fun seekTo(ms: Long)
    fun unload()

    /** Playback.advancing is veranderd: de melding moet opnieuw kijken of hij moet blijven staan. */
    fun advancingChanged() {}

    /**
     * Meldt onCheckpoint zodra het afspelen deze positie passeert, of niets bij null. Kost niets
     * zolang het niet zover is, zoals addBoundaryTimeObserver op iOS. Een nieuwe aanroep vervangt de vorige.
     */
    fun checkpointAt(ms: Long?) {}

    /** Wat de speler zelf meldt. */
    interface Listener {
        /** Er klinkt geluid (timeControlStatus == .playing). */
        fun onPlaying()

        /** De aflevering is afgelopen (didPlayToEndTime). */
        fun onEnded()

        /** Afspelen lukt niet (status .failed of failedToPlayToEndTime). */
        fun onFailed()

        /**
         * Na het begin van het afspelen komt de audio niet op tijd binnen (playbackStalledNotification op iOS):
         * de speler wacht op de verbinding.
         */
        fun onStalled() {}

        /** Het systeem pauzeerde: koptelefoon eruit, of een andere app nam het geluid over. */
        fun onSystemPause()

        /** Een telefoontje of kort ander geluid onderbreekt; de speler gaat daarna zelf verder. */
        fun onInterrupted()

        /** De lengte van de aflevering is bekend geworden of veranderd. */
        fun onDurationChanged() {}

        /** Het afspelen passeerde de positie van checkpointAt. */
        fun onCheckpoint() {}
    }
}

/**
 * Een tijdmeting van "afspelen" tot "er klinkt geluid", voor de meetprogramma's van ontwikkelaars
 * (OSSignposter op iOS). Kost niets als er niet gemeten wordt; gaat nergens heen.
 */
interface StartupTrace {
    /**
     * Begint een meting. [media] is "download" of "stream" (het veld Source op iOS, sinds 50d7d2f).
     * Metingen mogen elkaar overlappen: een tik op een regel begint er al een terwijl de vorige nog loopt.
     */
    fun begin(media: String): Interval

    fun interface Interval {
        /** Sluit de meting af met zijn uitkomst: playing, cancelled, failed, Already active of Unused selection. */
        fun end(outcome: String)
    }
}

/** De slaaptimer (Playback.SleepTimer op iOS): stoppen op een tijdstip, of aan het eind van de aflevering. */
sealed interface SleepTimer {
    /** Pauzeert op dit moment (milliseconden sinds 1970). */
    data class Deadline(val at: Long) : SleepTimer

    /** Pauzeert aan het eind van deze aflevering, zonder door te gaan in de playlist. */
    data object EpisodeEnd : SleepTimer
}

/** De aflevering na [current] in [episodes], of null als hij de laatste is of er niet in staat (Playback.successor op iOS). */
fun successor(current: Episode, episodes: List<Episode>): Episode? {
    val index = episodes.indexOfFirst { it.id == current.id }
    return if (index >= 0) episodes.getOrNull(index + 1) else null
}

/**
 * De lijst waaruit je een aflevering koos (Playback.Source op iOS, sinds 50d7d2f). Na afloop komt de
 * volgende uit dezelfde lijst, ook na een herstart van de app: de lijst wordt met de aflevering bewaard.
 */
sealed interface PlaybackSource {
    /** Recent Episodes: de volgende uit het archief. */
    data object Recent : PlaybackSource

    data object Playlist : PlaybackSource

    /** Alle downloads, onder Episodes. */
    data object Downloads : PlaybackSource

    /** Een gevolgde podcast: de volgende (oudere) aflevering van die feed uit het archief. */
    data class Feed(val url: String) : PlaybackSource

    /** Een podcastpagina met alleen de downloads ("Downloaded (n)"). */
    data class DownloadedShow(val feed: String?, val name: String) : PlaybackSource

    /** Een podcast die je niet volgt: de getoonde afleveringen, bewaard in een eigen bestand. */
    data class Preview(val token: String) : PlaybackSource

    fun toJson(): JSONObject = when (this) {
        Recent -> JSONObject().put("kind", "recent")
        Playlist -> JSONObject().put("kind", "playlist")
        Downloads -> JSONObject().put("kind", "downloads")
        is Feed -> JSONObject().put("kind", "feed").put("url", url)
        is DownloadedShow -> JSONObject().put("kind", "downloadedShow").put("feed", feed ?: JSONObject.NULL).put("name", name)
        is Preview -> JSONObject().put("kind", "preview").put("token", token)
    }

    companion object {
        fun fromJson(json: JSONObject): PlaybackSource = when (val kind = json.getString("kind")) {
            "recent" -> Recent
            "playlist" -> Playlist
            "downloads" -> Downloads
            "feed" -> Feed(json.getString("url"))
            "downloadedShow" -> DownloadedShow(if (json.isNull("feed")) null else json.getString("feed"), json.getString("name"))
            "preview" -> Preview(json.getString("token"))
            else -> throw IllegalArgumentException("unknown source $kind")
        }
    }
}

/** Waar de laatst gekozen aflevering bewaard wordt (UserDefaults op iOS). */
interface PlaybackSettings {
    /** Alleen de aflevering, zoals vóór iOS build 17 (UserDefaults "episode"). */
    var episode: String?

    /** De aflevering met de lijst waaruit hij kwam (UserDefaults "playbackSession", sinds iOS 50d7d2f). */
    var session: String?
}

class Playback(
    private val archive: EpisodeArchive,
    private val player: AudioPlayer,
    private val settings: PlaybackSettings,
    private val scope: CoroutineScope,
    private val io: CoroutineDispatcher = Dispatchers.IO,
    private val startingDelayMs: Long = 500,
    private val trace: StartupTrace? = null,
    private val clock: () -> Long = System::currentTimeMillis,
    private val downloads: Downloads? = null,
    /** De map voor de lijsten van niet-gevolgde podcasts ("show-queue-…", Application Support op iOS). */
    private val queues: File? = null,
    /** Zo lang mag een stream na het begin haperen voordat Retry verschijnt (8 seconden op iOS). */
    private val stallTimeoutMs: Long = 8_000,
    /**
     * Zo lang mag het starten duren voordat Retry verschijnt (sinds iOS f81db92: 500 ms tot "starten" en dan
     * nog 14,5 seconden, samen 15). In de tests korter, net als [startingDelayMs].
     */
    private val startTimeoutMs: Long = startingDelayMs * 30,
) : AudioPlayer.Listener {

    var sleepTimer by mutableStateOf<SleepTimer?>(null)
        private set
    private var sleepJob: Job? = null

    /** Pauzeert over zoveel minuten. */
    fun setSleepTimer(minutes: Int) = setSleepTimerMs(minutes * 60_000L)

    internal fun setSleepTimerMs(ms: Long) {
        cancelSleepTimer()
        val at = clock() + ms
        sleepTimer = SleepTimer.Deadline(at)
        sleepJob = scope.launch {
            // Op de klok kijken in plaats van één keer wachten: sliep de telefoon, dan telt die tijd mee.
            while (true) {
                val left = at - clock()
                if (left <= 0) break
                delay(left)
            }
            sleepJob = null
            sleepTimer = null
            pause()
        }
    }

    fun stopAtEpisodeEnd() {
        cancelSleepTimer()
        sleepTimer = SleepTimer.EpisodeEnd
    }

    fun cancelSleepTimer() {
        sleepJob?.cancel()
        sleepJob = null
        sleepTimer = null
    }

    var episode by mutableStateOf<Episode?>(null)
        private set
    var active by mutableStateOf(false)
        private set
    var showsStarting by mutableStateOf(false)
        private set

    /** Afspelen is mislukt: de status zegt "Couldn’t play episode" en de minispeler toont Retry. */
    var playbackFailed by mutableStateOf(false)
        private set
    /** De lopende tijdmeting (startInterval op iOS). */
    private var startInterval: StartupTrace.Interval? = null

    /** Een meting die bij een tik op een regel begon en nog niet aan het starten is gegeven (sinds iOS babe014). */
    private var rowTapInterval: StartupTrace.Interval? = null
    var message by mutableStateOf<Message?>(null)

    /** Hele minuten die nog over zijn ("N min remaining"), of null als de lengte niet bekend is. */
    var remainingMinutes by mutableStateOf<Int?>(null)
        private set

    /** De lengte van de aflevering in milliseconden, voor de schuifbalk. */
    var durationMs by mutableStateOf<Long?>(null)
        private set

    /** Hoe ver je bent, in hele seconden (als milliseconden), voor de schuifbalk. */
    var elapsedMs by mutableLongStateOf(0L)
        private set

    /** Schuiven kan zodra de aflevering geladen is, op zijn plek staat (sinds iOS f81db92) en zijn lengte bekend is. */
    val canScrub: Boolean get() = player.loaded && positioned && durationMs != null

    /** Gaat omhoog als er iets in de luistergeschiedenis verandert, zodat de lijsten opnieuw laden. */
    var historyVersion by mutableIntStateOf(0)
        private set

    /** Telt elke bewaarde keer afspelen, zodat "Recently played" opnieuw leest (recentPlaysVersion op iOS, sinds 66903e2). */
    var recentPlaysVersion by mutableIntStateOf(0)
        private set

    private var startup: Job? = null
    private var lastMarked: String? = null
    private var history: Job? = null
    private var offsetReady = false
    private var savedOffset = 0L
    private var selection = 0
    private var offset = 0L

    /**
     * De geladen speler staat op de goede plek en mag spelen (restored op iOS). Sinds iOS f81db92 begint het laden
     * al terwijl de bewaarde plek nog gelezen wordt; pas daarna gaat hij naar die plek en speelt hij.
     */
    private var positioned by mutableStateOf(false)

    /** Een plek die gekozen werd voordat de speler op zijn plek stond (requestedPosition op iOS, sinds f81db92). */
    private var requestedPosition: Long? = null

    /** De app is in beeld (scenePhase .active op iOS): alleen dan loopt de schuifbalk mee. */
    private var visible = false
    private var ticker: Job? = null

    /**
     * De lijst waaruit je koos (source op iOS, sinds 50d7d2f; daarvoor nextEpisode, sinds b6ced42):
     * na afloop gaat het afspelen in die lijst door. Zonder lijst stopt het na deze aflevering.
     */
    var source by mutableStateOf<PlaybackSource?>(null)
        private set
    private var library: Library? = null

    /**
     * Ging wat er uit de playlist speelt (of de aflevering die daarna kwam) eruit, dan de aflevering die erna
     * kwam (nextAfterRemoval op iOS, sinds b29ff40): die is dan de volgende.
     */
    private var nextAfterRemoval: String? = null

    /** De afleveringen van een niet-gevolgde podcast, als je daaruit koos. */
    private var preview: List<Episode> = emptyList()

    /** Het bewaren van de keuze en de lijsten, één voor één (sessionStore op iOS, sinds babe014). */
    private var sessionWrites: Job? = null
    private var stallJob: Job? = null
    private var advanceJob: Job? = null

    /**
     * Nieuw ten opzichte van iOS: true van het einde van een aflevering tot de volgende klinkt.
     * Zolang blijft de melding staan, zodat Android de app op de achtergrond laat doorspelen
     * (PLAN.md, hoofdstuk 3). Pauze, een fout, het einde van de lijst of een andere keuze zet hem weer uit.
     * Sinds babe014 houdt iOS op dezelfde momenten de audiosessie vast (stopPlayback(keepSession:));
     * die stap heeft Android niet nodig, want Media3 vraagt de audiofocus zelf, meteen bij afspelen.
     */
    var advancing = false
        private set(value) {
            if (field == value) return
            field = value
            player.advancingChanged()
        }

    /**
     * Er speelt een aflevering die na afloop door kan gaan in zijn lijst. Of er echt een volgende is,
     * blijkt pas aan het eind; is er geen, dan laat [advancing] de melding meteen weer los.
     */
    val continuesAfterEnd: Boolean get() = active && sleepTimer != SleepTimer.EpisodeEnd && source != null

    /**
     * Bekende plekken per aflevering in milliseconden, voor "Resume · N min in" in de lijsten (resumePositions op
     * iOS, sinds b29ff40). Hooguit 512; de oudste valt eraf, behalve wat er nu speelt. 0 betekent: bekeken, geen plek.
     */
    var resumePositions by mutableStateOf<Map<String, Long>>(emptyMap())
        private set
    private val positionOrder = ArrayDeque<String>()

    private fun cachePosition(ms: Long, id: String) {
        if (id !in resumePositions) {
            var dropped: String? = null
            if (positionOrder.size >= 512) {
                if (positionOrder.first() == episode?.id) positionOrder.addLast(positionOrder.removeFirst())
                dropped = positionOrder.removeFirst()
            }
            positionOrder.addLast(id)
            resumePositions = (if (dropped != null) resumePositions - dropped else resumePositions) + (id to ms)
        } else if (resumePositions[id] != ms) {
            resumePositions = resumePositions + (id to ms)
        }
    }

    private val pendingPositions = LinkedHashSet<String>()
    private var positionRead: Job? = null

    init {
        episode = settings.episode?.let {
            try {
                Episode.fromJson(it)
            } catch (_: Exception) {
                null
            }
        }
        // Sinds iOS 50d7d2f: de aflevering met de lijst waaruit hij kwam.
        settings.session?.let { text ->
            try {
                val json = JSONObject(text)
                val restored = Episode.fromJson(json.getJSONObject("episode").toString())
                val from = PlaybackSource.fromJson(json.getJSONObject("source"))
                episode = restored
                source = from
            } catch (_: Exception) {
            }
        }
        player.listener = this
        restoreOffset()
    }

    /** De bibliotheek, voor de playlist en de downloads als lijst om in door te gaan (attach op iOS). */
    fun attach(library: Library) {
        this.library = library
        library.willRemovePlaylistItem = { removed, next ->
            if (source == PlaybackSource.Playlist && (episode?.id == removed || nextAfterRemoval == removed)) nextAfterRemoval = next
        }
    }

    /**
     * Een regel komt in beeld (requestPosition op iOS): zijn bewaarde plek wordt opgezocht, samen met die van
     * andere regels die tegelijk verschijnen, hooguit 100 per keer.
     */
    fun requestPosition(id: String) {
        if (id in resumePositions) return
        pendingPositions.add(id)
        if (positionRead != null) return
        positionRead = scope.launch {
            try {
                yield()
                while (pendingPositions.isNotEmpty()) {
                    val ids = pendingPositions.take(100)
                    pendingPositions.removeAll(ids.toSet())
                    val positions = try {
                        withContext(io) { archive.resumePositions(ids) }
                    } catch (error: CancellationException) {
                        throw error
                    } catch (_: Exception) {
                        continue
                    }
                    for (item in ids) {
                        if (item !in resumePositions) cachePosition(((positions[item] ?: 0.0) * 1000).toLong(), item)
                    }
                }
            } finally {
                positionRead = null
            }
        }
    }

    /** Wacht tot de opgevraagde plekken gelezen zijn (voor de tests). */
    internal suspend fun awaitPositions() {
        positionRead?.join()
    }

    /** Het afspelen van een download mislukte (localFileFailed op iOS, sinds b29ff40): Retry biedt dan twee keuzes. */
    var localFileFailed by mutableStateOf(false)
        private set

    /** Deze aflevering streamen, ook al staat de download op het toestel ("Stream episode"). */
    private var streamInstead = false

    /** Het geladen bestand stond op het toestel (een download). */
    private var loadedFromFile = false

    /** Retry na een download die niet speelt: "Stream episode" speelt de aflevering van internet. */
    fun streamEpisode() {
        streamInstead = true
        play()
    }

    /** Retry na een download die niet speelt: "Download again". Loopt door als het afspeelblad dichtgaat. */
    fun startDownloadAgain(): Job = scope.launch { downloadAgain() }

    /**
     * Haalt de download opnieuw op en vervangt het bestand (downloadAgain op iOS). Lukt dat, en is er intussen
     * niets anders gekozen of gestart, dan speelt hij meteen.
     */
    suspend fun downloadAgain() {
        val episode = episode ?: return
        val library = library ?: return
        val current = selection
        if (library.download(episode, replacing = true) && selection == current && localFileFailed && !active) {
            streamInstead = false
            play()
        }
    }

    /** De aflevering die met "Play next" als volgende staat (queuedNextID op iOS). */
    val queuedNextID: String? get() = library?.nextPick?.id

    /** Wat er uit de playlist speelt; "Play next" komt daarna (playlistAnchor op iOS). */
    val playlistAnchor: String? get() = if (source == PlaybackSource.Playlist) episode?.id else null

    /** "Play next" bij een aflevering (sinds iOS b29ff40). Niet bij wat er nu speelt. */
    suspend fun playNext(chosen: Episode) {
        if (chosen.id == episode?.id) return
        library?.prioritize(chosen, playlistAnchor)
    }

    /** "Play next" vanuit een lijst; het bewaren loopt door als de regel verdwijnt. */
    fun startPlayNext(chosen: Episode): Job = scope.launch { playNext(chosen) }

    private val queuedNext: Episode?
        get() {
            val id = queuedNextID ?: return null
            return library?.playlist?.firstOrNull { it.id == id }
        }

    /**
     * Wat er na deze aflevering speelt, voor "Up next" in het afspeelblad (upcomingEpisode op iOS): de "Play next",
     * anders de volgende uit de lijst waaruit je koos. Lukt het opzoeken niet, dan null.
     */
    suspend fun upcomingEpisode(): Episode? {
        queuedNext?.let { return it }
        val episode = episode ?: return null
        val source = source ?: return null
        return try {
            nextAfter(episode, source)
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            null
        }
    }

    /** Kiest [next] uit [from]; na afloop volgt de volgende uit die lijst. Zonder lijst stopt het daar. */
    fun select(next: Episode, from: PlaybackSource? = null) = choose(next, from, beginStartup(next))

    /**
     * Kiezen op de pagina van een podcast die je niet volgt (selectPreview op iOS): de getoonde
     * afleveringen worden in een eigen bestand bewaard, zodat het ook na een herstart doorgaat.
     * Sinds iOS babe014 gebeurt dat pas na het starten, buiten de hoofdthread.
     */
    fun selectPreview(next: Episode, episodes: List<Episode>) {
        val interval = beginStartup(next)
        // Sinds iOS f81db92: dezelfde lijst van dezelfde podcast houdt zijn bestand, en dat wordt niet opnieuw geschreven.
        val current = source
        val token = if (current is PlaybackSource.Preview && preview == episodes) {
            current.token
        } else {
            preview = episodes
            UUID.randomUUID().toString()
        }
        choose(next, PlaybackSource.Preview(token), interval, snapshot = episodes)
    }

    /**
     * Een tik op een aflevering in een lijst (handleRowTap op iOS, sinds babe014): de tijdmeting begint
     * al hier, vóór het klaarzetten en bewaren van de lijst. Kiest [select] niets, dan vervalt de meting.
     */
    fun handleRowTap(episode: Episode, select: (Episode) -> Unit) {
        rowTapInterval = beginStartup(episode)
        select(episode)
        rowTapInterval?.let { unused ->
            rowTapInterval = null
            unused.end("Unused selection")
        }
    }

    /** Neemt de meting van de tik over, of begint een nieuwe (beginStartup op iOS). */
    private fun beginStartup(episode: Episode): StartupTrace.Interval? {
        rowTapInterval?.let { interval ->
            rowTapInterval = null
            return interval
        }
        val trace = trace ?: return null
        // Sinds iOS babe014: volgens de bibliotheek, zonder op het toestel te kijken of het bestand er staat.
        val media = if (library?.savedIDs?.contains(episode.id) == true) "download" else "stream"
        return trace.begin(media)
    }

    private fun queueFile(token: String): File? = queues?.let { File(it, "show-queue-$token") }

    /**
     * Bewaart de keuze met zijn lijst, na het starten en één voor één in de volgorde van de keuzes
     * (sinds iOS babe014). Bij een niet-gevolgde podcast eerst de getoonde afleveringen, en pas als die
     * er staan de keuze zelf. Het bestand van een vorige niet-gevolgde podcast gaat pas weg als de nieuwe
     * keuze bewaard is. Lukt het niet, dan blijft de vorige keuze staan en volgt een melding, maar
     * alleen als je intussen niets anders koos.
     */
    private fun storeSession(next: Episode, from: PlaybackSource?, snapshot: List<Episode>?) {
        val previous = sessionWrites
        sessionWrites = scope.launch {
            previous?.join()
            try {
                val old = settings.session?.let { stored ->
                    try {
                        PlaybackSource.fromJson(JSONObject(stored).getJSONObject("source"))
                    } catch (_: Exception) {
                        null
                    }
                }
                val file = (from as? PlaybackSource.Preview)?.let { queueFile(it.token) }
                // Sinds iOS f81db92 alleen als de lijst nog niet bewaard is: dezelfde lijst blijft staan.
                if (snapshot != null && file != null && old != from) {
                    val text = JSONArray().apply { snapshot.forEach { put(JSONObject(it.toJson())) } }.toString()
                    withContext(io) {
                        // Eerst naar een tijdelijk bestand, zodat er nooit een halve lijst staat (.atomic op iOS).
                        val temporary = File(file.path + ".tmp")
                        temporary.writeText(text)
                        if (!temporary.renameTo(file)) {
                            temporary.delete()
                            throw IllegalStateException("couldn't store the show queue")
                        }
                    }
                }
                if (from != null) {
                    // Zoals iOS: de aflevering met zijn lijst samen bewaren, en de losse aflevering weg.
                    settings.session = JSONObject()
                        .put("episode", JSONObject(next.toJson()))
                        .put("source", from.toJson())
                        .toString()
                    settings.episode = null
                } else {
                    settings.session = null
                    settings.episode = next.toJson()
                }
                if (old is PlaybackSource.Preview && old != from) {
                    queueFile(old.token)?.let { withContext(io) { it.delete() } }
                }
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                if (source == from && episode?.id == next.id) message = Message.QueueNotSaved
            }
        }
    }

    /** Wacht tot de keuze en de lijsten bewaard zijn (voor de tests). */
    internal suspend fun awaitQueue() {
        sessionWrites?.join()
    }

    /**
     * De volgende in de playlist (playlistSuccessor op iOS, sinds b29ff40). Ging [current] er intussen uit, dan
     * de aflevering die erna kwam.
     */
    private fun playlistSuccessor(current: Episode): Episode? {
        val library = library ?: return null
        if (current.id in library.playlistIDs) return successor(current, library.playlist)
        return library.playlist.firstOrNull { it.id == nextAfterRemoval }
    }

    /** De aflevering na [current] in de lijst [from] (successor(after:from:) op iOS). */
    private suspend fun nextAfter(current: Episode, from: PlaybackSource): Episode? {
        val library = library ?: return null
        return when (from) {
            PlaybackSource.Playlist -> playlistSuccessor(current)
            PlaybackSource.Downloads -> successor(current, library.saved)
            is PlaybackSource.DownloadedShow -> successor(current, library.downloads(from.feed, from.name, listOf(current)))
            PlaybackSource.Recent -> withContext(io) { archive.recent(now = clock(), limit = 1, after = current).firstOrNull() }
            is PlaybackSource.Feed -> withContext(io) { archive.episodes(from.url, after = current, limit = 1).firstOrNull() }
            is PlaybackSource.Preview -> {
                if (preview.isEmpty()) {
                    val file = queueFile(from.token) ?: return null
                    sessionWrites?.join()
                    val loaded = withContext(io) {
                        val array = JSONArray(file.readText())
                        (0 until array.length()).map { Episode.fromJson(array.getJSONObject(it).toString()) }
                    }
                    // Sinds iOS babe014: koos je intussen uit een andere lijst, dan geldt deze niet meer.
                    if (source != from) return null
                    preview = loaded
                }
                successor(current, preview)
            }
        }
    }

    /**
     * Sinds iOS babe014 begint het afspelen eerst; het bewaren van de keuze en de lijst volgt daarna,
     * buiten de hoofdthread ([storeSession]).
     */
    private fun choose(
        next: Episode,
        from: PlaybackSource?,
        interval: StartupTrace.Interval?,
        snapshot: List<Episode>? = null,
        handover: Boolean = false,
    ) {
        // De "Play next" gaat nu spelen: hij blijft op zijn plek in de playlist (sinds iOS b29ff40).
        if (queuedNextID == next.id) library?.clearPick(restoreOrder = false)
        val changed = from != source || next.id != episode?.id
        if (changed) nextAfterRemoval = null
        source = from
        if (from !is PlaybackSource.Preview) preview = emptyList()
        advancing = handover
        if (next.id != episode?.id) {
            streamInstead = false
            localFileFailed = false
            if (sleepTimer == SleepTimer.EpisodeEnd) cancelSleepTimer()
            halt()
            unload()
            episode = next
            restoreOffset()
        }
        start(interval)
        if (changed) storeSession(next, from, snapshot)
    }

    override fun onPlaying() {
        val episode = episode ?: return
        stopStallWatch()
        endStartupTrace("playing")
        advancing = false
        finishStartup()
        markListened(episode)
    }

    override fun onEnded() {
        val current = episode
        // De volgende in de playlist, voordat de afgelopen aflevering eruit gaat (sinds iOS b29ff40).
        val playlistNext = if (current != null && source == PlaybackSource.Playlist) playlistSuccessor(current) else null
        // Een afgelopen aflevering verdwijnt uit Recent Episodes (sinds iOS 21645f8).
        current?.let(::removeFromRecent)
        val stopHere = sleepTimer == SleepTimer.EpisodeEnd
        val from = if (stopHere) null else source
        advancing = from != null && current != null
        halt()
        // De volgende keer vooraan (sinds iOS f81db92 zonder eerst nog naar het begin te springen).
        offset = 0
        storeOffset()
        unload()
        // Sinds iOS b29ff40 gaat een afgelopen aflevering ook uit de playlist, uit welke lijst je hem ook koos, en sinds
        // iOS 4a16bcc gaat ook zijn download weg (finishListening). De volgende is hierboven al bepaald, of wordt
        // hieronder meteen bepaald, voordat de download uit de lijst gaat.
        val library = library
        if (current != null && library != null) {
            scope.launch(start = CoroutineStart.UNDISPATCHED) { library.finishListening(current) }
        }
        if (stopHere) cancelSleepTimer()
        if (from == null || current == null) return
        // De volgende opzoeken kan even duren (in het archief); pauze of afspelen breekt het af, zoals op iOS.
        // Meteen beginnen: staat de volgende al in een lijst in het geheugen, dan start hij zonder omweg.
        advanceJob = scope.launch(start = CoroutineStart.UNDISPATCHED) {
            // Eerst de "Play next", uit welke lijst je ook koos; daarna gaat het verder in de playlist (sinds iOS b29ff40).
            queuedNext?.let { queued ->
                advanceJob = null
                choose(queued, PlaybackSource.Playlist, beginStartup(queued), handover = true)
                return@launch
            }
            val next = try {
                if (from == PlaybackSource.Playlist) playlistNext else nextAfter(current, from)
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                advanceJob = null
                advancing = false
                message = Message.NextEpisodeFailed
                return@launch
            }
            advanceJob = null
            if (next == null || next.id == current.id) {
                advancing = false
                return@launch
            }
            choose(next, from, beginStartup(next), handover = true)
        }
    }

    override fun onFailed() = fail()

    /**
     * Een stream hapert na het begin (sinds iOS 50d7d2f): komt er binnen 8 seconden geen geluid,
     * dan geeft het afspelen het op en verschijnt Retry. Geluid, pauze of een andere keuze stopt het wachten.
     */
    override fun onStalled() {
        if (!active || stallJob != null) return
        stallJob = scope.launch {
            delay(stallTimeoutMs)
            stallJob = null
            if (active && player.loaded && !player.playing) fail()
        }
    }

    private fun stopStallWatch() {
        stallJob?.cancel()
        stallJob = null
    }

    override fun onSystemPause() {
        if (active) pause()
    }

    override fun onInterrupted() = save()

    override fun onDurationChanged() = updateRemaining()

    override fun onCheckpoint() {
        if (!active || !player.loaded || visible) return
        save()
        configureTimeObserver()
    }

    /**
     * Afleveringen die uit Recent Episodes gehaald worden en nog niet bewaard zijn (pendingDismissals op iOS,
     * sinds a2cdfa2). Zolang er een is, telt een nieuw geladen lijst niet: hij zou de aflevering terugzetten.
     */
    var pendingDismissals: Set<String> = emptySet()
        private set

    /**
     * Haalt een aflevering uit Recent Episodes (removeFromRecent op iOS). Sinds iOS a2cdfa2 laadt de lijst
     * pas opnieuw als alle weggeveegde afleveringen bewaard zijn, en dan één keer. Lukt bewaren niet, dan
     * komt de aflevering bij dat laden terug, met een melding. Twee keer dezelfde tegelijk telt één keer.
     */
    fun removeFromRecent(episode: Episode) {
        if (episode.id in pendingDismissals) return
        pendingDismissals = pendingDismissals + episode.id
        enqueueHistory {
            try {
                withContext(io) { archive.hideFromRecent(episode.url) }
            } finally {
                pendingDismissals = pendingDismissals - episode.id
                if (pendingDismissals.isEmpty()) historyVersion += 1
            }
        }
    }

    private fun markListened(episode: Episode) {
        if (lastMarked == episode.id) return
        lastMarked = episode.id
        enqueueHistory {
            try {
                if (withContext(io) { archive.markHeard(episode) }) historyVersion += 1
                recentPlaysVersion += 1
            } catch (error: Exception) {
                if (lastMarked == episode.id) lastMarked = null
                throw error
            }
        }
    }

    /** Voert opslagwerk één voor één uit, in de volgorde van aanvragen. */
    private fun enqueueHistory(work: suspend () -> Unit) {
        val previous = history
        history = scope.launch {
            previous?.join()
            try {
                work()
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                message = Message.HistoryNotSaved
            }
        }
    }

    /** Wacht tot het opslagwerk klaar is (voor de tests). */
    internal suspend fun awaitHistory() {
        history?.join()
    }

    /** Voor de tests: wacht tot de volgende aflevering is opgezocht. */
    internal suspend fun awaitAdvance() {
        advanceJob?.join()
    }

    private fun restoreOffset() {
        selection += 1
        val current = selection
        offsetReady = false
        offset = 0
        val episode = episode ?: return
        // Sinds iOS b29ff40: een bekende plek (uit de lijsten of van eerder) hoeft niet opnieuw gelezen te worden.
        resumePositions[episode.id]?.let { cached ->
            offset = cached
            savedOffset = cached
            offsetReady = true
            return
        }
        enqueueHistory {
            if (selection != current) return@enqueueHistory
            var position = 0L
            try {
                position = (withContext(io) { archive.position(episode.url) } * 1000).toLong()
                if (selection == current) cachePosition(position, episode.id)
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                message = Message.PositionNotRestored
            }
            if (selection != current) return@enqueueHistory
            offset = position
            savedOffset = position
            offsetReady = true
            if (active) startPlayer(episode)
        }
    }

    private fun unload() {
        positioned = false
        requestedPosition = null
        loadedFromFile = false
        player.checkpointAt(null)
        remainingMinutes = null
        durationMs = null
        player.unload()
    }

    fun toggle() = if (active) pause() else play()

    fun play() {
        val episode = episode ?: return
        if (active) return
        start(beginStartup(episode))
    }

    /** Begint het afspelen, met de tijdmeting die bij de tik of de keuze begon (start op iOS, sinds babe014). */
    private fun start(interval: StartupTrace.Interval?) {
        stopAdvancing()
        val episode = episode
        if (episode == null || active) {
            interval?.end("Already active")
            return
        }
        // Liep de slaaptimer af terwijl de telefoon sliep, dan is hij al voorbij (zoals op iOS).
        (sleepTimer as? SleepTimer.Deadline)?.let { if (clock() >= it.at) cancelSleepTimer() }
        playbackFailed = false
        localFileFailed = false
        startInterval = interval
        active = true
        configureTimeObserver()
        startup = scope.launch {
            delay(startingDelayMs)
            if (active && !player.playing) showsStarting = true
            // Sinds iOS f81db92: komt er ook daarna geen geluid, dan geeft het starten het op, met Retry.
            delay(maxOf(0, startTimeoutMs - startingDelayMs))
            if (active && !player.playing) fail()
        }
        message = null
        startPlayer(episode)
    }

    private fun startPlayer(episode: Episode) {
        if (!player.loaded) {
            // Zoals iOS: staat de download er, dan van het toestel, anders streamen. Sinds iOS f81db92 begint het
            // laden meteen, ook als de bewaarde plek nog gelezen wordt. Tijdens het voorbereiden laadt Media3
            // alleen het begin van het bestand (PausedLoadControl laadt pas bij met afspelen aan), dus er gaat
            // niets voor niets over het netwerk.
            // Na "Stream episode" niet van het toestel (sinds iOS b29ff40).
            val local = downloads?.location(episode.url)?.takeIf { !streamInstead && it.exists() }
            loadedFromFile = local != null
            player.load(episode, local?.toURI()?.toString() ?: episode.url, requestedPosition ?: if (offsetReady) offset else 0)
            updateRemaining()
        }
        if (!positioned) {
            if (!offsetReady) return
            moveToStart()
        }
        player.play()
    }

    /**
     * Zet de geladen speler op de gekozen of de bewaarde plek (restoreIfReady op iOS, sinds f81db92), en bewaart
     * die. Daarna mag hij spelen.
     */
    private fun moveToStart() {
        val target = requestedPosition ?: offset
        requestedPosition = null
        if (player.position != target) player.seekTo(target)
        positioned = true
        offset = target
        storeOffset()
        configureTimeObserver()
        updateRemaining()
    }

    private fun finishStartup() {
        startup?.cancel()
        startup = null
        showsStarting = false
    }

    fun pause() {
        stopAdvancing()
        advancing = false
        halt()
    }

    /** Breekt het opzoeken van de volgende aflevering af (advanceTask op iOS). */
    private fun stopAdvancing() {
        advanceJob?.cancel()
        advanceJob = null
    }

    private fun endStartupTrace(outcome: String) {
        val interval = startInterval ?: return
        startInterval = null
        interval.end(outcome)
    }

    /** Pauzeren zonder de overstap naar de volgende uit de playlist af te breken. */
    private fun halt() {
        stopStallWatch()
        endStartupTrace("cancelled")
        val cancellingStart = startup != null
        finishStartup()
        active = false
        player.pause()
        configureTimeObserver()
        updateRemaining()
        save()
        if (cancellingStart) unload()
    }

    /** De melding is weggeveegd: pauzeren en de aflevering loslaten. */
    fun dismiss() {
        pause()
        unload()
    }

    private fun fail() {
        endStartupTrace("failed")
        // Sinds iOS b29ff40: mislukte een download op het toestel, dan biedt Retry "Download again" en "Stream episode".
        localFileFailed = loadedFromFile
        playbackFailed = true
        pause()
        unload()
        message = if (localFileFailed) Message.DownloadedFileFailed else Message.PlayFailed
    }

    /** Bewaart de positie, bij pauze en als de app naar de achtergrond gaat. */
    fun save() {
        // Staat de speler nog niet op zijn plek, dan zegt zijn positie niets (sinds iOS f81db92).
        if (player.loaded && positioned) offset = maxOf(0, player.position)
        storeOffset()
    }

    private fun storeOffset() {
        val episode = episode ?: return
        if (!offsetReady || savedOffset == offset) return
        val position = offset
        savedOffset = position
        cachePosition(position, episode.id)
        enqueueHistory {
            try {
                withContext(io) { archive.savePosition(position / 1000.0, episode.url) }
            } catch (error: Exception) {
                // Niet bewaard: dan ook niet als bekende plek tonen (sinds iOS b29ff40).
                if (resumePositions[episode.id] == position) {
                    resumePositions = resumePositions - episode.id
                    positionOrder.remove(episode.id)
                    if (this.episode?.id == episode.id) savedOffset = UNSAVED
                }
                throw error
            }
        }
    }

    /** De app komt in beeld of verdwijnt eruit. Verdwijnt hij, dan wordt de positie bewaard. */
    fun setVisible(value: Boolean) {
        if (value == visible) return
        visible = value
        if (value) updateRemaining() else save()
        configureTimeObserver()
    }

    /**
     * In beeld: elke seconde de schuifbalk en de resttijd bijwerken, en na 5 minuten luisteren de
     * positie bewaren. Uit beeld: niets bijwerken, alleen na 5 minuten luisteren de positie bewaren
     * (via checkpointAt, dat niets kost zolang de aflevering stilstaat).
     */
    private fun configureTimeObserver() {
        ticker?.cancel()
        ticker = null
        player.checkpointAt(null)
        if (!active || !player.loaded || !positioned) return
        if (visible) {
            ticker = scope.launch {
                while (true) {
                    delay(1_000)
                    if (!active || !player.loaded || !positioned || !visible) return@launch
                    val position = player.position
                    updateRemaining(position)
                    if (position - offset >= CHECKPOINT_INTERVAL) save()
                }
            }
        } else {
            player.checkpointAt(offset + CHECKPOINT_INTERVAL)
        }
    }

    private fun updateRemaining(position: Long? = null) {
        val duration = (if (player.loaded) player.duration else null)?.takeIf { it > 0 }
        if (duration == null) {
            remainingMinutes = null
            durationMs = null
            return
        }
        if (durationMs != duration) durationMs = duration
        // Sinds iOS f81db92 telt een gekozen plek waar de speler nog niet is.
        val ms = requestedPosition ?: position ?: if (player.loaded && positioned) player.position else offset
        elapsedMs = maxOf(0, ms / 1000 * 1000)
        remainingMinutes = ceil(maxOf(0, duration - ms) / 60_000.0).toInt()
    }

    /** De schuifbalk is losgelaten: naar die plek, binnen de aflevering. */
    fun scrub(ms: Long) {
        val duration = durationMs ?: return
        if (!player.loaded || !positioned) return
        seek(ms.coerceIn(0, duration))
    }

    /** 15 seconden vooruit, maar niet voorbij het einde. */
    fun forward() {
        val current = currentPosition()
        val duration = (if (player.loaded) player.duration else null)?.takeIf { it > 0 }
        seek(minOf(current + 15_000, duration ?: (current + 15_000)))
    }

    fun rewind() = seek(maxOf(0, currentPosition() - 15_000))

    /** Waar het nu is: een gekozen plek, de speler als die op zijn plek staat, of de bewaarde plek. */
    private fun currentPosition(): Long = requestedPosition ?: if (player.loaded && positioned) player.position else offset

    private fun seek(ms: Long) {
        if (episode == null) return
        if (!player.loaded || !positioned) {
            // Sinds iOS f81db92: de speler staat nog niet op zijn plek. Onthouden, en daar beginnen als hij start.
            requestedPosition = ms
            updateRemaining(ms)
            return
        }
        offset = ms
        updateRemaining(ms)
        storeOffset()
        if (!visible) configureTimeObserver()
        player.seekTo(ms)
    }

    private companion object {
        /** Geen geldige positie: de volgende keer wordt hoe dan ook opgeslagen (-.infinity op iOS). */
        const val UNSAVED = Long.MIN_VALUE

        /** Na zoveel luisteren wordt de positie tussentijds bewaard (checkpointInterval op iOS: 300 seconden). */
        const val CHECKPOINT_INTERVAL = 300_000L
    }
}
