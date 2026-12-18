import AVFoundation
import MediaPlayer
import Observation
import os

@MainActor @Observable final class Playback {
    enum SleepTimer: Equatable {
        case deadline(Date)
        case episodeEnd
    }

    private(set) var sleepTimer: SleepTimer?
    @ObservationIgnored private var sleepTask: Task<Void, Never>?

    func setSleepTimer(minutes: Int) {
        cancelSleepTimer()
        let seconds = minutes * 60
        sleepTimer = .deadline(Date.now.addingTimeInterval(Double(seconds)))
        sleepTask = Task { [weak self] in
            do { try await Task.sleep(for: .seconds(seconds)) } catch { return }
            guard let self, !Task.isCancelled else { return }
            self.cancelSleepTimer()
            self.resumeAfterInterruption = false
            self.pause()
        }
    }

    func stopAtEpisodeEnd() {
        cancelSleepTimer()
        sleepTimer = .episodeEnd
    }

    func cancelSleepTimer() {
        sleepTask?.cancel()
        sleepTask = nil
        sleepTimer = nil
    }

    private(set) var episode: Episode?
    private(set) var active = false
    private(set) var playbackFailed = false
    private let startupLog = OSSignposter(subsystem: "nl.sandergrootendorst.lightpod", category: "Playback")
    @ObservationIgnored private var startInterval: OSSignpostIntervalState?
    @ObservationIgnored private var rowTapInterval: OSSignpostIntervalState?
    private(set) var showsStarting = false
    private var startupTask: Task<Void, Never>?
    var message: String?
    nonisolated enum Source: Codable, Equatable {
        case recent, playlist, downloads
        case feed(URL), downloadedShow(URL?, String), preview(UUID)

        var isPreview: Bool {
            if case .preview = self { return true }
            return false
        }
    }

    nonisolated private struct Session: Codable {
        let episode: Episode
        let source: Source
    }
    private(set) var source: Source?
    private weak var library: Library?
    private var preview: [Episode] = []
    private let sessionStore = DispatchQueue(label: "Lightpod.playback-storage", qos: .utility)
    private var stallTask: Task<Void, Never>?
    private var advanceTask: Task<Void, Never>?
    private let player: AVPlayer
    private(set) var recentPlaysVersion = 0
    private(set) var historyVersion = 0
    private var nextAfterRemoval: URL?
    private(set) var resumePositions: [URL: Double] = [:]
    private var lastMarked: URL?
    private(set) var remainingMinutes: Int?
    private(set) var durationSeconds: Double?
    private(set) var elapsedSeconds = 0.0
    private var isVisible = false
    private static let checkpointInterval = 300.0

    func scrub(to seconds: Double) {
        guard restored, let durationSeconds, seconds.isFinite else { return }
        seek(min(durationSeconds, max(0, seconds)))
    }

    var canScrub: Bool { restored && durationSeconds != nil }

    @ObservationIgnored private var timeObserver: Any?
    private var durationObservation: NSKeyValueObservation?
    private var playingObservation: NSKeyValueObservation?
    private var status: NSKeyValueObservation?
    private var notifications: [NSObjectProtocol] = []
    #if os(iOS) || os(visionOS)
    private let sessionQueue = DispatchQueue(label: "Lightpod.audio-session", qos: .userInitiated)
    private var activationRequest: UUID?
    #endif
    private var sessionReady = false
    private var seekRequest: UUID?
    private var requestedPosition: Double?
    private var restored = false
    private let history: EpisodeArchive
    private let defaults: UserDefaults
    private var historyTask: Task<Void, Never>?
    private var historyReady = false
    private var offsetReady = false
    private var savedOffset = 0.0
    private var selection = UUID()
    private var offset: Double
    private var resumeAfterInterruption = false

