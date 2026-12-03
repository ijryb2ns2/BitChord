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
        case all, songs, videos
        var id: String { rawValue }
        var label: String {
            switch self { case .all: return "全部"; case .songs: return "歌曲"; case .videos: return "影片" }
        }
        var params: String? {
            switch self {
            case .all: return nil
            case .songs: return "EgWKAQIIAWoKEAkQChAFEAMQBA=="
            case .videos: return "EgWKAQIQAWoKEAkQChAFEAMQBA=="
            }
        }
    }

    func search(query: String, filter: SearchFilter = .all) async throws -> [Song] {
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
        return Self.parseSearch(json)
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

    private static func parseResponsiveItem(_ item: [String: Any]) -> Song? {
        guard
            let row = item["musicResponsiveListItemRenderer"] as? [String: Any],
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
