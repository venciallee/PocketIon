import Foundation
import Testing
@testable import AntigravityData

@Suite("A recording on its way to the iPhone")
struct WatchVoiceDeliveryTests {
    private let now = Date(timeIntervalSince1970: 1_790_000_000)

    private func request(_ command: WatchRemoteCommand?, bytes: Int = 10) -> WatchVoiceAudioRequest {
        // Mixed bytes, because some letters of the packed sound take two places.
        let sound = Data((0..<bytes).map { UInt8(truncatingIfNeeded: ($0 &* 2_654_435_761) >> 13) })
        return WatchVoiceAudioRequest(pcm16MonoData: sound, command: command, format: .aac)
    }

    @Test("Each target becomes its own command")
    func commands() {
        let task = WatchVoiceTarget.newTask(deviceId: "mac-mini").command(id: "a")
        #expect(task.kind == .createVoiceTask && task.deviceId == "mac-mini" && task.text == nil)
        let reply = WatchVoiceTarget.reply(cascadeId: "cas-1").command(id: "b", text: "Go on")
        #expect(reply.kind == .sendVoiceReply && reply.cascadeId == "cas-1" && reply.text == "Go on")
        let answer = WatchVoiceTarget.answer(cascadeId: "cas-1", requestId: "req-1").command(id: "c")
        #expect(answer.kind == .answerQuestion && answer.approvalRequestId == "req-1")
        #expect(!WatchVoiceTarget.answer(cascadeId: "cas-1", requestId: "req-1").mayWait)
    }

    @Test("The largest message with its command fits into what WatchConnectivity takes")
    func largestMessageFits() throws {
        let command = WatchVoiceTarget.answer(cascadeId: UUID().uuidString, requestId: String(repeating: "r", count: 400)).command()
        let payload = try #require(
            WatchConnectivityCodec.encodeVoiceAudioRequestPayload(request(command, bytes: WatchVoiceDelivery.largestMessage))
        )
        let size = try PropertyListSerialization.data(fromPropertyList: payload, format: .binary, options: 0).count
        #expect(size < 65_536)
    }

    @Test("Small and in reach it is a message, else a file")
    func messageOrFile() {
        #expect(WatchVoiceDelivery.pick(byteCount: 12_000, isReachable: true) == .message)
        #expect(WatchVoiceDelivery.pick(byteCount: 60_000, isReachable: true) == .file)
        #expect(WatchVoiceDelivery.pick(byteCount: 12_000, isReachable: false) == .file)
    }

    @Test("A file carries its command")
    func fileNote() throws {
        let note = WatchVoiceFileNote(
            sessionId: "s", localeHint: "zh-Hans", command: WatchVoiceTarget.newTask(deviceId: "cloud").command(id: "a", createdAt: now)
        )
        let metadata = note.metadata
        #expect(PropertyListSerialization.propertyList(metadata, isValidFor: .binary))
        #expect(WatchVoiceFileNote(metadata: metadata) == note)
        #expect(WatchVoiceFileNote(metadata: ["sessionId": "s"]) == nil)
    }

    @Test("A file from an older Watch has no command, and one for an older iPhone has the fields it knows")
    func olderApps() throws {
        let old: [String: Any] = [
            WatchConnectivityCodec.voiceAudioFileKindKey: true, "sessionId": "s", "purpose": "dictatePrompt", "localeHint": "en-US",
        ]
        let note = try #require(WatchVoiceFileNote(metadata: old))
        #expect(note.command == nil && note.sessionId == "s" && note.localeHint == "en-US")
        let metadata = WatchVoiceFileNote(sessionId: "s", localeHint: "en-US", command: WatchVoiceTarget.reply(cascadeId: "c").command()).metadata
        for (key, value) in old { #expect("\(metadata[key] ?? "")" == "\(value)") }
    }

    @Test("Without a reason an answer from an older iPhone still reads")
    func olderAnswer() throws {
        let json = #"{"sessionId":"s","committedText":"Hello","partialText":"","isFinal":true,"detectedApprovalIntent":"none"}"#
        let response = try JSONDecoder().decode(WatchVoiceTranscriptResponse.self, from: Data(json.utf8))
        #expect(response.commandAck == nil && response.failure == nil && response.committedText == "Hello")
    }
}

@Suite("The iPhone hears a recording")
struct WatchVoiceInboxTests {
    private let now = Date(timeIntervalSince1970: 1_790_000_000)

    private actor Log {
        var heard = 0
        var sent: [String] = []
        func hear() { heard += 1 }
        func send(_ text: String?) { sent.append(text ?? "") }
    }

    private func request(id: String = "a", age: TimeInterval = 0, session: String = "s") -> WatchVoiceAudioRequest {
        WatchVoiceAudioRequest(
            sessionId: session,
            pcm16MonoData: Data([1, 2]),
            command: WatchVoiceTarget.newTask(deviceId: nil).command(id: id, createdAt: now.addingTimeInterval(-age)),
            format: .aac
        )
    }

