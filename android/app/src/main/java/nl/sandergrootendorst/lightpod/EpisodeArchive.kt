package nl.sandergrootendorst.lightpod

import java.math.BigDecimal
import java.util.Calendar

// Tegenhanger van EpisodeArchive.swift: dezelfde tabellen en queries.
// Verschil: Android 8 heeft SQLite 3.18 en kent nog geen UPSERT (ON CONFLICT … DO UPDATE).
// Die queries zijn omgeschreven naar INSERT OR IGNORE + UPDATE, of naar een losse INSERT of UPDATE,
// met hetzelfde aantal gewijzigde rijen als op iOS.
// Er zijn geen migraties van oude iOS-gegevens: Android begint schoon (PLAN.md, hoofdstuk 3). Alleen migratie 5
// (de downloads in de playlist, sinds iOS 4a16bcc) geldt ook voor Android.

/** De database zelf. Op de telefoon Androids SQLite (AndroidDatabase.kt), in de tests een gewone SQLite. */
interface Sql {
    /** Voert een schrijfopdracht uit en geeft het aantal gewijzigde rijen. */
    fun execute(sql: String, args: List<String?> = emptyList()): Int
    fun <T> query(sql: String, args: List<String> = emptyList(), read: (SqlRow) -> T): List<T>
    fun <T> transaction(work: () -> T): T
}

interface SqlRow {
    fun text(index: Int): String?
    fun long(index: Int): Long
}

data class FollowedPodcast(val title: String, val url: String, val episodes: List<Episode>) {
    val id: String get() = url
}

class EpisodeArchive(private val db: Sql) {

    companion object {
        /** Swift's Date.distantPast in seconden sinds 1970: de datum van een aflevering zonder datum. */
        const val DISTANT_PAST = -62135769600.0

        val SCHEMA = listOf(
            "CREATE TABLE IF NOT EXISTS podcasts(feed TEXT PRIMARY KEY, title TEXT NOT NULL)",
            """CREATE TABLE IF NOT EXISTS episodes(feed TEXT NOT NULL REFERENCES podcasts(feed) ON DELETE CASCADE,
                audio TEXT NOT NULL, guid TEXT, published REAL NOT NULL, expires REAL NOT NULL, payload TEXT NOT NULL,
                PRIMARY KEY(feed,audio))""",
            "CREATE INDEX IF NOT EXISTS feed_guid ON episodes(feed,guid)",
            "CREATE INDEX IF NOT EXISTS feed_date ON episodes(feed,published DESC)",
            "CREATE INDEX IF NOT EXISTS audio_date ON episodes(audio,published DESC,feed)",
            "CREATE INDEX IF NOT EXISTS recent_cursor ON episodes((-published),audio,feed)",
            "CREATE TABLE IF NOT EXISTS validators(feed TEXT PRIMARY KEY REFERENCES podcasts(feed) ON DELETE CASCADE, etag TEXT, modified TEXT)",
            "CREATE INDEX IF NOT EXISTS episode_page ON episodes(feed,published DESC,audio DESC)",
            // Afleveringen die je uit Recent Episodes haalde, of die afgelopen zijn (sinds iOS 21645f8).
            "CREATE TABLE IF NOT EXISTS hidden_recent(audio TEXT PRIMARY KEY) WITHOUT ROWID",
            // De laatste tien gespeelde afleveringen, voor "Recently played" (sinds iOS 66903e2; databaseversie 4 op Android).
            "CREATE TABLE IF NOT EXISTS recent_plays(sequence INTEGER PRIMARY KEY, audio TEXT UNIQUE NOT NULL, payload TEXT NOT NULL)",
            "CREATE TABLE IF NOT EXISTS history(audio TEXT PRIMARY KEY, position REAL NOT NULL DEFAULT 0, heard INTEGER NOT NULL DEFAULT 0)",
            "CREATE INDEX IF NOT EXISTS expires_index ON episodes(expires,audio)",
            "CREATE INDEX IF NOT EXISTS heard_index ON history(audio) WHERE heard=1",
            """CREATE TABLE IF NOT EXISTS collection_items(
                ordinal INTEGER PRIMARY KEY, collection TEXT NOT NULL, audio TEXT NOT NULL,
                payload TEXT NOT NULL, UNIQUE(collection,audio))""",
            "CREATE INDEX IF NOT EXISTS collection_order ON collection_items(collection,ordinal)",
            // De aflevering die met "Play next" als volgende staat (sinds iOS b29ff40; databaseversie 3 op Android).
            "CREATE TABLE IF NOT EXISTS next_pick(slot INTEGER PRIMARY KEY CHECK(slot=1), audio TEXT NOT NULL, originalIndex INTEGER)",
            // Welke eenmalige omzettingen al gedaan zijn, met dezelfde nummers als op iOS. Android kent alleen 5:
            // de downloads in de playlist (sinds iOS 4a16bcc; databaseversie 5 op Android).
            "CREATE TABLE IF NOT EXISTS migration(version INTEGER PRIMARY KEY)",
        )

        /** Seconden als tekst zonder E-notatie, zoals iOS de waarden als tekst meegeeft. */
        fun seconds(milliseconds: Long?): String =
            number(milliseconds?.let { it / 1000.0 } ?: DISTANT_PAST)

        private fun number(value: Double): String = BigDecimal.valueOf(value).toPlainString()

        /** Een maand na het begin, in de tijdzone van de telefoon (Calendar.current op iOS). */
        fun expiry(start: Long): Long = Calendar.getInstance().apply {
            timeInMillis = start
            add(Calendar.MONTH, 1)
        }.timeInMillis
    }

