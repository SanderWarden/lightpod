package nl.sandergrootendorst.lightpod

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.json.JSONObject
import org.xml.sax.Attributes
import org.xml.sax.InputSource
import org.xml.sax.SAXException
import org.xml.sax.helpers.DefaultHandler
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FilterInputStream
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import java.net.URLEncoder
import java.security.MessageDigest
import java.text.ParsePosition
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.atomic.AtomicReference
import javax.xml.parsers.SAXParserFactory

// Tegenhanger van Catalog.swift: zoeken in Apple's podcastdirectory, RSS-feeds lezen, hoesjes
// ophalen en (voor Library.download) audio downloaden.

/** Eén aflevering. Datums in milliseconden sinds 1970; [url] (de audiolink) is de sleutel. */
data class Episode(
    val title: String,
    val show: String,
    val url: String,
    val guid: String? = null,
    val feedURL: String? = null,
    val coverFile: String? = null,
    val firstSeen: Long? = null,
    val published: Long? = null,
    /** Waar het hoesje vandaan komt, zodat het opnieuw opgehaald kan worden (sinds iOS 21e6f63). */
    val coverURL: String? = null,
    /** De shownotes uit de feed (HTML), ingekort tot [Catalog.MAXIMUM_NOTES] tekens (ontwerp van Ralf). */
    val notes: String? = null,
) {
    val id: String get() = url

    fun toJson(): String = JSONObject().apply {
        put("title", title)
        put("show", show)
        put("url", url)
        put("guid", guid)
        put("feedURL", feedURL)
        put("coverFile", coverFile)
        put("firstSeen", firstSeen)
        put("published", published)
        put("coverURL", coverURL)
        put("notes", notes)
    }.toString()

    companion object {
        fun fromJson(text: String): Episode {
            val json = JSONObject(text)
            fun string(key: String) = if (json.has(key) && !json.isNull(key)) json.getString(key) else null
            fun long(key: String) = if (json.has(key) && !json.isNull(key)) json.getLong(key) else null
            return Episode(
                title = json.getString("title"),
                show = json.getString("show"),
                url = json.getString("url"),
                guid = string("guid"),
                feedURL = string("feedURL"),
                coverFile = string("coverFile"),
                firstSeen = long("firstSeen"),
                published = long("published"),
                coverURL = string("coverURL"),
                notes = string("notes"),
            )
        }
    }
}

/** Een zoekresultaat van Apple, met het kleine hoesje van 60 pixels (sinds iOS 21e6f63). */
data class Show(val collectionName: String, val feedUrl: String?, val collectionId: Long, val artworkUrl60: String? = null) {
    val id: Long get() = collectionId
}

data class FeedValidators(val etag: String? = null, val modified: String? = null)

class FeedContent(val episodes: List<Episode>, val cover: String?, val validators: FeedValidators)

class HttpStatusException(val status: Int) : IOException("HTTP $status")

object Catalog {
    const val MAXIMUM_EPISODES = 150

    /** Shownotes langer dan dit worden ingekort, zodat het archief niet onnodig groeit. */
    const val MAXIMUM_NOTES = 10_000
    private const val USER_AGENT = "Lightpod (Android)"

    fun searchUrl(query: String, country: String): String {
        val term = URLEncoder.encode(query, "UTF-8").replace("+", "%20")
        return "https://itunes.apple.com/search?term=$term&entity=podcast&country=$country&limit=25"
    }

    /**
     * Zoeken en een podcast openen in Shows mogen samen met doorverwijzingen hooguit zo lang duren
     * (interactiveSession met timeoutIntervalForResource = 20 op iOS, sinds f81db92). Verversen niet.
     */
    const val INTERACTIVE_TIMEOUT_MS = 20_000L

    /** De server deed er langer over dan [INTERACTIVE_TIMEOUT_MS]: "The server took too long to respond." */
    class TooSlow : IOException("The server took too long to respond.")

