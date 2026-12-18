package nl.sandergrootendorst.lightpod

import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.net.InetSocketAddress
import java.util.concurrent.atomic.AtomicInteger

/** Een database waarvan de lijst podcasts niet te lezen is zolang [failing] aan staat. */
private class UnreadableLibrary(private val base: JdbcSql) : Sql by base {
    var failing = true

    override fun <T> query(sql: String, args: List<String>, read: (SqlRow) -> T): List<T> {
        if (failing && sql.contains("FROM podcasts")) throw IllegalStateException("database is locked")
        return base.query(sql, args, read)
    }
}

/** Een database die de lijst downloads niet kan bijwerken zodra [failing] aan staat. */
private class BrokenDownloads(private val base: JdbcSql) : Sql by base {
    var failing = false

    override fun execute(sql: String, args: List<String?>): Int {
        if (failing && sql.contains("collection_items")) throw IllegalStateException("disk full")
        return base.execute(sql, args)
    }
}

/**
 * Downloaden, verwijderen en hoesjes, met een kleine webserver op deze computer en verzonnen audio.
 * Zoals Library.download, remove, availableDownloads, downloads(for:) en Catalog.thumbnail op iOS.
 */
class DownloadsTest {
    private val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
    private val requests = AtomicInteger()
    private val audio = ByteArray(300_000) { (it % 251).toByte() }
    private val base: String
    private val downloads = Fixtures.downloads()

    /** Zoals de server in de iOS-meting: elk verzoek wordt geweigerd ("vliegtuigmodus"). */
    @Volatile private var rejecting = false

    init {
        server.createContext("/") { exchange ->
            requests.incrementAndGet()
            val path = exchange.requestURI.path
            when {
                rejecting -> {
                    exchange.sendResponseHeaders(503, -1)
                    exchange.close()
                }
                path == "/old-feed" -> {
                    exchange.responseHeaders.add("Location", "/shows/feed.xml")
                    exchange.sendResponseHeaders(308, -1)
                    exchange.close()
                }
                path == "/shows/feed.xml" -> {
                    val feed = """<rss><channel><title>Test</title><item><title>Episode</title><enclosure url="ep.mp3" type="audio/mpeg"/></item></channel></rss>""".toByteArray()
                    exchange.sendResponseHeaders(200, feed.size.toLong())
                    exchange.responseBody.use { it.write(feed) }
                }
                path.startsWith("/audio/") -> {
                    exchange.sendResponseHeaders(200, audio.size.toLong())
                    exchange.responseBody.use { it.write(audio) }
                }
                path.startsWith("/moved/") -> {
                    exchange.responseHeaders.add("Location", path.replace("/moved/", "/audio/"))
                    exchange.sendResponseHeaders(302, -1)
                    exchange.close()
                }
                path.startsWith("/slow/") -> {
                    // De audio, maar pas na een korte pauze: een download die nog bezig is.
                    Thread.sleep(400)
                    exchange.sendResponseHeaders(200, audio.size.toLong())
                    exchange.responseBody.use { it.write(audio) }
                }
                path.startsWith("/partial/") -> {
                    exchange.sendResponseHeaders(206, audio.size.toLong())
                    exchange.responseBody.use { it.write(audio) }
                }
                path == "/slow-feed" -> {
                    // Antwoordt pas na een seconde.
                    Thread.sleep(1_000)
                    exchange.sendResponseHeaders(503, -1)
                    exchange.close()
                }
                path == "/cover.png" -> {
                    val image = ByteArray(1000) { 7 }
                    exchange.sendResponseHeaders(200, image.size.toLong())
                    exchange.responseBody.use { it.write(image) }
                }
                path == "/huge.png" -> {
                    // Meer dan 2 MB, zonder lengte vooraf: het lezen moet halverwege stoppen.
                    exchange.sendResponseHeaders(200, 0)
                    exchange.responseBody.use { body -> repeat(3 * 1024) { body.write(ByteArray(1024)) } }
                }
                else -> {
                    exchange.sendResponseHeaders(404, -1)
                    exchange.close()
                }
            }
        }
        server.start()
        base = "http://127.0.0.1:${server.address.port}"
    }

