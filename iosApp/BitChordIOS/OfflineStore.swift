import Foundation
import AVFoundation
import Combine

struct OfflineTrack: Codable, Identifiable {
    let song: Song
    let fileID: UUID
    let bytes: Int64
    let savedAt: Date
    var id: String { song.id }
}

private enum OfflineError: LocalizedError {
    case storage, oversized, invalidAudio, http, cancelled
    var errorDescription: String? {
        switch self {
        case .storage: return "無法使用本機下載儲存空間。"
        case .oversized: return "下載超過 200 MB 上限。"
        case .invalidAudio: return "這個串流不是可用的本機音訊檔案。"
        case .http: return "下載來源無法使用或回應不安全。"
        case .cancelled: return "下載已取消。"
        }
    }
}

/// One foreground URLSession transfer. Its delegate queue is serial and all
/// downloaded bytes are capped; nothing is added to the library on failure.
private final class OfflineTransfer: NSObject, URLSessionDownloadDelegate {
    private let limit: Int64 = 200_000_000
    private let destination: URL
    private let unmeteredOnly: Bool
    private let progress: (Int64, Int64) -> Void
    private let completion: (Result<URL, Error>) -> Void
    private var savedURL: URL?
    private var failure: Error?
    private var session: URLSession?
    private var task: URLSessionDownloadTask?

    init(destination: URL, unmeteredOnly: Bool, progress: @escaping (Int64, Int64) -> Void,
         completion: @escaping (Result<URL, Error>) -> Void) {
        self.destination = destination
        self.unmeteredOnly = unmeteredOnly
        self.progress = progress
        self.completion = completion
    }

    func start(_ url: URL) {
        let configuration = OfflineStore.networkConfiguration(unmeteredOnly: unmeteredOnly)
        configuration.timeoutIntervalForRequest = 20
        configuration.timeoutIntervalForResource = 600
        configuration.waitsForConnectivity = false
        let queue = OperationQueue()
        queue.maxConcurrentOperationCount = 1
        let session = URLSession(configuration: configuration, delegate: self, delegateQueue: queue)
        self.session = session
        let task = session.downloadTask(with: url)
        self.task = task
        task.resume()
    }

    func cancel() { task?.cancel() }

    func urlSession(_ session: URLSession, task: URLSessionTask,
                    willPerformHTTPRedirection response: HTTPURLResponse,
                    newRequest request: URLRequest,
                    completionHandler: @escaping (URLRequest?) -> Void) {
        guard request.url?.scheme?.lowercased() == "https" else { completionHandler(nil); return }
        completionHandler(request)
    }

    func urlSession(_ session: URLSession, downloadTask: URLSessionDownloadTask,
                    didWriteData bytesWritten: Int64, totalBytesWritten: Int64,
                    totalBytesExpectedToWrite: Int64) {
        if totalBytesWritten > limit || totalBytesExpectedToWrite > limit {
            failure = OfflineError.oversized
            downloadTask.cancel()
        } else {
            progress(totalBytesWritten, totalBytesExpectedToWrite)
        }
    }

    func urlSession(_ session: URLSession, downloadTask: URLSessionDownloadTask,
                    didFinishDownloadingTo location: URL) {
        do {
            guard failure == nil, let response = downloadTask.response as? HTTPURLResponse,
                  (200..<300).contains(response.statusCode),
                  response.url?.scheme?.lowercased() == "https" else { throw OfflineError.http }
            let attributes = try FileManager.default.attributesOfItem(atPath: location.path)
            let size = (attributes[.size] as? NSNumber)?.int64Value ?? 0
            guard size > 0, size <= limit else { throw OfflineError.oversized }
            try FileManager.default.moveItem(at: location, to: destination)
            savedURL = destination
        } catch { failure = error }
    }

    func urlSession(_ session: URLSession, task: URLSessionTask, didCompleteWithError error: Error?) {
        defer { session.finishTasksAndInvalidate(); self.session = nil; self.task = nil }
        if let failure = failure ?? error {
            if let savedURL { try? FileManager.default.removeItem(at: savedURL) }
            completion(.failure(failure))
        } else if let savedURL {
            completion(.success(savedURL))
        } else {
            completion(.failure(OfflineError.http))
        }
    }
}

@MainActor
final class OfflineStore: ObservableObject {
    private let key = "offline.tracks.v1"
    private let directory: URL?
    private var readable = true
    private var token: UUID?
    private var transfer: OfflineTransfer?
    private var operation: Task<Void, Never>?
    @Published private(set) var tracks: [OfflineTrack] = []
    @Published private(set) var activeSong: Song?
    @Published private(set) var bytesWritten: Int64 = 0
    @Published private(set) var expectedBytes: Int64 = 0
    @Published private(set) var message: String?

    init() {
        directory = FileManager.default.urls(for: .applicationSupportDirectory, in: .userDomainMask).first?
            .appendingPathComponent("OfflineAudio", isDirectory: true)
        if let data = UserDefaults.standard.data(forKey: key) {
            do { tracks = try JSONDecoder().decode([OfflineTrack].self, from: data) }
            catch { readable = false; message = "下載資料無法讀取；為避免覆蓋，下載管理已停用。" }
        }
    }

    func localURL(for song: Song) -> URL? {
        guard let entry = tracks.first(where: { $0.song.id == song.id }), let directory else { return nil }
        let url = directory.appendingPathComponent(entry.fileID.uuidString + ".mp4")
        return FileManager.default.fileExists(atPath: url.path) ? url : nil
    }