    @Synchronized
    fun start(): List<FollowedPodcast> = podcasts()

    private fun podcasts(): List<FollowedPodcast> {
        // Per podcast alleen de nieuwste aflevering, voor het hoesje in de speler.
        val rows = db.query(
            """SELECT feed,title,(SELECT payload FROM episodes WHERE feed=podcasts.feed ORDER BY published DESC LIMIT 1)
               FROM podcasts ORDER BY rowid"""
        ) { Triple(it.text(0), it.text(1), it.text(2)) }
        return rows.mapNotNull { (feed, title, preview) ->
            if (feed == null || title == null) null
            // Een kapotte regel slaat hij over, in plaats van de hele lijst te laten mislukken (sinds iOS f81db92).
            else FollowedPodcast(title, feed, listOfNotNull(preview?.let(::decodeEpisode)))
        }
    }

    private fun insertPodcast(podcast: FollowedPodcast) {
        db.execute("INSERT OR IGNORE INTO podcasts VALUES(?,?)", listOf(podcast.url, podcast.title))
        merge(podcast.episodes, podcast.url, System.currentTimeMillis())
    }

    @Synchronized
    fun setFollowed(followed: Boolean, podcast: FollowedPodcast, validators: FeedValidators = FeedValidators()): List<FollowedPodcast> =
        db.transaction {
            if (followed) {
                insertPodcast(podcast)
                store(validators, podcast.url)
            } else {
                db.execute("DELETE FROM podcasts WHERE feed=?", listOf(podcast.url))
            }
            podcasts()
        }

    /**
     * Een aflevering kreeg een nieuwe audiolink (zelfde GUID): de plek, "beluisterd" en "uit Recent
     * Episodes gehaald" gaan mee (copyListeningState op iOS, sinds f81db92). Oude downloads en de playlist
     * kunnen nog naar de oude link wijzen; die blijft daarom ook staan.
     */
    private fun copyListeningState(old: String, new: String) {
        // iOS: INSERT … SELECT … ON CONFLICT(audio) DO UPDATE SET heard=MAX(…). Android 8 kent geen UPSERT.
        db.execute(
            "INSERT OR IGNORE INTO history(audio,position,heard) SELECT ?,position,heard FROM history WHERE audio=?",
            listOf(new, old),
        )
        db.execute(
            "UPDATE history SET heard=1 WHERE audio=? AND heard=0 AND EXISTS(SELECT 1 FROM history WHERE audio=? AND heard=1)",
            listOf(new, old),
        )
        db.execute("INSERT OR IGNORE INTO hidden_recent(audio) SELECT ? FROM hidden_recent WHERE audio=?", listOf(new, old))
    }

