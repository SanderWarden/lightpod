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

/** Een database die de playlist wel kan aanvullen, maar de volgorde niet kan opslaan (en ook niet leest wat er is). */
private class BrokenOrder(private val base: JdbcSql) : Sql by base {
    override fun execute(sql: String, args: List<String?>): Int {
        if (sql.startsWith("UPDATE collection_items")) throw IllegalStateException("disk full")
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

    @Test
    fun archiveStoresANewOrder() {
        val archive = EpisodeArchive(JdbcSql())
        for (item in listOf(first, second, third, fourth)) archive.insertItem(item, EpisodeArchive.Collection.Playlist)
        archive.saveQueue(listOf(third, first, fourth, second).map { it.id }, pick = null)
        assertEquals(listOf(third, first, fourth, second), archive.restoreCollections().second)
        // Wat daarna wordt toegevoegd, komt nog steeds achteraan.
        archive.removeItem(first.id, EpisodeArchive.Collection.Playlist)
        archive.insertItem(first, EpisodeArchive.Collection.Playlist)
        assertEquals(listOf(third, fourth, second, first), archive.restoreCollections().second)
    }

    @Test
    fun orderingThePlaylistLeavesTheDownloadsAlone() {
        val archive = EpisodeArchive(JdbcSql())
        // De plaatsnummers lopen door beide lijsten heen.
        archive.insertItem(first, EpisodeArchive.Collection.Playlist)
        archive.insertItem(fourth, EpisodeArchive.Collection.Downloads)
        archive.insertItem(second, EpisodeArchive.Collection.Playlist)
        archive.insertItem(first, EpisodeArchive.Collection.Downloads)
        archive.insertItem(third, EpisodeArchive.Collection.Playlist)
        archive.saveQueue(listOf(third, second, first).map { it.id }, pick = null)
        val (downloads, playlist) = archive.restoreCollections()
        assertEquals(listOf(third, second, first), playlist)
        assertEquals(listOf(first, fourth), downloads)
    }

    @Test
    fun orderingSkipsEpisodesThatAreNoLongerInThePlaylist() {
        val archive = EpisodeArchive(JdbcSql())
        for (item in listOf(first, second, third)) archive.insertItem(item, EpisodeArchive.Collection.Playlist)
        archive.removeItem(second.id, EpisodeArchive.Collection.Playlist)
        archive.saveQueue(listOf(third, second, fourth, first).map { it.id }, pick = null)
        assertEquals(listOf(third, first), archive.restoreCollections().second)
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
    fun aFailedSaveGoesBackToTheStoredPlaylistWithAMessage() = runBlocking {
        val library = library(EpisodeArchive(BrokenCollections(JdbcSql())))
        assertTrue(library.isLoaded)
        // Sinds iOS b29ff40 staat hij eerst meteen in beeld; na het mislukte bewaren weer de bewaarde playlist.
        library.togglePlaylist(first)
        assertTrue(library.playlist.isEmpty())
        assertTrue(library.playlistIDs.isEmpty())
        assertEquals(Message.PlaylistNotSaved, library.message)
    }

    @Test
    fun aNewOrderShowsAtOnceAndSurvivesARestart() = runBlocking {
        val file = File.createTempFile("lightpod", ".sqlite").apply { deleteOnExit() }
        JdbcSql(file).use { sql ->
            val before = library(EpisodeArchive(sql))
            before.add(first, second, third)
            before.reorderPlaylist(listOf(second, third, first))
            assertEquals(listOf(second, third, first), before.playlist)
            before.reorderPlaylist(listOf(third, second, first))
            before.flushQueueWrites()
            assertNull(before.message)
        }
        JdbcSql(file).use { sql ->
            assertEquals(listOf(third, second, first), library(EpisodeArchive(sql)).playlist)
        }
    }

    @Test
    fun aFailedOrderGoesBackToTheStoredOrderWithAMessage() = runBlocking {
        val library = library(EpisodeArchive(BrokenOrder(JdbcSql())))
        library.add(first, second, third)
        library.reorderPlaylist(listOf(third, first, second))
        library.flushQueueWrites()
        // Sinds iOS b29ff40 dezelfde melding als bij elke mislukte playlist.
        assertEquals(Message.PlaylistNotSaved, library.message)
        assertEquals(listOf(first, second, third), library.playlist)
    }

    @Test
    fun theSameOrderIsNotSavedAgain() = runBlocking {
        val library = library(EpisodeArchive(BrokenOrder(JdbcSql())))
        library.add(first, second)
        library.reorderPlaylist(listOf(first, second))
        library.flushQueueWrites()
        assertNull(library.message)
    }

    @Test
    fun removeFromPlaylistOnlyRemoves() = runBlocking {
        val library = library()
        library.add(first, second)
        library.removeFromPlaylist(first)
        assertEquals(listOf(second), library.playlist)
        // Nog een keer: hij komt er niet weer in.
        library.removeFromPlaylist(first)
        assertEquals(listOf(second), library.playlist)
        assertEquals(listOf(second), library.archive.restoreCollections().second)
    }

    @Test
    fun theNextEpisodeFollowsTheNewOrder() = runBlocking {
        val library = library()
        library.add(first, second, third)
        library.reorderPlaylist(listOf(first, third, second))
        library.flushQueueWrites()
        val playback = playback(library)
        playback.select(first, PlaybackSource.Playlist)
        playback.awaitHistory()
        player.sound()
        playback.finish()
        assertEquals(third, playback.episode)
        player.sound()
    }

    // Afspelen vanuit de playlist

    private val player = FakePlayer()

    private fun CoroutineScope.playback(library: Library) =
        Playback(library.archive, player, MemorySettings(), this, startingDelayMs = 50).also { it.attach(library) }

    private suspend fun Playback.finish() {
        player.listener?.onEnded()
        awaitHistory()
    }

    @Test
    fun theNextEpisodeStartsAfterTheEnd() = runBlocking {
        val library = library()
        library.add(first, second, third)
        library.archive.savePosition(12.0, third.url)
        val playback = playback(library)

        playback.select(second, PlaybackSource.Playlist)
        playback.awaitHistory()
        player.sound()
        player.position = 1_800_000
        playback.finish()

        assertEquals(third, playback.episode)
        assertTrue(playback.active)
        assertEquals(listOf(second.url to 0L, third.url to 0L), player.loads)
        assertEquals("verder op de opgeslagen plek", 12_000L, player.position)
        assertEquals("de afgelopen aflevering begint de volgende keer vooraan", 0.0, library.archive.position(second.url), 0.0)
        // Sinds iOS b29ff40 gaat een afgelopen aflevering uit de playlist.
        library.flushQueueWrites()
        assertEquals(listOf(first, third), library.playlist)
        assertEquals(listOf(first, third), library.archive.restoreCollections().second)
        player.sound()
    }

    @Test
    fun theWholePlaylistPlaysInOrderAndStopsAfterTheLast() = runBlocking {
        val library = library()
        library.add(first, second, third)
        val playback = playback(library)
        playback.select(first, PlaybackSource.Playlist)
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
        assertTrue("alle drie afgelopen, dus uit de playlist (sinds iOS b29ff40)", library.playlist.isEmpty())
    }

    @Test
    fun choosingWithoutAListDoesNotContinue() = runBlocking {
        val library = library()
        library.add(first, second)
        val playback = playback(library)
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
        val playback = playback(library)
        playback.select(first, PlaybackSource.Playlist)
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
        val playback = playback(library)
        playback.select(first, PlaybackSource.Playlist)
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
    fun removingThePlayingEpisodeGoesOnWithTheOneAfterIt() = runBlocking {
        // Sinds iOS b29ff40 (nextAfterRemoval): eerder stopte het afspelen dan aan het eind.
        val library = library()
        library.add(first, second, third)
        val playback = playback(library)
        playback.select(first, PlaybackSource.Playlist)
        playback.awaitHistory()
        player.sound()
        library.togglePlaylist(first)
        playback.finish()
        assertEquals(second, playback.episode)
        assertTrue(playback.active)
        player.sound()
    }

    @Test
    fun removingThePlayingEpisodeAndTheNextGoesOnAfterBoth() = runBlocking {
        val library = library()
        library.add(first, second, third)
        val playback = playback(library)
        playback.select(first, PlaybackSource.Playlist)
        playback.awaitHistory()
        player.sound()
        library.togglePlaylist(first)
        library.togglePlaylist(second)
        playback.finish()
        assertEquals(third, playback.episode)
        player.sound()
    }

    @Test
    fun removingTheLastPlayingEpisodeStopsAtTheEnd() = runBlocking {
        val library = library()
        library.add(first, second)
        val playback = playback(library)
        playback.select(second, PlaybackSource.Playlist)
        playback.awaitHistory()
        player.sound()
        library.togglePlaylist(second)
        playback.finish()
        assertFalse(playback.active)
        assertEquals(second, playback.episode)
    }

    @Test
    fun theNotificationStaysDuringTheHandover() = runBlocking {
        val library = library()
        library.add(first, second)
        val playback = playback(library)
        playback.select(first, PlaybackSource.Playlist)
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
        val playback = playback(library)
        playback.select(first, PlaybackSource.Playlist)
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
        val playback = playback(library)
        playback.select(first, PlaybackSource.Playlist)
        playback.awaitHistory()
        player.sound()
        playback.finish()
        player.listener?.onFailed()
        assertFalse(playback.advancing)
        assertEquals(Message.PlayFailed, playback.message)
        assertNull(library.message)
    }
}