    /**
     * Breekt [work] af na [timeoutMs], met [TooSlow]. Zonder [timeoutMs] geen grens. Bij het afbreken gaat de
     * verbinding dicht ([request]); de fout die dat geeft, telt dan ook als te traag.
     */
    private suspend fun <T> within(timeoutMs: Long?, work: suspend () -> T): T {
        if (timeoutMs == null) return work()
        val started = System.nanoTime()
        return try {
            withTimeout(timeoutMs) { work() }
        } catch (error: Exception) {
            val late = System.nanoTime() - started >= timeoutMs * 1_000_000
            if (error is TimeoutCancellationException || (error !is CancellationException && late)) throw TooSlow()
            throw error
        }
    }

    suspend fun search(query: String, country: String, timeoutMs: Long = INTERACTIVE_TIMEOUT_MS): List<Show> =
        within(timeoutMs) {
            request(searchUrl(query, country), FeedValidators()) { connection ->
                if (connection.responseCode !in 200..299) throw HttpStatusException(connection.responseCode)
                parseSearch(connection.inputStream.use { it.readBytes() }.toString(Charsets.UTF_8))
            }
        }

    /** Zoals Catalog.search: alleen resultaten met een feedUrl. */
    fun parseSearch(json: String): List<Show> {
        val results = JSONObject(json).getJSONArray("results")
        return (0 until results.length()).map { index ->
            val item = results.getJSONObject(index)
            Show(
                collectionName = item.getString("collectionName"),
                feedUrl = if (item.has("feedUrl") && !item.isNull("feedUrl")) item.getString("feedUrl") else null,
                collectionId = item.getLong("collectionId"),
                artworkUrl60 = if (item.has("artworkUrl60") && !item.isNull("artworkUrl60")) item.getString("artworkUrl60") else null,
            )
        }.filter { it.feedUrl != null }
    }

    /**
     * Haalt een feed op. Geeft null als de server 304 (ongewijzigd) antwoordt op meegestuurde validators.
     * Met [timeoutMs] (een podcast openen in Shows) stopt het daarna met [TooSlow].
     */
    suspend fun episodes(url: String, validators: FeedValidators = FeedValidators(), timeoutMs: Long? = null): FeedContent? =
        within(timeoutMs) {
            try {
                readFeed(url, validators)
            } catch (error: IOException) {
                // Modern Android can reject a cleartext connection before a server can redirect it.
                if (!url.startsWith("http://", ignoreCase = true) ||
                    error.message?.contains("cleartext", ignoreCase = true) != true) throw error
                readFeed("https:" + url.substringAfter(':'), validators)
            }
        }

    private suspend fun readFeed(url: String, validators: FeedValidators): FeedContent? =
        request(url, validators) { connection ->
            val status = connection.responseCode
            feedResponse(
                status = status,
                sent = validators,
                received = FeedValidators(connection.getHeaderField("ETag"), connection.getHeaderField("Last-Modified")),
                base = connection.url.toString(),
                length = connection.contentLengthLong,
                body = { connection.inputStream },
            )
        }

    /** Een feed groter dan dit geeft een fout (BoundedTransfer met 8 MB op iOS, sinds a2cdfa2). */
    const val MAXIMUM_FEED_BYTES = 8L * 1024 * 1024

    /**
     * Het deel van Catalog.episodes na het antwoord van de server, los te testen. [length] is de lengte
     * die de server opgeeft (Content-Length), of -1 als die onbekend is.
     */
    fun feedResponse(
        status: Int,
        sent: FeedValidators,
        received: FeedValidators,
        base: String,
        length: Long = -1,
        body: () -> InputStream,
    ): FeedContent? {
        if (status == 304 && sent != FeedValidators()) return null
        if (status != 200) throw HttpStatusException(status)
        // Sinds iOS a2cdfa2: groter dan 8 MB is een fout, al bij de opgegeven lengte, anders tijdens het lezen.
        if (length > MAXIMUM_FEED_BYTES) throw IOException(FEED_TOO_LARGE)
        val reader = FeedReader(base)
        BoundedInputStream(body(), MAXIMUM_FEED_BYTES, FEED_TOO_LARGE).use { reader.read(it) }
        val link = reader.coverURL ?: return FeedContent(reader.episodes, null, received)
        val file = coverName(link)
        return FeedContent(reader.episodes.map { it.copy(coverFile = file, coverURL = link) }, link, received)
    }