    // RSS-feeds zijn begrensd; opzoeken via de index voorkomt dat het hele archief gelezen wordt.
    private fun merge(items: List<Episode>, feed: String, now: Long): Int {
        var count = 0
        // Sinds iOS f81db92: sommige uitgevers gebruiken een GUID vaker. Staat hij twee keer in de feed,
        // of hoort hij al bij twee afleveringen, dan zegt hij niet welke aflevering het is.
        val seen = HashSet<String>()
        val ambiguous = items.mapNotNull { it.guid }.filterTo(HashSet()) { !seen.add(it) }
        for (original in items) {
            var match = db.query("SELECT rowid,payload FROM episodes WHERE feed=? AND audio=?", listOf(feed, original.url)) {
                it.long(0) to it.text(1)
            }.firstOrNull()
            val guid = original.guid
            if (match == null && guid != null && guid !in ambiguous) {
                val found = db.query("SELECT rowid,payload,audio FROM episodes WHERE feed=? AND guid=? LIMIT 2", listOf(feed, guid)) {
                    Triple(it.long(0), it.text(1), it.text(2))
                }
                if (found.size == 1) {
                    val (row, payload, old) = found.single()
                    match = row to payload
                    if (old != null) copyListeningState(old, original.url)
                }
            }
            val previous = match?.second?.let(::decodeEpisode)
            val item = original.copy(firstSeen = previous?.firstSeen ?: original.firstSeen ?: now, feedURL = feed)
            if (item == previous) continue
            val expires = seconds(expiry(item.published ?: item.firstSeen ?: now))
            val published = seconds(item.published)
            val payload = item.toJson()
            // iOS: INSERT … ON CONFLICT(rowid) DO UPDATE. Hier: bijwerken als de rij er al is, anders toevoegen.
            if (match != null) {
                db.execute(
                    "UPDATE episodes SET audio=?,guid=?,published=?,expires=?,payload=? WHERE rowid=?",
                    listOf(item.url, item.guid, published, expires, payload, match.first.toString()),
                )
            } else {
                db.execute(
                    "INSERT INTO episodes(feed,audio,guid,published,expires,payload) VALUES(?,?,?,?,?,?)",
                    listOf(feed, item.url, item.guid, published, expires, payload),
                )
            }
            count += 1
        }
        return count
    }

    /** De twee lijsten in collection_items, net als EpisodeArchive.Collection op iOS. Downloads komen in fase 4. */
    enum class Collection(val key: String) { Playlist("playlist"), Downloads("downloads") }

    /**
     * Leest de lijsten: downloads nieuwste eerst, de playlist in zijn eigen volgorde (eerst die van toevoegen).
     * iOS zet hier eerst oude UserDefaults om (migratie 3); Android heeft die nooit gehad.
     */
    @Synchronized
    fun restoreCollections(): Pair<List<Episode>, List<Episode>> {
        val downloads = decoded("SELECT payload FROM collection_items WHERE collection='downloads' ORDER BY ordinal DESC", emptyList())
        val playlist = decoded("SELECT payload FROM collection_items WHERE collection='playlist' ORDER BY ordinal", emptyList())
        return downloads to playlist
    }

    /**
     * De aflevering die met "Play next" als volgende staat (NextPick op iOS, sinds b29ff40), met de plek waar hij
     * in de playlist stond. Na "Cancel play next" gaat hij daar weer heen; zonder plek (null) blijft hij staan.
     */
    data class NextPick(val id: String, val originalIndex: Int?)

    /**
     * De bewaarde "Play next", of null. iOS neemt hier eerst een oude keuze uit UserDefaults over
     * (migratie 4); Android heeft die nooit gehad.
     */
    @Synchronized
    fun nextPick(): NextPick? =
        db.query("SELECT audio,originalIndex FROM next_pick WHERE slot=1") { row ->
            row.text(0)?.let { NextPick(it, row.text(1)?.toIntOrNull()) }
        }.firstOrNull()

