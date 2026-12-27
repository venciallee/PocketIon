import Foundation

/// Notes the app writes down itself when a request or a message didn't go through. They are compared, so they stay
/// English.
///
/// Kotlin twin: `AppNotes`.
public enum PocketIonAppNotes: Sendable {
    public static let notCompleted = "Action could not be completed."
    public static let stepsNotLoaded = "Could not load trajectory steps. Tap Retry to reload."
    public static let checkingArrival = "Waiting to verify delivery before retrying"
    public static let requestChanged = "The request has just changed. Read it, then tap Allow again."
    public static let reconnectToAnswer = "Cannot submit this approval. Reconnect or review it on Desktop."
    public static let cloudUnreachable = "Antigravity Cloud is unreachable"

    static let all = [
        notCompleted, stepsNotLoaded, checkingArrival, requestChanged, reconnectToAnswer, cloudUnreachable,
    ]
}

/// What a conversation shows for an error that was written down while the work was done. Those notes are English, are
/// compared by the app, and carry codes and the word host: only what is said on the screen is made here.
///
/// Kotlin twin: `StoredErrorWords`.
public enum PocketIonStoredErrorWords: Sendable {
    /// The start of the note about a decision that wasn't carried out.
    private static let approval = "Approval failed:"
    /// The start of the note about a message that wasn't sent.
    private static let send = "Failed to send message"

    private static let code = #"(?i)^HTTP (\d{3})\b:?\s*"#
    /// "[a computer] is offline" with the endings the app writes, so that a computer's own sentence stays whole.
    private static let offline = #"(?i)^([^:·]+?) (is|are) (currently )?offline"#
        + #"(\.?$|\. (your decision was not sent|ensure remote control|switch to an online)| or disconnected\."#
        + #"| and this conversation has not been cached)"#
    private static let moved = #"\bapproval (host |owner )?changed"#
    private static let saysNothing =
        #"(?i)^(message dispatch failed|approval failed|could not approve( pending action)?|action could not be completed"#
        + #"|(could not|failed to) load trajectory steps(\. tap retry to reload)?|unknown( error)?|forbidden|error)?[.:]?$"#

    private static let stepsNotLoaded =
        #"(?i)^((could not|failed to) load trajectory steps|could not load conversation from)"#
    /// A step that is gone, or that asks for nothing any more.
    private static let stepIsOver = #"^step \d+ (not found in|has no requestedinteraction)"#

    /// The whole line over the box: what didn't work, and why. Empty only without a note. Over the relay
    /// (`isCloudRelay`) it is Google who asks for a sign-in, not the computer.
    public static func line(
        _ note: String?,
        computer: String?,
        _ language: AppLanguage,
        isCloudRelay: Bool = false
    ) -> String {
        let said = trimmed(note)
        let notLoaded = PocketIonWords.couldnt(language.t("load the messages", "加载消息"), language)
        if said.isEmpty { return "" }
        if said.hasPrefix(approval) {
            let reason = String(said.dropFirst(approval.count))
            return unanswered(reason, computer: computer, language, isCloudRelay: isCloudRelay)
        }
        if said.hasPrefix(send) {
            let reason = String(said.dropFirst(send.count).drop { ".: ".contains($0) })
            return join(
                PocketIonWords.couldntSend(language),
                why(reason, computer: computer, language, isCloudRelay: isCloudRelay)
            )
        }
        if matches(stepsNotLoaded, said) { return notLoaded }
        return why(said, computer: computer, language, isCloudRelay: isCloudRelay) ?? notLoaded
    }

    /// Whether the note only says that the computer is away and nothing new was loaded. Next to a line that says it already
    /// it is one too many. A decision or a message that didn't go through is more than that, and so is a refusal.
    public static func saysOnlyThatTheComputerIsAway(_ note: String?) -> Bool {
        let said = trimmed(note)
        guard !said.hasPrefix(approval), !said.hasPrefix(send), !said.lowercased().contains("your decision was not sent")
        else { return false }
        return matches(offline, said) || matches(stepsNotLoaded, said)
    }

    /// The line on the request itself, when Allow or Deny didn't go through.
    public static func unanswered(
        _ note: String?,
        computer: String?,
        _ language: AppLanguage,
        isCloudRelay: Bool = false
    ) -> String {
        join(
            PocketIonWords.couldnt(language.t("answer the request", "回应这条请求"), language),
            why(note, computer: computer, language, isCloudRelay: isCloudRelay)
        )
    }

    /// Only the reason, for where the line already says what didn't work. `nil` when nobody knows one.
    public static func why(
        _ note: String?,
        computer: String?,
        _ language: AppLanguage,
        isCloudRelay: Bool = false
    ) -> String? {
        let written = trimmed(note)
        let status = group(1, of: code, in: written).flatMap { Int($0) }
        let said = trimmed(written.replacingOccurrences(of: code, with: "", options: .regularExpression))
        if let known = known(said, computer: computer, language, isCloudRelay: isCloudRelay) { return known }
        if status == 401 || status == 403 { return refused(computer, language, isCloudRelay: isCloudRelay) }
        if status == 408 || status == 504 { return withoutStop(PocketIonComputerWords.didntAnswer(computer, language)) }
        if !matches(saysNothing, said) { return said }
        return status == nil ? nil : withoutStop(PocketIonComputerWords.answeredWithError(computer, language))
    }

