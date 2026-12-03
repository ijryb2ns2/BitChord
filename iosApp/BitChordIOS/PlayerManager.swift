import AVFoundation
import Foundation
import MediaPlayer
import UIKit

/// Experimental volume crossfade. This is not Android's beat-matched AutoMix.
@MainActor
final class PlayerManager: ObservableObject {
    enum FadeCurve: String, CaseIterable, Identifiable, Codable {
        case smooth, linear
        var id: String { rawValue }
        var label: String { self == .smooth ? "Smooth" : "Linear" }
    }

    enum RepeatMode: String, CaseIterable {
        case off, all, one

        var label: String {
            switch self {
            case .off: return "Repeat off"
            case .all: return "Repeat queue"
            case .one: return "Repeat one"
            }
        }
    }

    private struct PairSettings: Codable {
        let enabled: Bool
        let seconds: Double
        let curve: FadeCurve
        let outgoingCue: Double?
        let incomingCue: Double?
        let beatSync: Bool?
    }

    private let pairSettingsKey = "mix.pairSettings.v1"
    private var pairSettings: [String: PairSettings] = {
        guard let data = UserDefaults.standard.data(forKey: "mix.pairSettings.v1"),
              let settings = try? JSONDecoder().decode([String: PairSettings].self, from: data) else { return [:] }
        return settings
    }()

    @Published private(set) var queue: [Song] = []
    @Published private(set) var currentIndex = -1
    @Published private(set) var isPlaying = false
    @Published private(set) var playbackSpeed: Float = 1
    @Published private(set) var pitchFollowsSpeed = false
    @Published private(set) var repeatMode = RepeatMode(rawValue: UserDefaults.standard.string(forKey: "playback.repeat") ?? "") ?? .off
    @Published private(set) var isLoading = false
    @Published private(set) var errorMessage: String?
    @Published private(set) var currentTime: Double = 0
    @Published private(set) var duration: Double = 0
    @Published private(set) var isMixing = false
    @Published private(set) var sleepDeadline: Date?
    @Published private(set) var sleepAfterCurrentTrack = false
    @Published private(set) var sleepRemaining = 0
    @Published private(set) var motionArtworkURL: URL?
    @Published private(set) var addonSourceInfo: String?
    @Published private(set) var isAddonSwitching = false
    @Published private(set) var addonMessage: String?
    @Published private(set) var isVideoMode = false
    @Published private(set) var isSwitchingVideo = false
    @Published private(set) var videoMessage: String?
    @Published private(set) var mixEnabled = UserDefaults.standard.bool(forKey: "mix.enabled")
    @Published private(set) var mixSeconds: Double = {
        let saved = UserDefaults.standard.double(forKey: "mix.seconds")
        return (2...12).contains(saved) ? saved : 6
    }()
    @Published private(set) var beatSyncEnabled = false
    @Published private(set) var beatSyncStatus = "Not analyzed"
    @Published private(set) var outgoingCue: Double?
    @Published private(set) var incomingCue: Double?
    @Published private(set) var mixCurve = FadeCurve(rawValue: UserDefaults.standard.string(forKey: "mix.curve") ?? "") ?? .smooth

    let library = LocalLibrary()
    let offline = OfflineStore()
    private var player = AVPlayer()
    var videoPlayer: AVPlayer { player }
    private var videoSwitchGeneration = 0
    private var addonSwitchGeneration = 0
    private var addonStatus: NSKeyValueObservation?
    private var standby = AVPlayer()
    private var observer: Any?
    private var endObserver: NSObjectProtocol?
    private var playbackStatusObserver: NSKeyValueObservation?
    private var standbyStatus: NSKeyValueObservation?
    private var preparationTask: Task<Void, Never>?
    private var sleepTask: Task<Void, Never>?
    private let client = InnerTubeClient.shared
    private var generation = 0
    private var loadGeneration = 0
    private var standbyReady = false
    private var mixStart = 0.0
    private var mixLength = 0.0
    private var waitingForIncoming = false
    private var beatStart: Double?
    private var beatIncomingStart: Double?
    private var beatRate: Float = 1
    private var lockArtwork: MPMediaItemArtwork?
    // Stored as Any so the app remains usable on iOS 16–25.
    private var animatedSquare: Any?
    private var animatedTall: Any?
    private var artworkGeneration = 0

    var currentSong: Song? { queue.indices.contains(currentIndex) ? queue[currentIndex] : nil }
    var nextSong: Song? { queue.indices.contains(currentIndex + 1) ? queue[currentIndex + 1] : nil }