    @After
    fun stop() = server.stop(0)

    private fun episode(number: Int, path: String = "audio", feed: String? = Fixtures.FEED, show: String = "Test Cast") = Episode(
        title = "Episode $number",
        show = show,
        url = "$base/$path/$number.mp3",
        guid = "guid-$number",
        feedURL = feed,
        published = number * Fixtures.DAY,
    )

    private fun library(archive: EpisodeArchive = EpisodeArchive(JdbcSql()), covers: Covers? = null): Library {
        val library = Library(archive, CoroutineScope(Dispatchers.Unconfined), downloads, covers, Dispatchers.Default)
        runBlocking { library.loadIfNeeded() }
        return library
    }

    private fun EpisodeArchive.downloadList() = restoreCollections().first.map { it.id }

    private fun leftovers(): List<String> = downloads.directory.parentFile!!.walk()
        .filter { it.isFile && it.parentFile != downloads.directory }.map { it.name }.toList()

    @Test
    fun redirectedFeedResolvesAudioAgainstItsFinalUrl() = runBlocking {
        assertEquals("$base/shows/ep.mp3", Catalog.episodes("$base/old-feed")?.episodes?.single()?.url)
    }

    // De bestandsnaam

    @Test
    fun fileNameIsTheSha256OfTheLinkWithItsExtension() {
        assertEquals(
            "111655729ca5489c401416388932d0ee2ca2dc42baa8e47593da2c1e7b362044.mp3",
            Downloads.name("https://cdn.example.com/audio/1.mp3"),
        )
        assertTrue(Downloads.name("https://cdn.example.com/a/show.m4a?token=1#t").endsWith(".m4a"))
        assertTrue("zonder extensie: mp3", Downloads.name("https://cdn.example.com/stream?id=4").endsWith(".mp3"))
        assertEquals("m4a", Downloads.extension("https://cdn.example.com/a/show.m4a/"))
        assertEquals("", Downloads.extension("https://cdn.example.com/a.b/show"))
        assertEquals("", Downloads.extension("not a link"))
        assertEquals(File(downloads.directory, Downloads.name("https://x.example/1.mp3")), downloads.location("https://x.example/1.mp3"))
    }

    // Downloaden

    @Test
    fun downloadStoresTheFileAndTheListNewestFirst() = runBlocking {
        val archive = EpisodeArchive(JdbcSql())
        val library = library(archive)
        val first = episode(1)
        val second = episode(2)
        library.download(first, now = 1234)
        library.download(second, now = 5678)

        assertArrayEquals(audio, downloads.location(first.url).readBytes())
        assertArrayEquals(audio, downloads.location(second.url).readBytes())
        assertEquals(listOf(second.id, first.id), library.saved.map { it.id })
        assertEquals(setOf(first.id, second.id), library.savedIDs)
        assertEquals("eerste keer gezien wordt het moment van downloaden", 1234L, library.saved.last().firstSeen)
        assertEquals(listOf(second.id, first.id), archive.downloadList())
        assertTrue(library.busy.isEmpty())
        assertNull(library.message)
        assertEquals("geen halve bestanden achtergebleven", emptyList<String>(), leftovers())
    }

    // Sinds iOS 7b86d24: naar rechts doorvegen zet de aflevering achteraan in de playlist en downloadt hem
    // (queueForListening sinds iOS 4a16bcc).

    @Test
    fun swipingRightAddsToThePlaylistAndDownloads() = runBlocking {
        val library = library()
        val first = episode(1)
        library.startQueueForListening(first).join()
        assertEquals(listOf(first.id), library.playlist.map { it.id })
        assertEquals(setOf(first.id), library.savedIDs)
        assertArrayEquals(audio, downloads.location(first.url).readBytes())

        library.startQueueForListening(first).join()
        assertEquals("niet dubbel in de playlist", listOf(first.id), library.playlist.map { it.id })
        assertEquals(listOf(first.id), library.saved.map { it.id })
    }

