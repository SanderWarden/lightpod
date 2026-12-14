package nl.sandergrootendorst.lightpod

/** Verzonnen feeds voor de tests. Geen echte podcasts of luistergegevens. */
object Fixtures {
    const val FEED = "https://feeds.example.com/testcast.xml"

    fun item(
        number: Int,
        audio: String = "https://cdn.example.com/audio/$number.mp3",
        guid: String? = "guid-$number",
        date: String? = "Mon, 07 Dec 2026 10:00:00 +0000",
        title: String = "Episode $number",
    ): String = buildString {
        append("<item><title>").append(title).append("</title>")
        if (guid != null) append("<guid isPermaLink=\"false\">").append(guid).append("</guid>")
        if (date != null) append("<pubDate>").append(date).append("</pubDate>")
        append("<enclosure url=\"").append(audio).append("\" type=\"audio/mpeg\" length=\"1\"/>")
        append("</item>")
    }

    fun feed(vararg items: String, channelExtra: String = "", title: String = "Test Cast"): String =
        """<?xml version="1.0" encoding="UTF-8"?>
<rss version="2.0" xmlns:itunes="http://www.itunes.com/dtds/podcast-1.0.dtd">
<channel>
<title>$title</title>
$channelExtra
${items.joinToString("\n")}
</channel>
</rss>"""

    fun episode(
        number: Int,
        published: Long?,
        feed: String = FEED,
        audio: String = "https://cdn.example.com/audio/$number.mp3",
    ) = Episode(
        title = "Episode $number",
        show = "Test Cast",
        url = audio,
        guid = "guid-$number",
        feedURL = feed,
        published = published,
    )

    const val DAY = 24L * 60 * 60 * 1000

    /** Een lege map voor downloads, alleen voor deze test. */
    fun downloads(): Downloads {
        val root = java.nio.file.Files.createTempDirectory("lightpod").toFile().apply { deleteOnExit() }
        return Downloads(java.io.File(root, "Podcasts"), java.io.File(root, "Transfers"))
    }
}