    fun parseFeed(xml: String, base: String): FeedContent =
        feedResponse(200, FeedValidators(), FeedValidators(), base) { xml.byteInputStream() }!!

    fun coverName(url: String): String =
        "cover-" + MessageDigest.getInstance("SHA-256").digest(url.toByteArray()).joinToString("") { "%02x".format(it) } + ".png"

    /** Hoesjes groter dan dit worden niet gedownload (CoverTransfer.maximumBytes op iOS). */
    const val MAXIMUM_COVER_BYTES = 2 * 1024 * 1024

    /** Haalt een hoesje op, hooguit 2 MB (CoverTransfer.load op iOS). Groter of een fout: een IOException. */
    suspend fun cover(url: String): ByteArray = transfer(url) { connection ->
        val status = connection.responseCode
        if (status !in 200..299) throw HttpStatusException(status)
        if (connection.contentLengthLong > MAXIMUM_COVER_BYTES) throw IOException("Cover too large")
        connection.inputStream.use { limited(it, MAXIMUM_COVER_BYTES) }
    }

    private const val FEED_TOO_LARGE = "The feed is larger than 8 MB."

    /** Leest alles, maar stopt met een fout zodra het meer dan [maximum] bytes wordt. */
    fun limited(input: InputStream, maximum: Int): ByteArray {
        val output = ByteArrayOutputStream()
        val buffer = ByteArray(16 * 1024)
        while (true) {
            val count = input.read(buffer)
            if (count < 0) return output.toByteArray()
            if (count > maximum - output.size()) throw IOException("Cover too large")
            output.write(buffer, 0, count)
        }
    }

    /** Downloadt audio naar [file] (URLSession.download op iOS). Alleen antwoord 200 telt. */
    suspend fun save(url: String, file: File): Unit = transfer(url) { connection ->
        val status = connection.responseCode
        if (status != 200) throw HttpStatusException(status)
        connection.inputStream.use { input -> file.outputStream().use { input.copyTo(it, 64 * 1024) } }
    }

    private suspend fun <T> transfer(url: String, read: (HttpURLConnection) -> T): T =
        request(url, FeedValidators(), read)

    private suspend fun <T> request(url: String, validators: FeedValidators, read: (HttpURLConnection) -> T): T =
        withContext(Dispatchers.IO) {
            val current = AtomicReference<HttpURLConnection?>(null)
            val watcher = launch(start = CoroutineStart.UNDISPATCHED) {
                try {
                    awaitCancellation()
                } finally {
                    current.get()?.disconnect()
                }
            }
            try {
                var link = URL(url)
                var hops = 0
                while (true) {
                    val connection = link.openConnection() as HttpURLConnection
                    current.set(connection)
                    ensureActive()
                    connection.instanceFollowRedirects = false
                    connection.useCaches = false
                    connection.connectTimeout = 60_000
                    connection.readTimeout = 60_000
                    connection.setRequestProperty("User-Agent", USER_AGENT)
                    validators.etag?.let { connection.setRequestProperty("If-None-Match", it) }
                    validators.modified?.let { connection.setRequestProperty("If-Modified-Since", it) }
                    val status = connection.responseCode
                    val location = if (status in setOf(301, 302, 303, 307, 308)) connection.getHeaderField("Location") else null
                    if (location == null || hops == 10) return@withContext read(connection)
                    val next = URL(link, location)
                    if (next.protocol != "http" && next.protocol != "https") throw IOException("Unsupported redirect")
                    if (link.protocol == "https" && next.protocol == "http") throw IOException("Insecure redirect")
                    connection.disconnect()
                    link = next
                    hops += 1
                }
                @Suppress("UNREACHABLE_CODE")
                throw IllegalStateException()
            } finally {
                watcher.cancel()
                current.get()?.disconnect()
            }
        }


}

