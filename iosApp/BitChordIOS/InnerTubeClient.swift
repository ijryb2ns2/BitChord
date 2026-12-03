import Foundation

enum InnerTubeError: Error, LocalizedError {
    case http(Int)
    case decoding(String)
    case noStream
    case noVideoStream

    var errorDescription: String? {
        switch self {
        case .http(let code):
            return "YouTube Music request failed (HTTP \(code))."
        case .decoding(let detail):
            return "Could not parse YouTube Music response: \(detail)"
        case .noStream:
            return "No playable audio stream for this track."
        case .noVideoStream:
            return "No playable video stream is available for this item."
        }
    }
}

/// Minimal Innertube (youtubei) client, mirroring
/// shared/src/jvmSharedMain/kotlin/com/music/bitchord/data/innertube/Innertube.kt:
/// WEB_REMIX against music.youtube.com for search, ANDROID_MUSIC for the
/// player endpoint that mints audio stream URLs. No sign-in — guest browsing,
/// exactly like a fresh Android install before login.
final class InnerTubeClient {
    static let shared = InnerTubeClient()

    private let session: URLSession
    private let apiKey = "AIzaSyC9XL3ZjWddXya6XNWlOcealAtXgAjeVZA"
    private let webRemixVersion = "1.20250101.01.00"
    private let androidMusicVersion = "7.21.50"

    init(session: URLSession = .shared) {
        self.session = session
    }

    // MARK: - Search

    enum SearchFilter: String, CaseIterable, Identifiable {
        case all, songs, videos, albums, artists, playlists
        var id: String { rawValue }
        var label: String {
            switch self {
            case .all: return "全部"; case .songs: return "歌曲"; case .videos: return "影片"
            case .albums: return "專輯"; case .artists: return "歌手"; case .playlists: return "歌單"
            }
        }
        var params: String? {
            switch self {
            case .all: return nil
            case .songs: return "EgWKAQIIAWoKEAkQChAFEAMQBA=="
            case .videos: return "EgWKAQIQAWoKEAkQChAFEAMQBA=="
            case .albums: return "EgWKAQIYAWoKEAkQChAFEAMQBA=="
            case .artists: return "EgWKAQIgAWoKEAkQChAFEAMQBA=="
            case .playlists: return "EgWKAQIoAWoKEAkQChAFEAMQBA=="
            }
        }
    }

    struct BrowseItem: Identifiable, Hashable {
        let id: String
        let title: String
        let subtitle: String
        let thumbnailURL: URL?
        let params: String?
    }
    struct BrowseContent {
        let songs: [Song]
        let items: [BrowseItem]
    }

    func search(query: String, filter: SearchFilter = .all) async throws -> BrowseContent {
        var body: [String: Any] = [
            "context": [
                "client": [
                    "clientName": "WEB_REMIX",
                    "clientVersion": webRemixVersion,
                    "hl": "en",
                    "gl": "US"
                ]
            ],
            "query": query
        ]
        if let params = filter.params { body["params"] = params }
        let json = try await post(path: "search", body: body)
        return BrowseContent(songs: Self.parseSearch(json), items: Self.parseBrowseItems(json))
    }

    func browse(id: String, params: String? = nil) async throws -> BrowseContent {
        var body: [String: Any] = [
            "context": ["client": ["clientName": "WEB_REMIX", "clientVersion": webRemixVersion,
                                    "hl": "en", "gl": "US"]],
            "browseId": id
        ]
        if let params { body["params"] = params }
        let json = try await post(path: "browse", body: body)
        return BrowseContent(songs: Self.parseSearch(json), items: Self.parseBrowseItems(json))
    }

    struct ExploreSection: Identifiable {
        let title: String
        let items: [ExploreGenre]
        var id: String { title }
    }

    struct ExploreGenre: Identifiable {
        let title: String
        let browseID: String
        let params: String?
        var id: String { browseID + "|" + (params ?? "") }
        var browseItem: BrowseItem {
            BrowseItem(id: browseID, title: title, subtitle: "", thumbnailURL: nil, params: params)
        }
    }

