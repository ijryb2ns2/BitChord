import AVFoundation
import Foundation
import MediaPlayer

/// Experimental volume crossfade. This is not Android's beat-matched AutoMix.
@MainActor
final class PlayerManager: ObservableObject {
    enum FadeCurve: String, CaseIterable, Identifiable {
        case smooth, linear
        var id: String { rawValue }
        var label: String { self == .smooth ? "Smooth" : "Linear" }
    }

    @Published private(set) var queue: [Song] = []
    @Published private(set) var currentIndex = -1
    @Published private(set) var isPlaying = false
    @Published private(set) var isLoading = false
    @Published private(set) var errorMessage: String?
    @Published private(set) var currentTime: Double = 0
    @Published private(set) var duration: Double = 0
    @Published private(set) var isMixing = false
    @Published private(set) var mixEnabled = UserDefaults.standard.bool(forKey: "mix.enabled")
    @Published private(set) var mixSeconds: Double = {
        let saved = UserDefaults.standard.double(forKey: "mix.seconds")
        return (2...12).contains(saved) ? saved : 6
    }()
    @Published private(set) var mixCurve = FadeCurve(rawValue: UserDefaults.standard.string(forKey: "mix.curve") ?? "") ?? .smooth

    private var player = AVPlayer()
    private var standby = AVPlayer()
    private var observer: Any?
    private var endObserver: NSObjectProtocol?
    private var standbyStatus: NSKeyValueObservation?
    private let client = InnerTubeClient.shared
    private var generation = 0
    private var loadGeneration = 0
    private var standbyReady = false
    private var mixStart = 0.0
    private var mixLength = 0.0

    var currentSong: Song? { queue.indices.contains(currentIndex) ? queue[currentIndex] : nil }
    var nextSong: Song? { queue.indices.contains(currentIndex + 1) ? queue[currentIndex + 1] : nil }

    init() {
        installObservers()
        setupRemoteCommands()
    }

    deinit {
        if let observer { player.removeTimeObserver(observer) }
        if let endObserver { NotificationCenter.default.removeObserver(endObserver) }
    }

    func saveMix(enabled: Bool, seconds: Double, curve: FadeCurve) {
        // Changing settings during a transition must not leave two players running.
        cancelMix()
        mixEnabled = enabled
        mixSeconds = min(12, max(2, seconds))
        mixCurve = curve
        UserDefaults.standard.set(enabled, forKey: "mix.enabled")
        UserDefaults.standard.set(mixSeconds, forKey: "mix.seconds")
        UserDefaults.standard.set(curve.rawValue, forKey: "mix.curve")
        prepareNext()
    }

    func play(_ song: Song, in songs: [Song]) {
        guard let index = songs.firstIndex(of: song) else { return }
        queue = songs
        currentIndex = index
        loadCurrent()
    }

    func play() {
        guard player.currentItem != nil else { return }
        player.play()
        if isMixing { standby.play() }
        isPlaying = true
        updateNowPlaying()
    }

    func pause() {
        player.pause()
        standby.pause()
        isPlaying = false
        updateNowPlaying()
    }

    func togglePlayPause() { isPlaying ? pause() : play() }

    func next() {
        guard nextSong != nil else { return }
        currentIndex += 1
        loadCurrent()
    }

    func previous() {
        guard currentIndex > 0 else { return }
        currentIndex -= 1
        loadCurrent()
    }

    func seek(to seconds: Double) {
        guard seconds.isFinite else { return }
        cancelMix()
        player.seek(to: CMTime(seconds: max(0, min(seconds, duration)), preferredTimescale: 600))
        prepareNext()
    }

    private func cancelMix() {
        isMixing = false
        standby.pause()
        standby.volume = 1
        player.volume = 1
        standby.replaceCurrentItem(with: nil)
        standbyStatus = nil
        standbyReady = false
        generation += 1
    }

    private func loadCurrent() {
        guard let song = currentSong else { return }
        cancelMix()
        loadGeneration += 1
        let token = loadGeneration
        player.pause()
        player.replaceCurrentItem(with: nil)
        isPlaying = false
        currentTime = 0
        duration = 0
        isLoading = true
        errorMessage = nil
        updateNowPlaying()
        Task { [weak self] in
            guard let self else { return }
            do {
                let url = try await self.client.streamURL(videoId: song.id)
                guard self.loadGeneration == token else { return }
                self.player.replaceCurrentItem(with: AVPlayerItem(url: url))
                self.isLoading = false
                self.play()
                self.prepareNext()
            } catch {
                guard self.loadGeneration == token else { return }
                self.isLoading = false
                self.errorMessage = error.localizedDescription
            }
        }
    }

