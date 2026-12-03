import Foundation
import AVFoundation
import UIKit

/// Best-effort equivalent of the Android AppleMusicCanvas lookup. Apple does
/// not promise the web player's anonymous token or response shape will remain
/// stable. A failed or ambiguous match must leave the original still artwork.
struct MotionArtworkURLs {
    let square: URL?
    let tall: URL?
    var displayURL: URL? { square ?? tall }
}

actor AppleMotionArtwork {
    static let shared = AppleMotionArtwork()
    private var token: String?
    private var tokenExpiry: TimeInterval = 0
    private var retryAfter: TimeInterval = 0
    private let session = URLSession.shared
    private let origin = "https://music.apple.com"

    private func request(_ url: URL, bearer: String? = nil) async throws -> Data {
        var request = URLRequest(url: url)
        request.timeoutInterval = 15
        request.setValue("Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/537.36 Chrome/120.0 Safari/537.36", forHTTPHeaderField: "User-Agent")
        if let bearer {
            request.setValue("Bearer \(bearer)", forHTTPHeaderField: "Authorization")
            request.setValue(origin, forHTTPHeaderField: "Origin")
            request.setValue(origin + "/", forHTTPHeaderField: "Referer")
        }
        let (data, response) = try await session.data(for: request)
        guard let http = response as? HTTPURLResponse, (200..<300).contains(http.statusCode) else {
            if (response as? HTTPURLResponse)?.statusCode == 401 { token = nil; tokenExpiry = 0 }
            throw URLError(.badServerResponse)
        }
        return data
    }

    private func matches(_ pattern: String, in text: String) -> [String] {
        guard let regex = try? NSRegularExpression(pattern: pattern) else { return [] }
        let range = NSRange(text.startIndex..., in: text)
        return regex.matches(in: text, range: range).compactMap { match in
            Range(match.range, in: text).map { String(text[$0]) }
        }
    }

    private func decodeJWTPart(_ part: Substring) -> [String: Any]? {
        var encoded = String(part).replacingOccurrences(of: "-", with: "+").replacingOccurrences(of: "_", with: "/")
        encoded += String(repeating: "=", count: (4 - encoded.count % 4) % 4)
        guard let data = Data(base64Encoded: encoded) else { return nil }
        return (try? JSONSerialization.jsonObject(with: data)) as? [String: Any]
    }

    private func bearerToken() async throws -> String? {
        let now = Date().timeIntervalSince1970
        if let token, now < tokenExpiry - 60 { return token }
        guard now >= retryAfter else { return nil }
        // Back off on failures, including a web player that changes its format.
        retryAfter = now + 30 * 60
        guard let page = String(data: try await request(URL(string: origin + "/us/browse")!), encoding: .utf8) else { return nil }
        let scripts = matches(#"/assets/index(?:-legacy)?[~-][A-Za-z0-9_-]+\.js"#, in: page)
        for path in scripts.prefix(5) {
            guard let url = URL(string: origin + path),
                  let script = try? await request(url), let text = String(data: script, encoding: .utf8) else { continue }
            let candidates = matches(#"ey[A-Za-z0-9_-]+\.ey[A-Za-z0-9_-]+\.[A-Za-z0-9_-]+"#, in: text)
            for candidate in candidates {
                let parts = candidate.split(separator: ".")
                guard parts.count == 3, let header = decodeJWTPart(parts[0]), let payload = decodeJWTPart(parts[1]),
                      let expiry = (payload["exp"] as? NSNumber)?.doubleValue, expiry > now + 60 else { continue }
                // Avoid sending arbitrary tokens from unrelated scripts to the API.
                let kid = header["kid"] as? String ?? ""
                let issuer = payload["iss"] as? String ?? ""
                guard kid.contains("WebPlayKid") || issuer.contains("AMPWebPlay") else { continue }
                token = candidate
                tokenExpiry = expiry
                retryAfter = 0
                return candidate
            }
        }
        return nil
    }

    private func normalized(_ value: String) -> String {
        value.folding(options: [.diacriticInsensitive, .caseInsensitive], locale: Locale(identifier: "en_US_POSIX"))
            .components(separatedBy: CharacterSet.alphanumerics.inverted)
            .filter { !$0.isEmpty }.joined(separator: " ")
    }

    private func videoURL(_ video: [String: Any], keys: [String]) -> URL? {
        for key in keys {
            guard let entry = video[key] as? [String: Any] else { continue }
            for field in ["video", "videoUrl", "hlsUrl", "url"] {
                guard let raw = entry[field] as? String, let url = URL(string: raw),
                      url.scheme == "https", let host = url.host?.lowercased(),
                      host == "apple.com" || host.hasSuffix(".apple.com") || host == "mzstatic.com" || host.hasSuffix(".mzstatic.com") else { continue }
                return url
            }
        }
        return nil
    }

    private func motionURLs(_ video: [String: Any]) -> MotionArtworkURLs? {
        let square = videoURL(video, keys: ["motionDetailSquare", "motionSquareVideo1x1"])
        let tall = videoURL(video, keys: ["motionDetailTall", "motionTallVideo3x4"])
        return square == nil && tall == nil ? nil : MotionArtworkURLs(square: square, tall: tall)
    }

    func lookup(song: Song) async -> MotionArtworkURLs? {
        do {
            guard !normalized(song.title).isEmpty, !normalized(song.artist).isEmpty, let bearer = try await bearerToken() else { return nil }
            var components = URLComponents(string: "https://amp-api.music.apple.com/v1/catalog/us/search")!
            components.queryItems = [URLQueryItem(name: "term", value: "\(song.artist) \(song.title)"),
                                     URLQueryItem(name: "types", value: "songs"), URLQueryItem(name: "limit", value: "10"),
                                     URLQueryItem(name: "extend", value: "editorialVideo"), URLQueryItem(name: "include", value: "albums")]
            guard let url = components.url,
                  let root = try JSONSerialization.jsonObject(with: await request(url, bearer: bearer)) as? [String: Any],
                  let results = root["results"] as? [String: Any], let songs = results["songs"] as? [String: Any],
                  let entries = songs["data"] as? [[String: Any]] else { return nil }
            for entry in entries {
                guard let attributes = entry["attributes"] as? [String: Any],
                      let title = attributes["name"] as? String, let artist = attributes["artistName"] as? String,
                      normalized(title) == normalized(song.title), normalized(artist) == normalized(song.artist) else { continue }
                if let wanted = song.albumName, !wanted.isEmpty,
                   let actual = attributes["albumName"] as? String, normalized(actual) != normalized(wanted) { continue }
                if let video = attributes["editorialVideo"] as? [String: Any], let urls = motionURLs(video) { return urls }
                let relationships = entry["relationships"] as? [String: Any]
                let albums = relationships?["albums"] as? [String: Any]
                let related = (albums?["data"] as? [[String: Any]])?.first?["id"] as? String
                let page = (attributes["url"] as? String).flatMap(URL.init(string:))
                let pageID = page?.pathComponents.last
                guard let id = related ?? pageID, !id.isEmpty, id.allSatisfy(\.isNumber) else { continue }
                var albumComponents = URLComponents(string: "https://amp-api.music.apple.com/v1/catalog/us/albums/\(id)")!
                albumComponents.queryItems = [URLQueryItem(name: "extend", value: "editorialVideo")]
                guard let albumURL = albumComponents.url,
                      let albumRoot = try? JSONSerialization.jsonObject(with: await request(albumURL, bearer: bearer)) as? [String: Any],
                      let album = (albumRoot["data"] as? [[String: Any]])?.first,
                      let attrs = album["attributes"] as? [String: Any],
                      let video = attrs["editorialVideo"] as? [String: Any] else { continue }
                if let urls = motionURLs(video) { return urls }
            }
        } catch { return nil }
        return nil
    }
}

/// Converts an independently playable video to a local file for the system
/// artwork API. HLS/protected assets are not always exportable; failure leaves
/// the static artwork in place rather than returning an invalid stream URL.
struct LocalAnimatedArtwork {
    let url: URL
    let preview: UIImage

    static func prepare(from remoteURL: URL, expectedRatio: CGFloat) async -> LocalAnimatedArtwork? {
        do {
            let asset = AVURLAsset(url: remoteURL)
            guard let track = try await asset.loadTracks(withMediaType: .video).first else { return nil }
            let size = try await track.load(.naturalSize)
            let transform = try await track.load(.preferredTransform)
            let transformed = size.applying(transform)
            let width = abs(transformed.width), height = abs(transformed.height)
            guard width > 0, height > 0, abs(width / height - expectedRatio) < 0.04 else { return nil }
            let duration = try await asset.load(.duration).seconds
            guard duration.isFinite, duration > 0 else { return nil }
            guard let exporter = AVAssetExportSession(asset: asset, presetName: AVAssetExportPresetHighestQuality),
                  exporter.supportedFileTypes.contains(.mp4) else { return nil }
            let folder = FileManager.default.urls(for: .cachesDirectory, in: .userDomainMask)[0]
                .appendingPathComponent("LockScreenArtwork", isDirectory: true)
            try FileManager.default.createDirectory(at: folder, withIntermediateDirectories: true)
            let target = folder.appendingPathComponent(UUID().uuidString + ".mp4")
            exporter.outputURL = target
            exporter.outputFileType = .mp4
            exporter.timeRange = CMTimeRange(start: .zero, duration: CMTime(seconds: min(duration, 15), preferredTimescale: 600))
            let success: Bool = await withCheckedContinuation { continuation in
                exporter.exportAsynchronously { continuation.resume(returning: exporter.status == .completed) }
            }
            guard success, !Task.isCancelled else { try? FileManager.default.removeItem(at: target); return nil }
            let local = AVURLAsset(url: target)
            let generator = AVAssetImageGenerator(asset: local)
            generator.appliesPreferredTrackTransform = true
            guard let frame = try? generator.copyCGImage(at: .zero, actualTime: nil) else {
                try? FileManager.default.removeItem(at: target)
                return nil
            }
            return LocalAnimatedArtwork(url: target, preview: UIImage(cgImage: frame))
        } catch { return nil }
    }

    /// Previous launch's files are no longer referenced by Now Playing.
    static func removeOldFiles() {
        guard let folder = FileManager.default.urls(for: .cachesDirectory, in: .userDomainMask).first?
            .appendingPathComponent("LockScreenArtwork", isDirectory: true),
              let files = try? FileManager.default.contentsOfDirectory(at: folder, includingPropertiesForKeys: [.contentModificationDateKey]) else { return }
        for file in files where file.pathExtension == "mp4" {
            let date = (try? file.resourceValues(forKeys: [.contentModificationDateKey]))?.contentModificationDate ?? .distantPast
            if Date().timeIntervalSince(date) > 24 * 60 * 60 { try? FileManager.default.removeItem(at: file) }
        }
    }
}