    /**
     * Bewaart de playlist in één keer (saveQueue op iOS, sinds b29ff40): een nieuwe aflevering erbij, een
     * aflevering eruit, de "Play next" en de volgorde. De afleveringen ruilen hun plaatsnummers: de eerste
     * krijgt het laagste nummer dat ze samen hadden, enzovoort. Links die niet (meer) in de playlist staan,
     * slaat hij over.
     */
    @Synchronized
    fun saveQueue(ids: List<String>, pick: NextPick?, adding: Episode? = null, removing: String? = null) {
        db.transaction {
            if (adding != null) insertItem(adding, Collection.Playlist)
            if (removing != null) removeItem(removing, Collection.Playlist)
            db.execute("DELETE FROM next_pick")
            if (pick != null) {
                db.execute("INSERT INTO next_pick VALUES(1,?,?)", listOf(pick.id, pick.originalIndex?.toString()))
            }
            val requested = ids.toSet()
            val slots = ArrayList<Long>()
            val originals = HashMap<String, Long>()
            for ((audio, slot) in db.query("SELECT audio,ordinal FROM collection_items WHERE collection='playlist' ORDER BY ordinal") {
                it.text(0) to it.long(1)
            }) {
                if (audio == null || audio !in requested) continue
                slots += slot
                originals[audio] = slot
            }
            val existing = ids.mapNotNull { originals[it] }
            val update = "UPDATE collection_items SET ordinal=? WHERE ordinal=? AND collection='playlist'"
            // Het plaatsnummer is uniek over beide lijsten: eerst tijdelijk vrijmaken, dan de nieuwe plek.
            for ((old, new) in existing.zip(slots)) {
                if (old != new) db.execute(update, listOf((-old).toString(), old.toString()))
            }
            for ((old, new) in existing.zip(slots)) {
                if (old != new) db.execute(update, listOf(new.toString(), (-old).toString()))
            }
        }
    }

    /**
     * Eenmalig (migratie 5, migrateDownloadedPlaylistItems op iOS, sinds 4a16bcc): elke download die nog niet in de
     * playlist staat, komt er achteraan bij, in de volgorde van [downloads]. Geeft de afleveringen die erbij kwamen;
     * de tweede keer niets.
     */
    @Synchronized
    fun migrateDownloadedPlaylistItems(downloads: List<Episode>): List<Episode> = db.transaction {
        if (db.query("SELECT 1 FROM migration WHERE version=5") { true }.isNotEmpty()) return@transaction emptyList()
        val appended = downloads.filter { insertItem(it, Collection.Playlist) > 0 }
        db.execute("INSERT INTO migration VALUES(5)")
        appended
    }

    /** Zet een aflevering achteraan in een lijst. Geeft 0 als hij er al in stond. */
    @Synchronized
    fun insertItem(item: Episode, collection: Collection): Int =
        db.execute(
            "INSERT OR IGNORE INTO collection_items(collection,audio,payload) VALUES(?,?,?)",
            listOf(collection.key, item.id, item.toJson()),
        )

    /** Haalt een aflevering uit een lijst. Geeft 0 als hij er niet in stond. */
    @Synchronized
    fun removeItem(id: String, collection: Collection): Int =
        db.execute("DELETE FROM collection_items WHERE collection=? AND audio=?", listOf(collection.key, id))

    /**
     * De bewaarde plekken van deze afleveringen in seconden, alleen die verder dan 0 zijn (resumePositions op iOS,
     * sinds b29ff40): voor "Resume · N min in" in de lijsten.
     */
    @Synchronized
    fun resumePositions(ids: List<String>): Map<String, Double> {
        if (ids.isEmpty()) return emptyMap()
        val parameters = ids.joinToString(",") { "?" }
        return db.query("SELECT audio,position FROM history WHERE audio IN ($parameters) AND position>0", ids) { row ->
            row.text(0)?.let { audio -> row.text(1)?.toDoubleOrNull()?.let { audio to it } }
        }.filterNotNull().toMap()
    }