    /// Android's Explore page uses the moods-and-genres grid, not the home feed.
    func explore() async throws -> [ExploreSection] {
        let body: [String: Any] = [
            "context": ["client": ["clientName": "WEB_REMIX", "clientVersion": webRemixVersion,
                                    "hl": "en", "gl": "US"]],
            "browseId": "FEmusic_moods_and_genres"
        ]
        return Self.parseExplore(try await post(path: "browse", body: body))
    }

    static func parseExplore(_ json: [String: Any]) -> [ExploreSection] {
        func text(_ value: Any?) -> String {
            guard let node = value as? [String: Any] else { return "" }
            if let simple = node["simpleText"] as? String { return simple }
            return (node["runs"] as? [[String: Any]] ?? []).compactMap { $0["text"] as? String }.joined()
        }
        let contents = json["contents"] as? [String: Any]
        let single = contents?["singleColumnBrowseResultsRenderer"] as? [String: Any]
        let tabs = single?["tabs"] as? [[String: Any]] ?? []
        let tab = tabs.first?["tabRenderer"] as? [String: Any]
        let tabContent = tab?["content"] as? [String: Any]
        let list = tabContent?["sectionListRenderer"] as? [String: Any]
        let sections = list?["contents"] as? [[String: Any]] ?? []
        var parsed: [ExploreSection] = []
        for section in sections {
            guard let grid = section["gridRenderer"] as? [String: Any] else { continue }
            let header = (grid["header"] as? [String: Any])?["gridHeaderRenderer"] as? [String: Any]
            let title = text(header?["title"]).trimmingCharacters(in: .whitespacesAndNewlines)
            guard !title.isEmpty else { continue }
            var items: [ExploreGenre] = []
            var seen = Set<String>()
            for item in grid["items"] as? [[String: Any]] ?? [] {
                guard let button = item["musicNavigationButtonRenderer"] as? [String: Any] else { continue }
                let command = button["clickCommand"] as? [String: Any]
                let navigation = button["navigationEndpoint"] as? [String: Any]
                guard let endpoint = (command?["browseEndpoint"] as? [String: Any]) ?? (navigation?["browseEndpoint"] as? [String: Any]),
                      let id = endpoint["browseId"] as? String, !id.isEmpty else { continue }
                let label = text(button["buttonText"]).trimmingCharacters(in: .whitespacesAndNewlines)
                guard !label.isEmpty else { continue }
                let genre = ExploreGenre(title: label, browseID: id, params: endpoint["params"] as? String)
                if seen.insert(genre.id).inserted { items.append(genre) }
            }
            if !items.isEmpty { parsed.append(ExploreSection(title: title, items: items)) }
        }
        // Match Android's removal of "For you" and duplicated shortcut grids.
        return parsed.enumerated().compactMap { index, section in
            let laterIDs = Set(parsed.dropFirst(index + 1).flatMap { $0.items.map(\.id) })
            guard section.title.caseInsensitiveCompare("For you") != .orderedSame,
                  !section.items.contains(where: { laterIDs.contains($0.id) }) else { return nil }
            return section
        }
    }

    // MARK: - Player

    func streamURL(videoId: String, video: Bool = false) async throws -> URL {
        let body: [String: Any] = [
            "context": [
                "client": [
                    "clientName": "ANDROID_MUSIC",
                    "clientVersion": androidMusicVersion,
                    "hl": "en",
                    "gl": "US",
                    "androidSdkVersion": 34
                ]
            ],
            "videoId": videoId,
            "contentLength": 0,
            "playbackContext": [
                "contentPlaybackContext": [
                    "vis": 0,
                    "splay": false,
                    "lactMilliseconds": "-1"
                ]
            ]
        ]
        let json = try await post(path: "player", body: body)
        guard let streaming = json["streamingData"] as? [String: Any] else {
            throw video ? InnerTubeError.noVideoStream : InnerTubeError.noStream
        }
        let adaptive = streaming["adaptiveFormats"] as? [[String: Any]] ?? []
        // AVPlayer supports AAC in MP4, but not YouTube's WebM/Opus streams.
        let audio = adaptive.filter { ($0["mimeType"] as? String ?? "").hasPrefix("audio/mp4") }
        let combined = (streaming["formats"] as? [[String: Any]] ?? []).filter { ($0["mimeType"] as? String ?? "").hasPrefix("video/mp4") }
        // Only progressive formats have both audio and video; adaptive video
        // alone would be silent in AVPlayer.
        let candidates = video ? combined : (audio.isEmpty ? combined : audio)
        let best = candidates
            .compactMap { format -> (Int, String)? in
                guard let url = format["url"] as? String else { return nil }
                let bitrate = (format["bitrate"] as? NSNumber)?.intValue ?? 0
                return (bitrate, url)
            }
            .max(by: { $0.0 < $1.0 })
        guard let urlString = best?.1, let url = URL(string: urlString) else {
            throw video ? InnerTubeError.noVideoStream : InnerTubeError.noStream
        }
        return url
    }

