import Foundation
import AVFoundation
import UniformTypeIdentifiers
import CryptoKit
import Observation

nonisolated enum Downloads {
    static func location(_ url: URL) -> URL {
        let key = SHA256.hash(data: Data(url.absoluteString.utf8)).map { String(format: "%02x", $0) }.joined()
        return URL.applicationSupportDirectory.appending(path: "Podcasts").appending(path: key).appendingPathExtension(url.pathExtension.isEmpty ? "mp3" : url.pathExtension)
    }

    @concurrent static func validate(_ file: URL, response: URLResponse, original: URL) async throws {
        // URLSession gives the temporary file a generic suffix. Give AVFoundation
        // a format hint without copying the downloaded audio.
        let mimeExtension = response.mimeType.flatMap { UTType(mimeType: $0) }
            .flatMap { $0.conforms(to: .audiovisualContent) ? $0.preferredFilenameExtension : nil }
        let suffix = mimeExtension ?? original.pathExtension
        let alias = file.deletingLastPathComponent().appending(path: UUID().uuidString).appendingPathExtension(suffix)
        try FileManager.default.linkItem(at: file, to: alias)
        defer { try? FileManager.default.removeItem(at: alias) }
        let asset = AVURLAsset(url: alias)
        guard try await asset.load(.isPlayable),
              !(try await asset.loadTracks(withMediaType: .audio)).isEmpty else {
            throw URLError(.cannotDecodeContentData)
        }
    }

    @concurrent static func install(_ temporaryFile: URL, for url: URL) async throws {
        let target = location(url)
        var directory = target.deletingLastPathComponent()
        try FileManager.default.createDirectory(at: directory, withIntermediateDirectories: true)
        var values = URLResourceValues()
        values.isExcludedFromBackup = true
        try directory.setResourceValues(values)
        if FileManager.default.fileExists(atPath: target.path) {
            _ = try FileManager.default.replaceItemAt(target, withItemAt: temporaryFile)
        } else {
            try FileManager.default.moveItem(at: temporaryFile, to: target)
        }
    }

    @concurrent static func remove(_ id: URL, archive: EpisodeArchive) async throws {
        let file = location(id)
        let staging = URL.temporaryDirectory.appending(path: UUID().uuidString)
        let exists = FileManager.default.fileExists(atPath: file.path)
        if exists { try FileManager.default.moveItem(at: file, to: staging) }
        do { try await archive.removeItem(id, from: .downloads) }
        catch {
            if exists { try FileManager.default.moveItem(at: staging, to: file) }
            throw error
        }
        if exists { try? FileManager.default.removeItem(at: staging) }
    }
}

nonisolated struct FollowedPodcast: Identifiable, Codable {
    let title: String
    let url: URL
    var episodes: [Episode]
    var id: URL { url }
}

@Observable final class Library {
    private(set) var follows: [FollowedPodcast] = []
    private(set) var archiveVersion = 0
    let archive: EpisodeArchive
    private(set) var savedVersion = 0
    private(set) var saved: [Episode] = [] { didSet { savedVersion += 1 } }
    private(set) var playlistVersion = 0
    private(set) var playlist: [Episode] = [] { didSet { playlistVersion += 1 } }
    private var downloadsByFeed: [URL: [Episode]] = [:]
    private var legacyByShow: [String: [Episode]] = [:]
    private var legacyByID: [URL: Episode] = [:]
    private var downloadOrder: [URL: Int] = [:]
    private var nextOrder = 0

    private func indexDownload(_ episode: Episode) {
        nextOrder += 1
        downloadOrder[episode.id] = nextOrder
        if let feed = episode.feedURL {
            downloadsByFeed[feed, default: []].append(episode)
        } else {
            legacyByShow[episode.show, default: []].append(episode)
            legacyByID[episode.id] = episode
        }
    }

    func downloads(for feed: URL?, name: String, episodes: [Episode]) -> [Episode] {
        let known = feed.flatMap { downloadsByFeed[$0] } ?? []
        guard !legacyByID.isEmpty else { return known.reversed() }
        var result = known
        var seen = Set(known.map(\.id))
        if !name.isEmpty {
            for item in legacyByShow[name] ?? [] where seen.insert(item.id).inserted { result.append(item) }
        }
        for episode in episodes {
            if let item = legacyByID[episode.id], seen.insert(item.id).inserted { result.append(item) }
        }
        return result.sorted { downloadOrder[$0.id, default: 0] > downloadOrder[$1.id, default: 0] }
    }

