import Foundation

/// Why iPhone could not load a conversation the Watch asked for.
/// Sent back so the Watch can say so instead of showing an empty conversation.
public enum WatchDetailFailure: String, ResilientStringEnum, CaseIterable {
    case phoneOffline
    case hostOffline
    case signInRequired
    case temporary

    public static var unknownFallback: WatchDetailFailure { .temporary }

    /// Only a passing failure is worth asking again without the user.
    public var allowsAutomaticRetry: Bool { self == .temporary }

    init(_ error: Error) {
        switch error {
        case AntigravityRPCError.unauthorized: self = .signInRequired
        case AntigravityRPCError.httpError(let code, _) where code == 401 || code == 403: self = .signInRequired
        default: self = .temporary
        }
    }
}

/// What happened to an Allow or Deny pressed on the Watch.
public enum WatchApprovalOutcome: Sendable, Equatable {
    case resolved
    /// The request is no longer waiting. Says nothing about which answer won.
    case alreadySettled
    /// The write may have landed and its result cannot be read yet. Nothing more was sent.
    case unconfirmed
    /// Like `unconfirmed`, but iPhone has to sign in again before the result can be read.
    case signInRequired
    case notSent

    public var rejectionReason: String? {
        switch self {
        case .resolved: return nil
        case .alreadySettled: return "Already answered"
        case .unconfirmed: return "Unconfirmed · Checking"
        case .signInRequired: return "Sign in on iPhone"
        case .notSent: return "Not sent · Try again"
        }
    }
}
