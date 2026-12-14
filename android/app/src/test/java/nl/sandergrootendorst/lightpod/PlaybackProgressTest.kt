package nl.sandergrootendorst.lightpod

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * De schuifbalk, de resttijd, 15 seconden vooruit en de tussentijdse opslag na 5 minuten luisteren
 * (iOS-commit 01ac5ca). Met een nepspeler en een verzonnen aflevering van een uur.
 */
class PlaybackProgressTest {
    private val archive = EpisodeArchive(JdbcSql())
    private val player = FakePlayer()
    private val first = Fixtures.episode(1, published = 0L)
    private val second = Fixtures.episode(2, published = 0L)
    private val hour = 3_600_000L

    private fun CoroutineScope.playback() = Playback(archive, player, MemorySettings(), this, startingDelayMs = 50)

    /** Kiest een aflevering, wacht tot hij geladen is, en de lengte wordt bekend. */
    private suspend fun Playback.start(episode: Episode = first) {
        select(episode)
        awaitHistory()
        player.duration = hour
        player.listener?.onDurationChanged()
        player.sound()
    }

    @Test
    fun theRemainingTimeIsInWholeMinutesRoundedUp() = runBlocking {
        val playback = playback()
        playback.select(first)
        playback.awaitHistory()
        assertNull("lengte nog onbekend", playback.remainingMinutes)
        assertNull(playback.durationMs)
        assertFalse(playback.canScrub)
        player.duration = hour
        player.listener?.onDurationChanged()
        assertEquals(60, playback.remainingMinutes)
        assertEquals(hour, playback.durationMs)
        assertTrue(playback.canScrub)
        player.sound()
        player.position = hour - 50_000
        playback.pause()
        assertEquals(1, playback.remainingMinutes)
        assertEquals(hour - 50_000, playback.elapsedMs)
    }

    @Test
    fun forwardGoesFifteenSecondsButNotPastTheEnd() = runBlocking {
        val playback = playback()
        playback.start()
        player.position = 100_000
        playback.forward()
        assertEquals(115_000L, player.position)
        playback.awaitHistory()
        assertEquals(115.0, archive.position(first.url), 0.0)
        player.position = hour - 5_000
        playback.forward()
        assertEquals(hour, player.position)
        playback.pause()
    }

    @Test
    fun scrubbingStaysWithinTheEpisode() = runBlocking {
        val playback = playback()
        playback.start()
        playback.scrub(1_234_567)
        assertEquals(1_234_567L, player.position)
        assertEquals(1_234_000L, playback.elapsedMs)
        assertEquals(40, playback.remainingMinutes)
        playback.scrub(-10)
        assertEquals(0L, player.position)
        playback.scrub(hour * 2)
        assertEquals(hour, player.position)
        playback.awaitHistory()
        assertEquals(3600.0, archive.position(first.url), 0.0)
        playback.pause()
    }

    @Test
    fun scrubbingWaitsForTheLength() = runBlocking {
        val playback = playback()
        playback.select(first)
        playback.awaitHistory()
        player.position = 5_000
        playback.scrub(60_000)
        assertEquals("nog geen lengte: niets doen", 5_000L, player.position)
        playback.pause()
    }

    @Test
    fun inTheBackgroundOnlyACheckpointAfterFiveMinutes() = runBlocking {
        val playback = playback()
        playback.start()
        assertEquals(300_000L, player.checkpoint)
        player.position = 300_000
        player.listener?.onCheckpoint()
        playback.awaitHistory()
        assertEquals(300.0, archive.position(first.url), 0.0)
        assertEquals("volgende checkpoint", 600_000L, player.checkpoint)
        playback.pause()
        assertNull("bij pauze geen checkpoint", player.checkpoint)
    }

    @Test
    fun aSeekInTheBackgroundMovesTheCheckpoint() = runBlocking {
        val playback = playback()
        playback.start()
        player.position = 40_000
        playback.rewind()
        assertEquals(325_000L, player.checkpoint)
        playback.pause()
    }