    @Test
    fun swipingRightDownloadsAnEpisodeAlreadyInThePlaylist() = runBlocking {
        val library = library()
        val first = episode(1)
        val second = episode(2)
        library.togglePlaylist(first)
        library.togglePlaylist(second)
        library.startQueueForListening(first).join()
        assertEquals("de volgorde blijft", listOf(first.id, second.id), library.playlist.map { it.id })
        assertEquals(setOf(first.id), library.savedIDs)
    }

    // Sinds iOS 4a16bcc horen downloads in de playlist, en ruimt afluisteren de download op.

    @Test
    fun aNewDownloadJoinsThePlaylist() = runBlocking {
        val library = library()
        val first = episode(1)
        val second = episode(2)
        library.togglePlaylist(second)
        library.download(first)
        assertEquals(listOf(second.id, first.id), library.playlist.map { it.id })
        library.download(second)
        assertEquals("stond er al in: blijft op zijn plek", listOf(second.id, first.id), library.playlist.map { it.id })
        assertEquals(listOf(second.id, first.id), library.archive.restoreCollections().second.map { it.id })
    }

    @Test
    fun downloadingAgainDoesNotJoinThePlaylist() = runBlocking {
        val library = library()
        val first = episode(1)
        library.download(first)
        library.removeFromPlaylist(first)
        assertTrue(library.download(first, replacing = true))
        assertTrue(library.playlist.isEmpty())
    }

    @Test
    fun finishingLeavesThePlaylistAndDeletesTheDownload() = runBlocking {
        val library = library()
        val first = episode(1)
        library.queueForListening(first)
        assertEquals(setOf(first.id), library.savedIDs)
        library.finishListening(first)
        assertTrue(library.playlist.isEmpty())
        assertTrue(library.savedIDs.isEmpty())
        assertFalse(downloads.location(first.url).exists())
        assertTrue(library.archive.restoreCollections().first.isEmpty())
    }

    @Test
    fun finishingDuringTheDownloadDeletesItWhenDone() = runBlocking {
        val library = Library(EpisodeArchive(JdbcSql()), this, downloads, io = Dispatchers.Default)
        library.loadIfNeeded()
        val item = episode(1, path = "slow")
        val job = launch { library.download(item) }
        withTimeout(5_000) { while (item.id !in library.busy) delay(5) }
        library.finishListening(item)
        job.join()
        withTimeout(5_000) { while (item.id in library.savedIDs || item.id in library.busy) delay(5) }
        assertTrue("niet opnieuw in de playlist", library.playlist.isEmpty())
        assertFalse(downloads.location(item.url).exists())
        assertTrue(library.archive.restoreCollections().first.isEmpty())
    }

    @Test
    fun aFinishedEpisodeLosesItsDownload() = runBlocking {
        val library = library()
        val first = episode(1)
        val second = episode(2)
        library.queueForListening(first)
        library.queueForListening(second)
        val player = FakePlayer()
        val playback = Playback(library.archive, player, MemorySettings(), this, startingDelayMs = 50, downloads = downloads)
            .also { it.attach(library) }
        playback.select(first, PlaybackSource.Playlist)
        playback.awaitHistory()
        player.sound()
        player.listener?.onEnded()
        playback.awaitAdvance()
        playback.awaitHistory()
        assertEquals("verder in de playlist", second.url, playback.episode?.url)
        withTimeout(5_000) { while (first.id in library.savedIDs || first.id in library.busy) delay(5) }
        assertEquals(listOf(second.id), library.playlist.map { it.id })
        assertFalse(downloads.location(first.url).exists())
        assertTrue("de volgende houdt zijn download", downloads.location(second.url).exists())
        playback.pause()
    }

    @Test
    fun downloadsFromBeforeJoinThePlaylistOnceOnStart() = runBlocking {
        val archive = EpisodeArchive(JdbcSql())
        val older = episode(1)
        val newer = episode(2)
        // Downloads van vóór deze versie: wel in de lijst downloads en op het toestel, niet in de playlist.
        for (item in listOf(older, newer)) {
            archive.insertItem(item, EpisodeArchive.Collection.Downloads)
            downloads.location(item.url).apply { parentFile!!.mkdirs() }.writeBytes(audio)
        }
        val first = library(archive)
        assertEquals("nieuwste eerst, zoals de downloads", listOf(newer.id, older.id), first.playlist.map { it.id })
        assertEquals(listOf(newer.id, older.id), archive.restoreCollections().second.map { it.id })
        first.removeFromPlaylist(newer)
        val restarted = library(archive)
        assertEquals("de omzetting gebeurt maar één keer", listOf(older.id), restarted.playlist.map { it.id })
        assertEquals(setOf(older.id, newer.id), restarted.savedIDs)
    }

