import SwiftUI
import AVFoundation
import AVKit
import UIKit

struct ContentView: View {
    @StateObject private var library = LocalLibrary()

    var body: some View {
        TabView {
            SearchView()
                .tabItem {
                    Label("Search", systemImage: "magnifyingglass")
                }
            LibraryView()
                .tabItem { Label("Library", systemImage: "music.note.list") }
            NowPlayingView()
                .tabItem {
                    Label("Now Playing", systemImage: "play.circle")
                }
        }
        .environmentObject(library)
    }
}

struct SearchView: View {
    @EnvironmentObject private var player: PlayerManager
    @State private var query = ""
    @State private var results: [Song] = []
    @State private var isSearching = false
    @State private var errorMessage: String?

    var body: some View {
        NavigationStack {
            List {
                if let errorMessage {
                    Text(errorMessage)
                        .foregroundStyle(.red)
                }
                ForEach(results) { song in
                    HStack {
                        Button { player.play(song, in: results) } label: {
                            SongRow(song: song)
                        }
                        .buttonStyle(.plain)
                        SongOptionsMenu(song: song)
                    }
                }
            }
            .navigationTitle("BitChord")
            .searchable(text: $query, prompt: "Search YouTube Music")
            .onSubmit {
                Task { await search() }
            }
            .overlay {
                if isSearching {
                    ProgressView()
                }
            }
        }
    }

    private func search() async {
        let q = query.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !q.isEmpty else { return }
        isSearching = true
        errorMessage = nil
        defer { isSearching = false }
        do {
            results = try await InnerTubeClient.shared.search(query: q)
        } catch {
            errorMessage = error.localizedDescription
        }
    }
}

/// Actions shared by search, the local library and the player.
struct SongOptionsMenu: View {
    let song: Song
    @EnvironmentObject private var player: PlayerManager
    @EnvironmentObject private var library: LocalLibrary

    var body: some View {
        Menu {
            Button { player.enqueue(song, playNext: true) } label: {
                Label("Play next", systemImage: "text.insert")
            }.disabled(player.isMixing || player.isSwitchingVideo)
            Button { player.enqueue(song, playNext: false) } label: {
                Label("Add to queue", systemImage: "text.badge.plus")
            }.disabled(player.isMixing || player.isSwitchingVideo)
            Button { library.toggleFavorite(song) } label: {
                Label(library.isFavorite(song) ? "Remove from favorites" : "Add to favorites",
                      systemImage: library.isFavorite(song) ? "heart.slash" : "heart")
            }.disabled(!library.canEdit)
            if !library.playlists.isEmpty {
                Menu("Add to local playlist") {
                    ForEach(library.playlists) { playlist in
                        Button(playlist.name) { library.add(song, to: playlist.id) }
                            .disabled(!library.canEdit || playlist.songs.contains { $0.id == song.id })
                    }
                }
            }
        } label: {
            Image(systemName: "ellipsis").padding(8)
        }
        .accessibilityLabel("Options for \(song.title)")
    }
}

struct LibraryView: View {
    @EnvironmentObject private var library: LocalLibrary
    @State private var creatingPlaylist = false
    @State private var playlistName = ""

    var body: some View {
        NavigationStack {
            List {
                if let error = library.storageError {
                    Text(error).foregroundStyle(.red)
                }
                Section {
                    NavigationLink {
                        LocalFavoritesView()
                    } label: {
                        Label("Favorites (\(library.favorites.count))", systemImage: "heart")
                    }
                }
                Section("Local playlists") {
                    if library.playlists.isEmpty {
                        Text("Create a playlist, then add songs from search.")
                            .foregroundStyle(.secondary)
                    }
                    ForEach(library.playlists) { playlist in
                        NavigationLink {
                            LocalPlaylistView(id: playlist.id)
                        } label: {
                            VStack(alignment: .leading) {
                                Text(playlist.name)
                                Text("\(playlist.songs.count) songs")
                                    .font(.caption).foregroundStyle(.secondary)
                            }
                        }
                    }
                    .onDelete { library.deletePlaylists(at: $0) }
                }
                Section {
                    Text("Stored on this device only. Not synced with YouTube Music.")
                        .font(.caption).foregroundStyle(.secondary)
                }
            }
            .navigationTitle("Library")
            .toolbar {
                ToolbarItem(placement: .navigationBarTrailing) {
                    Button { playlistName = ""; creatingPlaylist = true } label: {
                        Label("New playlist", systemImage: "plus")
                    }.disabled(!library.canEdit)
                }
            }
            .alert("New local playlist", isPresented: $creatingPlaylist) {
                TextField("Name", text: $playlistName)
                Button("Create") { library.createPlaylist(playlistName) }
                Button("Cancel", role: .cancel) { }
            }
        }
    }
}

