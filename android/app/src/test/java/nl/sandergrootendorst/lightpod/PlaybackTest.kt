package nl.sandergrootendorst.lightpod

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Een nepspeler: onthoudt wat Playback vraagt, zonder geluid. */
internal class FakePlayer : AudioPlayer {
    override var loaded = false
    override var playing = false
    override var position = 0L
    override var duration: Long? = null
    var checkpoint: Long? = null
    override var listener: AudioPlayer.Listener? = null
    var playWhenReady = false
    val loads = mutableListOf<Pair<String, Long>>()
    val uris = mutableListOf<String>()
    var advancingChanges = 0

    override fun load(episode: Episode, uri: String, startMs: Long) {
        loaded = true
        position = startMs
        loads += episode.url to startMs
        uris += uri
    }

    override fun play() {
        playWhenReady = true
    }

    override fun pause() {
        playWhenReady = false
        playing = false
    }

    override fun seekTo(ms: Long) {
        if (loaded) position = ms
    }

    override fun unload() {
        checkpoint = null
        loaded = false
        playing = false
        playWhenReady = false
    }

    override fun checkpointAt(ms: Long?) {
        checkpoint = ms
    }

    override fun advancingChanged() {
        advancingChanges += 1
    }

    /** Het geluid begint echt. */
    fun sound() {
        playing = true
        listener?.onPlaying()
    }
}

/** Schrijft de tijdmetingen op: "begin" en elke uitkomst, in volgorde, en of het een download of een stream was. */
internal class RecordingTrace : StartupTrace {
    val events = mutableListOf<String>()
    val media = mutableListOf<String>()

    override fun begin(media: String): StartupTrace.Interval {
        events += "begin"
        this.media += media
        return StartupTrace.Interval { outcome -> events += outcome }
    }
}

internal class MemorySettings : PlaybackSettings {
    override var episode: String? = null
    override var session: String? = null
}

/** Een database die de luisterpositie niet kan lezen. */
private class BrokenHistory(private val base: JdbcSql) : Sql by base {
    override fun <T> query(sql: String, args: List<String>, read: (SqlRow) -> T): List<T> {
        if (sql.contains("FROM history")) throw IllegalStateException("disk I/O error")
        return base.query(sql, args, read)
    }
}

class PlaybackTest {
    private val archive = EpisodeArchive(JdbcSql())
    private val player = FakePlayer()
    private val settings = MemorySettings()
    private val first = Fixtures.episode(1, published = 0L)
    private val second = Fixtures.episode(2, published = 0L)

    private fun CoroutineScope.playback(
        player: FakePlayer = this@PlaybackTest.player,
        archive: EpisodeArchive = this@PlaybackTest.archive,
        startingDelayMs: Long = 50,
    ) = Playback(archive, player, settings, this, startingDelayMs = startingDelayMs)

    /** Kiest een aflevering en wacht tot de opgeslagen positie gelezen is. */
    private suspend fun Playback.choose(episode: Episode) {
        select(episode)
        awaitHistory()
    }

    @Test
    fun selectingPlaysFromTheSavedPosition() = runBlocking {
        archive.savePosition(42.5, first.url)
        val playback = playback()
        playback.choose(first)
        // Sinds iOS f81db92 begint het laden al terwijl de plek nog gelezen wordt, en gaat hij daarna naar die plek.
        assertEquals(listOf(first.url to 0L), player.loads)
        assertEquals(42_500L, player.position)
        assertTrue(playback.active)
        assertTrue(player.playWhenReady)
        playback.pause()
    }

    @Test
    fun aNewEpisodeStartsAtTheBeginning() = runBlocking {
        val playback = playback()
        playback.choose(first)
        assertEquals(listOf(first.url to 0L), player.loads)
        playback.pause()
    }

    @Test
    fun markedAsHeardOnceWhenSoundStarts() = runBlocking {
        val playback = playback()
        playback.choose(first)
        assertEquals(0, playback.historyVersion)
        player.sound()
        playback.awaitHistory()
        assertEquals(1, playback.historyVersion)
        assertFalse("al beluisterd", archive.markHeard(first))
        player.sound()
        playback.awaitHistory()
        assertEquals(1, playback.historyVersion)
    }

    // Sinds iOS 66903e2: elke aflevering die begint te spelen komt bovenaan in "Recently played".

