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

    // Sinds iOS a2cdfa2: de lijst laadt pas opnieuw als alle weggeveegde afleveringen bewaard zijn, één keer.

    @Test
    fun dismissingTheSameEpisodeTwiceCountsOnce() = runBlocking {
        val playback = playback()
        val before = playback.historyVersion
        playback.removeFromRecent(older)
        playback.removeFromRecent(older)
        assertEquals(setOf(older.id), playback.pendingDismissals)
        playback.awaitHistory()
        assertEquals(listOf(newest.url), recentUrls())
        assertEquals("één keer opnieuw laden", before + 1, playback.historyVersion)
        assertTrue(playback.pendingDismissals.isEmpty())
    }

    @Test
    fun quickDismissalsReloadTheListOnceAtTheEnd() = runBlocking {
        val playback = playback()
        val before = playback.historyVersion
        playback.removeFromRecent(newest)
        playback.removeFromRecent(older)
        assertEquals(setOf(newest.id, older.id), playback.pendingDismissals)
        playback.awaitHistory()
        assertEquals(emptyList<String>(), recentUrls())
        assertEquals(before + 1, playback.historyVersion)
    }

    @Test
    fun aDismissalThatCannotBeSavedComesBackWithAMessage() = runBlocking {
        val base = JdbcSql()
        val sql = object : Sql by base {
            override fun execute(sql: String, args: List<String?>): Int {
                if (sql.startsWith("INSERT OR IGNORE INTO hidden_recent")) throw IllegalStateException("disk full")
                return base.execute(sql, args)
            }
        }
        val broken = EpisodeArchive(sql).apply { setFollowed(true, FollowedPodcast("Test Cast", FEED, listOf(newest, older))) }
        val playback = Playback(broken, player, MemorySettings(), this, startingDelayMs = 50)
        val before = playback.historyVersion
        playback.removeFromRecent(older)
        playback.awaitHistory()
        assertEquals(Message.HistoryNotSaved, playback.message)
        assertEquals("de lijst laadt opnieuw, met de aflevering", before + 1, playback.historyVersion)
        assertEquals(listOf(newest.url, older.url), broken.recent(now, 51).map { it.url })
        assertTrue(playback.pendingDismissals.isEmpty())
    }
}
