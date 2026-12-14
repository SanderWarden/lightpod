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
    fun begin()
    fun end(outcome: String)
}

/** De slaaptimer (Playback.SleepTimer op iOS): stoppen op een tijdstip, of aan het eind van de aflevering. */
sealed interface SleepTimer {
    /** Pauzeert op dit moment (milliseconden sinds 1970). */
    data class Deadline(val at: Long) : SleepTimer

    /** Pauzeert aan het eind van deze aflevering, zonder door te gaan in de playlist. */
    data object EpisodeEnd : SleepTimer
}

/** Zoekt de aflevering na de gegeven aflevering, of null als er niets meer komt (NextEpisode op iOS). */
typealias NextEpisode = suspend (Episode) -> Episode?

/** De aflevering na [current] in [episodes], of null als hij de laatste is of er niet in staat (Playback.successor op iOS). */
fun successor(current: Episode, episodes: List<Episode>): Episode? {
    val index = episodes.indexOfFirst { it.id == current.id }
    return if (index >= 0) episodes.getOrNull(index + 1) else null
}

/** Na afloop de volgende uit een vaste lijst [episodes] (zoals de afleveringen op een podcastpagina). */
fun nextIn(episodes: List<Episode>): NextEpisode = { current -> successor(current, episodes) }

/** Waar de laatst gekozen aflevering bewaard wordt (UserDefaults "episode" op iOS). */
interface PlaybackSettings {
    var episode: String?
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
    private var tracing = false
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

    /** Schuiven kan zodra de aflevering geladen is en zijn lengte bekend is. */
    val canScrub: Boolean get() = player.loaded && durationMs != null

    /** Gaat omhoog als er iets in de luistergeschiedenis verandert, zodat de lijsten opnieuw laden. */
    var historyVersion by mutableIntStateOf(0)
        private set

    private var startup: Job? = null
    private var lastMarked: String? = null
    private var history: Job? = null
    private var offsetReady = false
    private var savedOffset = 0L
    private var selection = 0
    private var offset = 0L

    /** De app is in beeld (scenePhase .active op iOS): alleen dan loopt de schuifbalk mee. */
    private var visible = false
    private var ticker: Job? = null

    /**
     * Wat er na afloop komt (nextEpisode op iOS, sinds b6ced42): elke lijst geeft bij het kiezen mee
     * hoe je de aflevering erna vindt, zodat het afspelen in die lijst doorgaat.
     */
    private var nextEpisode: NextEpisode? = null
    private var advanceJob: Job? = null

    /**
     * Nieuw ten opzichte van iOS: true van het einde van een aflevering tot de volgende klinkt.
     * Zolang blijft de melding staan, zodat Android de app op de achtergrond laat doorspelen
     * (PLAN.md, hoofdstuk 3). Pauze, een fout, het einde van de lijst of een andere keuze zet hem weer uit.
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
    val continuesAfterEnd: Boolean get() = active && sleepTimer != SleepTimer.EpisodeEnd && nextEpisode != null

    init {
        episode = settings.episode?.let {
            try {
                Episode.fromJson(it)
            } catch (_: Exception) {
                null
            }
        }
        player.listener = this
        restoreOffset()
    }

    /** Spelen vanuit de playlist: na afloop start automatisch de volgende aflevering uit de playlist. */
    fun playFromPlaylist(next: Episode, library: Library) = select(next) { current -> successor(current, library.playlist) }

    /** Kiest [next]; na afloop speelt de aflevering die [nextEpisode] geeft. Zonder [nextEpisode] stopt het daar. */
    fun select(next: Episode, nextEpisode: NextEpisode? = null) = choose(next, nextEpisode)

    private fun choose(next: Episode, nextEpisode: NextEpisode?, handover: Boolean = false) {
        this.nextEpisode = nextEpisode
        advancing = handover
        if (next.id != episode?.id) {
            if (sleepTimer == SleepTimer.EpisodeEnd) cancelSleepTimer()
            halt()
            unload()
            episode = next
            restoreOffset()
            settings.episode = next.toJson()
            save()
        }
        play()
    }

    override fun onPlaying() {
        val episode = episode ?: return
        endStartupTrace("playing")
        advancing = false
        finishStartup()
        markListened(episode)
    }

