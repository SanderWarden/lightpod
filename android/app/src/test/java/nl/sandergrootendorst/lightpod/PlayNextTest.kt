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

/** Een database die een luisterpositie niet kan bewaren. */
private class UnsavedPositions(private val base: JdbcSql) : Sql by base {
    override fun execute(sql: String, args: List<String?>): Int {
        if (sql.contains("INTO history(audio,position)")) throw IllegalStateException("disk full")
        return base.execute(sql, args)
    }
}

/** Een database waarvan de playlist na een mislukt bewaren ook niet meer te lezen is. */
private class LostPlaylist(private val base: JdbcSql) : Sql by base {
    var failing = false

    override fun execute(sql: String, args: List<String?>): Int {
        if (failing && sql.contains("next_pick")) throw IllegalStateException("disk full")
        return base.execute(sql, args)
    }

    override fun <T> query(sql: String, args: List<String>, read: (SqlRow) -> T): List<T> {
        if (failing && sql.contains("collection_items")) throw IllegalStateException("disk I/O error")
        return base.query(sql, args, read)
    }
}

/**
 * Sinds iOS b29ff40 (build 24): "Play next", een afgelopen aflevering uit de playlist, en de bewaarde plek in
 * de lijsten. Naar Tests/QueueRegression.swift op iOS, met verzonnen afleveringen.
 */
class PlayNextTest {
    private val episodes = (1..4).map { Fixtures.episode(it, published = it * Fixtures.DAY) }
    private val a = episodes[0]
    private val b = episodes[1]
    private val c = episodes[2]
    private val d = episodes[3]
    private val player = FakePlayer()

    private fun library(archive: EpisodeArchive = EpisodeArchive(JdbcSql())): Library {
        val library = Library(archive, CoroutineScope(Dispatchers.Unconfined), Fixtures.downloads(), io = Dispatchers.Default)
        runBlocking { library.loadIfNeeded() }
        return library
    }

    private suspend fun Library.add(vararg items: Episode) = items.forEach { togglePlaylist(it) }

    private fun CoroutineScope.playback(library: Library) =
        Playback(library.archive, player, MemorySettings(), this, startingDelayMs = 50).also { it.attach(library) }

    private suspend fun Playback.start(episode: Episode, from: PlaybackSource?) {
        select(episode, from)
        awaitHistory()
        player.sound()
    }

    private suspend fun Playback.finish() {
        player.listener?.onEnded()
        awaitHistory()
        awaitAdvance()
    }

    // De database

    @Test
    fun theArchiveKeepsOnePlayNext() {
        val archive = EpisodeArchive(JdbcSql())
        assertNull(archive.nextPick())
        archive.saveQueue(listOf(a.id), EpisodeArchive.NextPick(a.id, 3), adding = a)
        assertEquals(EpisodeArchive.NextPick(a.id, 3), archive.nextPick())
        archive.saveQueue(listOf(a.id, b.id), EpisodeArchive.NextPick(b.id, null), adding = b)
        assertEquals(EpisodeArchive.NextPick(b.id, null), archive.nextPick())
        assertEquals(listOf(a, b), archive.restoreCollections().second)
        archive.saveQueue(listOf(b.id), pick = null, removing = a.id)
        assertNull(archive.nextPick())
        assertEquals(listOf(b), archive.restoreCollections().second)
    }

    // De playlist (zoals QueueRegression.swift)

    @Test
    fun playNextCancelReorderAndRestart() = runBlocking {
        val file = File.createTempFile("lightpod", ".sqlite").apply { deleteOnExit() }
        JdbcSql(file).use { sql ->
            val library = library(EpisodeArchive(sql))
            library.add(a, b, c)
            library.prioritize(c, a.id)
            assertEquals(listOf(a, c, b), library.playlist)
            assertEquals(c.id, library.nextPick?.id)
            // "Cancel play next": terug naar zijn plek.
            library.clearPick(restoreOrder = true)
            assertEquals(listOf(a, b, c), library.playlist)
            assertNull(library.nextPick)
            // Na slepen in Edit wordt de aflevering na wat er speelt de "Play next".
            library.prioritize(c, a.id)
            library.reorderPlaylist(listOf(a, b, c), a.id)
            library.flushQueueWrites()
            assertEquals(EpisodeArchive.NextPick(b.id, null), library.nextPick)
            assertNull(library.message)
        }
        JdbcSql(file).use { sql ->
            val reopened = library(EpisodeArchive(sql))
            assertEquals(listOf(a, b, c), reopened.playlist)
            assertEquals(EpisodeArchive.NextPick(b.id, null), reopened.nextPick)
        }
    }

