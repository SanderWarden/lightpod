import Foundation
import CryptoKit
import ImageIO
import UniformTypeIdentifiers

nonisolated struct Episode: Codable, Identifiable, Equatable {
    let title: String
    let show: String
    let url: URL
    var guid: String? = nil
    var feedURL: URL? = nil
    var coverFile: String? = nil
    var coverURL: URL? = nil
    var firstSeen: Date? = nil
    var published: Date? = nil
    /// The show notes from the feed (HTML), cut to `Catalog.maximumNotes` characters (Ralf's design).
    var notes: String? = nil
    var id: URL { url }
}

nonisolated struct Show: Decodable, Identifiable {
    let collectionName: String
    let feedUrl: URL?
    var artworkUrl60: URL?
    let collectionId: Int
    var id: Int { collectionId }
}

nonisolated struct FeedValidators: Equatable {
    var etag: String?
    var modified: String?
}

nonisolated struct FeedContent {
    let episodes: [Episode]
    let cover: URL?
    let validators: FeedValidators
}

nonisolated enum Catalog {
    /// Longer show notes are cut, so the archive doesn't grow needlessly.
    static let maximumNotes = 10_000

    static let interactiveSession: URLSession = {
        let config = URLSessionConfiguration.default
        config.timeoutIntervalForResource = 20
        return URLSession(configuration: config)
    }()

    static func data(_ url: URL) async throws -> Data {
        let (data, response) = try await interactiveSession.data(from: url)
        guard let http = response as? HTTPURLResponse, (200..<300).contains(http.statusCode) else {
            throw URLError(.badServerResponse)
        }
        return data
    }

    static func search(_ query: String, country: String) async throws -> [Show] {
        var parts = URLComponents()
        parts.scheme = "https"
        parts.host = "itunes.apple.com"
        parts.path = "/search"
        parts.queryItems = ["term": query, "entity": "podcast", "country": country, "limit": "25"].map(URLQueryItem.init)
        guard let url = parts.url else { throw URLError(.badURL) }
        struct Response: Decodable { let results: [Show] }
        return try JSONDecoder().decode(Response.self, from: await data(url)).results.filter { $0.feedUrl != nil }
    }

    @concurrent static func episodes(_ url: URL, validators: FeedValidators = FeedValidators(), session: URLSession = .shared) async throws -> FeedContent? {
        var request = URLRequest(url: url, cachePolicy: .reloadIgnoringLocalCacheData)
        request.setValue(validators.etag, forHTTPHeaderField: "If-None-Match")
        request.setValue(validators.modified, forHTTPHeaderField: "If-Modified-Since")
        let (bytes, http) = try await BoundedTransfer.load(request, limit: 8 * 1024 * 1024, configuration: session.configuration, accepts: { $0 == 200 || $0 == 304 })
        if http.statusCode == 304, validators != FeedValidators() { return nil }
        guard http.statusCode == 200 else { throw URLError(.badServerResponse) }
        let received = FeedValidators(etag: http.value(forHTTPHeaderField: "ETag"), modified: http.value(forHTTPHeaderField: "Last-Modified"))
        let parser = XMLParser(data: bytes)
        let reader = FeedReader(base: url)
        parser.delegate = reader
        guard parser.parse() || reader.episodes.count == 150 else { throw URLError(.cannotParseResponse) }
        guard let link = reader.coverURL else { return FeedContent(episodes: reader.episodes, cover: nil, validators: received) }
        let file = coverName(link)
        let episodes = reader.episodes.map { episode in
            var item = episode
            item.coverURL = link
            item.coverFile = file
            return item
        }
        return FeedContent(episodes: episodes, cover: link, validators: received)
    }

    static func coverName(_ url: URL) -> String {
        "cover-" + SHA256.hash(data: Data(url.absoluteString.utf8)).map { String(format: "%02x", $0) }.joined() + ".png"
    }

    @concurrent static func thumbnail(_ url: URL) async -> String? {
        let name = coverName(url)
        let file = URL.cachesDirectory.appending(path: name)
        if FileManager.default.fileExists(atPath: file.path) { return name }
        guard !Task.isCancelled, let (data, _) = try? await BoundedTransfer.load(URLRequest(url: url), limit: 2 * 1024 * 1024),
              let source = CGImageSourceCreateWithData(data as CFData, nil),
              let image = CGImageSourceCreateThumbnailAtIndex(source, 0, [
                kCGImageSourceCreateThumbnailFromImageAlways: true,
                kCGImageSourceCreateThumbnailWithTransform: true,
                kCGImageSourceThumbnailMaxPixelSize: 160
              ] as CFDictionary) else { return nil }
        let bytes = NSMutableData()
        guard let destination = CGImageDestinationCreateWithData(bytes, UTType.png.identifier as CFString, 1, nil) else { return nil }
        CGImageDestinationAddImage(destination, image, nil)
        guard CGImageDestinationFinalize(destination) else { return nil }
        do { try (bytes as Data).write(to: file, options: .atomic); return name }
        catch { return nil }
    }
}

