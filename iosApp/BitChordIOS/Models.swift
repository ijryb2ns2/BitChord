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

/// Device-only library; this is not the signed-in YouTube Music library.
@MainActor
final class LocalLibrary: ObservableObject {
    private struct Snapshot: Codable {
        var favorites: [Song]
        var playlists: [LocalPlaylist]
    }
    private let key = "localLibrary.v1"
    private var storageReadable = true
    @Published private(set) var favorites: [Song] = []
    @Published private(set) var playlists: [LocalPlaylist] = []
    @Published private(set) var storageError: String?

    init() {
        guard let data = UserDefaults.standard.data(forKey: key) else { return }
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

    var canEdit: Bool { storageReadable }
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

    private func save() {
        do {
            let data = try JSONEncoder().encode(Snapshot(favorites: favorites, playlists: playlists))
            UserDefaults.standard.set(data, forKey: key)
        } catch {
            storageError = "Could not save the local library."
        }
    }
}
