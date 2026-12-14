package nl.sandergrootendorst.lightpod

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.runBlocking
import nl.sandergrootendorst.lightpod.Fixtures.DAY
import nl.sandergrootendorst.lightpod.Fixtures.FEED
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Afleveringen uit Recent Episodes halen (iOS 21645f8): na afloop, of met vegen of de prullenbak. Met verzonnen afleveringen. */
class RemoveFromRecentTest {
    private val now = System.currentTimeMillis()
    private val newest = Fixtures.episode(1, published = now - DAY)
    private val older = Fixtures.episode(2, published = now - 2 * DAY)
    private val player = FakePlayer()
    private val archive = EpisodeArchive(JdbcSql()).apply {
        setFollowed(true, FollowedPodcast("Test Cast", FEED, listOf(newest, older)))
    }

    private fun CoroutineScope.playback() = Playback(archive, player, MemorySettings(), this, startingDelayMs = 50)

    private fun recentUrls() = archive.recent(now, 51).map { it.url }

    @Test
    fun aFinishedEpisodeLeavesRecentEpisodes() = runBlocking {
        val playback = playback()
        playback.select(newest)
        playback.awaitHistory()
        player.sound()
        playback.awaitHistory()
        val before = playback.historyVersion
        player.listener?.onEnded()
        playback.awaitHistory()
        assertEquals(listOf(older.url), recentUrls())
        assertTrue("de lijst laadt opnieuw", playback.historyVersion > before)
    }

    @Test
    fun removingByHandOnlyChangesTheListOnce() = runBlocking {
        val playback = playback()
        playback.removeFromRecent(older)
        playback.awaitHistory()
        assertEquals(listOf(newest.url), recentUrls())
        val version = playback.historyVersion
        playback.removeFromRecent(older)
        playback.awaitHistory()
        assertEquals("al weg: niets opnieuw laden", version, playback.historyVersion)
    }
}