struct LocalFavoritesView: View {
    @EnvironmentObject private var library: LocalLibrary
    @EnvironmentObject private var player: PlayerManager
    var body: some View {
        List {
            if library.favorites.isEmpty {
                Text("No favorites yet. Add songs from search.").foregroundStyle(.secondary)
            }
            ForEach(library.favorites) { song in
                HStack {
                    Button { player.play(song, in: library.favorites) } label: { SongRow(song: song) }
                        .buttonStyle(.plain)
                    SongOptionsMenu(song: song)
                }
            }
        }.navigationTitle("Favorites")
    }
}

struct LocalPlaylistView: View {
    let id: UUID
    @EnvironmentObject private var library: LocalLibrary
    @EnvironmentObject private var player: PlayerManager
    var body: some View {
        let playlist = library.playlists.first { $0.id == id }
        List {
            if let playlist {
                if playlist.songs.isEmpty {
                    Text("No songs yet. Use a song's menu to add it.").foregroundStyle(.secondary)
                }
                ForEach(playlist.songs) { song in
                    HStack {
                        Button { player.play(song, in: playlist.songs) } label: { SongRow(song: song) }
                            .buttonStyle(.plain)
                        SongOptionsMenu(song: song)
                    }
                }
                .onDelete { library.removeSongs(at: $0, from: id) }
            } else {
                Text("This playlist no longer exists.").foregroundStyle(.secondary)
            }
        }
        .navigationTitle(playlist?.name ?? "Playlist")
    }
}

struct SongRow: View {
    let song: Song

    var body: some View {
        HStack(spacing: 12) {
            AsyncImage(url: song.thumbnailURL) { phase in
                switch phase {
                case .success(let image):
                    image
                        .resizable()
                        .aspectRatio(contentMode: .fill)
                case .failure:
                    Color.gray
                case .empty:
                    Color.gray.opacity(0.3)
                @unknown default:
                    Color.gray
                }
            }
            .frame(width: 48, height: 48)
            .clipShape(RoundedRectangle(cornerRadius: 6))

            VStack(alignment: .leading, spacing: 2) {
                Text(song.title)
                    .lineLimit(1)
                Text(song.artist)
                    .font(.subheadline)
                    .foregroundStyle(.secondary)
                    .lineLimit(1)
            }

            Spacer()

            if let durationText = song.durationText {
                Text(durationText)
                    .font(.caption)
                    .foregroundStyle(.secondary)
            }
        }
    }
}

struct PlaybackQueueView: View {
    @EnvironmentObject private var player: PlayerManager
    @Environment(\.dismiss) private var dismiss

    var body: some View {
        NavigationStack {
            List {
                if let song = player.currentSong {
                    Section("Now playing") { SongRow(song: song) }
                }
                Section("Up next") {
                    if player.upcomingSongs.isEmpty {
                        Text("No upcoming songs. Add songs from search.")
                            .foregroundStyle(.secondary)
                    } else {
                        // Index identity permits repeated occurrences of the same song.
                        ForEach(Array(player.upcomingSongs.enumerated()), id: \.offset) { offset, song in
                            Button { player.playUpcoming(at: offset) } label: {
                                SongRow(song: song)
                            }
                            .buttonStyle(.plain)
                            .disabled(player.isMixing || player.isSwitchingVideo)
                        }
                        .onDelete { player.removeUpcoming(at: $0) }
                        .onMove { player.moveUpcoming(from: $0, to: $1) }
                    }
                }
                if player.isMixing || player.isSwitchingVideo {
                    Text("Queue editing is unavailable during a transition or video switch.")
                        .font(.caption).foregroundStyle(.secondary)
                }
            }
            .navigationTitle("Queue")
            .toolbar {
                ToolbarItem(placement: .navigationBarLeading) {
                    EditButton().disabled(player.isMixing || player.isSwitchingVideo || player.upcomingSongs.isEmpty)
                }
                ToolbarItem(placement: .confirmationAction) {
                    Button("Done") { dismiss() }
                }
            }
        }
    }
}

