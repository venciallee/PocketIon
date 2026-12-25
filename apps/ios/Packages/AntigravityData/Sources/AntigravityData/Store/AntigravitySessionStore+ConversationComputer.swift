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
}
