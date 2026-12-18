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
    @State private var requestedShow: Episode?
    @State private var recentPlaysOpen = false
    @State private var playerOpen = false

    var body: some View {
        VStack(spacing: 0) {
            header
            ZStack(alignment: .top) {
                if let error = library.loadError {
                    VStack(spacing: 12) {
                        Text(error).multilineTextAlignment(.center)
                        Button("Try again") { Task { await library.loadIfNeeded() } }
                    }
                    .padding()
                } else {
                    episodes
                        .opacity(destination == .episodes ? 1 : 0)
                        .disabled(destination != .episodes)
                        .accessibilityHidden(destination != .episodes)
                    if library.collectionsReady {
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
            }
            .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .top)
            if let episode = playback.episode {
                PlayerBar(playback: playback, episode: episode) { playerOpen = true }
            }
            VStack(spacing: 0) {
                Rectangle().fill(Color.barBorder).frame(height: 0.5)
                HStack(spacing: 0) {
                    tabButton("Episodes", systemImage: "tray", value: .episodes)
                    tabButton("Shows", systemImage: "antenna.radiowaves.left.and.right", value: .podcasts)
                    tabButton("Playlist", systemImage: "music.note.list", value: .playlist)
                }
                .padding(.top, 4)
            }
            .background(.black)
        }
        .sheet(isPresented: $recentPlaysOpen) {
            RecentlyPlayedList(playback: playback, library: library)
                .preferredColorScheme(.dark)
        }
        .sheet(isPresented: $playerOpen) {
            PlayerSheet(playback: playback, library: library) { episode in
                playerOpen = false
                destination = .podcasts
                requestedShow = episode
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
        .task { playback.attach(library); await library.loadIfNeeded() }
        .onChange(of: phase, initial: true) { _, value in
            playback.setVisible(value == .active)
            if value == .active { listDate = .now }
        }
    }

    @State private var playlistEditMode: EditMode = .inactive

    private var header: some View {
        HStack(spacing: 8) {
            Text(destination == .episodes ? "Episodes" : destination == .podcasts ? "Shows" : "Playlist")
                .font(.title2.weight(.bold))
                .foregroundStyle(.white)
                .accessibilityAddTraits(.isHeader)
            Spacer(minLength: 0)
            if destination == .playlist && library.playlist.count > 1 {
                EditButton().environment(\.editMode, $playlistEditMode)
            }
            if destination == .episodes {
                Button { recentPlaysOpen = true } label: {
                    Image(systemName: "clock.arrow.circlepath")
                        .font(.caption)
                        .foregroundStyle(Color.metaGray)
                        .frame(width: 44, height: 44)
                        .contentShape(Rectangle())
                }
                .buttonStyle(.plain)
                .accessibilityLabel("Recently played")
                .help("Recently played")
            }
            if destination == .episodes && (library.refreshing || !library.follows.isEmpty) {
                Button {
                    library.toggleRefresh()
                } label: {
                    Text(library.refreshing ? "Cancel" : "Pull to refresh")
                        .font(.caption)
                        .foregroundStyle(Color.metaGray)
                        .padding(.horizontal, 10)
                        .frame(minWidth: 44, minHeight: 44)
                        .contentShape(Rectangle())
                }
                .buttonStyle(.plain)
                .accessibilityLabel(library.refreshing ? "Stop refreshing" : "Check for new episodes")
                .help(library.refreshing ? "Stop refreshing" : "Check for new episodes")
            }
        }
        .frame(maxWidth: 568, minHeight: 52)
        .padding(.leading, 16)
        .padding(.trailing, 6)
        .padding(.top, 8)
        .frame(maxWidth: .infinity)
    }

    private func tabButton(_ title: LocalizedStringKey, systemImage: String, value: Destination) -> some View {
        let selected = destination == value
        return Button {
            listDate = .now
            destination = value
        } label: {
            VStack(spacing: 3) {
                Image(systemName: systemImage)
                    .font(.system(size: 20))
                Text(title)
                    .font(.system(size: 10, weight: selected ? .semibold : .medium))
            }
            .foregroundStyle(selected ? Color.lightpodAccent : Color.metaGray)
            .frame(maxWidth: .infinity, minHeight: 52)
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .accessibilityAddTraits(selected ? .isSelected : [])
    }

    private var playlist: some View {
        let displayed = library.playlist
        return List {
            ForEach(displayed) { episode in
                EpisodeRow(inPlaylist: true, playback: playback, episode: episode, library: library) { selected in
                    playback.select(selected, from: .playlist)
                }
            }
            .onMove { offsets, destination in
                guard !offsets.isEmpty, offsets.allSatisfy(displayed.indices.contains),
                      (0...displayed.count).contains(destination),
                      displayed.elementsEqual(library.playlist, by: { $0.id == $1.id }) else { return }
                var ordered = library.playlist
                ordered.move(fromOffsets: offsets, toOffset: destination)
                library.reorderPlaylist(ordered, after: playback.playlistAnchor)
            }
        }
        .overlay {
            if library.collectionsReady && displayed.isEmpty {
                EmptyTabMessage(icon: "music.note.list", title: "Swipe left on an episode to add it to your playlist.")
            }
        }
        .environment(\.editMode, $playlistEditMode)
        .onDisappear { playlistEditMode = .inactive }
        .onChange(of: library.playlist.count) { _, count in
            if count < 2 { playlistEditMode = .inactive }
        }
        .listStyle(.plain)
        .frame(maxWidth: 568)
        .frame(maxWidth: .infinity)
    }

    private var addPodcastsInvitation: some View {
        Button {
            destination = .podcasts
        } label: {
            VStack(spacing: 12) {
                Image(systemName: "tray")
                    .font(.largeTitle)
                    .frame(height: 44)
                    .accessibilityHidden(true)
                Label("Add podcasts", systemImage: "plus")
                    .font(.title2.weight(.semibold))
                Text("You’re not following any podcasts yet.")
                    .font(.subheadline)
            }
            .foregroundStyle(Color.emptyStateText)
            .multilineTextAlignment(.center)
            .padding()
            .frame(maxWidth: .infinity)
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .modifier(EmptyMessagePosition())
    }

    private var episodes: some View {
        EpisodesList(library: library, playback: playback, date: listDate) { addPodcastsInvitation }
    }

    private var podcasts: some View {
        CatalogView(library: library, playback: playback, requestedShow: $requestedShow, embedded: true, searching: $searching)
    }
}

private struct RecentlyPlayedList: View {
    let playback: Playback
    let library: Library
    @Environment(\.dismiss) private var dismiss
    @State private var episodes: [Episode] = []
    @State private var loaded = false
    @State private var failed = false

    var body: some View {
        NavigationStack {
            List(episodes) { episode in
                Button {
                    playback.selectPreview(episode, episodes: Array(episodes.reversed()))
                    dismiss()
                } label: {
                    HStack(spacing: 10) {
                        CoverThumbnail(file: episode.coverFile, url: episode.coverURL, size: 44, localOnly: true)
                        VStack(alignment: .leading, spacing: 4) {
                            Text(episode.title).font(.headline).lineLimit(2)
                            Text(episode.show).font(.caption).foregroundStyle(Color.metaGray)
                        }
                    }
                    .frame(maxWidth: .infinity, alignment: .leading)
                    .contentShape(Rectangle())
                }
                .buttonStyle(.plain)
                .modifier(EpisodeSwipe(episode: episode, library: library))
            }
            .listStyle(.plain)
            .overlay {
                if failed { Text("Couldn’t open your listening history.") }
                else if loaded && episodes.isEmpty {
                    EmptyTabMessage(icon: "clock.arrow.circlepath", title: "No recently played episodes yet.")
                }
            }
            .navigationTitle("Recently played")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar { Button("Done") { dismiss() } }
        }
        .task(id: playback.recentPlaysVersion) {
            do {
                let items = try await library.archive.recentlyPlayed()
                guard !Task.isCancelled else { return }
                episodes = items
                loaded = true
                failed = false
            } catch { if !Task.isCancelled { failed = true } }
        }
    }
}

private struct EmptyMessagePosition: ViewModifier {
    func body(content: Content) -> some View {
        GeometryReader { area in
            content
                .frame(maxWidth: .infinity)
                .padding(.top, area.size.height * 0.39)
        }
    }
}

private struct EmptyTabMessage: View {
    let icon: String
    let title: LocalizedStringKey
    var detail: LocalizedStringKey? = nil

    var body: some View {
        VStack(spacing: 12) {
            Image(systemName: icon)
                .font(.largeTitle)
                .frame(height: 44)
                .accessibilityHidden(true)
            Text(title).font(.title3.bold())
            if let detail { Text(detail).font(.subheadline) }
        }
        .multilineTextAlignment(.center)
        .foregroundStyle(Color.emptyStateText)
        .padding()
        .frame(maxWidth: 350)
        .modifier(EmptyMessagePosition())
        .allowsHitTesting(false)
    }
}

private struct EpisodesList<Invitation: View>: View {
    let library: Library
    let playback: Playback
    let date: Date
    @ViewBuilder let invitation: () -> Invitation
    @State private var rows: [Episode] = []
    @State private var more = false
    @State private var pullingToRefresh = false
    @State private var loadingNext = false

    private struct Query: Equatable {
        let version: Int
        let date: Date
        let history: Int
        let hasFollows: Bool
    }

    private var currentQuery: Query {
        Query(version: library.archiveVersion, date: date, history: playback.historyVersion, hasFollows: library.isLoaded && !library.follows.isEmpty)
    }

    var body: some View {
        let query = currentQuery
        List {
            if !(library.isLoaded && library.follows.isEmpty) {
                if library.isLoaded {
                    ForEach(rows) { episode in
                        RecentEpisodeRow(episode: episode, library: library, playback: playback, rows: $rows)
                            .equatable()
                    }
                    if more {
                        Button("Show More Episodes") {
                            guard !loadingNext else { return }
                            loadingNext = true
                            let cursor = rows.last
                            Task {
                                defer { loadingNext = false }
                                await load(query, after: cursor)
                            }
                        }
                            .font(.footnote.weight(.medium))
                            .foregroundStyle(Color.lightpodAccent)
                            .disabled(loadingNext)
                            .listRowSeparator(.hidden)
                    }
                } else { ProgressView("Loading library…") }
            }
            if let message = library.message { Text(message).foregroundStyle(.secondary) }
            if let message = playback.message { Text(message).foregroundStyle(.secondary) }
        }
        .listStyle(.plain)
        .overlay {
            if library.refreshing && !pullingToRefresh {
                ProgressView().allowsHitTesting(false)
            } else if library.isLoaded && library.follows.isEmpty && library.message == nil && playback.message == nil {
                invitation()
            } else if library.isLoaded && !pullingToRefresh && rows.isEmpty
                        && library.message == nil && playback.message == nil {
                EmptyTabMessage(icon: "tray", title: "Episodes from podcasts you follow appear here.")
            }
        }
        .frame(maxWidth: 568)
        .frame(maxWidth: .infinity)
        .refreshable {
            pullingToRefresh = true
            defer { pullingToRefresh = false }
            await library.pullToRefresh()
        }
        .task(id: query) {
            guard query.hasFollows else { rows = []; more = false; return }
            await load(query, after: nil)
        }
    }

    private func load(_ query: Query, after cursor: Episode?) async {
        do {
            let count = cursor == nil ? max(50, rows.count) : 50
            let result = try await library.archive.recent(now: query.date, limit: count + 1, after: cursor)
            try Task.checkCancellation()
            guard currentQuery == query, playback.pendingDismissals.isEmpty else { return }
            let visible = Array(result.prefix(count))
            if let cursor {
                guard rows.last?.id == cursor.id else { return }
                rows.append(contentsOf: visible)
            } else if rows != visible {
                rows = visible
            }
            more = result.count > count
        } catch { if !Task.isCancelled { library.message = error.localizedDescription } }
    }
}

private struct RecentEpisodeRow: View, Equatable {
    let episode: Episode
    let library: Library
    let playback: Playback
    @Binding var rows: [Episode]

    nonisolated static func == (lhs: Self, rhs: Self) -> Bool {
        lhs.episode == rhs.episode && lhs.library === rhs.library && lhs.playback === rhs.playback
    }

    var body: some View {
        EpisodeRow(removeRecent: {
            guard let index = rows.firstIndex(where: { $0.id == episode.id }) else { return }
            rows.remove(at: index)
            playback.removeFromRecent(episode)
        }, playback: playback, episode: episode, library: library) { selected in
            playback.select(selected, from: .recent)
        }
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
            .background(primary ? Color.lightpodAccent : Color.secondary.opacity(0.12), in: RoundedRectangle(cornerRadius: 15))
            .opacity(configuration.isPressed ? 0.72 : 1)
    }
}

// Ralf's design "Lightpod – compact redesign", A (list), the same on iOS and Android: a row is text only,
// the title with the show and date below (or the remaining time of what's playing), and small marks for
// "downloaded" and "in playlist". Tapping plays, or pauses what's playing. Swiping left shows Playlist and
// Download (or Remove for a download); in Recent Episodes also Dismiss, which takes it out of that list.
private struct EpisodeSwipe: ViewModifier {
    let episode: Episode
    let library: Library
    var removalLabel: LocalizedStringKey = "Dismiss"
    var removalIcon = "xmark"
    var remove: (() -> Void)? = nil
    @Environment(\.editMode) private var editMode
    @State private var width: CGFloat = 0

    @GestureState private var swipeOffset: CGFloat = 0

    private func horizontalOffset(_ translation: CGSize) -> CGFloat {
        let dx = translation.width
        guard width > 0, abs(dx) > 2 * abs(translation.height),
              dx < 0 ? remove != nil : canAdd else { return 0 }
        return max(-width, min(width, dx))
    }

    private func pastThreshold(_ offset: CGFloat) -> Bool {
        width > 0 && abs(offset) >= width * 0.5
    }

    private var canAdd: Bool {
        library.isLoaded && (!library.playlistIDs.contains(episode.id) ||
            (!library.savedIDs.contains(episode.id) && !library.busy.contains(episode.id)))
    }

    private func addAndDownload() {
        Task {
            await library.queueForListening(episode)
        }
    }

    func body(content: Content) -> some View {
        let ready = pastThreshold(swipeOffset)
        content
            .offset(x: swipeOffset)
            .background(alignment: swipeOffset > 0 ? .leading : .trailing) {
                if swipeOffset != 0 {
                    let color = swipeOffset > 0 ? Color.lightpodAccent : Color.red
                    Image(systemName: swipeOffset > 0 ? (library.playlistIDs.contains(episode.id) ? "arrow.down.to.line" : "text.badge.plus") : removalIcon)
                        .foregroundStyle(ready ? Color.black : color)
                        .padding(.horizontal, 12)
                        .frame(width: abs(swipeOffset), alignment: swipeOffset > 0 ? .leading : .trailing)
                        .frame(maxHeight: .infinity)
                        .background(ready ? color : color.opacity(0.18))
                        .clipped()
                        .accessibilityHidden(true)
                }
            }
            .clipped()
            .contentShape(Rectangle())
            .onGeometryChange(for: CGFloat.self) { $0.size.width } action: { width = $0 }
            .simultaneousGesture(
                DragGesture(minimumDistance: 12, coordinateSpace: .global)
                    .updating($swipeOffset) { drag, offset, _ in
                        offset = horizontalOffset(drag.translation)
                    }
                    .onEnded { drag in
                        let dx = horizontalOffset(drag.translation)
                        guard pastThreshold(dx) else { return }
                        if dx < 0 { remove?() } else { addAndDownload() }
                    },
                isEnabled: editMode?.wrappedValue.isEditing != true
            )
            .sensoryFeedback(.selection, trigger: ready) { _, crossed in crossed }
            .accessibilityActions {
                if canAdd { Button(library.playlistIDs.contains(episode.id) ? "Download" : "Add to playlist", action: addAndDownload) }
                if let remove { Button(removalLabel, action: remove) }
            }
    }
}

private struct EpisodeRow: View {
    var inPlaylist = false
    var podcastDetail = false
    var removeRecent: (() -> Void)?
    let playback: Playback
    let episode: Episode
    let library: Library
    let select: (Episode) -> Void

    private var isCurrent: Bool { playback.episode?.id == episode.id }
    private var isActive: Bool { playback.active && isCurrent }

    var body: some View {
        let added = library.playlistIDs.contains(episode.id)
        let saved = library.savedIDs.contains(episode.id)
        let busy = library.busy.contains(episode.id)
        Button {
            if isActive { playback.pause() } else { playback.handleRowTap(episode, select: select) }
        } label: {
            HStack(spacing: 10) {
                CoverThumbnail(file: episode.coverFile, url: episode.coverURL, size: 56)
                VStack(alignment: .leading, spacing: 3) {
                    Text(episode.title)
                        .font(.subheadline.weight(.medium))
                        .foregroundStyle(isCurrent ? Color.lightpodAccent : Color.white)
                        .lineLimit(2)
                        .truncationMode(.tail)
                        .multilineTextAlignment(.leading)
                    HStack(spacing: 5) {
                        if isCurrent {
                            Image(systemName: "chart.bar.fill")
                                .font(.system(size: 10))
                                .foregroundStyle(Color.lightpodAccent)
                                .accessibilityHidden(true)
                        }
                        Text(details)
                            .font(.caption)
                            .foregroundStyle(Color.metaGray)
                            .lineLimit(1)
                        if busy {
                            ProgressView().controlSize(.mini)
                        } else if saved {
                            Image(systemName: "arrow.down.to.line")
                                .font(.system(size: 10, weight: .semibold))
                                .foregroundStyle(Color.lightpodAccent)
                                .accessibilityLabel("Downloaded")
                        }
                        if added && !inPlaylist {
                            Image(systemName: "text.badge.checkmark")
                                .font(.system(size: 10, weight: .semibold))
                                .foregroundStyle(Color.metaGray)
                                .accessibilityLabel("In playlist")
                        }
                    }
                }
            }
            .padding(.vertical, 4)
            .frame(maxWidth: .infinity, alignment: .leading)
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .onAppear { playback.requestPosition(for: episode.id) }
        .contextMenu {
            if !isCurrent {
                Button("Play next", systemImage: "text.insert") {
                    Task { await playback.playNext(episode) }
                }
            }
        }
        .accessibilityHint(isActive ? "Pauses this episode." : "Plays this episode.")
        .modifier(EpisodeSwipe(episode: episode, library: library, removalLabel: removalLabel, removalIcon: removeRecent != nil ? "xmark" : (inPlaylist || !saved ? "text.badge.minus" : "trash"), remove: removalAction))
        .listRowInsets(EdgeInsets(top: 0, leading: 16, bottom: 0, trailing: 16))
        .listRowSeparatorTint(Color.rowDivider)
        .listRowBackground(Color.black)
    }

    private var removalLabel: LocalizedStringKey {
        if removeRecent != nil { return "Dismiss" }
        if inPlaylist || !library.savedIDs.contains(episode.id) { return "Remove from playlist" }
        return "Remove download"
    }

    private var removalAction: (() -> Void)? {
        if let removeRecent { return removeRecent }
        if inPlaylist { return { Task { await library.removeFromPlaylist(episode) } } }
        if library.savedIDs.contains(episode.id) { return { Task { await library.remove(episode) } } }
        if library.playlistIDs.contains(episode.id) { return { Task { await library.removeFromPlaylist(episode) } } }
        return nil
    }

    private var details: String {
        var parts: [String] = []
        if !podcastDetail { parts.append(episode.show) }
        if isActive, let minutes = playback.remainingMinutes {
            parts.append(String(localized: "\(minutes) min remaining"))
        } else if let position = playback.resumePositions[episode.id], position > 0,
                  let minutes = Int(exactly: floor(position / 60)) {
            parts.append(minutes == 0 ? String(localized: "Resume") : String(localized: "Resume · \(minutes) min in"))
        } else if let date = episode.published {
            parts.append(podcastDetail
                ? date.formatted(.dateTime.day().month(.wide).year().locale(Locale(identifier: "en")))
                : shortEpisodeDate(date))
        }
        return parts.joined(separator: " · ")
    }
}

/// A short date for the lists: "11 Dec", with the year when it isn't this year.
private func shortEpisodeDate(_ date: Date) -> String {
    let english = Locale(identifier: "en_GB")
    if Calendar.current.isDate(date, equalTo: .now, toGranularity: .year) {
        return date.formatted(.dateTime.day().month(.abbreviated).locale(english))
    }
    return date.formatted(.dateTime.day().month(.abbreviated).year().locale(english))
}

private struct CatalogView: View {
    let library: Library
    let playback: Playback
    @Binding var requestedShow: Episode?
    var embedded = false
    @FocusState.Binding var searching: Bool
    @State private var moreEpisodes = false
    @State private var validators = FeedValidators()
    @State private var downloadsOnly = false
    @State private var feedURL: URL?
    @Environment(\.dismiss) private var dismiss
    @State private var query = ""
    @State private var shows: [Show] = []
    @State private var previousShows: [Show] = []

    private struct Suggestion: Identifiable {
        let id: URL
        let title: String
    }

    private var suggestions: [Suggestion] {
        let term = query.trimmingCharacters(in: .whitespacesAndNewlines)
        guard searching, !term.isEmpty, !isFeedQuery else { return [] }
        var result: [Suggestion] = []
        func add(_ url: URL, _ title: String) {
            if title.localizedCaseInsensitiveContains(term), !result.contains(where: { $0.id == url }) {
                result.append(Suggestion(id: url, title: title))
            }
        }
        for show in library.follows {
            add(show.url, show.title)
            if result.count == 3 { return result }
        }
        for show in previousShows {
            if let url = show.feedUrl { add(url, show.collectionName) }
            if result.count == 3 { break }
        }
        return result
    }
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
                    .foregroundStyle(Color.metaGray)
            }
            .tint(Color.metaGray)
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
                .font(.subheadline.weight(.medium))
                .buttonStyle(.plain)
                .foregroundStyle(.secondary)
                .disabled(query.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty)
        }
        .padding(12)
        .background(.secondary.opacity(0.09), in: RoundedRectangle(cornerRadius: 14))
    }

    var body: some View {
        VStack(spacing: 0) {
            NavigationStack {
                ScrollView {
                    LazyVStack(alignment: .leading, spacing: 4) {
                    if feedTitle == nil {
                        if loading { ProgressView("Loading…") }
                        if let message { Text(message).foregroundStyle(.secondary) }
                        if let error = library.message { Text(error).foregroundStyle(.secondary) }
                    }
                        if embedded && query.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty && shows.isEmpty && !loading && message == nil {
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
                            ForEach(suggestions) { show in
                                Button {
                                    searching = false
                                    query = show.title
                                    open(show.id, title: show.title)
                                } label: {
                                    Text(show.title)
                                        .frame(maxWidth: .infinity, minHeight: 44, alignment: .leading)
                                        .contentShape(Rectangle())
                                }
                                .buttonStyle(.plain)
                            }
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
                    .padding(.horizontal, 16)
                    .padding(.top, 8)
                    .padding(.bottom, 16)
                    .frame(maxWidth: .infinity)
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
                    // A List, so the episode rows can be swiped (Ralf's design).
                    List {
                        if let feedTitle {
                            let title = episodes.first?.show ?? feedTitle
                            Text(title.isEmpty ? feedTitle : title)
                                .font(.title2.bold())
                                .accessibilityAddTraits(.isHeader)
                                .listRowSeparator(.hidden)
                        }
                        if let error = library.message { Text(error).foregroundStyle(.secondary).listRowSeparator(.hidden) }
                        if loading { ProgressView("Loading…").padding().listRowSeparator(.hidden) }
                        if let message { Text(message).foregroundStyle(.secondary).padding().listRowSeparator(.hidden) }
                        if let feedTitle {
                            let showName = episodes.first?.show ?? feedTitle
                            let downloads = library.downloads(for: feedURL, name: showName, episodes: episodes)
                            if !downloads.isEmpty {
                                Picker("Show episodes", selection: $downloadsOnly) {
                                    Text("All Episodes").tag(false)
                                    Text("Downloaded (\(downloads.count))").tag(true)
                                }
                                .pickerStyle(.segmented)
                                .listRowSeparator(.hidden)
                            }
                            let filtered = downloadsOnly && !downloads.isEmpty
                            let displayed = filtered ? downloads : episodes
                            ForEach(displayed) { episode in
                                EpisodeRow(podcastDetail: true, playback: playback, episode: episode, library: library) { selected in
                                    if filtered {
                                        playback.select(selected, from: .downloadedShow(feedURL, showName))
                                    } else if let feedURL, library.follows.contains(where: { $0.url == feedURL }) {
                                        playback.select(selected, from: .feed(feedURL))
                                    } else {
                                        playback.selectPreview(selected, episodes: displayed)
                                    }
                                }
                            }
                            .onChange(of: downloads.isEmpty) { _, empty in
                                if empty { downloadsOnly = false }
                            }
                            if moreEpisodes, !filtered, let feedURL {
                                Button("Show More Episodes") { loadPage(feedURL, after: episodes.last) }
                                    .font(.footnote.weight(.medium))
                                    .foregroundStyle(Color.lightpodAccent)
                                    .disabled(loading)
                                    .listRowSeparator(.hidden)
                            }
                        }
                    }
                    .listStyle(.plain)
                    .frame(maxWidth: 568)
                    .frame(maxWidth: .infinity)
                    .toolbar {
                        if let feedURL, let feedTitle {
                            let following = library.follows.contains { $0.url == feedURL }
                            if following || !episodes.isEmpty {
                                ToolbarItem(placement: .primaryAction) {
                                    Button {
                                        let title = episodes.first?.show ?? feedTitle
                                        Task { await library.toggle(feedURL, title: title, episodes: episodes, validators: validators) }
                                    } label: {
                                        if following {
                                            Text("Gevolgd")
                                                .foregroundStyle(Color.metaGray)
                                        } else {
                                            Label("Follow", systemImage: "plus")
                                                .labelStyle(.titleAndIcon)
                                        }
                                    }
                                    .buttonStyle(.borderedProminent)
                                    .tint(following ? Color(white: 0.08) : Color.lightpodAccent)
                                    .accessibilityLabel(following ? Text("Unfollow") : Text("Follow"))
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
        .overlay {
            if feedTitle == nil && embedded && library.isLoaded && library.follows.isEmpty && query.isEmpty && shows.isEmpty &&
                !loading && message == nil && library.message == nil {
                EmptyTabMessage(icon: "antenna.radiowaves.left.and.right",
                                title: "No podcasts followed yet",
                                detail: "Search for a podcast and choose Follow to see its latest episodes.")
            }
        }
        .toolbar {
            if !embedded {
                ToolbarItem(placement: .confirmationAction) { Button("Close") { dismiss() } }
            }
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity)
        .onChange(of: requestedShow?.id, initial: true) { _, _ in
            guard let show = requestedShow, let url = show.feedURL else { return }
            requestedShow = nil
            searching = false
            open(url, title: show.show)
        }
        .onChange(of: library.archiveVersion) { _, _ in
            guard let feedURL else { return }
            if library.follows.contains(where: { $0.url == feedURL }) {
                loadPage(feedURL, after: nil)
            } else {
                moreEpisodes = false
            }
        }
        .onDisappear { request?.cancel(); loading = false }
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
                let ids = Set(found.map(\.id))
                previousShows = Array((found + previousShows.filter { !ids.contains($0.id) }).prefix(100))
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
            guard let found = try await Catalog.episodes(url, session: Catalog.interactiveSession) else { throw URLError(.badServerResponse) }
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
            catch let error as URLError where error.code == .timedOut {
                if !Task.isCancelled { message = "The server took too long to respond. Try again." }
            } catch {
                if !Task.isCancelled { message = "Couldn’t load the feed or search results. Check your connection or the RSS link and try again." }
            }
            if !Task.isCancelled { loading = false }
        }
    }
}

// Ralf's design "Lightpod – compact redesign", A, the same on iOS and Android. Instead of the mini player
// with the sleep timer, 15 seconds and the slider:
// - the player bar at the bottom is flat: a thin progress line, the title with the show and the time left,
//   and one play/pause button (or Retry after an error). Tapping the title opens the player sheet;
// - the player sheet: show and date, title, the slider and one row of buttons (sleep timer, 15 s back,
//   play/pause, 15 s forward, more). Under "more" are the show notes, in a sheet of their own, the
//   playlist and the download.

extension ShapeStyle where Self == Color {
    static var emptyStateText: Color { .white.opacity(0.25) }
    /// The accent of the whole app in Ralf's design: a lighter blue-green (#63E6E2) than Apple's .mint.
    static var lightpodAccent: Color { Color(red: 99 / 255, green: 230 / 255, blue: 226 / 255) }
    /// Secondary details: show and date, unselected tabs, icons.
    static var metaGray: Color { Color(red: 142 / 255, green: 142 / 255, blue: 147 / 255) }
    /// The borders of the player bar and the tabs, and the buttons behind a row.
    static var barBorder: Color { Color(red: 44 / 255, green: 44 / 255, blue: 46 / 255) }
    /// The line between episode rows.
    static var rowDivider: Color { Color(red: 35 / 255, green: 35 / 255, blue: 37 / 255) }
    /// The unplayed part of the progress line.
    static var lineTrack: Color { Color(red: 28 / 255, green: 28 / 255, blue: 30 / 255) }
    /// The text of the show notes.
    static var notesGray: Color { Color(red: 199 / 255, green: 199 / 255, blue: 204 / 255) }
}

private struct PlayerBar: View {
    let playback: Playback
    let episode: Episode
    @ScaledMetric(relativeTo: .subheadline) private var titleSize = 14.0
    let open: () -> Void

    var body: some View {
        VStack(spacing: 0) {
            Rectangle().fill(Color.barBorder).frame(height: 0.5)
            ProgressLine(playback: playback)
            HStack(spacing: 8) {
                Button(action: open) {
                    VStack(alignment: .leading, spacing: 2) {
                        Text(episode.title)
                            .font(.system(size: titleSize, weight: .semibold))
                            .foregroundStyle(.white)
                            .lineLimit(1)
                        Text(status)
                            .font(.caption)
                            .foregroundStyle(playback.playbackFailed ? Color.white : Color.metaGray)
                            .lineLimit(1)
                    }
                    .frame(maxWidth: .infinity, minHeight: 48, alignment: .leading)
                    .contentShape(Rectangle())
                }
                .buttonStyle(.plain)
                .accessibilityHint("Opens the player.")
                if playback.playbackFailed {
                    PlaybackRetry(playback: playback)
                        .buttonStyle(.plain)
                        .font(.subheadline.weight(.semibold))
                        .foregroundStyle(Color.lightpodAccent)
                        .frame(minWidth: 44, minHeight: 44)
                } else {
                    Button { playback.toggle() } label: {
                        Image(systemName: playback.active ? "pause.fill" : "play.fill")
                            .font(.system(size: 20))
                            .foregroundStyle(.white)
                            .frame(width: 44, height: 44)
                            .contentShape(Rectangle())
                    }
                    .buttonStyle(.plain)
                    .accessibilityLabel(playback.active ? "Pause" : "Resume playback")
                }
            }
            .padding(.leading, 16)
            .padding(.trailing, 6)
            .padding(.vertical, 4)
        }
        .background(.black)
    }

    /// "Couldn’t play episode", "Starting…", or the show with the minutes left.
    private var status: String {
        if playback.playbackFailed { return String(localized: "Couldn’t play episode") }
        if playback.showsStarting { return String(localized: "Starting…") }
        if let minutes = playback.remainingMinutes {
            return episode.show + " · " + String(localized: "\(minutes) min remaining")
        }
        return episode.show
    }
}

/// The 2-point progress line at the top of the player bar: only to look at, scrubbing is in the player sheet.
private struct ProgressLine: View {
    let playback: Playback

    private var fraction: Double {
        guard let duration = playback.durationSeconds, duration > 0 else { return 0 }
        return min(max(playback.elapsedSeconds / duration, 0), 1)
    }

    var body: some View {
        Rectangle()
            .fill(Color.lineTrack)
            .overlay(alignment: .leading) {
                GeometryReader { geometry in
                    Rectangle()
                        .fill(Color.lightpodAccent)
                        .frame(width: geometry.size.width * fraction)
                }
            }
            .frame(height: 2)
            .accessibilityHidden(true)
    }
}

/// The player sheet. Closing: the arrow, swiping down, or tapping beside it.
private struct PlaybackRetry: View {
    let playback: Playback

    var body: some View {
        if playback.localFileFailed {
            Menu("Retry") {
                Button("Download again") { Task { await playback.downloadAgain() } }
                Button("Stream episode") { playback.streamEpisode() }
            }
        } else {
            Button("Retry") { playback.play() }
        }
    }
}

private struct UpcomingEpisode: View {
    let playback: Playback
    let library: Library
    @State private var next: Episode?

    private struct Query: Equatable {
        let current: URL?
        let source: Playback.Source?
        let queued: URL?
        let playlist, downloads, archive, history: Int
        let stopping: Bool
    }

    var body: some View {
        let query = Query(current: playback.episode?.id, source: playback.source, queued: playback.queuedNextID,
                          playlist: library.playlistVersion, downloads: library.savedVersion,
                          archive: library.archiveVersion, history: playback.historyVersion,
                          stopping: playback.sleepTimer == .episodeEnd)
        VStack(alignment: .leading) {
            if query.stopping { Text("Stops after this episode") }
            else if let next, next.id == playback.queuedNextID {
                Menu {
                    Button("Cancel play next") { library.clearPick(restoreOrder: true) }
                } label: { Text("Up next: \(next.title)").lineLimit(2) }
            }
            else if let next { Text("Up next: \(next.title)").lineLimit(2) }
        }
        .font(.caption)
        .foregroundStyle(Color.metaGray)
        .padding(.top, query.stopping || next != nil ? 12 : 0)
        .task(id: query) {
            let item = query.stopping ? nil : await playback.upcomingEpisode()
            if !Task.isCancelled { next = item }
        }
    }
}

private struct PlayerSheet: View {
    let playback: Playback
    let library: Library
    var openShow: (Episode) -> Void
    @Environment(\.dismiss) private var dismiss
    @Environment(\.dynamicTypeSize) private var typeSize
    @State private var notesOpen = false
    @State private var contentHeight: CGFloat = 240

    var body: some View {
        Group {
            if let episode = playback.episode {
                ViewThatFits(in: .vertical) {
                    measuredContent(episode)
                    ScrollView { measuredContent(episode) }
                }
            }
        }
        .sheet(isPresented: $notesOpen) {
            ShowNotes(html: playback.episode?.notes ?? "")
        }
        .presentationDetents(typeSize.isAccessibilitySize ? [.large] : [.height(contentHeight)])
        .presentationDragIndicator(.visible)
        .presentationBackground(.black)
    }

    private func measuredContent(_ episode: Episode) -> some View {
        content(episode)
            .fixedSize(horizontal: false, vertical: true)
            .onGeometryChange(for: CGFloat.self) { geometry in
                ceil(geometry.size.height)
            } action: { height in
                if height > 0 { contentHeight = height }
            }
    }

    private func content(_ episode: Episode) -> some View {
        VStack(alignment: .leading, spacing: 0) {
            HStack(alignment: .top, spacing: 8) {
                VStack(alignment: .leading, spacing: 4) {
                    Button { openShow(episode) } label: { Text(details(episode)) }
                        .buttonStyle(.plain)
                        .disabled(episode.feedURL == nil)
                        .font(.caption)
                        .foregroundStyle(Color.metaGray)
                    Text(episode.title)
                        .font(.title3.weight(.bold))
                        .foregroundStyle(.white)
                        .fixedSize(horizontal: false, vertical: true)
                        .accessibilityAddTraits(.isHeader)
                }
                .frame(maxWidth: .infinity, alignment: .leading)
                Button { dismiss() } label: {
                    Image(systemName: "chevron.down")
                        .font(.system(size: 17, weight: .semibold))
                        .foregroundStyle(Color.metaGray)
                        .frame(width: 44, height: 44)
                        .contentShape(Rectangle())
                }
                .buttonStyle(.plain)
                .accessibilityLabel("Close player")
            }
            .padding(.top, 24)
            PlaybackBar(playback: playback)
                .id(episode.id)
                .padding(.top, 14)
            if playback.playbackFailed {
                Text("Couldn’t play episode").font(.caption)
            } else if playback.showsStarting {
                Text("Starting…").font(.caption)
            }
            controls(episode)
                .padding(.top, 10)
            UpcomingEpisode(playback: playback, library: library)

        }
        .padding(.horizontal, 20)
        .padding(.bottom, 16)

    }

    private func details(_ episode: Episode) -> String {
        var parts = [episode.show]
        if let date = episode.published { parts.append(shortEpisodeDate(date)) }
        return parts.joined(separator: " · ")
    }

    private func controls(_ episode: Episode) -> some View {
        HStack(spacing: 0) {
            SleepTimerMenu(playback: playback)
            Spacer(minLength: 0)
            if playback.playbackFailed {
                PlaybackRetry(playback: playback)
                    .buttonStyle(.plain)
                    .font(.body.weight(.semibold))
                    .foregroundStyle(Color.lightpodAccent)
                    .frame(minWidth: 44, minHeight: 44)
            } else {
                Button { playback.rewind() } label: {
                    Image(systemName: "gobackward.15")
                        .font(.system(size: 24))
                        .foregroundStyle(.white)
                        .frame(width: 52, height: 52)
                        .contentShape(Rectangle())
                }
                .buttonStyle(.plain)
                .accessibilityLabel("Back 15 seconds")
                Spacer(minLength: 0)
                // Play/pause: a circle with an accent border.
                Button { playback.toggle() } label: {
                    Image(systemName: playback.active ? "pause.fill" : "play.fill")
                        .font(.system(size: 24))
                        .foregroundStyle(Color.lightpodAccent)
                        .frame(width: 60, height: 60)
                        .overlay { Circle().stroke(Color.lightpodAccent, lineWidth: 1.5) }
                        .contentShape(Circle())
                }
                .buttonStyle(.plain)
                .accessibilityLabel(playback.active ? "Pause" : "Resume playback")
                Spacer(minLength: 0)
                Button { playback.forward() } label: {
                    Image(systemName: "goforward.15")
                        .font(.system(size: 24))
                        .foregroundStyle(.white)
                        .frame(width: 52, height: 52)
                        .contentShape(Rectangle())
                }
                .buttonStyle(.plain)
                .accessibilityLabel("Forward 15 seconds")
                .help("Forward 15 seconds")
            }
            Spacer(minLength: 0)
            actions(episode)
        }
    }

    /// "…": the show notes, in or out of the playlist, and downloading or removing the download.
    private func actions(_ episode: Episode) -> some View {
        let added = library.playlistIDs.contains(episode.id)
        let saved = library.savedIDs.contains(episode.id)
        let busy = library.busy.contains(episode.id)
        return Menu {
            if let notes = episode.notes, !notes.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
                Button { notesOpen = true } label: {
                    Label("Show notes", systemImage: "text.alignleft")
                }
            }
            if library.collectionsReady {
                if added {
                    Button { Task { await library.removeFromPlaylist(episode) } } label: {
                        Label("Remove from playlist", systemImage: "text.badge.minus")
                    }
                } else if library.isLoaded {
                    Button { Task { await library.queueForListening(episode) } } label: {
                        Label("Add to playlist", systemImage: "text.badge.plus")
                    }
                }
            }
            if library.isLoaded && !busy {
                if saved {
                    Button { Task { await library.remove(episode) } } label: {
                        Label("Remove download", systemImage: "trash")
                    }
                } else {
                    Button { Task { await library.download(episode) } } label: {
                        Label(library.failedDownloads.contains(episode.id) ? "Retry download" : "Download episode", systemImage: "arrow.down.to.line")
                    }
                }
            }
        } label: {
            Image(systemName: "ellipsis")
                .font(.system(size: 20))
                .foregroundStyle(Color.metaGray)
                .frame(width: 44, height: 44)
                .contentShape(Rectangle())
        }
        .accessibilityLabel("Episode actions")
    }
}

/// The moon with the sleep timer: 15, 30, 45 or 60 minutes, or the end of the episode.
private struct SleepTimerMenu: View {
    let playback: Playback

    var body: some View {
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
                .font(.system(size: 20))
                .foregroundStyle(playback.sleepTimer == nil ? Color.metaGray : Color.lightpodAccent)
                .frame(width: 44, height: 44)
                .contentShape(Rectangle())
        }
        .accessibilityLabel("Sleep timer")
        .accessibilityValue(playback.sleepTimer == nil ? "Off" : "On")
    }
}

/// The show notes in a sheet of their own, so the player sheet stays small.
private struct ShowNotes: View {
    let html: String
    @Environment(\.dismiss) private var dismiss

    var body: some View {
        VStack(alignment: .leading, spacing: 6) {
            HStack {
                Text("Show notes")
                    .font(.body.weight(.semibold))
                    .accessibilityAddTraits(.isHeader)
                Spacer()
                Button { dismiss() } label: {
                    Image(systemName: "chevron.down")
                        .font(.system(size: 17, weight: .semibold))
                        .foregroundStyle(Color.metaGray)
                        .frame(width: 44, height: 44)
                        .contentShape(Rectangle())
                }
                .buttonStyle(.plain)
                .accessibilityLabel("Close show notes")
            }
            ScrollView {
                Text(Self.text(html))
                    .font(.subheadline)
                    .lineSpacing(5)
                    .foregroundStyle(Color.notesGray)
                    .frame(maxWidth: .infinity, alignment: .leading)
                    .textSelection(.enabled)
            }
        }
        .padding(.horizontal, 20)
        .padding(.top, 20)
        .tint(Color.lightpodAccent)
        .presentationDetents([.fraction(0.9)])
        .presentationDragIndicator(.visible)
        .presentationBackground(.black)
    }

    /// The HTML from the feed as text: links stay tappable, other tags go, common entities are decoded.
    /// Deliberately not NSAttributedString's HTML import, which can load images from the internet.
    static func text(_ html: String) -> AttributedString {
        var text = html
        // In HTML a line break in the source is just a space; plain text keeps its lines.
        if text.range(of: "<[a-zA-Z/][^>]*>", options: .regularExpression) != nil {
            text = text.replacingOccurrences(of: "\\s+", with: " ", options: .regularExpression)
        }
        let replacements: [(String, String)] = [
            ("<a\\s[^>]*?href\\s*=\\s*[\"']([^\"']+)[\"'][^>]*>([\\s\\S]*?)</a>", "[$2]($1)"),
            ("<br\\s*/?>", "\n"),
            ("</li>", "\n"),
            ("</(p|div|h[1-6]|ul|ol|blockquote)>", "\n\n"),
            ("<li[^>]*>", "• "),
            ("<[^>]+>", ""),
            ("[ \\t]*\\n[ \\t]*", "\n"),
            ("\\n{3,}", "\n\n"),
        ]
        for (pattern, template) in replacements {
            text = text.replacingOccurrences(of: pattern, with: template, options: [.regularExpression, .caseInsensitive])
        }
        text = decodeEntities(text).trimmingCharacters(in: .whitespacesAndNewlines)
        let options = AttributedString.MarkdownParsingOptions(interpretedSyntax: .inlineOnlyPreservingWhitespace)
        return (try? AttributedString(markdown: text, options: options)) ?? AttributedString(text)
    }

    private static func decodeEntities(_ text: String) -> String {
        var result = ""
        var rest = text[...]
        while let ampersand = rest.firstIndex(of: "&") {
            result += rest[..<ampersand]
            let tail = rest[ampersand...]
            if let semicolon = tail.prefix(10).firstIndex(of: ";"),
               let decoded = entity(String(tail[tail.index(after: ampersand)..<semicolon])) {
                result += decoded
                rest = tail[tail.index(after: semicolon)...]
            } else {
                result += "&"
                rest = tail.dropFirst()
            }
        }
        return result + rest
    }

    private static func entity(_ name: String) -> String? {
        switch name {
        case "amp": return "&"
        case "lt": return "<"
        case "gt": return ">"
        case "quot": return "\""
        case "apos": return "'"
        case "nbsp": return " "
        default:
            let number: UInt32?
            if name.hasPrefix("#x") || name.hasPrefix("#X") {
                number = UInt32(name.dropFirst(2), radix: 16)
            } else if name.hasPrefix("#") {
                number = UInt32(name.dropFirst(), radix: 10)
            } else {
                number = nil
            }
            guard let number, let scalar = Unicode.Scalar(number) else { return nil }
            return String(Character(scalar))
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
                    Text("−" + timestamp(max(duration - position, 0)))
                }
                .font(.caption2.monospacedDigit())
                .foregroundStyle(Color.metaGray)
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
    private struct Request {
        let url: URL?
        var waiters: [UUID: CheckedContinuation<CGImage?, Never>]
    }
    private var requests: [String: Request] = [:]
    private var queued: [String] = []
    private var running: Set<String> = []
    private let failures = NSCache<NSString, NSDate>()

    init() {
        images.countLimit = 96
        failures.countLimit = 256
    }

    func image(file: String?, url: URL?, localOnly: Bool) async -> CGImage? {
        guard !Task.isCancelled, let key = file ?? url.map(Catalog.coverName) else { return nil }
        if let image = images.object(forKey: key as NSString) { return image }
        if localOnly {
            let image = await Self.load(key, url: nil)
            if let image { images.setObject(image, forKey: key as NSString) }
            return image
        }
        if let retry = failures.object(forKey: key as NSString), retry.timeIntervalSinceNow > 0 { return nil }
        let id = UUID()
        return await withTaskCancellationHandler {
            await withCheckedContinuation { waiter in
                if requests[key] == nil {
                    requests[key] = Request(url: url, waiters: [:])
                    queued.append(key)
                }
                requests[key]?.waiters[id] = waiter
                startQueued()
            }
        } onCancel: {
            Task { await self.cancel(key, id: id) }
        }
    }

    private func cancel(_ key: String, id: UUID) {
        requests[key]?.waiters.removeValue(forKey: id)?.resume(returning: nil)
        if requests[key]?.waiters.isEmpty == true && !running.contains(key) {
            requests.removeValue(forKey: key)
            queued.removeAll { $0 == key }
        }
    }

    private func startQueued() {
        while running.count < 2 && !queued.isEmpty {
            let key = queued.removeFirst()
            guard let request = requests[key] else { continue }
            running.insert(key)
            Task {
                let image = await Self.load(key, url: request.url)
                if let image { images.setObject(image, forKey: key as NSString) }
                else { failures.setObject(Date(timeIntervalSinceNow: 60) as NSDate, forKey: key as NSString) }
                let finished = requests.removeValue(forKey: key)
                running.remove(key)
                if let finished {
                    for waiter in finished.waiters.values { waiter.resume(returning: image) }
                }
                startQueued()
            }
        }
    }

    @concurrent private static func load(_ key: String, url: URL?) async -> CGImage? {
        let local = URL.cachesDirectory.appending(path: key)
        if !FileManager.default.fileExists(atPath: local.path) {
            guard let url, await Catalog.thumbnail(url) != nil else { return nil }
        }
        guard let source = CGImageSourceCreateWithURL(local as CFURL, nil) else { return nil }
        return CGImageSourceCreateImageAtIndex(source, 0, nil)
    }
}

private struct CoverThumbnail: View {
    let file: String?
    let url: URL?
    var size: CGFloat = 36
    var localOnly = false
    @Environment(\.isEnabled) private var enabled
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
        .task(id: enabled ? (file ?? url?.absoluteString) : nil) {
            guard enabled else { return }
            image = nil
            let loaded = await CoverImageCache.shared.image(file: file, url: url, localOnly: localOnly)
            if !Task.isCancelled { image = loaded }
        }
    }
}
