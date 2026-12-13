import SwiftUI
import ImageIO

struct ContentView: View {
    @Environment(\.scenePhase) private var phase
    @State private var playback = Playback()
    @State private var library = Library()
    @State private var listDate = Date.now

    private enum Destination: Hashable { case episodes, podcasts, playlist }
    @State private var destination: Destination = .episodes

    var body: some View {
        VStack(spacing: 0) {
            HStack(spacing: 0) {
                tabButton("Episodes", value: .episodes)
                tabButton("Podcasts", value: .podcasts)
                tabButton("Playlist", value: .playlist)
            }
            Divider()
            ZStack(alignment: .top) {
                episodes
                    .opacity(destination == .episodes ? 1 : 0)
                    .disabled(destination != .episodes)
                    .accessibilityHidden(destination != .episodes)
                if library.isLoaded {
                    podcasts
                    .opacity(destination == .podcasts ? 1 : 0)
                    .disabled(destination != .podcasts)
                    .allowsHitTesting(destination == .podcasts)
                    .accessibilityHidden(destination != .podcasts)
                    if destination == .playlist { playlist }
                } else if destination != .episodes {
                    ProgressView("Loading library…")
                }
            }
            .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .top)
        }
        .safeAreaInset(edge: .bottom, spacing: 0) {
            if let episode = playback.episode {
                VStack(spacing: 0) {
                    Divider()
                    HStack(spacing: 12) {
                        VStack(alignment: .leading, spacing: 2) {
                            Text(episode.show).font(.caption).foregroundStyle(.secondary)
                                .lineLimit(1)
                            Text(episode.title).font(.subheadline.bold()).lineLimit(2)
                            playbackStatus
                        }
                        .accessibilityElement(children: .combine)
                        Spacer(minLength: 4)
                        sleepTimerMenu
                        if playback.playbackFailed {
                            Button("Retry") { playback.play() }
                                .buttonStyle(.bordered)
                        } else {
                            forwardButton
                            Button { playback.toggle() } label: {
                                Image(systemName: playback.active ? "pause.fill" : "play.fill")
                                    .foregroundStyle(.black)
                                    .frame(width: 44, height: 44)
                                    .background(.mint, in: Circle())
                            }
                            .buttonStyle(.plain)
                            .accessibilityLabel(playback.active ? "Pause" : "Resume playback")
                        }
                    }
                    .frame(maxWidth: 520)
                    .padding(.horizontal, 20)
                    .padding(.vertical, 8)
                    PlaybackBar(playback: playback)
                        .id(episode.id)
                        .frame(maxWidth: 520)
                        .padding(.horizontal, 20)
                }
                .frame(maxWidth: .infinity)
                .background(Color(red: 0.045, green: 0.20, blue: 0.19))
            }
        }
        .task { await library.loadIfNeeded() }
        .onChange(of: phase, initial: true) { _, value in
            playback.setVisible(value == .active)
            if value == .active { listDate = .now }
        }
    }

    private var sleepTimerMenu: some View {
        Menu {
            if case let .deadline(date) = playback.sleepTimer {
                Text("Stops at \(date.formatted(date: .omitted, time: .shortened))")
            } else if playback.sleepTimer == .episodeEnd {
                Text("Stops at the end of this episode")
            }
            ForEach([15, 30, 45, 60], id: \.self) { minutes in
                Button("\(minutes) min") { playback.setSleepTimer(minutes: minutes) }
            }
            Button("End of episode") { playback.stopAtEpisodeEnd() }
            if playback.sleepTimer != nil {
                Button("Cancel timer") { playback.cancelSleepTimer() }
            }
        } label: {
            Image(systemName: playback.sleepTimer == nil ? "moon" : "moon.fill")
                .foregroundStyle(playback.sleepTimer == nil ? Color.secondary : Color.mint)
                .frame(width: 44, height: 44)
        }
        .accessibilityLabel("Sleep timer")
        .accessibilityValue(playback.sleepTimer == nil ? "Off" : "On")
    }

    @ViewBuilder private var playbackStatus: some View {
        if playback.playbackFailed {
            Text("Couldn’t play episode").font(.caption)
        } else if playback.showsStarting {
            Text("Starting…").font(.caption)
        } else if let minutes = playback.remainingMinutes {
            Text("\(minutes) min remaining").font(.caption).foregroundStyle(.secondary)
        }
    }

    private var forwardButton: some View {
        Button { playback.forward() } label: {
            Image(systemName: "goforward.15")
                .frame(width: 44, height: 44)
                .background(.white.opacity(0.13), in: Circle())
        }
        .buttonStyle(.plain)
        .accessibilityLabel("Forward 15 seconds")
        .help("Forward 15 seconds")
    }

    private func tabButton(_ title: LocalizedStringKey, value: Destination) -> some View {
        let selected = destination == value
        return Button {
            listDate = .now
            destination = value
        } label: {
            Text(title)
                .font(.headline)
                .foregroundStyle(selected ? .primary : .secondary)
                .frame(maxWidth: .infinity, minHeight: 48)
                .background(selected ? Color.teal.opacity(0.10) : .clear)
                .overlay(alignment: .bottom) {
                    if selected { Rectangle().fill(.teal).frame(height: 3) }
                }
                .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .accessibilityAddTraits(selected ? .isSelected : [])
    }

    private var playlist: some View {
        ScrollView {
            LazyVStack(alignment: .leading, spacing: 16) {
                Text("Playlist").font(.largeTitle.bold())
                if library.playlist.isEmpty {
                    Text("Use the plus button next to an episode to add it to your playlist.")
                        .foregroundStyle(.secondary)
                }
                ForEach(library.playlist) { episode in
                    EpisodeRow(inPlaylist: true, playback: playback, episode: episode, library: library) { selected in
                        playback.playFromPlaylist(selected, library: library)
                    }
                    Divider()
                }
            }
            .frame(maxWidth: 520, alignment: .leading)
            .padding(24)
            .frame(maxWidth: .infinity)
        }
    }

    private var episodes: some View {
        NavigationStack {
            ScrollView {
                VStack(alignment: .leading, spacing: 24) {
                    HStack(spacing: 12) {
                        if let episode = playback.episode {
                            let podcast = library.follows.first { show in
                                episode.feedURL.map { $0 == show.url } ?? (show.title == episode.show)
                            }
                            let file = podcast?.episodes.first?.coverFile ?? episode.coverFile
                            PodcastThumbnail(file: file)
                                .id(file.map(library.availableCovers.contains) ?? false)
                            VStack(alignment: .leading, spacing: 4) {
                                Text(episode.show).font(.subheadline).foregroundStyle(.white.opacity(0.8))
                                Text(episode.title).font(.headline)
                                playbackStatus
                                HStack(spacing: 8) {
                                    Button { playback.toggle() } label: {
                                        Image(systemName: playback.active ? "pause.fill" : "play.fill")
                                            .foregroundStyle(.black)
                                            .frame(width: 44, height: 44)
                                            .background(.mint, in: Circle())
                                    }
                                    .accessibilityLabel(playback.active ? "Pause" : "Resume playback")
                                    .help(playback.active ? "Pause" : "Resume playback")
                                    Button { playback.rewind() } label: {
                                        Image(systemName: "gobackward.15")
                                            .frame(width: 44, height: 44)
                                            .background(.white.opacity(0.13), in: Circle())
                                    }
                                    .accessibilityLabel("Back 15 seconds")
                                    .help("Back 15 seconds")
                                    forwardButton
                                }
                                .buttonStyle(.plain)
                                .padding(.top, 4)
                                if destination == .episodes {
                                    PlaybackBar(playback: playback).id(episode.id)
                                }
                            }
                        } else {
                            PodcastThumbnail(file: nil)
                            Text("Choose an episode in Podcasts").font(.headline)
                        }
                    }
                    .foregroundStyle(.white)
                    .padding(14)
                    .frame(maxWidth: .infinity, alignment: .leading)
                    .background(Color(red: 0.045, green: 0.20, blue: 0.19), in: RoundedRectangle(cornerRadius: 16))
                    LazyVStack(alignment: .leading, spacing: 8) {
                        HStack {
                            Text("Recent Episodes").font(.title2.bold())
                            Spacer()
                            Button {
                                library.toggleRefresh()
                            } label: {
                                Image(systemName: library.refreshing ? "stop.fill" : "arrow.clockwise")
                                    .font(.headline)
                                    .frame(width: 44, height: 44)
                                    .background(.secondary.opacity(0.12), in: Circle())
                            }
                            .buttonStyle(.plain)
                            .accessibilityLabel(library.refreshing ? "Stop refreshing" : "Check for new episodes")
                            .help(library.refreshing ? "Stop refreshing" : "Check for new episodes")
                            .disabled(!library.refreshing && library.follows.isEmpty)
                        }
                        if library.refreshing { ProgressView("Checking for new episodes…") }
                        if library.isLoaded {
                            if library.follows.isEmpty {
                                Text("You’re not following any podcasts yet.")
                                    .foregroundStyle(.secondary)
                                Button {
                                    destination = .podcasts
                                } label: {
                                    Label("Add podcasts", systemImage: "plus")
                                }
                                .buttonStyle(.bordered)
                            } else {
                                RecentRows(library: library, playback: playback, date: listDate)
                            }
                        } else { ProgressView("Loading library…") }
                    }
                    let downloads = library.saved
                    if !downloads.isEmpty {
                        Text("Downloads").font(.title2.bold())
                        ForEach(downloads) { episode in
                            EpisodeRow(playback: playback, episode: episode, library: library, select: playback.select)
                        }
                    }
                    if let message = library.message { Text(message).foregroundStyle(.secondary) }
                    if let message = playback.message { Text(message).foregroundStyle(.secondary) }
                }
                .frame(maxWidth: 520)
                .padding(24)
                .frame(maxWidth: .infinity)
            }
            .navigationTitle(destination == .episodes ? "Episodes" : (destination == .playlist ? "Playlist" : "Podcasts"))
        }
    }

    private var podcasts: some View {
        CatalogView(library: library, playback: playback, initial: nil, embedded: true) { episode in
            playback.select(episode)
        }
    }
}

