import Foundation

/// The iPhone's side of a recording: it writes the words down and does what they are for, once per command, however often
/// the sound arrives. How it hears and what it does come from outside, so that this can be tested.
public actor WatchVoiceInbox {
    public typealias Hear = @Sendable (WatchVoiceAudioRequest) async -> WatchVoiceTranscriptResponse
    public typealias Act = @Sendable (WatchRemoteCommand) async -> WatchCommandAck

    /// Longer than the Watch goes on trying with the same id.
    private static let memory: TimeInterval = 2 * WatchRemoteCommand.messageQueueMaxAgeSeconds

    private var running: [String: Task<WatchVoiceTranscriptResponse, Never>] = [:]
    private var done: [String: (response: WatchVoiceTranscriptResponse, at: Date)] = [:]

    public init() {}

    public func receive(
        _ request: WatchVoiceAudioRequest,
        now: Date = Date(),
        hear: @escaping Hear,
        act: @escaping Act
    ) async -> WatchVoiceTranscriptResponse {
        // An older Watch, or one that only wants the words.
        guard let command = request.command else { return await hear(request) }
        done = done.filter { now.timeIntervalSince($0.value.at) < Self.memory }
        if let earlier = done[command.id] { return earlier.response.answering(request) }
        if let task = running[command.id] { return await task.value.answering(request) }

        let task = Task { await Self.answer(request, command: command, now: now, hear: hear, act: act) }
        running[command.id] = task
        let response = await task.value
        running[command.id] = nil
        // What failed before it was sent may be tried again with the same id.
        if response.commandAck?.accepted == true { done[command.id] = (response, now) }
        return response
    }

    private static func answer(
        _ request: WatchVoiceAudioRequest,
        command: WatchRemoteCommand,
        now: Date,
        hear: Hear,
        act: Act
    ) async -> WatchVoiceTranscriptResponse {
        guard now.timeIntervalSince(command.createdAt) < WatchRemoteCommand.messageQueueMaxAgeSeconds else {
            return .refused(request, .other)
        }
        var response = await hear(request)
        let words = response.committedText.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !words.isEmpty else {
            return .refused(request, response.failure ?? .notUnderstood, message: response.errorMessage)
        }
        var said = command
        said.text = words
        let ack = await act(said)
        response.committedText = words
        response.commandAck = ack
        return response
    }
}

private extension WatchVoiceTranscriptResponse {
    func answering(_ request: WatchVoiceAudioRequest) -> WatchVoiceTranscriptResponse {
        var copy = self
        copy.sessionId = request.sessionId
        return copy
    }

    static func refused(
        _ request: WatchVoiceAudioRequest,
        _ failure: WatchVoiceFailure,
        message: String? = nil
    ) -> WatchVoiceTranscriptResponse {
        WatchVoiceTranscriptResponse(
            sessionId: request.sessionId,
            committedText: "",
            errorMessage: message ?? failure.words(.english),
            commandAck: WatchCommandAck(accepted: false, reason: message),
            failure: failure
        )
    }
}

/// Resolves speech recognizer locales and bilingual auto-detection probing for Apple Watch audio
/// transcribed on the paired iPhone, matching `VoiceInputManager` on iPhone so Chinese speakers
/// on English-UI Watches or iPhones are not mis-transcribed as English phonetic gibberish.
public enum WatchVoiceLocalePlan {
    public struct Context: Sendable, Equatable {
        public var preference: VoiceDictationLanguage
        public var appLanguage: AppLanguage
        public var systemPreferredLanguages: [String]
        public var installedKeyboardLanguages: [String]
        public var contextTextHint: String?
        public var lastDetectedLocaleTag: String?
        public var watchLocaleHint: String?
        public var fallbackLocaleTag: String?

        public init(
            preference: VoiceDictationLanguage = .auto,
            appLanguage: AppLanguage = .english,
            systemPreferredLanguages: [String] = [],
            installedKeyboardLanguages: [String] = [],
            contextTextHint: String? = nil,
            lastDetectedLocaleTag: String? = nil,
            watchLocaleHint: String? = nil,
            fallbackLocaleTag: String? = nil
        ) {
            self.preference = preference
            self.appLanguage = appLanguage
            self.systemPreferredLanguages = systemPreferredLanguages
            self.installedKeyboardLanguages = installedKeyboardLanguages
            self.contextTextHint = contextTextHint
            self.lastDetectedLocaleTag = lastDetectedLocaleTag
            self.watchLocaleHint = watchLocaleHint
            self.fallbackLocaleTag = fallbackLocaleTag
        }
    }