    init(player: AVPlayer = AVPlayer(), history: EpisodeArchive = EpisodeArchive(), defaults: UserDefaults = .standard) {
        self.player = player
        self.history = history
        self.defaults = defaults
        episode = defaults.data(forKey: "episode").flatMap { try? JSONDecoder().decode(Episode.self, from: $0) }
        if let data = defaults.data(forKey: "playbackSession"),
           let session = try? JSONDecoder().decode(Session.self, from: data) {
            episode = session.episode
            source = session.source
        }
        offset = 0
        let last = episode?.id
        historyTask = Task { [weak self, history] in
            do {
                try await history.restoreHistory(defaults: defaults, last: last)
                self?.historyVersion += 1
                self?.historyReady = true

            } catch { self?.message = "Couldn’t open your listening history." }
        }
        restoreOffset()
        playingObservation = player.observe(\.timeControlStatus, options: [.new]) { [weak self] _, _ in
            Task { @MainActor [weak self] in
                guard let self, self.player.timeControlStatus == .playing, let episode = self.episode else { return }
                self.stallTask?.cancel()
                self.stallTask = nil
                self.endStartupInterval("playing")
                self.finishStartup()
                self.markListened(episode)
            }
        }
        let center = MPRemoteCommandCenter.shared()
        command(center.playCommand) { $0.play() }
        command(center.pauseCommand) { $0.pause() }
        command(center.togglePlayPauseCommand) { $0.toggle() }
        center.skipBackwardCommand.preferredIntervals = [15]
        center.skipForwardCommand.preferredIntervals = [15]
        command(center.skipForwardCommand) { $0.forward() }
        command(center.skipBackwardCommand) { $0.rewind() }
        observe(AVPlayerItem.didPlayToEndTimeNotification) { model, note in
            guard let item = note.object as? AVPlayerItem, item === model.player.currentItem else { return }
            guard let finished = model.episode else { return }
            let playlistNext = model.source == .playlist ? model.playlistSuccessor(after: finished) : nil
            model.removeFromRecent(finished)
            if let library = model.library {
                Task { await library.removeFromPlaylist(finished) }
            }
            let continuing = model.sleepTimer != .episodeEnd && model.source != nil
            model.stopPlayback(keepSession: continuing)
            model.offset = 0
            model.storeOffset()
            model.unload()
            if model.sleepTimer == .episodeEnd {
                model.cancelSleepTimer()
                return
            }
            guard let source = model.source, let current = model.episode else { return }
            model.advanceTask = Task { [weak model] in
                do {
                    if let queued = model?.queuedNext {
                        guard !Task.isCancelled else { return }
                        model?.select(queued, from: .playlist)
                        return
                    }
                    let next = source == .playlist ? playlistNext : try await model?.successor(after: current, from: source)
                    guard !Task.isCancelled else { return }
                    guard let next, next.id != current.id else {
                        model?.pause()
                        return
                    }
                    model?.select(next, from: source)
                } catch {
                    if !Task.isCancelled { model?.pause(); model?.message = "Couldn’t load the next episode." }
                }
            }
        }
        observe(AVPlayerItem.playbackStalledNotification) { model, note in
            guard model.active, let item = note.object as? AVPlayerItem,
                  item === model.player.currentItem, model.stallTask == nil else { return }
            model.stallTask = Task { [weak model] in
                do { try await Task.sleep(for: .seconds(8)) } catch { return }
                guard let model else { return }
                model.stallTask = nil
                if model.active, model.player.currentItem === item, model.player.timeControlStatus != .playing {
                    model.fail()
                }
            }
        }
        observe(AVPlayerItem.failedToPlayToEndTimeNotification) { model, note in
            guard let item = note.object as? AVPlayerItem, item === model.player.currentItem else { return }
            model.fail()
        }
        #if os(iOS) || os(visionOS)
        observe(AVAudioSession.interruptionNotification) { model, note in
            guard let raw = note.userInfo?[AVAudioSessionInterruptionTypeKey] as? UInt else { return }
            if raw == AVAudioSession.InterruptionType.began.rawValue {
                model.resumeAfterInterruption = model.active
                model.pause()
            } else if model.resumeAfterInterruption {
                model.resumeAfterInterruption = false
                let options = note.userInfo?[AVAudioSessionInterruptionOptionKey] as? UInt ?? 0
                if AVAudioSession.InterruptionOptions(rawValue: options).contains(.shouldResume) { model.play() }
            }
        }
        observe(AVAudioSession.routeChangeNotification) { model, note in
            if note.userInfo?[AVAudioSessionRouteChangeReasonKey] as? UInt == AVAudioSession.RouteChangeReason.oldDeviceUnavailable.rawValue {
                model.resumeAfterInterruption = false
                model.pause()
            }
        }
        #endif
    }

