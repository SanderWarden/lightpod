package nl.sandergrootendorst.lightpod

import android.content.SharedPreferences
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

/** Instellingen die alleen in het geheugen staan; genoeg voor de zoekregio. */
private class MemoryPreferences : SharedPreferences, SharedPreferences.Editor {
    private val values = mutableMapOf<String, Any?>()
    override fun getAll(): Map<String, *> = values.toMap()
    override fun getString(key: String, defValue: String?) = values[key] as String? ?: defValue
    override fun getStringSet(key: String, defValues: Set<String>?) = defValues
    override fun getInt(key: String, defValue: Int) = values[key] as Int? ?: defValue
    override fun getLong(key: String, defValue: Long) = values[key] as Long? ?: defValue
    override fun getFloat(key: String, defValue: Float) = values[key] as Float? ?: defValue
    override fun getBoolean(key: String, defValue: Boolean) = values[key] as Boolean? ?: defValue
    override fun contains(key: String) = key in values
    override fun edit(): SharedPreferences.Editor = this
    override fun registerOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener) {}
    override fun unregisterOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener) {}
    override fun putString(key: String, value: String?) = put { values[key] = value }
    override fun putStringSet(key: String, values: Set<String>?): SharedPreferences.Editor = this
    override fun putInt(key: String, value: Int) = put { values[key] = value }
    override fun putLong(key: String, value: Long) = put { values[key] = value }
    override fun putFloat(key: String, value: Float) = put { values[key] = value }
    override fun putBoolean(key: String, value: Boolean) = put { values[key] = value }
    override fun remove(key: String) = put { values.remove(key) }
    override fun clear() = put { values.clear() }
    override fun commit() = true
    private fun put(change: () -> Unit): SharedPreferences.Editor { change(); return this }
    override fun apply() {}
}

/** Het zoekveld op het tabblad Podcasts, zoals op iOS sinds 5185960. Met een verzonnen feed. */
class CatalogStateTest {
    private val feed = "https://podcast.example.com/feed.xml"

    private val preferences = MemoryPreferences()

    private fun state(): CatalogState {
        val library = Library(EpisodeArchive(JdbcSql()), CoroutineScope(Dispatchers.Unconfined), Fixtures.downloads(), io = Dispatchers.Default)
        runBlocking { library.loadIfNeeded() }
        return CatalogState(library, CoroutineScope(SupervisorJob() + Never), preferences)
    }

    @Test
    fun aChosenRegionIsRemembered() {
        state().selectRegion("BE")
        val again = state()
        assertEquals("BE", again.regionOverride)
        assertEquals("BE", again.country)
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