    private(set) var savedIDs = Set<URL>()
    private(set) var playlistIDs = Set<URL>()
    private(set) var busy = Set<URL>()
    var message: String?
    var refreshing = false
    private let defaults: UserDefaults

    init(defaults: UserDefaults = .standard, archive: EpisodeArchive = EpisodeArchive()) {
        self.archive = archive
        self.defaults = defaults
    }

    private(set) var collectionsReady = false
    private(set) var isLoaded = false
    private(set) var loadError: String?
    private var loading = false

    func loadIfNeeded() async {
        guard !isLoaded, !loading else { return }
        loading = true
        loadError = nil
        defer { loading = false }
        let snapshot: (saved: [Episode], playlist: [Episode])
        do {
            follows = try await archive.start(legacy: defaults.data(forKey: "follows"))
            defaults.removeObject(forKey: "follows")
            snapshot = try await archive.restoreCollections(defaults: defaults)
            nextPick = try await archive.nextPick(legacy: defaults.string(forKey: "queuedNextID"))
            defaults.removeObject(forKey: "queuedNextID")
            saved = await Self.availableDownloads(snapshot.saved)
            let migrated = try await archive.migrateDownloadedPlaylistItems(saved)
            playlist = snapshot.playlist + migrated
            playlistIDs = Set(playlist.map(\.id))
            collectionsReady = true
            let available = Set(saved.map(\.id))
            for missing in snapshot.saved where !available.contains(missing.id) {
                do { try await archive.removeItem(missing.id, from: .downloads) }
                catch { message = "Couldn’t clean up a missing download." }
            }
        } catch {
            loadError = "Couldn’t open your episode library. " + error.localizedDescription
            return
        }
        savedIDs = Set(saved.map(\.id))
        for item in saved.reversed() { indexDownload(item) }
        isLoaded = true
    }

    @concurrent private static func availableDownloads(_ entries: [Episode]) async -> [Episode] {
        var saved = entries
        if !saved.isEmpty {
            let directory = URL.applicationSupportDirectory.appending(path: "Podcasts")
            if let files = try? FileManager.default.contentsOfDirectory(atPath: directory.path) {
                let names = Set(files)
                saved.removeAll { !names.contains(Downloads.location($0.url).lastPathComponent) }
            } else {
                saved.removeAll { item in
                    do {
                        _ = try Downloads.location(item.url).resourceValues(forKeys: [.isRegularFileKey])
                        return false
                    } catch let error as CocoaError {
                        return error.code == .fileReadNoSuchFile || error.code == .fileNoSuchFile
                    } catch {
                        return false
                    }
                }
            }
        }
        return saved
    }

    private(set) var nextPick: EpisodeArchive.NextPick?
    private var orderWrite: Task<Void, Never>?
    private var orderRevision = 0
    private var queueNeedsReload = false
    var willRemovePlaylistItem: ((URL, URL?) -> Void)?

    @discardableResult private func applyQueue(_ order: [Episode], pick: EpisodeArchive.NextPick?,
                                               adding: Episode? = nil, removing: URL? = nil) -> Task<Void, Never> {
        playlist = order
        playlistIDs = Set(order.map(\.id))
        nextPick = pick
        orderRevision += 1
        let revision = orderRevision
        let previous = orderWrite
        let task = Task {
            await previous?.value
            if !queueNeedsReload {
                do {
                    try await archive.saveQueue(order.map(\.id), pick: pick, adding: adding, removing: removing)
                } catch {
                    queueNeedsReload = true
                    message = "Couldn’t save your playlist."
                }
            }
            if queueNeedsReload, revision == orderRevision {
                do {
                    let snapshot = try await archive.restoreCollections(defaults: defaults)
                    let savedPick = try await archive.nextPick()
                    guard revision == orderRevision else { return }
                    playlist = snapshot.playlist
                    playlistIDs = Set(playlist.map(\.id))
                    nextPick = savedPick
                    queueNeedsReload = false
                } catch { message = "Couldn’t reload your playlist." }
            }
            if revision == orderRevision { orderWrite = nil }
        }
        orderWrite = task
        return task
    }

