package nl.sandergrootendorst.lightpod

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import nl.sandergrootendorst.lightpod.Fixtures.DAY
import nl.sandergrootendorst.lightpod.Fixtures.FEED
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.concurrent.CountDownLatch

/** Een database die de volgende aflevering van een feed niet kan lezen, of daar op wacht. */
private class SlowFeed(private val base: JdbcSql) : Sql by base {
    @Volatile var broken = false
    @Volatile var gate: CountDownLatch? = null

    override fun <T> query(sql: String, args: List<String>, read: (SqlRow) -> T): List<T> {
        if (sql.startsWith("SELECT payload FROM episodes WHERE feed=?")) {
            if (broken) throw IllegalStateException("database closed")
            gate?.await()
        }
        return base.query(sql, args, read)
    }
}

/**
 * Na afloop verder in de lijst waaruit je koos (iOS b6ced42), ook na een herstart (iOS 50d7d2f):
 * Recent Episodes, een podcastpagina, Downloads of de playlist. Met verzonnen afleveringen.
 */
class ContinuePlaybackTest {
    @get:Rule val folder = TemporaryFolder()

    private val now = System.currentTimeMillis()
    private val newest = Fixtures.episode(1, published = now - DAY)
    private val middle = Fixtures.episode(2, published = now - 2 * DAY)
    private val oldest = Fixtures.episode(3, published = now - 3 * DAY)
    private val player = FakePlayer()
    private val settings = MemorySettings()

    private fun library(archive: EpisodeArchive = EpisodeArchive(JdbcSql())): Library {
        val library = Library(archive, CoroutineScope(Dispatchers.Unconfined), Fixtures.downloads(), io = Dispatchers.Default)
        runBlocking { library.loadIfNeeded() }
        return library
    }

    /** Een Playback zoals bij het starten van de app: met de bewaarde instellingen en de bibliotheek erbij. */
    private fun CoroutineScope.playback(library: Library, queues: File? = null) =
        Playback(library.archive, player, settings, this, startingDelayMs = 50, queues = queues).also { it.attach(library) }

    // Afleveringen uit het archief hebben een firstSeen erbij; vergelijk daarom op de audiolink.

    /** Kiest een aflevering en laat hem klinken. */
    private suspend fun Playback.start(episode: Episode, from: PlaybackSource?) {
        select(episode, from)
        awaitHistory()
        player.sound()
    }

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
        val playback = playback(library)

        playback.start(newest, PlaybackSource.Recent)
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
        val playback = playback(library)