    /// Returns up to 2 supported speech recognizer locale identifiers with distinct primary
    /// languages (e.g. `["zh_CN", "en_US"]` instead of `["en_US", "en_GB"]`).
    public static func resolveLocales(
        context: Context,
        supportedLocaleTags: Set<String>
    ) -> [String] {
        var systemLanguages = context.systemPreferredLanguages
        if let watchHint = context.watchLocaleHint?.trimmingCharacters(in: .whitespacesAndNewlines),
           !watchHint.isEmpty,
           !systemLanguages.contains(where: { $0.caseInsensitiveCompare(watchHint) == .orderedSame }) {
            systemLanguages.append(watchHint)
        }

        let candidates = VoiceLocaleResolver.buildCandidateLocaleTags(
            preference: context.preference,
            appLanguage: context.appLanguage,
            systemPreferredLanguages: systemLanguages,
            activeKeyboardLanguage: nil,
            installedKeyboardLanguages: context.installedKeyboardLanguages,
            contextTextHint: context.contextTextHint,
            lastDetectedLocaleTag: context.lastDetectedLocaleTag,
            fallbackLocaleTag: context.fallbackLocaleTag ?? context.watchLocaleHint
        )

        let allowedLocales = VoiceLocaleResolver.buildAutoDetectionAllowedLocales(
            candidates: candidates,
            includeBilingualFallback: true,
            maxCount: 3
        )

        var seen = Set<String>()
        var resolved: [String] = []
        for tag in allowedLocales {
            if let matched = VoiceLocaleResolver.resolveBestLocaleTag(
                candidates: [tag],
                supportedLocaleTags: supportedLocaleTags
            ), seen.insert(matched).inserted {
                resolved.append(matched)
                if resolved.count == 2 { break }
            }
        }

        if resolved.isEmpty,
           let fallback = VoiceLocaleResolver.resolveBestLocaleTag(
               candidates: candidates,
               supportedLocaleTags: supportedLocaleTags
           ) {
            resolved.append(fallback)
        }
        return resolved
    }

    /// Returns whether the paired iPhone should run a sequential second pass with `alternateLocaleTag`
    /// on the recorded Watch audio file before accepting `primary`.
    public static func shouldProbeAlternate(
        primary: VoiceTranscriptCandidate,
        alternateLocaleTag: String?,
        preference: VoiceDictationLanguage,
        purpose: WatchVoiceCapturePurpose,
        speechDurationMs: Int
    ) -> Bool {
        guard let altTag = alternateLocaleTag?.trimmingCharacters(in: .whitespacesAndNewlines),
              !altTag.isEmpty else {
            return false
        }
        let trimmed = primary.text.trimmingCharacters(in: .whitespacesAndNewlines)
        if trimmed.isEmpty { return true }
        if purpose == .approvalConfirmation {
            return WatchVoiceApprovalParser.parseIntent(from: trimmed) == .none
        }
        guard preference == .auto else { return false }

        if VoiceLocaleResolver.shouldProbeAlternateLocale(
            primary: primary,
            alternateLocaleTag: altTag,
            activeSpeechDurationMs: max(speechDurationMs, 600),
            isFinal: true
        ) {
            return true
        }

        // Watch audio files are short; an English recognizer can return short phonetic
        // hallucinations (e.g. "Thai car water" for Chinese speech) with middling confidence.
        let primaryLang = primaryLanguageCode(primary.localeTag)
        let altLang = primaryLanguageCode(altTag)
        if primaryLang == "en",
           (altLang == "zh" || altLang == "yue"),
           VoiceLocaleResolver.looksLikeSuspiciousEnglishPhoneticGibberish(trimmed),
           (!primary.hasPopulatedConfidence || primary.averageConfidence < 0.88) {
            return true
        }
        return false
    }

    public static func chooseWinner(
        primary: VoiceTranscriptCandidate,
        alternate: VoiceTranscriptCandidate
    ) -> VoiceTranscriptCandidate {
        VoiceLocaleResolver.chooseBetterAutoDetectTranscript(primary: primary, alternate: alternate)
    }

    public static func rememberedLocale(fromTranscript text: String, activeLocale: String) -> String {
        if let inferred = VoiceLocaleResolver.inferLocaleTag(fromText: text) {
            let activeNorm = activeLocale.replacingOccurrences(of: "_", with: "-").lowercased()
            if inferred.hasPrefix("zh") && (activeNorm.hasPrefix("zh") || activeNorm.hasPrefix("yue")) {
                return activeLocale
            }
            return inferred
        }
        return activeLocale
    }

    private static func primaryLanguageCode(_ raw: String?) -> String? {
        guard let raw else { return nil }
        let cleaned = raw
            .trimmingCharacters(in: .whitespacesAndNewlines)
            .replacingOccurrences(of: "_", with: "-")
        guard !cleaned.isEmpty else { return nil }
        let code = cleaned.split(separator: "-").first.map { String($0).lowercased() }
        return (code?.isEmpty == false) ? code : nil
    }
}