    func flushQueueWrites() async { await orderWrite?.value }

    func reorderPlaylist(_ ordered: [Episode], after current: URL?) {
        guard ordered != playlist else { return }
        let index = current.flatMap { id in ordered.firstIndex { $0.id == id } }
        let next = ordered.dropFirst(index.map { $0 + 1 } ?? 0).first
        let pick = nextPick.flatMap { _ in next.map { EpisodeArchive.NextPick(id: $0.id, originalIndex: nil) } }
        applyQueue(ordered, pick: pick)
    }

    func prioritize(_ chosen: Episode, after current: URL?) async {
        guard collectionsReady, nextPick?.id != chosen.id else { return }
        var order = normalQueue
        let original = order.firstIndex { $0.id == chosen.id }
        if let original { order.remove(at: original) }
        let index = current.flatMap { id in order.firstIndex { $0.id == id } }
        order.insert(chosen, at: index.map { $0 + 1 } ?? 0)
        await applyQueue(order, pick: .init(id: chosen.id, originalIndex: original ?? order.count - 1),
                         adding: playlistIDs.contains(chosen.id) ? nil : chosen).value
    }

    private var normalQueue: [Episode] {
        var order = playlist
        if let pick = nextPick, let original = pick.originalIndex,
           let index = order.firstIndex(where: { $0.id == pick.id }) {
            let item = order.remove(at: index)
            order.insert(item, at: min(max(0, original), order.count))
        }
        return order
    }

    func clearPick(restoreOrder: Bool) {
        guard nextPick != nil else { return }
        applyQueue(restoreOrder ? normalQueue : playlist, pick: nil)
    }

    func removeFromPlaylist(_ episode: Episode) async {
        guard let index = playlist.firstIndex(where: { $0.id == episode.id }) else { return }
        willRemovePlaylistItem?(episode.id, playlist.dropFirst(index + 1).first?.id)
        var order = playlist
        order.remove(at: index)
        var pick = nextPick?.id == episode.id ? nil : nextPick
        if let saved = pick, let original = saved.originalIndex,
           let removed = normalQueue.firstIndex(where: { $0.id == episode.id }), removed < original {
            pick = .init(id: saved.id, originalIndex: original - 1)
        }
        await applyQueue(order, pick: pick, removing: episode.id).value
    }

    func togglePlaylist(_ episode: Episode) async {
        guard collectionsReady else { return }
        if playlistIDs.contains(episode.id) { await removeFromPlaylist(episode) }
        else { await addToPlaylist(episode) }
    }

    func addToPlaylist(_ episode: Episode) async {
        guard collectionsReady, !playlistIDs.contains(episode.id) else { return }
        await applyQueue(playlist + [episode], pick: nextPick, adding: episode).value
    }

    func toggle(_ url: URL, title: String, episodes: [Episode], validators: FeedValidators = FeedValidators()) async {
        let follow = !follows.contains { $0.url == url }
        do {
            follows = try await archive.setFollowed(follow, podcast: FollowedPodcast(title: title, url: url, episodes: episodes), validators: validators)
            archiveVersion += 1
        } catch { message = error.localizedDescription }
    }

    private var refreshTask: Task<Void, Never>?

    func pullToRefresh() async {
        guard !follows.isEmpty else { return }
        if refreshTask == nil { toggleRefresh() }
        await refreshTask?.value
    }

    func toggleRefresh() {
        if let refreshTask {
            refreshTask.cancel()
            return
        }
        refreshing = true
        message = nil
        refreshTask = Task {
            await refresh { url, headers in try await Catalog.episodes(url, validators: headers) }
            refreshing = false
            refreshTask = nil
        }
    }

    private struct RefreshResult: Sendable {
        let podcast: FollowedPodcast
        let feed: FeedContent?
        let failed: Bool
    }