    private func prepareNext() {
        // Pre-resolve, but never replace the current track if resolution fails.
        standbyStatus = nil
        standbyReady = false
        standby.pause()
        standby.replaceCurrentItem(with: nil)
        generation += 1
        let token = generation
        guard mixEnabled, let song = nextSong, player.currentItem != nil else { return }
        Task { [weak self] in
            guard let self else { return }
            do {
                let url = try await self.client.streamURL(videoId: song.id)
                guard self.generation == token else { return }
                let item = AVPlayerItem(url: url)
                self.standby.volume = 0
                self.standby.replaceCurrentItem(with: item)
                self.standbyStatus = item.observe(\.status, options: [.initial, .new]) { [weak self] item, _ in
                    let ready = item.status == .readyToPlay
                    Task { @MainActor [weak self] in
                        guard let self, self.generation == token else { return }
                        self.standbyReady = ready
                    }
                }
            } catch {
                // The normal end-of-track path retries the next song.
            }
        }
    }

    private func installObservers() {
        observer = player.addPeriodicTimeObserver(forInterval: CMTime(seconds: 0.1, preferredTimescale: 600), queue: .main) { [weak self] time in
            Task { @MainActor [weak self] in self?.tick(time.seconds) }
        }
        endObserver = NotificationCenter.default.addObserver(forName: .AVPlayerItemDidPlayToEndTime, object: nil, queue: .main) { [weak self] note in
            Task { @MainActor [weak self] in
                guard let self, let item = note.object as? AVPlayerItem, item === self.player.currentItem else { return }
                if self.isMixing { self.finishMix() }
                else if self.nextSong != nil { self.next() }
                else { self.isPlaying = false; self.updateNowPlaying() }
            }
        }
    }

    private func tick(_ seconds: Double) {
        guard seconds.isFinite else { return }
        currentTime = max(0, seconds)
        let length = player.currentItem?.duration.seconds ?? 0
        duration = length.isFinite && length > 0 ? length : 0
        guard isPlaying, duration > 0 else { return }
        if !isMixing, mixEnabled, standbyReady, nextSong != nil,
           seconds >= max(0, duration - mixSeconds), seconds < duration {
            mixStart = seconds
            mixLength = min(mixSeconds, duration - seconds)
            guard mixLength > 0 else { return }
            isMixing = true
            standby.play()
        }
        if isMixing {
            let progress = min(1, max(0, (seconds - mixStart) / mixLength))
            if mixCurve == .smooth {
                player.volume = Float(cos(progress * .pi / 2))
                standby.volume = Float(sin(progress * .pi / 2))
            } else {
                player.volume = Float(1 - progress)
                standby.volume = Float(progress)
            }
            if progress >= 1 { finishMix() }
        }
    }

    private func finishMix() {
        guard isMixing, nextSong != nil else { return }
        if let observer { player.removeTimeObserver(observer); self.observer = nil }
        if let endObserver { NotificationCenter.default.removeObserver(endObserver); self.endObserver = nil }
        player.pause()
        player.replaceCurrentItem(with: nil)
        let oldPlayer = player
        player = standby
        standby = oldPlayer
        player.volume = 1
        standby.volume = 1
        standbyStatus = nil
        standbyReady = false
        isMixing = false
        currentIndex += 1
        currentTime = max(0, player.currentTime().seconds.isFinite ? player.currentTime().seconds : 0)
        duration = 0
        installObservers()
        updateNowPlaying()
        prepareNext()
    }

    private func setupRemoteCommands() {
        let center = MPRemoteCommandCenter.shared()
        center.playCommand.addTarget { [weak self] _ in Task { @MainActor in self?.play() }; return .success }
        center.pauseCommand.addTarget { [weak self] _ in Task { @MainActor in self?.pause() }; return .success }
        center.nextTrackCommand.addTarget { [weak self] _ in Task { @MainActor in self?.next() }; return .success }
        center.previousTrackCommand.addTarget { [weak self] _ in Task { @MainActor in self?.previous() }; return .success }
    }

    private func updateNowPlaying() {
        guard let song = currentSong else { MPNowPlayingInfoCenter.default().nowPlayingInfo = nil; return }
        var info: [String: Any] = [:]
        info[MPMediaItemPropertyTitle] = song.title
        info[MPMediaItemPropertyArtist] = song.artist
        info[MPNowPlayingInfoPropertyMediaType] = MPNowPlayingInfoMediaType.audio.rawValue
        info[MPNowPlayingInfoPropertyElapsedPlaybackTime] = currentTime
        info[MPNowPlayingInfoPropertyPlaybackRate] = isPlaying ? 1.0 : 0.0
        if duration > 0 { info[MPMediaItemPropertyPlaybackDuration] = duration }
        MPNowPlayingInfoCenter.default().nowPlayingInfo = info
    }
}
