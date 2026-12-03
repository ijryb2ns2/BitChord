import Foundation
import AVFoundation
import Combine

/// Foreground-only, approximate audition of the editor's manual cue positions
/// and volume curve. It is deliberately separate from the production mixer.
@MainActor
final class TransitionPreview: ObservableObject {
    @Published private(set) var preparing = false
    @Published private(set) var playing = false
    @Published private(set) var progress = 0.0
    @Published private(set) var message: String?

    private let outgoingPlayer = AVPlayer()
    private let incomingPlayer = AVPlayer()
    private var work: Task<Void, Never>?
    private var watchdog: Task<Void, Never>?
    private var generation = 0
    private var loadingAssets: [AVURLAsset] = []

    func stop(message: String? = nil) {
        generation += 1
        work?.cancel(); work = nil
        watchdog?.cancel(); watchdog = nil
        loadingAssets.forEach { $0.cancelLoading() }; loadingAssets = []
        outgoingPlayer.pause(); incomingPlayer.pause()
        outgoingPlayer.replaceCurrentItem(with: nil)
        incomingPlayer.replaceCurrentItem(with: nil)
        outgoingPlayer.volume = 1; incomingPlayer.volume = 1
        preparing = false; playing = false; progress = 0
        self.message = message
    }

    func start(owner: PlayerManager, current: Song, next: Song, seconds: Double,
               curve: PlayerManager.FadeCurve, outgoingCue: Double?, incomingCue: Double?) {
        stop()
        guard seconds.isFinite, (2...12).contains(seconds),
              outgoingCue.map({ $0.isFinite }) ?? true,
              incomingCue.map({ $0.isFinite }) ?? true,
              owner.currentSong?.id == current.id, owner.nextSong?.id == next.id,
              !owner.isLoading, !owner.isSwitchingVideo, !owner.isAddonSwitching,
              owner.addonSourceInfo == nil else {
            message = "目前無法試聽這組歌曲。"
            return
        }
        // Prevent ordinary playback from sounding over the audition. It remains
        // paused afterward; the listener explicitly resumes it.
        owner.pause()
        let initialSleepDeadline = owner.sleepDeadline
        let token = generation
        preparing = true
        watchdog = Task { [weak self] in
            try? await Task.sleep(nanoseconds: 15_000_000_000)
            guard !Task.isCancelled, let self, self.generation == token, self.preparing else { return }
            self.stop(message: "試聽載入逾時，請檢查網路或稍後重試。")
        }
        work = Task { [weak self, weak owner] in
            guard let self, let owner else { return }
            do {
                async let firstURL = owner.audioURL(for: current)
                async let secondURL = owner.audioURL(for: next)
                let (urlA, urlB) = try await (firstURL, secondURL)
                try Task.checkCancellation()
                guard self.generation == token else { return }
                let assetA = AVURLAsset(url: urlA)
                let assetB = AVURLAsset(url: urlB)
                self.loadingAssets = [assetA, assetB]
                async let timeA = assetA.load(.duration)
                async let timeB = assetB.load(.duration)
                let (loadedA, loadedB) = try await (timeA, timeB)
                let durationA = loadedA.seconds, durationB = loadedB.seconds
                try Task.checkCancellation()
                guard self.generation == token, durationA.isFinite, durationB.isFinite,
                      durationA > 0.25, durationB > 0.25 else { throw PreviewError.unavailable }
                let outgoingStart = outgoingCue.map {
                    min(max(0, durationA - 0.25), durationA - min(12, durationA) + min(12, durationA) * min(1, max(0, $0)))
                } ?? max(0, durationA - seconds)
                let incomingStart = incomingCue.map {
                    min(max(0, durationB - 0.25), min(12, durationB) * min(1, max(0, $0)))
                } ?? 0
                let fadeLength = min(min(seconds, durationA - outgoingStart), durationB - incomingStart)
                guard fadeLength > 0.1 else { throw PreviewError.unavailable }
                self.outgoingPlayer.replaceCurrentItem(with: AVPlayerItem(asset: assetA))
                self.incomingPlayer.replaceCurrentItem(with: AVPlayerItem(asset: assetB))
                async let seekA = Self.seek(self.outgoingPlayer, seconds: outgoingStart)
                async let seekB = Self.seek(self.incomingPlayer, seconds: incomingStart)
                let (firstReady, secondReady) = await (seekA, seekB)
                try Task.checkCancellation()
                if let deadline = initialSleepDeadline, deadline <= Date() { throw PreviewError.timer }
                if let deadline = owner.sleepDeadline, deadline <= Date() { throw PreviewError.timer }
                guard self.generation == token, firstReady, secondReady,
                      owner.currentSong?.id == current.id, owner.nextSong?.id == next.id,
                      !owner.isPlaying else { throw PreviewError.unavailable }
                self.watchdog?.cancel(); self.watchdog = nil
                self.loadingAssets = []
                self.preparing = false; self.playing = true
                self.outgoingPlayer.volume = 0; self.incomingPlayer.volume = 0
                self.outgoingPlayer.play(); self.incomingPlayer.play()
                let deadline = Date().addingTimeInterval(3)
                while self.outgoingPlayer.timeControlStatus != .playing || self.incomingPlayer.timeControlStatus != .playing {
                    try Task.checkCancellation()
                    guard self.generation == token, !owner.isPlaying,
                          owner.currentSong?.id == current.id, owner.nextSong?.id == next.id,
                          Date() < deadline else { throw PreviewError.buffering }
                    try await Task.sleep(nanoseconds: 50_000_000)
                }
                let started = self.outgoingPlayer.currentTime().seconds
                let incomingStarted = self.incomingPlayer.currentTime().seconds
                guard started.isFinite, incomingStarted.isFinite else { throw PreviewError.unavailable }
                // Starting two network players is not simultaneous; shorten the
                // audition to the audio that remains after both start buffering.
                let actualFadeLength = min(fadeLength, min(durationA - started, durationB - incomingStarted))
                guard actualFadeLength > 0.1 else { throw PreviewError.buffering }
                while true {
                    try Task.checkCancellation()
                    guard self.generation == token, !owner.isPlaying,
                          owner.currentSong?.id == current.id, owner.nextSong?.id == next.id,
                          self.outgoingPlayer.timeControlStatus == .playing,
                          self.incomingPlayer.timeControlStatus == .playing else { throw PreviewError.buffering }
                    if let deadline = initialSleepDeadline, deadline <= Date() { throw PreviewError.timer }
                    if let deadline = owner.sleepDeadline, deadline <= Date() { throw PreviewError.timer }
                    let elapsed = self.outgoingPlayer.currentTime().seconds - started
                    guard elapsed.isFinite else { throw PreviewError.unavailable }
                    let value = min(1, max(0, elapsed / actualFadeLength))
                    self.progress = value
                    if curve == .smooth {
                        self.outgoingPlayer.volume = Float(cos(value * .pi / 2))
                        self.incomingPlayer.volume = Float(sin(value * .pi / 2))
                    } else {
                        self.outgoingPlayer.volume = Float(1 - value)
                        self.incomingPlayer.volume = Float(value)
                    }
                    if value >= 1 { self.stop(message: "試聽完成；原播放仍暫停。"); return }
                    try await Task.sleep(nanoseconds: 50_000_000)
                }
            } catch {
                guard self.generation == token, !Task.isCancelled else { return }
                self.stop(message: error.localizedDescription)
            }
        }
    }

    private static func seek(_ player: AVPlayer, seconds: Double) async -> Bool {
        await withCheckedContinuation { continuation in
            player.seek(to: CMTime(seconds: seconds, preferredTimescale: 600),
                        toleranceBefore: .zero, toleranceAfter: .zero) { completed in
                continuation.resume(returning: completed)
            }
        }
    }

    private enum PreviewError: LocalizedError {
        case unavailable, buffering, timer
        var errorDescription: String? {
            switch self {
            case .unavailable: return "無法取得或定位兩首歌的音訊，請稍後重試。"
            case .buffering: return "試聽因緩衝、切歌或恢復播放而停止。"
            case .timer: return "睡眠定時器到期，試聽已停止。"
            }
        }
    }
}
