package nl.sandergrootendorst.lightpod

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** Een database die de playlist niet kan opslaan. */
private class BrokenCollections(private val base: JdbcSql) : Sql by base {
    override fun execute(sql: String, args: List<String?>): Int {
        if (sql.contains("collection_items")) throw IllegalStateException("disk full")
        return base.execute(sql, args)
    }
}

/** De playlist: volgorde, toevoegen/verwijderen, herstart en automatisch verder. Met verzonnen afleveringen. */
class PlaylistTest {
    private val episodes = (1..4).map { Fixtures.episode(it, published = it * Fixtures.DAY) }
    private val first = episodes[0]
    private val second = episodes[1]
    private val third = episodes[2]
    private val fourth = episodes[3]

    private fun library(archive: EpisodeArchive = EpisodeArchive(JdbcSql())): Library {
        val library = Library(archive, CoroutineScope(Dispatchers.Unconfined), Fixtures.downloads(), io = Dispatchers.Default)
        runBlocking { library.loadIfNeeded() }
        return library
    }

    private suspend fun Library.add(vararg items: Episode) = items.forEach { togglePlaylist(it) }

    // De database

    @Test
    fun archiveKeepsTheOrderOfAddingAndIgnoresDoubles() {
        val archive = EpisodeArchive(JdbcSql())
        assertEquals(1, archive.insertItem(third, EpisodeArchive.Collection.Playlist))
        assertEquals(1, archive.insertItem(first, EpisodeArchive.Collection.Playlist))
        assertEquals(0, archive.insertItem(third, EpisodeArchive.Collection.Playlist))
        assertEquals(1, archive.insertItem(second, EpisodeArchive.Collection.Playlist))
        assertEquals(listOf(third, first, second), archive.restoreCollections().second)
    }

    @Test
    fun archiveRemovesOnlyFromTheGivenList() {
        val archive = EpisodeArchive(JdbcSql())
        archive.insertItem(first, EpisodeArchive.Collection.Playlist)
        archive.insertItem(first, EpisodeArchive.Collection.Downloads)
        archive.insertItem(second, EpisodeArchive.Collection.Downloads)
        assertEquals(1, archive.removeItem(first.id, EpisodeArchive.Collection.Playlist))
        assertEquals(0, archive.removeItem(first.id, EpisodeArchive.Collection.Playlist))
        val (downloads, playlist) = archive.restoreCollections()
        assertTrue(playlist.isEmpty())
        assertEquals("downloads: nieuwste eerst", listOf(second, first), downloads)
    }

    @Test
    fun aRemovedEpisodeComesBackAtTheEnd() {
        val archive = EpisodeArchive(JdbcSql())
        for (item in listOf(first, second, third)) archive.insertItem(item, EpisodeArchive.Collection.Playlist)
        archive.removeItem(first.id, EpisodeArchive.Collection.Playlist)
        archive.insertItem(first, EpisodeArchive.Collection.Playlist)
        assertEquals(listOf(second, third, first), archive.restoreCollections().second)
    }

    // De bibliotheek

    @Test
    fun theButtonAddsAndRemoves() = runBlocking {
        val library = library()
        library.add(second, first, third)
        assertEquals(listOf(second, first, third), library.playlist)
        assertEquals(setOf(first.id, second.id, third.id), library.playlistIDs)
        library.togglePlaylist(first)
        assertEquals(listOf(second, third), library.playlist)
        assertFalse(first.id in library.playlistIDs)
        assertEquals(listOf(second, third), library.archive.restoreCollections().second)
    }

    @Test
    fun thePlaylistSurvivesARestart() = runBlocking {
        val file = File.createTempFile("lightpod", ".sqlite").apply { deleteOnExit() }
        JdbcSql(file).use { sql ->
            val before = library(EpisodeArchive(sql))
            before.add(third, first, second)
            before.togglePlaylist(first)
        }
        JdbcSql(file).use { sql ->
            val after = library(EpisodeArchive(sql))
            assertEquals(listOf(third, second), after.playlist)
            assertEquals(setOf(third.id, second.id), after.playlistIDs)
        }
    }

    @Test
    fun aFailedSaveLeavesThePlaylistAsItWasWithAMessage() = runBlocking {
        val library = library(EpisodeArchive(BrokenCollections(JdbcSql())))
        assertTrue(library.isLoaded)
        library.togglePlaylist(first)
        assertTrue(library.playlist.isEmpty())
        assertTrue(library.playlistIDs.isEmpty())
        assertEquals(Message.PlaylistNotSaved, library.message)
    }

    // Afspelen vanuit de playlist

    private val player = FakePlayer()

    private fun CoroutineScope.playback(archive: EpisodeArchive) =
        Playback(archive, player, MemorySettings(), this, startingDelayMs = 50)

    private suspend fun Playback.finish() {
        player.listener?.onEnded()
        awaitHistory()
    }

