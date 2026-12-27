import Foundation

/// Why a list didn't come. `nil` in its place: it came, or the computer has no such list.
public struct SheetListFailure: Sendable, Equatable {
    public enum Kind: Sendable, Equatable {
        /// Timed out, or the connection broke.
        case noAnswer
        /// HTTP 401/403. `isHostRefusal` says whose sign-in it is.
        case signIn
        /// It answered with an error.
        case other
    }

    public var kind: Kind
    /// What the computer said. For the log: nobody can do anything with "HTTP 500: internal".
    public var detail: String
    /// For `.signIn`: the computer itself turned this phone down. Otherwise the Google sign-in has expired.
    public var isHostRefusal: Bool

    public init(kind: Kind, detail: String = "", isHostRefusal: Bool = true) {
        self.kind = kind
        self.detail = detail
        self.isHostRefusal = isHostRefusal
    }

    /// The computer itself turned this phone down. An expired Google sign-in is something else: `message` says so.
    public var isRefusal: Bool { kind == .signIn && isHostRefusal }

    /// This phone's own Google sign-in ran out, so the way back is here and not on the computer.
    public var isGoogleSignIn: Bool { kind == .signIn && !isHostRefusal }

    /// The sentence under the title.
    public func message(computer: String?, language: AppLanguage) -> String {
        switch kind {
        case .signIn where !isHostRefusal:
            return PocketIonWords.googleSignInExpired(language)
        case .signIn:
            return PocketIonComputerWords.signInAgain(computer, language)
        case .other:
            return PocketIonComputerWords.answeredWithError(computer, language)
        case .noAnswer:
            return PocketIonComputerWords.didntAnswer(computer, language)
        }
    }

    /// The reason in a line that has said what went wrong. That the computer is offline says more than that it didn't
    /// answer.
    public func why(computer: String?, isOffline: Bool, language: AppLanguage) -> String {
        guard isOffline, kind != .signIn else { return message(computer: computer, language: language) }
        return PocketIonComputerWords.isOffline(computer, language)
    }

    /// `nil` for a computer that is too old to have this list. A cancelled request is no failure either: leave what is
    /// shown as it is and don't ask here (`isCancellation`).
    ///
    /// `channel`: how the computer is reached. Through the relay a rejected sign-in is the Google one.
    public static func from(_ error: any Error, channel: RemoteConnectionChannel? = nil) -> SheetListFailure? {
        let detail = error.localizedDescription
        guard let rpcError = error as? AntigravityRPCError else {
            return SheetListFailure(kind: .noAnswer, detail: detail)
        }
        switch rpcError {
        case .unauthorized, .httpError(statusCode: 401, body: _), .httpError(statusCode: 403, body: _):
            return SheetListFailure(kind: .signIn, detail: detail, isHostRefusal: channel != .cloudRelay)
        case _ where ProtocolCompatibilityEngine.isMethodUnimplementedError(rpcError):
            return nil
        case .httpError(let code, _) where Self.noAnswerCodes.contains(code):
            return SheetListFailure(kind: .noAnswer, detail: detail)
        default:
            return SheetListFailure(kind: .other, detail: detail)
        }
    }

    /// For a list every computer should have: one without this request has answered, too, with an error.
    public static func toShow(_ error: any Error, channel: RemoteConnectionChannel? = nil) -> SheetListFailure {
        from(error, channel: channel) ?? SheetListFailure(kind: .other, detail: error.localizedDescription)
    }

    /// Where only the words of an error came through (`WorkspaceFileSearchResult.errorMessage`). `nil`: none came.
    /// What the computer said may name any file, so "HTTP 500: open /srv/app-403" is decided by its code, and a path in a
    /// sentence of the app counts for nothing.
    public static func from(message: String?, needsGoogleSignIn: Bool = false) -> SheetListFailure? {
        let detail = message?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
        guard !detail.isEmpty else { return nil }
        if needsGoogleSignIn { return SheetListFailure(kind: .signIn, detail: detail, isHostRefusal: false) }
        if let match = detail.prefixMatch(of: #/http (?:error )?(-?\d+)\b/#.ignoresCase()), let code = Int(match.1) {
            return SheetListFailure(kind: kind(ofCode: code), detail: detail)
        }
        let words = detail.split(separator: " ").filter { !$0.contains("/") }.joined(separator: " ").lowercased()
        let kind: Kind = if words.hasPrefix("unauthorized") {
            .signIn
        } else if noAnswerWords.contains(where: { words.contains($0) }) {
            .noAnswer
        } else {
            .other
        }
        return SheetListFailure(kind: kind, detail: detail)
    }