    @Test
    fun startingSoundPutsTheEpisodeInRecentlyPlayed() = runBlocking {
        val playback = playback()
        playback.choose(first)
        assertEquals(0, playback.recentPlaysVersion)
        assertEquals(emptyList<Episode>(), archive.recentlyPlayed())
        player.sound()
        playback.awaitHistory()
        assertEquals(1, playback.recentPlaysVersion)
        assertEquals(listOf(first.title), archive.recentlyPlayed().map { it.title })
        playback.pause()
    }

    @Test
    fun pauseSavesThePositionAndKeepsTheEpisodeLoaded() = runBlocking {
        val playback = playback()
        playback.choose(first)
        player.sound()
        player.position = 61_000
        playback.pause()
        playback.awaitHistory()
        assertFalse(playback.active)
        assertTrue(player.loaded)
        assertEquals(61.0, archive.position(first.url), 0.0)
    }

    @Test
    fun goingToTheBackgroundSavesThePosition() = runBlocking {
        val playback = playback()
        playback.choose(first)
        player.sound()
        player.position = 90_500
        playback.save()
        playback.awaitHistory()
        assertTrue(playback.active)
        assertEquals(90.5, archive.position(first.url), 0.0)
    }

    @Test
    fun pausingWhileStartingStopsLoading() = runBlocking {
        val playback = playback()
        playback.choose(first)
        playback.pause()
        assertFalse(player.loaded)
        assertFalse(playback.showsStarting)
        // Opnieuw spelen laadt de aflevering opnieuw.
        playback.play()
        assertEquals(2, player.loads.size)
        playback.pause()
    }

    @Test
    fun startingAppearsWhenSoundTakesLong() = runBlocking {
        val playback = playback()
        playback.choose(first)
        assertFalse(playback.showsStarting)
        delay(150)
        assertTrue(playback.showsStarting)
        player.sound()
        assertFalse(playback.showsStarting)
    }

    @Test
    fun startingStaysHiddenWhenSoundStartsQuickly() = runBlocking {
        val playback = playback()
        playback.choose(first)
        player.sound()
        delay(150)
        assertFalse(playback.showsStarting)
    }

    @Test
    fun choosingTheSameEpisodeResumesWithoutReloading() = runBlocking {
        val playback = playback()
        playback.choose(first)
        player.sound()
        playback.pause()
        playback.choose(first)
        assertEquals(1, player.loads.size)
        assertTrue(player.playWhenReady)
        player.sound()
    }

    @Test
    fun switchingEpisodesSavesWhereYouWere() = runBlocking {
        val playback = playback()
        playback.choose(first)
        player.sound()
        player.position = 30_000
        playback.choose(second)
        assertEquals(30.0, archive.position(first.url), 0.0)
        assertEquals(listOf(first.url to 0L, second.url to 0L), player.loads)
        assertEquals(second, playback.episode)
        player.sound()
    }

    @Test
    fun theLastChosenEpisodeSurvivesARestart() = runBlocking {
        val before = playback()
        before.choose(first)
        player.sound()
        player.position = 75_000
        before.pause()
        before.awaitHistory()

        val restartedPlayer = FakePlayer()
        val after = playback(player = restartedPlayer)
        assertEquals(first, after.episode)
        assertFalse(after.active)
        after.play()
        after.awaitHistory()
        assertEquals(listOf(first.url to 0L), restartedPlayer.loads)
        assertEquals(75_000L, restartedPlayer.position)
        assertTrue(restartedPlayer.playWhenReady)
        restartedPlayer.sound()
    }

    // Sinds iOS f81db92: eerst laden, dan naar de plek, en pas daarna spelen.

    @Test
    fun aSkipBeforePlayingIsWhereItStarts() = runBlocking {
        archive.savePosition(75.0, first.url)
        settings.episode = first.toJson()
        val playback = playback()
        playback.awaitHistory()
        // Vanaf het vergrendelscherm vooruit, terwijl er nog niets geladen is: nog niets bewaren.
        playback.forward()
        assertEquals(75.0, archive.position(first.url), 0.0)
        playback.play()
        playback.awaitHistory()
        assertEquals(listOf(first.url to 90_000L), player.loads)
        assertEquals(90_000L, player.position)
        assertEquals("bij het starten bewaard", 90.0, archive.position(first.url), 0.0)
        assertTrue(player.playWhenReady)
        player.sound()
    }

