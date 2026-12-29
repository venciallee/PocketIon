import Foundation

/// The shared core decides which computers' conversation lists are missing and pulls them again by itself.
/// Explicit user refreshes (such as pull-to-refresh or host menu Retry) still wake any paused computer right away.
extension AntigravitySessionStore {
    /// A refresh that is already on its way does not know that the user is waiting for it now.
    internal func resumePausedHosts(in scope: AgentsHostFilterScope) {
        switch scope {
        case .localHost(let id, _): kmpEngine?.notifyExplicitUserReconnect(hostId: id)
        case .allHosts: kmpEngine?.notifyExplicitUserReconnect(hostId: nil)
        case .antigravityCloud: break
        }
    }
}