    init() {
        LocalAnimatedArtwork.removeOldFiles()
        installObservers()
        setupRemoteCommands()
    }

    deinit {
        sleepTask?.cancel()
        if let observer { player.removeTimeObserver(observer) }
        if let endObserver { NotificationCenter.default.removeObserver(endObserver) }
    }

    private func pairKey(_ currentID: String, _ nextID: String) -> String {
        // Encoding the array avoids delimiter collisions between IDs.
        let data = (try? JSONEncoder().encode([currentID, nextID])) ?? Data()
        return data.base64EncodedString()
    }

    private func refreshPairSettings() {
        let saved = currentSong.flatMap { current in
            nextSong.flatMap { next in pairSettings[pairKey(current.id, next.id)] }
        }
        mixEnabled = saved?.enabled ?? UserDefaults.standard.bool(forKey: "mix.enabled")
        let defaultSeconds = UserDefaults.standard.double(forKey: "mix.seconds")
        let seconds = saved?.seconds ?? ((2...12).contains(defaultSeconds) ? defaultSeconds : 6)
        mixSeconds = seconds.isFinite ? min(12, max(2, seconds)) : 6
        mixCurve = saved?.curve ?? FadeCurve(rawValue: UserDefaults.standard.string(forKey: "mix.curve") ?? "") ?? .smooth
        outgoingCue = saved?.outgoingCue.flatMap { $0.isFinite ? min(1, max(0, $0)) : nil }
        incomingCue = saved?.incomingCue.flatMap { $0.isFinite ? min(1, max(0, $0)) : nil }
        beatSyncEnabled = saved?.beatSync ?? false
    }

    /// Re-evaluate the active pair after global defaults are edited. Explicit
    /// pair settings continue to take precedence over these defaults.
    func refreshMixDefaults() {
        guard !isSwitchingVideo, !isAddonSwitching else { return }
        cancelMix()
        refreshPairSettings()
        prepareNext()
    }

    func saveMix(enabled: Bool, seconds: Double, curve: FadeCurve, outgoingCue: Double?, incomingCue: Double?, beatSync: Bool, currentID: String, nextID: String) {
        // The queue can change while the editor is open. Never apply edits to a different pair.
        guard currentSong?.id == currentID, nextSong?.id == nextID, seconds.isFinite else { return }
        cancelMix()
        let settings = PairSettings(enabled: enabled, seconds: min(12, max(2, seconds)), curve: curve,
                                    outgoingCue: outgoingCue.flatMap { $0.isFinite ? min(1, max(0, $0)) : nil },
                                    incomingCue: incomingCue.flatMap { $0.isFinite ? min(1, max(0, $0)) : nil }, beatSync: beatSync)
        pairSettings[pairKey(currentID, nextID)] = settings
        if let data = try? JSONEncoder().encode(pairSettings) {
            UserDefaults.standard.set(data, forKey: pairSettingsKey)
        }
        refreshPairSettings()
        prepareNext()
    }

    func play(_ song: Song, in songs: [Song]) {
        guard let index = songs.firstIndex(of: song) else { return }
        queue = songs
        currentIndex = index
        loadCurrent()
    }

    // Only the upcoming portion is editable. The current entry and history
    // stay in place, including when the same song appears more than once.
    var upcomingSongs: [Song] {
        guard currentIndex >= 0, currentIndex + 1 < queue.count else { return [] }
        return Array(queue[(currentIndex + 1)...])
    }

    private func queueDidChange() {
        cancelMix()
        refreshPairSettings()
        prepareNext()
    }

    func enqueue(_ song: Song, playNext: Bool) {
        guard !isMixing, !isSwitchingVideo, !isAddonSwitching else { return }
        guard queue.indices.contains(currentIndex) else {
            play(song, in: [song])
            return
        }
        if playNext { queue.insert(song, at: currentIndex + 1) }
        else { queue.append(song) }
        queueDidChange()
    }

    func playUpcoming(at offset: Int) {
        guard !isMixing, !isSwitchingVideo, !isAddonSwitching, offset >= 0,
              offset < upcomingSongs.count else { return }
        currentIndex += offset + 1
        loadCurrent()
    }

    func shuffleUpcoming() {
        guard !isMixing, !isSwitchingVideo, !isAddonSwitching,
              currentIndex >= 0, currentIndex + 2 < queue.count else { return }
        let start = currentIndex + 1
        let shuffled = Array(queue[start...]).shuffled()
        queue.replaceSubrange(start..<queue.count, with: shuffled)
        queueDidChange()
    }

