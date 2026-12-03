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