    // MARK: - Transport

    private func post(path: String, body: [String: Any]) async throws -> [String: Any] {
        var request = URLRequest(
            url: URL(string: "https://music.youtube.com/youtubei/v1/\(path)?alt=json&key=\(apiKey)")!
        )
        request.httpMethod = "POST"
        request.timeoutInterval = 15
        request.setValue("application/json", forHTTPHeaderField: "Content-Type")
        request.setValue("https://music.youtube.com", forHTTPHeaderField: "Origin")
        request.setValue("https://music.youtube.com/", forHTTPHeaderField: "Referer")
        request.setValue(
            "Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0 Safari/537.36",
            forHTTPHeaderField: "User-Agent"
        )
        request.httpBody = try JSONSerialization.data(withJSONObject: body)
        let (data, response) = try await session.data(for: request)
        guard let http = response as? HTTPURLResponse, (200..<300).contains(http.statusCode) else {
            throw InnerTubeError.http((response as? HTTPURLResponse)?.statusCode ?? -1)
        }
        guard let json = try JSONSerialization.jsonObject(with: data) as? [String: Any] else {
            throw InnerTubeError.decoding("top level is not an object")
        }
        return json
    }

    // MARK: - Search parsing

    static func parseSearch(_ json: [String: Any]) -> [Song] {
        // Innertube nests shelves under contents/tabbedSearchResultsRenderer.
        // Walk the response so shelves in different tabs are handled alike.
        var songs: [Song] = []
        var seen = Set<String>()
        func walk(_ value: Any) {
            if let object = value as? [String: Any] {
                if let song = parseResponsiveItem(object) ?? parseTwoRowItem(object),
                   seen.insert(song.id).inserted {
                    songs.append(song)
                }
                for child in object.values { walk(child) }
            } else if let array = value as? [Any] {
                for child in array { walk(child) }
            }
        }
        walk(json)
        return songs
    }

    static func parseBrowseItems(_ json: [String: Any]) -> [BrowseItem] {
        var items: [BrowseItem] = []
        var seen = Set<String>()
        func runs(_ value: Any?) -> String {
            guard let text = value as? [String: Any] else { return "" }
            if let simple = text["simpleText"] as? String { return simple }
            return (text["runs"] as? [[String: Any]] ?? []).compactMap { $0["text"] as? String }.joined()
        }
        func parse(_ row: [String: Any], twoRow: Bool) -> BrowseItem? {
            guard let endpoint = (row["navigationEndpoint"] as? [String: Any])?["browseEndpoint"] as? [String: Any],
                  let id = endpoint["browseId"] as? String,
                  id.hasPrefix("MPRE") || id.hasPrefix("UC") || id.hasPrefix("VL") || id.hasPrefix("PL") else { return nil }
            let title: String
            let subtitle: String
            let thumbNode: [String: Any]?
            if twoRow {
                title = runs(row["title"])
                subtitle = runs(row["subtitle"])
                thumbNode = (row["thumbnailRenderer"] as? [String: Any])?["musicThumbnailRenderer"] as? [String: Any]
            } else {
                let columns = row["flexColumns"] as? [[String: Any]] ?? []
                func column(_ index: Int) -> String {
                    guard columns.indices.contains(index),
                          let wrapper = columns[index]["musicResponsiveListItemFlexColumnRenderer"] as? [String: Any] else { return "" }
                    return runs(wrapper["text"])
                }
                title = column(0); subtitle = column(1)
                thumbNode = (row["thumbnail"] as? [String: Any])?["musicThumbnailRenderer"] as? [String: Any]
            }
            guard !title.isEmpty else { return nil }
            let thumbnails = (thumbNode?["thumbnail"] as? [String: Any])?["thumbnails"] as? [[String: Any]]
            let url = (thumbnails?.last?["url"] as? String).flatMap(URL.init(string:))
            return BrowseItem(id: id, title: title, subtitle: subtitle, thumbnailURL: url, params: endpoint["params"] as? String)
        }
        func walk(_ value: Any) {
            if let object = value as? [String: Any] {
                if let row = object["musicResponsiveListItemRenderer"] as? [String: Any],
                   let item = parse(row, twoRow: false), seen.insert(item.id).inserted { items.append(item) }
                if let row = object["musicTwoRowItemRenderer"] as? [String: Any],
                   let item = parse(row, twoRow: true), seen.insert(item.id).inserted { items.append(item) }
                for child in object.values { walk(child) }
            } else if let array = value as? [Any] { for child in array { walk(child) } }
        }
        walk(json)
        return items
    }

