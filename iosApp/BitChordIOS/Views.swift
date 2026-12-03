import SwiftUI

struct ContentView: View {
    var body: some View {
        TabView {
            SearchView()
                .tabItem {
                    Label("Search", systemImage: "magnifyingglass")
                }
            NowPlayingView()
                .tabItem {
                    Label("Now Playing", systemImage: "play.circle")
                }
        }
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
                    SongRow(song: song)
                        .onTapGesture {
                            player.play(song, in: results)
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

struct NowPlayingView: View {
    @EnvironmentObject private var player: PlayerManager
    @State private var showMixSettings = false

    var body: some View {
        ScrollView {
        VStack(spacing: 24) {
            if let song = player.currentSong {
                AsyncImage(url: song.thumbnailURL) { image in
                    image
                        .resizable()
                        .aspectRatio(contentMode: .fit)
                } placeholder: {
                    Color.gray.opacity(0.3)
                }
                .frame(maxWidth: 320, maxHeight: 320)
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
    }
}


/// Global settings for the basic crossfade, not a per-track beat editor.
struct TransitionSettingsView: View {
    @EnvironmentObject private var player: PlayerManager
    @Environment(\.dismiss) private var dismiss
    @State private var enabled = false
    @State private var seconds = 6.0
    @State private var curve: PlayerManager.FadeCurve = .smooth

    var body: some View {
        NavigationStack {
            Form {
                Section("Tracks") {
                    LabeledContent("Current", value: player.currentSong?.title ?? "None")
                    LabeledContent("Next", value: player.nextSong?.title ?? "No next track")
                }
                Section("Crossfade") {
                    Toggle("Enable transitions", isOn: $enabled)
                    Picker("Curve", selection: $curve) {
                        ForEach(PlayerManager.FadeCurve.allCases) { item in
                            Text(item.label).tag(item)
                        }
                    }
                    .disabled(!enabled)
                    HStack {
                        Text("Duration")
                        Slider(value: $seconds, in: 2...12, step: 1).disabled(!enabled)
                        Text("\(Int(seconds)) s").monospacedDigit()
                    }
                }
                Section {
                    Text("Crossfade uses volume only. Beat matching, waveform editing and EQ are not implemented. If the next track is not ready, normal playback is used.")
                        .font(.footnote)
                        .foregroundStyle(.secondary)
                }
            }
            .navigationTitle("Edit transition")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) { Button("Cancel") { dismiss() } }
                ToolbarItem(placement: .confirmationAction) {
                    Button("Save") {
                        player.saveMix(enabled: enabled, seconds: seconds, curve: curve)
                        dismiss()
                    }
                }
            }
            .onAppear {
                enabled = player.mixEnabled
                seconds = player.mixSeconds
                curve = player.mixCurve
            }
        }
    }
}
