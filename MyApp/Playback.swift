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
    private(set) var showsStarting = false
    private var startupTask: Task<Void, Never>?
    var message: String?
    enum Source: Codable, Equatable {
        case recent, playlist, downloads
        case feed(URL), downloadedShow(URL?, String), preview(UUID)

        var isPreview: Bool {
            if case .preview = self { return true }
            return false
        }
    }

    private struct Session: Codable {
        let episode: Episode
        let source: Source
    }
    private var source: Source?
    private weak var library: Library?
    private var preview: [Episode] = []
    private var stallTask: Task<Void, Never>?
    private var advanceTask: Task<Void, Never>?
    private let player = AVPlayer()
    private(set) var historyVersion = 0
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
    private var restored = false
    private let history = EpisodeArchive()
    private var historyTask: Task<Void, Never>?
    private var historyReady = false
    private var offsetReady = false
    private var savedOffset = 0.0
    private var selection = UUID()
    private var offset: Double
    private var resumeAfterInterruption = false

    init() {
        let defaults = UserDefaults.standard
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
                try await history.restoreHistory(defaults: .standard, last: last)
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
            guard note.object as? AVPlayerItem === model.player.currentItem else { return }
            if let finished = model.episode { model.removeFromRecent(finished) }
            model.pause()
            model.seek(0)
            model.unload()
            if model.sleepTimer == .episodeEnd {
                model.cancelSleepTimer()
                return
            }
            guard let source = model.source, let current = model.episode else { return }
            model.advanceTask = Task { [weak model] in
                do {
                    let next = try await model?.successor(after: current, from: source)
                    guard !Task.isCancelled, let next, next.id != current.id else { return }
                    model?.select(next, from: source)
                } catch {
                    if !Task.isCancelled { model?.message = "Couldn’t load the next episode." }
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
            guard note.object as? AVPlayerItem === model.player.currentItem else { return }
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
            if note.userInfo?[AVAudioSessionRouteChangeReasonKey] as? UInt == AVAudioSession.RouteChangeReason.oldDeviceUnavailable.rawValue { model.pause() }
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

    func attach(_ library: Library) {
        self.library = library
    }

    func selectPreview(_ episode: Episode, episodes: [Episode]) {
        let token = UUID()
        preview = episodes
        let file = previewFile(token)
        do {
            try JSONEncoder().encode(episodes).write(to: file, options: .atomic)
        } catch { message = "Couldn’t save the show queue." }
        select(episode, from: .preview(token))
    }

    private func previewFile(_ token: UUID) -> URL {
        URL.applicationSupportDirectory.appending(path: "show-queue-" + token.uuidString)
    }

    private func successor(after current: Episode, from source: Source) async throws -> Episode? {
        guard let library else { return nil }
        switch source {
        case .playlist: return Self.successor(of: current, in: library.playlist)
        case .downloads: return Self.successor(of: current, in: library.saved)
        case let .downloadedShow(feed, name):
            return Self.successor(of: current, in: library.downloads(for: feed, name: name, episodes: [current]))
        case .recent: return try await history.recent(now: .now, limit: 1, after: current).first
        case let .feed(url): return try await history.episodes(for: url, after: current, limit: 1).first
        case let .preview(token):
            if preview.isEmpty {
                preview = try JSONDecoder().decode([Episode].self, from: Data(contentsOf: previewFile(token)))
            }
            return Self.successor(of: current, in: preview)
        }
    }

    static func successor(of current: Episode, in episodes: [Episode]) -> Episode? {
        guard let index = episodes.firstIndex(where: { $0.id == current.id }) else { return nil }
        return episodes.dropFirst(index + 1).first
    }

    func select(_ next: Episode, from newSource: Source) {
        let oldSource = source
        if newSource != source || episode?.id != next.id {
            if let data = try? JSONEncoder().encode(Session(episode: next, source: newSource)) {
                UserDefaults.standard.set(data, forKey: "playbackSession")
                UserDefaults.standard.removeObject(forKey: "episode")
            }
        }
        source = newSource
        if case let .preview(token) = oldSource, oldSource != newSource {
            try? FileManager.default.removeItem(at: previewFile(token))
            if !newSource.isPreview { preview.removeAll() }
        }
        if next.id != episode?.id {
            if sleepTimer == .episodeEnd { cancelSleepTimer() }
            pause()
            unload()
            episode = next
            restoreOffset()
            save()
        }
        play()
    }

    func removeFromRecent(_ episode: Episode) {
        enqueueHistory { [weak self] archive in
            if try await archive.hideFromRecent(episode.id) { self?.historyVersion += 1 }
        }
    }

    private func markListened(_ episode: Episode) {
        guard lastMarked != episode.id else { return }
        lastMarked = episode.id
        enqueueHistory { [weak self] archive in
            do {
                if try await archive.markHeard(episode.id) { self?.historyVersion += 1 }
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
        enqueueHistory { [weak self] archive in
            guard let self, self.selection == current else { return }
            var position = 0.0
            if self.historyReady {
                do { position = try await archive.position(episode.id) }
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
        durationObservation = nil
        remainingMinutes = nil
        durationSeconds = nil
        status = nil
        restored = false
        player.replaceCurrentItem(with: nil)
    }

    func toggle() { if active { pause() } else { play() } }

    func play() {
        advanceTask?.cancel()
        advanceTask = nil
        guard let episode, !active else { return }
        playbackFailed = false
        if startupLog.isEnabled {
            let media = FileManager.default.fileExists(atPath: Downloads.location(episode.url).path) ? "download" : "stream"
            startInterval = startupLog.beginInterval("Play to player start", id: startupLog.makeSignpostID(), "Source: \(media, privacy: .public)")
        }
        active = true
        configureTimeObserver()
        startupTask = Task { [weak self] in
            do { try await Task.sleep(for: .milliseconds(500)) } catch { return }
            guard let self, self.active, self.player.timeControlStatus != .playing else { return }
            self.showsStarting = true
        }
        message = nil
        #if os(iOS) || os(visionOS)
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
                    self.startPlayer(for: episode)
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
        guard offsetReady else { return }
        if let item = player.currentItem, restored, item.status == .readyToPlay { player.play() }
        else if player.currentItem == nil {
            let local = Downloads.location(episode.url)
            let url = FileManager.default.fileExists(atPath: local.path) ? local : episode.url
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
                    if item.status == .readyToPlay && !self.restored {
                        let position = CMTime(seconds: self.offset, preferredTimescale: 600)
                        if self.offset > 0 { _ = await self.player.seek(to: position) }
                        guard self.player.currentItem === item else { return }
                        self.restored = true
                        self.configureTimeObserver()
                        self.updateRemaining()
                        if self.active && self.sessionReady { self.player.play() }
                        self.updateNowPlaying()
                    }
                }
            }
        }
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

    func pause() {
        stallTask?.cancel()
        stallTask = nil
        advanceTask?.cancel()
        advanceTask = nil
        endStartupInterval("cancelled")
        let cancellingStart = startupTask != nil
        finishStartup()
        active = false
        sessionReady = false
        player.pause()
        configureTimeObserver()
        updateRemaining()
        save()
        if cancellingStart { unload() }
        updateNowPlaying()
        #if os(iOS) || os(visionOS)
        if activationRequest != nil {
            activationRequest = nil
            sessionQueue.async { @Sendable in
                try? AVAudioSession.sharedInstance().setActive(false, options: .notifyOthersOnDeactivation)
            }
        }
        #endif
    }

    private func fail() {
        endStartupInterval("failed")
        playbackFailed = true
        pause()
        unload()
        message = "Couldn’t play this episode. Check your connection and try again."
    }

    func save() {
        let seconds = player.currentTime().seconds
        if seekRequest == nil && restored && seconds.isFinite { offset = max(0, seconds) }
        storeOffset()
    }

    private func storeOffset() {
        guard offsetReady, let episode, savedOffset != offset else { return }
        let position = offset
        savedOffset = position
        enqueueHistory { [weak self] archive in
            do { try await archive.savePosition(position, for: episode.id) }
            catch {
                if self?.episode?.id == episode.id { self?.savedOffset = -.infinity }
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
        let seconds = seekRequest != nil ? offset : (position ?? (restored ? player.currentTime().seconds : offset))
        guard seconds.isFinite else { return }
        elapsedSeconds = max(0, seconds.rounded(.down))
        remainingMinutes = Int(exactly: ceil(max(0, duration - seconds) / 60))
    }

    func forward() {
        let current = restored ? player.currentTime().seconds : offset
        guard current.isFinite else { return }
        let duration = player.currentItem?.duration.seconds
        seek(min(current + 15, duration.flatMap { $0.isFinite && $0 > 0 ? $0 : nil } ?? current + 15))
    }

    func rewind() { seek(max(0, (restored ? player.currentTime().seconds : offset) - 15)) }

    private func seek(_ seconds: Double) {
        offset = seconds
        updateRemaining(position: seconds)
        storeOffset()
        if !isVisible { configureTimeObserver() }
        guard let item = player.currentItem else { return }
        let request = UUID()
        seekRequest = request
        let target = CMTime(seconds: seconds, preferredTimescale: 600)
        player.seek(to: target, toleranceBefore: .zero, toleranceAfter: .zero) { [weak self] _ in
            Task { @MainActor in
                guard let self, self.seekRequest == request, self.player.currentItem === item else { return }
                self.seekRequest = nil
                self.updateRemaining()
                self.updateNowPlaying()
                self.save()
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