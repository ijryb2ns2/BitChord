import SwiftUI
import AVFoundation

@main
struct BitChordApp: App {
    @StateObject private var player = PlayerManager()

    init() {
        // Background playback: the audio session must be `.playback`
        // before the first AVPlayerItem plays, otherwise iOS pauses
        // audio as soon as the app leaves the foreground.
        do {
            try AVAudioSession.sharedInstance().setCategory(.playback, mode: .default)
            try AVAudioSession.sharedInstance().setActive(true)
        } catch {
            print("AVAudioSession error: \(error)")
        }
    }

    var body: some Scene {
        WindowGroup {
            ContentView()
                .environmentObject(player)
        }
    }
}