    @Test
    fun aDownloadedEpisodeIsNotFetchedAgain() = runBlocking {
        val library = library()
        library.download(episode(1))
        val before = requests.get()
        library.download(episode(1))
        assertEquals(before, requests.get())
    }

    @Test
    fun downloadFollowsRedirects() = runBlocking {
        val library = library()
        val moved = episode(3, path = "moved")
        library.download(moved)
        assertArrayEquals(audio, downloads.location(moved.url).readBytes())
        assertEquals(listOf(moved.id), library.saved.map { it.id })
    }

    @Test
    fun onlyStatus200Counts() = runBlocking {
        val archive = EpisodeArchive(JdbcSql())
        val library = library(archive)
        for (failed in listOf(episode(4, path = "missing"), episode(5, path = "partial"))) {
            library.download(failed)
            assertFalse(downloads.location(failed.url).exists())
            assertEquals(Message.DownloadFailed(failed.title), library.message)
        }
        assertTrue(library.saved.isEmpty())
        assertTrue(archive.downloadList().isEmpty())
        assertTrue(library.busy.isEmpty())
        assertEquals(emptyList<String>(), leftovers())
    }

    @Test
    fun aDownloadFromAnUnreachableSourceLeavesNothingBehind() = runBlocking {
        val archive = EpisodeArchive(JdbcSql())
        val library = library(archive)
        // Op deze poort luistert niets: de verbinding wordt meteen geweigerd.
        val unreachable = episode(9).copy(url = "http://127.0.0.1:1/audio/9.mp3")
        library.download(unreachable)
        assertFalse(downloads.location(unreachable.url).exists())
        assertEquals(Message.DownloadFailed(unreachable.title), library.message)
        assertTrue(library.saved.isEmpty())
        assertTrue(archive.downloadList().isEmpty())
        assertTrue("de knop is weer vrij", library.busy.isEmpty())
        assertEquals(emptyList<String>(), leftovers())

        // Daarna lukt een andere download gewoon.
        val reachable = episode(1)
        library.download(reachable)
        assertEquals(listOf(reachable.id), library.saved.map { it.id })
    }

    @Test
    fun aDatabaseErrorRemovesTheFileAgain() = runBlocking {
        val sql = BrokenDownloads(JdbcSql())
        val library = library(EpisodeArchive(sql))
        sql.failing = true
        val item = episode(1)
        library.download(item)
        assertFalse(downloads.location(item.url).exists())
        assertTrue(library.saved.isEmpty())
        assertEquals(Message.DownloadFailed(item.title), library.message)
    }

    @Test
    fun aDownloadThatCannotBeStoredLeavesNothingBehind() = runBlocking {
        // Sinds iOS f81db92 staat de download eerst in de lijst en dan pas het bestand op zijn plek. Lukt dat
        // laatste niet (hier is de map een bestand), dan gaat hij ook weer uit de lijst.
        val root = java.nio.file.Files.createTempDirectory("lightpod").toFile().apply { deleteOnExit() }
        val blocked = Downloads(File(root, "Podcasts").apply { writeText("geen map") }, File(root, "Transfers"))
        val archive = EpisodeArchive(JdbcSql())
        val library = Library(archive, CoroutineScope(Dispatchers.Unconfined), blocked, io = Dispatchers.Default)
        library.loadIfNeeded()
        val item = episode(1)
        library.download(item)
        assertEquals(Message.DownloadFailed(item.title), library.message)
        assertTrue(library.saved.isEmpty())
        assertTrue(archive.downloadList().isEmpty())
        assertTrue(library.busy.isEmpty())
        assertEquals("geen half bestand", emptyList<String>(), File(root, "Transfers").list()?.toList().orEmpty())
    }