private struct RecentRows: View {
    let library: Library
    let playback: Playback
    let date: Date
    @State private var rows: [Episode] = []
    @State private var more = false
    @State private var pages = 1

    private struct Query: Equatable {
        let version: Int
        let date: Date
        let history: Int
    }

    var body: some View {
        let query = Query(version: library.archiveVersion, date: date, history: playback.historyVersion)
        LazyVStack(alignment: .leading, spacing: 8) {
            ForEach(rows) { episode in
                EpisodeRow(playback: playback, episode: episode, library: library, select: playback.select)
                Divider()
            }
            if more {
                Button("Show More Episodes") { pages += 1 }
                    .disabled(pages > (rows.count + 49) / 50)
            } else if rows.isEmpty {
                Text("Episodes from podcasts you follow appear here.").foregroundStyle(.secondary)
            }
        }
        .task(id: query) {
            pages = 1
            await load(query, page: 1)
        }
        .task(id: pages) {
            if pages > 1 { await load(query, page: pages) }
        }
    }

    private func load(_ query: Query, page: Int) async {
        let offset = (page - 1) * 50
        do {
            let result = try await library.archive.recent(now: query.date, limit: 51, after: page == 1 ? nil : rows.last)
            try Task.checkCancellation()
            if page == 1 { rows = Array(result.prefix(50)) }
            else if rows.count == offset { rows.append(contentsOf: result.prefix(50)) }
            more = result.count > 50
        } catch { if !Task.isCancelled { library.message = error.localizedDescription } }
    }
}

