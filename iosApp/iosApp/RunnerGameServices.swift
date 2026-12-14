import AVFoundation
import Shared
import UIKit

final class RunnerGameServices: NSObject, IosGameServices {
    func supportsFilament() -> Bool {
        #if targetEnvironment(simulator)
        false
        #else
        true
        #endif
    }

    func createViewport(game: RunnerGame, onReady: @escaping () -> Void, onError: @escaping (String) -> Void) -> UIView {
        RunnerFilamentView(game: game, onReady: onReady, onError: onError)
    }

    func createAudio(game: RunnerGame) -> IosGameAudio {
        RunnerIOSAudio(game: game)
    }
}

private final class RunnerIOSAudio: NSObject, IosGameAudio, RunnerAudioTarget {
    private let timeline: RunnerAudio
    private var effects: [String: AVAudioPlayer] = [:]
    private var musicPlayer: AVAudioPlayer?
    private var musicName: String?

    init(game: RunnerGame) {
        timeline = RunnerAudio(game: game)
        super.init()
        try? AVAudioSession.sharedInstance().setCategory(.playback, options: .mixWithOthers)
        NotificationCenter.default.addObserver(
            self, selector: #selector(stopPlayback),
            name: UIApplication.willResignActiveNotification, object: nil
        )
        NotificationCenter.default.addObserver(
            self, selector: #selector(handleInterruption(_:)),
            name: AVAudioSession.interruptionNotification, object: nil
        )
    }

    func update() {
        guard UIApplication.shared.applicationState == .active else { return }
        timeline.update(target: self)
    }

    func close() {
        NotificationCenter.default.removeObserver(self)
        stopPlayback()
        effects.removeAll()
    }

    func effect(name: String, volume: Float) {
        guard let player = effects[name] ?? load(name) else { return }
        effects[name] = player
        player.currentTime = 0
        player.volume = volume
        player.play()
    }

    func music(name: String?) {
        if name == musicName && musicPlayer?.isPlaying == true { return }
        if name == nil && musicName == nil { return }
        musicPlayer?.stop()
        musicPlayer = nil
        musicName = nil
        guard let name, let player = load(name) else { return }
        player.volume = 0.28
        player.numberOfLoops = -1
        if player.play() {
            musicPlayer = player
            musicName = name
        }
    }

    func collisionFeedback() {
        UIImpactFeedbackGenerator(style: .rigid).impactOccurred()
    }

    @objc private func handleInterruption(_ notification: Notification) {
        if notification.userInfo?[AVAudioSessionInterruptionTypeKey] as? UInt
            == AVAudioSession.InterruptionType.began.rawValue {
            stopPlayback()
        }
    }

    @objc private func stopPlayback() {
        musicPlayer?.stop()
        musicPlayer = nil
        musicName = nil
        for player in effects.values { player.stop() }
    }

    private func load(_ name: String) -> AVAudioPlayer? {
        let fileExtension = ["coin", "click", "heartbeat"].contains(name) ? "wav" : "m4a"
        guard let url = Bundle.main.url(
            forResource: name, withExtension: fileExtension, subdirectory: "ShadowAssets/audio"
        ) else { return nil }
        let player = try? AVAudioPlayer(contentsOf: url)
        player?.prepareToPlay()
        return player
    }
}
