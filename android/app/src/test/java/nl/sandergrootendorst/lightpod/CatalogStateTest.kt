package nl.sandergrootendorst.lightpod

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.runBlocking
import nl.sandergrootendorst.lightpod.ui.CatalogState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.coroutines.CoroutineContext

/** Voert niets uit: zoeken en feeds ophalen beginnen wel, maar gaan in deze tests nooit het internet op. */
private object Never : CoroutineDispatcher() {
    override fun dispatch(context: CoroutineContext, block: Runnable) {}
}

/** Het zoekveld op het tabblad Podcasts, zoals op iOS sinds 5185960. Met een verzonnen feed. */
class CatalogStateTest {
    private val feed = "https://podcast.example.com/feed.xml"

    private fun state(): CatalogState {
        val library = Library(EpisodeArchive(JdbcSql()), CoroutineScope(Dispatchers.Unconfined), Fixtures.downloads(), io = Dispatchers.Default)
        runBlocking { library.loadIfNeeded() }
        return CatalogState(library, CoroutineScope(SupervisorJob() + Never))
    }

    @Test
    fun typingClosesThePodcastPage() {
        val state = state()
        state.open(feed, "Test Cast")
        assertEquals("Test Cast", state.feedTitle)
        assertEquals(feed, state.feedURL)
        assertTrue(state.loading)

        state.editQuery("n")
        assertEquals("n", state.query)
        assertNull(state.feedTitle)
        assertNull(state.feedURL)
        assertFalse(state.loading)
        assertNull(state.message)
        assertTrue(state.shows.isEmpty())
    }

    @Test
    fun theSameTextChangesNothing() {
        val state = state()
        state.editQuery("news")
        state.open(feed, "Test Cast")
        state.editQuery("news")
        assertEquals("Test Cast", state.feedTitle)
        assertEquals(feed, state.feedURL)
        assertTrue(state.loading)
    }

    @Test
    fun clearingEmptiesTheFieldAndClosesThePodcastPage() {
        val state = state()
        state.editQuery("news")
        state.open(feed, "Test Cast")
        state.editQuery("")
        assertEquals("", state.query)
        assertNull(state.feedTitle)
        assertFalse(state.loading)
    }

    @Test
    fun searchingFromAPodcastPageGoesBackToTheResults() {
        val state = state()
        state.editQuery("news")
        state.open(feed, "Test Cast")
        state.search()
        assertNull(state.feedTitle)
        assertNull(state.feedURL)
        // De nieuwe zoekopdracht loopt.
        assertTrue(state.loading)
    }

    @Test
    fun aPastedLinkOpensThatFeed() {
        val state = state()
        state.open(feed, "Test Cast")
        state.editQuery("https://other.example.com/rss.xml")
        state.search()
        assertEquals("https://other.example.com/rss.xml", state.feedURL)
        assertEquals("Episodes", state.feedTitle)
    }
}
