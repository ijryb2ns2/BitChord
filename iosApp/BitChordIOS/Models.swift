import Foundation
import Combine

/// One playable YouTube Music track. Mirrors `Song` in
/// shared/src/commonMain/kotlin/com/music/bitchord/data/model/Models.kt.
struct Song: Identifiable, Equatable, Codable {
    /// YouTube video id — the track's identity everywhere.
    let id: String
    let title: String
    let artist: String
    let thumbnailURL: URL?
    let durationText: String?
    let albumName: String?
}


struct LocalPlaylist: Identifiable, Codable {
    let id: UUID
    var name: String
    var songs: [Song]
}

struct RecentPlay: Codable, Identifiable {
    let song: Song
    let playedAt: Date
    var id: String { song.id }
}

/// Device-only library; this is not the signed-in YouTube Music library.
@MainActor
final class LocalLibrary: ObservableObject {
    private struct Snapshot: Codable {
        var favorites: [Song]
        var playlists: [LocalPlaylist]
    }
    private struct Backup: Codable {
        let format: String
        let version: Int
        let favorites: [Song]
        let playlists: [LocalPlaylist]
        let recent: [RecentPlay]
    }

    enum BackupError: LocalizedError {
        case invalid, tooLarge, unreadable
        var errorDescription: String? {
            switch self {
            case .invalid: return "備份格式無效或內容超出限制，未變更現有資料。"
            case .tooLarge: return "備份超過 5 MB，未變更現有資料。"
            case .unreadable: return "現有資料無法讀取，請先修復再匯出。"
            }
        }
    }

    private let key = "localLibrary.v1"
    private let historyKey = "localHistory.v1"
    private var storageReadable = true
    private var historyReadable = true
    @Published private(set) var favorites: [Song] = []
    @Published private(set) var playlists: [LocalPlaylist] = []
    @Published private(set) var storageError: String?
    @Published private(set) var recent: [RecentPlay] = []
    @Published private(set) var historyError: String?

    init() {
        if let data = UserDefaults.standard.data(forKey: key) {
            do {
                let saved = try JSONDecoder().decode(Snapshot.self, from: data)
                favorites = saved.favorites
                playlists = saved.playlists
            } catch {
                // Do not overwrite data that a future version might be able to read.
                storageReadable = false
                storageError = "The local library could not be read; editing is disabled to protect its data."
            }
        }
        if let data = UserDefaults.standard.data(forKey: historyKey) {
            do { recent = try JSONDecoder().decode([RecentPlay].self, from: data) }
            catch {
                historyReadable = false
                historyError = "The local listening history could not be read; editing is disabled to protect it."
            }
        }
    }

    var canEdit: Bool { storageReadable }
    var canEditHistory: Bool { historyReadable }

    func recordRecent(_ song: Song) {
        guard historyReadable,
              (UserDefaults.standard.object(forKey: "history.recording.enabled") as? Bool ?? true) else { return }
        // Buffering and pause/resume can trigger repeated playing notifications.
        guard recent.first?.song.id != song.id else { return }
        recent.removeAll { $0.song.id == song.id }
        recent.insert(RecentPlay(song: song, playedAt: Date()), at: 0)
        if recent.count > 100 { recent.removeLast(recent.count - 100) }
        saveHistory()
    }

    func removeRecent(at offsets: IndexSet) {
        guard historyReadable else { return }
        for offset in offsets.sorted(by: >) where recent.indices.contains(offset) { recent.remove(at: offset) }
        saveHistory()
    }

    func clearRecent() {
        guard historyReadable else { return }
        recent.removeAll()
        saveHistory()
    }

    private func saveHistory() {
        do { UserDefaults.standard.set(try JSONEncoder().encode(recent), forKey: historyKey) }
        catch { historyError = "Could not save listening history." }
    }
    func isFavorite(_ song: Song) -> Bool { favorites.contains { $0.id == song.id } }

    func toggleFavorite(_ song: Song) {
        guard canEdit else { return }
        if isFavorite(song) { favorites.removeAll { $0.id == song.id } }
        else { favorites.append(song) }
        save()
    }