    /// Applied to both stream resolution and file transfer, including redirects.
    /// This policy excludes cellular and networks iOS marks as expensive; it is
    /// not an interface-type guarantee (Ethernet can be allowed too).
    nonisolated static func networkConfiguration(unmeteredOnly: Bool) -> URLSessionConfiguration {
        let configuration = URLSessionConfiguration.ephemeral
        configuration.allowsCellularAccess = !unmeteredOnly
        configuration.allowsExpensiveNetworkAccess = !unmeteredOnly
        configuration.waitsForConnectivity = false
        return configuration
    }

    func download(_ song: Song) {
        guard readable, activeSong == nil, localURL(for: song) == nil, let directory else { return }
        let id = UUID()
        // Snapshot the policy for the entire download, including resolution.
        let unmeteredOnly = UserDefaults.standard.bool(forKey: "downloads.unmeteredOnly")
        token = id
        activeSong = song
        bytesWritten = 0; expectedBytes = 0; message = nil
        operation = Task { [weak self] in
            guard let self else { return }
            do {
                try FileManager.default.createDirectory(at: directory, withIntermediateDirectories: true)
                var resource = URLResourceValues(); resource.isExcludedFromBackup = true
                var folder = directory; try? folder.setResourceValues(resource)
                let resolverSession = URLSession(configuration: Self.networkConfiguration(unmeteredOnly: unmeteredOnly))
                defer { resolverSession.invalidateAndCancel() }
                let source = try await InnerTubeClient(session: resolverSession).streamURL(videoId: song.id)
                guard !Task.isCancelled, self.token == id else { return }
                guard source.scheme?.lowercased() == "https" else { throw OfflineError.http }
                let fileID = UUID()
                let destination = directory.appendingPathComponent(fileID.uuidString + ".mp4")
                let transfer = OfflineTransfer(destination: destination, unmeteredOnly: unmeteredOnly, progress: { [weak self] written, expected in
                    Task { @MainActor [weak self] in
                        guard let self, self.token == id else { return }
                        self.bytesWritten = written; self.expectedBytes = expected
                    }
                }, completion: { [weak self] result in
                    Task { @MainActor [weak self] in
                        guard let self, self.token == id else {
                            if case .success(let url) = result { try? FileManager.default.removeItem(at: url) }
                            return
                        }
                        self.transfer = nil
                        switch result {
                        case .failure(let error): self.finish(id, message: error.localizedDescription)
                        case .success(let url): self.validate(url, song: song, fileID: fileID, token: id)
                        }
                    }
                })
                self.transfer = transfer
                transfer.start(source)
            } catch {
                guard !Task.isCancelled, self.token == id else { return }
                self.finish(id, message: error.localizedDescription)
            }
        }
    }

    private func validate(_ url: URL, song: Song, fileID: UUID, token id: UUID) {
        operation = Task { [weak self] in
            var keep = false
            defer { if !keep { try? FileManager.default.removeItem(at: url) } }
            let asset = AVURLAsset(url: url)
            do {
                let usable = try await withTaskCancellationHandler(operation: {
                    try await withThrowingTaskGroup(of: Bool.self) { group in
                        group.addTask {
                            let playable = try await asset.load(.isPlayable)
                            let audio = try await asset.loadTracks(withMediaType: .audio)
                            return playable && !audio.isEmpty
                        }
                        group.addTask {
                            try await Task.sleep(nanoseconds: 10_000_000_000)
                            asset.cancelLoading()
                            throw OfflineError.invalidAudio
                        }
                        guard let result = try await group.next() else { throw OfflineError.invalidAudio }
                        group.cancelAll()
                        return result
                    }
                }, onCancel: { asset.cancelLoading() })
                guard !Task.isCancelled, let self, self.token == id else { return }
                guard usable else { throw OfflineError.invalidAudio }
                let attrs = try FileManager.default.attributesOfItem(atPath: url.path)
                let bytes = (attrs[.size] as? NSNumber)?.int64Value ?? 0
                let entry = OfflineTrack(song: song, fileID: fileID, bytes: bytes, savedAt: Date())
                let updated = [entry] + self.tracks.filter { $0.song.id != song.id }
                let data = try JSONEncoder().encode(updated)
                UserDefaults.standard.set(data, forKey: self.key)
                self.tracks = updated
                keep = true
                self.finish(id, message: "下載完成。")
            } catch {
                guard !Task.isCancelled, let self, self.token == id else { return }
                self.finish(id, message: error.localizedDescription)
            }
        }
    }

    func cancel() {
        guard token != nil else { return }
        token = nil
        operation?.cancel(); operation = nil
        transfer?.cancel(); transfer = nil
        activeSong = nil
        message = OfflineError.cancelled.localizedDescription
    }

    private func finish(_ id: UUID, message: String) {
        guard token == id else { return }
        token = nil; activeSong = nil; operation = nil; transfer = nil
        self.message = message
    }

    func remove(_ entry: OfflineTrack) {
        guard readable, let directory else { return }
        let updated = tracks.filter { $0.fileID != entry.fileID }
        do {
            let data = try JSONEncoder().encode(updated)
            let file = directory.appendingPathComponent(entry.fileID.uuidString + ".mp4")
            if FileManager.default.fileExists(atPath: file.path) { try FileManager.default.removeItem(at: file) }
            UserDefaults.standard.set(data, forKey: key)
            tracks = updated
            message = "下載已移除。"
        } catch { message = "無法移除下載：\(error.localizedDescription)" }
    }
}
