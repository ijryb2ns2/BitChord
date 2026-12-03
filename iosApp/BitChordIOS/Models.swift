import Foundation

/// One playable YouTube Music track. Mirrors `Song` in
/// shared/src/commonMain/kotlin/com/music/bitchord/data/model/Models.kt.
struct Song: Identifiable, Equatable {
    /// YouTube video id — the track's identity everywhere.
    let id: String
    let title: String
    let artist: String
    let thumbnailURL: URL?
    let durationText: String?
    let albumName: String?
}
