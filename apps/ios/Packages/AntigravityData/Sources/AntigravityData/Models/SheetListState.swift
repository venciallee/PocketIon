import Foundation

/// Why a list didn't come. `nil` in its place: it came, or the computer has no such list.
public struct SheetListFailure: Sendable, Equatable {
    public enum Kind: Sendable, Equatable {
        /// Timed out, or the connection broke.
        case noAnswer
        /// HTTP 401/403: the computer rejected this session.
        case signIn
        case other
    }

    public var kind: Kind
    /// What the computer said. Only `.other` shows it.
    public var detail: String

    public init(kind: Kind, detail: String = "") {
        self.kind = kind
        self.detail = detail
    }

    /// The sentence under the title.
    public func message(computer: String, language: AppLanguage) -> String {
        let name = SheetListState.name(of: computer, language)
        switch kind {
        case .signIn:
            return language.t("Sign in again on \(name), then retry.", "请在 \(name) 上重新登录，然后重试。")
        case .other:
            let said = detail.trimmingCharacters(in: .whitespacesAndNewlines)
            return said.isEmpty ? PocketIonWords.didntAnswer(name, language) : said
        case .noAnswer:
            return PocketIonWords.didntAnswer(name, language)
        }
    }

    /// `nil` for a computer that is too old to have this list. A cancelled request is no failure either: leave what is
    /// shown as it is and don't ask here (`isCancellation`).
    public static func from(_ error: any Error) -> SheetListFailure? {
        let detail = error.localizedDescription
        guard let rpcError = error as? AntigravityRPCError else {
            return SheetListFailure(kind: .noAnswer, detail: detail)
        }
        switch rpcError {
        case .unauthorized, .httpError(statusCode: 401, body: _), .httpError(statusCode: 403, body: _):
            return SheetListFailure(kind: .signIn, detail: detail)
        case _ where ProtocolCompatibilityEngine.isMethodUnimplementedError(rpcError):
            return nil
        case .httpError(let code, _) where Self.noAnswerCodes.contains(code):
            return SheetListFailure(kind: .noAnswer, detail: detail)
        default:
            return SheetListFailure(kind: .other, detail: detail)
        }
    }

    public static func isCancellation(_ error: any Error) -> Bool {
        error is CancellationError || (error as? URLError)?.code == .cancelled
    }

    /// -1: the connection broke.
    private static let noAnswerCodes: Set<Int> = [-1, 408, 502, 503, 504]
}

/// What a sheet with a list shows, the same for every list (`v2-ds-sheets`). Kotlin has the same rules in
/// `SheetListState.kt`. What is there stays: a list that can't refresh keeps its rows and says so in its last one.
public struct SheetListState: Sendable, Equatable {
    public enum Body: Sendable, Equatable {
        /// Grey rows, at once.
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
    ///   - failure: how the last load ended. Keep it until the next one has ended.
    ///   - what: for "Couldn't …": "load artifacts", "加载产物".
    public static func of(
        hasRows: Bool,
        isLoading: Bool,
        isOffline: Bool,
        failure: SheetListFailure?,
        what: String,
        computer: String,
        language: AppLanguage
    ) -> SheetListState {
        let name = name(of: computer, language)
        guard hasRows else {
            let title = PocketIonWords.couldnt(what, language)
            if isLoading { return SheetListState(body: .loading) }
            if isOffline {
                return SheetListState(body: .failed(title: title, message: PocketIonWords.isOffline(name, language)))
            }
            if let failure {
                return SheetListState(
                    body: .failed(title: title, message: failure.message(computer: name, language: language))
                )
            }
            return SheetListState(body: .empty)
        }

        let lastRow: LastRow? = if failure != nil && isLoading {
            .loading
        } else if isOffline {
            .note(PocketIonWords.isOffline(name, language))
        } else if let failure {
            .failed(
                failure.kind == .signIn
                    ? failure.message(computer: name, language: language)
                    : PocketIonWords.couldnt(what, language)
            )
        } else {
            nil
        }
        return SheetListState(body: .content, lastRow: lastRow)
    }

    static func name(of computer: String, _ language: AppLanguage) -> String {
        let name = computer.trimmingCharacters(in: .whitespacesAndNewlines)
        return name.isEmpty ? language.t("The computer", "电脑") : name
    }
}
