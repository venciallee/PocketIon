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

    /// Context captured on the iPhone before transcribing Watch audio so bilingual locale selection
    /// matches `VoiceInputManager` (conversation language, app language, and installed keyboards).
    public struct TranscriptionContext: Sendable, Equatable {
        public var appLanguage: AppLanguage
        public var contextTextHint: String?
        public var installedKeyboardLanguages: [String]

        public init(
            appLanguage: AppLanguage = .english,
            contextTextHint: String? = nil,
            installedKeyboardLanguages: [String] = []
        ) {
            self.appLanguage = appLanguage
            self.contextTextHint = contextTextHint
            self.installedKeyboardLanguages = installedKeyboardLanguages
        }
    }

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
        context: TranscriptionContext = .init()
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
        context: TranscriptionContext = .init()
    ) async -> WatchVoiceTranscriptResponse {
        #if canImport(Speech) && os(iOS)
        guard await isAllowedToListen() else { return Self.nothing(sessionId, .speechOff) }

        let plan = Self.resolveCandidateLocales(localeHint: localeHint, purpose: purpose, context: context)
        let locales = plan.locales
        var failure: WatchVoiceFailure?
        var primaryBest: (candidate: VoiceTranscriptCandidate, intent: WatchVoiceApprovalIntent)?

        for (index, localeId) in locales.enumerated() {
            guard let recognizer = SFSpeechRecognizer(locale: Locale(identifier: localeId)) else { continue }
            guard recognizer.isAvailable else {
                // Without a network only languages that are on the iPhone work.
                failure = failure ?? .noNetwork
                continue
            }
            var outcome = await Self.recognizeFile(at: fileURL, using: recognizer, requiresOnDevice: false)
            if outcome.transcript.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty,
               outcome.failure != .speechOff,
               outcome.failure != .notUnderstood,
               recognizer.supportsOnDeviceRecognition {
                let onDevice = await Self.recognizeFile(at: fileURL, using: recognizer, requiresOnDevice: true)
                if !onDevice.transcript.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
                    outcome = onDevice
                }
            }
            let cleaned = outcome.transcript.trimmingCharacters(in: .whitespacesAndNewlines)
            if !cleaned.isEmpty {
                let candidate = VoiceTranscriptCandidate(
                    localeTag: localeId,
                    text: cleaned,
                    averageConfidence: outcome.averageConfidence,
                    hasPopulatedConfidence: outcome.hasPopulatedConfidence
                )
                let intent: WatchVoiceApprovalIntent = (purpose == .approvalConfirmation)
                    ? WatchVoiceApprovalParser.parseIntent(from: cleaned)
                    : .none

                if let earlier = primaryBest {
                    if purpose == .approvalConfirmation {
                        if intent != .none {
                            Self.rememberDetectedLocale(fromTranscript: cleaned, activeLocale: localeId)
                            return WatchVoiceTranscriptResponse(
                                sessionId: sessionId,
                                committedText: cleaned,
                                partialText: "",
                                isFinal: true,
                                detectedApprovalIntent: intent,
                                errorMessage: nil
                            )
                        }
                        failure = .notUnderstood
                        continue
                    }
                    let winner = VoiceLocaleResolver.chooseBetterAutoDetectTranscript(
                        primary: earlier.candidate,
                        alternate: candidate
                    )
                    let winnerText = winner.text.trimmingCharacters(in: .whitespacesAndNewlines)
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

                let nextLocale = (index + 1 < locales.count) ? locales[index + 1] : nil
                let shouldProbeApproval = (purpose == .approvalConfirmation && intent == .none && nextLocale != nil)
                let shouldProbeBilingual = (purpose != .approvalConfirmation)
                    && (plan.preference == .auto)
                    && (nextLocale != nil)
                    && VoiceLocaleResolver.shouldProbeAlternateLocale(
                        primary: candidate,
                        alternateLocaleTag: nextLocale,
                        activeSpeechDurationMs: 2_000,
                        isFinal: true
                    )
                if shouldProbeApproval || shouldProbeBilingual {
                    primaryBest = (candidate, intent)
                    if shouldProbeApproval { failure = .notUnderstood }
                    continue
                }

                Self.rememberDetectedLocale(fromTranscript: cleaned, activeLocale: localeId)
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

        if let earlier = primaryBest, purpose != .approvalConfirmation {
            let winnerText = earlier.candidate.text.trimmingCharacters(in: .whitespacesAndNewlines)
            if !winnerText.isEmpty {
                Self.rememberDetectedLocale(fromTranscript: winnerText, activeLocale: earlier.candidate.localeTag)
                return WatchVoiceTranscriptResponse(
                    sessionId: sessionId,
                    committedText: winnerText,
                    partialText: "",
                    isFinal: true,
                    detectedApprovalIntent: earlier.intent,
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

    private nonisolated static func resolveCandidateLocales(
        localeHint: String?,
        purpose: WatchVoiceCapturePurpose,
        context: TranscriptionContext
    ) -> (locales: [String], preference: VoiceDictationLanguage) {
        let preference = VoiceDictationLanguage.fromTag(
            UserDefaults.standard.string(forKey: preferredLanguageDefaultsKey)
        )
        let lastDetected = UserDefaults.standard.string(forKey: lastDetectedLocaleDefaultsKey)
        let supported = Set(SFSpeechRecognizer.supportedLocales().map(\.identifier))
        let fallback = SFSpeechRecognizer()?.locale.identifier
        let locales = VoiceLocaleResolver.resolveWatchTranscriptionLocales(
            watchLocaleHint: localeHint,
            preference: preference,
            appLanguage: context.appLanguage,
            phonePreferredLanguages: Locale.preferredLanguages,
            installedKeyboardLanguages: context.installedKeyboardLanguages,
            contextTextHint: purpose == .approvalConfirmation ? nil : context.contextTextHint,
            lastDetectedLocaleTag: lastDetected,
            supportedLocaleTags: supported,
            fallbackLocaleTag: fallback,
            maxCount: 2
        )
        return (locales, preference)
    }

    private nonisolated static func rememberDetectedLocale(fromTranscript text: String, activeLocale: String) {
        let resolved: String
        if let inferred = VoiceLocaleResolver.inferLocaleTag(fromText: text) {
            let activeNorm = activeLocale.replacingOccurrences(of: "_", with: "-").lowercased()
            if inferred.hasPrefix("zh") && (activeNorm.hasPrefix("zh") || activeNorm.hasPrefix("yue")) {
                resolved = activeLocale
            } else {
                resolved = inferred
            }
        } else {
            resolved = activeLocale
        }
        let trimmed = resolved.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmed.isEmpty else { return }
        UserDefaults.standard.set(trimmed, forKey: lastDetectedLocaleDefaultsKey)
    }

    private struct RecognitionOutcome: Sendable {
        let transcript: String
        var averageConfidence: Double = 0.0
        var hasPopulatedConfidence: Bool = false
        var failure: WatchVoiceFailure = .notUnderstood
    }

    private nonisolated static func recognizeFile(
        at url: URL,
        using recognizer: SFSpeechRecognizer,
        requiresOnDevice: Bool
    ) async -> RecognitionOutcome {
        await withCheckedContinuation { continuation in
            let request = SFSpeechURLRecognitionRequest(url: url)
            request.shouldReportPartialResults = false
            request.taskHint = .dictation
            request.addsPunctuation = true
            if requiresOnDevice {
                request.requiresOnDeviceRecognition = true
            }

            final class ResumeGuard: @unchecked Sendable {
                private let lock = NSLock()
                private var isFinished = false
                private var taskBox: SFSpeechRecognitionTask?
                private var latestPartial: RecognitionOutcome?
                private let continuation: CheckedContinuation<RecognitionOutcome, Never>

                init(_ continuation: CheckedContinuation<RecognitionOutcome, Never>) {
                    self.continuation = continuation
                }

                func attach(_ task: SFSpeechRecognitionTask) {
                    lock.lock()
                    self.taskBox = task
                    lock.unlock()
                }

                func recordPartial(_ outcome: RecognitionOutcome) {
                    lock.lock()
                    if !isFinished {
                        self.latestPartial = outcome
                    }
                    lock.unlock()
                }

                func finish(_ outcome: RecognitionOutcome, allowPartialFallback: Bool = false) {
                    lock.lock()
                    if isFinished {
                        lock.unlock()
                        return
                    }
                    isFinished = true
                    let taskToCancel = self.taskBox
                    self.taskBox = nil
                    let fallback = self.latestPartial
                    self.latestPartial = nil
                    lock.unlock()
                    taskToCancel?.cancel()
                    if allowPartialFallback,
                       outcome.transcript.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty,
                       let fallback,
                       !fallback.transcript.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
                        continuation.resume(returning: fallback)
                    } else {
                        continuation.resume(returning: outcome)
                    }
                }
            }

            let guardBox = ResumeGuard(continuation)
            let recognitionTask = recognizer.recognitionTask(with: request) { result, error in
                if let result {
                    let text = result.bestTranscription.formattedString
                    let segments = result.bestTranscription.segments
                    let populated = segments.filter { $0.confidence > 0 }
                    let avgConfidence = populated.isEmpty
                        ? 0.0
                        : populated.reduce(0.0) { $0 + Double($1.confidence) } / Double(populated.count)
                    let outcome = RecognitionOutcome(
                        transcript: text,
                        averageConfidence: avgConfidence,
                        hasPopulatedConfidence: !populated.isEmpty
                    )
                    if result.isFinal {
                        guardBox.finish(outcome)
                        return
                    }
                    if !text.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
                        guardBox.recordPartial(outcome)
                    }
                }
                if let error {
                    let problem = error as NSError
                    logger.info(
                        "Recognition ended (locale=\(recognizer.locale.identifier, privacy: .public), onDevice=\(requiresOnDevice, privacy: .public)): \(problem.domain, privacy: .public) \(problem.code, privacy: .public)"
                    )
                    let failure = WatchVoiceFailure(speechErrorDomain: problem.domain, code: problem.code)
                    guardBox.finish(
                        RecognitionOutcome(transcript: "", failure: failure),
                        allowPartialFallback: failure != .speechOff
                    )
                }
            }
            guardBox.attach(recognitionTask)

            DispatchQueue.global(qos: .userInitiated).asyncAfter(deadline: .now() + longestRecognition) {
                guardBox.finish(
                    RecognitionOutcome(transcript: "", failure: .other),
                    allowPartialFallback: true
                )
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
