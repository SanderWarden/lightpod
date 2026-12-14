package nl.sandergrootendorst.lightpod

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import nl.sandergrootendorst.lightpod.Fixtures.DAY
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.URL
import java.util.Collections
import java.util.concurrent.atomic.AtomicInteger

class LibraryRefreshTest {
    private val now = System.currentTimeMillis()

    private fun feed(host: String, number: Int) = "https://$host.example.com/feed-$number.xml"

    private fun library(feeds: List<String>): Library {
        val archive = EpisodeArchive(JdbcSql())
        for (url in feeds) archive.setFollowed(true, FollowedPodcast(url, url, emptyList()))
        val library = Library(archive, CoroutineScope(Dispatchers.Unconfined), Fixtures.downloads(), io = Dispatchers.Default)
        runBlocking { library.loadIfNeeded() }
        return library
    }

    private fun content(url: String, validators: FeedValidators = FeedValidators()) = FeedContent(
        listOf(Fixtures.episode(1, now - DAY, url, "$url/audio.mp3")),
        null,
        validators,
    )

    @Test
    fun atMostThreeAtOnceAndOnePerServer() = runBlocking {
        // 12 feeds op 4 servers.
        val feeds = (1..12).map { feed("host${it % 4}", it) }
        val library = library(feeds)
        val running = AtomicInteger()
        var most = 0
        val perHost = Collections.synchronizedMap(HashMap<String, Int>())
        val fetched = Collections.synchronizedList(ArrayList<String>())

        library.refresh { url, _ ->
            val host = URL(url).host
            synchronized(perHost) {
                val count = (perHost[host] ?: 0) + 1
                perHost[host] = count
                assertTrue("two feeds of $host at once", count == 1)
            }
            val now = running.incrementAndGet()
            synchronized(this@LibraryRefreshTest) { most = maxOf(most, now) }
            delay(20)
            running.decrementAndGet()
            synchronized(perHost) { perHost[host] = perHost[host]!! - 1 }
            fetched += url
            content(url)
        }

        assertEquals(feeds.toSet(), fetched.toSet())
        assertEquals(3, most)
        // 12 feeds met nieuwe afleveringen, opgeslagen in groepjes van 5: 5 + 5 + 2.
        assertEquals(3, library.archiveVersion)
        assertEquals(12, library.archive.recent(now, 51).size)
        assertNull(library.message)
    }

    @Test
    fun sendsStoredValidatorsAndKeepsNewOnes() = runBlocking {
        val url = feed("one", 1)
        val library = library(listOf(url))
        library.refresh { _, headers ->
            assertEquals(FeedValidators(), headers)
            content(url, FeedValidators("\"v1\"", null))
        }
        assertEquals(FeedValidators("\"v1\"", null), library.archive.validators()[url])

        val version = library.archiveVersion
        library.refresh { _, headers ->
            assertEquals(FeedValidators("\"v1\"", null), headers)
            null // 304: niets veranderd
        }
        assertEquals(version, library.archiveVersion)
        assertEquals(FeedValidators("\"v1\"", null), library.archive.validators()[url])
    }

    @Test
    fun failedFeedGivesAMessageButOthersAreSaved() = runBlocking {
        val good = feed("good", 1)
        val bad = feed("bad", 2)
        val library = library(listOf(good, bad))
        library.refresh { url, _ -> if (url == bad) throw java.io.IOException("offline") else content(url) }
        assertEquals(Message.RefreshFailed(bad), library.message)
        assertEquals(1, library.archive.recent(now, 51).size)
    }

    @Test
    fun stoppingKeepsWhatAlreadyArrived() = runBlocking {
        val feeds = (1..6).map { feed("host$it", it) }
        val library = library(feeds)
        val stop: Job = SupervisorJob()
        val started = AtomicInteger()
        val stopper = launch {
            while (started.get() < 3) delay(5)
            delay(50)
            stop.cancel()
        }
        library.refresh(stop) { url, _ ->
            val number = started.incrementAndGet()
            // De eerste drie zijn snel klaar, daarna blijft alles hangen tot er gestopt wordt.
            delay(if (number <= 3) 10 else 60_000)
            content(url)
        }
        stopper.join()
        assertTrue(library.archive.recent(now, 51).size in 3..5)
        assertNull("stopping is not an error", library.message)
    }
}