    @Test
    fun aDownloadThatIsThereAlreadyIsReplaced() = runBlocking {
        val archive = EpisodeArchive(JdbcSql())
        val library = library(archive)
        val item = episode(1)
        downloads.directory.mkdirs()
        downloads.location(item.url).writeText("oud")
        library.download(item)
        assertArrayEquals(audio, downloads.location(item.url).readBytes())
        assertEquals(listOf(item.id), library.saved.map { it.id })
    }

    @Test
    fun downloadingAndRemovingWaitForTheLibrary() = runBlocking {
        // Sinds iOS f81db92: pas als de bibliotheek geladen is.
        val archive = EpisodeArchive(JdbcSql())
        val library = Library(archive, CoroutineScope(Dispatchers.Unconfined), downloads, io = Dispatchers.Default)
        val item = episode(1)
        library.download(item)
        assertFalse(downloads.location(item.url).exists())
        assertTrue(archive.downloadList().isEmpty())
        assertEquals(0, requests.get())
        library.loadIfNeeded()
        library.download(item)
        library.remove(item)
        assertTrue(downloads.location(item.url).exists().not())
    }

    // Laden van de bibliotheek (sinds iOS f81db92)

    @Test
    fun anUnreadableLibraryShowsTryAgain() = runBlocking {
        val sql = UnreadableLibrary(JdbcSql())
        val library = Library(EpisodeArchive(sql), CoroutineScope(Dispatchers.Unconfined), downloads, io = Dispatchers.Default)
        library.loadIfNeeded()
        assertTrue(library.loadError is Message.LibraryUnavailable)
        assertFalse(library.isLoaded)
        assertFalse(library.collectionsReady)

        // Try again
        sql.failing = false
        library.loadIfNeeded()
        assertNull(library.loadError)
        assertTrue(library.collectionsReady)
        assertTrue(library.isLoaded)
    }

    @Test
    fun aMissingDownloadThatCannotBeClearedStillOpensTheLibrary() = runBlocking {
        val sql = BrokenDownloads(JdbcSql())
        val archive = EpisodeArchive(sql)
        archive.insertItem(episode(1), EpisodeArchive.Collection.Downloads)
        archive.insertItem(episode(2), EpisodeArchive.Collection.Playlist)
        sql.failing = true
        val library = Library(archive, CoroutineScope(Dispatchers.Unconfined), downloads, io = Dispatchers.Default)
        library.loadIfNeeded()
        assertTrue(library.isLoaded)
        assertNull(library.loadError)
        assertEquals(Message.DownloadCleanupFailed, library.message)
        assertTrue(library.saved.isEmpty())
        assertEquals(listOf(episode(2).id), library.playlist.map { it.id })
    }

    @Test
    fun aSlowFeedGivesUpWithItsOwnMessage() = runBlocking {
        // Zoals de 20 seconden bij openen en zoeken op iOS, hier 0,3.
        val started = System.nanoTime()
        val error = runCatching { Catalog.episodes("$base/slow-feed", timeoutMs = 300) }.exceptionOrNull()
        assertTrue("$error", error is Catalog.TooSlow)
        assertTrue((System.nanoTime() - started) / 1_000_000 < 900)
    }

    // Verwijderen

    @Test
    fun removeDeletesTheFileAndTheEntry() = runBlocking {
        val archive = EpisodeArchive(JdbcSql())
        val library = library(archive)
        val first = episode(1)
        val second = episode(2)
        library.download(first)
        library.download(second)
        library.remove(first)

        assertFalse("het bestand is echt weg", downloads.location(first.url).exists())
        assertTrue(downloads.location(second.url).exists())
        assertEquals(listOf(second.id), library.saved.map { it.id })
        assertEquals(setOf(second.id), library.savedIDs)
        assertEquals(listOf(second.id), archive.downloadList())
        assertEquals(emptyList<String>(), leftovers())
        assertNull(library.message)
    }