    private static func kind(ofCode code: Int) -> Kind {
        switch code {
        case 401, 403: .signIn
        case _ where noAnswerCodes.contains(code): .noAnswer
        default: .other
        }
    }

    public static func isCancellation(_ error: any Error) -> Bool {
        error is CancellationError || (error as? URLError)?.code == .cancelled
    }

    /// -1: the connection broke.
    private static let noAnswerCodes: Set<Int> = [-1, 408, 502, 503, 504]
    private static let noAnswerWords = ["timed out", "offline", "disconnected", "connection"]
}

/// What a sheet with a list shows, the same for every list (`v2-ds-sheets`). Kotlin has the same rules in
/// `SheetListState.kt`. What is there stays: a list that can't refresh keeps its rows and says so in its last one.
public struct SheetListState: Sendable, Equatable {
    public enum Body: Sendable, Equatable {
        /// Grey rows, if it takes longer than `Wait.show`.
        case loading
        case content
        case empty
        /// With Retry.
        case failed(title: String, message: String)
    }

    public enum LastRow: Sendable, Equatable {
        /// The ring, after Retry in this row.
        case loading
        /// Words only.
        case note(String)
        /// Words, and Retry at the right.
        case failed(String)
    }

    public var body: Body
    /// Under the rows. Only with `.content`.
    public var lastRow: LastRow?

    public init(body: Body, lastRow: LastRow? = nil) {
        self.body = body
        self.lastRow = lastRow
    }

    /// - Parameters:
    ///   - hasRows: there is something to show, stored or new.
    ///   - isLoading: a load someone waits for: the first one while the computer is there, or the one after Retry.
    ///     Opening the sheet while it is offline isn't one.
    ///   - isOffline: the computer can't be reached. A rejected sign-in makes it look like that too, and wins: signing in
    ///     again is what helps.
    ///   - failure: how the last load ended. Keep it until the next one has ended.
    ///   - what: for "Couldn't …": "load artifacts", "加载产物".
    ///   - computer: its name; `PocketIonWords.cloud` for a conversation in the cloud.
    ///   - isPhoneOffline: the phone itself has no network, so signing in wouldn't work either.
    public static func of(
        hasRows: Bool,
        isLoading: Bool,
        isOffline: Bool,
        failure: SheetListFailure?,
        what: String,
        computer: String,
        language: AppLanguage,
        isPhoneOffline: Bool = false
    ) -> SheetListState {
        let offlineNote = PocketIonComputerWords.isOffline(computer, language)
        let asksForSignIn = failure?.kind == .signIn && !isPhoneOffline
        let saysOffline = (isOffline || isPhoneOffline) && !asksForSignIn
        guard hasRows else {
            let title = PocketIonWords.couldnt(what, language)
            if isLoading { return SheetListState(body: .loading) }
            if saysOffline {
                return SheetListState(body: .failed(title: title, message: offlineNote))
            }
            if let failure {
                return SheetListState(
                    body: .failed(title: title, message: failure.message(computer: computer, language: language))
                )
            }
            return SheetListState(body: .empty)
        }

        let lastRow: LastRow? = if failure != nil && isLoading {
            .loading
        } else if saysOffline {
            .note(offlineNote)
        } else if let failure {
            .failed(
                asksForSignIn
                    ? failure.message(computer: computer, language: language)
                    : PocketIonWords.couldnt(what, language)
            )
        } else {
            nil
        }
        return SheetListState(body: .content, lastRow: lastRow)
    }
}
