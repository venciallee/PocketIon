import Foundation

extension AntigravitySessionStore {
    /// The computer the open conversation runs on, for `PocketIonComputerWords`: the picked one when the
    /// conversation names none. Kotlin twin: `conversationComputerName`.
    public var conversationComputerName: String? {
        guard let summary = activeSummary else { return activeHost.hostname }
        if summary.isCloud { return "Cloud" }
        let origin = summary.originHostName?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
        return origin.isEmpty ? activeHost.hostname : origin
    }

    /// The same for an answer that may come after another conversation was opened: `nil`, it isn't certain any more.
    func conversationComputerName(of cascadeId: String) -> String? {
        cascadeId == activeCascadeId ? conversationComputerName : nil
    }
}