    @Test
    fun aDatabaseErrorWhileRemovingPutsTheFileBack() = runBlocking {
        val sql = BrokenDownloads(JdbcSql())
        val archive = EpisodeArchive(sql)
        val library = library(archive)
        val item = episode(1)
        library.download(item)
        sql.failing = true
        library.remove(item)

        assertArrayEquals(audio, downloads.location(item.url).readBytes())
        assertEquals(listOf(item.id), library.saved.map { it.id })
        assertEquals(Message.DownloadNotRemoved, library.message)
        assertEquals(emptyList<String>(), leftovers())
    }

    // Na een herstart

    @Test
    fun missingFilesLeaveTheListAtStartup() = runBlocking {
        val archive = EpisodeArchive(JdbcSql())
        val first = episode(1)
        val second = episode(2)
        val third = episode(3)
        library(archive).apply {
            download(first)
            download(second)
            download(third)
        }
        downloads.location(second.url).delete()

        val restarted = library(archive)
        assertEquals(listOf(third.id, first.id), restarted.saved.map { it.id })
        assertEquals(setOf(third.id, first.id), restarted.savedIDs)
        assertEquals("ook uit de database", listOf(third.id, first.id), archive.downloadList())
    }

    @Test
    fun noDownloadFolderMeansNoDownloads() = runBlocking {
        val archive = EpisodeArchive(JdbcSql())
        archive.insertItem(episode(1), EpisodeArchive.Collection.Downloads)
        val library = library(archive)
        assertTrue(library.saved.isEmpty())
        assertTrue(archive.downloadList().isEmpty())
    }

    // Per podcast: "Downloaded (n)"

    @Test
    fun downloadsForAPodcastNewestFirst() = runBlocking {
        val other = "https://feeds.example.com/other.xml"
        val library = library()
        val first = episode(1)
        val elsewhere = episode(2, feed = other)
        val third = episode(3)
        for (item in listOf(first, elsewhere, third)) library.download(item)

        assertEquals(listOf(third.id, first.id), library.downloads(Fixtures.FEED, "Test Cast", emptyList()).map { it.id })
        assertEquals(listOf(elsewhere.id), library.downloads(other, "Other", emptyList()).map { it.id })
        assertTrue(library.downloads(null, "", emptyList()).isEmpty())

        library.remove(third)
        assertEquals(listOf(first.id), library.downloads(Fixtures.FEED, "Test Cast", emptyList()).map { it.id })

        val restarted = library(EpisodeArchive(JdbcSql()).also { archive ->
            library.saved.asReversed().forEach { archive.insertItem(it, EpisodeArchive.Collection.Downloads) }
        })
        assertEquals("na een herstart dezelfde volgorde", listOf(first.id), restarted.downloads(Fixtures.FEED, "Test Cast", emptyList()).map { it.id })
    }

    @Test
    fun oldDownloadsWithoutFeedAreFoundByNameOrEpisode() = runBlocking {
        val library = library()
        val byName = episode(1, feed = null, show = "Test Cast")
        val known = episode(2)
        val byEpisode = episode(3, feed = null, show = "Renamed Cast")
        val unrelated = episode(4, feed = null, show = "Other Cast")
        for (item in listOf(byName, known, byEpisode, unrelated)) library.download(item)

        val found = library.downloads(Fixtures.FEED, "Test Cast", listOf(episode(3)))
        assertEquals(listOf(byEpisode.id, known.id, byName.id), found.map { it.id })
    }

    // Afspelen

    @Test
    fun aDownloadPlaysFromThePhone() = runBlocking {
        val library = library()
        val downloaded = episode(1)
        val streamed = episode(2)
        library.download(downloaded)
        val player = FakePlayer()
        val trace = RecordingTrace()
        val playback = Playback(
            EpisodeArchive(JdbcSql()), player, MemorySettings(), this, startingDelayMs = 50, trace = trace, downloads = downloads,
        ).also { it.attach(library) }
        playback.select(downloaded)
        while (player.uris.isEmpty()) delay(5)
        playback.select(streamed)
        while (player.uris.size < 2) delay(5)
        playback.pause()

        assertEquals(downloads.location(downloaded.url).toURI().toString(), player.uris[0])
        assertTrue(player.uris[0].startsWith("file:"))
        assertEquals(streamed.url, player.uris[1])
        // De tijdmeting volgt de bibliotheek (savedIDs, sinds iOS babe014).
        assertEquals(listOf("download", "stream"), trace.media)
    }