    /** De opgeslagen luisterpositie in seconden, of 0. */
    @Synchronized
    fun position(url: String): Double =
        db.query("SELECT position FROM history WHERE audio=?", listOf(url)) { it.text(0) }
            .firstOrNull()?.toDoubleOrNull() ?: 0.0

    /**
     * Slaat de positie op. Geeft het aantal gewijzigde rijen: 1 als de positie nieuw of anders is, 0 als hij gelijk bleef.
     * iOS: INSERT … ON CONFLICT(audio) DO UPDATE SET position=… WHERE position<>….
     */
    @Synchronized
    fun savePosition(position: Double, url: String): Int = db.transaction {
        val value = number(position)
        val inserted = db.execute("INSERT OR IGNORE INTO history(audio,position) VALUES(?,?)", listOf(url, value))
        if (inserted > 0) inserted
        else db.execute("UPDATE history SET position=? WHERE audio=? AND position<>?", listOf(value, url, value))
    }

    /**
     * Markeert een aflevering als beluisterd. Geeft true als dat nieuw is.
     * iOS: INSERT … ON CONFLICT(audio) DO UPDATE SET heard=1 WHERE heard=0.
     * Sinds iOS 66903e2 komt hij in dezelfde transactie bovenaan "Recently played"; daar blijven er tien.
     */
    @Synchronized
    fun markHeard(episode: Episode): Boolean = db.transaction {
        val url = episode.url
        val newlyHeard = db.execute("INSERT OR IGNORE INTO history(audio,heard) VALUES(?,1)", listOf(url)) == 1 ||
            db.execute("UPDATE history SET heard=1 WHERE audio=? AND heard=0", listOf(url)) == 1
        db.execute("INSERT OR REPLACE INTO recent_plays(audio,payload) VALUES(?,?)", listOf(url, episode.toJson()))
        db.execute("DELETE FROM recent_plays WHERE sequence < (SELECT sequence FROM recent_plays ORDER BY sequence DESC LIMIT 1 OFFSET 9)")
        newlyHeard
    }

    /** De laatst gespeelde afleveringen, nieuwste eerst, hooguit tien (recentlyPlayed op iOS, sinds 66903e2). */
    @Synchronized
    fun recentlyPlayed(): List<Episode> =
        decoded("SELECT payload FROM recent_plays ORDER BY sequence DESC LIMIT 10", emptyList())

    /** Haalt een aflevering uit Recent Episodes (hideFromRecent op iOS). Geeft true als dat nieuw is. */
    @Synchronized
    fun hideFromRecent(url: String): Boolean =
        db.execute("INSERT OR IGNORE INTO hidden_recent(audio) VALUES(?)", listOf(url)) == 1

    @Synchronized
    fun validators(): Map<String, FeedValidators> =
        db.query("SELECT feed,etag,modified FROM validators") { row ->
            row.text(0)?.let { it to FeedValidators(row.text(1), row.text(2)) }
        }.filterNotNull().toMap()

    private fun store(headers: FeedValidators, feed: String) {
        if (headers == FeedValidators()) {
            db.execute("DELETE FROM validators WHERE feed=?", listOf(feed))
        } else {
            // iOS: INSERT … ON CONFLICT(feed) DO UPDATE … WHERE er iets veranderde.
            db.execute("INSERT OR IGNORE INTO validators VALUES(?,?,?)", listOf(feed, headers.etag, headers.modified))
            db.execute(
                "UPDATE validators SET etag=?,modified=? WHERE feed=? AND (etag IS NOT ? OR modified IS NOT ?)",
                listOf(headers.etag, headers.modified, feed, headers.etag, headers.modified),
            )
        }
    }

