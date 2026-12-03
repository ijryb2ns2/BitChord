import AVFoundation
import AudioToolbox
import CoreMedia
import Foundation

/// Decodes a short audio segment into normalized peak bars, without writing
/// audio to disk. Some remote or protected assets cannot be read by AVAssetReader.
enum WaveformAnalyzer {
    enum AnalysisError: LocalizedError {
        case noAudio, invalidDuration, readFailed
        var errorDescription: String? {
            switch self {
            case .noAudio: return "No readable audio track."
            case .invalidDuration: return "The audio duration is unavailable."
            case .readFailed: return "This stream cannot be decoded for waveform display."
            }
        }
    }

    static func analyze(url: URL, tail: Bool) async throws -> [Float] {
        let asset = AVURLAsset(url: url)
        let tracks = try await asset.loadTracks(withMediaType: .audio)
        guard let track = tracks.first else { throw AnalysisError.noAudio }
        let duration = try await asset.load(.duration).seconds
        guard duration.isFinite, duration > 0 else { throw AnalysisError.invalidDuration }
        try Task.checkCancellation()

        let length = min(12.0, duration)
        let start = tail ? max(0, duration - length) : 0
        let reader = try AVAssetReader(asset: asset)
        reader.timeRange = CMTimeRange(start: CMTime(seconds: start, preferredTimescale: 600),
                                       duration: CMTime(seconds: length, preferredTimescale: 600))
        let sampleRate = 22050.0
        let output = AVAssetReaderTrackOutput(track: track, outputSettings: [
            AVFormatIDKey: kAudioFormatLinearPCM,
            AVSampleRateKey: sampleRate,
            AVNumberOfChannelsKey: 1,
            AVLinearPCMBitDepthKey: 16,
            AVLinearPCMIsFloatKey: false,
            AVLinearPCMIsBigEndianKey: false,
            AVLinearPCMIsNonInterleaved: false
        ])
        output.alwaysCopiesSampleData = false
        guard reader.canAdd(output) else { throw AnalysisError.readFailed }
        reader.add(output)
        guard reader.startReading() else { throw AnalysisError.readFailed }

        let count = 120
        let samplesExpected = max(1, Int(length * sampleRate))
        var peaks = [Float](repeating: 0, count: count)
        var sampleIndex = 0
        while let sample = output.copyNextSampleBuffer() {
            if Task.isCancelled { reader.cancelReading(); throw CancellationError() }
            guard let block = CMSampleBufferGetDataBuffer(sample) else { continue }
            let bytes = CMBlockBufferGetDataLength(block)
            guard bytes > 1 else { continue }
            var pcm = [Int16](repeating: 0, count: bytes / MemoryLayout<Int16>.size)
            let result = pcm.withUnsafeMutableBytes { buffer in
                CMBlockBufferCopyDataBytes(block, atOffset: 0, dataLength: buffer.count, destination: buffer.baseAddress!)
            }
            guard result == kCMBlockBufferNoErr else { throw AnalysisError.readFailed }
            for value in pcm {
                let bin = min(count - 1, sampleIndex * count / samplesExpected)
                peaks[bin] = max(peaks[bin], min(1, Float(abs(Int(value))) / 32768))
                sampleIndex += 1
            }
            CMSampleBufferInvalidate(sample)
        }
        guard reader.status == .completed, sampleIndex > 0 else { throw AnalysisError.readFailed }
        return peaks
    }
}

/// Coarse onset-period estimate from a 12-second amplitude envelope. It is
/// deliberately conservative: weak or irregular rhythms return nil. This is
/// not a downbeat detector and must not be presented as an exact beat grid.
struct BeatEstimate {
    let bpm: Double
    let phaseSeconds: Double
    let segmentStart: Double

    static func analyze(url: URL, tail: Bool) async throws -> BeatEstimate? {
        let asset = AVURLAsset(url: url)
        let duration = try await asset.load(.duration).seconds
        guard duration.isFinite, duration >= 8 else { return nil }
        let peaks = try await WaveformAnalyzer.analyze(url: url, tail: tail)
        let interval = min(12, duration) / Double(peaks.count)
        var onset = [Double](repeating: 0, count: peaks.count)
        for i in 1..<peaks.count {
            onset[i] = max(0, Double(peaks[i] - peaks[i - 1]))
        }
        let mean = onset.reduce(0, +) / Double(onset.count)
        guard mean > 0.005 else { return nil }
        let minLag = max(2, Int((60.0 / 180.0 / interval).rounded(.up)))
        let maxLag = min(onset.count / 3, Int((60.0 / 75.0 / interval).rounded(.down)))
        guard minLag <= maxLag else { return nil }
        func correlation(_ lag: Int) -> Double {
            var dot = 0.0, left = 0.0, right = 0.0
            for i in lag..<onset.count {
                let a = onset[i] - mean, b = onset[i - lag] - mean
                dot += a * b; left += a * a; right += b * b
            }
            let denominator = sqrt(left * right)
            return denominator > 0 ? dot / denominator : 0
        }
        let best = (minLag...maxLag).max { correlation($0) < correlation($1) }!
        let confidence = correlation(best)
        guard confidence > 0.35 else { return nil }
        var offset = 0.0
        if best > minLag, best < maxLag {
            let a = correlation(best - 1), b = confidence, c = correlation(best + 1)
            let denominator = a - 2 * b + c
            if abs(denominator) > 0.0001 { offset = min(0.5, max(-0.5, 0.5 * (a - c) / denominator)) }
        }
        let period = (Double(best) + offset) * interval
        guard period > 0 else { return nil }
        // Choose a phase by summing onset strength at repeated beat intervals.
        var bestPhase = 0.0, bestScore = -Double.infinity
        for i in 0..<best {
            let phase = Double(i) * interval
            var score = 0.0, t = phase
            while t < Double(onset.count) * interval {
                let index = min(onset.count - 1, Int((t / interval).rounded()))
                score += onset[index]
                t += period
            }
            if score > bestScore { bestScore = score; bestPhase = phase }
        }
        return BeatEstimate(bpm: 60 / period, phaseSeconds: bestPhase,
                            segmentStart: tail ? max(0, duration - min(12, duration)) : 0)
    }
}