struct NowPlayingView: View {
    @EnvironmentObject private var player: PlayerManager
    @State private var showMixSettings = false
    @State private var showQueue = false
    @State private var artworkVisible = false
    @Environment(\.scenePhase) private var scenePhase

    var body: some View {
        ScrollView {
        VStack(spacing: 24) {
            if let song = player.currentSong {
                ZStack {
                    if player.isVideoMode {
                        VideoPlayer(player: player.videoPlayer)
                            .allowsHitTesting(false)
                    } else {
                    AsyncImage(url: song.thumbnailURL) { image in
                        image.resizable().aspectRatio(contentMode: .fit)
                    } placeholder: {
                        Color.gray.opacity(0.3)
                    }
                    if let motionURL = player.motionArtworkURL {
                        MotionArtworkView(url: motionURL, playing: player.isPlaying && scenePhase == .active && artworkVisible)
                            .allowsHitTesting(false)
                    }
                    }
                }
                .frame(maxWidth: 320, maxHeight: 320)
                .aspectRatio(1, contentMode: .fit)
                .clipShape(RoundedRectangle(cornerRadius: 16))

                VStack(spacing: 4) {
                    Text(song.title)
                        .font(.title2)
                        .multilineTextAlignment(.center)
                    Text(song.artist)
                        .foregroundStyle(.secondary)
                }

                Slider(
                    value: Binding(
                        get: { min(player.currentTime, player.duration > 0 ? player.duration : 1) },
                        set: { player.seek(to: $0) }
                    ),
                    in: 0...(player.duration > 0 ? player.duration : 1)
                )

                HStack(spacing: 48) {
                    Button {
                        player.previous()
                    } label: {
                        Image(systemName: "backward.fill")
                    }
                    Button {
                        player.togglePlayPause()
                    } label: {
                        Image(systemName: player.isPlaying ? "pause.fill" : "play.fill")
                            .font(.largeTitle)
                    }
                    Button {
                        player.next()
                    } label: {
                        Image(systemName: "forward.fill")
                    }
                }
                .font(.title)

                SongOptionsMenu(song: song)

                Button { player.toggleVideoMode() } label: {
                    Label(player.isSwitchingVideo ? "Switching…" : (player.isVideoMode ? "Switch to audio" : "Show video"),
                          systemImage: player.isVideoMode ? "music.note" : "video")
                }
                .disabled(player.isLoading || player.isSwitchingVideo || player.isMixing)
                if let message = player.videoMessage {
                    Text(message).font(.caption).foregroundStyle(.secondary)
                        .multilineTextAlignment(.center)
                }

                Button { showQueue = true } label: {
                    Label("Queue (\(player.upcomingSongs.count))", systemImage: "text.line.first.and.arrowtriangle.forward")
                }
                .sheet(isPresented: $showQueue) { PlaybackQueueView() }

                Button { showMixSettings = true } label: {
                    Label(player.isMixing ? "Mixing…" : "Edit transition", systemImage: "slider.horizontal.3")
                }
                .sheet(isPresented: $showMixSettings) { TransitionSettingsView() }

                if player.isLoading {
                    ProgressView("Loading…")
                }
                if let error = player.errorMessage {
                    Text(error)
                        .foregroundStyle(.red)
                        .multilineTextAlignment(.center)
                }
            } else {
                Text("Nothing playing yet. Search for a song to start.")
                    .foregroundStyle(.secondary)
                    .multilineTextAlignment(.center)
            }
        }
        .frame(maxWidth: 600)
        .padding()
        .frame(maxWidth: .infinity)
        }
        .navigationTitle("Now Playing")
        .onAppear { artworkVisible = true }
        .onDisappear { artworkVisible = false }

    }
}