    private func observe(_ name: Notification.Name, action: @escaping @MainActor (Playback, Notification) -> Void) {
        notifications.append(NotificationCenter.default.addObserver(forName: name, object: nil, queue: .main) { [weak self] note in
            MainActor.assumeIsolated { if let self { action(self, note) } }
        })
    }

    private func command(_ command: MPRemoteCommand, action: @escaping @MainActor (Playback) -> Void) {
        command.addTarget { [weak self] _ in
            Task { @MainActor [weak self] in if let self { action(self) } }
            return .success
        }
    }

    private var positionOrder: [URL] = []
    private func cachePosition(_ seconds: Double, for id: URL) {
        if resumePositions[id] == nil {
            if positionOrder.count >= 512 {
                if positionOrder.first == episode?.id { positionOrder.append(positionOrder.removeFirst()) }
                resumePositions.removeValue(forKey: positionOrder.removeFirst())
            }
            positionOrder.append(id)
        }
        resumePositions[id] = seconds
    }

    private var pendingPositions = Set<URL>()
    private var positionRead: Task<Void, Never>?

    func requestPosition(for id: URL) {
        guard resumePositions[id] == nil else { return }
        pendingPositions.insert(id)
        guard positionRead == nil else { return }
        let precedingHistory = historyTask
        positionRead = Task {
            await precedingHistory?.value
            await Task.yield()
            defer { positionRead = nil }
            while !pendingPositions.isEmpty {
                let ids = Array(pendingPositions.prefix(100))
                pendingPositions.subtract(ids)
                guard let positions = try? await history.resumePositions(for: ids) else { continue }
                for id in ids where resumePositions[id] == nil {
                    cachePosition(positions[id] ?? 0, for: id)
                }
            }
        }
    }

    private(set) var localFileFailed = false
    private var streamInstead = false

    func streamEpisode() {
        streamInstead = true
        play()
    }

    func downloadAgain() async {
        guard let episode, let library else { return }
        let current = selection
        if await library.download(episode, replacing: true), selection == current, localFileFailed, !active {
            streamInstead = false
            play()
        }
    }

    var queuedNextID: URL? { library?.nextPick?.id }
    var playlistAnchor: URL? { source == .playlist ? episode?.id : nil }

    func playNext(_ chosen: Episode) async {
        guard chosen.id != episode?.id else { return }
        await library?.prioritize(chosen, after: playlistAnchor)
    }

    private var queuedNext: Episode? {
        guard let queuedNextID else { return nil }
        return library?.playlist.first { $0.id == queuedNextID }
    }

    func upcomingEpisode() async -> Episode? {
        if let queuedNext { return queuedNext }
        guard let episode, let source else { return nil }
        return try? await successor(after: episode, from: source)
    }

    func attach(_ library: Library) {
        self.library = library
        library.willRemovePlaylistItem = { [weak self] removed, next in
            guard let self else { return }
            guard self.source == .playlist else { return }
            if self.episode?.id == removed || self.nextAfterRemoval == removed {
                self.nextAfterRemoval = next
            }
        }
    }

    func selectPreview(_ episode: Episode, episodes: [Episode]) {
        let interval = beginStartup(for: episode)
        let token: UUID
        if case let .preview(existing) = source, preview == episodes {
            token = existing
        } else {
            token = UUID()
            preview = episodes
        }
        select(episode, from: .preview(token), interval: interval, snapshot: episodes)
    }

    nonisolated private static func previewFile(_ token: UUID) -> URL {
        URL.applicationSupportDirectory.appending(path: "show-queue-" + token.uuidString)
    }