/**
 * Tegenhanger van FeedReader in Catalog.swift. Leest de feed van begin tot eind met dezelfde regels:
 * hooguit 150 afleveringen, dubbele audiolinks weg, hoesje uit itunes:image of image/url.
 */
internal class FeedReader(private val base: String) : DefaultHandler() {
    val episodes = mutableListOf<Episode>()
    var coverURL: String? = null
        private set

    private val path = ArrayList<String>()
    private val guid = StringBuilder()
    private val dateText = StringBuilder()
    private val title = StringBuilder()
    private val show = StringBuilder()
    private val imageText = StringBuilder()
    private val description = StringBuilder()
    private val encoded = StringBuilder()
    private val summary = StringBuilder()
    private var audio: String? = null
    private val seen = HashSet<String>()

    private class Finished : SAXException()

    fun read(input: InputStream) {
        val factory = SAXParserFactory.newInstance()
        factory.isNamespaceAware = false
        factory.isValidating = false
        // Geen externe bestanden of DTD's laden, net als XMLParser op iOS.
        for (feature in listOf(
            "http://xml.org/sax/features/external-general-entities",
            "http://xml.org/sax/features/external-parameter-entities",
            "http://apache.org/xml/features/nonvalidating/load-external-dtd",
        )) {
            try { factory.setFeature(feature, false) } catch (_: Exception) {}
        }
        try {
            factory.newSAXParser().parse(InputSource(input), this)
        } catch (_: Finished) {
            // 150 afleveringen bereikt: de rest van de feed hoeft niet gelezen te worden.
        } catch (error: SAXException) {
            // Zoals iOS: een kapotte feed is een fout, tenzij de grens van 150 al bereikt was.
            if (episodes.size != Catalog.MAXIMUM_EPISODES) throw IOException("Couldn’t read the feed.", error)
        }
    }

    private fun endsWith(vararg names: String): Boolean {
        if (path.size < names.size) return false
        val start = path.size - names.size
        return names.indices.all { path[start + it] == names[it] }
    }

    private fun StringBuilder.appendLimited(ch: CharArray, start: Int, length: Int) {
        val room = Catalog.MAXIMUM_NOTES - this.length
        if (room > 0) append(ch, start, minOf(length, room))
    }

    private fun parent(): String? = if (path.size >= 2) path[path.size - 2] else null

    private fun resolve(text: String): String? = try {
        val url = URL(URL(base), text)
        if (url.protocol == "https" || url.protocol == "http") url.toString() else null
    } catch (_: Exception) {
        null
    }

    private fun imageURL(text: String): String? = resolve(text.trim())

    override fun startElement(uri: String?, localName: String?, qName: String?, attributes: Attributes) {
        val name = qName?.takeIf { it.isNotEmpty() } ?: localName.orEmpty()
        path.add(name)
        if (endsWith("channel", "itunes:image")) attributes.getValue("href")?.let { coverURL = imageURL(it) }
        if (name == "item") {
            title.setLength(0); guid.setLength(0); dateText.setLength(0); audio = null
            description.setLength(0); encoded.setLength(0); summary.setLength(0)
        }
        if (name == "enclosure" && parent() == "item") {
            attributes.getValue("url")?.let { link -> resolve(link)?.let { audio = it } }
        }
    }

