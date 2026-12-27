import Foundation
import AntigravityData
#if canImport(os)
import os
#endif
#if canImport(Speech) && os(iOS)
import Speech
import UIKit
#endif

/// Writes down what was said to the Apple Watch, for `WatchConnectivityBridge`: packed sound in a message, raw 16 kHz sound
/// from an older Watch, or a file.
///
/// watchOS does not expose `Speech.framework` (`SFSpeechRecognizer` / `SpeechAnalyzer`), so
/// delegating transcription to the paired iPhone gives Apple Watch full custom launch-to-listen
/// UI, real-time waveforms, and zero-cost Apple native bilingual (`zh-CN` <-> `en-US`) recognition.
public actor WatchVoiceTranscriptionService {
    public static let shared = WatchVoiceTranscriptionService()

    private static let preferredLanguageDefaultsKey = "antigravity.voice.dictationLanguage"
    private static let lastDetectedLocaleDefaultsKey = "antigravity.voice.lastDetectedLocale"

    /// A recording has at most 30 s. The Watch waits longer than this.
    private static let longestRecognition: TimeInterval = 40

    #if canImport(os)
    private nonisolated static let logger = Logger(subsystem: "com.thousandtimes.pocketion", category: "WatchVoice")
    #endif

    private init() {}

    private nonisolated static func nothing(_ sessionId: String, _ failure: WatchVoiceFailure) -> WatchVoiceTranscriptResponse {
        // Older Watch apps show the message, newer ones have their own words.
        WatchVoiceTranscriptResponse(
            sessionId: sessionId, committedText: "", errorMessage: failure.words(.english), failure: failure
        )
    }

    /// Writes down what came along with a message.
    public func transcribe(_ request: WatchVoiceAudioRequest) async -> WatchVoiceTranscriptResponse {
        guard !request.pcm16MonoData.isEmpty else { return Self.nothing(request.sessionId, .notUnderstood) }

        let isPacked = request.format == .aac
        let sound = isPacked
            ? request.pcm16MonoData
            : Self.wrapPCM16MonoAsWAV(pcmData: request.pcm16MonoData, sampleRate: max(8_000, request.sampleRate))
        let tempURL = FileManager.default.temporaryDirectory
            .appendingPathComponent("pocketion-watch-\(UUID().uuidString).\(isPacked ? "m4a" : "wav")")
        do {
            try sound.write(to: tempURL, options: .atomic)
        } catch {
            Self.logger.error("A recording could not be written: \(error.localizedDescription, privacy: .public)")
            return Self.nothing(request.sessionId, .other)
        }
        defer {
            try? FileManager.default.removeItem(at: tempURL)
        }

        return await transcribeAudioFile(
            at: tempURL,
            sessionId: request.sessionId,
            localeHint: request.localeHint,
            purpose: request.purpose
        )
    }

    /// Transcribes a staged audio file (`.wav` / `.caf` / `.m4a`) received via `WCSession.transferFile`.
    public func transcribeAudioFile(
        at fileURL: URL,
        sessionId: String,
        localeHint: String?,
        purpose: WatchVoiceCapturePurpose
    ) async -> WatchVoiceTranscriptResponse {
        #if canImport(Speech) && os(iOS)
        guard await isAllowedToListen() else { return Self.nothing(sessionId, .speechOff) }

        let locales = Self.resolveCandidateLocales(localeHint: localeHint, purpose: purpose)
        var failure: WatchVoiceFailure?

        for localeId in locales {
            guard let recognizer = SFSpeechRecognizer(locale: Locale(identifier: localeId)) else { continue }
            guard recognizer.isAvailable else {
                // Without a network only languages that are on the iPhone work.
                failure = failure ?? .noNetwork
                continue
            }
            let outcome = await Self.recognizeFile(at: fileURL, using: recognizer)
            let cleaned = outcome.transcript.trimmingCharacters(in: .whitespacesAndNewlines)
            if !cleaned.isEmpty {
                let intent: WatchVoiceApprovalIntent = (purpose == .approvalConfirmation)
                    ? WatchVoiceApprovalParser.parseIntent(from: cleaned)
                    : .none
                if purpose == .approvalConfirmation && intent == .none && locales.count > 1 {
                    // Try alternate bilingual recognizer (e.g. zh-CN <-> en-US) before giving up on intent.
                    failure = .notUnderstood
                    continue
                }
                return WatchVoiceTranscriptResponse(
                    sessionId: sessionId,
                    committedText: cleaned,
                    partialText: "",
                    isFinal: true,
                    detectedApprovalIntent: intent,
                    errorMessage: nil
                )
            }
            // The first language is the one that was most likely spoken.
            failure = failure ?? outcome.failure
        }

        return Self.nothing(sessionId, failure ?? .other)
        #else
        return Self.nothing(sessionId, .other)
        #endif
    }

    /// Encodes 16-bit signed little-endian mono PCM into a standard 44-byte RIFF/WAVE container.
    public nonisolated static func wrapPCM16MonoAsWAV(pcmData: Data, sampleRate: Int) -> Data {
        let numChannels: UInt16 = 1
        let bitsPerSample: UInt16 = 16
        let byteRate = UInt32(sampleRate) * UInt32(numChannels) * UInt32(bitsPerSample / 8)
        let blockAlign = numChannels * (bitsPerSample / 8)
        let dataSize = UInt32(pcmData.count)
        let chunkSize = 36 + dataSize

        var wav = Data(capacity: 44 + pcmData.count)
        wav.append(contentsOf: [0x52, 0x49, 0x46, 0x46]) // "RIFF"
        wav.appendLittleEndian(chunkSize)
        wav.append(contentsOf: [0x57, 0x41, 0x56, 0x45]) // "WAVE"
        wav.append(contentsOf: [0x66, 0x6D, 0x74, 0x20]) // "fmt "
        wav.appendLittleEndian(UInt32(16))               // Subchunk1Size (PCM)
        wav.appendLittleEndian(UInt16(1))                // AudioFormat (PCM)
        wav.appendLittleEndian(numChannels)
        wav.appendLittleEndian(UInt32(sampleRate))
        wav.appendLittleEndian(byteRate)
        wav.appendLittleEndian(blockAlign)
        wav.appendLittleEndian(bitsPerSample)
        wav.append(contentsOf: [0x64, 0x61, 0x74, 0x61]) // "data"
        wav.appendLittleEndian(dataSize)
        wav.append(pcmData)
        return wav
    }

    #if canImport(Speech) && os(iOS)
    private var asksWhenOpened: Task<Void, Never>?

    /// iOS asks only in the app itself. So when nobody was asked yet, it asks as soon as the app is open.
    private func isAllowedToListen() async -> Bool {
        switch SFSpeechRecognizer.authorizationStatus() {
        case .authorized: return true
        case .notDetermined: break
        default: return false
        }
        if await UIApplication.shared.applicationState == .active { return await Self.askToListen() }
        if asksWhenOpened == nil {
            asksWhenOpened = Task {
                for await _ in NotificationCenter.default.notifications(named: UIApplication.didBecomeActiveNotification).map({ _ in }) {
                    _ = await Self.askToListen()
                    return
                }
            }
        }
        return false
    }

    private nonisolated static func askToListen() async -> Bool {
        await withCheckedContinuation { continuation in
            SFSpeechRecognizer.requestAuthorization { continuation.resume(returning: $0 == .authorized) }
        }
    }

    private nonisolated static func resolveCandidateLocales(
        localeHint: String?,
        purpose: WatchVoiceCapturePurpose
    ) -> [String] {
        var candidates: [String] = []
        if let hint = localeHint?.trimmingCharacters(in: .whitespacesAndNewlines), !hint.isEmpty {
            candidates.append(contentsOf: VoiceLocaleResolver.normalizeSpeechLocaleTags(hint))
        }
        if let saved = UserDefaults.standard.string(forKey: preferredLanguageDefaultsKey),
           saved != VoiceDictationLanguage.auto.rawValue {
            candidates.append(contentsOf: VoiceLocaleResolver.normalizeSpeechLocaleTags(saved))
        }
        if let last = UserDefaults.standard.string(forKey: lastDetectedLocaleDefaultsKey), !last.isEmpty {
            candidates.append(contentsOf: VoiceLocaleResolver.normalizeSpeechLocaleTags(last))
        }
        for preferred in Locale.preferredLanguages.prefix(3) {
            candidates.append(contentsOf: VoiceLocaleResolver.normalizeSpeechLocaleTags(preferred))
        }
        if purpose == .approvalConfirmation {
            candidates.append("en-US")
            candidates.append("zh-CN")
        } else {
            candidates.append("en-US")
            candidates.append("zh-CN")
        }

        let supported = Set(SFSpeechRecognizer.supportedLocales().map(\.identifier))
        var seen = Set<String>()
        var resolved: [String] = []
        for tag in candidates {
            if let matched = supported.first(where: { $0.caseInsensitiveCompare(tag) == .orderedSame }),
               seen.insert(matched).inserted {
                resolved.append(matched)
            }
        }
        if resolved.isEmpty, let fallback = SFSpeechRecognizer()?.locale.identifier {
            resolved.append(fallback)
        }
        return Array(resolved.prefix(2))
    }

    private struct RecognitionOutcome: Sendable {
        let transcript: String
        var failure: WatchVoiceFailure = .notUnderstood
    }

    private nonisolated static func recognizeFile(
        at url: URL,
        using recognizer: SFSpeechRecognizer
    ) async -> RecognitionOutcome {
        await withCheckedContinuation { continuation in
            let request = SFSpeechURLRecognitionRequest(url: url)
            request.shouldReportPartialResults = false
            request.addsPunctuation = true

            final class ResumeGuard: @unchecked Sendable {
                private let lock = NSLock()
                private var isFinished = false
                private var taskBox: SFSpeechRecognitionTask?
                private let continuation: CheckedContinuation<RecognitionOutcome, Never>

                init(_ continuation: CheckedContinuation<RecognitionOutcome, Never>) {
                    self.continuation = continuation
                }

                func attach(_ task: SFSpeechRecognitionTask) {
                    lock.lock()
                    self.taskBox = task
                    lock.unlock()
                }

                func finish(_ outcome: RecognitionOutcome) {
                    lock.lock()
                    if isFinished {
                        lock.unlock()
                        return
                    }
                    isFinished = true
                    let taskToCancel = self.taskBox
                    self.taskBox = nil
                    lock.unlock()
                    taskToCancel?.cancel()
                    continuation.resume(returning: outcome)
                }
            }

            let guardBox = ResumeGuard(continuation)
            let recognitionTask = recognizer.recognitionTask(with: request) { result, error in
                if let result {
                    let text = result.bestTranscription.formattedString
                    if result.isFinal {
                        guardBox.finish(RecognitionOutcome(transcript: text))
                    }
                } else if let error {
                    let problem = error as NSError
                    logger.info("Recognition ended: \(problem.domain, privacy: .public) \(problem.code, privacy: .public)")
                    let failure = WatchVoiceFailure(speechErrorDomain: problem.domain, code: problem.code)
                    guardBox.finish(RecognitionOutcome(transcript: "", failure: failure))
                }
            }
            guardBox.attach(recognitionTask)

            DispatchQueue.global(qos: .userInitiated).asyncAfter(deadline: .now() + longestRecognition) {
                guardBox.finish(RecognitionOutcome(transcript: "", failure: .other))
            }
        }
    }
    #endif
}

private extension Data {
    mutating func appendLittleEndian<T: FixedWidthInteger>(_ value: T) {
        var le = value.littleEndian
        Swift.withUnsafeBytes(of: &le) { bytes in
            append(contentsOf: bytes)
        }
    }
}