/// Per-pair volume crossfade settings; curves are not audio waveforms.
struct TransitionSettingsView: View {
    @EnvironmentObject private var player: PlayerManager
    @Environment(\.dismiss) private var dismiss
    @State private var enabled = false
    @State private var seconds = 6.0
    @State private var curve: PlayerManager.FadeCurve = .smooth
    @State private var currentID: String?
    @State private var nextID: String?
    @State private var outgoingCue: Double?
    @State private var incomingCue: Double?
    @State private var beatSync = false

    var body: some View {
        NavigationStack {
            ScrollView {
                VStack(alignment: .leading, spacing: 20) {
                    Toggle("Enable crossfade", isOn: $enabled)
                    Text("Settings are saved for this pair of songs. Existing global settings are used for other pairs.")
                        .font(.caption).foregroundStyle(.secondary)

                    transitionTrack(player.currentSong, label: "CURRENT TRACK", symbol: "arrow.up.right")
                    WaveformPreview(song: player.currentSong, tail: true, color: .orange,
                                    position: $outgoingCue,
                                    defaultPosition: max(0, 1 - seconds / max(0.25, min(12, player.duration > 0 ? player.duration : 12))),
                                    editable: enabled)
                    Text("Drag the marker to choose where the transition starts.")
                        .font(.caption).foregroundStyle(.secondary)
                    transitionTrack(player.nextSong, label: "NEXT TRACK", symbol: "arrow.down.right")
                    WaveformPreview(song: player.nextSong, tail: false, color: .cyan,
                                    position: $incomingCue, defaultPosition: 0, editable: enabled)
                    Text("Drag the marker to choose where the next song starts.")
                        .font(.caption).foregroundStyle(.secondary)
                    Button("Reset cue points") { outgoingCue = nil; incomingCue = nil }
                        .font(.caption).disabled(!enabled)
                    Text("Volume curve").font(.headline)
                    TransitionCurveDiagram(curve: curve, enabled: enabled)
                        .frame(height: 180)
                        .accessibilityLabel("Volume curve diagram. Current track fades out; next track fades in.")
                    HStack {
                        Label("Current", systemImage: "circle.fill").foregroundStyle(.orange)
                        Spacer()
                        Label("Next", systemImage: "circle.fill").foregroundStyle(.cyan)
                    }
                    .font(.caption)
                    VStack(alignment: .leading, spacing: 12) {
                        Text("Transition style").font(.headline)
                        Picker("Transition style", selection: $curve) {
                            ForEach(PlayerManager.FadeCurve.allCases) { item in
                                Text(item.label).tag(item)
                            }
                        }
                        .pickerStyle(.segmented)
                        .disabled(!enabled)
                        Text(curve == .smooth ? "Equal-power blend" : "Linear volume fade")
                            .font(.caption).foregroundStyle(.secondary)
                    }

                    VStack(alignment: .leading, spacing: 8) {
                        Toggle("Automatic BPM sync (experimental)", isOn: $beatSync)
                            .disabled(!enabled)
                        Text("Attempts to analyze both full tracks (up to 10 minutes each), estimate beats and energy changes, and adjust the next track’s speed. Manual cue points take precedence. If analysis or seeking fails, normal playback is used. This can consume data and battery.")
                            .font(.caption).foregroundStyle(.secondary)
                        Text(player.beatSyncStatus).font(.caption).foregroundStyle(.secondary)
                    }
                    VStack(alignment: .leading, spacing: 8) {
                        HStack {
                            Text("Duration").font(.headline)
                            Spacer()
                            Text("\(Int(seconds)) seconds").monospacedDigit()
                        }
                        Slider(value: $seconds, in: 2...12, step: 1).disabled(!enabled)
                    }
                    Text("Waveforms show up to 12 seconds of audio when decoding is supported. The fade may be shortened if the current song ends. BPM matching is experimental; EQ, effects and audio preview are not available yet. If the next track is not ready or seeking fails, normal playback is used.")
                        .font(.footnote).foregroundStyle(.secondary)
                }
                .frame(maxWidth: 600)
                .padding()
                .frame(maxWidth: .infinity)
            }
            .navigationTitle("Edit transition")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) { Button("Cancel") { dismiss() } }
                ToolbarItem(placement: .confirmationAction) {
                    Button("Save") {
                        if let currentID, let nextID {
                            player.saveMix(enabled: enabled, seconds: seconds, curve: curve, outgoingCue: outgoingCue, incomingCue: incomingCue, beatSync: beatSync, currentID: currentID, nextID: nextID)
                            dismiss()
                        }
                    }
                    .disabled(currentID == nil || nextID == nil || player.currentSong?.id != currentID || player.nextSong?.id != nextID)
                }
            }
            .onAppear {
                currentID = player.currentSong?.id
                nextID = player.nextSong?.id
                enabled = player.mixEnabled
                seconds = player.mixSeconds
                curve = player.mixCurve
                outgoingCue = player.outgoingCue
                incomingCue = player.incomingCue
                beatSync = player.beatSyncEnabled
            }
        }
    }

    private func transitionTrack(_ song: Song?, label: String, symbol: String) -> some View {
        HStack(spacing: 12) {
            AsyncImage(url: song?.thumbnailURL) { image in
                image.resizable().aspectRatio(contentMode: .fit)
            } placeholder: {
                Image(systemName: "music.note").foregroundStyle(.secondary)
                    .frame(maxWidth: .infinity, maxHeight: .infinity)
                    .background(Color.secondary.opacity(0.12))
            }
            .frame(width: 54, height: 54)
            .clipShape(RoundedRectangle(cornerRadius: 8))
            VStack(alignment: .leading, spacing: 3) {
                Text(label).font(.caption2).foregroundStyle(.secondary)
                Text(song?.title ?? "No track selected").font(.subheadline.weight(.semibold)).lineLimit(1)
                if let song { Text(song.artist).font(.caption).foregroundStyle(.secondary).lineLimit(1) }
            }
            Spacer(minLength: 0)
            Image(systemName: symbol).foregroundStyle(.secondary)
        }
    }
}