    // Sinds iOS b29ff40: alleen af te spelen audio telt als download, en een download die niet speelt
    // biedt "Download again" en "Stream episode".

    @Test
    fun aDownloadMustBePlayableAudio() = runBlocking {
        var playable = false
        val checked = Downloads(downloads.directory, File(downloads.directory.parentFile, "Transfers"), AudioCheck { playable })
        val library = Library(EpisodeArchive(JdbcSql()), CoroutineScope(Dispatchers.Unconfined), checked, io = Dispatchers.Default)
        library.loadIfNeeded()
        val item = episode(1)
        assertFalse(library.download(item))
        assertTrue("de knop heet dan Retry download", item.id in library.failedDownloads)
        assertEquals(Message.DownloadFailed(item.title), library.message)
        assertFalse(item.id in library.savedIDs)
        assertFalse(checked.location(item.url).exists())
        assertTrue("geen halve bestanden", leftovers().isEmpty())
        playable = true
        assertTrue(library.download(item))
        assertFalse(item.id in library.failedDownloads)
        assertEquals(listOf(item.id), library.saved.map { it.id })
    }

    @Test
    fun downloadAgainReplacesABrokenFileAndPlays() = runBlocking {
        val library = library()
        val item = episode(1)
        library.download(item)
        val file = downloads.location(item.url)
        file.writeText("kapot")
        val player = FakePlayer()
        val playback = Playback(library.archive, player, MemorySettings(), this, startingDelayMs = 50, downloads = downloads)
            .also { it.attach(library) }
        playback.select(item)
        playback.awaitHistory()
        assertTrue(player.uris.last().startsWith("file:"))
        player.listener?.onFailed()
        assertTrue(playback.localFileFailed)
        assertEquals(Message.DownloadedFileFailed, playback.message)

        playback.downloadAgain()
        playback.awaitHistory()
        assertArrayEquals(audio, file.readBytes())
        assertEquals("één keer in de lijst", listOf(item.id), library.saved.map { it.id })
        assertTrue("speelt meteen", playback.active)
        assertFalse(playback.localFileFailed)
        assertTrue(player.uris.last().startsWith("file:"))
        playback.pause()
    }

    @Test
    fun streamEpisodePlaysFromTheInternetInstead() = runBlocking {
        val library = library()
        val item = episode(1)
        val other = episode(2)
        library.download(item)
        val player = FakePlayer()
        val playback = Playback(library.archive, player, MemorySettings(), this, startingDelayMs = 50, downloads = downloads)
            .also { it.attach(library) }
        playback.select(item)
        playback.awaitHistory()
        player.listener?.onFailed()
        assertTrue(playback.localFileFailed)

        playback.streamEpisode()
        playback.awaitHistory()
        assertEquals(item.url, player.uris.last())
        assertFalse(playback.localFileFailed)
        // Mislukt de stream, dan is het een gewone fout.
        player.listener?.onFailed()
        assertFalse(playback.localFileFailed)
        assertEquals(Message.PlayFailed, playback.message)

        // Een andere keuze en weer terug: weer van het toestel.
        playback.select(other)
        playback.select(item)
        playback.awaitHistory()
        assertTrue(player.uris.last().startsWith("file:"))
        playback.pause()
    }

    // Uit het iOS-meetprotocol (PLAYBACK-MEASUREMENTS.md): een download speelt in vliegtuigmodus, ook
    // vooruitspoelen en na een herstart, zonder één netwerkverzoek. Hier weigert de server alles.