private struct PodcastThumbnail: View {
    let file: String?
    @State private var artwork: CGImage?

    var body: some View {
        ZStack {
            Color.white.opacity(0.12)
            if let artwork {
                Image(decorative: artwork, scale: 1)
                    .resizable()
                    .scaledToFill()
            } else {
                Image(systemName: "waveform").foregroundStyle(.mint)
            }
        }
        .frame(width: 52, height: 52)
        .clipShape(RoundedRectangle(cornerRadius: 9))
        .accessibilityHidden(true)
        .task(id: file) {
            artwork = nil
            guard let file,
                  let source = CGImageSourceCreateWithURL(URL.cachesDirectory.appending(path: file) as CFURL, nil) else { return }
            artwork = CGImageSourceCreateImageAtIndex(source, 0, nil)
        }
    }
}

private struct RecordArt: View {
    var body: some View {
        Canvas { context, size in
            let side = min(size.width, size.height) * 0.94
            let disc = CGRect(x: (size.width - side) / 2, y: (size.height - side) / 2, width: side, height: side)
            context.fill(Path(ellipseIn: disc), with: .color(Color(red: 0.08, green: 0.29, blue: 0.27)))
            for ring in 0..<10 {
                let inset = side * (0.025 + CGFloat(ring) * 0.031)
                context.stroke(Path(ellipseIn: disc.insetBy(dx: inset, dy: inset)), with: .color(.white.opacity(0.23)), lineWidth: 1)
            }
            let label = disc.insetBy(dx: side * 0.35, dy: side * 0.35)
            context.fill(Path(ellipseIn: label), with: .color(.mint))
            context.fill(Path(ellipseIn: disc.insetBy(dx: side * 0.48, dy: side * 0.48)), with: .color(.black))
        }
        .frame(height: 154)
    }
}