    @Test
    fun theSavedPositionIsNotOverwrittenWhileStarting() = runBlocking {
        archive.savePosition(42.5, first.url)
        val playback = playback()
        playback.select(first)
        // Nog niet op zijn plek: de positie van de speler (0) telt niet.
        playback.save()
        playback.awaitHistory()
        assertEquals(42_500L, player.position)
        assertEquals(42.5, archive.position(first.url), 0.0)
        playback.pause()
    }

    @Test
    fun startingGivesUpWithRetryWhenNoSoundComes() = runBlocking {
        // 15 seconden op de telefoon, hier 1,5.
        val playback = playback()
        playback.choose(first)
        delay(1_000)
        assertTrue(playback.active)
        delay(800)
        assertFalse(playback.active)
        assertTrue(playback.playbackFailed)
        assertEquals(Message.PlayFailed, playback.message)
        assertFalse(player.loaded)
        // Retry start opnieuw.
        playback.play()
        assertNull(playback.message)
        player.sound()
        delay(1_800)
        assertTrue("met geluid geen time-out", playback.active)
        playback.pause()
    }

    @Test
    fun nothingChosenMeansNothingToPlay() = runBlocking {
        val playback = playback()
        assertNull(playback.episode)
        playback.play()
        assertFalse(playback.active)
        assertTrue(player.loads.isEmpty())
    }

    @Test
    fun anUnreadablePositionStartsAtTheBeginningWithAMessage() = runBlocking {
        val playback = playback(archive = EpisodeArchive(BrokenHistory(JdbcSql())))
        playback.choose(first)
        assertEquals(Message.PositionNotRestored, playback.message)
        assertEquals(listOf(first.url to 0L), player.loads)
        playback.pause()
    }

    @Test
    fun rewindGoesBackFifteenSecondsButNotBeforeTheStart() = runBlocking {
        val playback = playback()
        playback.choose(first)
        player.sound()
        player.position = 40_000
        playback.rewind()
        assertEquals(25_000L, player.position)
        playback.awaitHistory()
        assertEquals(25.0, archive.position(first.url), 0.0)
        player.position = 5_000
        playback.rewind()
        assertEquals(0L, player.position)
    }

    @Test
    fun theEndOfAnEpisodeStartsOverNextTime() = runBlocking {
        val playback = playback()
        playback.choose(first)
        player.sound()
        player.position = 3_600_000
        player.listener?.onEnded()
        playback.awaitHistory()
        assertFalse(playback.active)
        assertFalse(player.loaded)
        assertEquals(0.0, archive.position(first.url), 0.0)
    }

    @Test
    fun headphonesOutPausesAndSaves() = runBlocking {
        val playback = playback()
        playback.choose(first)
        player.sound()
        player.position = 12_000
        player.pause()
        player.listener?.onSystemPause()
        playback.awaitHistory()
        assertFalse(playback.active)
        assertEquals(12.0, archive.position(first.url), 0.0)
    }

    @Test
    fun aPhoneCallSavesThePositionAndKeepsPlaying() = runBlocking {
        val playback = playback()
        playback.choose(first)
        player.sound()
        player.position = 20_000
        player.listener?.onInterrupted()
        playback.awaitHistory()
        assertTrue(playback.active)
        assertEquals(20.0, archive.position(first.url), 0.0)
    }

    @Test
    fun aFailedEpisodeShowsAMessage() = runBlocking {
        val playback = playback()
        playback.choose(first)
        player.listener?.onFailed()
        assertFalse(playback.active)
        assertFalse(player.loaded)
        assertEquals(Message.PlayFailed, playback.message)
        // Opnieuw proberen haalt de melding weg.
        playback.play()
        assertNull(playback.message)
        player.sound()
    }

    @Test
    fun dismissingTheNotificationLetsGoOfTheEpisode() = runBlocking {
        val playback = playback()
        playback.choose(first)
        player.sound()
        player.position = 8_000
        playback.dismiss()
        playback.awaitHistory()
        assertFalse(playback.active)
        assertFalse(player.loaded)
        assertEquals(first, playback.episode)
        assertEquals(8.0, archive.position(first.url), 0.0)
    }
}