/// Illustrates the exact two volume curves used by PlayerManager.tick.
struct TransitionCurveDiagram: View {
    let curve: PlayerManager.FadeCurve
    let enabled: Bool

    var body: some View {
        Canvas { context, size in
            let inset: CGFloat = 16
            let width = max(0, size.width - 2 * inset)
            let height = max(0, size.height - 2 * inset)
            var grid = Path()
            for index in 0...4 {
                let x = inset + width * CGFloat(index) / 4
                grid.move(to: CGPoint(x: x, y: inset))
                grid.addLine(to: CGPoint(x: x, y: inset + height))
                let y = inset + height * CGFloat(index) / 4
                grid.move(to: CGPoint(x: inset, y: y))
                grid.addLine(to: CGPoint(x: inset + width, y: y))
            }
            context.stroke(grid, with: .color(.secondary.opacity(0.25)), lineWidth: 1)
            for incoming in [false, true] {
                var path = Path()
                for index in 0...100 {
                    let t = Double(index) / 100
                    let value: Double
                    if curve == .smooth {
                        value = incoming ? sin(t * .pi / 2) : cos(t * .pi / 2)
                    } else {
                        value = incoming ? t : 1 - t
                    }
                    let point = CGPoint(x: inset + width * CGFloat(t), y: inset + height * CGFloat(1 - value))
                    if index == 0 { path.move(to: point) } else { path.addLine(to: point) }
                }
                context.stroke(path, with: .color(incoming ? .cyan : .orange), lineWidth: 3)
            }
        }
        .background(Color.secondary.opacity(0.1), in: RoundedRectangle(cornerRadius: 14))
        .opacity(enabled ? 1 : 0.45)
    }
}


/// Waveform extraction may fail for protected or non-seekable streams.
struct WaveformPreview: View {
    let song: Song?
    let tail: Bool
    let color: Color
    @Binding var position: Double?
    let defaultPosition: Double
    let editable: Bool
    @State private var peaks: [Float] = []
    @State private var loading = false
    @State private var unavailable = false

