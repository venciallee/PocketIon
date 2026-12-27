import AVFoundation
import AntigravityData
import Foundation
import os

/// The Watch's voice for `WatchSpokenStatus`. Music goes quieter while it talks. It takes and gives back the sound away from
/// the main thread, because that can take a while.
actor WatchStatusSpeaker {
    private static let logger = Logger(subsystem: "com.thousandtimes.pocketion", category: "WatchSpokenStatus")

    private lazy var synthesizer = AVSpeechSynthesizer()
    private let ending = SpeechEnding()
    /// The recorder uses the same sound session. It is given back only while it is ours.
    private var hasSound = false

    /// The latest news counts, so it takes the place of what is still being said.
    func say(_ words: String, in language: AppLanguage) {
        if synthesizer.delegate == nil {
            ending.onEnd = { [weak self] in Task { await self?.giveSoundBack() } }
            synthesizer.delegate = ending
        }
        if synthesizer.isSpeaking { synthesizer.stopSpeaking(at: .immediate) }
        do {
            let session = AVAudioSession.sharedInstance()
            try session.setCategory(.playback, mode: .default, options: .duckOthers)
            try session.setActive(true)
        } catch {
            // A call has the sound. The page and the wrist have said it already.
            Self.logger.info("Nothing was said: \(error.localizedDescription, privacy: .public)")
            return
        }
        hasSound = true
        let utterance = AVSpeechUtterance(string: words)
        utterance.voice = AVSpeechSynthesisVoice(language: language == .english ? "en-US" : "zh-CN")
        synthesizer.speak(utterance)
    }

    func stop() {
        guard hasSound else { return }
        synthesizer.stopSpeaking(at: .immediate)
        release()
    }

    private func giveSoundBack() {
        // Something newer is being said.
        guard hasSound, !synthesizer.isSpeaking else { return }
        release()
    }

    private func release() {
        hasSound = false
        do {
            try AVAudioSession.sharedInstance().setActive(false, options: .notifyOthersOnDeactivation)
        } catch {
            Self.logger.info("The audio session was not given back: \(error.localizedDescription, privacy: .public)")
        }
    }
}

private final class SpeechEnding: NSObject, AVSpeechSynthesizerDelegate, @unchecked Sendable {
    /// Set once, before the first word.
    var onEnd: @Sendable () -> Void = {}

    func speechSynthesizer(_ synthesizer: AVSpeechSynthesizer, didFinish utterance: AVSpeechUtterance) { onEnd() }
    func speechSynthesizer(_ synthesizer: AVSpeechSynthesizer, didCancel utterance: AVSpeechUtterance) { onEnd() }
}
