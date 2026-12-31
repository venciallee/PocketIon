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
    public func transcribe(
        _ request: WatchVoiceAudioRequest,
        context: WatchVoiceLocalePlan.Context? = nil
    ) async -> WatchVoiceTranscriptResponse {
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
            purpose: request.purpose,
            context: context
        )
    }

    /// Transcribes a staged audio file (`.wav` / `.caf` / `.m4a`) received via `WCSession.transferFile`.
    public func transcribeAudioFile(
        at fileURL: URL,
        sessionId: String,
        localeHint: String?,
        purpose: WatchVoiceCapturePurpose,
        context: WatchVoiceLocalePlan.Context? = nil
    ) async -> WatchVoiceTranscriptResponse {
        #if canImport(Speech) && os(iOS)
        guard await isAllowedToListen() else { return Self.nothing(sessionId, .speechOff) }

        let resolvedContext = Self.effectiveContext(provided: context, localeHint: localeHint)
        let locales = Self.resolveCandidateLocales(context: resolvedContext)
        var failure: WatchVoiceFailure?
        var primaryResult: (candidate: VoiceTranscriptCandidate, outcome: RecognitionOutcome)?

        for (index, localeId) in locales.enumerated() {
            guard let recognizer = SFSpeechRecognizer(locale: Locale(identifier: localeId)) else { continue }
            guard recognizer.isAvailable else {
                // Without a network only languages that are on the iPhone work.
                failure = failure ?? .noNetwork
                continue
            }

            let outcome = await Self.recognizeFile(at: fileURL, using: recognizer)
            let cleaned = outcome.transcript.trimmingCharacters(in: .whitespacesAndNewlines)
            let candidate = VoiceTranscriptCandidate(
                localeTag: recognizer.locale.identifier,
                text: cleaned,
                averageConfidence: outcome.averageConfidence,
                hasPopulatedConfidence: outcome.hasPopulatedConfidence
            )

            if primaryResult == nil {
                primaryResult = (candidate, outcome)
                let alternateLocaleId = locales.dropFirst(index + 1).first { nextId in
                    SFSpeechRecognizer(locale: Locale(identifier: nextId))?.isAvailable == true
                }
                if let alternateLocaleId,
                   WatchVoiceLocalePlan.shouldProbeAlternate(
                       primary: candidate,
                       alternateLocaleTag: alternateLocaleId,
                       preference: resolvedContext.preference,
                       purpose: purpose,
                       speechDurationMs: outcome.speechDurationMs
                   ) {
                    if cleaned.isEmpty {
                        failure = failure ?? outcome.failure
                    } else if purpose == .approvalConfirmation {
                        failure = .notUnderstood
                    }
                    continue
                }

                if !cleaned.isEmpty {
                    let intent: WatchVoiceApprovalIntent = (purpose == .approvalConfirmation)
                        ? WatchVoiceApprovalParser.parseIntent(from: cleaned)
                        : .none
                    if purpose == .approvalConfirmation && intent == .none {
                        return Self.nothing(sessionId, .notUnderstood)
                    }
                    Self.rememberDetectedLocale(fromTranscript: cleaned, activeLocale: candidate.localeTag)
                    return WatchVoiceTranscriptResponse(
                        sessionId: sessionId,
                        committedText: cleaned,
                        partialText: "",
                        isFinal: true,
                        detectedApprovalIntent: intent,
                        errorMessage: nil
                    )
                }
                failure = failure ?? outcome.failure
            } else if let primary = primaryResult {
                if purpose == .approvalConfirmation {
                    let altIntent = cleaned.isEmpty ? .none : WatchVoiceApprovalParser.parseIntent(from: cleaned)
                    if altIntent != .none {
                        Self.rememberDetectedLocale(fromTranscript: cleaned, activeLocale: candidate.localeTag)
                        return WatchVoiceTranscriptResponse(
                            sessionId: sessionId,
                            committedText: cleaned,
                            partialText: "",
                            isFinal: true,
                            detectedApprovalIntent: altIntent,
                            errorMessage: nil
                        )
                    }
                    let primaryIntent = primary.candidate.text.isEmpty
                        ? .none
                        : WatchVoiceApprovalParser.parseIntent(from: primary.candidate.text)
                    if primaryIntent != .none {
                        return WatchVoiceTranscriptResponse(
                            sessionId: sessionId,
                            committedText: primary.candidate.text,
                            partialText: "",
                            isFinal: true,
                            detectedApprovalIntent: primaryIntent,
                            errorMessage: nil
                        )
                    }
                    failure = failure ?? outcome.failure
                    break
                }

                let winner = WatchVoiceLocalePlan.chooseWinner(primary: primary.candidate, alternate: candidate)
                let winnerText = winner.text.trimmingCharacters(in: .whitespacesAndNewlines)
                if !winnerText.isEmpty {
                    Self.rememberDetectedLocale(fromTranscript: winnerText, activeLocale: winner.localeTag)
                    return WatchVoiceTranscriptResponse(
                        sessionId: sessionId,
                        committedText: winnerText,
                        partialText: "",
                        isFinal: true,
                        detectedApprovalIntent: .none,
                        errorMessage: nil
                    )
                }
                failure = failure ?? outcome.failure
                break
            }
        }

        if let primary = primaryResult, !primary.candidate.text.isEmpty {
            let intent: WatchVoiceApprovalIntent = (purpose == .approvalConfirmation)
                ? WatchVoiceApprovalParser.parseIntent(from: primary.candidate.text)
                : .none
            if purpose != .approvalConfirmation || intent != .none {
                Self.rememberDetectedLocale(fromTranscript: primary.candidate.text, activeLocale: primary.candidate.localeTag)
                return WatchVoiceTranscriptResponse(
                    sessionId: sessionId,
                    committedText: primary.candidate.text,
                    partialText: "",
                    isFinal: true,
                    detectedApprovalIntent: intent,
                    errorMessage: nil
                )
            }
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

    private nonisolated static func effectiveContext(
        provided: WatchVoiceLocalePlan.Context?,
        localeHint: String?
    ) -> WatchVoiceLocalePlan.Context {
        if var context = provided {
            if context.watchLocaleHint == nil {
                context.watchLocaleHint = localeHint
            }
            return context
        }
        let savedPreference = VoiceDictationLanguage.fromTag(
            UserDefaults.standard.string(forKey: preferredLanguageDefaultsKey)
        )
        let lastDetected = UserDefaults.standard.string(forKey: lastDetectedLocaleDefaultsKey)
        let appLanguage: AppLanguage = SharedAppGroupLanguageStore.resolveIsChinese(explicitLanguageTag: nil)
            ? .zhHans
            : .english
        return WatchVoiceLocalePlan.Context(
            preference: savedPreference,
            appLanguage: appLanguage,
            systemPreferredLanguages: Locale.preferredLanguages,
            installedKeyboardLanguages: [],
            contextTextHint: nil,
            lastDetectedLocaleTag: lastDetected,
            watchLocaleHint: localeHint,
            fallbackLocaleTag: Locale.current.identifier
        )
    }

    private nonisolated static func resolveCandidateLocales(
        context: WatchVoiceLocalePlan.Context
    ) -> [String] {
        let supported = Set(SFSpeechRecognizer.supportedLocales().map(\.identifier))
        var resolved = WatchVoiceLocalePlan.resolveLocales(context: context, supportedLocaleTags: supported)
        if resolved.isEmpty, let fallback = SFSpeechRecognizer()?.locale.identifier {
            resolved.append(fallback)
        }
        return resolved
    }

    private nonisolated static func rememberDetectedLocale(fromTranscript text: String, activeLocale: String) {
        let remembered = WatchVoiceLocalePlan.rememberedLocale(fromTranscript: text, activeLocale: activeLocale)
        let trimmed = remembered.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmed.isEmpty else { return }
        UserDefaults.standard.set(trimmed, forKey: lastDetectedLocaleDefaultsKey)
    }

    private struct RecognitionOutcome: Sendable {
        let transcript: String
        var averageConfidence: Double = 0.0
        var hasPopulatedConfidence: Bool = false
        var speechDurationMs: Int = 0
        var failure: WatchVoiceFailure = .notUnderstood
    }

    private nonisolated static func recognizeFile(
        at url: URL,
        using recognizer: SFSpeechRecognizer
    ) async -> RecognitionOutcome {
        await withCheckedContinuation { continuation in
            let request = SFSpeechURLRecognitionRequest(url: url)
            request.shouldReportPartialResults = false
            request.taskHint = .dictation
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
                        let segments = result.bestTranscription.segments
                        let positiveConfidences = segments.map(\.confidence).filter { $0 > 0 }
                        let hasPopulatedConfidence = !positiveConfidences.isEmpty
                        let avgConfidence: Double = hasPopulatedConfidence
                            ? Double(positiveConfidences.reduce(0, +)) / Double(positiveConfidences.count)
                            : 0.0
                        let durationSeconds = segments.last.map { $0.timestamp + $0.duration } ?? 0
                        guardBox.finish(
                            RecognitionOutcome(
                                transcript: text,
                                averageConfidence: avgConfidence,
                                hasPopulatedConfidence: hasPopulatedConfidence,
                                speechDurationMs: Int(durationSeconds * 1000.0)
                            )
                        )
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