    /// The notes the app writes itself, in the words of the screen. `nil` for what a computer wrote.
    private static func known(
        _ said: String,
        computer: String?,
        _ language: AppLanguage,
        isCloudRelay: Bool
    ) -> String? {
        let lower = said.lowercased()
        func named(_ en: String, _ zh: String) -> String {
            PocketIonComputerWords.fill(language.t(en, zh), computer, language)
        }
        if lower.hasPrefix("no internet connection") { return PocketIonWords.noInternet(language) }
        if lower.hasPrefix("unauthorized") || lower.hasPrefix("antigravity cloud denied access") {
            return refused(computer, language, isCloudRelay: isCloudRelay)
        }
        if lower.hasPrefix("not sent in time") || lower.hasPrefix("send timed out while") {
            return language.t("It waited too long", "等待时间过长")
        }
        if lower.hasPrefix("host offline") || lower.hasPrefix("no reachable antigravity desktop") {
            return PocketIonComputerWords.isOffline(computer, language)
        }
        if said.hasPrefix(PocketIonAppNotes.cloudUnreachable) {
            return withoutStop(PocketIonComputerWords.didntAnswer(PocketIonWords.cloud(language), language))
        }
        if lower.contains("this phone has no working connection") {
            return language.t("This phone has no working connection", "手机没有可用的网络连接")
        }
        if lower.contains("the connection was lost before an answer arrived") {
            return language.t(
                "The connection was lost before an answer arrived. Check whether it worked, then retry.",
                "连接在收到回应前断开。请先确认是否已生效，再重试。"
            )
        }
        if lower.contains("not found on this host") || lower.contains("not be found on this host")
            || lower.hasPrefix("this cloud conversation is no longer accessible") {
            return named("{name} doesn’t have this conversation any more", "{name} 上已经没有这个对话")
        }
        if lower.hasPrefix("could not verify the pending") {
            return named("Couldn’t check it on {name}. Tap Allow to retry.", "无法在 {name} 上核对。点击“允许”重试。")
        }
        if lower.contains("already resolved on desktop") { return named("Already answered on {name}", "已在 {name} 上处理") }
        if matches(moved, lower) || said.hasPrefix(PocketIonAppNotes.requestChanged)
            || lower.hasPrefix("refresh the pending action") {
            return PocketIonWords.requestChanged(language)
        }
        if lower.hasPrefix("this request is no longer waiting") || matches(stepIsOver, lower) {
            return PocketIonWords.requestIsOver(language)
        }
        if lower.hasPrefix("reconnect to check the pending") || said.hasPrefix(PocketIonAppNotes.reconnectToAnswer) {
            return PocketIonWords.reconnectToAnswer(language)
        }
        if lower.hasPrefix("waiting to verify delivery") || lower.hasPrefix("check the previous approval") {
            return PocketIonWords.checkingArrival(language)
        }
        if lower.hasPrefix("approval already in progress") || lower.hasPrefix("send already in progress") {
            return language.t("It is already being sent", "正在发送中")
        }
        if lower.hasPrefix("request timed out") {
            return withoutStop(PocketIonComputerWords.didntAnswer(computer, language))
        }
        return group(1, of: offline, in: said).map { PocketIonComputerWords.isOffline(name(in: $0) ?? computer, language) }
    }

    /// Cloud and the relay go by the Google sign-in, a computer by its pairing.
    private static func refused(_ computer: String?, _ language: AppLanguage, isCloudRelay: Bool) -> String {
        isCloudRelay || PocketIonComputerWords.isCloud(computer)
            ? PocketIonWords.googleSignInExpired(language)
            : PocketIonComputerWords.refusedAccess(computer, language)
    }

    /// The computer a note names. "Selected Antigravity Desktop host" is none.
    private static func name(in subject: String) -> String? {
        let lower = subject.lowercased()
        guard !lower.contains("antigravity desktop"), lower != "your computer" else { return nil }
        return PocketIonComputerWords.name(subject)
    }

    private static func join(_ what: String, _ why: String?) -> String {
        why.map { "\(what) · \($0)" } ?? what
    }

    private static func withoutStop(_ sentence: String) -> String {
        sentence.trimmingCharacters(in: CharacterSet(charactersIn: ".。"))
    }

    private static func matches(_ pattern: String, _ text: String) -> Bool {
        text.range(of: pattern, options: .regularExpression) != nil
    }

    private static func trimmed(_ text: String?) -> String {
        text?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
    }

    private static func group(_ index: Int, of pattern: String, in text: String) -> String? {
        guard let expression = try? NSRegularExpression(pattern: pattern),
              let match = expression.firstMatch(in: text, range: NSRange(text.startIndex..., in: text)),
              let range = Range(match.range(at: index), in: text) else { return nil }
        return String(text[range])
    }
}
