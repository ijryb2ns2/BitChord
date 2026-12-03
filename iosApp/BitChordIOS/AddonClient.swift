import Foundation
import AVFoundation

struct AddonCandidate: Identifiable {
    let id: String
    let title: String
    let artist: String
    let duration: Double?
    let quality: String
    let directURL: String?
}

struct AddonChoice: Identifiable {
    let id: String
    let name: String
}

struct AddonDescriptor {
    let name: String
    let settings: [URLQueryItem]
    let qualityChoices: [AddonChoice]
}

struct AddonStreamResult {
    let url: URL
    let quality: String
}

enum AddonError: LocalizedError {
    case invalidURL, invalidResponse, unsupported(String), noMatch, timeout
    var errorDescription: String? {
        switch self {
        case .invalidURL: return "Use an HTTPS addon root or manifest URL without a query or password."
        case .invalidResponse: return "The addon did not return a usable response."
        case .unsupported(let message): return message
        case .noMatch: return "No exact title, artist and duration match was found."
        case .timeout: return "The addon took too long. The current song was not changed."
        }
    }
}

// No credentials or URLs are persisted. Do not forward an addon's requests to
// another host or a non-HTTPS origin on redirect.
private final class AddonRedirectGuard: NSObject, URLSessionTaskDelegate {
    func urlSession(_ session: URLSession, task: URLSessionTask,
                    willPerformHTTPRedirection response: HTTPURLResponse,
                    newRequest request: URLRequest,
                    completionHandler: @escaping (URLRequest?) -> Void) {
        guard let original = task.originalRequest?.url, let target = request.url,
              target.scheme?.lowercased() == "https", target.host?.lowercased() == original.host?.lowercased(),
              (target.port ?? 443) == (original.port ?? 443) else { completionHandler(nil); return }
        completionHandler(request)
    }
}

final class IOSAddonClient {
    private let base: URL
    private let delegate = AddonRedirectGuard()
    private lazy var session: URLSession = {
        let config = URLSessionConfiguration.ephemeral
        config.timeoutIntervalForRequest = 6
        config.timeoutIntervalForResource = 10
        config.waitsForConnectivity = false
        return URLSession(configuration: config, delegate: delegate, delegateQueue: nil)
    }()

    init(address: String) throws {
        guard var parts = URLComponents(string: address.trimmingCharacters(in: .whitespacesAndNewlines)),
              parts.scheme?.lowercased() == "https", parts.host != nil,
              parts.user == nil, parts.password == nil, parts.query == nil, parts.fragment == nil else {
            throw AddonError.invalidURL
        }
        while parts.path.hasSuffix("/") { parts.path.removeLast() }
        if parts.path.lowercased().hasSuffix("/manifest.json") {
            parts.path = String(parts.path.dropLast("/manifest.json".count))
        }
        guard let url = parts.url else { throw AddonError.invalidURL }
        base = url
    }

    private func endpoint(_ path: [String], query: [URLQueryItem] = []) throws -> URL {
        var url = base
        for segment in path { url.appendPathComponent(segment) }
        guard var components = URLComponents(url: url, resolvingAgainstBaseURL: false) else { throw AddonError.invalidURL }
        components.queryItems = query.isEmpty ? nil : query
        guard let result = components.url else { throw AddonError.invalidURL }
        return result
    }

    private func get(_ url: URL) async throws -> [String: Any] {
        var request = URLRequest(url: url)
        request.timeoutInterval = 6
        request.setValue("application/json", forHTTPHeaderField: "Accept")
        let (data, response) = try await session.data(for: request)
        guard let http = response as? HTTPURLResponse, (200..<300).contains(http.statusCode), data.count <= 2_000_000,
              let json = try JSONSerialization.jsonObject(with: data) as? [String: Any] else { throw AddonError.invalidResponse }
        return json
    }

    private func flag(_ value: Any?) -> Bool {
        if let number = value as? NSNumber { return number.boolValue }
        if let string = value as? String { return ["true", "1", "yes"].contains(string.lowercased()) }
        return false
    }

