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
    /// How many of the details, from the first, only name the kind of request.
    private static let kindDetails = 1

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

    /// Whether both ids name one request. The id from a summary can hold fewer details than the one from the full step.
    static func nameSameRequest(_ first: String, _ second: String) -> Bool {
        if first == second { return true }
        guard let one = Self(encoded: first), let other = Self(encoded: second) else { return false }
        return one.hasSameSlot(as: other) && !one.namesAnotherAction(than: other)
    }

    /// Whether `step` is proof that something else now waits at the step of this request.
    func isContradicted(by step: CascadeStep) -> Bool {
        let other = Self(step: step)
        return step.isWaitingForUser && hasSameSlot(as: other) && namesAnotherAction(than: other)
    }

    /// Whether `step` waits where this request does, for whatever reason.
    func waitsAtSameStep(as step: CascadeStep) -> Bool {
        step.isWaitingForUser && hasSameSlot(as: Self(step: step))
    }

    private func hasSameSlot(as other: Self) -> Bool {
        stepIndex == other.stepIndex && hasSameAsker(as: other)
    }

    private func hasSameAsker(as other: Self) -> Bool {
        (targetCascadeId == other.targetCascadeId
            || AntigravityCloudDetector.matchesCascadeIdentifier(targetCascadeId, other.targetCascadeId))
            && (trajectoryId.isEmpty || other.trajectoryId.isEmpty || trajectoryId == other.trajectoryId)
    }

    private func namesAnotherAction(than other: Self) -> Bool {
        !hasSameDetails(as: other) || sharesOnlyItsKind(with: other)
    }

    /// Both say what they are for, but in terms that can't be compared.
    private func sharesOnlyItsKind(with other: Self) -> Bool {
        let mine = detailDigests.dropFirst(Self.kindDetails)
        let theirs = other.detailDigests.dropFirst(Self.kindDetails)
        return mine.contains { !$0.isEmpty } && theirs.contains { !$0.isEmpty }
            && !zip(mine, theirs).contains { !$0.isEmpty && !$1.isEmpty }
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

    /// Everything that makes a different request, the kind first; empty where the host did not say. Every
    /// kind needs a detail here: without one, another request of that kind can't be told apart.
    private static func digestsOfDetails(_ step: CascadeStep) -> [String] {
        let request = step.effectiveRequestedInteraction
        let arguments = step.mcpToolCall?.argumentsPreview.trimmingCharacters(in: .whitespacesAndNewlines)
        let details: [String?] = [
            request?.kind.rawValue,
            command(of: step),
            workingDirectory(of: step),
            request?.permission?.action,
            request?.permission?.target,
            request?.permission.flatMap { $0.action == "search" ? $0.reason : nil },
            name(request?.mcpServerName, step.mcpToolCall?.serverName),
            name(request?.mcpToolName, step.mcpToolCall?.toolName),
            arguments == "{}" ? nil : arguments,
            request?.executeUrl?.url,
            request?.workflowScript?.pythonScript,
            path(of: request),
            request?.downloadUrl?.url,
            request?.browserUpload?.fileNames.joined(separator: "\n"),
            request?.askQuestion?.question,
            textOfPlainRequest(step)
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

    /// What the decoders fill in when a host does not name the server or the tool.
    private static let namesForUnknown: Set<String> = ["", "mcp-server", "invoke_tool", "mcp", "tool"]

    private static func name(_ requested: String?, _ called: String?) -> String? {
        [requested, called]
            .compactMap { $0?.trimmingCharacters(in: .whitespacesAndNewlines) }
            .first { !namesForUnknown.contains($0) }
    }

    private static func path(of request: RequestedInteraction?) -> String? {
        guard var path = request?.filePermission?.absolutePathUri.trimmingCharacters(in: .whitespacesAndNewlines) else {
            return nil
        }
        if path.hasPrefix("file://") { path.removeFirst("file://".count) }
        while path.hasSuffix("/") { path.removeLast() }
        return path
    }

    /// The host's own words, for the kinds of request that have nothing but them.
    private static func textOfPlainRequest(_ step: CascadeStep) -> String? {
        guard let request = step.requestedInteraction, request.kind != .mcp, request.runCommand == nil,
              request.permission == nil, request.filePermission == nil, request.askQuestion == nil,
              request.executeUrl == nil, request.downloadUrl == nil, request.browserUpload == nil,
              request.workflowScript == nil else { return nil }
        return request.rawSummary
    }

    fileprivate static func command(of step: CascadeStep) -> String? {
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

extension CascadeStep {
    /// Whether the host itself notices that the answer is for another request: it is sent the command or the
    /// chosen options along with the decision.
    var isComparedByHost: Bool {
        switch effectiveRequestedInteraction?.kind {
        case .askQuestion, .elicitation: true
        case .runCommand: ApprovalRequestReference.command(of: self) != nil
        default: false
        }
    }
}