private struct ListenButton: ButtonStyle {
    let primary: Bool

    func makeBody(configuration: Configuration) -> some View {
        configuration.label
            .font(.headline)
            .multilineTextAlignment(.center)
            .padding(.horizontal)
            .padding(.vertical, 14)
            .frame(maxWidth: .infinity, minHeight: 50)
            .foregroundStyle(primary ? Color.black : Color.primary)
            .background(primary ? Color.mint : Color.secondary.opacity(0.12), in: RoundedRectangle(cornerRadius: 15))
            .opacity(configuration.isPressed ? 0.72 : 1)
    }
}

private struct EpisodeRow: View {
    var podcastDetail = false
    var inPlaylist = false
    let playback: Playback
    private var isActive: Bool { playback.active && playback.episode?.id == episode.id }
    let episode: Episode
    let library: Library
    let select: (Episode) -> Void

    @ScaledMetric(relativeTo: .body) private var minimumTitleWidth = 186.0

    var body: some View {
        ViewThatFits(in: .horizontal) {
            HStack(spacing: 20) {
                titleButton.frame(minWidth: minimumTitleWidth)
                actions.fixedSize(horizontal: true, vertical: false)
            }
            VStack(alignment: .leading, spacing: 6) {
                titleButton
                actions
                    .frame(maxWidth: .infinity, alignment: .trailing)
            }
        }
        .buttonStyle(.borderless)
        .padding(podcastDetail ? 12 : 0)
        .background(.secondary.opacity(podcastDetail ? 0.065 : 0), in: RoundedRectangle(cornerRadius: 16))
    }