    override fun characters(ch: CharArray, start: Int, length: Int) {
        if (endsWith("channel", "image", "url")) imageText.append(ch, start, length)
        if (endsWith("item", "guid")) guid.append(ch, start, length)
        if (endsWith("item", "pubDate")) dateText.append(ch, start, length)
        // Shownotes: description, anders content:encoded, anders itunes:summary.
        if (endsWith("item", "description")) description.appendLimited(ch, start, length)
        if (endsWith("item", "content:encoded")) encoded.appendLimited(ch, start, length)
        if (endsWith("item", "itunes:summary")) summary.appendLimited(ch, start, length)
        if (path.lastOrNull() != "title") return
        when (parent()) {
            "channel" -> show.append(ch, start, length)
            "item" -> title.append(ch, start, length)
        }
    }

    override fun endElement(uri: String?, localName: String?, qName: String?) {
        val name = qName?.takeIf { it.isNotEmpty() } ?: localName.orEmpty()
        if (endsWith("channel", "image", "url") && coverURL == null) coverURL = imageURL(imageText.toString())
        val link = audio
        if (name == "item" && link != null && seen.add(link)) {
            val identifier = guid.toString().trim()
            episodes.add(
                Episode(
                    title = title.toString().trim(),
                    show = show.toString().trim(),
                    url = link,
                    guid = identifier.ifEmpty { null },
                    feedURL = base,
                    published = FeedDates.parse(dateText.toString().trim()),
                    notes = listOf(description, encoded, summary).map { it.toString().trim() }.firstOrNull { it.isNotEmpty() },
                )
            )
        }
        if (path.isNotEmpty()) path.removeAt(path.size - 1)
        if (episodes.size == Catalog.MAXIMUM_EPISODES) throw Finished()
    }

    // Entiteiten zoals in HTML (bijvoorbeeld &nbsp;) zonder DTD: laat de parser niets van buiten ophalen.
    override fun resolveEntity(publicId: String?, systemId: String?): InputSource = InputSource(java.io.StringReader(""))
}

/** De datumnotatie van RSS (RFC 822), zoals de DateFormatter in Catalog.swift: "EEE, d MMM yyyy HH:mm:ss Z". */
object FeedDates {
    private val weekdays = setOf("mon", "tue", "wed", "thu", "fri", "sat", "sun")

    fun parse(text: String): Long? {
        // Veel feeds hebben een verkeerde weekdag. Die telt niet mee, alleen de rest van de datum.
        val comma = text.indexOf(", ")
        if (comma != 3 || text.substring(0, 3).lowercase(Locale.US) !in weekdays) return null
        val rest = text.substring(comma + 2)
        val formatter = SimpleDateFormat("d MMM yyyy HH:mm:ss Z", Locale.US).apply { isLenient = false }
        val position = ParsePosition(0)
        val date: Date = formatter.parse(rest, position) ?: return null
        return if (position.index == rest.length) date.time else null
    }
}

/** Herkent een geplakte RSS-link zoals CatalogView.search: http(s) met een server. */
fun feedLink(text: String): String? = try {
    val uri = URI(text)
    if ((uri.scheme == "https" || uri.scheme == "http") && uri.host != null) text else null
} catch (_: Exception) {
    null
}

/** Laat hooguit [maximum] bytes door; wordt het meer, dan een IOException met [message] (BoundedTransfer op iOS). */
internal class BoundedInputStream(input: InputStream, private val maximum: Long, private val message: String) : FilterInputStream(input) {
    private var count = 0L

    override fun read(): Int {
        val byte = super.read()
        if (byte >= 0) counted(1)
        return byte
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        val read = super.read(buffer, offset, length)
        if (read > 0) counted(read.toLong())
        return read
    }

    override fun skip(n: Long): Long {
        val skipped = super.skip(n)
        if (skipped > 0) counted(skipped)
        return skipped
    }

    private fun counted(bytes: Long) {
        count += bytes
        if (count > maximum) throw IOException(message)
    }
}