    /** Slaat een groepje ververste feeds op. Alleen feeds die nog gevolgd worden. Geeft het aantal gewijzigde afleveringen. */
    @Synchronized
    fun apply(batches: List<Pair<String, FeedContent>>, now: Long = System.currentTimeMillis()): Int =
        db.transaction {
            var count = 0
            for ((url, content) in batches) {
                val followed = db.query("SELECT 1 FROM podcasts WHERE feed=?", listOf(url)) { true }.isNotEmpty()
                if (followed) {
                    count += merge(content.episodes, url, now)
                    store(content.validators, url)
                }
            }
            count
        }

    @Synchronized
    fun episodes(feed: String, after: Episode? = null, limit: Int = 51): List<Episode> {
        var sql = "SELECT payload FROM episodes WHERE feed=?"
        val values = mutableListOf(feed)
        if (after != null) {
            sql += " AND (published,audio)<(?,?)"
            values += listOf(seconds(after.published), after.url)
        }
        sql += " ORDER BY published DESC,audio DESC"
        return decoded(sql, values, limit)
    }

    /** "Recent Episodes": niet verlopen of al beluisterd, per audiolink één keer, nieuwste eerst. */
    @Synchronized
    fun recent(now: Long, limit: Int, after: Episode? = null): List<Episode> {
        val seek = if (after == null) "" else "AND (-episodes.published,episodes.audio) > (CAST(? AS REAL),?)"
        val time = number(now / 1000.0)
        // Begrensde indexproeven in plaats van tellen. Bij een vol archief kan de
        // chronologische index stoppen zodra de pagina vol is.
        val sparse = db.query(
            """SELECT EXISTS(SELECT 1 FROM episodes WHERE expires>? LIMIT 1 OFFSET 255)
                OR EXISTS(SELECT 1 FROM history WHERE heard=1 LIMIT 1 OFFSET 255)""",
            listOf(time),
        ) { it.long(0) }.firstOrNull() == 0L
        val candidates = if (sparse) """
            episodes.audio IN (
                SELECT audio FROM episodes WHERE expires>?
                UNION ALL SELECT audio FROM history WHERE heard=1)
            AND
            """ else ""
        val sql = """
            SELECT episodes.payload FROM episodes
            LEFT JOIN history ON history.audio=episodes.audio
            WHERE $candidates (episodes.expires>? OR history.heard=1) $seek
            AND NOT EXISTS (SELECT 1 FROM hidden_recent WHERE audio=episodes.audio)
            AND episodes.rowid=(SELECT e.rowid FROM episodes e WHERE e.audio=episodes.audio
                AND (e.expires>? OR history.heard=1) ORDER BY e.published DESC,e.feed LIMIT 1)
            ORDER BY -episodes.published,episodes.audio,episodes.feed
            """
        val values = if (sparse) mutableListOf(time, time) else mutableListOf(time)
        if (after != null) {
            values += listOf(number(-(after.published?.let { it / 1000.0 } ?: DISTANT_PAST)), after.url)
        }
        return decoded(sql, values + time, limit)
    }

    private fun decodeEpisode(payload: String): Episode? = try {
        Episode.fromJson(payload)
    } catch (_: Exception) {
        null
    }

    /**
     * De afleveringen uit [sql], hooguit [limit]. Sinds iOS f81db92 slaat hij een regel over die niet te lezen
     * is, en telt [limit] alleen de goede. iOS leest regel voor regel tot het genoeg is; [Sql] geeft alle rijen
     * tegelijk, dus hier met LIMIT, en alleen als er kapotte regels tussen zaten nog eens met meer.
     */
    private fun decoded(sql: String, args: List<String>, limit: Int = Int.MAX_VALUE): List<Episode> {
        if (limit == Int.MAX_VALUE) return db.query(sql, args) { it.text(0) }.mapNotNull { it?.let(::decodeEpisode) }
        var fetch = limit
        while (true) {
            val rows = db.query("$sql LIMIT ?", args + fetch.toString()) { it.text(0) }
            val result = rows.mapNotNull { it?.let(::decodeEpisode) }
            if (result.size >= limit || rows.size < fetch) return result.take(limit)
            fetch += limit - result.size
        }
    }
}
