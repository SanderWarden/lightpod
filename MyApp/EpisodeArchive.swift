import Foundation
import SQLite3

private nonisolated struct ArchiveError: LocalizedError {
    let errorDescription: String?
}

private nonisolated final class Statement {
    let db: OpaquePointer
    let handle: OpaquePointer

    init(_ db: OpaquePointer, _ sql: String) throws {
        self.db = db
        var prepared: OpaquePointer?
        guard sqlite3_prepare_v2(db, sql, -1, &prepared, nil) == SQLITE_OK, let prepared else {
            throw ArchiveError(errorDescription: String(cString: sqlite3_errmsg(db)))
        }
        handle = prepared
    }

    deinit { sqlite3_finalize(handle) }

    func bind(_ values: [String?]) throws {
        sqlite3_reset(handle)
        for (index, value) in values.enumerated() {
            let slot = Int32(index + 1)
            let result = value.map { sqlite3_bind_text(handle, slot, $0, -1, unsafeBitCast(-1, to: sqlite3_destructor_type.self)) } ?? sqlite3_bind_null(handle, slot)
            guard result == SQLITE_OK else { throw ArchiveError(errorDescription: String(cString: sqlite3_errmsg(db))) }
        }
    }

    @discardableResult func step() throws -> Bool {
        switch sqlite3_step(handle) {
        case SQLITE_ROW: return true
        case SQLITE_DONE: return false
        default: throw ArchiveError(errorDescription: String(cString: sqlite3_errmsg(db)))
        }
    }

    func text(_ index: Int32) -> String? {
        sqlite3_column_text(handle, index).map { String(cString: $0) }
    }
}