private nonisolated final class FeedReader: NSObject, XMLParserDelegate {
    let base: URL
    var episodes: [Episode] = []
    private var path: [String] = []
    private var guid = ""
    private var dateText = ""
    private let formatter: DateFormatter = {
        let formatter = DateFormatter()
        formatter.locale = Locale(identifier: "en_US_POSIX")
        formatter.dateFormat = "EEE, d MMM yyyy HH:mm:ss Z"
        return formatter
    }()
    private var title = ""
    private var show = ""
    var coverURL: URL?
    private var imageText = ""
    private func imageURL(_ text: String) -> URL? {
        guard let url = URL(string: text.trimmingCharacters(in: .whitespacesAndNewlines), relativeTo: base)?.absoluteURL,
              ["https", "http"].contains(url.scheme) else { return nil }
        return url
    }
    private var audio: URL?
    private var seen = Set<URL>()
    private var notes = ["description": "", "content:encoded": "", "itunes:summary": ""]

    init(base: URL) { self.base = base }

    func parser(_ parser: XMLParser, didStartElement name: String, namespaceURI: String?, qualifiedName: String?, attributes: [String: String]) {
        path.append(name)
        if path.suffix(2).elementsEqual(["channel", "itunes:image"]), let href = attributes["href"] { coverURL = imageURL(href) }
        if name == "item" {
            title = ""; guid = ""; dateText = ""; audio = nil
            notes = notes.mapValues { _ in "" }
        }
        if name == "enclosure", path.dropLast().last == "item", let link = attributes["url"],
           let url = URL(string: link, relativeTo: base)?.absoluteURL, ["http","https"].contains(url.scheme) {
            audio = url
        }
    }

    func parser(_ parser: XMLParser, foundCharacters string: String) {
        if path.suffix(3).elementsEqual(["channel", "image", "url"]) { imageText += string }
        if path.suffix(2).elementsEqual(["item", "guid"]) { guid += string }
        if path.suffix(2).elementsEqual(["item", "pubDate"]) { dateText += string }
        // Show notes: description, else content:encoded, else itunes:summary.
        if path.dropLast().last == "item", let name = path.last, let current = notes[name], current.count < Catalog.maximumNotes {
            notes[name] = current + string.prefix(Catalog.maximumNotes - current.count)
        }
        guard path.last == "title" else { return }
        switch path.dropLast().last {
        case "channel": show += string
        case "item": title += string
        default: break
        }
    }

    func parser(_ parser: XMLParser, foundCDATA data: Data) {
        self.parser(parser, foundCharacters: String(decoding: data, as: UTF8.self))
    }

    func parser(_ parser: XMLParser, didEndElement name: String, namespaceURI: String?, qualifiedName: String?) {
        if path.suffix(3).elementsEqual(["channel", "image", "url"]), coverURL == nil { coverURL = imageURL(imageText) }
        if name == "item", let audio, seen.insert(audio).inserted {
            let identifier = guid.trimmingCharacters(in: .whitespacesAndNewlines)
            let note = ["description", "content:encoded", "itunes:summary"]
                .compactMap { notes[$0]?.trimmingCharacters(in: .whitespacesAndNewlines) }
                .first { !$0.isEmpty }
            episodes.append(Episode(title: title.trimmingCharacters(in: .whitespacesAndNewlines), show: show.trimmingCharacters(in: .whitespacesAndNewlines), url: audio, guid: identifier.isEmpty ? nil : identifier, feedURL: base, published: formatter.date(from: dateText.trimmingCharacters(in: .whitespacesAndNewlines)), notes: note))
        }
        path.removeLast()
        if episodes.count == 150 { parser.abortParsing() }
    }
}