    private var titleButton: some View {
        Button {
            if isActive { playback.pause() } else { select(episode) }
        } label: {
            HStack(spacing: 10) {
                if podcastDetail {
                    Image(systemName: isActive ? "pause.fill" : "play.fill")
                        .font(.caption.bold())
                        .foregroundStyle(.primary)
                        .frame(width: 32, height: 32)
                        .background(.teal.opacity(0.14), in: Circle())
                        .accessibilityHidden(true)
                }
                VStack(alignment: .leading, spacing: 5) {
                    if podcastDetail, let date = episode.published {
                        Text(date.formatted(.dateTime.day().month(.wide).year().locale(Locale(identifier: "en"))))
                            .font(.caption)
                            .foregroundStyle(.secondary)
                    }
                    Text(episode.title).font(.headline).foregroundStyle(isActive ? Color.teal : Color.primary)
                        .fixedSize(horizontal: false, vertical: true)
                    if !podcastDetail { Text(episode.show).font(.caption).foregroundStyle(.secondary) }
                }
            }
            .multilineTextAlignment(.leading)
            .frame(maxWidth: .infinity, minHeight: 48, alignment: .leading)
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .accessibilityHint(isActive ? "Pauses this episode." : "Plays this episode.")
    }

    private var actions: some View {
        let saved = library.savedIDs.contains(episode.id)
        return HStack(spacing: 2) {
            let added = library.playlistIDs.contains(episode.id)
            let playlistLabel = added ? "Remove from playlist" : "Add to playlist"
            Button { Task { await library.togglePlaylist(episode) } } label: {
                Image(systemName: added ? (inPlaylist ? "minus.circle.fill" : "checkmark.circle.fill") : "plus.circle")
                    .foregroundStyle(added ? Color.teal : Color.secondary)
                    .frame(width: 44, height: 44)
            }
            .buttonStyle(.plain)
            .accessibilityLabel(playlistLabel)
            .help(playlistLabel)
            if saved {
                Image(systemName: "arrow.down.circle.fill")
                    .foregroundStyle(.mint)
                    .frame(width: 44, height: 44)
                    .accessibilityLabel("Downloaded")
                    .help("Downloaded")
            } else {
                Button { Task { await library.download(episode) } } label: {
                    if library.busy.contains(episode.id) { ProgressView().frame(width: 44, height: 44) }
                    else { Image(systemName: "arrow.down.circle").frame(width: 44, height: 44) }
                }
                .accessibilityLabel("Download episode")
                .disabled(library.busy.contains(episode.id))
            }
            Button { Task { await library.remove(episode) } } label: {
                Image(systemName: "trash").frame(width: 44, height: 44)
            }
            .disabled(!saved)
            .accessibilityLabel("Remove download")
        }
    }
}

private struct CatalogView: View {
    let library: Library
    let playback: Playback
    let initial: FollowedPodcast?
    var embedded = false
    @FocusState private var searching: Bool
    @State private var moreEpisodes = false
    @State private var validators = FeedValidators()
    @State private var downloadsOnly = false
    @State private var feedURL: URL?
    @Environment(\.dismiss) private var dismiss
    @State private var query = ""
    @State private var shows: [Show] = []
    @State private var episodes: [Episode] = []
    @State private var feedTitle: String?
    @State private var message: String?
    @State private var loading = false
    @State private var request: Task<Void, Never>?
    let select: (Episode) -> Void