    func removeUpcoming(at offsets: IndexSet) {
        guard !isMixing, !isSwitchingVideo, !isAddonSwitching, !offsets.isEmpty,
              offsets.allSatisfy({ $0 >= 0 && $0 < upcomingSongs.count }) else { return }
        for offset in offsets.sorted(by: >) { queue.remove(at: currentIndex + 1 + offset) }
        queueDidChange()
    }

    func moveUpcoming(from offsets: IndexSet, to destination: Int) {
        let count = upcomingSongs.count
        guard !isMixing, !isSwitchingVideo, !isAddonSwitching, !offsets.isEmpty,
              (0...count).contains(destination),
              offsets.allSatisfy({ $0 >= 0 && $0 < count }) else { return }
        let start = currentIndex + 1
        let selected = offsets.map { queue[start + $0] }
        for offset in offsets.sorted(by: >) { queue.remove(at: start + offset) }
        let adjusted = destination - offsets.filter { $0 < destination }.count
        queue.insert(contentsOf: selected, at: start + adjusted)
        queueDidChange()
    }

    func setSleepTimer(minutes: Int) {
        guard minutes > 0, minutes <= 180 else { return }
        sleepTask?.cancel()
        let wasAfterTrack = sleepAfterCurrentTrack
        sleepAfterCurrentTrack = false
        sleepDeadline = Date().addingTimeInterval(Double(minutes) * 60)
        sleepRemaining = minutes * 60
        if wasAfterTrack { prepareNext() }
        sleepTask = Task { [weak self] in
            while !Task.isCancelled {
                try? await Task.sleep(nanoseconds: 1_000_000_000)
                guard !Task.isCancelled, let self else { return }
                self.checkSleepTimer()
                if self.sleepDeadline == nil { return }
            }
        }
    }

    func stopAfterCurrentTrack() {
        guard currentSong != nil else { return }
        sleepTask?.cancel()
        sleepTask = nil
        sleepDeadline = nil
        sleepRemaining = 0
        sleepAfterCurrentTrack = true
        // Abort any current fade and prevent another one before the track ends.
        cancelMix()
    }

    func clearSleepTimer() {
        sleepTask?.cancel()
        sleepTask = nil
        let wasAfterTrack = sleepAfterCurrentTrack
        sleepDeadline = nil
        sleepRemaining = 0
        sleepAfterCurrentTrack = false
        if wasAfterTrack { prepareNext() }
    }

    func checkSleepTimer() {
        guard let deadline = sleepDeadline else { return }
        let remaining = deadline.timeIntervalSinceNow
        guard remaining <= 0 else { sleepRemaining = Int(ceil(remaining)); return }
        sleepDeadline = nil
        sleepRemaining = 0
        sleepTask?.cancel()
        sleepTask = nil
        // Invalidate a pending stream load or video switch so it cannot start
        // playback after the timer has expired.
        loadGeneration += 1
        isLoading = false
        videoSwitchGeneration += 1
        isSwitchingVideo = false
        addonSwitchGeneration += 1
        addonStatus = nil
        isAddonSwitching = false
        cancelMix()
        pause()
    }

    func cycleRepeatMode() {
        switch repeatMode {
        case .off: setRepeatMode(.all)
        case .all: setRepeatMode(.one)
        case .one: setRepeatMode(.off)
        }
    }

    func setRepeatMode(_ mode: RepeatMode) {
        guard !isSwitchingVideo, !isAddonSwitching, mode != repeatMode else { return }
        repeatMode = mode
        UserDefaults.standard.set(repeatMode.rawValue, forKey: "playback.repeat")
        cancelMix()
        prepareNext()
    }

    func setPlaybackSpeed(_ speed: Float) {
        let supported: [Float] = [0.5, 0.75, 1, 1.25, 1.5, 2]
        guard supported.contains(speed), !isSwitchingVideo, !isAddonSwitching else { return }
        guard speed != playbackSpeed else { return }
        cancelMix()
        playbackSpeed = speed
        if isPlaying { resumeCurrentPlayer() }
        prepareNext()
        updateNowPlaying()
    }

    func setPitchFollowsSpeed(_ enabled: Bool) {
        guard !isSwitchingVideo, !isAddonSwitching else { return }
        pitchFollowsSpeed = enabled
        applyPitchMode(to: player.currentItem)
    }

    private func applyPitchMode(to item: AVPlayerItem?) {
        // Varispeed changes pitch with speed, like a record player. Time-domain
        // processing attempts to preserve pitch; neither is a separate pitch shifter.
        item?.audioTimePitchAlgorithm = pitchFollowsSpeed ? .varispeed : .timeDomain
    }

