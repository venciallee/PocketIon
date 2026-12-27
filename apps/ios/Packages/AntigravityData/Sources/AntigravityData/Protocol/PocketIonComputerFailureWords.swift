import Foundation

/// The project an automation was given isn't one of the computer it runs on.
public struct ProjectNotOnComputerError: Error, Equatable {
    let project: String

    public init(project: String) { self.project = project }
}

/// Why a computer didn't do what it was asked, in a sentence for the screen: who, what happened, and what helps.
/// Never a status code. What the computer itself said is passed on as it is, and a refusal is always called one.
///
/// Kotlin twin: `ComputerFailureWords`.
public enum PocketIonComputerFailureWords: Sendable {
    /// `computer` is its name, or `nil` when it isn't certain which one was asked. Cloud always goes by the Google sign-in.
    public static func sentence(
        _ error: Error,
        computer: String?,
        language: AppLanguage,
        isCloudRelay: Bool = false
    ) -> String {
        if let missing = error as? ProjectNotOnComputerError {
            let sentence = PocketIonComputerWords.fill(
                language.t(
                    "“{project}” isn’t a project on {name}. Refresh, then retry.",
                    "{name} 上没有项目“{project}”。请刷新，然后重试。"
                ),
                computer,
                language
            )
            return sentence.replacingOccurrences(of: "{project}", with: missing.project)
        }
        guard let rpcError = error as? AntigravityRPCError else {
            return transportSentence(error, computer: computer, language: language)
        }
        switch rpcError {
        case .unauthorized:
            return isCloudRelay || PocketIonComputerWords.isCloud(computer)
                ? PocketIonWords.googleSignInExpired(language)
                : refusedThisDevice(computer, language)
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
            // Most of them are the app's own notes: nothing was sent, or the request is another one by now.
            return PocketIonStoredErrorWords.why(detail, computer: computer, language, isCloudRelay: isCloudRelay)
                ?? refusedThisAction(computer, language)
        case .httpError(let statusCode, let body):
            return httpSentence(rpcError, statusCode: statusCode, body: body, computer: computer, language: language)
        }
    }

    /// "Couldn’t [what] · why". An action whose answer got lost may have worked, so that one is only told as it is.
    public static func couldnt(
        _ what: String,
        _ error: Error,
        computer: String?,
        language: AppLanguage,
        isCloudRelay: Bool = false
    ) -> String {
        let why = sentence(error, computer: computer, language: language, isCloudRelay: isCloudRelay)
        return couldnt(what, error, why: why, language: language)
    }

    /// The same for a `why` that is already known.
    static func couldnt(_ what: String, _ error: Error, why: String, language: AppLanguage) -> String {
        isUnconfirmedWrite(error) ? why : "\(PocketIonWords.couldnt(what, language)) · \(why)"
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
            .replacingOccurrences(of: connectCode, with: "", options: [.regularExpression, .caseInsensitive])
        let isSentence = !said.isEmpty && !said.hasPrefix("<") && !matches(said, "^(?:\(emptyWords))$")
        return isSentence && !matches(said, appsOwnNote) && !isJSON(said) ? said : nil
    }

    private static func isJSON(_ text: String) -> Bool {
        guard let first = text.first, "{[".contains(first) else { return false }
        return (try? JSONSerialization.jsonObject(with: Data(text.utf8))) != nil
    }

    private static func httpSentence(
        _ error: AntigravityRPCError,
        statusCode: Int,
        body: String,
        computer: String?,
        language: AppLanguage
    ) -> String {
        let lower = body.lowercased()
        if isUnconfirmedWrite(error) {
            return language.t(
                "The connection was lost before an answer arrived. Check whether it worked, then retry.",
                "连接在收到回应前断开。请先确认是否已生效，再重试。"
            )
        }
        if isPhonePathFailure(error) {
            return language.t(
                "This phone has no working connection. Check your network, then retry.",
                "手机目前没有可用的网络连接。请检查网络，然后重试。"
            )
        }
        if matches(body, neverAsked) { return cantBeReached(computer, language) }
        if matches(body, approvalMoved) {
            return language.t(
                "This approval has changed. Refresh the conversation, then retry.",
                "这项确认已有变化。请刷新对话，然后重试。"
            )
        }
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

    /// Matches KMP `HttpError.isPhonePathFailure`: nothing answered on the phone's own network path.
    private static func isPhonePathFailure(_ error: Error) -> Bool {
        guard case let AntigravityRPCError.httpError(statusCode, body) = error else { return false }
        return statusCode == 504 && body.contains("no answer on the phone network path")
    }

    /// Matches KMP `HttpError.isUnconfirmedWrite`: an action left the phone and its answer never came.
    static func isUnconfirmedWrite(_ error: Error) -> Bool {
        guard case let AntigravityRPCError.httpError(_, body) = error,
              isPhonePathFailure(error), !OutboxWaitPolicy.isNotSent(error),
              let call = body.range(of: "ProxyCommand/") else { return false }
        let method = String(body[call.upperBound...].prefix { $0 != " " })
        return !method.isEmpty && ReadRequestPolicy.isMutatingWriteMethod(method)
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
    /// The name of an error that a server writes in front of its sentence: "internal: disk is full".
    private static let connectCode = #"^(\d+|cancell?ed|unknown|invalid_argument|deadline_exceeded|not_found|already_exists"#
        + #"|permission_denied|resource_exhausted|failed_precondition|aborted|out_of_range|unimplemented|internal"#
        + #"|unavailable|data_loss|unauthenticated):\s*"#
    /// Written by the app itself for a request that never reached a computer.
    private static let neverAsked = #"^(CIRCUIT_OPEN:|Deferred non-critical|(List|Delete)Instances? |Host not connected"#
        + #"|No active |No connected |No reachable |Cloud trigger \w+ unavailable|Signed in to Google, but no online)"#
    private static let approvalMoved = "^Approval (host|owner) changed"
    /// Any other body the app wrote itself. None of these is the computer's own sentence.
    private static let appsOwnNote = #"^(Client timeout:|Not sent:|ProxyCommand/|StreamProxyCommand )|"#
        + neverAsked + "|" + approvalMoved
    private static let emptyWords =
        #"(HTTP )?\d{3}|unknown( error)?\.?|unauthorized( \(401/403\))?\.?|forbidden\.?|error\.?"#
    private static let transport =
        #"time[d-]?\s?out|connect|resolve|unreachable|network|socket|reset|refused|closed"#
}