    var body: some View {
        ScrollView {
                LazyVStack(alignment: .leading, spacing: 16) {
                if feedTitle == nil {
                    VStack(alignment: .leading, spacing: 16) {
                        HStack(alignment: .bottom, spacing: 12) {
                            VStack(alignment: .leading, spacing: 18) {
                                Image(systemName: "waveform")
                                    .font(.title2.bold())
                                    .foregroundStyle(.mint)
                                    .accessibilityHidden(true)
                                Text(embedded ? "Podcasts" : "Choose an Episode")
                                    .font(.largeTitle.bold())
                                    .accessibilityAddTraits(.isHeader)
                            }
                            Spacer(minLength: 0)
                        }
                        .foregroundStyle(.white)
                        .padding(24)
                        .frame(maxWidth: .infinity, alignment: .leading)
                        .background(alignment: .trailing) {
                            RecordArt()
                                .frame(width: 142)
                                .rotationEffect(.degrees(-18))
                                .offset(x: 28, y: 8)
                                .accessibilityHidden(true)
                        }
                        .background(Color(red: 0.045, green: 0.20, blue: 0.19))
                        .clipShape(RoundedRectangle(cornerRadius: 28))
                        HStack(spacing: 10) {
                            Image(systemName: "magnifyingglass").foregroundStyle(.secondary)
                            TextField("Podcast name or RSS link", text: $query)
                                .textFieldStyle(.plain)
                                .focused($searching)
                                .submitLabel(.search)
                                .onSubmit(search)
                            if !query.isEmpty {
                                Button {
                                    request?.cancel()
                                    query = ""
                                    shows = []
                                    loading = false
                                    message = nil
                                    searching = true
                                } label: { Image(systemName: "xmark.circle.fill") }
                                .buttonStyle(.plain)
                                .accessibilityLabel("Clear search")
                            }
                            Button("Search", action: search)
                                .buttonStyle(.borderedProminent)
                                .tint(.mint)
                                .foregroundStyle(.black)
                                .disabled(query.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty)
                        }
                        .padding(12)
                        .background(.secondary.opacity(0.09), in: RoundedRectangle(cornerRadius: 14))
                    }
                }
                if let feedURL, let feedTitle {
                    let title = episodes.first?.show ?? feedTitle
                    let following = library.follows.contains { $0.url == feedURL }
                    VStack(alignment: .leading, spacing: 16) {
                        Button {
                            request?.cancel()
                            self.feedTitle = nil
                            self.feedURL = nil
                            message = nil
                            loading = false
                        } label: {
                            Label("Back", systemImage: "chevron.left")
                                .font(.subheadline.weight(.semibold))
                                .padding(.horizontal, 12)
                                .frame(minHeight: 44)
                                .foregroundStyle(.white)
                                .background(.white.opacity(0.13), in: Capsule())
                        }
                        .buttonStyle(.plain)
                        Text(title.isEmpty ? feedTitle : title)
                            .font(.largeTitle.bold()).foregroundStyle(.white)
                            .accessibilityAddTraits(.isHeader)
                        if !episodes.isEmpty || following {
                            Button {
                                Task { await library.toggle(feedURL, title: title, episodes: episodes, validators: validators) }
                            } label: {
                                Label(following ? "Unfollow" : "Follow", systemImage: following ? "checkmark" : "plus")
                                    .font(.headline)
                                    .padding(.horizontal, 16)
                                    .frame(minHeight: 44)
                                    .foregroundStyle(.black)
                                    .background(.mint, in: Capsule())
                            }
                            .buttonStyle(.plain)
                        }
                    }
                    .padding(24)
                    .frame(maxWidth: .infinity, alignment: .leading)
                    .background(Color(red: 0.045, green: 0.20, blue: 0.19), in: RoundedRectangle(cornerRadius: 24))
                }
                if let error = library.message { Text(error).foregroundStyle(.secondary) }
                if loading { ProgressView("Loading…").padding() }
                if let message { Text(message).foregroundStyle(.secondary).padding() }
                    if let feedTitle {
                        let showName = episodes.first?.show ?? feedTitle
                        let downloads = library.downloads(for: feedURL, name: showName, episodes: episodes)
                        if !downloads.isEmpty {
                            Picker("Show episodes", selection: $downloadsOnly) {
                                Text("All Episodes").tag(false)
                                Text("Downloaded (\(downloads.count))").tag(true)
                            }
                            .pickerStyle(.segmented)
                        }
                        if !episodes.isEmpty { Text("Episodes").font(.title2.bold()).accessibilityAddTraits(.isHeader) }
                        ForEach(downloadsOnly && !downloads.isEmpty ? downloads : episodes) { episode in
                            EpisodeRow(podcastDetail: true, playback: playback, episode: episode, library: library, select: select)
                        }
                        if moreEpisodes, !downloadsOnly, let feedURL {
                            Button("Show More Episodes") { loadPage(feedURL, after: episodes.last) }
                                .disabled(loading)
                        }
                    } else if embedded && shows.isEmpty && !loading && message == nil {
                        Text("Following").font(.title2.bold()).accessibilityAddTraits(.isHeader)
                            if library.follows.isEmpty {
                                VStack(spacing: 12) {
                                    Image(systemName: "antenna.radiowaves.left.and.right")
                                        .font(.largeTitle)
                                        .foregroundStyle(.teal)
                                        .accessibilityHidden(true)
                                    Text("No podcasts followed yet").font(.title2.bold())
                                    Text("Search for a podcast and choose Follow to see its latest episodes.")
                                        .foregroundStyle(.secondary)
                                        .frame(maxWidth: 350)
                                }
                                .multilineTextAlignment(.center)
                                .padding(24)
                                .frame(maxWidth: .infinity)
                                .background(.teal.opacity(0.08), in: RoundedRectangle(cornerRadius: 18))
                            }
                            ForEach(library.follows) { show in
                                Button {
                                    open(show.url, title: show.title)
                                } label: {
                                    HStack {
                                        Image(systemName: "antenna.radiowaves.left.and.right").foregroundStyle(.teal)
                                        Text(show.title).font(.headline)
                                        Spacer()
                                        Image(systemName: "chevron.right").foregroundStyle(.secondary)
                                    }
                                    .frame(minHeight: 48)
                                    .contentShape(Rectangle())
                                }
                                .buttonStyle(.plain)
                                Divider()
                            }
                    } else {
                        ForEach(shows) { show in
                            Button {
                                if let url = show.feedUrl { open(url, title: show.collectionName) }
                            } label: {
                                HStack {
                                    Text(show.collectionName).multilineTextAlignment(.leading)
                                    Spacer()
                                    Image(systemName: "chevron.right").foregroundStyle(.secondary).accessibilityHidden(true)
                                }
                                .frame(minHeight: 48)
                                .contentShape(Rectangle())
                            }
                        }
                    }
                }
                .frame(maxWidth: 520, alignment: .leading)
                .padding(24)
                .frame(maxWidth: .infinity)
            }
            .frame(maxWidth: .infinity)
        .toolbar {
            if !embedded {
                ToolbarItem(placement: .confirmationAction) { Button("Close") { dismiss() } }
            }
        }
        .frame(minWidth: 300, minHeight: 350)
        .onAppear {
            if let initial {
                feedURL = initial.url
                feedTitle = initial.title
                loadPage(initial.url, after: nil)
            }
        }
        .onChange(of: library.archiveVersion) { _, _ in
            guard let feedURL else { return }
            if library.follows.contains(where: { $0.url == feedURL }) {
                loadPage(feedURL, after: nil)
            } else {
                moreEpisodes = false
            }
        }
        .onDisappear { request?.cancel() }
    }

