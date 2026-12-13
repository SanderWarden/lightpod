package nl.sandergrootendorst.lightpod

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** De shownotes uit de feed, voor de volledige speler. Met verzonnen feeds. */
class ShowNotesTest {
    private fun notes(itemExtra: String): String? {
        val item = "<item><title>One</title>$itemExtra<enclosure url=\"https://cdn.example.com/1.mp3\" type=\"audio/mpeg\"/></item>"
        return Catalog.parseFeed(Fixtures.feed(item), Fixtures.FEED).episodes.single().notes
    }

    @Test
    fun descriptionWithHtmlInCdata() {
        assertEquals("<p>Hello <a href=\"https://example.com\">link</a></p>", notes("<description><![CDATA[ <p>Hello <a href=\"https://example.com\">link</a></p> ]]></description>"))
    }

    @Test
    fun fallsBackToContentEncodedThenSummary() {
        assertEquals("Encoded", notes("<description> </description><content:encoded>Encoded</content:encoded><itunes:summary>Summary</itunes:summary>"))
        assertEquals("Summary", notes("<itunes:summary>Summary</itunes:summary>"))
        assertNull(notes(""))
    }

    @Test
    fun channelDescriptionIsNotAnEpisodeNote() {
        val feed = Fixtures.feed(Fixtures.item(1), channelExtra = "<description>About the show</description>")
        assertNull(Catalog.parseFeed(feed, Fixtures.FEED).episodes.single().notes)
    }

    @Test
    fun longNotesAreCut() {
        val long = "x".repeat(Catalog.MAXIMUM_NOTES + 500)
        assertEquals(Catalog.MAXIMUM_NOTES, notes("<description>$long</description>")!!.length)
    }

    @Test
    fun notesSurviveTheArchive() {
        val episode = Fixtures.episode(1, published = Fixtures.DAY).copy(notes = "<p>Notes</p>")
        assertEquals(episode, Episode.fromJson(episode.toJson()))
    }
}