    @Test
    fun theNextEpisodeStartsAfterTheEnd() = runBlocking {
        val library = library()
        library.add(first, second, third)
        library.archive.savePosition(12.0, third.url)
        val playback = playback(library.archive)

        playback.playFromPlaylist(second, library)
        playback.awaitHistory()
        player.sound()
        player.position = 1_800_000
        playback.finish()

        assertEquals(third, playback.episode)
        assertTrue(playback.active)
        assertEquals("verder op de opgeslagen plek", listOf(second.url to 0L, third.url to 12_000L), player.loads)
        assertEquals("de afgelopen aflevering begint de volgende keer vooraan", 0.0, library.archive.position(second.url), 0.0)
        player.sound()
    }

    @Test
    fun theWholePlaylistPlaysInOrderAndStopsAfterTheLast() = runBlocking {
        val library = library()
        library.add(first, second, third)
        val playback = playback(library.archive)
        playback.playFromPlaylist(first, library)
        playback.awaitHistory()
        player.sound()
        playback.finish()
        player.sound()
        playback.finish()
        player.sound()
        assertEquals(third, playback.episode)
        playback.finish()
        assertEquals(third, playback.episode)
        assertFalse(playback.active)
        assertFalse(player.loaded)
        assertEquals(listOf(first.url, second.url, third.url), player.loads.map { it.first })
    }

    @Test
    fun choosingWithoutAListDoesNotContinue() = runBlocking {
        val library = library()
        library.add(first, second)
        val playback = playback(library.archive)
        playback.select(first)
        playback.awaitHistory()
        player.sound()
        playback.finish()
        assertFalse(playback.active)
        assertEquals(first, playback.episode)
        assertEquals(1, player.loads.size)
    }

    @Test
    fun choosingSomethingElseLaterStopsTheAutomaticNext() = runBlocking {
        val library = library()
        library.add(first, second)
        val playback = playback(library.archive)
        playback.playFromPlaylist(first, library)
        playback.awaitHistory()
        player.sound()
        playback.select(third)
        playback.awaitHistory()
        player.sound()
        playback.finish()
        assertFalse(playback.active)
        assertEquals(third, playback.episode)
    }

    @Test
    fun theOrderAtTheEndCounts() = runBlocking {
        val library = library()
        library.add(first, second)
        val playback = playback(library.archive)
        playback.playFromPlaylist(first, library)
        playback.awaitHistory()
        player.sound()
        // Tijdens het luisteren: de tweede eruit, een vierde erbij.
        library.togglePlaylist(second)
        library.togglePlaylist(fourth)
        playback.finish()
        assertEquals(fourth, playback.episode)
        assertTrue(playback.active)
        player.sound()
    }

    @Test
    fun removingThePlayingEpisodeFromThePlaylistStopsAtTheEnd() = runBlocking {
        val library = library()
        library.add(first, second)
        val playback = playback(library.archive)
        playback.playFromPlaylist(first, library)
        playback.awaitHistory()
        player.sound()
        library.togglePlaylist(first)
        playback.finish()
        assertFalse(playback.active)
        assertEquals(first, playback.episode)
    }

    @Test
    fun theNotificationStaysDuringTheHandover() = runBlocking {
        val library = library()
        library.add(first, second)
        val playback = playback(library.archive)
        playback.playFromPlaylist(first, library)
        playback.awaitHistory()
        player.sound()
        assertTrue("er komt nog een volgende", playback.continuesAfterEnd)
        assertFalse(playback.advancing)
        playback.finish()
        assertTrue("tussen het einde en het geluid van de volgende", playback.advancing)
        assertTrue(player.advancingChanges > 0)
        player.sound()
        assertFalse(playback.advancing)
        // De laatste: of er nog iets komt, blijkt pas aan het eind. Dan laat de melding meteen los.
        playback.finish()
        assertFalse(playback.advancing)
        assertFalse(playback.active)
        assertFalse(playback.continuesAfterEnd)
    }

    @Test
    fun pausingDuringTheHandoverLetsTheNotificationGo() = runBlocking {
        val library = library()
        library.add(first, second)
        val playback = playback(library.archive)
        playback.playFromPlaylist(first, library)
        playback.awaitHistory()
        player.sound()
        playback.finish()
        assertTrue(playback.advancing)
        playback.pause()
        assertFalse(playback.advancing)
        assertFalse(playback.active)
        assertEquals(second, playback.episode)
    }

    @Test
    fun aFailingNextEpisodeLetsTheNotificationGo() = runBlocking {
        val library = library()
        library.add(first, second)
        val playback = playback(library.archive)
        playback.playFromPlaylist(first, library)
        playback.awaitHistory()
        player.sound()
        playback.finish()
        player.listener?.onFailed()
        assertFalse(playback.advancing)
        assertEquals(Message.PlayFailed, playback.message)
        assertNull(library.message)
    }
}