    override fun onEnded() {
        // Een afgelopen aflevering verdwijnt uit Recent Episodes (sinds iOS 21645f8).
        episode?.let(::removeFromRecent)
        val stopHere = sleepTimer == SleepTimer.EpisodeEnd
        val nextEpisode = if (stopHere) null else nextEpisode
        val current = episode
        advancing = nextEpisode != null && current != null
        halt()
        seek(0)
        unload()
        if (stopHere) cancelSleepTimer()
        if (nextEpisode == null || current == null) return
        // De volgende opzoeken kan even duren (in het archief); pauze of afspelen breekt het af, zoals op iOS.
        // Meteen beginnen: staat de volgende al in een lijst in het geheugen, dan start hij zonder omweg.
        advanceJob = scope.launch(start = CoroutineStart.UNDISPATCHED) {
            val next = try {
                nextEpisode(current)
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
            choose(next, nextEpisode, handover = true)
        }
    }

    override fun onFailed() = fail()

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

    /** Haalt een aflevering uit Recent Episodes; de lijst laadt daarna opnieuw (removeFromRecent op iOS). */
    fun removeFromRecent(episode: Episode) {
        enqueueHistory {
            if (withContext(io) { archive.hideFromRecent(episode.url) }) historyVersion += 1
        }
    }

    private fun markListened(episode: Episode) {
        if (lastMarked == episode.id) return
        lastMarked = episode.id
        enqueueHistory {
            try {
                if (withContext(io) { archive.markHeard(episode.url) }) historyVersion += 1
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
        enqueueHistory {
            if (selection != current) return@enqueueHistory
            var position = 0L
            try {
                position = (withContext(io) { archive.position(episode.url) } * 1000).toLong()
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
        player.checkpointAt(null)
        remainingMinutes = null
        durationMs = null
        player.unload()
    }

    fun toggle() = if (active) pause() else play()

    fun play() {
        stopAdvancing()
        val episode = episode ?: return
        if (active) return
        // Liep de slaaptimer af terwijl de telefoon sliep, dan is hij al voorbij (zoals op iOS).
        (sleepTimer as? SleepTimer.Deadline)?.let { if (clock() >= it.at) cancelSleepTimer() }
        playbackFailed = false
        trace?.let {
            it.begin()
            tracing = true
        }
        active = true
        configureTimeObserver()
        startup = scope.launch {
            delay(startingDelayMs)
            if (active && !player.playing) showsStarting = true
        }
        message = null
        startPlayer(episode)
    }

    private fun startPlayer(episode: Episode) {
        if (!offsetReady) return
        if (!player.loaded) {
            // Zoals iOS: staat de download er, dan van het toestel, anders streamen.
            val local = downloads?.location(episode.url)?.takeIf { it.exists() }
            player.load(episode, local?.toURI()?.toString() ?: episode.url, offset)
            configureTimeObserver()
            updateRemaining()
        }
        player.play()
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
        if (!tracing) return
        tracing = false
        trace?.end(outcome)
    }

    /** Pauzeren zonder de overstap naar de volgende uit de playlist af te breken. */
    private fun halt() {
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
        playbackFailed = true
        pause()
        unload()
        message = Message.PlayFailed
    }

    /** Bewaart de positie, bij pauze en als de app naar de achtergrond gaat. */
    fun save() {
        if (player.loaded) offset = maxOf(0, player.position)
        storeOffset()
    }

    private fun storeOffset() {
        val episode = episode ?: return
        if (!offsetReady || savedOffset == offset) return
        val position = offset
        savedOffset = position
        enqueueHistory {
            try {
                withContext(io) { archive.savePosition(position / 1000.0, episode.url) }
            } catch (error: Exception) {
                if (this.episode?.id == episode.id) savedOffset = UNSAVED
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
        if (!active || !player.loaded) return
        if (visible) {
            ticker = scope.launch {
                while (true) {
                    delay(1_000)
                    if (!active || !player.loaded || !visible) return@launch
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
        val ms = position ?: if (player.loaded) player.position else offset
        elapsedMs = maxOf(0, ms / 1000 * 1000)
        remainingMinutes = ceil(maxOf(0, duration - ms) / 60_000.0).toInt()
    }

    /** De schuifbalk is losgelaten: naar die plek, binnen de aflevering. */
    fun scrub(ms: Long) {
        val duration = durationMs ?: return
        if (!player.loaded) return
        seek(ms.coerceIn(0, duration))
    }

    /** 15 seconden vooruit, maar niet voorbij het einde. */
    fun forward() {
        val current = if (player.loaded) player.position else offset
        val duration = (if (player.loaded) player.duration else null)?.takeIf { it > 0 }
        seek(minOf(current + 15_000, duration ?: (current + 15_000)))
    }

    fun rewind() = seek(maxOf(0, (if (player.loaded) player.position else offset) - 15_000))

    private fun seek(ms: Long) {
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