    @concurrent private static func readPreview(_ token: UUID) async throws -> [Episode] {
        try JSONDecoder().decode([Episode].self, from: Data(contentsOf: previewFile(token)))
    }

    private func playlistSuccessor(after current: Episode) -> Episode? {
        guard let library else { return nil }
        if library.playlistIDs.contains(current.id) {
            return Self.successor(of: current, in: library.playlist)
        }
        return library.playlist.first { $0.id == nextAfterRemoval }
    }

    private func successor(after current: Episode, from source: Source) async throws -> Episode? {
        guard let library else { return nil }
        switch source {
        case .playlist: return playlistSuccessor(after: current)
        case .downloads: return Self.successor(of: current, in: library.saved)
        case let .downloadedShow(feed, name):
            return Self.successor(of: current, in: library.downloads(for: feed, name: name, episodes: [current]))
        case .recent: return try await history.recent(now: .now, limit: 1, after: current).first
        case let .feed(url): return try await history.episodes(for: url, after: current, limit: 1).first
        case let .preview(token):
            if preview.isEmpty {
                let loaded = try await Self.readPreview(token)
                try Task.checkCancellation()
                guard self.source == source else { return nil }
                preview = loaded
            }
            return Self.successor(of: current, in: preview)
        }
    }

    static func successor(of current: Episode, in episodes: [Episode]) -> Episode? {
        guard let index = episodes.firstIndex(where: { $0.id == current.id }) else { return nil }
        return episodes.dropFirst(index + 1).first
    }

    func select(_ next: Episode, from newSource: Source) {
        select(next, from: newSource, interval: beginStartup(for: next), snapshot: nil)
    }

    private func select(_ next: Episode, from newSource: Source, interval: OSSignpostIntervalState?, snapshot: [Episode]?) {
        if queuedNextID == next.id { library?.clearPick(restoreOrder: false) }
        let changed = newSource != source || episode?.id != next.id
        if changed { nextAfterRemoval = nil }
        source = newSource
        if !newSource.isPreview { preview.removeAll() }
        if next.id != episode?.id {
            streamInstead = false
            localFileFailed = false
            if sleepTimer == .episodeEnd { cancelSleepTimer() }
            stopPlayback(keepSession: true)
            unload()
            episode = next
            restoreOffset()
        }
        start(interval: interval)
        guard changed else { return }
        let session = Session(episode: next, source: newSource)
        // Publish the session only after its snapshot exists. FIFO ordering keeps rapid taps in order.
        sessionStore.async { [weak self, defaults] in
            do {
                let previous = defaults.data(forKey: "playbackSession").flatMap { try? JSONDecoder().decode(Session.self, from: $0) }
                if let snapshot, case let .preview(token) = session.source, previous?.source != session.source {
                    try JSONEncoder().encode(snapshot).write(to: Self.previewFile(token), options: .atomic)
                }
                defaults.set(try JSONEncoder().encode(session), forKey: "playbackSession")
                defaults.removeObject(forKey: "episode")
                if case let .preview(token) = previous?.source, previous?.source != session.source {
                    try? FileManager.default.removeItem(at: Self.previewFile(token))
                }
            } catch {
                Task { @MainActor [weak self] in
                    guard self?.source == session.source, self?.episode?.id == next.id else { return }
                    self?.message = "Couldn’t save your listening queue."
                }
            }
        }
    }

    private(set) var pendingDismissals: Set<URL> = []

    func removeFromRecent(_ episode: Episode) {
        guard pendingDismissals.insert(episode.id).inserted else { return }
        enqueueHistory { [weak self] archive in
            defer {
                if let self {
                    self.pendingDismissals.remove(episode.id)
                    if self.pendingDismissals.isEmpty { self.historyVersion += 1 }
                }
            }
            _ = try await archive.hideFromRecent(episode.id)
        }
    }

    private func markListened(_ episode: Episode) {
        guard lastMarked != episode.id else { return }
        lastMarked = episode.id
        enqueueHistory { [weak self] archive in
            do {
                if try await archive.markHeard(episode) { self?.historyVersion += 1 }
                self?.recentPlaysVersion += 1
            } catch {
                if self?.lastMarked == episode.id { self?.lastMarked = nil }
                throw error
            }
        }
    }