    private func resumeCurrentPlayer() {
        applyPitchMode(to: player.currentItem)
        player.play()
        player.rate = playbackSpeed
    }

    func play() {
        guard player.currentItem != nil else { return }
        if duration > 0, currentTime >= duration - 0.05 { player.seek(to: .zero) }
        resumeCurrentPlayer()
        if isMixing { standby.play(); standby.rate = beatRate }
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
        if nextSong != nil { currentIndex += 1 }
        else if repeatMode == .all, !queue.isEmpty { currentIndex = 0 }
        else { return }
        loadCurrent()
    }

    func previous() {
        if currentIndex > 0 { currentIndex -= 1 }
        else if repeatMode == .all, !queue.isEmpty { currentIndex = queue.count - 1 }
        else { return }
        loadCurrent()
    }

    func seek(to seconds: Double) {
        guard seconds.isFinite else { return }
        cancelMix()
        player.seek(to: CMTime(seconds: max(0, min(seconds, duration)), preferredTimescale: 600))
        prepareNext()
    }

    func restoreYouTubeStream() {
        guard addonSourceInfo != nil, !isAddonSwitching else { return }
        loadCurrent() // Restart from the beginning; timing may differ by version.
    }

    // Check audio and duration before replacing the active player item. If
    // AVPlayer rejects the new item after replacement, restore the old item.
    func useAddonStream(_ stream: AddonStreamResult, source: String, expectedSongID: String) async {
        guard currentSong?.id == expectedSongID, player.currentItem != nil,
              duration > 0, !isMixing, !isLoading, !isSwitchingVideo, !isAddonSwitching else { return }
        addonSwitchGeneration += 1
        let token = addonSwitchGeneration
        isAddonSwitching = true
        addonMessage = nil
        let asset = AVURLAsset(url: stream.url)
        var installed = false
        defer {
            if !installed && addonSwitchGeneration == token { isAddonSwitching = false }
        }
        do {
            let measured = try await withTaskCancellationHandler(operation: {
              try await withThrowingTaskGroup(of: Double.self) { group in
                group.addTask {
                    let playable = try await asset.load(.isPlayable)
                    let tracks = try await asset.loadTracks(withMediaType: .audio)
                    guard playable, !tracks.isEmpty else { throw AddonError.invalidResponse }
                    let duration = try await asset.load(.duration)
                    return duration.seconds
                }
                group.addTask {
                    try await Task.sleep(nanoseconds: 10_000_000_000)
                    asset.cancelLoading()
                    throw AddonError.timeout
                }
                guard let value = try await group.next() else { throw AddonError.invalidResponse }
                group.cancelAll()
                return value
              }
            }, onCancel: { asset.cancelLoading() })
            guard !Task.isCancelled, addonSwitchGeneration == token, currentSong?.id == expectedSongID else { return }
            guard measured.isFinite, measured > 0, abs(measured - duration) <= 5 else {
                throw AddonError.unsupported("The stream duration does not match the current song. Playback was not changed.")
            }
            guard let oldItem = player.currentItem else { throw AddonError.invalidResponse }
            let position = player.currentTime()
            let oldVideoMode = isVideoMode
            let oldAddonInfo = addonSourceInfo
            let newItem = AVPlayerItem(asset: asset)
            cancelMix()
            player.pause()
            addonStatus = newItem.observe(\.status, options: [.initial, .new]) { [weak self, weak newItem] _, _ in
                Task { @MainActor [weak self, weak newItem] in
                    guard let self, let newItem, self.addonSwitchGeneration == token,
                          self.player.currentItem === newItem else { return }
                    if newItem.status == .failed {
                        self.addonStatus = nil
                        self.isAddonSwitching = false
                        self.addonSourceInfo = oldAddonInfo
                        self.isVideoMode = oldVideoMode
                        self.addonMessage = "Addon playback failed; restored the previous stream."
                        self.player.replaceCurrentItem(with: oldItem)
                        self.player.seek(to: position, completionHandler: { _ in })
                        if self.isPlaying { self.resumeCurrentPlayer() }
                        self.prepareNext()
                    } else if newItem.status == .readyToPlay {
                        self.addonStatus = nil
                        self.isAddonSwitching = false
                        self.addonSourceInfo = "\(source) · \(stream.quality)"
                        self.prepareNext()
                    }
                }
            }
            player.replaceCurrentItem(with: newItem)
            installed = true
            Task { [weak self, weak newItem] in
                try? await Task.sleep(nanoseconds: 10_000_000_000)
                guard let self, let newItem, self.addonSwitchGeneration == token,
                      self.isAddonSwitching, self.player.currentItem === newItem else { return }
                self.addonStatus = nil
                self.isAddonSwitching = false
                self.addonSourceInfo = oldAddonInfo
                self.isVideoMode = oldVideoMode
                self.addonMessage = "Addon playback timed out; restored the previous stream."
                self.player.replaceCurrentItem(with: oldItem)
                self.player.seek(to: position, completionHandler: { _ in })
                if self.isPlaying { self.resumeCurrentPlayer() }
                self.prepareNext()
            }
            isVideoMode = false
            player.seek(to: position, completionHandler: { _ in })
            if isPlaying { resumeCurrentPlayer() }
        } catch {
            guard addonSwitchGeneration == token else { return }
            isAddonSwitching = false
            addonMessage = error.localizedDescription
        }
    }