// URLSession serializes a session's delegate callbacks. Only those callbacks
// mutate the buffer; task cancellation is safe from any thread.
private nonisolated final class BoundedTransfer: NSObject, URLSessionDataDelegate, @unchecked Sendable {
    private let limit: Int
    private let accepts: @Sendable (Int) -> Bool
    private var response: HTTPURLResponse?
    private var responseError: URLError?

    private init(limit: Int, accepts: @escaping @Sendable (Int) -> Bool) {
        self.limit = limit
        self.accepts = accepts
    }
    private let startLock = NSLock()
    private var cancelled = false
    private var started = false
    private var tooLarge = false
    private var bytes = Data()
    private var continuation: CheckedContinuation<(Data, HTTPURLResponse), Error>?

    static func load(_ request: URLRequest, limit: Int, configuration: URLSessionConfiguration = .ephemeral,
                     accepts: @escaping @Sendable (Int) -> Bool = { (200..<300).contains($0) }) async throws -> (Data, HTTPURLResponse) {
        let transfer = BoundedTransfer(limit: limit, accepts: accepts)
        let session = URLSession(configuration: configuration, delegate: transfer, delegateQueue: nil)
        let task = session.dataTask(with: request)
        defer { session.invalidateAndCancel() }
        return try await withTaskCancellationHandler {
            try await withCheckedThrowingContinuation { continuation in
                transfer.startLock.withLock {
                    if transfer.cancelled {
                        continuation.resume(throwing: CancellationError())
                    } else {
                        transfer.continuation = continuation
                        transfer.started = true
                        task.resume()
                    }
                }
            }
        } onCancel: {
            transfer.startLock.withLock {
                transfer.cancelled = true
                if transfer.started { task.cancel() }
            }
        }
    }

    func urlSession(_ session: URLSession, dataTask: URLSessionDataTask, didReceive response: URLResponse,
                    completionHandler: @escaping (URLSession.ResponseDisposition) -> Void) {
        guard let http = response as? HTTPURLResponse, accepts(http.statusCode) else {
            responseError = URLError(.badServerResponse)
            completionHandler(.cancel)
            return
        }
        self.response = http
        tooLarge = http.statusCode != 304 && response.expectedContentLength > Int64(limit)
        completionHandler(tooLarge ? .cancel : .allow)
    }

    func urlSession(_ session: URLSession, dataTask: URLSessionDataTask, didReceive data: Data) {
        guard !tooLarge else { return }
        guard data.count <= limit - bytes.count else {
            tooLarge = true
            dataTask.cancel()
            return
        }
        bytes.append(data)
    }

    func urlSession(_ session: URLSession, task: URLSessionTask, didCompleteWithError error: Error?) {
        if tooLarge { continuation?.resume(throwing: URLError(.dataLengthExceedsMaximum)) }
        else if let error = responseError as Error? ?? error { continuation?.resume(throwing: error) }
        else if let response { continuation?.resume(returning: (bytes, response)) }
        else { continuation?.resume(throwing: URLError(.badServerResponse)) }
        continuation = nil
    }
}