    func manifest() async throws -> AddonDescriptor {
        let json = try await get(endpoint(["manifest.json"]))
        guard let id = json["id"] as? String, !id.isEmpty else { throw AddonError.invalidResponse }
        if flag(json["bitchordAuth"]) { throw AddonError.unsupported("This addon requires Android BitChord verification, which iOS does not support yet.") }
        if flag(json["checkValidLossless"]) { throw AddonError.unsupported("This addon requires lossless-output verification, which iOS does not support yet.") }
        let resources = json["resources"] as? [String] ?? []
        guard resources.isEmpty || resources.contains(where: { $0.lowercased() == "search" }) else { throw AddonError.invalidResponse }
        var defaults: [URLQueryItem] = []
        var choices: [AddonChoice] = []
        for setting in json["settings"] as? [[String: Any]] ?? [] {
            guard let key = setting["key"] as? String, !key.isEmpty else { continue }
            if let value = setting["default"] as? String { defaults.append(URLQueryItem(name: key, value: value)) }
            else if let value = setting["default"] as? NSNumber { defaults.append(URLQueryItem(name: key, value: value.stringValue)) }
            if key == "quality" {
                choices = (setting["options"] as? [[String: Any]] ?? []).compactMap { option in
                    guard let value = option["value"] as? String, !value.isEmpty else { return nil }
                    return AddonChoice(id: value, name: option["label"] as? String ?? value)
                }
            }
        }
        return AddonDescriptor(name: (json["name"] as? String).flatMap { $0.isEmpty ? nil : $0 } ?? id,
                               settings: defaults, qualityChoices: choices)
    }

    private func params(_ descriptor: AddonDescriptor, quality: String?) -> [URLQueryItem] {
        var items = descriptor.settings.filter { $0.name != "quality" }
        let selected = quality ?? descriptor.qualityChoices.first?.id ?? descriptor.settings.first(where: { $0.name == "quality" })?.value ?? "LOSSLESS"
        items.append(URLQueryItem(name: "quality", value: selected))
        return items
    }

    func search(song: Song, duration: Double, descriptor: AddonDescriptor, quality: String?) async throws -> [AddonCandidate] {
        guard duration.isFinite, duration > 0 else { throw AddonError.unsupported("Wait until the current song's duration is known before searching.") }
        let query = params(descriptor, quality: quality) + [URLQueryItem(name: "q", value: "\(song.title) \(song.artist)"), URLQueryItem(name: "title", value: song.title), URLQueryItem(name: "artist", value: song.artist)]
        let json = try await get(endpoint(["search"], query: query))
        let rows = json["tracks"] as? [[String: Any]] ?? []
        func normalized(_ text: String) -> String {
            text.folding(options: [.caseInsensitive, .diacriticInsensitive], locale: Locale(identifier: "en_US_POSIX"))
                .components(separatedBy: .whitespacesAndNewlines).filter { !$0.isEmpty }.joined(separator: " ")
        }
        return rows.prefix(100).compactMap { row in
            guard let id = row["id"] as? String, !id.isEmpty, !id.contains("/"), id != ".", id != "..",
                  let title = row["title"] as? String, let artist = row["artist"] as? String,
                  normalized(title) == normalized(song.title), normalized(artist) == normalized(song.artist),
                  let length = (row["duration"] as? NSNumber)?.doubleValue, length.isFinite, abs(length - duration) <= 5 else { return nil }
            return AddonCandidate(id: id, title: title, artist: artist, duration: length,
                                  quality: (row["audioQuality"] as? String) ?? (row["format"] as? String) ?? "Unknown",
                                  directURL: row["streamURL"] as? String)
        }
    }

    func stream(candidate: AddonCandidate, descriptor: AddonDescriptor, quality: String?) async throws -> AddonStreamResult {
        let json: [String: Any]
        if let direct = candidate.directURL, !direct.isEmpty { json = ["url": direct] }
        else { json = try await get(endpoint(["stream", candidate.id], query: params(descriptor, quality: quality))) }
        if let encrypted = json["encrypted"] {
            if let s = encrypted as? String, !s.isEmpty, s.lowercased() != "false", s.lowercased() != "none" { throw AddonError.unsupported("Encrypted addon streams are not supported.") }
            if let n = encrypted as? NSNumber, n.boolValue { throw AddonError.unsupported("Encrypted addon streams are not supported.") }
        }
        let transport = [json["manifest"], json["mediaType"], json["format"]].compactMap { $0 as? String }.joined(separator: " ").lowercased()
        if transport.contains("dash") || transport.contains("mpd") { throw AddonError.unsupported("DASH addon streams are not supported by this iOS player.") }
        guard let raw = json["url"] as? String, let url = URL(string: raw), url.scheme?.lowercased() == "https", url.host != nil else { throw AddonError.invalidResponse }
        let label = [json["quality"], json["audioQuality"], json["format"], json["codec"]].compactMap { $0 as? String }.filter { !$0.isEmpty }.joined(separator: " · ")
        return AddonStreamResult(url: url, quality: label.isEmpty ? candidate.quality : label)
    }
}