actor EpisodeArchive {
    private let file: URL
    private var connection: OpaquePointer?
    private let encoder = JSONEncoder()
    private let decoder = JSONDecoder()

    init(file: URL = URL.applicationSupportDirectory.appending(path: "Lightpod.sqlite")) {
        self.file = file
    }

    private func database() throws -> OpaquePointer {
        if let connection { return connection }
        try FileManager.default.createDirectory(at: file.deletingLastPathComponent(), withIntermediateDirectories: true)
        var pointer: OpaquePointer?
        guard sqlite3_open(file.path, &pointer) == SQLITE_OK, let pointer else {
            sqlite3_close(pointer)
            throw ArchiveError(errorDescription: "Couldn’t open the episode library.")
        }
        sqlite3_busy_timeout(pointer, 5000)
        let schema = """
        PRAGMA journal_mode=WAL;
        PRAGMA foreign_keys=ON;
        CREATE TABLE IF NOT EXISTS podcasts(feed TEXT PRIMARY KEY, title TEXT NOT NULL);
        CREATE TABLE IF NOT EXISTS episodes(feed TEXT NOT NULL REFERENCES podcasts(feed) ON DELETE CASCADE,
            audio TEXT NOT NULL, guid TEXT, published REAL NOT NULL, expires REAL NOT NULL, payload TEXT NOT NULL,
            PRIMARY KEY(feed,audio));
        CREATE INDEX IF NOT EXISTS feed_guid ON episodes(feed,guid);
        CREATE INDEX IF NOT EXISTS feed_date ON episodes(feed,published DESC);
        CREATE INDEX IF NOT EXISTS audio_date ON episodes(audio,published DESC,feed);
        CREATE INDEX IF NOT EXISTS recent_cursor ON episodes((-published),audio,feed);
        CREATE TABLE IF NOT EXISTS validators(feed TEXT PRIMARY KEY REFERENCES podcasts(feed) ON DELETE CASCADE, etag TEXT, modified TEXT);
        CREATE INDEX IF NOT EXISTS episode_page ON episodes(feed,published DESC,audio DESC);
        CREATE TABLE IF NOT EXISTS hidden_recent(audio TEXT PRIMARY KEY) WITHOUT ROWID;
        CREATE TABLE IF NOT EXISTS recent_plays(sequence INTEGER PRIMARY KEY, audio TEXT UNIQUE NOT NULL, payload TEXT NOT NULL);
        CREATE TABLE IF NOT EXISTS history(audio TEXT PRIMARY KEY, position REAL NOT NULL DEFAULT 0, heard INTEGER NOT NULL DEFAULT 0);
        CREATE INDEX IF NOT EXISTS expires_index ON episodes(expires,audio);
        CREATE INDEX IF NOT EXISTS heard_index ON history(audio) WHERE heard=1;
        CREATE TABLE IF NOT EXISTS collection_items(
            ordinal INTEGER PRIMARY KEY, collection TEXT NOT NULL, audio TEXT NOT NULL,
            payload TEXT NOT NULL, UNIQUE(collection,audio));
        CREATE INDEX IF NOT EXISTS collection_order ON collection_items(collection,ordinal);
        CREATE TABLE IF NOT EXISTS legacy_recovery(source TEXT PRIMARY KEY, original BLOB NOT NULL);
        CREATE TABLE IF NOT EXISTS next_pick(slot INTEGER PRIMARY KEY CHECK(slot=1), audio TEXT NOT NULL, originalIndex INTEGER);
        CREATE TABLE IF NOT EXISTS migration(version INTEGER PRIMARY KEY);
        """
        guard sqlite3_exec(pointer, schema, nil, nil, nil) == SQLITE_OK else {
            let error = ArchiveError(errorDescription: String(cString: sqlite3_errmsg(pointer)))
            sqlite3_close(pointer)
            throw error
        }
        connection = pointer
        return pointer
    }

    private func transaction<T>(_ db: OpaquePointer, _ work: () throws -> T) throws -> T {
        try Statement(db, "BEGIN").step()
        do {
            let result = try work()
            try Statement(db, "COMMIT").step()
            return result
        } catch {
            _ = try? Statement(db, "ROLLBACK").step()
            throw error
        }
    }

    enum Collection: String, Sendable {
        case playlist, downloads
    }

    // Only fall back to per-record decoding when an older library is damaged.
    private func importLegacy<T: Decodable>(_ type: T.Type, data: Data, source: String, db: OpaquePointer) throws -> [T] {
        if let values = try? decoder.decode([T].self, from: data) { return values }
        let backup = try Statement(db, "INSERT OR IGNORE INTO legacy_recovery(source,original) VALUES(?,?)")
        try backup.bind([source])
        let status = data.withUnsafeBytes {
            data.isEmpty ? sqlite3_bind_zeroblob(backup.handle, 2, 0) : sqlite3_bind_blob64(backup.handle, 2, $0.baseAddress, UInt64($0.count), unsafeBitCast(-1, to: sqlite3_destructor_type.self))
        }
        guard status == SQLITE_OK else { throw ArchiveError(errorDescription: String(cString: sqlite3_errmsg(db))) }
        try backup.step()
        guard let rows = (try? JSONSerialization.jsonObject(with: data)) as? [Any] else { return [] }
        return rows.compactMap { ($0 as? [String: Any]).flatMap { decodeLegacyRow(type, $0) } }
    }

    private func decodeLegacyRow<T: Decodable>(_ type: T.Type, _ row: [String: Any]) -> T? {
        var row = row
        if let episodes = row["episodes"] as? [Any] {
            row["episodes"] = episodes.filter { item in
                guard let object = item as? [String: Any],
                      let data = try? JSONSerialization.data(withJSONObject: object) else { return false }
                return (try? decoder.decode(Episode.self, from: data)) != nil
            }
        }
        guard let data = try? JSONSerialization.data(withJSONObject: row) else { return nil }
        return try? decoder.decode(type, from: data)
    }

    func restoreCollections(defaults: UserDefaults) throws -> (saved: [Episode], playlist: [Episode]) {
        let db = try database()
        try transaction(db) {
            guard try !Statement(db, "SELECT 1 FROM migration WHERE version=3").step() else { return }
            for collection in [Collection.playlist, .downloads] {
                guard let data = defaults.data(forKey: collection.rawValue) else { continue }
                var entries = try importLegacy(Episode.self, data: data, source: collection.rawValue, db: db)
                if collection == .downloads { entries.reverse() }
                for var item in entries {
                    if collection == .downloads && item.firstSeen == nil { item.firstSeen = .now }
                    _ = try insertItem(item, in: collection)
                }
            }
            try Statement(db, "INSERT INTO migration VALUES(3)").step()
        }
        for key in ["playlist","downloads"] where defaults.object(forKey: key) != nil { defaults.removeObject(forKey: key) }
        let downloads = try decoded(Statement(db, "SELECT payload FROM collection_items WHERE collection='downloads' ORDER BY ordinal DESC"))
        let playlist = try decoded(Statement(db, "SELECT payload FROM collection_items WHERE collection='playlist' ORDER BY ordinal"))
        return (downloads, playlist)
    }

    func migrateDownloadedPlaylistItems(_ downloads: [Episode]) throws -> [Episode] {
        let db = try database()
        return try transaction(db) {
            guard try !Statement(db, "SELECT 1 FROM migration WHERE version=5").step() else { return [] }
            var appended: [Episode] = []
            for item in downloads {
                if try insertItem(item, in: .playlist) > 0 { appended.append(item) }
            }
            try Statement(db, "INSERT INTO migration VALUES(5)").step()
            return appended
        }
    }

    func playlistOrder() throws -> [URL] {
        let query = try Statement(database(), "SELECT audio FROM collection_items WHERE collection='playlist' ORDER BY ordinal")
        var result: [URL] = []
        while try query.step() {
            if let text = query.text(0), let url = URL(string: text) { result.append(url) }
        }
        return result
    }

    nonisolated struct NextPick: Equatable {
        let id: URL
        let originalIndex: Int?
    }

    func nextPick(legacy: String? = nil) throws -> NextPick? {
        let db = try database()
        if let legacy {
            try transaction(db) {
                guard try !Statement(db, "SELECT 1 FROM migration WHERE version=4").step() else { return }
                let insert = try Statement(db, "INSERT OR IGNORE INTO next_pick SELECT 1,audio,NULL FROM collection_items WHERE collection='playlist' AND audio=?")
                try insert.bind([legacy])
                try insert.step()
                try Statement(db, "INSERT INTO migration VALUES(4)").step()
            }
        }
        let query = try Statement(db, "SELECT audio,originalIndex FROM next_pick WHERE slot=1")
        guard try query.step(), let text = query.text(0), let url = URL(string: text) else { return nil }
        return NextPick(id: url, originalIndex: query.text(1).flatMap(Int.init))
    }

    func saveQueue(_ ids: [URL], pick: NextPick?, adding: Episode?, removing: URL?) throws {
        let db = try database()
        try transaction(db) {
            if let adding { try insertItem(adding, in: .playlist) }
            if let removing { try removeItem(removing, from: .playlist) }
            try Statement(db, "DELETE FROM next_pick").step()
            if let pick {
                let insert = try Statement(db, "INSERT INTO next_pick VALUES(1,?,?)")
                try insert.bind([pick.id.absoluteString, pick.originalIndex.map(String.init)])
                try insert.step()
            }
            let query = try Statement(db, "SELECT audio,ordinal FROM collection_items WHERE collection='playlist' ORDER BY ordinal")
            var slots: [Int64] = []
            var originals: [String: Int64] = [:]
            let requested = Set(ids.map(\.absoluteString))
            while try query.step() {
                guard let audio = query.text(0), requested.contains(audio) else { continue }
                let slot = sqlite3_column_int64(query.handle, 1)
                slots.append(slot)
                originals[audio] = slot
            }
            let existing = ids.compactMap { originals[$0.absoluteString] }
            let update = try Statement(db, "UPDATE collection_items SET ordinal=? WHERE ordinal=? AND collection='playlist'")
            // Temporarily free occupied slots to keep the shared primary key unique.
            for (old, new) in zip(existing, slots) where old != new {
                try update.bind([String(-old), String(old)])
                try update.step()
            }
            for (old, new) in zip(existing, slots) where old != new {
                try update.bind([String(new), String(-old)])
                try update.step()
            }
        }
    }

    @discardableResult func insertItem(_ item: Episode, in collection: Collection) throws -> Int {
        let db = try database()
        let write = try Statement(db, "INSERT OR IGNORE INTO collection_items(collection,audio,payload) VALUES(?,?,?)")
        try write.bind([collection.rawValue, item.id.absoluteString, String(decoding: try encoder.encode(item), as: UTF8.self)])
        try write.step()
        return Int(sqlite3_changes(db))
    }

    @discardableResult func removeItem(_ id: URL, from collection: Collection) throws -> Int {
        let db = try database()
        let write = try Statement(db, "DELETE FROM collection_items WHERE collection=? AND audio=?")
        try write.bind([collection.rawValue, id.absoluteString])
        try write.step()
        return Int(sqlite3_changes(db))
    }

    func restoreHistory(defaults: UserDefaults, last: URL?) throws {
        let db = try database()
        try transaction(db) {
            guard try !Statement(db, "SELECT 1 FROM migration WHERE version=2").step() else { return }
            var legacy = defaults.dictionary(forKey: "episodePositions") as? [String: Double] ?? [:]
            if let last, legacy[last.absoluteString] == nil, defaults.object(forKey: "position") != nil {
                legacy[last.absoluteString] = defaults.double(forKey: "position")
            }
            var heard = Set(defaults.stringArray(forKey: "listenedEpisodes") ?? [])
            if let last, legacy[last.absoluteString, default: 0] > 0 { heard.insert(last.absoluteString) }
            let insert = try Statement(db, "INSERT OR IGNORE INTO history(audio,position,heard) VALUES(?,?,?)")
            for key in Set(legacy.keys).union(heard) {
                try insert.bind([key, String(legacy[key, default: 0]), heard.contains(key) ? "1" : "0"])
                try insert.step()
            }
            try Statement(db, "INSERT INTO migration VALUES(2)").step()
        }
        for key in ["position", "episodePositions", "listenedEpisodes"] { defaults.removeObject(forKey: key) }
    }

    func resumePositions(for ids: [URL]) throws -> [URL: Double] {
        guard !ids.isEmpty else { return [:] }
        let parameters = Array(repeating: "?", count: ids.count).joined(separator: ",")
        let query = try Statement(database(), "SELECT audio,position FROM history WHERE audio IN (\(parameters)) AND position>0")
        try query.bind(ids.map(\.absoluteString))
        var result: [URL: Double] = [:]
        while try query.step() {
            if let text = query.text(0), let url = URL(string: text) {
                result[url] = sqlite3_column_double(query.handle, 1)
            }
        }
        return result
    }

    func position(_ url: URL) throws -> Double {
        let query = try Statement(database(), "SELECT position FROM history WHERE audio=?")
        try query.bind([url.absoluteString])
        return try query.step() ? sqlite3_column_double(query.handle, 0) : 0
    }

    @discardableResult func savePosition(_ position: Double, for url: URL) throws -> Int {
        let db = try database()
        let write = try Statement(db, """
            INSERT INTO history(audio,position) VALUES(?,?) ON CONFLICT(audio) DO UPDATE SET
            position=excluded.position WHERE position<>excluded.position
            """)
        try write.bind([url.absoluteString, String(position)])
        try write.step()
        return Int(sqlite3_changes(db))
    }

    func hideFromRecent(_ url: URL) throws -> Bool {
        let db = try database()
        let insert = try Statement(db, "INSERT OR IGNORE INTO hidden_recent(audio) VALUES(?)")
        try insert.bind([url.absoluteString])
        try insert.step()
        return sqlite3_changes(db) == 1
    }

    func recentlyPlayed() throws -> [Episode] {
        try decoded(Statement(database(), "SELECT payload FROM recent_plays ORDER BY sequence DESC LIMIT 10"))
    }

    func markHeard(_ episode: Episode) throws -> Bool {
        let db = try database()
        return try transaction(db) {
            let write = try Statement(db, "INSERT INTO history(audio,heard) VALUES(?,1) ON CONFLICT(audio) DO UPDATE SET heard=1 WHERE heard=0")
            try write.bind([episode.id.absoluteString])
            try write.step()
            let newlyHeard = sqlite3_changes(db) == 1
            let recent = try Statement(db, "INSERT OR REPLACE INTO recent_plays(audio,payload) VALUES(?,?)")
            try recent.bind([episode.id.absoluteString, String(decoding: try encoder.encode(episode), as: UTF8.self)])
            try recent.step()
            try Statement(db, "DELETE FROM recent_plays WHERE sequence < (SELECT sequence FROM recent_plays ORDER BY sequence DESC LIMIT 1 OFFSET 9)").step()
            return newlyHeard
        }
    }

    func start(legacy: Data?) throws -> [FollowedPodcast] {
        let db = try database()
        try transaction(db) {
            guard try !Statement(db, "SELECT 1 FROM migration WHERE version=1").step() else { return }
            if let legacy {
                for podcast in try importLegacy(FollowedPodcast.self, data: legacy, source: "follows", db: db) {
                    try insertPodcast(podcast, db)
                }
            }
            try Statement(db, "INSERT INTO migration VALUES(1)").step()
        }
        return try podcasts(db)
    }

    private func podcasts(_ db: OpaquePointer) throws -> [FollowedPodcast] {
        // Keep only one preview per podcast for the player cover.
        let query = try Statement(db, """
            SELECT feed,title,(SELECT payload FROM episodes WHERE feed=podcasts.feed ORDER BY published DESC LIMIT 1)
            FROM podcasts ORDER BY rowid
            """)
        var result: [FollowedPodcast] = []
        while try query.step() {
            if let link = query.text(0), let url = URL(string: link), let title = query.text(1) {
                let preview = query.text(2).flatMap(decodeEpisode)
                result.append(FollowedPodcast(title: title, url: url, episodes: preview.map { [$0] } ?? []))
            }
        }
        return result
    }

    private func insertPodcast(_ podcast: FollowedPodcast, _ db: OpaquePointer) throws {
        let query = try Statement(db, "INSERT OR IGNORE INTO podcasts VALUES(?,?)")
        try query.bind([podcast.url.absoluteString, podcast.title])
        try query.step()
        _ = try merge(podcast.episodes, feed: podcast.url, db: db)
    }

    func setFollowed(_ followed: Bool, podcast: FollowedPodcast, validators: FeedValidators = FeedValidators()) throws -> [FollowedPodcast] {
        let db = try database()
        return try transaction(db) {
            if followed {
                try insertPodcast(podcast, db)
                try store(validators, for: podcast.url, db: db)
            }
            else {
                let query = try Statement(db, "DELETE FROM podcasts WHERE feed=?")
                try query.bind([podcast.url.absoluteString])
                try query.step()
            }
            return try podcasts(db)
        }
    }

    // RSS feeds are bounded; indexed identity lookups avoid decoding the archive.
    private func copyListeningState(from old: String, to new: String, db: OpaquePointer) throws {
        // Old downloads and playlist entries can still refer to the original URL.
        let history = try Statement(db, """
            INSERT INTO history(audio, position, heard)
            SELECT ?, position, heard FROM history WHERE audio=?
            ON CONFLICT(audio) DO UPDATE SET heard=MAX(history.heard, excluded.heard)
            """)
        try history.bind([new, old])
        try history.step()
        let hidden = try Statement(db, "INSERT OR IGNORE INTO hidden_recent SELECT ? FROM hidden_recent WHERE audio=?")
        try hidden.bind([new, old])
        try hidden.step()
    }

    private func merge(_ items: [Episode], feed: URL, db: OpaquePointer) throws -> Int {
        let lookup = try Statement(db, "SELECT rowid,payload FROM episodes WHERE feed=? AND audio=?")
        let byGUID = try Statement(db, "SELECT rowid,payload,audio FROM episodes WHERE feed=? AND guid=? LIMIT 2")
        let write = try Statement(db, """
            INSERT INTO episodes(rowid,feed,audio,guid,published,expires,payload) VALUES(?,?,?,?,?,?,?)
            ON CONFLICT(rowid) DO UPDATE SET audio=excluded.audio,guid=excluded.guid,
            published=excluded.published,expires=excluded.expires,payload=excluded.payload
            """)
        var count = 0
        let now = Date.now
        var seenGUIDs = Set<String>()
        let ambiguousGUIDs = Set(items.compactMap(\.guid).filter { !seenGUIDs.insert($0).inserted })
        for var item in items {
            var match = lookup
            try lookup.bind([feed.absoluteString, item.url.absoluteString])
            var exists = try lookup.step()
            if !exists, let guid = item.guid, !ambiguousGUIDs.contains(guid) {
                try byGUID.bind([feed.absoluteString, guid])
                exists = try byGUID.step()
                match = byGUID
            }
            var row = exists ? match.text(0) : nil
            var previous = match.text(1).flatMap(decodeEpisode)
            if exists, match === byGUID, let old = match.text(2) {
                // Publishers sometimes reuse GUIDs. Only transfer history for an unambiguous match.
                if try match.step() {
                    row = nil
                    previous = nil
                } else {
                    try copyListeningState(from: old, to: item.url.absoluteString, db: db)
                }
            }
            item.firstSeen = previous?.firstSeen ?? item.firstSeen ?? now
            item.feedURL = feed
            guard item != previous else { continue }
            let expires = Calendar.current.date(byAdding: .month, value: 1, to: item.published ?? item.firstSeen ?? now) ?? .distantFuture
            let payload = String(decoding: try encoder.encode(item), as: UTF8.self)
            try write.bind([row, feed.absoluteString, item.url.absoluteString, item.guid,
                            String((item.published ?? .distantPast).timeIntervalSince1970), String(expires.timeIntervalSince1970), payload])
            try write.step()
            count += 1
        }
        return count
    }

    func validators() throws -> [URL: FeedValidators] {
        let query = try Statement(database(), "SELECT feed,etag,modified FROM validators")
        var result: [URL: FeedValidators] = [:]
        while try query.step() {
            if let feed = query.text(0).flatMap(URL.init(string:)) {
                result[feed] = FeedValidators(etag: query.text(1), modified: query.text(2))
            }
        }
        return result
    }

    private func store(_ headers: FeedValidators, for feed: URL, db: OpaquePointer) throws {
        if headers == FeedValidators() {
            let remove = try Statement(db, "DELETE FROM validators WHERE feed=?")
            try remove.bind([feed.absoluteString])
            try remove.step()
        } else {
            let update = try Statement(db, """
                INSERT INTO validators VALUES(?,?,?) ON CONFLICT(feed) DO UPDATE SET
                etag=excluded.etag, modified=excluded.modified
                WHERE etag IS NOT excluded.etag OR modified IS NOT excluded.modified
                """)
            try update.bind([feed.absoluteString, headers.etag, headers.modified])
            try update.step()
        }
    }

    func apply(_ batches: [(URL, FeedContent)]) throws -> Int {
        let db = try database()
        return try transaction(db) {
            let followed = try Statement(db, "SELECT 1 FROM podcasts WHERE feed=?")
            var count = 0
            for (url, episodes) in batches {
                try followed.bind([url.absoluteString])
                if try followed.step() {
                    count += try merge(episodes.episodes, feed: url, db: db)
                    try store(episodes.validators, for: url, db: db)
                }
            }
            return count
        }
    }

    func episodes(for feed: URL, after cursor: Episode? = nil, limit: Int = 51) throws -> [Episode] {
        var sql = "SELECT payload FROM episodes WHERE feed=?"
        var values: [String?] = [feed.absoluteString]
        if let cursor {
            sql += " AND (published,audio)<(?,?)"
            values += [String((cursor.published ?? .distantPast).timeIntervalSince1970), cursor.url.absoluteString]
        }
        sql += " ORDER BY published DESC,audio DESC"
        let query = try Statement(database(), sql)
        try query.bind(values)
        return try decoded(query, limit: limit)
    }

    func recent(now: Date, limit: Int, after cursor: Episode? = nil) throws -> [Episode] {
        let seek = cursor == nil ? "" : "AND (-episodes.published,episodes.audio) > (CAST(? AS REAL),?)"
        let db = try database()
        let time = String(now.timeIntervalSince1970)
        // Bounded index probes avoid a full count. For a dense archive the
        // chronological index can stop as soon as the requested page is full.
        let dense = try Statement(db, """
            SELECT EXISTS(SELECT 1 FROM episodes WHERE expires>? LIMIT 1 OFFSET 255)
                OR EXISTS(SELECT 1 FROM history WHERE heard=1 LIMIT 1 OFFSET 255)
            """)
        try dense.bind([time])
        _ = try dense.step()
        let sparse = dense.text(0) == "0"
        let candidates = sparse ? """
            episodes.audio IN (
                SELECT audio FROM episodes WHERE expires>?
                UNION ALL SELECT audio FROM history WHERE heard=1)
            AND
            """ : ""
        let query = try Statement(db, """
            SELECT episodes.payload FROM episodes
            LEFT JOIN history ON history.audio=episodes.audio
            WHERE \(candidates) (episodes.expires>? OR history.heard=1) \(seek)
            AND NOT EXISTS (SELECT 1 FROM hidden_recent WHERE audio=episodes.audio)
            AND episodes.rowid=(SELECT e.rowid FROM episodes e WHERE e.audio=episodes.audio
                AND (e.expires>? OR history.heard=1) ORDER BY e.published DESC,e.feed LIMIT 1)
            ORDER BY -episodes.published,episodes.audio,episodes.feed
            """)
        var values: [String?] = sparse ? [time,time] : [time]
        if let cursor {
            values += [String(-(cursor.published ?? .distantPast).timeIntervalSince1970), cursor.url.absoluteString]
        }
        try query.bind(values + [time])
        return try decoded(query, limit: limit)
    }

    private func decodeEpisode(_ payload: String) -> Episode? {
        try? decoder.decode(Episode.self, from: Data(payload.utf8))
    }

    private func decoded(_ query: Statement, limit: Int = .max) throws -> [Episode] {
        var result: [Episode] = []
        while result.count < limit {
            guard try query.step() else { break }
            if let episode = query.text(0).flatMap(decodeEpisode) { result.append(episode) }
        }
        return result
    }
}