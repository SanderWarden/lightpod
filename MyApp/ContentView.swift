import SwiftUI
import ImageIO

struct ContentView: View {
    @Environment(\.scenePhase) private var phase
    @State private var playback = Playback()
    @State private var library = Library()
    @FocusState private var searching: Bool
    @State private var listDate = Date.now

    private enum Destination: Hashable { case episodes, podcasts, playlist }
    @State private var destination: Destination = .episodes

    var body: some View {
        VStack(spacing: 0) {
            Text(destination == .episodes ? "Episodes" : destination == .podcasts ? "Shows" : "Playlists")
                .font(.title.bold())
                .accessibilityAddTraits(.isHeader)
                .frame(maxWidth: 520, alignment: .leading)
                .padding(.horizontal, 24)
                .padding(.top, 12)
                .frame(maxWidth: .infinity)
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
            if let episode = playback.episode {
                VStack(spacing: 0) {
                    Divider()
                    VStack(alignment: .leading, spacing: 4) {
                        VStack(alignment: .leading, spacing: 2) {
                            Text(episode.show).font(.caption).foregroundStyle(.secondary)
                                .lineLimit(1)
                            Text(episode.title).font(.subheadline.bold()).lineLimit(2)
                        }
                        .frame(maxWidth: .infinity, alignment: .leading)
                        .accessibilityElement(children: .combine)
                        HStack(spacing: 12) {
                            playbackStatus
                            Spacer(minLength: 4)
                            sleepTimerMenu
                            if playback.playbackFailed {
                                Button("Retry") { playback.play() }
                                    .buttonStyle(.bordered)
                            } else {
                                Button { playback.rewind() } label: {
                                    Image(systemName: "gobackward.15")
                                        .frame(width: 44, height: 44)
                                }
                                .buttonStyle(.plain)
                                .accessibilityLabel("Back 15 seconds")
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
            Divider()
            HStack(spacing: 0) {
                tabButton("Episodes", value: .episodes)
                tabButton("Shows", value: .podcasts)
                tabButton("Playlists", value: .playlist)
            }
        }
        .simultaneousGesture(
            DragGesture(minimumDistance: 16, coordinateSpace: .global)
                .onChanged { drag in
                    let delta = drag.translation
                    if searching && delta.height > 24 && delta.height > 1.5 * abs(delta.width) {
                        searching = false
                    }
                },
            isEnabled: searching
        )
        .onChange(of: destination) { _, _ in searching = false }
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
                .overlay(alignment: .top) {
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

    private var addPodcastsInvitation: some View {
        Button {
            destination = .podcasts
        } label: {
            ZStack {
                Image(systemName: "antenna.radiowaves.left.and.right")
                    .font(.system(size: 134, weight: .light))
                    .foregroundStyle(.mint.opacity(0.13))
                    .accessibilityHidden(true)
                VStack(spacing: 8) {
                    Label("Add podcasts", systemImage: "plus")
                        .font(.largeTitle.bold())
                        .foregroundStyle(.mint.opacity(0.6))
                    Text("You’re not following any podcasts yet.")
                        .font(.subheadline)
                        .foregroundStyle(.secondary)
                }
                .multilineTextAlignment(.center)
            }
            .padding()
            .frame(maxWidth: .infinity, minHeight: 180)
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
    }

    private var episodes: some View {
        EpisodesList(library: library, playback: playback, date: listDate) { addPodcastsInvitation }
    }

    private var podcasts: some View {
        CatalogView(library: library, playback: playback, initial: nil, embedded: true, searching: $searching)
    }
}

private struct EpisodesList<Invitation: View>: View {
    let library: Library
    let playback: Playback
    let date: Date
    @ViewBuilder let invitation: () -> Invitation
    @State private var rows: [Episode] = []
    @State private var more = false
    @State private var pages = 1

    private struct Query: Equatable {
        let version: Int
        let date: Date
        let history: Int
        let hasFollows: Bool
    }

    var body: some View {
        let query = Query(version: library.archiveVersion, date: date, history: playback.historyVersion, hasFollows: library.isLoaded && !library.follows.isEmpty)
        List {
            if library.isLoaded && library.follows.isEmpty {
                if !library.saved.isEmpty { invitation() }
            } else {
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
                    ForEach(rows) { episode in
                        EpisodeRow(removeRecent: { playback.removeFromRecent(episode) }, playback: playback, episode: episode, library: library) { selected in
                            playback.select(selected) { [archive = library.archive, date] current in
                                try await archive.recent(now: date, limit: 1, after: current).first
                            }
                        }
                        .swipeActions(edge: .trailing) {
                            Button(role: .destructive) { playback.removeFromRecent(episode) } label: {
                                Label("Remove from recent episodes", systemImage: "trash")
                            }
                        }
                    }
                    if more {
                        Button("Show More Episodes") { pages += 1 }
                            .disabled(pages > (rows.count + 49) / 50)
                    } else if rows.isEmpty {
                        Text("Episodes from podcasts you follow appear here.").foregroundStyle(.secondary)
                    }
                } else { ProgressView("Loading library…") }
            }
            let downloads = library.saved
            if !downloads.isEmpty {
                Text("Downloads").font(.title2.bold())
                ForEach(downloads) { episode in
                    EpisodeRow(playback: playback, episode: episode, library: library) { selected in
                        playback.select(selected) { [library] current in
                            Playback.successor(of: current, in: library.saved)
                        }
                    }
                    .swipeActions(edge: .trailing) {
                        Button(role: .destructive) { Task { await library.remove(episode) } } label: {
                            Label("Remove download", systemImage: "trash")
                        }
                    }
                }
            }
            if let message = library.message { Text(message).foregroundStyle(.secondary) }
            if let message = playback.message { Text(message).foregroundStyle(.secondary) }
        }
        .listStyle(.plain)
        .overlay {
            if library.isLoaded && library.follows.isEmpty && library.saved.isEmpty {
                invitation()
            }
        }
        .frame(maxWidth: 568)
        .frame(maxWidth: .infinity)
        .refreshable { await library.pullToRefresh() }
        .task(id: query) {
            pages = 1
            guard query.hasFollows else { rows = []; more = false; return }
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
    var removeRecent: (() -> Void)?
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
            HStack(alignment: .top, spacing: 10) {
                CoverThumbnail(file: episode.coverFile, url: episode.coverURL, size: 63)
                    .overlay(alignment: .bottomTrailing) {
                        Image(systemName: isActive ? "pause.fill" : "play.fill")
                            .font(.system(size: 9, weight: .bold))
                            .foregroundStyle(.white)
                            .padding(3)
                            .background(.black.opacity(0.8), in: Circle())
                            .accessibilityHidden(true)
                    }
                VStack(alignment: .leading, spacing: 5) {
                    if podcastDetail, let date = episode.published {
                        Text(date.formatted(.dateTime.day().month(.wide).year().locale(Locale(identifier: "en"))))
                            .font(.caption)
                            .foregroundStyle(.secondary)
                    }
                    Text(episode.title).font(.headline).foregroundStyle(isActive ? Color.teal : Color.primary)
                        .lineLimit(2)
                        .truncationMode(.tail)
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
            Button {
                if let removeRecent { removeRecent() }
                else { Task { await library.remove(episode) } }
            } label: {
                Image(systemName: "trash").frame(width: 44, height: 44)
            }
            .disabled(removeRecent == nil && !saved)
            .accessibilityLabel(removeRecent == nil ? "Remove download" : "Remove from recent episodes")
        }
    }
}

private struct CatalogView: View {
    let library: Library
    let playback: Playback
    let initial: FollowedPodcast?
    var embedded = false
    @FocusState.Binding var searching: Bool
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

    @AppStorage("catalogRegion") private var regionOverride = ""
    private static let regions = Locale.Region.isoRegions.map(\.identifier)
        .filter { $0.count == 2 }
        .sorted { regionName($0).localizedStandardCompare(regionName($1)) == .orderedAscending }

    private static func regionName(_ code: String) -> String {
        Locale.current.localizedString(forRegionCode: code) ?? code
    }

    private var country: String {
        let code = regionOverride.isEmpty ? Locale.autoupdatingCurrent.region?.identifier : regionOverride
        return code.flatMap { Self.regions.contains($0) ? $0 : nil } ?? "US"
    }

    private var searchBar: some View {
        HStack(spacing: 10) {
            Menu {
                Picker("Search region", selection: Binding(get: { regionOverride }, set: { value in
                    let previous = country
                    regionOverride = value
                    if previous != country && !isFeedQuery { search() }
                })) {
                    Text("Device region").tag("")
                    ForEach(Self.regions, id: \.self) { code in
                        Text(Self.regionName(code)).tag(code)
                    }
                }
            } label: {
                Text(verbatim: country).font(.subheadline.bold())
            }
            .accessibilityLabel("Search region")
            .accessibilityValue(Self.regionName(country))
            TextField("Podcast name or RSS link", text: Binding(get: { query }, set: editQuery))
                .textFieldStyle(.plain)
                .focused($searching)
                .submitLabel(.search)
                .onSubmit(search)
            if !query.isEmpty {
                Button {
                    editQuery("")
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

    var body: some View {
        VStack(spacing: 0) {
            NavigationStack {
                ScrollView {
                    LazyVStack(alignment: .leading, spacing: 16) {
                    if feedTitle == nil {
                        if loading { ProgressView("Loading…") }
                        if let message { Text(message).foregroundStyle(.secondary) }
                        if let error = library.message { Text(error).foregroundStyle(.secondary) }
                    }
                        if embedded && query.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty && shows.isEmpty && !loading && message == nil {
                            if !library.follows.isEmpty {
                                Text("Following").font(.title2.bold()).accessibilityAddTraits(.isHeader)
                            }
                                ForEach(library.follows) { show in
                                    Button {
                                        open(show.url, title: show.title)
                                    } label: {
                                        HStack {
                                            CoverThumbnail(file: show.episodes.first?.coverFile, url: show.episodes.first?.coverURL)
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
                                        CoverThumbnail(file: nil, url: show.artworkUrl60)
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
                .overlay {
                    if embedded && library.follows.isEmpty && query.isEmpty && shows.isEmpty &&
                        !loading && message == nil && library.message == nil {
                        VStack(spacing: 12) {
                            Image(systemName: "antenna.radiowaves.left.and.right")
                                .font(.largeTitle)
                                .foregroundStyle(.mint)
                                .accessibilityHidden(true)
                            Text("No podcasts followed yet").font(.title2.bold())
                            Text("Search for a podcast and choose Follow to see its latest episodes.")
                                .foregroundStyle(.secondary)
                        }
                        .frame(maxWidth: 350)
                        .multilineTextAlignment(.center)
                        .padding(.horizontal, 24)
                    }
                }
                .navigationDestination(isPresented: Binding(
                    get: { feedTitle != nil },
                    set: { showing in
                        if !showing && feedTitle != nil {
                            request?.cancel()
                            feedTitle = nil
                            feedURL = nil
                            loading = false
                            message = nil
                        }
                    }
                )) {
                    ScrollView {
                        LazyVStack(alignment: .leading, spacing: 16) {
                            if let feedTitle {
                                let title = episodes.first?.show ?? feedTitle
                                Text(title.isEmpty ? feedTitle : title)
                                    .font(.headline)
                                    .accessibilityAddTraits(.isHeader)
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
                            let filtered = downloadsOnly && !downloads.isEmpty
                            let displayed = filtered ? downloads : episodes
                            ForEach(displayed) { episode in
                                EpisodeRow(podcastDetail: true, playback: playback, episode: episode, library: library) { selected in
                                    let archivedFeed = !filtered && library.follows.contains(where: { $0.url == feedURL }) ? feedURL : nil
                                    playback.select(selected) { [archive = library.archive] current in
                                        if let archivedFeed {
                                            return try await archive.episodes(for: archivedFeed, after: current, limit: 1).first
                                        }
                                        return Playback.successor(of: current, in: displayed)
                                    }
                                }
                            }
                            if moreEpisodes, !downloadsOnly, let feedURL {
                                Button("Show More Episodes") { loadPage(feedURL, after: episodes.last) }
                                    .disabled(loading)
                            }
                        }
                        }
                        .frame(maxWidth: 520, alignment: .leading)
                        .padding(24)
                        .frame(maxWidth: .infinity)
                    }
                    .toolbar {
                        if let feedURL, let feedTitle {
                            let following = library.follows.contains { $0.url == feedURL }
                            if following || !episodes.isEmpty {
                                ToolbarItem(placement: .primaryAction) {
                                    Button {
                                        let title = episodes.first?.show ?? feedTitle
                                        Task { await library.toggle(feedURL, title: title, episodes: episodes, validators: validators) }
                                    } label: {
                                        Label(following ? "Unfollow" : "Follow", systemImage: following ? "checkmark" : "plus")
                                            .labelStyle(.titleAndIcon)
                                    }
                                    .buttonStyle(.borderedProminent)
                                    .tint(.mint)
                                }
                            }
                        }
                    }
                }
            }
            searchBar
                .frame(maxWidth: 520)
                .padding(.horizontal, 24)
                .padding(.vertical, 8)
                .frame(maxWidth: .infinity)
                .background(.background)
        }
        .toolbar {
            if !embedded {
                ToolbarItem(placement: .confirmationAction) { Button("Close") { dismiss() } }
            }
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity)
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

    private func editQuery(_ text: String) {
        guard text != query else { return }
        request?.cancel()
        query = text
        shows = []
        loading = false
        message = nil
        feedTitle = nil
        feedURL = nil
    }

    private var isFeedQuery: Bool {
        guard let url = URL(string: query.trimmingCharacters(in: .whitespacesAndNewlines)) else { return false }
        return ["https", "http"].contains(url.scheme?.lowercased() ?? "") && url.host != nil
    }

    private func search() {
        let term = query.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !term.isEmpty else { return }
        searching = false
        feedTitle = nil
        feedURL = nil
        if isFeedQuery, let url = URL(string: term) {
            open(url, title: "Episodes")
        } else {
            shows = []
            run {
                let found = try await Catalog.search(term, country: country)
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
    @State private var isDragging = false

    var body: some View {
        if let duration = playback.durationSeconds {
            let position = min(draft ?? playback.elapsedSeconds, duration)
            VStack(spacing: 0) {
                Slider(value: Binding(
                    get: { min(draft ?? playback.elapsedSeconds, duration) },
                    set: { value in
                        if isDragging { draft = value }
                        else { playback.scrub(to: value) }
                    }
                ), in: 0...duration, onEditingChanged: { editing in
                    isDragging = editing
                    if !editing, let target = draft {
                        draft = nil
                        playback.scrub(to: target)
                    }
                })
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

private actor CoverImageCache {
    static let shared = CoverImageCache()
    private let images = NSCache<NSString, CGImage>()
    private var pending: [String: Task<CGImage?, Never>] = [:]

    init() { images.countLimit = 96 }

    func image(file: String?, url: URL?) async -> CGImage? {
        guard let key = file ?? url.map(Catalog.coverName) else { return nil }
        if let image = images.object(forKey: key as NSString) { return image }
        if let task = pending[key] { return await task.value }
        let task = Task { () -> CGImage? in
            let local = URL.cachesDirectory.appending(path: key)
            if !FileManager.default.fileExists(atPath: local.path) {
                guard let url, await Catalog.thumbnail(url) != nil else { return nil }
            }
            guard let source = CGImageSourceCreateWithURL(local as CFURL, nil) else { return nil }
            return CGImageSourceCreateImageAtIndex(source, 0, nil)
        }
        pending[key] = task
        let image = await task.value
        pending[key] = nil
        if let image { images.setObject(image, forKey: key as NSString) }
        return image
    }
}

private struct CoverThumbnail: View {
    let file: String?
    let url: URL?
    var size: CGFloat = 36
    @State private var image: CGImage?

    var body: some View {
        ZStack {
            Color.teal.opacity(0.14)
            if let image {
                Image(decorative: image, scale: 1).resizable().scaledToFill()
            } else {
                Image(systemName: "antenna.radiowaves.left.and.right").foregroundStyle(.teal)
            }
        }
        .frame(width: size, height: size)
        .clipShape(RoundedRectangle(cornerRadius: 6))
        .accessibilityHidden(true)
        .task(id: file ?? url?.absoluteString) {
            image = nil
            let loaded = await CoverImageCache.shared.image(file: file, url: url)
            if !Task.isCancelled { image = loaded }
        }
    }
}