    @Test
    fun inViewTheBarFollowsEverySecondAndSavesAfterFiveMinutes() = runBlocking {
        val playback = playback()
        playback.setVisible(true)
        playback.start()
        assertNull("in beeld geen checkpoint", player.checkpoint)
        player.position = 2_500
        delay(1_300)
        assertEquals(2_000L, playback.elapsedMs)
        assertEquals(0.0, archive.position(first.url), 0.0)
        player.position = 301_000
        delay(1_100)
        playback.awaitHistory()
        assertEquals(301.0, archive.position(first.url), 0.0)
        playback.pause()
    }

    @Test
    fun leavingTheScreenSavesAndSwitchesToCheckpoints() = runBlocking {
        val playback = playback()
        playback.setVisible(true)
        playback.start()
        player.position = 90_000
        playback.setVisible(false)
        playback.awaitHistory()
        assertEquals(90.0, archive.position(first.url), 0.0)
        assertEquals(390_000L, player.checkpoint)
        playback.setVisible(true)
        assertNull(player.checkpoint)
        playback.pause()
    }

    @Test
    fun aFailureShowsRetryUntilYouPlayAgain() = runBlocking {
        val playback = playback()
        playback.select(first)
        playback.awaitHistory()
        assertFalse(playback.playbackFailed)
        player.listener?.onFailed()
        assertTrue(playback.playbackFailed)
        assertFalse(playback.active)
        playback.play()
        assertFalse("Retry haalt de fout weg", playback.playbackFailed)
        playback.awaitHistory()
        player.sound()
        playback.pause()
    }

    @Test
    fun choosingAnotherEpisodeAfterAFailureClearsIt() = runBlocking {
        val playback = playback()
        playback.select(first)
        player.listener?.onFailed()
        playback.select(second)
        assertFalse(playback.playbackFailed)
        playback.awaitHistory()
        playback.pause()
    }

    @Test
    fun theStartupTimingEndsOnceWithItsOutcome() = runBlocking {
        val trace = RecordingTrace()
        val playback = Playback(archive, player, MemorySettings(), this, startingDelayMs = 50, trace = trace)
        playback.select(first)
        playback.awaitHistory()
        player.sound()
        player.sound()
        playback.pause()
        playback.play()
        playback.pause()
        playback.play()
        player.listener?.onFailed()
        assertEquals(listOf("begin", "playing", "begin", "cancelled", "begin", "failed"), trace.events)
        assertEquals("zonder download: gestreamd", listOf("stream", "stream", "stream"), trace.media)
    }

    // Sinds iOS babe014: de meting begint bij de tik op een regel.

    @Test
    fun aRowTapStartsTheTimingThatTheSelectionUses() = runBlocking {
        val trace = RecordingTrace()
        val playback = Playback(archive, player, MemorySettings(), this, startingDelayMs = 50, trace = trace)
        playback.handleRowTap(first) { playback.select(it, PlaybackSource.Recent) }
        playback.awaitHistory()
        player.sound()
        assertEquals("één meting, geen tweede bij het kiezen", listOf("begin", "playing"), trace.events)
        playback.pause()
    }

    @Test
    fun aRowTapThatSelectsNothingEndsItsTiming() = runBlocking {
        val trace = RecordingTrace()
        val playback = Playback(archive, player, MemorySettings(), this, startingDelayMs = 50, trace = trace)
        playback.handleRowTap(first) {}
        assertEquals(listOf("begin", "Unused selection"), trace.events)
        assertFalse(playback.active)
    }

    @Test
    fun aRowTapDuringAStartEndsTheEarlierTiming() = runBlocking {
        val trace = RecordingTrace()
        val playback = Playback(archive, player, MemorySettings(), this, startingDelayMs = 50, trace = trace)
        playback.handleRowTap(first) { playback.select(it, PlaybackSource.Recent) }
        playback.handleRowTap(second) { playback.select(it, PlaybackSource.Recent) }
        playback.awaitHistory()
        player.sound()
        assertEquals(listOf("begin", "begin", "cancelled", "playing"), trace.events)
        assertEquals(second, playback.episode)
        playback.pause()
    }