    private func search() {
        let term = query.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !term.isEmpty else { return }
        searching = false
        if let url = URL(string: term), ["https", "http"].contains(url.scheme), url.host != nil {
            open(url, title: "Episodes")
        } else {
            shows = []
            run {
                let found = try await Catalog.search(term)
                try Task.checkCancellation()
                shows = found
                if found.isEmpty { message = "No podcasts found." }
            }
        }
    }

    private func open(_ url: URL, title: String) {
        moreEpisodes = false
        validators = FeedValidators()
        downloadsOnly = false
        if feedURL != url { episodes = [] }
        feedURL = url
        feedTitle = title
        if library.follows.contains(where: { $0.url == url }) {
            loadPage(url, after: nil)
            return
        }
        run {
            guard let found = try await Catalog.episodes(url) else { throw URLError(.badServerResponse) }
            try Task.checkCancellation()
            validators = found.validators
            episodes = found.episodes
            library.prepareCover(found.cover)
            if episodes.isEmpty { message = "This feed has no audio episodes." }
        }
    }

    private func loadPage(_ url: URL, after cursor: Episode?) {
        run {
            let page = try await library.archive.episodes(for: url, after: cursor)
            try Task.checkCancellation()
            if cursor == nil { episodes = Array(page.prefix(50)) }
            else { episodes.append(contentsOf: page.prefix(50)) }
            moreEpisodes = page.count > 50
        }
    }

    private func run(_ work: @escaping @MainActor () async throws -> Void) {
        request?.cancel()
        loading = true
        message = nil
        request = Task {
            do { try await work() }
            catch {
                if !Task.isCancelled { message = "Couldn’t load the feed or search results. Check your connection or the RSS link and try again." }
            }
            if !Task.isCancelled { loading = false }
        }
    }
}

private struct PlaybackBar: View {
    let playback: Playback
    @State private var draft: Double?

    var body: some View {
        if let duration = playback.durationSeconds {
            let position = min(draft ?? playback.elapsedSeconds, duration)
            VStack(spacing: 0) {
                Slider(value: Binding(get: { position }, set: { draft = $0 }),
                       in: 0...duration) { editing in
                    if !editing, let draft {
                        playback.scrub(to: draft)
                        self.draft = nil
                    }
                }
                .disabled(!playback.canScrub)
                .accessibilityLabel("Playback position")
                .accessibilityValue(timestamp(position))
                .accessibilityAdjustableAction { direction in
                    switch direction {
                    case .increment: playback.scrub(to: position + 15)
                    case .decrement: playback.scrub(to: position - 15)
                    @unknown default: break
                    }
                }
                HStack {
                    Text(timestamp(position))
                    Spacer()
                    Text(timestamp(duration))
                }
                .font(.caption2.monospacedDigit())
                .foregroundStyle(.secondary)
                .accessibilityHidden(true)
            }
            .padding(.bottom, 4)
        }
    }

    private func timestamp(_ seconds: Double) -> String {
        Duration.seconds(seconds.rounded(.down)).formatted(.time(pattern: seconds >= 3600 ? .hourMinuteSecond : .minuteSecond))
    }
}