    private func enqueueHistory(_ work: @escaping @MainActor (EpisodeArchive) async throws -> Void) {
        let previous = historyTask
        historyTask = Task { [weak self, history] in
            await previous?.value
            do { try await work(history) }
            catch { self?.message = "Couldn’t save your listening history." }
        }
    }

    private func restoreOffset() {
        selection = UUID()
        let current = selection
        offsetReady = false
        offset = 0
        guard let episode else { return }
        if historyReady, let cached = resumePositions[episode.id], cached.isFinite, cached >= 0 {
            offset = cached
            savedOffset = cached
            offsetReady = true
            return
        }
        enqueueHistory { [weak self] archive in
            guard let self, self.selection == current else { return }
            var position = 0.0
            if self.historyReady {
                do {
                    position = try await archive.position(episode.id)
                    if self.selection == current { self.cachePosition(position, for: episode.id) }
                }
                catch { self.message = "Couldn’t restore your listening position." }
            }
            guard self.selection == current else { return }
            self.offset = position
            self.savedOffset = position
            self.offsetReady = true
            if self.active && self.sessionReady { self.startPlayer(for: episode) }
        }
    }

    private func unload() {
        seekRequest = nil
        requestedPosition = nil
        durationObservation = nil
        remainingMinutes = nil
        durationSeconds = nil
        status = nil
        restored = false
        player.replaceCurrentItem(with: nil)
    }

    func toggle() { if active { pause() } else { play() } }

    func handleRowTap(_ episode: Episode, select: (Episode) -> Void) {
        rowTapInterval = beginStartup(for: episode)
        select(episode)
        if let unused = rowTapInterval {
            startupLog.endInterval("Play to player start", unused, "Unused selection")
            rowTapInterval = nil
        }
    }

    private func beginStartup(for episode: Episode) -> OSSignpostIntervalState? {
        if let interval = rowTapInterval {
            rowTapInterval = nil
            return interval
        }
        guard startupLog.isEnabled else { return nil }
        let media = library?.savedIDs.contains(episode.id) == true ? "download" : "stream"
        return startupLog.beginInterval("Play to player start", id: startupLog.makeSignpostID(), "Source: \(media, privacy: .public)")
    }

    func play() {
        guard let episode, !active else { return }
        start(interval: beginStartup(for: episode))
    }

    private func start(interval: OSSignpostIntervalState?) {
        advanceTask?.cancel()
        advanceTask = nil
        guard let episode, !active else {
            if let interval { startupLog.endInterval("Play to player start", interval, "Already active") }
            return
        }
        playbackFailed = false
        localFileFailed = false
        startInterval = interval
        active = true
        configureTimeObserver()
        startupTask = Task { [weak self] in
            do { try await Task.sleep(for: .milliseconds(500)) } catch { return }
            guard let self, self.active, self.player.timeControlStatus != .playing else { return }
            self.showsStarting = true
            do { try await Task.sleep(for: .milliseconds(14_500)) } catch { return }
            guard !Task.isCancelled, self.active, self.player.timeControlStatus != .playing else { return }
            self.fail()
        }
        message = nil
        #if os(iOS) || os(visionOS)
        if sessionReady {
            startPlayer(for: episode)
            return
        }
        if activationRequest != nil { return }
        let request = UUID()
        activationRequest = request
        // Serialize session changes so an earlier pause finishes before the next play.
        sessionQueue.async { @Sendable [weak self] in
            do {
                let session = AVAudioSession.sharedInstance()
                try session.setCategory(.playback, mode: .spokenAudio)
                try session.setActive(true)
                Task { @MainActor [weak self] in
                    guard let self, self.activationRequest == request else { return }
                    self.sessionReady = true
                    if self.active, let selected = self.episode { self.startPlayer(for: selected) }
                }
            } catch {
                Task { @MainActor [weak self] in
                    guard let self, self.activationRequest == request else { return }
                    self.fail()
                }
            }
        }
        #else
        sessionReady = true
        startPlayer(for: episode)
        #endif
    }

