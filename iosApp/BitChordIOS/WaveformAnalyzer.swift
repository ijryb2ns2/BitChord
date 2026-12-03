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

/// Whole-track energy/onset analysis. This estimates rhythm and energy changes,
/// not semantic labels such as verse, chorus, vocals, or musical key.
struct TrackAnalysis {
    let bpm: Double
    let phaseSeconds: Double
    let confidence: Double
    let duration: Double
    let energyChanges: [Double]
    private let onsetEnvelope: [Double]
    private let frameSeconds: Double

    /// Align using onset information close to the actual transition, rather
    /// than extrapolating an early-song phase across the entire track.
    func firstBeat(atOrAfter anchor: Double) -> Double? {
        guard anchor.isFinite, anchor >= 0, anchor < duration, bpm.isFinite, bpm > 0 else { return nil }
        let period = 60 / bpm
        let from = max(0, anchor - 8)
        let to = min(duration, anchor + 8)
        let first = max(0, Int(from / frameSeconds))
        let last = min(onsetEnvelope.count, Int(to / frameSeconds))
        guard last - first >= Int(4 / frameSeconds) else { return nil }
        let window = onsetEnvelope[first..<last]
        let mean = window.reduce(0, +) / Double(window.count)
        guard mean > 0.0005 else { return nil }
        let phaseCount = max(1, Int((period / frameSeconds).rounded()))
        var bestScore = -Double.infinity, bestOffset = 0.0, scores = 0.0
        for candidate in 0..<phaseCount {
            let offset = Double(candidate) * frameSeconds
            var t = Double(first) * frameSeconds + offset
            var score = 0.0, count = 0
            while t < Double(last) * frameSeconds {
                let index = Int((t / frameSeconds).rounded())
                if index >= first && index < last { score += onsetEnvelope[index]; count += 1 }
                t += period
            }
            let average = count > 0 ? score / Double(count) : 0
            scores += average
            if average > bestScore { bestScore = average; bestOffset = offset }
        }
        // A flat local onset pattern provides no reliable phase.
        guard bestScore > max(0.0005, scores / Double(phaseCount) * 1.15) else { return nil }
        let origin = Double(first) * frameSeconds + bestOffset
        let beat = origin + ceil((anchor - origin) / period) * period
        return beat >= 0 && beat < duration ? beat : nil
    }

    static func analyze(url: URL) async throws -> TrackAnalysis? {
        let asset = AVURLAsset(url: url)
        let duration = try await asset.load(.duration).seconds
        // Bound battery, memory, and traffic; incomplete reads are never called full analysis.
        guard duration.isFinite, duration >= 15, duration <= 600,
              let track = try await asset.loadTracks(withMediaType: .audio).first else { return nil }
        let rate = 22050
        let hop = 441 // 20 ms
        let reader = try AVAssetReader(asset: asset)
        let output = AVAssetReaderTrackOutput(track: track, outputSettings: [
            AVFormatIDKey: kAudioFormatLinearPCM,
            AVSampleRateKey: rate,
            AVNumberOfChannelsKey: 1,
            AVLinearPCMBitDepthKey: 16,
            AVLinearPCMIsFloatKey: false,
            AVLinearPCMIsBigEndianKey: false,
            AVLinearPCMIsNonInterleaved: false
        ])
        output.alwaysCopiesSampleData = false
        guard reader.canAdd(output) else { return nil }
        reader.add(output)
        guard reader.startReading() else { return nil }
        var levels: [Double] = []
        levels.reserveCapacity(Int(duration * 50) + 1)
        var sum = 0.0, samples = 0, totalSamples = 0
        while let buffer = output.copyNextSampleBuffer() {
            if Task.isCancelled { reader.cancelReading(); throw CancellationError() }
            guard let block = CMSampleBufferGetDataBuffer(buffer) else { continue }
            let bytes = CMBlockBufferGetDataLength(block)
            guard bytes > 1 else { continue }
            var pcm = [Int16](repeating: 0, count: bytes / MemoryLayout<Int16>.size)
            let copied = pcm.withUnsafeMutableBytes { bytes in
                CMBlockBufferCopyDataBytes(block, atOffset: 0, dataLength: bytes.count, destination: bytes.baseAddress!)
            }
            guard copied == kCMBlockBufferNoErr else { reader.cancelReading(); return nil }
            for sample in pcm {
                let x = Double(sample) / 32768
                sum += x * x
                samples += 1
                totalSamples += 1
                if samples == hop {
                    levels.append(sqrt(sum / Double(samples)))
                    sum = 0; samples = 0
                }
            }
            CMSampleBufferInvalidate(buffer)
        }
        guard reader.status == .completed, Double(totalSamples) / Double(rate) >= duration * 0.95,
              levels.count >= 750 else { return nil }
        return estimate(levels: levels, frameSeconds: Double(hop) / Double(rate), duration: duration)
    }

