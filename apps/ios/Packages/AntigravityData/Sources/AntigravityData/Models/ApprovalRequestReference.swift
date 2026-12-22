import CryptoKit
import Foundation

/// Names the exact request a notification, Live Activity or Watch screen showed: who asked, at which
/// step, and for what. The surface sends it back, so a decision reaches that request or nothing at all.
/// A step number alone is not enough: the main agent and a subagent can both wait at the same number,
/// and a rewind reuses it.
public struct ApprovalRequestReference: Sendable, Equatable {
    public let targetCascadeId: String
    public let trajectoryId: String
    public let stepIndex: Int
    private let actionDigest: String
    private let detailDigests: [String]

    private static let separator: Character = "|"
    private static let detailSeparator: Character = ","
    private static let actionDigestLength = 32
    private static let detailDigestLength = 16

    public init(step: CascadeStep) {
        targetCascadeId = step.effectiveApprovalTargetCascadeId
        trajectoryId = step.isSubagentWaitingStep
            ? (step.sourceTrajectoryId?.trimmingCharacters(in: .whitespacesAndNewlines) ?? "")
            : ""
        stepIndex = step.sourceStepIndex ?? step.stepIndex
        actionDigest = Self.digestOfShownAction(step)
        detailDigests = Self.digestsOfDetails(step)
    }

    public init?(encoded: String?) {
        guard let parts = encoded?.split(separator: Self.separator, omittingEmptySubsequences: false),
              parts.count >= 5,
              let index = Int(parts[parts.count - 3]), index >= 0,
              parts[parts.count - 2].count == Self.actionDigestLength else { return nil }
        let target = parts.dropLast(4).joined(separator: String(Self.separator))
        guard !target.trimmingCharacters(in: .whitespaces).isEmpty else { return nil }
        targetCascadeId = target
        trajectoryId = String(parts[parts.count - 4])
        stepIndex = index
        actionDigest = String(parts[parts.count - 2])
        detailDigests = parts[parts.count - 1]
            .split(separator: Self.detailSeparator, omittingEmptySubsequences: false)
            .map(String.init)
    }

    public var encoded: String {
        let details = detailDigests.joined(separator: String(Self.detailSeparator))
        return [targetCascadeId, trajectoryId, String(stepIndex), actionDigest, details]
            .joined(separator: String(Self.separator))
    }

    public func matches(_ step: CascadeStep) -> Bool {
        guard step.isWaitingForUser else { return false }
        let other = Self(step: step)
        return stepIndex == other.stepIndex
            && actionDigest == other.actionDigest
            && hasSameDetails(as: other)
            && hasSameAsker(as: other)
    }

    /// Whether `step` is proof that something else now waits at the step of this request.
    func isContradicted(by step: CascadeStep) -> Bool {
        let other = Self(step: step)
        return step.isWaitingForUser && stepIndex == other.stepIndex
            && hasSameAsker(as: other) && namesAnotherAction(than: other)
    }

    private func hasSameAsker(as other: Self) -> Bool {
        (targetCascadeId == other.targetCascadeId
            || AntigravityCloudDetector.matchesCascadeIdentifier(targetCascadeId, other.targetCascadeId))
            && (trajectoryId.isEmpty || other.trajectoryId.isEmpty || trajectoryId == other.trajectoryId)
    }

    private func namesAnotherAction(than other: Self) -> Bool {
        let known = zip(detailDigests, other.detailDigests).filter { !$0.isEmpty && !$1.isEmpty }
        return !hasSameDetails(as: other)
            || (known.isEmpty && detailDigests.contains { !$0.isEmpty } && other.detailDigests.contains { !$0.isEmpty })
    }

    /// A summary can leave out a detail that the full step has, so only two known values can differ.
    private func hasSameDetails(as other: Self) -> Bool {
        detailDigests.count == other.detailDigests.count
            && zip(detailDigests, other.detailDigests).allSatisfy { $0.isEmpty || $1.isEmpty || $0 == $1 }
    }

    /// Presents a step read from the asking conversation the way `ownerCascadeId` lists it.
    func listed(by ownerCascadeId: String, _ live: CascadeStep) -> CascadeStep {
        guard targetCascadeId != ownerCascadeId else { return live }
        var step = live
        step.cascadeId = ownerCascadeId
        step.sourceCascadeId = targetCascadeId
        step.sourceTrajectoryId = trajectoryId.isEmpty ? live.sourceTrajectoryId : trajectoryId
        step.sourceStepIndex = stepIndex
        return step
    }

    private static func digestOfShownAction(_ step: CascadeStep) -> String {
        let kind = step.effectiveRequestedInteraction.map { "\($0.kind)" } ?? ""
        let shown = WaitingInteractionPreviewFormatter.formatPreview(step: step, includeSubagentRole: false) ?? ""
        return digest("\(kind)\n\(shown)", length: actionDigestLength)
    }

    /// What the preview leaves out although it makes a different request; empty where the host did not say.
    private static func digestsOfDetails(_ step: CascadeStep) -> [String] {
        let request = step.effectiveRequestedInteraction
        let arguments = step.mcpToolCall?.argumentsPreview.trimmingCharacters(in: .whitespacesAndNewlines)
        let details: [String?] = [
            command(of: step),
            workingDirectory(of: step),
            request?.permission?.action,
            request?.permission?.target,
            request?.mcpServerName,
            request?.mcpToolName,
            arguments == "{}" ? nil : arguments,
            request?.executeUrl?.url,
            request?.workflowScript?.pythonScript
        ]
        return details.map { detail in
            let text = detail?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
            return text.isEmpty ? "" : digest(text, length: detailDigestLength)
        }
    }

    private static func digest(_ text: String, length: Int) -> String {
        let bytes = SHA256.hash(data: Data(text.utf8))
        return String(bytes.map { String(format: "%02x", $0) }.joined().prefix(length))
    }

    private static func command(of step: CascadeStep) -> String? {
        [
            step.effectiveRequestedInteraction?.runCommand?.proposedCommandLine,
            step.runCommand?.proposedCommandLine,
            step.runCommand?.commandLine
        ]
        .compactMap { $0?.trimmingCharacters(in: .whitespacesAndNewlines) }
        .first { !$0.isEmpty }
    }

    /// What the decoders fill in when a host does not name the folder.
    private static let foldersForUnknown: Set<String> = ["", "~", "/workspace"]

    private static func workingDirectory(of step: CascadeStep) -> String? {
        [step.effectiveRequestedInteraction?.runCommand?.cwd, step.runCommand?.cwd]
            .compactMap { $0?.trimmingCharacters(in: .whitespacesAndNewlines) }
            .first { !foldersForUnknown.contains($0) }
    }
}