    @Test
    fun choosingThePlayingEpisodeFromAnotherListKeepsPlaying() = runBlocking {
        val trace = RecordingTrace()
        val playback = Playback(archive, player, MemorySettings(), this, startingDelayMs = 50, trace = trace)
        playback.select(first, PlaybackSource.Recent)
        playback.awaitHistory()
        player.sound()
        playback.select(first, PlaybackSource.Downloads)
        assertTrue(playback.active)
        assertEquals(listOf("begin", "playing", "begin", "Already active"), trace.events)
        playback.pause()
    }

    // De slaaptimer (iOS 181c08d)

    @Test
    fun theSleepTimerPausesWhenItRunsOut() = runBlocking {
        val playback = playback()
        playback.start()
        playback.setSleepTimerMs(100)
        assertTrue(playback.sleepTimer is SleepTimer.Deadline)
        delay(400)
        assertFalse(playback.active)
        assertNull("daarna is de timer weg", playback.sleepTimer)
    }

    @Test
    fun aCancelledSleepTimerDoesNothing() = runBlocking {
        val playback = playback()
        playback.start()
        playback.setSleepTimerMs(100)
        playback.cancelSleepTimer()
        delay(300)
        assertTrue(playback.active)
        assertNull(playback.sleepTimer)
        playback.pause()
    }

    @Test
    fun aTimerThatRanOutWhileThePhoneSleptIsGone() = runBlocking {
        var now = 1_000_000L
        val playback = Playback(archive, player, MemorySettings(), this, startingDelayMs = 50, clock = { now })
        playback.start()
        playback.setSleepTimerMs(15 * 60_000L)
        playback.pause()
        now += 2 * 60 * 60_000L
        playback.play()
        assertNull("al voorbij: niet nog eens pauzeren", playback.sleepTimer)
        assertTrue(playback.active)
        player.sound()
        playback.pause()
    }

    @Test
    fun endOfEpisodeStopsWithoutGoingOnInThePlaylist() = runBlocking {
        val library = Library(archive, kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.Unconfined), Fixtures.downloads(), io = kotlinx.coroutines.Dispatchers.Default)
        library.loadIfNeeded()
        library.togglePlaylist(first)
        library.togglePlaylist(second)
        val playback = playback()
        playback.attach(library)
        playback.select(first, PlaybackSource.Playlist)
        playback.awaitHistory()
        player.sound()
        assertTrue(playback.continuesAfterEnd)
        playback.stopAtEpisodeEnd()
        assertFalse("de melding belooft geen volgende", playback.continuesAfterEnd)
        player.listener?.onEnded()
        playback.awaitHistory()
        assertFalse(playback.active)
        assertFalse(playback.advancing)
        assertEquals(first, playback.episode)
        assertNull(playback.sleepTimer)
    }

    @Test
    fun choosingAnotherEpisodeCancelsEndOfEpisodeButNotAClockTimer() = runBlocking {
        val playback = playback()
        playback.start()
        playback.stopAtEpisodeEnd()
        playback.select(second)
        assertNull(playback.sleepTimer)
        playback.setSleepTimerMs(60_000)
        playback.select(first)
        assertTrue(playback.sleepTimer is SleepTimer.Deadline)
        playback.cancelSleepTimer()
        playback.awaitHistory()
        playback.pause()
    }

    @Test
    fun anotherEpisodeForgetsTheLength() = runBlocking {
        val playback = playback()
        playback.start()
        assertEquals(hour, playback.durationMs)
        player.duration = null
        playback.select(second)
        assertNull(playback.durationMs)
        assertNull(playback.remainingMinutes)
        playback.awaitHistory()
        player.sound()
        playback.pause()
    }
}