    private func startPlayer(for episode: Episode) {
        if let item = player.currentItem {
            if restored && item.status == .readyToPlay { player.play() }
            else { restoreIfReady(item) }
        } else {
            let local = Downloads.location(episode.url)
            let url = !streamInstead && FileManager.default.fileExists(atPath: local.path) ? local : episode.url
            let item = AVPlayerItem(url: url)
            item.canUseNetworkResourcesForLiveStreamingWhilePaused = false
            player.replaceCurrentItem(with: item)
            durationObservation = item.observe(\.duration, options: [.initial, .new]) { [weak self] _, _ in
                Task { @MainActor [weak self] in self?.updateRemaining() }
            }
            status = item.observe(\.status, options: [.initial, .new]) { [weak self] item, _ in
                Task { @MainActor [weak self] in
                    guard let self, self.player.currentItem === item else { return }
                    if item.status == .failed { self.fail() }
                    self.restoreIfReady(item)
                }
            }
        }
        updateNowPlaying()
    }

    private func restoreIfReady(_ item: AVPlayerItem) {
        guard active, sessionReady, offsetReady, item.status == .readyToPlay,
              !restored, seekRequest == nil else { return }
        if let target = requestedPosition ?? (offset > 0 ? offset : nil) {
            seek(target)
            return
        }
        restored = true
        configureTimeObserver()
        updateRemaining()
        player.play()
        updateNowPlaying()
    }

    private func endStartupInterval(_ outcome: String) {
        guard let startInterval else { return }
        startupLog.endInterval("Play to player start", startInterval, "Outcome: \(outcome, privacy: .public)")
        self.startInterval = nil
    }

    private func finishStartup() {
        startupTask?.cancel()
        startupTask = nil
        showsStarting = false
    }

    func pause() { stopPlayback(keepSession: false) }

    private func stopPlayback(keepSession: Bool) {
        stallTask?.cancel()
        stallTask = nil
        advanceTask?.cancel()
        advanceTask = nil
        endStartupInterval("cancelled")
        let cancellingStart = startupTask != nil
        finishStartup()
        active = false
        if !keepSession { sessionReady = false }
        player.pause()
        configureTimeObserver()
        updateRemaining()
        save()
        if cancellingStart { unload() }
        updateNowPlaying()
        #if os(iOS) || os(visionOS)
        if !keepSession && activationRequest != nil {
            activationRequest = nil
            sessionQueue.async { @Sendable in
                try? AVAudioSession.sharedInstance().setActive(false, options: .notifyOthersOnDeactivation)
            }
        }
        #endif
    }

    private func fail() {
        endStartupInterval("failed")
        localFileFailed = (player.currentItem?.asset as? AVURLAsset)?.url.isFileURL == true
        playbackFailed = true
        pause()
        unload()
        message = localFileFailed ? "Couldn’t play the downloaded file." : "Couldn’t play this episode. Check your connection and try again."
    }

    func save() {
        let seconds = player.currentTime().seconds
        if seekRequest != nil, let requestedPosition { offset = requestedPosition }
        else if restored && seconds.isFinite { offset = max(0, seconds) }
        storeOffset()
    }

    private func storeOffset() {
        guard offsetReady, let episode, savedOffset != offset else { return }
        let position = offset
        savedOffset = position
        cachePosition(position, for: episode.id)
        enqueueHistory { [weak self] archive in
            do {
                try await archive.savePosition(position, for: episode.id)
            }
            catch {
                if let self, self.resumePositions[episode.id] == position {
                    self.resumePositions.removeValue(forKey: episode.id)
                    self.positionOrder.removeAll { $0 == episode.id }
                    if self.episode?.id == episode.id { self.savedOffset = -.infinity }
                }
                throw error
            }
        }
    }

    func setVisible(_ visible: Bool) {
        guard visible != isVisible else { return }
        isVisible = visible
        if visible { updateRemaining() } else { save() }
        configureTimeObserver()
    }

