import AntigravityData
import Foundation
#if os(watchOS)
import WatchKit
#endif

// Short news out loud, only while the app is in front. The wrist has been tapped and the page shows it too, so nothing is
// lost when nothing is said.
extension WatchAppStore {
    func say(_ words: String?) {
        guard let words, speaksStatus, isSceneActive, !isVerificationMode else { return }
        // It would talk into the recording, or over VoiceOver, which reads the page itself.
        guard !voice.isSpeaking, !isVoiceOverOn else { return }
        let language = language
        thenSpeaker { await $0.say(words, in: language) }
    }

    @discardableResult
    func stopSayingStatus() -> Task<Void, Never> {
        thenSpeaker { await $0.stop() }
    }

    func speaksStatusChanged() {
        if !speaksStatus { stopSayingStatus() }
        // Samples leave the person's choice alone.
        if !isVerificationMode { UserDefaults.standard.set(speaksStatus, forKey: WatchSpokenStatus.defaultsKey) }
    }

    @discardableResult
    private func thenSpeaker(_ step: @escaping @Sendable (WatchStatusSpeaker) async -> Void) -> Task<Void, Never> {
        let work = Task { [speaker, speakerWork] in
            await speakerWork?.value
            await step(speaker)
        }
        speakerWork = work
        return work
    }

    private var isVoiceOverOn: Bool {
        #if os(watchOS)
        WKAccessibilityIsVoiceOverRunning()
        #else
        false
        #endif
    }
}