    static func estimate(levels: [Double], frameSeconds: Double, duration: Double) -> TrackAnalysis? {
        guard frameSeconds > 0, levels.count >= 100 else { return nil }
        var onset = [Double](repeating: 0, count: levels.count)
        for i in 1..<levels.count { onset[i] = max(0, levels[i] - levels[i - 1]) }
        let mean = onset.reduce(0, +) / Double(onset.count)
        guard mean > 0.0005 else { return nil }
        let minLag = max(2, Int((60 / 180 / frameSeconds).rounded(.up)))
        let maxLag = min(onset.count / 3, Int((60 / 75 / frameSeconds).rounded(.down)))
        guard minLag <= maxLag else { return nil }
        func correlation(_ lag: Int) -> Double {
            var dot = 0.0, left = 0.0, right = 0.0
            for i in lag..<onset.count {
                let a = onset[i] - mean, b = onset[i - lag] - mean
                dot += a * b; left += a * a; right += b * b
            }
            let d = sqrt(left * right)
            return d > 0 ? dot / d : 0
        }
        let bestLag = (minLag...maxLag).max { correlation($0) < correlation($1) }!
        let confidence = correlation(bestLag)
        guard confidence >= 0.2 else { return nil }
        var adjustment = 0.0
        if bestLag > minLag, bestLag < maxLag {
            let a = correlation(bestLag - 1), b = confidence, c = correlation(bestLag + 1)
            let d = a - 2 * b + c
            if abs(d) > 0.00001 { adjustment = min(0.5, max(-0.5, 0.5 * (a - c) / d)) }
        }
        let period = (Double(bestLag) + adjustment) * frameSeconds
        guard period.isFinite, period > 0 else { return nil }
        // Estimate phase within the first minute to limit drift from tempo changes.
        let phaseFrames = min(onset.count, Int(60 / frameSeconds))
        var phase = 0.0, bestScore = -Double.infinity
        for i in 0..<bestLag {
            var score = 0.0, t = Double(i) * frameSeconds
            while t < Double(phaseFrames) * frameSeconds {
                score += onset[min(phaseFrames - 1, Int((t / frameSeconds).rounded()))]
                t += period
            }
            if score > bestScore { bestScore = score; phase = Double(i) * frameSeconds }
        }
        // Compare neighbouring 4-second energy blocks. These are candidate
        // changes, not proof of phrase or verse boundaries.
        let blockSize = max(1, Int(4 / frameSeconds))
        var blocks: [Double] = []
        var start = 0
        while start + blockSize <= levels.count {
            blocks.append(levels[start..<(start + blockSize)].reduce(0, +) / Double(blockSize))
            start += blockSize
        }
        var changes: [Double] = []
        if blocks.count >= 2 {
            for i in 1..<blocks.count {
                let scale = max(max(blocks[i], blocks[i - 1]), 0.001)
                if abs(blocks[i] - blocks[i - 1]) / scale >= 0.3 {
                    changes.append(Double(i * blockSize) * frameSeconds)
                }
            }
        }
        return TrackAnalysis(bpm: 60 / period, phaseSeconds: phase,
                             confidence: confidence, duration: duration, energyChanges: changes,
                             onsetEnvelope: onset, frameSeconds: frameSeconds)
    }
}
