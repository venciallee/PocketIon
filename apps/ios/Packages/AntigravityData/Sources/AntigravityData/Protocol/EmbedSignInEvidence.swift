import Foundation

/// What the ways to one file said about the sign-in. It has expired only if one of them refused it and none accepted
/// it: "there is no such file" is said to a phone that is signed in.
internal struct EmbedSignInEvidence: Sendable {
    private var wasRefused = false
    private var wasAccepted = false

    init() {}

    mutating func accepted() {
        wasAccepted = true
    }

    mutating func failed(_ error: Error) {
        switch error as? AntigravityRPCError {
        case .unauthorized(let detail):
            refused(detail)
        case .httpError(let statusCode, let body):
            if statusCode == 401 || statusCode == 403 {
                refused(body)
            } else if ProtocolCompatibilityEngine.isResourceNotFoundResponse(statusCode: statusCode, body: body)
                || body.lowercased().contains("no such file") {
                accepted()
            }
        default:
            break
        }
    }

    mutating func answeredByCloud(_ result: AntigravityRPCClient.DirectOnePlatformUnaryResult) {
        switch result {
        case .ok:
            accepted()
        case .notFound(let detail):
            if !SAPISIDHashGenerator.isInvalidApiKeyError(statusCode: 400, responseBody: detail) {
                accepted()
            }
        case .unavailable(let reason):
            // A bare 403 is about the conversation or the account, not about the sign-in.
            if reason == "no-cookie"
                || reason.hasPrefix("auth-401")
                || (reason.hasPrefix("auth-403")
                    && AntigravityRPCClient.isExplicitSessionAuthExpired403Reason(reason)) {
                wasRefused = true
            }
        }
    }

    func throwIfExpired() throws {
        if wasRefused && !wasAccepted {
            throw AntigravityRPCError.unauthorized("Sign-in refused while reading a file (401/403)")
        }
    }

    private mutating func refused(_ detail: String) {
        if !SAPISIDHashGenerator.isInvalidApiKeyError(statusCode: 403, responseBody: detail) {
            wasRefused = true
        }
    }
}