    @Test
    fun downloadsPlayWithoutTheNetworkAlsoAfterARestart() = runBlocking {
        val archive = EpisodeArchive(JdbcSql())
        val settings = MemorySettings()
        val player = FakePlayer()
        val older = episode(1)
        val newer = episode(2)
        val first = library(archive)
        first.download(older, now = 1)
        first.download(newer, now = 2)
        assertEquals(listOf(newer.id, older.id), first.saved.map { it.id })

        rejecting = true
        val counted = requests.get()
        val before = Playback(archive, player, settings, this, startingDelayMs = 50, downloads = downloads).also { it.attach(first) }
        before.select(newer, PlaybackSource.Downloads)
        before.awaitHistory()
        player.duration = 3_600_000
        player.listener?.onDurationChanged()
        player.sound()
        before.scrub(600_000)
        before.pause()
        before.awaitHistory()
        before.awaitQueue()

        // De app is helemaal afgesloten (de speler is leeg) en weer gestart.
        player.unload()
        val library = library(archive)
        val after = Playback(archive, player, settings, this, startingDelayMs = 50, downloads = downloads).also { it.attach(library) }
        assertEquals(newer.url, after.episode?.url)
        after.play()
        after.awaitHistory()
        assertEquals(downloads.location(newer.url).toURI().toString(), player.uris.last())
        assertEquals(newer.url, player.loads.last().first)
        assertEquals(600_000L, player.position)
        player.sound()
        player.listener?.onEnded()
        after.awaitAdvance()
        after.awaitHistory()
        assertEquals("verder in Downloads", older.url, after.episode?.url)
        assertEquals(downloads.location(older.url).toURI().toString(), player.uris.last())
        after.pause()
        after.awaitHistory()
        assertEquals("geen enkel netwerkverzoek", counted, requests.get())
    }

    // Hoesjes

    @Test
    fun coverSizeKeepsTheShapeAndNeverGrows() {
        assertEquals(160 to 160, Covers.size(3000, 3000))
        assertEquals(160 to 90, Covers.size(1920, 1080))
        assertEquals(53 to 160, Covers.size(600, 1800))
        assertEquals(100 to 80, Covers.size(100, 80))
        assertEquals(160 to 1, Covers.size(5000, 10))
    }

    @Test
    fun coverSampleSizeKeepsAtLeast160Pixels() {
        assertEquals(1, Covers.sampleSize(160, 160))
        assertEquals(1, Covers.sampleSize(319, 200))
        assertEquals(2, Covers.sampleSize(320, 200))
        assertEquals(16, Covers.sampleSize(3000, 3000))
        assertEquals(1, Covers.sampleSize(100, 100))
    }

    @Test
    fun coversAreAtMostTwoMegabytes() {
        val limit = Catalog.MAXIMUM_COVER_BYTES
        assertEquals(2 * 1024 * 1024, limit)
        assertEquals(limit, Catalog.limited(ByteArray(limit).inputStream(), limit).size)
        val tooLarge = runCatching { Catalog.limited(ByteArray(limit + 1).inputStream(), limit) }
        assertTrue(tooLarge.exceptionOrNull() is java.io.IOException)
    }

    @Test
    fun coverIsShrunkStoredAndNotFetchedTwice() = runBlocking {
        val cache = File(downloads.directory.parentFile, "Caches")
        val shrunk = AtomicInteger()
        val covers = Covers(cache) { data -> shrunk.incrementAndGet(); data.copyOf(10) }
        val url = "$base/cover.png"

        assertEquals(Catalog.coverName(url), covers.thumbnail(url))
        assertEquals(10, File(cache, Catalog.coverName(url)).length())
        val before = requests.get()
        assertEquals(Catalog.coverName(url), covers.thumbnail(url))
        assertEquals("niet opnieuw opgehaald", before, requests.get())
        assertEquals(1, shrunk.get())

        assertNull("te groot", covers.thumbnail("$base/huge.png"))
        assertNull("bestaat niet", covers.thumbnail("$base/missing.png"))
        assertNull("geen plaatje", Covers(cache) { null }.thumbnail("$base/cover.png?other"))
        assertEquals(listOf(Catalog.coverName(url)), cache.list()!!.toList())
    }

    @Test
    fun prepareCoverMarksTheCoverAvailable() = runBlocking {
        val cache = File(downloads.directory.parentFile, "Caches")
        val library = library(covers = Covers(cache) { it })
        val url = "$base/cover.png"
        library.prepareCover(url)
        library.prepareCover(null)
        repeat(200) { if (library.availableCovers.isEmpty()) delay(10) }
        assertEquals(setOf(Catalog.coverName(url)), library.availableCovers)
    }
}