    // Switch streams for the same YouTube item only. Resolving a separate
    // music-video version needs Android's matching logic and is not yet ported.
    func toggleVideoMode() {
        guard let song = currentSong, player.currentItem != nil, !isLoading,
              !isSwitchingVideo, !isMixing, !isAddonSwitching else { return }
        let targetVideo = !isVideoMode
        videoSwitchGeneration += 1
        let token = videoSwitchGeneration
        isSwitchingVideo = true
        videoMessage = nil
        Task { [weak self] in
            guard let self else { return }
            do {
                let url = try await self.client.streamURL(videoId: song.id, video: targetVideo)
                let asset = AVURLAsset(url: url)
                guard try await asset.load(.isPlayable) else { throw InnerTubeError.noStream }
                if targetVideo {
                    let tracks = try await asset.loadTracks(withMediaType: .video)
                    guard !tracks.isEmpty else { throw InnerTubeError.noVideoStream }
                }
                guard self.videoSwitchGeneration == token, self.currentSong?.id == song.id,
                      !self.isMixing else { return }
                let position = self.player.currentTime()
                let wasPlaying = self.isPlaying
                self.cancelMix()
                self.player.pause()
                self.player.replaceCurrentItem(with: AVPlayerItem(asset: asset))
                self.isVideoMode = targetVideo
                self.addonSourceInfo = nil
                self.isSwitchingVideo = false
                self.player.seek(to: position, toleranceBefore: .zero, toleranceAfter: .zero) { [weak self] _ in
                    Task { @MainActor [weak self] in
                        guard let self, self.videoSwitchGeneration == token,
                              self.currentSong?.id == song.id else { return }
                        if wasPlaying && self.isPlaying { self.resumeCurrentPlayer() }
                        self.prepareNext()
                        self.updateNowPlaying()
                    }
                }
            } catch {
                guard self.videoSwitchGeneration == token else { return }
                self.isSwitchingVideo = false
                self.videoMessage = targetVideo
                    ? "Video unavailable for this item. A separate music-video version is not yet supported."
                    : error.localizedDescription
            }
        }
    }

    private func cancelMix() {
        preparationTask?.cancel()
        preparationTask = nil
        isMixing = false
        waitingForIncoming = false
        standby.pause()
        standby.volume = 1
        player.volume = 1
        standby.replaceCurrentItem(with: nil)
        standbyStatus = nil
        standbyReady = false
        beatStart = nil
        beatIncomingStart = nil
        beatRate = 1
        beatSyncStatus = "Not analyzed"
        generation += 1
    }

    func audioURL(for song: Song) async throws -> URL {
        if let local = offline.localURL(for: song) { return local }
        return try await client.streamURL(videoId: song.id)
    }