    func refresh(fetch: @escaping @Sendable (URL, FeedValidators) async throws -> FeedContent?) async {
        let headers: [URL: FeedValidators]
        do { headers = try await archive.validators() }
        catch { message = error.localizedDescription; return }
        var pending = Dictionary(grouping: follows) { $0.url.host?.lowercased() ?? "" }
        var hosts = Array(pending.keys)
        var batches: [(URL, FeedContent)] = []

        await withTaskGroup(of: RefreshResult.self) { group in
            var running = 0
            while true {
                while running < 3, !Task.isCancelled, let host = hosts.popLast() {
                    guard let podcast = pending[host]?.popLast() else { continue }
                    running += 1
                    group.addTask {
                        do {
                            let feed = try await fetch(podcast.url, headers[podcast.url] ?? FeedValidators())
                            return RefreshResult(podcast: podcast, feed: feed, failed: false)
                        } catch {
                            return RefreshResult(podcast: podcast, feed: nil, failed: !Task.isCancelled)
                        }
                    }
                }
                guard let result = await group.next() else { break }
                running -= 1
                let url = result.podcast.url
                let host = url.host?.lowercased() ?? ""
                if pending[host]?.isEmpty == false { hosts.append(host) }
                if result.failed { message = "Couldn’t refresh episodes for \(result.podcast.title)." }
                if let feed = result.feed {
                    batches.append((url, feed))
                }
                if batches.count == 5 {
                    await commitRefresh(batches)
                    batches.removeAll(keepingCapacity: true)
                }
            }
        }
        if !batches.isEmpty { await commitRefresh(batches) }
    }

    private func commitRefresh(_ batches: [(URL, FeedContent)]) async {
        do {
            if try await archive.apply(batches) > 0 { archiveVersion += 1 }
        } catch { message = error.localizedDescription }
    }

    private(set) var failedDownloads = Set<URL>()

    func queueForListening(_ episode: Episode) async {
        await addToPlaylist(episode)
        if playlistIDs.contains(episode.id) { await download(episode) }
    }

    private var downloading = Set<URL>()
    private var finishedWhileDownloading = Set<URL>()

    func finishListening(_ episode: Episode) async {
        if downloading.contains(episode.id) { finishedWhileDownloading.insert(episode.id) }
        await removeFromPlaylist(episode)
        if savedIDs.contains(episode.id) { await remove(episode) }
    }

    @discardableResult func download(_ episode: Episode, replacing: Bool = false) async -> Bool {
        guard isLoaded, replacing || !savedIDs.contains(episode.id), busy.insert(episode.id).inserted else { return false }
        let shouldEnqueue = !replacing && !playlistIDs.contains(episode.id)
        downloading.insert(episode.id)
        defer {
            downloading.remove(episode.id)
            busy.remove(episode.id)
            if finishedWhileDownloading.remove(episode.id) != nil && savedIDs.contains(episode.id) {
                Task { await remove(episode) }
            }
        }
        do {
            let (temp, response) = try await URLSession.shared.download(from: episode.url)
            guard let http = response as? HTTPURLResponse, http.statusCode == 200 else { throw URLError(.badServerResponse) }
            try await Downloads.validate(temp, response: response, original: episode.url)
            var item = episode
            item.firstSeen = item.firstSeen ?? .now
            // Record the destination first. On restart the normal library check keeps
            // a completed move or clears a record whose file never arrived.
            let inserted = try await archive.insertItem(item, in: .downloads)
            do {
                try await Downloads.install(temp, for: item.url)
            } catch {
                if inserted > 0 { try await archive.removeItem(item.id, from: .downloads) }
                throw error
            }
            if savedIDs.insert(episode.id).inserted {
                saved.insert(item, at: 0)
                indexDownload(item)
            }
            if shouldEnqueue && !finishedWhileDownloading.contains(item.id) { await addToPlaylist(item) }
            failedDownloads.remove(episode.id)
            return true
        } catch {
            failedDownloads.insert(episode.id)
            message = "Couldn’t download “\(episode.title)”. Try again."
            return false
        }
    }

    func remove(_ episode: Episode) async {
        guard isLoaded, busy.insert(episode.id).inserted else { return }
        defer { busy.remove(episode.id) }
        do {
            try await Downloads.remove(episode.id, archive: archive)
            if let item = saved.first(where: { $0.id == episode.id }) {
                if let feed = item.feedURL {
                    downloadsByFeed[feed]?.removeAll { $0.id == item.id }
                } else {
                    legacyByShow[item.show]?.removeAll { $0.id == item.id }
                    legacyByID.removeValue(forKey: item.id)
                }
                downloadOrder.removeValue(forKey: item.id)
            }
            savedIDs.remove(episode.id)
            saved.removeAll { $0.id == episode.id }
        } catch { message = "Couldn’t remove the download." }
    }

}