    private func receive(
        _ request: WatchVoiceAudioRequest,
        in inbox: WatchVoiceInbox,
        log: Log,
        words: String = "Health check",
        failure: WatchVoiceFailure? = nil,
        accepts: Bool = true
    ) async -> WatchVoiceTranscriptResponse {
        await inbox.receive(request, now: now) { request in
            await log.hear()
            try? await Task.sleep(for: .milliseconds(20))
            return WatchVoiceTranscriptResponse(sessionId: request.sessionId, committedText: words, failure: failure)
        } act: { command in
            await log.send(command.text)
            return WatchCommandAck(accepted: accepts)
        }
    }

    @Test("What it heard goes into the command")
    func wordsGoOut() async {
        let log = Log()
        let response = await receive(request(), in: WatchVoiceInbox(), log: log)
        #expect(response.commandAck?.accepted == true && response.committedText == "Health check")
        #expect(await log.sent == ["Health check"])
    }

    @Test("Sound that arrives twice is sent once, at the same time and later")
    func twice() async {
        let inbox = WatchVoiceInbox()
        let log = Log()
        async let first = receive(request(session: "one"), in: inbox, log: log)
        async let second = receive(request(session: "two"), in: inbox, log: log)
        let sessions = await Set([first.sessionId, second.sessionId])
        #expect(sessions == ["one", "two"])
        let late = await receive(request(session: "three"), in: inbox, log: log)
        #expect(late.commandAck?.accepted == true && late.sessionId == "three")
        #expect(await log.sent == ["Health check"])
        #expect(await log.heard == 1)
    }

    @Test("Without words nothing is sent, and it may be tried again")
    func notUnderstood() async {
        let inbox = WatchVoiceInbox()
        let log = Log()
        let response = await receive(request(), in: inbox, log: log, words: "  ")
        #expect(response.failure == .notUnderstood && response.commandAck?.accepted == false)
        #expect(await log.sent.isEmpty)
        let again = await receive(request(), in: inbox, log: log)
        #expect(again.commandAck?.accepted == true)
    }

    @Test("The reason why it can't hear goes back", arguments: [WatchVoiceFailure.speechOff, .noNetwork, .signIn])
    func reasons(failure: WatchVoiceFailure) async {
        let response = await receive(request(), in: WatchVoiceInbox(), log: Log(), words: "", failure: failure)
        #expect(response.failure == failure && response.commandAck?.accepted == false)
    }

    @Test("Sound older than 15 minutes is not sent late")
    func tooOld() async {
        let log = Log()
        let response = await receive(request(age: 901), in: WatchVoiceInbox(), log: log)
        #expect(response.commandAck?.accepted == false)
        #expect(await log.heard == 0)
    }

    @Test("A refusal is no success")
    func refused() async {
        let response = await receive(request(), in: WatchVoiceInbox(), log: Log(), accepts: false)
        #expect(response.commandAck?.accepted == false && response.committedText == "Health check")
    }

    @Test("Without a command it only writes the words down")
    func onlyWords() async {
        let log = Log()
        var plain = request()
        plain.command = nil
        let response = await receive(plain, in: WatchVoiceInbox(), log: log)
        #expect(response.commandAck == nil && response.committedText == "Health check")
        #expect(await log.sent.isEmpty)
    }
}

@Suite("Why the iPhone says no")
struct WatchRefusalTests {
    @Test("Errors of speech recognition", arguments: [
        ("kAFAssistantErrorDomain", 1110, WatchVoiceFailure.notUnderstood),
        ("kAFAssistantErrorDomain", 1700, .speechOff),
        ("kLSRErrorDomain", 201, .speechOff),
        (NSURLErrorDomain, NSURLErrorNotConnectedToInternet, .noNetwork),
        ("kAFAssistantErrorDomain", 1101, .other),
    ])
    func speech(domain: String, code: Int, failure: WatchVoiceFailure) {
        #expect(WatchVoiceFailure(speechErrorDomain: domain, code: code) == failure)
    }

    @Test("A sign-in that ran out never looks like something else")
    func signIn() {
        #expect(WatchApprovalOutcome.signInRequired.refusal == .signIn)
        #expect(WatchRefusal.signIn.words(.english) == "Sign in on iPhone")
        #expect(WatchApprovalOutcome.resolved.refusal == nil)
    }

    @Test("Both languages", arguments: [
        WatchRefusal.notSent, .alreadyAnswered, .notConfirmed, .signIn, .phoneOffline, .offline(name: "Mac mini"),
        .unlockWatch, .onlyOnIPhone, .notReady,
    ])
    func words(refusal: WatchRefusal) {
        #expect(!refusal.words(.english).isEmpty)
        #expect(refusal.words(.english) != refusal.words(.zhHans))
    }
}

@Suite("Watch voice bilingual locale planning")
struct WatchVoiceLocalePlanTests {
    private let iosSupported: Set<String> = ["en_US", "en_GB", "en_CN", "zh_CN", "zh_TW", "zh_HK", "ja_JP"]

