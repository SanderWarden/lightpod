package nl.sandergrootendorst.lightpod

import nl.sandergrootendorst.lightpod.Fixtures.FEED
import nl.sandergrootendorst.lightpod.Fixtures.feed
import nl.sandergrootendorst.lightpod.Fixtures.item
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone

class CatalogTest {

    private fun utc(text: String): Long = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US)
        .apply { timeZone = TimeZone.getTimeZone("UTC") }.parse(text)!!.time

    @Test
    fun readsTitlesGuidsAndAudioLinks() {
        val content = Catalog.parseFeed(feed(item(1), item(2, guid = null, title = "  Second  ")), FEED)
        assertEquals(2, content.episodes.size)
        val first = content.episodes[0]
        assertEquals("Episode 1", first.title)
        assertEquals("Test Cast", first.show)
        assertEquals("https://cdn.example.com/audio/1.mp3", first.url)
        assertEquals("guid-1", first.guid)
        assertEquals(FEED, first.feedURL)
        assertEquals("Second", content.episodes[1].title)
        assertNull(content.episodes[1].guid)
    }

    @Test
    fun stopsAtOneHundredFiftyEpisodes() {
        val items = (1..200).map { item(it) }.toTypedArray()
        val content = Catalog.parseFeed(feed(*items), FEED)
        assertEquals(150, content.episodes.size)
        assertEquals("Episode 150", content.episodes.last().title)
    }

    @Test
    fun brokenFeedAfterOneHundredFiftyEpisodesStillWorks() {
        val items = (1..150).map { item(it) }.joinToString("")
        val xml = feed(items) .replace("</channel>", "<broken></channel>")
        assertEquals(150, Catalog.parseFeed(xml, FEED).episodes.size)
    }

    @Test
    fun brokenFeedIsAnError() {
        try {
            Catalog.parseFeed(feed(item(1)).replace("</channel>", "<broken></channel>"), FEED)
            fail("A broken feed should be an error")
        } catch (_: IOException) {
        }
    }

    @Test
    fun skipsDuplicateAudioLinksAndItemsWithoutAudio() {
        val noAudio = "<item><title>Text only</title><guid>x</guid></item>"
        val content = Catalog.parseFeed(
            feed(item(1), item(2, audio = "https://cdn.example.com/audio/1.mp3"), noAudio, item(3)),
            FEED,
        )
        assertEquals(listOf("Episode 1", "Episode 3"), content.episodes.map { it.title })
    }

    @Test
    fun resolvesRelativeLinksAndIgnoresOtherSchemes() {
        val content = Catalog.parseFeed(
            feed(item(1, audio = "/audio/one.mp3"), item(2, audio = "ftp://example.com/two.mp3")),
            FEED,
        )
        assertEquals(listOf("https://feeds.example.com/audio/one.mp3"), content.episodes.map { it.url })
    }

    @Test
    fun readsCdataTitles() {
        val content = Catalog.parseFeed(feed(item(1, title = "<![CDATA[Fish & Chips]]>"), title = "<![CDATA[Cast & Co]]>"), FEED)
        assertEquals("Fish & Chips", content.episodes[0].title)
        assertEquals("Cast & Co", content.episodes[0].show)
    }

    @Test
    fun readsDates() {
        val content = Catalog.parseFeed(
            feed(
                item(1, date = "Mon, 07 Dec 2026 10:00:00 +0000"),
                item(2, date = "Tue, 1 Dec 2026 09:30:15 -0500"),
                item(3, date = "Fri, 07 Dec 2026 10:00:00 +0000"), // verkeerde weekdag
                item(4, date = "2026-12-07"),
                item(5, date = null),
            ),
            FEED,
        )
        val dates = content.episodes.map { it.published }
        assertEquals(utc("2026-12-07 10:00:00"), dates[0])
        assertEquals(utc("2026-12-01 14:30:15"), dates[1])
        assertEquals(utc("2026-12-07 10:00:00"), dates[2])
        assertNull(dates[3])
        assertNull(dates[4])
    }

    @Test
    fun coverFromItunesImage() {
        val content = Catalog.parseFeed(
            feed(
                item(1),
                channelExtra = """<image><url>https://img.example.com/rss.png</url></image>
                    <itunes:image href="https://img.example.com/itunes.png"/>""",
            ),
            FEED,
        )
        assertEquals("https://img.example.com/itunes.png", content.cover)
        assertEquals(Catalog.coverName("https://img.example.com/itunes.png"), content.episodes[0].coverFile)
        assertEquals("waar het hoesje vandaan komt (iOS 21e6f63)", "https://img.example.com/itunes.png", content.episodes[0].coverURL)
    }

    @Test
    fun coverFromImageUrl() {
        val content = Catalog.parseFeed(
            feed(item(1), channelExtra = "<image><url> https://img.example.com/rss.png </url></image>"),
            FEED,
        )
        assertEquals("https://img.example.com/rss.png", content.cover)
    }

    @Test
    fun noCover() {
        val content = Catalog.parseFeed(feed(item(1)), FEED)
        assertNull(content.cover)
        assertNull(content.episodes[0].coverFile)
        assertNull(content.episodes[0].coverURL)
    }

    @Test
    fun coverNameIsSha256() {
        // SHA-256 van "abc" is bekend.
        assertEquals(
            "cover-ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad.png",
            Catalog.coverName("abc"),
        )
    }

    @Test
    fun unchangedFeedGivesNothing() {
        val sent = FeedValidators(etag = "\"v1\"")
        assertNull(Catalog.feedResponse(304, sent, FeedValidators(), FEED) { error("no body for 304") })
    }

    @Test
    fun notModifiedWithoutValidatorsIsAnError() {
        try {
            Catalog.feedResponse(304, FeedValidators(), FeedValidators(), FEED) { "".byteInputStream() }
            fail("304 without validators should be an error")
        } catch (error: HttpStatusException) {
            assertEquals(304, error.status)
        }
    }

    @Test
    fun otherStatusIsAnError() {
        try {
            Catalog.feedResponse(404, FeedValidators(), FeedValidators(), FEED) { "".byteInputStream() }
            fail("404 should be an error")
        } catch (error: HttpStatusException) {
            assertEquals(404, error.status)
        }
    }

    // Sinds iOS a2cdfa2: een feed is hooguit 8 MB.

    @Test
    fun aFeedWithAStatedLengthOverEightMegabytesIsNotRead() {
        try {
            Catalog.feedResponse(200, FeedValidators(), FeedValidators(), FEED, length = Catalog.MAXIMUM_FEED_BYTES + 1) {
                error("niet lezen")
            }
            fail("a feed over 8 MB should be an error")
        } catch (error: IOException) {
            assertTrue(error.message!!.contains("8 MB"))
        }
    }

    @Test
    fun aFeedThatGrowsPastEightMegabytesStopsWithAnError() {
        val notes = "<description>" + "x".repeat(9 * 1024 * 1024) + "</description>"
        val big = feed(item(1)).replace("<title>Episode 1</title>", "<title>Episode 1</title>$notes")
        try {
            Catalog.feedResponse(200, FeedValidators(), FeedValidators(), FEED) { big.byteInputStream() }
            fail("a feed over 8 MB should be an error")
        } catch (error: IOException) {
            assertTrue(error.message!!.contains("8 MB"))
        }
    }

    @Test
    fun aFeedUnderEightMegabytesIsRead() {
        val text = feed(item(1))
        val content = Catalog.feedResponse(200, FeedValidators(), FeedValidators(), FEED, length = text.length.toLong()) {
            text.byteInputStream()
        }!!
        assertEquals(1, content.episodes.size)
    }

    @Test
    fun keepsReceivedValidators() {
        val received = FeedValidators(etag = "\"v2\"", modified = "Mon, 07 Dec 2026 10:00:00 GMT")
        val content = Catalog.feedResponse(200, FeedValidators(), received, FEED) { feed(item(1)).byteInputStream() }!!
        assertEquals(received, content.validators)
    }

    @Test
    fun searchKeepsOnlyResultsWithAFeed() {
        val json = """{"resultCount":3,"results":[
            {"collectionId":1,"collectionName":"Made Up Radio","feedUrl":"https://feeds.example.com/one.xml","artworkUrl60":"https://img.example.com/one-60.jpg"},
            {"collectionId":2,"collectionName":"No Feed Show"},
            {"collectionId":3,"collectionName":"Another Pretend Show","feedUrl":"https://feeds.example.com/three.xml","artistName":"Nobody"}
        ]}"""
        val shows = Catalog.parseSearch(json)
        assertEquals(listOf(1L, 3L), shows.map { it.id })
        assertEquals("Made Up Radio", shows[0].collectionName)
        assertEquals("https://feeds.example.com/three.xml", shows[1].feedUrl)
        assertEquals("het kleine hoesje (iOS 21e6f63)", "https://img.example.com/one-60.jpg", shows[0].artworkUrl60)
        assertNull(shows[1].artworkUrl60)
    }

    @Test
    fun searchUrlMatchesIos() {
        val url = Catalog.searchUrl("de dag & nacht", "BE")
        assertTrue(url.startsWith("https://itunes.apple.com/search?"))
        assertTrue(url.contains("term=de%20dag%20%26%20nacht"))
        assertTrue(url.contains("entity=podcast"))
        assertTrue(url.contains("country=BE"))
        assertTrue(url.contains("limit=25"))
    }

    @Test
    fun recognisesPastedFeedLinks() {
        assertEquals("https://feeds.example.com/rss", feedLink("https://feeds.example.com/rss"))
        assertNull(feedLink("my favourite podcast"))
        assertNull(feedLink("feeds.example.com/rss"))
        assertNull(feedLink("ftp://feeds.example.com/rss"))
    }

    @Test
    fun episodeSurvivesStorage() {
        val episode = Episode("T", "S", "https://a/b.mp3", null, FEED, "cover-x.png", 1L, 2L, "https://img.example.com/x.png")
        assertEquals(episode, Episode.fromJson(episode.toJson()))
        val bare = Episode("T", "S", "https://a/b.mp3")
        assertEquals(bare, Episode.fromJson(bare.toJson()))
    }
}
