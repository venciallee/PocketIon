import Foundation

/// Why a computer didn't do what it was asked, in a sentence for the screen: who, what happened, and what helps.
/// Never a status code. What the computer itself said is passed on as it is, and a refusal is always called one.
///
/// Kotlin twin: `ComputerFailureWords`.
public enum PocketIonComputerFailureWords: Sendable {
    /// `computer` is its name, or `nil` when it isn't certain which one was asked.
    public static func sentence(
        _ error: Error,
        computer: String?,
        language: AppLanguage,
        isCloudRelay: Bool = false
    ) -> String {
        guard let rpcError = error as? AntigravityRPCError else {
            return transportSentence(error, computer: computer, language: language)
        }
        switch rpcError {
        case .unauthorized:
            return isCloudRelay ? PocketIonWords.googleSignInExpired(language) : refusedThisDevice(computer, language)
        case .invalidEndpoint:
            return cantBeReached(computer, language)
        case .decodingError:
            return PocketIonComputerWords.fill(
                language.t("{name} sent a reply this app can’t read", "{name} 返回了无法识别的内容"),
                computer,
                language
            )
        case .interactionRejected:
            return refusedThisAction(computer, language)
        case .interactionRejectedDetail(let detail):
            let said = detail.trimmingCharacters(in: .whitespacesAndNewlines)
            return said.isEmpty ? refusedThisAction(computer, language) : said
        case .httpError(let statusCode, let body):
            return httpSentence(rpcError, statusCode: statusCode, body: body, computer: computer, language: language)
        }
    }

    /// What the computer said about a failure, without the code around it. `nil` when it only sent a code.
    public static func computersOwnWords(_ error: Error) -> String? {
        guard let rpcError = error as? AntigravityRPCError else { return nil }
        let raw: String
        switch rpcError {
        case .httpError(let statusCode, let body):
            raw = ProtocolCompatibilityEngine.unwrapErrorDetail(from: body, statusCode: statusCode)
        case .unauthorized(let detail):
            let said = detail.replacingOccurrences(of: ownNote, with: "", options: [.regularExpression, .caseInsensitive])
            raw = ProtocolCompatibilityEngine.unwrapErrorDetail(from: said)
        case .interactionRejectedDetail(let detail):
            raw = detail
        case .invalidEndpoint, .decodingError, .interactionRejected:
            return nil
        }
        let said = raw.trimmingCharacters(in: .whitespacesAndNewlines)
        if said.isEmpty || said.hasPrefix("<") || matches(said, "^(?:\(emptyWords))$") { return nil }
        return said
    }

    private static func httpSentence(
        _ error: AntigravityRPCError,
        statusCode: Int,
        body: String,
        computer: String?,
        language: AppLanguage
    ) -> String {
        let lower = body.lowercased()
        if statusCode == 401 || statusCode == 403 {
            return PocketIonComputerWords.refusedAccess(computer, language)
        }
        if ProtocolCompatibilityEngine.isInstanceNotRegisteredError(error) || lower.contains("is offline") {
            return PocketIonComputerWords.isOffline(computer, language)
        }
        if statusCode == 408 || statusCode == 504 || lower.contains("timed out") || lower.contains("deadline exceeded") {
            return PocketIonComputerWords.didntAnswer(computer, language)
        }
        if statusCode <= 0 { return cantBeReached(computer, language) }
        return computersOwnWords(error) ?? PocketIonComputerWords.answeredWithError(computer, language)
    }

    private static func transportSentence(_ error: Error, computer: String?, language: AppLanguage) -> String {
        let said = ownMessage(error)
        return said.isEmpty || matches(said, transport) ? PocketIonComputerWords.didntAnswer(computer, language) : said
    }

    /// The message the error itself brings. Foundation makes one up for an error without any ("… (X error 1.)"), and for
    /// `URLError` the words are always about the connection: neither says more than that no answer came.
    private static func ownMessage(_ error: Error) -> String {
        if error is URLError { return "" }
        let message = (error as? LocalizedError)?.errorDescription
            ?? (error as NSError).userInfo[NSLocalizedDescriptionKey] as? String
        return message?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
    }

    private static func refusedThisDevice(_ computer: String?, _ language: AppLanguage) -> String {
        PocketIonComputerWords.fill(
            language.t(
                "{name} refused this device. Check the pairing token or pair again.",
                "{name} 拒绝了这台设备。请检查配对令牌或重新配对。"
            ),
            computer,
            language
        )
    }

    private static func refusedThisAction(_ computer: String?, _ language: AppLanguage) -> String {
        PocketIonComputerWords.fill(language.t("{name} refused this action", "{name} 拒绝了该操作"), computer, language)
    }

    private static func cantBeReached(_ computer: String?, _ language: AppLanguage) -> String {
        PocketIonComputerWords.fill(
            language.t("{name} can’t be reached right now", "暂时无法连接 {name}"),
            computer,
            language
        )
    }

    private static func matches(_ text: String, _ pattern: String) -> Bool {
        text.range(of: pattern, options: [.regularExpression, .caseInsensitive]) != nil
    }

    /// What the app writes in front of a refusal for its log: "HTTP 403 [GetTurnDiff]: ", "ProxyCommand/GetTurnDiff: ".
    private static let ownNote = #"^(HTTP \d{3} \[[^\]]*\]|ProxyCommand/\w+):?"#
    private static let emptyWords =
        #"(HTTP )?\d{3}|unknown( error)?\.?|unauthorized( \(401/403\))?\.?|forbidden\.?|error\.?"#
    private static let transport =
        #"time[d-]?\s?out|connect|resolve|unreachable|network|socket|reset|refused|closed"#
}