    @Test("English Watch hint inside a Chinese conversation resolves zh_CN first and keeps en_US as alternate")
    func englishWatchInChineseConversationPrefersChinese() {
        let locales = WatchVoiceLocalePlan.resolveLocales(
            context: WatchVoiceLocalePlan.Context(
                preference: .auto,
                appLanguage: .english,
                systemPreferredLanguages: ["en-US"],
                installedKeyboardLanguages: ["en-US"],
                contextTextHint: "现在输入有点卡顿 帮我检查一下输入延迟 Diagnose input lag issue",
                lastDetectedLocaleTag: "en-US",
                watchLocaleHint: "en-CN",
                fallbackLocaleTag: "en_CN"
            ),
            supportedLocaleTags: iosSupported
        )
        #expect(locales == ["zh_CN", "en_US"])
    }

    @Test("English Watch on bilingual iPhone with Chinese keyboard or OS secondary language never drops zh_CN for en_GB")
    func englishWatchOnBilingualPhoneNeverDropsChinese() {
        let fromKeyboard = WatchVoiceLocalePlan.resolveLocales(
            context: WatchVoiceLocalePlan.Context(
                preference: .auto,
                appLanguage: .english,
                systemPreferredLanguages: ["en-US"],
                installedKeyboardLanguages: ["en-US", "zh-Hans"],
                watchLocaleHint: "en-CN",
                fallbackLocaleTag: "en_CN"
            ),
            supportedLocaleTags: iosSupported
        )
        #expect(fromKeyboard == ["zh_CN", "en_US"])

        let fromSystem = WatchVoiceLocalePlan.resolveLocales(
            context: WatchVoiceLocalePlan.Context(
                preference: .auto,
                appLanguage: .english,
                systemPreferredLanguages: ["zh-Hans-CN", "en-US"],
                watchLocaleHint: "en-US",
                fallbackLocaleTag: "en_US"
            ),
            supportedLocaleTags: iosSupported
        )
        #expect(fromSystem == ["zh_CN", "en_US"])
    }

    @Test("Explicit dictation language preference overrides Watch localeHint")
    func explicitPreferenceWinsOverWatchHint() {
        let zhLocked = WatchVoiceLocalePlan.resolveLocales(
            context: WatchVoiceLocalePlan.Context(
                preference: .zhCN,
                appLanguage: .english,
                systemPreferredLanguages: ["en-US"],
                watchLocaleHint: "en-US"
            ),
            supportedLocaleTags: iosSupported
        )
        #expect(zhLocked.first == "zh_CN")

        let enLocked = WatchVoiceLocalePlan.resolveLocales(
            context: WatchVoiceLocalePlan.Context(
                preference: .enUS,
                appLanguage: .zhHans,
                systemPreferredLanguages: ["zh-Hans-CN"],
                watchLocaleHint: "zh-Hans-CN"
            ),
            supportedLocaleTags: iosSupported
        )
        #expect(enLocked.first == "en_US")
    }

    @Test("Short English phonetic gibberish like 'Thai car water' triggers zh_CN probe and Chinese wins")
    func phoneticGibberishProbesChineseAndChineseWins() {
        let garbled = VoiceTranscriptCandidate(
            localeTag: "en_US",
            text: "Thai car water",
            averageConfidence: 0.78,
            hasPopulatedConfidence: true
        )
        #expect(
            WatchVoiceLocalePlan.shouldProbeAlternate(
                primary: garbled,
                alternateLocaleTag: "zh_CN",
                preference: .auto,
                purpose: .dictatePrompt,
                speechDurationMs: 1100
            )
        )

        let chinese = VoiceTranscriptCandidate(
            localeTag: "zh_CN",
            text: "太卡了吧",
            averageConfidence: 0.91,
            hasPopulatedConfidence: true
        )
        #expect(WatchVoiceLocalePlan.chooseWinner(primary: garbled, alternate: chinese) == chinese)

        // Fluent high-confidence English sentence does not trigger an extra probe.
        let fluentEnglish = VoiceTranscriptCandidate(
            localeTag: "en_US",
            text: "Please check why the watch transcription picked English instead of Chinese.",
            averageConfidence: 0.93,
            hasPopulatedConfidence: true
        )
        #expect(
            !WatchVoiceLocalePlan.shouldProbeAlternate(
                primary: fluentEnglish,
                alternateLocaleTag: "zh_CN",
                preference: .auto,
                purpose: .dictatePrompt,
                speechDurationMs: 2500
            )
        )
    }

    @Test("Remembered locale preserves regional Chinese variant and updates on English speech")
    func rememberedLocalePreservesRegionalVariant() {
        #expect(WatchVoiceLocalePlan.rememberedLocale(fromTranscript: "太卡了吧", activeLocale: "zh_TW") == "zh_TW")
        #expect(
            WatchVoiceLocalePlan.rememberedLocale(
                fromTranscript: "Please refactor the watch voice pipeline",
                activeLocale: "zh_CN"
            ) == "en-US"
        )
    }
}
