import Foundation

public extension WatchPendingApproval {
    /// The same request, also when the iPhone has sent it again.
    /// One page belongs to one request. An older iPhone doesn't name the request.
    var requestKey: String { requestId ?? id }

    func isSameRequest(as other: WatchPendingApproval) -> Bool {
        requestKey == other.requestKey
    }
}

public extension WatchCompanionSnapshot {
    /// After an answer: the request is gone, and the next one is what waits. `change` says how its conversation goes on.
    /// A conversation that has moved on by then, or that asks for the next thing already, stays as the iPhone says.
    func answering(_ approval: WatchPendingApproval, change: (inout WatchSessionSnapshot) -> Void) -> WatchCompanionSnapshot {
        var result = self
        result.sessions = sessions.map { session in
            guard session.cascadeId == approval.cascadeId, session.pendingApproval?.isSameRequest(as: approval) == true else {
                return session
            }
            var answered = session
            change(&answered)
            answered.pendingApproval = nil
            answered.need = nil
            return answered
        }
        if activeApproval?.isSameRequest(as: approval) ?? true {
            result.activeApproval = result.sessions
                .first { $0.status == .waitingApproval && $0.pendingApproval != nil }?.pendingApproval
        }
        return result
    }
}
