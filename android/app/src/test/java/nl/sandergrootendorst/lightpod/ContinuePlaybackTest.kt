package nl.sandergrootendorst.lightpod

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import nl.sandergrootendorst.lightpod.Fixtures.DAY
import nl.sandergrootendorst.lightpod.Fixtures.FEED
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Na afloop verder in de lijst waaruit je koos (iOS b6ced42): Recent Episodes, een podcastpagina,
 * Downloads of de playlist. Met verzonnen afleveringen.
 */
class ContinuePlaybackTest {
    private val now = System.currentTimeMillis()
    private val newest = Fixtures.episode(1, published = now - DAY)
    private val middle = Fixtures.episode(2, published = now - 2 * DAY)
    private val oldest = Fixtures.episode(3, published = now - 3 * DAY)
    private val player = FakePlayer()

    private fun library(): Library {
        val library = Library(EpisodeArchive(JdbcSql()), CoroutineScope(Dispatchers.Unconfined), Fixtures.downloads(), io = Dispatchers.Default)
        runBlocking { library.loadIfNeeded() }
        return library
    }

    private fun CoroutineScope.playback(archive: EpisodeArchive) =
        Playback(archive, player, MemorySettings(), this, startingDelayMs = 50)

    // Afleveringen uit het archief hebben een firstSeen erbij; vergelijk daarom op de audiolink.

    /** De aflevering is afgelopen: wacht tot de volgende is opgezocht en zijn plek geladen. */
    private suspend fun Playback.finish() {
        player.listener?.onEnded()
        awaitAdvance()
        awaitHistory()
    }

    @Test
    fun theSuccessorIsTheNextInTheList() {
        val list = listOf(newest, middle, oldest)
        assertEquals(middle, successor(newest, list))
        assertNull("de laatste", successor(oldest, list))
        assertNull("staat er niet in", successor(newest, listOf(middle, oldest)))
    }

    @Test
    fun recentEpisodesGoOnWithTheNextOlderOne() = runBlocking {
        val library = library()
        library.archive.setFollowed(true, FollowedPodcast("Test Cast", FEED, listOf(oldest, newest, middle)))
        val playback = playback(library.archive)

        playback.select(newest, library.nextRecent(now))
        playback.awaitHistory()
        player.sound()
        playback.finish()
        assertEquals(middle.url, playback.episode?.url)
        assertTrue(playback.active)
        player.sound()
        playback.finish()
        assertEquals(oldest.url, playback.episode?.url)
        player.sound()
        playback.finish()
        assertEquals("de oudste: daarna stopt het", oldest.url, playback.episode?.url)
        assertFalse(playback.active)
        assertFalse(playback.advancing)
    }

    @Test
    fun aFollowedPodcastGoesOnPastTheShownEpisodes() = runBlocking {
        val library = library()
        library.archive.setFollowed(true, FollowedPodcast("Test Cast", FEED, listOf(newest, middle, oldest)))
        val playback = playback(library.archive)

        // Op de pagina staat alleen de nieuwste; het archief weet wat erna komt.
        playback.select(newest, library.nextInFeed(FEED))
        playback.awaitHistory()
        player.sound()
        playback.finish()
        assertEquals(middle.url, playback.episode?.url)
        assertTrue(playback.active)
    }

    @Test
    fun aFixedListStopsAfterItsLastEpisode() = runBlocking {
        val library = library()
        val playback = playback(library.archive)
        playback.select(newest, nextIn(listOf(newest, middle)))
        playback.awaitHistory()
        player.sound()
        playback.finish()
        assertEquals(middle, playback.episode)
        player.sound()
        playback.finish()
        assertEquals(middle, playback.episode)
        assertFalse(playback.active)
        assertFalse(playback.advancing)
    }

    @Test
    fun aFailedLookupStopsWithAMessage() = runBlocking {
        val library = library()
        val playback = playback(library.archive)
        playback.select(newest) { throw IllegalStateException("database closed") }
        playback.awaitHistory()
        player.sound()
        playback.finish()
        assertEquals(newest, playback.episode)
        assertFalse(playback.active)
        assertFalse(playback.advancing)
        assertEquals(Message.NextEpisodeFailed, playback.message)
    }

    @Test
    fun pausingDuringTheLookupKeepsTheEndedEpisode() = runBlocking {
        val library = library()
        val playback = playback(library.archive)
        val answer = CompletableDeferred<Episode?>()
        playback.select(newest) { answer.await() }
        playback.awaitHistory()
        player.sound()
        player.listener?.onEnded()
        assertTrue("de melding blijft staan zolang de volgende wordt opgezocht", playback.advancing)
        playback.pause()
        answer.complete(middle)
        playback.awaitAdvance()
        assertEquals(newest, playback.episode)
        assertFalse(playback.active)
        assertFalse(playback.advancing)
    }

    @Test
    fun aDownloadWithoutOtherDownloadsStops() = runBlocking {
        val library = library()
        val playback = playback(library.archive)
        // Zonder downloads is er na de eerste niets meer.
        playback.select(newest, library.nextDownload)
        playback.awaitHistory()
        player.sound()
        playback.finish()
        assertFalse(playback.active)
        assertEquals(newest, playback.episode)
    }
}