    func createPlaylist(_ name: String) {
        let trimmed = name.trimmingCharacters(in: .whitespacesAndNewlines)
        guard canEdit, !trimmed.isEmpty else { return }
        playlists.append(LocalPlaylist(id: UUID(), name: trimmed, songs: []))
        save()
    }

    func renamePlaylist(_ id: UUID, to name: String) {
        let trimmed = name.trimmingCharacters(in: .whitespacesAndNewlines)
        guard canEdit, !trimmed.isEmpty,
              let index = playlists.firstIndex(where: { $0.id == id }) else { return }
        playlists[index].name = trimmed
        save()
    }

    func moveSongs(from offsets: IndexSet, to destination: Int, in id: UUID) {
        guard canEdit, let index = playlists.firstIndex(where: { $0.id == id }) else { return }
        let count = playlists[index].songs.count
        guard !offsets.isEmpty, (0...count).contains(destination),
              offsets.allSatisfy({ $0 >= 0 && $0 < count }) else { return }
        var songs = playlists[index].songs
        let moved = offsets.map { songs[$0] }
        for offset in offsets.sorted(by: >) { songs.remove(at: offset) }
        let adjusted = destination - offsets.filter { $0 < destination }.count
        songs.insert(contentsOf: moved, at: adjusted)
        playlists[index].songs = songs
        save()
    }

    func deletePlaylists(at offsets: IndexSet) {
        guard canEdit else { return }
        for index in offsets.sorted(by: >) where playlists.indices.contains(index) {
            playlists.remove(at: index)
        }
        save()
    }

    func add(_ song: Song, to id: UUID) {
        guard canEdit, let index = playlists.firstIndex(where: { $0.id == id }),
              !playlists[index].songs.contains(where: { $0.id == song.id }) else { return }
        playlists[index].songs.append(song)
        save()
    }

    func removeSongs(at offsets: IndexSet, from id: UUID) {
        guard canEdit, let index = playlists.firstIndex(where: { $0.id == id }) else { return }
        for offset in offsets.sorted(by: >) where playlists[index].songs.indices.contains(offset) {
            playlists[index].songs.remove(at: offset)
        }
        save()
    }

    func exportBackup() throws -> Data {
        guard storageReadable, historyReadable else { throw BackupError.unreadable }
        let data = try JSONEncoder().encode(Backup(format: "BitChord iOS local library", version: 1,
                                                    favorites: favorites, playlists: playlists, recent: recent))
        guard data.count <= 5_000_000 else { throw BackupError.tooLarge }
        return data
    }

    func restoreBackup(_ data: Data) throws {
        guard data.count <= 5_000_000 else { throw BackupError.tooLarge }
        let backup: Backup
        do { backup = try JSONDecoder().decode(Backup.self, from: data) }
        catch { throw BackupError.invalid }
        func unique(_ ids: [String]) -> Bool { ids.allSatisfy { !$0.isEmpty } && Set(ids).count == ids.count }
        guard backup.format == "BitChord iOS local library", backup.version == 1,
              backup.favorites.count <= 10_000, backup.playlists.count <= 1_000, backup.recent.count <= 100,
              unique(backup.favorites.map { $0.id }), unique(backup.recent.map { $0.id }),
              Set(backup.playlists.map { $0.id }).count == backup.playlists.count,
              backup.playlists.allSatisfy({ !$0.name.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty &&
                  $0.songs.count <= 10_000 && unique($0.songs.map { $0.id }) }) else { throw BackupError.invalid }
        // Validate and encode both payloads before touching existing data.
        let libraryData = try JSONEncoder().encode(Snapshot(favorites: backup.favorites, playlists: backup.playlists))
        let historyData = try JSONEncoder().encode(backup.recent)
        UserDefaults.standard.set(libraryData, forKey: key)
        UserDefaults.standard.set(historyData, forKey: historyKey)
        storageReadable = true; historyReadable = true
        storageError = nil; historyError = nil
        favorites = backup.favorites; playlists = backup.playlists; recent = backup.recent
    }

    private func save() {
        do {
            let data = try JSONEncoder().encode(Snapshot(favorites: favorites, playlists: playlists))
            UserDefaults.standard.set(data, forKey: key)
        } catch {
            storageError = "Could not save the local library."
        }
    }
}
