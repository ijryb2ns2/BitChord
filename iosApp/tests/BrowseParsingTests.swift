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

func genre(_ title: String, id: String, params: String? = nil, useNavigation: Bool = false) -> [String: Any] {
    var endpoint: [String: Any] = ["browseId": id]
    if let params { endpoint["params"] = params }
    return ["musicNavigationButtonRenderer": [
        "buttonText": ["runs": [["text": title]]],
        useNavigation ? "navigationEndpoint" : "clickCommand": ["browseEndpoint": endpoint]
    ]]
}
func grid(_ title: String, _ items: [[String: Any]]) -> [String: Any] {
    ["gridRenderer": ["header": ["gridHeaderRenderer": ["title": ["runs": [["text": title]]]]], "items": items]]
}
let exploreGrids: [[String: Any]] = [
    grid("Shortcuts", [genre("Rock", id: "FEmusic_moods_and_genres_category", params: "rock")]),
    grid("For you", [genre("Personal", id: "FEpersonal")]),
    grid("Genres", [
        genre("Rock", id: "FEmusic_moods_and_genres_category", params: "rock"),
        genre("Jazz", id: "FEmusic_moods_and_genres_category", params: "jazz", useNavigation: true),
        genre("Jazz duplicate", id: "FEmusic_moods_and_genres_category", params: "jazz"),
        genre("", id: "FEinvalid")
    ])
]
let exploreTab: [String: Any] = ["tabRenderer": ["content": ["sectionListRenderer": ["contents": exploreGrids]]]]
let exploreFixture: [String: Any] = ["contents": ["singleColumnBrowseResultsRenderer": ["tabs": [exploreTab]]]]
let explored = InnerTubeClient.parseExplore(exploreFixture)
check(explored.count == 1 && explored[0].title == "Genres", "Duplicate shortcuts and personal section must be removed")
check(explored[0].items.count == 2, "Same browse id with distinct params must remain distinct")
check(explored[0].items[1].browseItem.params == "jazz", "Navigation endpoint and parameters must survive")
check(InnerTubeClient.parseExplore([:]).isEmpty, "Missing grid must produce an empty result")
print("Explore parser synthetic tests passed")