    private static func parseResponsiveItem(_ item: [String: Any]) -> Song? {
        guard
            let row = item["musicResponsiveListItemRenderer"] as? [String: Any],
            (row["navigationEndpoint"] as? [String: Any])?["browseEndpoint"] == nil,
            let videoId = ((row["playlistItemData"] as? [String: Any])?["videoId"] as? String)
                ?? (((row["navigationEndpoint"] as? [String: Any])?["watchEndpoint"] as? [String: Any])?["videoId"] as? String),
            let columns = row["flexColumns"] as? [[String: Any]],
            !columns.isEmpty
        else { return nil }

        func text(at index: Int) -> String {
            guard columns.indices.contains(index),
                  let column = columns[index]["musicResponsiveListItemFlexColumnRenderer"] as? [String: Any],
                  let text = column["text"] as? [String: Any],
                  let runs = text["runs"] as? [[String: Any]] else { return "" }
            return runs.compactMap { $0["text"] as? String }.joined()
        }

        let title = text(at: 0)
        guard !title.isEmpty else { return nil }

        let thumbnail = (row["thumbnail"] as? [String: Any])?["musicThumbnailRenderer"] as? [String: Any]
        let thumbs = thumbnail?["thumbnail"] as? [String: Any]
        let urls = thumbs?["thumbnails"] as? [[String: Any]]
        let thumbString = urls?.last?["url"] as? String

        let duration = text(at: 3)
        let album = text(at: 2)
        return Song(
            id: videoId,
            title: title,
            artist: text(at: 1),
            thumbnailURL: thumbString.flatMap { URL(string: $0) },
            durationText: duration.isEmpty ? nil : duration,
            albumName: album.isEmpty ? nil : album
        )
    }

    private static func parseTwoRowItem(_ item: [String: Any]) -> Song? {
        guard
            let row = item["musicTwoRowItemRenderer"] as? [String: Any],
            let endpoint = (row["navigationEndpoint"] as? [String: Any])?["watchEndpoint"] as? [String: Any],
            let videoId = endpoint["videoId"] as? String,
            let titleRuns = (row["title"] as? [String: Any])?["runs"] as? [[String: Any]],
            let title = titleRuns.first?["text"] as? String,
            !title.isEmpty
        else { return nil }

        let subtitleRuns = (row["subtitle"] as? [String: Any])?["runs"] as? [[String: Any]] ?? []
        let subtitle = subtitleRuns.compactMap { $0["text"] as? String }.joined()
        let thumbs = (row["thumbnailRenderer"] as? [String: Any])?["musicThumbnailRenderer"] as? [String: Any]
        let urls = (thumbs?["thumbnail"] as? [String: Any])?["thumbnails"] as? [[String: Any]]
        let thumbString = urls?.last?["url"] as? String

        return Song(
            id: videoId,
            title: title,
            artist: subtitle,
            thumbnailURL: thumbString.flatMap { URL(string: $0) },
            durationText: nil,
            albumName: nil
        )
    }
}
