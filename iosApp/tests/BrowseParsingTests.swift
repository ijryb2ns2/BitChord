import Foundation

func check(_ condition: @autoclosure () -> Bool, _ message: String) {
    if !condition() { fatalError(message) }
}

func column(_ text: String) -> [String: Any] {
    ["musicResponsiveListItemFlexColumnRenderer": ["text": ["runs": [["text": text]]]]]
}

let album: [String: Any] = ["musicResponsiveListItemRenderer": [
    "navigationEndpoint": ["browseEndpoint": ["browseId": "MPREalbum", "params": "page-params"]],
    // Some albums also have a playable overlay/id; do not mistake them for songs.
    "playlistItemData": ["videoId": "album-preview"],
    "flexColumns": [column("Album"), column("Artist")]
]]
let track: [String: Any] = ["musicResponsiveListItemRenderer": [
    "playlistItemData": ["videoId": "song-1"],
    "flexColumns": [column("Track"), column("Artist")]
]]
let artist: [String: Any] = ["musicTwoRowItemRenderer": [
    "navigationEndpoint": ["browseEndpoint": ["browseId": "UCartist"]],
    "title": ["runs": [["text": "Artist"]]],
    "subtitle": ["runs": [["text": "Singer"]]]
]]
let fixture: [String: Any] = ["contents": [album, track, artist, album, track]]
let songs = InnerTubeClient.parseSearch(fixture)
let pages = InnerTubeClient.parseBrowseItems(fixture)
check(songs.count == 1 && songs.first?.id == "song-1", "Songs must be distinct and album previews excluded")
check(pages.count == 2, "Album and artist pages must be distinct")
check(pages.first(where: { $0.id == "MPREalbum" })?.params == "page-params", "Browse parameters must be retained")
check(pages.first(where: { $0.id == "UCartist" })?.title == "Artist", "Two-row artist title should be parsed")
print("Browse parser synthetic tests passed")