    @Test
    fun playNextAddsAnEpisodeThatWasNotInThePlaylist() = runBlocking {
        val library = library()
        library.add(a, b)
        // Er speelt niets uit de playlist: vooraan.
        library.prioritize(c, null)
        assertEquals(listOf(c, a, b), library.playlist)
        assertTrue(c.id in library.playlistIDs)
        library.flushQueueWrites()
        assertEquals(listOf(c, a, b), library.archive.restoreCollections().second)
        // Na "Cancel play next" staat hij achteraan, alsof hij gewoon toegevoegd was.
        library.clearPick(restoreOrder = true)
        library.flushQueueWrites()
        assertEquals(listOf(a, b, c), library.playlist)
        assertEquals(listOf(a, b, c), library.archive.restoreCollections().second)
        assertNull(library.archive.nextPick())
    }

    @Test
    fun aNewPlayNextPutsTheEarlierOneBack() = runBlocking {
        val library = library()
        library.add(a, b, c, d)
        library.prioritize(d, a.id)
        assertEquals(listOf(a, d, b, c), library.playlist)
        library.prioritize(c, a.id)
        assertEquals(listOf(a, c, b, d), library.playlist)
        assertEquals(EpisodeArchive.NextPick(c.id, 2), library.nextPick)
        // Dezelfde nog eens: er verandert niets.
        library.prioritize(c, a.id)
        assertEquals(listOf(a, c, b, d), library.playlist)
    }

    @Test
    fun removingAnEarlierEpisodeMovesTheOriginalPlace() = runBlocking {
        val library = library()
        library.add(a, b, c, d)
        library.prioritize(d, null)
        assertEquals(listOf(d, a, b, c), library.playlist)
        assertEquals(EpisodeArchive.NextPick(d.id, 3), library.nextPick)
        library.removeFromPlaylist(a)
        assertEquals(EpisodeArchive.NextPick(d.id, 2), library.nextPick)
        library.clearPick(restoreOrder = true)
        assertEquals(listOf(b, c, d), library.playlist)
    }

    @Test
    fun removingThePlayNextCancelsIt() = runBlocking {
        val library = library()
        library.add(a, b, c)
        library.prioritize(c, null)
        library.removeFromPlaylist(c)
        library.flushQueueWrites()
        assertNull(library.nextPick)
        assertEquals(listOf(a, b), library.playlist)
        assertNull(library.archive.nextPick())
    }

    @Test
    fun aFailedSaveGoesBackToWhatIsStored() = runBlocking {
        val sql = LostPlaylist(JdbcSql())
        val library = library(EpisodeArchive(sql))
        library.add(a, b)
        sql.failing = true
        library.prioritize(b, null)
        // Bewaren lukte niet, en de bewaarde playlist lezen ook niet: de melding, en de playlist zoals hij in beeld staat.
        assertEquals(Message.PlaylistNotReloaded, library.message)
        sql.failing = false
        // Bij de volgende wijziging wordt eerst de bewaarde playlist weer gelezen, zonder iets te bewaren.
        library.clearPick(restoreOrder = true)
        library.flushQueueWrites()
        assertEquals(listOf(a, b), library.playlist)
        assertNull(library.nextPick)
        // Daarna wordt er weer gewoon bewaard.
        library.add(c)
        library.flushQueueWrites()
        assertEquals(listOf(a, b, c), library.archive.restoreCollections().second)
    }

    // Afspelen

    @Test
    fun playNextGoesRightAfterTheCurrentEpisodeInThePlaylist() = runBlocking {
        val library = library()
        library.add(a, b, c, d)
        val playback = playback(library)
        playback.start(a, PlaybackSource.Playlist)
        // Niet bij wat er nu speelt.
        playback.playNext(a)
        assertNull(library.nextPick)
        playback.playNext(d)
        assertEquals(listOf(a, d, b, c), library.playlist)
        assertEquals(d.id, playback.queuedNextID)
        assertEquals(d, playback.upcomingEpisode())
        playback.finish()
        assertEquals(d, playback.episode)
        assertNull("de Play next speelt nu", library.nextPick)
        library.flushQueueWrites()
        assertEquals(listOf(d, b, c), library.playlist)
        player.sound()
        playback.finish()
        assertEquals(b, playback.episode)
        player.sound()
    }