        // Op de pagina staat alleen de nieuwste; het archief weet wat erna komt.
        playback.start(newest, PlaybackSource.Feed(FEED))
        playback.finish()
        assertEquals(middle.url, playback.episode?.url)
        assertTrue(playback.active)
    }

    @Test
    fun anUnfollowedPodcastStopsAfterItsLastShownEpisode() = runBlocking {
        val playback = playback(library())
        playback.selectPreview(newest, listOf(newest, middle))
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
        val sql = SlowFeed(JdbcSql())
        val library = library(EpisodeArchive(sql))
        library.archive.setFollowed(true, FollowedPodcast("Test Cast", FEED, listOf(newest, middle)))
        val playback = playback(library)
        playback.start(newest, PlaybackSource.Feed(FEED))
        sql.broken = true
        playback.finish()
        assertEquals(newest.url, playback.episode?.url)
        assertFalse(playback.active)
        assertFalse(playback.advancing)
        assertEquals(Message.NextEpisodeFailed, playback.message)
    }

    @Test
    fun pausingDuringTheLookupKeepsTheEndedEpisode() = runBlocking {
        val sql = SlowFeed(JdbcSql())
        val library = library(EpisodeArchive(sql))
        library.archive.setFollowed(true, FollowedPodcast("Test Cast", FEED, listOf(newest, middle)))
        val playback = playback(library)
        playback.start(newest, PlaybackSource.Feed(FEED))
        val gate = CountDownLatch(1)
        sql.gate = gate
        player.listener?.onEnded()
        assertTrue("de melding blijft staan zolang de volgende wordt opgezocht", playback.advancing)
        playback.pause()
        gate.countDown()
        playback.awaitAdvance()
        playback.awaitHistory()
        assertEquals(newest.url, playback.episode?.url)
        assertFalse(playback.active)
        assertFalse(playback.advancing)
    }

    @Test
    fun aDownloadWithoutOtherDownloadsStops() = runBlocking {
        val playback = playback(library())
        // Zonder downloads is er na de eerste niets meer.
        playback.start(newest, PlaybackSource.Downloads)
        playback.finish()
        assertFalse(playback.active)
        assertEquals(newest, playback.episode)
    }

    // Na een herstart (sinds iOS 50d7d2f)

    @Test
    fun thePlaylistGoesOnAfterARestart() = runBlocking {
        val library = library()
        library.togglePlaylist(newest)
        library.togglePlaylist(middle)
        val before = playback(library)
        before.start(newest, PlaybackSource.Playlist)
        before.pause()
        before.awaitHistory()

        // De app is gestopt en weer gestart: verder vanuit de minispeler.
        val after = playback(library)
        assertEquals(newest, after.episode)
        after.play()
        after.awaitHistory()
        player.sound()
        after.finish()
        assertEquals(middle, after.episode)
        assertTrue(after.active)
    }

    // Uit het iOS-meetprotocol (PLAYBACK-MEASUREMENTS.md, "Playback recovery"): de middelste aflevering,
    // pauze, de app helemaal afsluiten, verder via de minispeler. Daarna komt de volgende in de lijst zoals
    // die dan is. "Herstart" is hier: een nieuwe bibliotheek en een nieuwe Playback over dezelfde opslag.

    /**
     * Kiest [episode] uit [from], pauzeert na 30 seconden, wacht tot alles bewaard is en sluit de app
     * helemaal af: daarna is de speler leeg.
     */
    private suspend fun Playback.startPauseAndQuit(episode: Episode, from: PlaybackSource) {
        start(episode, from)
        player.position = 30_000
        pause()
        awaitHistory()
        awaitQueue()
        player.unload()
    }

    @Test
    fun theMiddleOfThePlaylistGoesOnInTheCurrentOrderAfterARestart() = runBlocking {
        val archive = EpisodeArchive(JdbcSql())
        val first = library(archive)
        for (episode in listOf(newest, middle, oldest)) first.togglePlaylist(episode)
        playback(first).startPauseAndQuit(middle, PlaybackSource.Playlist)

        // De app opnieuw starten: alles opnieuw geladen uit dezelfde opslag en de bewaarde instellingen.
        val library = library(archive)
        val after = playback(library)
        assertEquals(listOf(newest.url, middle.url, oldest.url), library.playlist.map { it.url })
        assertEquals(middle.url, after.episode?.url)
        // Na de herstart in Edit omgezet: de oudste vooraan, de nieuwste achteraan.
        val byUrl = library.playlist.associateBy { it.url }
        library.reorderPlaylist(listOf(oldest, middle, newest).map { byUrl.getValue(it.url) })
        library.awaitPlaylistOrder()

        after.play()
        after.awaitHistory()
        assertEquals(middle.url, player.loads.last().first)
        assertEquals("verder op de plek van de pauze", 30_000L, player.position)
        player.sound()
        after.finish()
        assertEquals("de volgende in de huidige volgorde", newest.url, after.episode?.url)
        assertTrue(after.active)
    }

    @Test
    fun recentEpisodesGoOnAfterARestart() = runBlocking {
        val archive = EpisodeArchive(JdbcSql())
        archive.setFollowed(true, FollowedPodcast("Test Cast", FEED, listOf(newest, middle, oldest)))
        playback(library(archive)).startPauseAndQuit(middle, PlaybackSource.Recent)

        val after = playback(library(archive))
        after.play()
        after.awaitHistory()
        player.sound()
        after.finish()
        assertEquals(oldest.url, after.episode?.url)
        assertTrue(after.active)
    }

    @Test
    fun aFollowedPodcastGoesOnAfterARestart() = runBlocking {
        val archive = EpisodeArchive(JdbcSql())
        archive.setFollowed(true, FollowedPodcast("Test Cast", FEED, listOf(newest, middle, oldest)))
        playback(library(archive)).startPauseAndQuit(middle, PlaybackSource.Feed(FEED))

        val after = playback(library(archive))
        after.play()
        after.awaitHistory()
        player.sound()
        after.finish()
        assertEquals(oldest.url, after.episode?.url)
        assertTrue(after.active)
    }

    @Test
    fun anUnfollowedPodcastGoesOnAfterARestartFromItsFile() = runBlocking {
        val queues = folder.newFolder()
        val library = library()
        val before = playback(library, queues)
        before.selectPreview(newest, listOf(newest, middle))
        before.awaitQueue()
        assertEquals(1, queues.listFiles()?.size)
        before.pause()
        before.awaitHistory()

        val after = playback(library, queues)
        after.play()
        after.awaitHistory()
        player.sound()
        after.finish()
        assertEquals(middle, after.episode)
    }

    @Test
    fun theSameUnfollowedListKeepsItsFile() = runBlocking {
        // Sinds iOS f81db92: dezelfde lijst houdt zijn bestand, zonder het opnieuw te schrijven.
        val queues = folder.newFolder()
        val playback = playback(library(), queues)
        playback.selectPreview(newest, listOf(newest, middle))
        playback.awaitQueue()
        val file = queues.listFiles()!!.single()
        assertTrue(file.setLastModified(1_000))
        playback.selectPreview(middle, listOf(newest, middle))
        playback.awaitQueue()
        assertEquals(listOf(file), queues.listFiles()?.toList())
        assertEquals("niet opnieuw geschreven", 1_000L, file.lastModified())
        assertEquals(middle, playback.episode)

        // Een andere lijst krijgt een nieuw bestand, en het oude gaat weg.
        playback.selectPreview(newest, listOf(newest))
        playback.awaitQueue()
        assertNotEquals(file.name, queues.listFiles()!!.single().name)
        playback.awaitHistory()
        playback.pause()
    }

    @Test
    fun aMissingShowQueueStopsWithAMessage() = runBlocking {
        settings.session = JSONObject()
            .put("episode", JSONObject(newest.toJson()))
            .put("source", PlaybackSource.Preview("gone").toJson())
            .toString()
        val playback = playback(library(), folder.newFolder())
        assertEquals(newest, playback.episode)
        playback.play()
        playback.awaitHistory()
        player.sound()
        playback.finish()
        assertEquals(newest, playback.episode)
        assertFalse(playback.active)
        assertEquals(Message.NextEpisodeFailed, playback.message)
    }

    // Sinds iOS babe014: eerst starten, daarna bewaren; de keuze pas als de lijst er staat.

    @Test
    fun playbackStartsBeforeTheChoiceIsSaved() = runBlocking {
        val queues = folder.newFolder()
        val playback = playback(library(), queues)
        playback.selectPreview(newest, listOf(newest, middle))
        assertTrue("speelt meteen", playback.active)
        assertNull("nog niet bewaard", settings.session)
        assertEquals(0, queues.listFiles()?.size)
        playback.awaitQueue()
        assertEquals(1, queues.listFiles()?.size)
        assertNotNull(settings.session)
        playback.awaitHistory()
        playback.pause()
    }

    @Test
    fun aShowQueueThatCannotBeSavedKeepsTheEarlierChoice() = runBlocking {
        val missing = File(folder.root, "missing")
        val playback = playback(library(), missing)
        playback.select(oldest, PlaybackSource.Recent)
        playback.awaitQueue()
        val earlier = settings.session
        playback.selectPreview(newest, listOf(newest, middle))
        playback.awaitQueue()
        assertEquals("de keuze zonder lijst wordt niet bewaard", earlier, settings.session)
        assertEquals(Message.QueueNotSaved, playback.message)
        assertTrue("het afspelen gaat gewoon door", playback.active)
        playback.awaitHistory()
        playback.pause()
    }

    @Test
    fun aFailedSaveIsNotReportedAfterAnotherChoice() = runBlocking {
        val missing = File(folder.root, "missing")
        val playback = playback(library(), missing)
        playback.selectPreview(newest, listOf(newest, middle))
        playback.select(middle, PlaybackSource.Recent)
        playback.awaitQueue()
        assertNull(playback.message)
        assertEquals(PlaybackSource.Recent, PlaybackSource.fromJson(JSONObject(settings.session!!).getJSONObject("source")))
        playback.awaitHistory()
        playback.pause()
    }

    @Test
    fun choosingFromAnotherListRemovesTheShowQueue() = runBlocking {
        val queues = folder.newFolder()
        val playback = playback(library(), queues)
        playback.selectPreview(newest, listOf(newest, middle))
        playback.awaitQueue()
        playback.select(middle, PlaybackSource.Recent)
        playback.awaitQueue()
        assertEquals(0, queues.listFiles()?.size)
    }

    @Test
    fun theSessionReplacesTheOldSetting() = runBlocking {
        // Zoals iOS: een aflevering van vóór build 17 (alleen "episode") komt nog terug.
        settings.episode = newest.toJson()
        val library = library()
        val first = playback(library)
        assertEquals(newest, first.episode)
        first.select(middle, PlaybackSource.Downloads)
        first.awaitHistory()
        first.awaitQueue()
        assertNull(settings.episode)
        assertNotNull(settings.session)

        val second = playback(library)
        assertEquals(middle, second.episode)
        assertFalse("nog niet aan het spelen", second.continuesAfterEnd)
    }

    @Test
    fun choosingWithoutAListForgetsTheSession() = runBlocking {
        val library = library()
        val first = playback(library)
        first.select(newest, PlaybackSource.Playlist)
        first.awaitHistory()
        first.select(middle)
        first.awaitHistory()
        first.awaitQueue()
        assertNull(settings.session)
        assertEquals(middle, playback(library).episode)
    }
}