    private func configureTimeObserver() {
        if let timeObserver {
            player.removeTimeObserver(timeObserver)
            self.timeObserver = nil
        }
        guard active, restored else { return }
        if isVisible {
            timeObserver = player.addPeriodicTimeObserver(forInterval: CMTime(value: 1, timescale: 1), queue: .main) { [weak self] _ in
                MainActor.assumeIsolated {
                    guard let self, self.active, self.restored, self.isVisible else { return }
                    let seconds = self.player.currentTime().seconds
                    guard seconds.isFinite else { return }
                    self.updateRemaining(position: seconds)
                    if seconds - self.offset >= Self.checkpointInterval { self.save() }
                }
            }
        } else {
            // A media-time boundary stays idle while playback is stalled.
            let boundary = CMTime(seconds: offset + Self.checkpointInterval, preferredTimescale: 600)
            timeObserver = player.addBoundaryTimeObserver(forTimes: [NSValue(time: boundary)], queue: .main) { [weak self] in
                MainActor.assumeIsolated {
                    guard let self, self.active, self.restored, !self.isVisible else { return }
                    self.save()
                    self.configureTimeObserver()
                }
            }
        }
    }

    private func updateRemaining(position: Double? = nil) {
        guard let duration = player.currentItem?.duration.seconds, duration.isFinite, duration > 0 else {
            remainingMinutes = nil
            durationSeconds = nil
            return
        }
        if durationSeconds != duration { durationSeconds = duration }
        let seconds = requestedPosition ?? position ?? (restored ? player.currentTime().seconds : offset)
        guard seconds.isFinite else { return }
        elapsedSeconds = max(0, seconds.rounded(.down))
        remainingMinutes = Int(exactly: ceil(max(0, duration - seconds) / 60))
    }

    func forward() {
        let current = requestedPosition ?? (restored ? player.currentTime().seconds : offset)
        guard current.isFinite else { return }
        let duration = player.currentItem?.duration.seconds
        seek(min(current + 15, duration.flatMap { $0.isFinite && $0 > 0 ? $0 : nil } ?? current + 15))
    }

    func rewind() { seek(max(0, (requestedPosition ?? (restored ? player.currentTime().seconds : offset)) - 15)) }

    private func seek(_ seconds: Double) {
        guard seconds.isFinite, episode != nil else { return }
        requestedPosition = seconds
        updateRemaining(position: seconds)
        guard offsetReady, let item = player.currentItem, item.status == .readyToPlay else { return }
        let request = UUID()
        seekRequest = request
        let target = CMTime(seconds: seconds, preferredTimescale: 600)
        player.seek(to: target, toleranceBefore: .zero, toleranceAfter: .zero) { [weak self] finished in
            Task { @MainActor [weak self] in
                guard let self, self.seekRequest == request, self.player.currentItem === item else { return }
                self.seekRequest = nil
                self.requestedPosition = nil
                let actual = self.player.currentTime().seconds
                guard finished, actual.isFinite else {
                    if !self.restored { self.fail(); return }
                    self.updateRemaining()
                    self.updateNowPlaying()
                    return
                }
                let starting = !self.restored
                self.restored = true
                self.offset = max(0, actual)
                self.storeOffset()
                if starting || !self.isVisible { self.configureTimeObserver() }
                self.updateRemaining()
                if starting && self.active && self.sessionReady { self.player.play() }
                self.updateNowPlaying()
            }
        }
        updateNowPlaying()
    }

    private func updateNowPlaying() {
        guard let episode else { return }
        let current = player.currentTime().seconds
        var info: [String: Any] = [
            MPMediaItemPropertyTitle: episode.title, MPMediaItemPropertyArtist: episode.show,
            MPNowPlayingInfoPropertyElapsedPlaybackTime: restored && current.isFinite ? current : offset,
            MPNowPlayingInfoPropertyPlaybackRate: active && restored ? 1.0 : 0.0
        ]
        if let duration = player.currentItem?.duration.seconds, duration.isFinite { info[MPMediaItemPropertyPlaybackDuration] = duration }
        MPNowPlayingInfoCenter.default().nowPlayingInfo = info
    }
}