    @Test
    fun playNextAlsoFollowsAnotherList() = runBlocking {
        val library = library()
        library.add(a, b)
        val playback = playback(library)
        // Uit Downloads (zonder downloads): zonder Play next zou het hierna stoppen.
        playback.start(c, PlaybackSource.Downloads)
        playback.playNext(b)
        assertEquals(listOf(b, a), library.playlist)
        assertEquals(b, playback.upcomingEpisode())
        playback.finish()
        assertEquals(b, playback.episode)
        assertEquals(PlaybackSource.Playlist, playback.source)
        assertTrue(playback.active)
        assertEquals("hij blijft waar hij staat", listOf(b, a), library.playlist)
        player.sound()
        playback.finish()
        assertEquals("daarna verder in de playlist", a, playback.episode)
        player.sound()
    }

    @Test
    fun choosingThePlayNextYourselfCancelsIt() = runBlocking {
        val library = library()
        library.add(a, b, c)
        library.prioritize(c, null)
        val playback = playback(library)
        playback.start(c, PlaybackSource.Recent)
        assertNull(library.nextPick)
        assertEquals(listOf(c, a, b), library.playlist)
        playback.pause()
    }

    @Test
    fun aFinishedEpisodeLeavesThePlaylistFromAnyList() = runBlocking {
        val library = library()
        library.add(a, b)
        val playback = playback(library)
        playback.start(a, null)
        playback.finish()
        library.flushQueueWrites()
        assertEquals(listOf(b), library.playlist)
        assertEquals(listOf(b), library.archive.restoreCollections().second)
        assertFalse(playback.active)
    }

    @Test
    fun sleepAtTheEndRemovesTheEpisodeAndStops() = runBlocking {
        val library = library()
        library.add(a, b, c)
        val playback = playback(library)
        playback.start(b, PlaybackSource.Playlist)
        playback.stopAtEpisodeEnd()
        playback.finish()
        library.flushQueueWrites()
        assertFalse(b.id in library.playlistIDs)
        assertFalse(playback.active)
        assertEquals(b, playback.episode)
        assertFalse(player.loaded)
    }

    @Test
    fun upNextIsTheNextInTheList() = runBlocking {
        val library = library()
        library.add(a, b)
        val playback = playback(library)
        playback.start(a, PlaybackSource.Playlist)
        assertEquals(b, playback.upcomingEpisode())
        playback.start(b, PlaybackSource.Playlist)
        assertNull(playback.upcomingEpisode())
        playback.pause()
    }

    // De bewaarde plek in de lijsten

    @Test
    fun theArchiveGivesOnlyPositionsAfterTheStart() {
        val archive = EpisodeArchive(JdbcSql())
        archive.savePosition(90.5, a.url)
        archive.savePosition(0.0, b.url)
        assertEquals(mapOf(a.url to 90.5), archive.resumePositions(listOf(a.url, b.url, c.url)))
        assertEquals(emptyMap<String, Double>(), archive.resumePositions(emptyList()))
    }

    @Test
    fun rowsLookUpTheirPositionTogether() = runBlocking {
        val library = library()
        library.archive.savePosition(150.0, a.url)
        val playback = playback(library)
        playback.requestPosition(a.id)
        playback.requestPosition(b.id)
        playback.awaitPositions()
        assertEquals(mapOf(a.id to 150_000L, b.id to 0L), playback.resumePositions)
    }

    @Test
    fun aSeekIsKeptWhenSwitchingAndBack() = runBlocking {
        val library = library()
        library.add(a, b)
        val playback = playback(library)
        player.duration = 600_000
        playback.start(a, PlaybackSource.Playlist)
        assertTrue(playback.canScrub)
        playback.scrub(12_000)
        playback.start(b, PlaybackSource.Playlist)
        assertEquals(b, playback.episode)
        assertTrue(player.position < 5_000)
        assertEquals(12_000L, playback.resumePositions[a.id])
        playback.start(a, PlaybackSource.Playlist)
        assertEquals(a.url to 12_000L, player.loads.last())
        assertEquals(12_000L, player.position)
        playback.pause()
    }

    @Test
    fun aPositionThatWasNotSavedIsNotShown() = runBlocking {
        val library = library(EpisodeArchive(UnsavedPositions(JdbcSql())))
        val playback = playback(library)
        playback.start(a, null)
        player.position = 60_000
        playback.pause()
        playback.awaitHistory()
        assertNull(playback.resumePositions[a.id])
        assertEquals(Message.HistoryNotSaved, playback.message)
    }
}