    var body: some View {
        ZStack {
            RoundedRectangle(cornerRadius: 10).fill(Color.secondary.opacity(0.1))
            if loading {
                ProgressView("Analyzing audio…").font(.caption)
            } else if unavailable || song == nil {
                Text(song == nil ? "No track" : "Waveform unavailable for this stream")
                    .font(.caption).foregroundStyle(.secondary)
                    .multilineTextAlignment(.center).padding(8)
            } else {
                Canvas { context, size in
                    guard !peaks.isEmpty else { return }
                    let step = size.width / CGFloat(peaks.count)
                    for (index, peak) in peaks.enumerated() {
                        let height = max(1, CGFloat(peak) * (size.height - 8))
                        let x = CGFloat(index) * step + step / 2
                        var line = Path()
                        line.move(to: CGPoint(x: x, y: (size.height - height) / 2))
                        line.addLine(to: CGPoint(x: x, y: (size.height + height) / 2))
                        context.stroke(line, with: .color(color), lineWidth: max(1, step * 0.7))
                    }
                }
                .overlay {
                    GeometryReader { geometry in
                        let x = min(max(0, CGFloat(position ?? defaultPosition)), 1) * geometry.size.width
                        Rectangle().fill(Color.green).frame(width: 3)
                            .position(x: x, y: geometry.size.height / 2)
                    }
                    .allowsHitTesting(false)
                }
                .overlay {
                    GeometryReader { geometry in
                        Color.clear.contentShape(Rectangle())
                            .gesture(DragGesture(minimumDistance: 0).onChanged { value in
                                guard editable, geometry.size.width > 0 else { return }
                                position = min(1, max(0, Double(value.location.x / geometry.size.width)))
                            })
                    }
                }
                .accessibilityElement(children: .ignore)
                .accessibilityLabel(tail ? "Current song transition start" : "Next song start")
                .accessibilityValue("\(Int((position ?? defaultPosition) * 100)) percent")
                .accessibilityAdjustableAction { direction in
                    guard editable else { return }
                    let current = position ?? defaultPosition
                    switch direction {
                    case .increment: position = min(1, current + 0.05)
                    case .decrement: position = max(0, current - 0.05)
                    @unknown default: break
                    }
                }
            }
        }
        .frame(height: 74)
        .task(id: song?.id) {
            peaks = []
            unavailable = false
            guard let song else { loading = false; return }
            loading = true
            do {
                let url = try await InnerTubeClient.shared.streamURL(videoId: song.id)
                let values = try await WaveformAnalyzer.analyze(url: url, tail: tail)
                try Task.checkCancellation()
                peaks = values
                loading = false
            } catch is CancellationError {
                // A new task will reset the view for the new song.
            } catch {
                if !Task.isCancelled { unavailable = true; loading = false }
            }
        }
    }
}


/// Silent foreground-only looping artwork. AVPlayerLayer starts transparent,
/// allowing the still image underneath to remain when a stream fails.
struct MotionArtworkView: UIViewRepresentable {
    let url: URL
    let playing: Bool

    func makeUIView(context: Context) -> ArtworkVideoSurface {
        let view = ArtworkVideoSurface()
        view.configure(url: url)
        view.setPlaying(playing)
        return view
    }
    func updateUIView(_ view: ArtworkVideoSurface, context: Context) {
        view.configure(url: url)
        view.setPlaying(playing)
    }
    static func dismantleUIView(_ view: ArtworkVideoSurface, coordinator: ()) { view.stop() }
}

final class ArtworkVideoSurface: UIView {
    override class var layerClass: AnyClass { AVPlayerLayer.self }
    private var videoLayer: AVPlayerLayer { layer as! AVPlayerLayer }
    private var player: AVQueuePlayer?
    private var looper: AVPlayerLooper?
    private var currentURL: URL?

    override init(frame: CGRect) {
        super.init(frame: frame)
        isOpaque = false
        backgroundColor = .clear
        videoLayer.videoGravity = .resizeAspect
        videoLayer.backgroundColor = UIColor.clear.cgColor
    }
    required init?(coder: NSCoder) { fatalError("init(coder:) is not supported") }

    func configure(url: URL) {
        guard currentURL != url else { return }
        stop()
        currentURL = url
        let queue = AVQueuePlayer()
        queue.isMuted = true
        let item = AVPlayerItem(url: url)
        player = queue
        looper = AVPlayerLooper(player: queue, templateItem: item)
        videoLayer.player = queue
    }
    func setPlaying(_ playing: Bool) { if playing { player?.play() } else { player?.pause() } }
    func stop() {
        player?.pause()
        looper?.disableLooping()
        looper = nil
        videoLayer.player = nil
        player = nil
        currentURL = nil
    }
}
