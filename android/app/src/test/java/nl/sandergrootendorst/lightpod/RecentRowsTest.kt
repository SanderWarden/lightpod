package nl.sandergrootendorst.lightpod

import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.runBlocking
import nl.sandergrootendorst.lightpod.Fixtures.FEED
import nl.sandergrootendorst.lightpod.ui.RecentRows
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** De lijst Recent Episodes sinds iOS a2cdfa2: "Show More" na de laatste regel, en wegvegen zonder Undo. Met verzonnen afleveringen. */
class RecentRowsTest {
    private val now = System.currentTimeMillis()
    private val hour = 60L * 60 * 1000
    private val episodes = (1..60).map { Fixtures.episode(it, published = now - it * hour) }
    private val archive = EpisodeArchive(JdbcSql()).apply {
        setFollowed(true, FollowedPodcast("Test Cast", FEED, episodes))
    }
    private val library = Library(archive, CoroutineScope(Dispatchers.Unconfined), Fixtures.downloads(), io = Dispatchers.Default)

    private fun CoroutineScope.playback(io: kotlinx.coroutines.CoroutineDispatcher = Dispatchers.Default) =
        Playback(archive, FakePlayer(), MemorySettings(), this, io = io, startingDelayMs = 50)

    @Test
    fun showMoreAddsTheNextFiftyAfterTheLastRow() = runBlocking {
        val playback = playback()
        val recent = RecentRows(io = Dispatchers.Default)
        recent.load(library, playback, now) { true }
        assertEquals(episodes.take(50).map { it.url }, recent.rows.map { it.url })
        assertTrue(recent.more)

        recent.loadNext(library, playback, now) { true }
        assertEquals(episodes.map { it.url }, recent.rows.map { it.url })
        assertFalse(recent.more)
        assertFalse(recent.loadingNext)
    }

    @Test
    fun aListForAQueryThatChangedMeanwhileIsDropped() = runBlocking {
        val playback = playback()
        val recent = RecentRows(io = Dispatchers.Default)
        recent.load(library, playback, now) { false }
        assertEquals(emptyList<Episode>(), recent.rows)

        recent.load(library, playback, now) { true }
        recent.loadNext(library, playback, now) { false }
        assertEquals(50, recent.rows.size)
    }

    @Test
    fun dismissTakesTheRowAwayAtOnceAndAReloadMeanwhileIsDropped() = runBlocking {
        // Het bewaren van het wegvegen wacht tot de test het loslaat.
        val gate = CountDownLatch(1)
        val executor = Executors.newSingleThreadExecutor()
        executor.execute { gate.await() }
        val slow = executor.asCoroutineDispatcher()
        try {
            val playback = playback(io = slow)
            val recent = RecentRows(io = Dispatchers.Default)
            recent.load(library, playback, now) { true }
            val dismissed = episodes[1]

            recent.dismiss(dismissed, playback)
            assertFalse("de regel is meteen weg", recent.rows.any { it.id == dismissed.id })
            assertEquals(49, recent.rows.size)
            assertEquals(null, library.message)
            assertEquals(null, playback.message)

            // Nog niet bewaard: opnieuw laden zou de aflevering terugbrengen, dus dat telt niet.
            recent.load(library, playback, now) { true }
            assertFalse(recent.rows.any { it.id == dismissed.id })
            assertEquals(49, recent.rows.size)

            val before = playback.historyVersion
            gate.countDown()
            playback.awaitHistory()
            assertEquals("de lijst laadt daarna één keer opnieuw", before + 1, playback.historyVersion)

            recent.load(library, playback, now) { true }
            assertEquals(episodes.filterNot { it.id == dismissed.id }.take(50).map { it.url }, recent.rows.map { it.url })
            assertTrue(recent.more)
        } finally {
            gate.countDown()
            executor.shutdown()
        }
    }
}
