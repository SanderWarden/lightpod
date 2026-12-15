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
 * Een stream die na het begin hapert (sinds iOS 50d7d2f): komt er niet op tijd weer geluid, dan
 * verschijnt Retry. Hier met 50 ms in plaats van 8 seconden, en een nepspeler.
 */
class StalledStreamTest {
    private val archive = EpisodeArchive(JdbcSql())
    private val player = FakePlayer()
    private val episode = Fixtures.episode(1, published = 0L)
    private val settings = MemorySettings()

    private fun CoroutineScope.playback() =
        Playback(archive, player, settings, this, startingDelayMs = 50, stallTimeoutMs = 50)

    private suspend fun CoroutineScope.playing(): Playback {
        val playback = playback()
        playback.select(episode)
        playback.awaitHistory()
        player.sound()
        return playback
    }

    /** De verbinding valt weg: de speler wacht op audio. */
    private fun stall() {
        player.playing = false
        player.listener?.onStalled()
    }

    @Test
    fun aStallWithoutSoundShowsRetry() = runBlocking {
        val playback = playing()
        player.position = 4_000
        stall()
        delay(200)
        assertTrue(playback.playbackFailed)
        assertFalse(playback.active)
        assertFalse(player.loaded)
        assertEquals(Message.PlayFailed, playback.message)
        // Retry: verder op de plek waar het haperde.
        playback.play()
        playback.awaitHistory()
        assertEquals(episode.url to 4_000L, player.loads.last())
        assertFalse(playback.playbackFailed)
    }

    @Test
    fun soundInTimeKeepsPlaying() = runBlocking {
        val playback = playing()
        stall()
        player.sound()
        delay(200)
        assertFalse(playback.playbackFailed)
        assertTrue(playback.active)
        assertNull(playback.message)
    }

    @Test
    fun pausingStopsTheWait() = runBlocking {
        val playback = playing()
        stall()
        playback.pause()
        delay(200)
        assertFalse(playback.playbackFailed)
        assertTrue(player.loaded)
    }

    @Test
    fun aStallWhilePausedIsIgnored() = runBlocking {
        val playback = playing()
        playback.pause()
        player.listener?.onStalled()
        delay(200)
        assertFalse(playback.playbackFailed)
    }

    // Uit het iOS-meetprotocol (PLAYBACK-MEASUREMENTS.md, "Playback recovery"): een lange stream onderbreken
    // tot de buffer op is, dan Retry. De luisterpositie moet dezelfde blijven. Hier na 12:34.

    @Test
    fun retryAfterABrokenStreamStartsWhereItStopped() = runBlocking {
        val playback = playing()
        player.position = 754_000
        player.listener?.onFailed()
        playback.awaitHistory()
        assertTrue(playback.playbackFailed)
        assertEquals("bewaard", 754.0, archive.position(episode.url), 0.0)
        playback.play()
        playback.awaitHistory()
        assertEquals(episode.url to 754_000L, player.loads.last())
    }

    @Test
    fun retryAfterARestartStillStartsWhereTheStreamStopped() = runBlocking {
        val before = playing()
        player.position = 754_000
        stall()
        delay(200)
        assertTrue(before.playbackFailed)
        before.awaitHistory()

        // De app is intussen afgesloten en weer gestart.
        val after = playback()
        assertEquals(episode.url, after.episode?.url)
        after.play()
        after.awaitHistory()
        assertEquals(episode.url, player.loads.last().first)
        assertEquals(754_000L, player.position)
        assertTrue(player.playWhenReady)
    }
}