    private func loadCurrent() {
        guard let song = currentSong else { return }
        videoSwitchGeneration += 1
        addonSwitchGeneration += 1
        addonStatus = nil
        isAddonSwitching = false
        addonSourceInfo = nil
        addonMessage = nil
        isSwitchingVideo = false
        isVideoMode = false
        videoMessage = nil
        cancelMix()
        refreshPairSettings()
        loadGeneration += 1
        let token = loadGeneration
        player.pause()
        player.replaceCurrentItem(with: nil)
        isPlaying = false
        currentTime = 0
        duration = 0
        loadLockArtwork(for: song)
        isLoading = true
        errorMessage = nil
        updateNowPlaying()
        Task { [weak self] in
            guard let self else { return }
            do {
                let url = try await self.audioURL(for: song)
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
        preparationTask?.cancel()
        preparationTask = nil
        // Pre-resolve, but never replace the current track if resolution fails.
        standbyStatus = nil
        standbyReady = false
        standby.pause()
        standby.replaceCurrentItem(with: nil)
        beatStart = nil
        beatIncomingStart = nil
        beatRate = 1
        beatSyncStatus = playbackSpeed != 1 ? "Transition paused while playback speed is changed" : (beatSyncEnabled ? "Analyzing full tracks…" : "Off")
        generation += 1
        let token = generation
        guard !sleepAfterCurrentTrack, repeatMode != .one, playbackSpeed == 1, mixEnabled, let song = nextSong, player.currentItem != nil else { return }
        preparationTask = Task { [weak self] in
            guard let self else { return }
            do {
                let url = try await self.audioURL(for: song)
                guard self.generation == token, !Task.isCancelled else { return }
                // Manual cue points take precedence over automatic alignment.
                if self.beatSyncEnabled, self.outgoingCue == nil, self.incomingCue == nil,
                   let currentURL = (self.player.currentItem?.asset as? AVURLAsset)?.url {
                    do {
                        async let outgoing = TrackAnalysis.analyze(url: currentURL)
                        async let incoming = TrackAnalysis.analyze(url: url)
                        let (a, b) = try await (outgoing, incoming)
                        guard self.generation == token, !Task.isCancelled else { return }
                        if let a, let b {
                            let ratio = a.bpm / b.bpm
                            let length = self.player.currentItem?.duration.seconds ?? 0
                            if ratio.isFinite, (0.92...1.08).contains(ratio), length.isFinite, length > 0 {
                                let desired = max(0, length - self.mixSeconds)
                                // Prefer a nearby energy change, but never skip more
                                // than 8 seconds or schedule a transition in the past.
                                let candidates = a.energyChanges.filter {
                                    abs($0 - desired) <= 8 && $0 >= self.currentTime + 2 && $0 <= length - 2
                                }
                                let preferred = candidates.min { abs($0 - desired) < abs($1 - desired) } ?? desired
                                let entryChange = b.energyChanges.first { $0 >= 1 && $0 <= min(8, b.duration - 2) } ?? 0
                                if let start = a.firstBeat(atOrAfter: preferred),
                                   let entry = b.firstBeat(atOrAfter: entryChange),
                                   start >= self.currentTime + 1, start < length - 0.25,
                                   entry >= 0, entry < b.duration - 0.25 {
                                    self.beatStart = start
                                    self.beatIncomingStart = entry
                                    self.beatRate = Float(ratio)
                                    self.beatSyncStatus = "Full-track estimate: \(Int(a.bpm.rounded())) / \(Int(b.bpm.rounded())) BPM"
                                }
                            }
                        }
                    } catch { /* An unreadable stream falls back to ordinary fade. */ }
                }
                guard self.generation == token, !Task.isCancelled else { return }
                if self.beatSyncEnabled, self.beatStart == nil {
                    self.beatSyncStatus = (self.outgoingCue != nil || self.incomingCue != nil)
                        ? "Manual cue points — BPM sync bypassed" : "Unavailable — normal fade"
                }
                let item = AVPlayerItem(url: url)
                item.audioTimePitchAlgorithm = .timeDomain
                self.standby.volume = 0
                self.standby.replaceCurrentItem(with: item)
                self.standbyStatus = item.observe(\.status, options: [.initial, .new]) { [weak self] item, _ in
                    let ready = item.status == .readyToPlay
                    Task { @MainActor [weak self] in
                        guard let self, self.generation == token else { return }
                        guard ready else { self.standbyReady = false; return }
                        let requestedCue = self.incomingCue ?? 0
                        let beatTarget = self.beatIncomingStart
                        guard requestedCue > 0 || beatTarget != nil else { self.standbyReady = true; return }
                        let length = item.duration.seconds
                        // Without a known duration the selected cue cannot be positioned safely.
                        guard length.isFinite, length > 0 else { self.standbyReady = false; return }
                        let target = min(max(0, length - 0.25), beatTarget ?? (min(12, length) * requestedCue))
                        self.standbyReady = false
                        self.standby.seek(to: CMTime(seconds: target, preferredTimescale: 600), toleranceBefore: .zero, toleranceAfter: .zero) { [weak self] finished in
                            Task { @MainActor [weak self] in
                                guard let self, self.generation == token, self.standby.currentItem === item else { return }
                                self.standbyReady = finished
                            }
                        }
                    }
                }
            } catch {
                // The normal end-of-track path retries the next song.
            }
        }
    }

    private func installObservers() {
        playbackStatusObserver = player.observe(\.timeControlStatus, options: [.initial, .new]) { [weak self] observed, _ in
            Task { @MainActor [weak self, weak observed] in
                guard let self, let observed, observed === self.player,
                      observed.timeControlStatus == .playing, observed.currentItem != nil,
                      let song = self.currentSong else { return }
                self.library.recordRecent(song)
            }
        }
        observer = player.addPeriodicTimeObserver(forInterval: CMTime(seconds: 0.02, preferredTimescale: 600), queue: .main) { [weak self] time in
            Task { @MainActor [weak self] in self?.tick(time.seconds) }
        }
        endObserver = NotificationCenter.default.addObserver(forName: .AVPlayerItemDidPlayToEndTime, object: nil, queue: .main) { [weak self] note in
            Task { @MainActor [weak self] in
                guard let self, let item = note.object as? AVPlayerItem, item === self.player.currentItem else { return }
                self.checkSleepTimer()
                guard self.isPlaying else { return }
                if self.sleepAfterCurrentTrack {
                    self.sleepAfterCurrentTrack = false
                    self.cancelMix()
                    self.pause()
                }
                else if self.repeatMode == .one {
                    self.cancelMix()
                    self.currentTime = 0
                    self.player.seek(to: .zero, toleranceBefore: .zero, toleranceAfter: .zero) { [weak self, weak item] finished in
                        Task { @MainActor [weak self, weak item] in
                            guard let self, let item, self.player.currentItem === item,
                                  self.repeatMode == .one, self.isPlaying else { return }
                            if finished { self.resumeCurrentPlayer() }
                            else { self.isPlaying = false; self.updateNowPlaying() }
                        }
                    }
                    self.updateNowPlaying()
                }
                else if self.isMixing && !self.waitingForIncoming { self.finishMix() }
                else if self.nextSong != nil || (self.repeatMode == .all && !self.queue.isEmpty) { self.next() }
                else { self.isPlaying = false; self.updateNowPlaying() }
            }
        }
    }

    private func tick(_ seconds: Double) {
        checkSleepTimer()
        guard seconds.isFinite else { return }
        currentTime = max(0, seconds)
        let length = player.currentItem?.duration.seconds ?? 0
        duration = length.isFinite && length > 0 ? length : 0
        guard isPlaying, duration > 0 else { return }
        let automaticStart = max(0, duration - mixSeconds)
        let windowLength = min(12, duration)
        let manualStart = outgoingCue.map { min(max(0, duration - 0.25), duration - windowLength + windowLength * $0) }
        // Do not claim synchronization if analysis or buffering finished after the beat.
        if !isMixing, let beatStart, seconds > beatStart + 0.2 {
            standbyReady = false
            beatSyncStatus = "Beat missed — normal playback"
        }
        if !isMixing, !isSwitchingVideo, !isAddonSwitching, !sleepAfterCurrentTrack, repeatMode != .one, playbackSpeed == 1, mixEnabled, standbyReady, nextSong != nil,
           seconds >= (manualStart ?? beatStart ?? automaticStart), seconds < duration {
            mixStart = seconds
            mixLength = min(mixSeconds, duration - seconds)
            guard mixLength > 0 else { return }
            isMixing = true
            waitingForIncoming = true
            standby.volume = 0
            standby.play()
            standby.rate = beatRate
        }
        if isMixing {
            if standby.timeControlStatus != .playing {
                // Never fade the current song into a stalled/silent player.
                let timeout = beatStart == nil ? 2.0 : 0.2
                if !waitingForIncoming || seconds - mixStart > timeout {
                    standby.pause()
                    standbyReady = false
                    isMixing = false
                    waitingForIncoming = false
                    player.volume = 1
                    beatSyncStatus = "Incoming audio delayed — normal playback"
                }
                return
            }
            if waitingForIncoming {
                // Playback can begin late because of network buffering.
                if beatStart != nil && seconds - mixStart > 0.2 {
                    standby.pause()
                    standbyReady = false
                    isMixing = false
                    waitingForIncoming = false
                    player.volume = 1
                    beatSyncStatus = "Beat missed — normal playback"
                    return
                }
                waitingForIncoming = false
                mixStart = seconds
                mixLength = min(mixSeconds, duration - seconds)
                guard mixLength > 0 else { return }
            }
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
        videoSwitchGeneration += 1
        addonSwitchGeneration += 1
        addonStatus = nil
        isAddonSwitching = false
        addonSourceInfo = nil
        addonMessage = nil
        isSwitchingVideo = false
        isVideoMode = false
        videoMessage = nil
        playbackStatusObserver = nil
        if let observer { player.removeTimeObserver(observer); self.observer = nil }
        if let endObserver { NotificationCenter.default.removeObserver(endObserver); self.endObserver = nil }
        player.pause()
        player.replaceCurrentItem(with: nil)
        let oldPlayer = player
        player = standby
        standby = oldPlayer
        applyPitchMode(to: player.currentItem)
        player.volume = 1
        if isPlaying { player.rate = 1 }
        standby.volume = 1
        standbyStatus = nil
        standbyReady = false
        isMixing = false
        waitingForIncoming = false
        currentIndex += 1
        refreshPairSettings()
        if let song = currentSong { loadLockArtwork(for: song) }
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

    private func loadLockArtwork(for song: Song) {
        artworkGeneration += 1
        let token = artworkGeneration
        lockArtwork = nil
        animatedSquare = nil
        animatedTall = nil
        motionArtworkURL = nil
        prepareMotionArtwork(for: song, generation: token)
        guard let url = song.thumbnailURL, url.scheme == "https" else { return }
        Task { [weak self] in
            do {
                let (data, response) = try await URLSession.shared.data(from: url)
                guard let http = response as? HTTPURLResponse, (200..<300).contains(http.statusCode),
                      data.count <= 10_000_000, let image = UIImage(data: data),
                      let self, self.artworkGeneration == token, self.currentSong?.id == song.id else { return }
                self.lockArtwork = MPMediaItemArtwork(boundsSize: image.size) { _ in image }
                self.updateNowPlaying()
            } catch { /* Keep the lock screen without artwork on network failure. */ }
        }
    }

    private func prepareMotionArtwork(for song: Song, generation: Int) {
        Task { [weak self] in
            let urls = await AppleMotionArtwork.shared.lookup(song: song)
            guard let self, self.artworkGeneration == generation, self.currentSong?.id == song.id else { return }
            self.motionArtworkURL = urls?.displayURL
            guard #available(iOS 26.0, *), let urls else { return }
            let supported = MPNowPlayingInfoCenter.supportedAnimatedArtworkKeys
            if supported.contains(MPNowPlayingInfoProperty1x1AnimatedArtwork), let url = urls.square,
               let local = await LocalAnimatedArtwork.prepare(from: url, expectedRatio: 1) {
                guard self.artworkGeneration == generation, self.currentSong?.id == song.id else { return }
                self.animatedSquare = MPMediaItemAnimatedArtwork(
                    artworkID: "\(song.id)-square-\(generation)",
                    previewImageRequestHandler: { _ in local.preview },
                    videoAssetFileURLRequestHandler: { _ in local.url }
                )
                self.updateNowPlaying()
            }
            if supported.contains(MPNowPlayingInfoProperty3x4AnimatedArtwork), let url = urls.tall,
               let local = await LocalAnimatedArtwork.prepare(from: url, expectedRatio: 0.75) {
                guard self.artworkGeneration == generation, self.currentSong?.id == song.id else { return }
                self.animatedTall = MPMediaItemAnimatedArtwork(
                    artworkID: "\(song.id)-tall-\(generation)",
                    previewImageRequestHandler: { _ in local.preview },
                    videoAssetFileURLRequestHandler: { _ in local.url }
                )
                self.updateNowPlaying()
            }
        }
    }

    private func updateNowPlaying() {
        guard let song = currentSong else { MPNowPlayingInfoCenter.default().nowPlayingInfo = nil; return }
        var info: [String: Any] = [:]
        info[MPMediaItemPropertyTitle] = song.title
        info[MPMediaItemPropertyArtist] = song.artist
        if let lockArtwork { info[MPMediaItemPropertyArtwork] = lockArtwork }
        if #available(iOS 26.0, *) {
            if let square = animatedSquare as? MPMediaItemAnimatedArtwork { info[MPNowPlayingInfoProperty1x1AnimatedArtwork] = square }
            if let tall = animatedTall as? MPMediaItemAnimatedArtwork { info[MPNowPlayingInfoProperty3x4AnimatedArtwork] = tall }
        }
        info[MPNowPlayingInfoPropertyMediaType] = MPNowPlayingInfoMediaType.audio.rawValue
        info[MPNowPlayingInfoPropertyElapsedPlaybackTime] = currentTime
        info[MPNowPlayingInfoPropertyPlaybackRate] = isPlaying ? Double(playbackSpeed) : 0.0
        if duration > 0 { info[MPMediaItemPropertyPlaybackDuration] = duration }
        MPNowPlayingInfoCenter.default().nowPlayingInfo = info
    }
}
