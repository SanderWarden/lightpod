import AVFoundation
import Foundation

@main struct QueueRegression {
    struct Failure: Error { let message: String }

    static func wait(_ message: String, until condition: () -> Bool) async throws {
        for _ in 0..<200 {
            if condition() { return }
            try await Task.sleep(for: .milliseconds(50))
        }
        throw Failure(message: message)
    }

    static func main() async throws {
        let directory = URL(fileURLWithPath: CommandLine.arguments[1])
        let file = directory.appending(path: "library.sqlite")
        let suite = "LightpodRegression-" + UUID().uuidString
        let defaults = UserDefaults(suiteName: suite)!
        defer { defaults.removePersistentDomain(forName: suite) }
        let archive = EpisodeArchive(file: file)
        let library = Library(defaults: defaults, archive: archive)
        await library.loadIfNeeded()
        let episodes = try ["A", "B", "C"].map { name in
            let url = directory.appending(path: name + ".wav")
            let format = AVAudioFormat(standardFormatWithSampleRate: 8000, channels: 1)!
            let audio = try AVAudioFile(forWriting: url, settings: format.settings)
            let buffer = AVAudioPCMBuffer(pcmFormat: format, frameCapacity: 160000)!
            buffer.frameLength = buffer.frameCapacity
            buffer.floatChannelData![0].update(repeating: 0, count: Int(buffer.frameLength))
            try audio.write(from: buffer)
            return Episode(title: name, show: "Fixture", url: url)
        }
        for item in episodes { await library.togglePlaylist(item) }
        let a = episodes[0], b = episodes[1], c = episodes[2]
        await library.prioritize(c, after: a.id)
        precondition(library.playlist == [a,c,b])
        library.clearPick(restoreOrder: true)
        precondition(library.playlist == episodes)
        await library.prioritize(c, after: a.id)
        library.reorderPlaylist(episodes, after: a.id)
        await library.flushQueueWrites()
        let downloaded = Downloads.location(b.id)
        try FileManager.default.createDirectory(at: downloaded.deletingLastPathComponent(), withIntermediateDirectories: true)
        try FileManager.default.copyItem(at: b.url, to: downloaded)
        defer { try? FileManager.default.removeItem(at: downloaded) }
        _ = try await archive.insertItem(b, in: .downloads)
        let reopened = Library(defaults: defaults, archive: EpisodeArchive(file: file))
        await reopened.loadIfNeeded()
        precondition(reopened.playlist == episodes && reopened.nextPick?.id == b.id)
        let player = AVPlayer()
        player.isMuted = true
        let model = Playback(player: player, history: archive, defaults: defaults)
        model.attach(reopened)
        model.select(a, from: .playlist)
        try await wait("first episode ready for seek") { model.canScrub }
        model.scrub(to: 12)
        model.select(b, from: .playlist)
        try await wait("second episode ready for seek") { model.canScrub }
        precondition(model.episode?.id == b.id && player.currentTime().seconds < 5)
        model.select(a, from: .playlist)
        try await wait("cached seek restored after switching back") {
            model.canScrub && player.currentTime().seconds >= 11
        }
        model.select(b, from: .playlist)
        try await wait("second episode restored") { model.canScrub }
        let feed = directory.appending(path: "feed.xml")
        let dated = episodes.map { episode in
            var item = episode
            item.published = .now
            return item
        }
        _ = try await archive.setFollowed(true, podcast: FollowedPodcast(title: "Fixture", url: feed, episodes: dated))
        let batch = FeedContent(episodes: dated, cover: nil, validators: .init())
        model.removeFromRecent(c)
        _ = try await archive.apply([(feed, batch)])
        try await wait("dismissal committed") { model.pendingDismissals.isEmpty }
        let refreshed = try await archive.recent(now: .now, limit: 50)
        precondition(refreshed.contains { $0.id == a.id } && !refreshed.contains { $0.id == c.id })
        precondition(reopened.savedIDs.contains(b.id) && FileManager.default.fileExists(atPath: downloaded.path))
        model.stopAtEpisodeEnd()
        NotificationCenter.default.post(name: AVPlayerItem.didPlayToEndTimeNotification, object: player.currentItem)
        try await wait("finished episode removed") { !reopened.playlist.contains(b) }
        try await wait("completed download cleaned up") { !reopened.savedIDs.contains(b.id) }
        precondition(!FileManager.default.fileExists(atPath: downloaded.path))
        await reopened.flushQueueWrites()
        precondition(!model.active && model.episode?.id == b.id && player.currentItem == nil)
        let recentArchive = EpisodeArchive(file: directory.appending(path: "recent.sqlite"))
        let played = (1...12).map { index in
            Episode(title: "Episode \(index)", show: "Fixture", url: directory.appending(path: "\(index).wav"))
        }
        for item in played { _ = try await recentArchive.markHeard(item) }
        _ = try await recentArchive.markHeard(played[3])
        let history = try await recentArchive.recentlyPlayed()
        precondition(history == [played[3]] + played.suffix(10).reversed().filter { $0.id != played[3].id })
        print("Passed queue cancellation, reorder and restart, seek and switch, and sleep at episode end.")
    }
}
