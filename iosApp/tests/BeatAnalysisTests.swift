import Foundation

// Compile together with WaveformAnalyzer.swift on a macOS/Xcode host.
func check(_ condition: @autoclosure () -> Bool, _ message: String) {
    if !condition() { fputs("FAIL: \(message)\n", stderr); exit(1) }
}

let hop = 0.02
let duration = 120.0
let pulse = (0..<6000).map { $0 % 25 == 0 ? 0.8 : 0.05 }
guard let steady = TrackAnalysis.estimate(levels: pulse, frameSeconds: hop, duration: duration) else {
    fputs("FAIL: regular beat was rejected\n", stderr); exit(1)
}
check(abs(steady.bpm - 120) < 1, "120 BPM pulse")
if let beat = steady.firstBeat(atOrAfter: 30.1) {
    check(abs(beat - 30.5) < 0.05, "local beat near transition")
} else { fputs("FAIL: local beat missing\n", stderr); exit(1) }
check(TrackAnalysis.estimate(levels: [Double](repeating: 0, count: 6000), frameSeconds: hop, duration: duration) == nil, "silence must not produce BPM")
check(steady.firstBeat(atOrAfter: -1) == nil, "invalid anchor rejected")
print("Beat analysis checks passed")
