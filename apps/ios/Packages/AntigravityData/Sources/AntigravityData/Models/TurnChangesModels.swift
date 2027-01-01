import Foundation

/// Summary entry for a single non-artifact file modified during a conversation turn,
/// returned by `GetTurnDiff(stats_only = true)`.
public struct TurnChangeFileSummary: Hashable, Sendable, Identifiable {
    public let uri: String
    public let additions: Int
    public let deletions: Int
    public let hasLineCounts: Bool

    public var id: String { uri }

    public init(
        uri: String,
        additions: Int = 0,
        deletions: Int = 0,
        hasLineCounts: Bool? = nil
    ) {
        self.uri = uri
        self.additions = max(0, additions)
        self.deletions = max(0, deletions)
        self.hasLineCounts = hasLineCounts ?? (self.additions > 0 || self.deletions > 0)
    }

    /// Normalized workspace/local path without `file://` scheme or URI fragment.
    public var normalizedPath: String {
        Self.normalizeTurnChangeUri(uri)
    }

    /// Project-relative display path when `projectRoot` is known, otherwise `normalizedPath`.
    public func displayPath(projectRoot: String? = nil) -> String {
        Self.relativeTurnChangePath(normalizedPath, projectRoot: projectRoot)
    }

    /// File basename (never truncated in the changed-files list).
    public var fileName: String {
        let cleaned = normalizedPath.trimmingCharacters(in: CharacterSet(charactersIn: "/"))
        guard let slash = cleaned.lastIndex(of: "/") else { return cleaned }
        let next = cleaned.index(after: slash)
        return next < cleaned.endIndex ? String(cleaned[next...]) : cleaned
    }

    /// Parent directory relative to `projectRoot`, ending with `/` when non-empty.
    public func relativeFolder(projectRoot: String? = nil) -> String {
        let rel = displayPath(projectRoot: projectRoot)
            .trimmingCharacters(in: CharacterSet(charactersIn: "/"))
        guard let slash = rel.lastIndex(of: "/"), slash > rel.startIndex else { return "" }
        return String(rel[...slash])
    }

    internal static func normalizeTurnChangeUri(_ raw: String) -> String {
        var cleaned = raw.trimmingCharacters(in: .whitespacesAndNewlines)
        if let hashIdx = cleaned.firstIndex(of: "#"), hashIdx > cleaned.startIndex {
            cleaned = String(cleaned[..<hashIdx])
        }
        if cleaned.lowercased().hasPrefix("file://") {
            cleaned = String(cleaned.dropFirst("file://".count))
            if cleaned.hasPrefix("localhost/") {
                cleaned = String(cleaned.dropFirst("localhost".count))
            }
        }
        cleaned = cleaned.replacingOccurrences(of: "%20", with: " ")
            .replacingOccurrences(of: "\\", with: "/")
        return cleaned
    }

    internal static func relativeTurnChangePath(_ path: String, projectRoot: String?) -> String {
        let cleaned = path.trimmingCharacters(in: .whitespacesAndNewlines)
        guard let rawRoot = projectRoot?.trimmingCharacters(in: .whitespacesAndNewlines),
              !rawRoot.isEmpty else {
            return String(cleaned.drop(while: { $0 == "/" }))
        }
        let normRoot = normalizeTurnChangeUri(rawRoot).trimmingCharacters(in: CharacterSet(charactersIn: "/"))
        guard !normRoot.isEmpty else {
            return String(cleaned.drop(while: { $0 == "/" }))
        }
        let cleanedNoLeading = String(cleaned.drop(while: { $0 == "/" }))
        let prefix = normRoot + "/"
        if cleanedNoLeading.hasPrefix(prefix) {
            return String(cleanedNoLeading.dropFirst(prefix.count))
        }
        return cleanedNoLeading
    }
}

/// Lightweight per-turn changed files summary returned by `GetTurnDiff(stats_only = true)`.
///
/// Excludes all `is_artifact_file == true` entries. Stored independently from conversation-wide
/// `activeTurnDiffs` so the chat card never mutates Artifacts / Conversation Changes.
public struct TurnChangesSummary: Hashable, Sendable {
    public let cascadeId: String
    public let requestStepIndex: Int
    public let turnStartIndex: Int
    public let turnEndIndexExclusive: Int
    public let files: [TurnChangeFileSummary]
    public let totalAdditions: Int
    public let totalDeletions: Int

    public var fileCount: Int { files.count }
    public var isEmpty: Bool { files.isEmpty }

    /// Step index sent when fetching full file contents for this turn (`GetTurnDiff`).
    /// Prefers `turnStartIndex` when > 0, falling back to `requestStepIndex` so turn 0
    /// never serializes as proto3 default `0` (unset).
    public var reviewStepIndex: Int {
        if turnStartIndex > 0 { return turnStartIndex }
        if requestStepIndex > 0 { return requestStepIndex }
        return max(0, turnStartIndex)
    }

    public init(
        cascadeId: String,
        requestStepIndex: Int,
        turnStartIndex: Int? = nil,
        turnEndIndexExclusive: Int = 0,
        files: [TurnChangeFileSummary] = [],
        totalAdditions: Int? = nil,
        totalDeletions: Int? = nil
    ) {
        self.cascadeId = cascadeId
        self.requestStepIndex = requestStepIndex
        self.turnStartIndex = turnStartIndex ?? requestStepIndex
        self.turnEndIndexExclusive = turnEndIndexExclusive
        self.files = files
        self.totalAdditions = totalAdditions ?? files.reduce(0) { $0 + $1.additions }
        self.totalDeletions = totalDeletions ?? files.reduce(0) { $0 + $1.deletions }
    }
}

/// Scope passed to `TurnDiffReviewViewController` when opened from a turn's Changed Files card.
public struct TurnDiffReviewScope: Hashable, Sendable {
    public let cascadeId: String
    public let summary: TurnChangesSummary
    public let initialFocusFileUri: String?

    public var turnStepIndex: Int { summary.reviewStepIndex }

    public init(
        cascadeId: String,
        summary: TurnChangesSummary,
        initialFocusFileUri: String? = nil
    ) {
        self.cascadeId = cascadeId
        self.summary = summary
        self.initialFocusFileUri = initialFocusFileUri
    }
}

/// Scope-isolated lookup key for a turn's lightweight summary or full turn diff.
public struct TurnChangesKey: Hashable, Sendable {
    public let scopeKey: String
    public let cascadeId: String
    public let stepIndex: Int

    public init(scopeKey: String, cascadeId: String, stepIndex: Int) {
        self.scopeKey = scopeKey
        self.cascadeId = cascadeId
        self.stepIndex = stepIndex
    }
}

/// Cached outcome of `GetTurnDiff(stats_only = true)` for one ended turn.
public enum TurnChangesEntry: Hashable, Sendable {
    case loaded(TurnChangesSummary)
    case failed
}

/// Isolated full-content diff state for a single turn opened in `TurnDiffReviewViewController`.
public struct ScopedTurnDiffState: Equatable, Sendable {
    public var diffs: [FilePatchDiff]
    public var isLoading: Bool
    public var loadedFullTurn: Bool
    public var failure: DiffLoadFailure?

    public init(
        diffs: [FilePatchDiff] = [],
        isLoading: Bool = false,
        loadedFullTurn: Bool = false,
        failure: DiffLoadFailure? = nil
    ) {
        self.diffs = diffs
        self.isLoading = isLoading
        self.loadedFullTurn = loadedFullTurn
        self.failure = failure
    }
}

/// Anchor describing one completed turn eligible for a per-turn Changed Files card.
public struct TurnChangesAnchor: Hashable, Sendable {
    public let turnStartStepIndex: Int
    public let turnLastStepIndex: Int
    public let queryStepIndex: Int
    public let anchorStepId: String
    public let anchorStepIndex: Int
    public let hasEditOrCommand: Bool
    public let isLatestTurn: Bool
    public let turnKey: String

    public init(
        turnStartStepIndex: Int,
        turnLastStepIndex: Int,
        queryStepIndex: Int,
        anchorStepId: String,
        anchorStepIndex: Int,
        hasEditOrCommand: Bool,
        isLatestTurn: Bool,
        turnKey: String
    ) {
        self.turnStartStepIndex = turnStartStepIndex
        self.turnLastStepIndex = turnLastStepIndex
        self.queryStepIndex = queryStepIndex
        self.anchorStepId = anchorStepId
        self.anchorStepIndex = anchorStepIndex
        self.hasEditOrCommand = hasEditOrCommand
        self.isLatestTurn = isLatestTurn
        self.turnKey = turnKey
    }
}

/// Pure turn-boundary resolver identifying which completed turns should query and display
/// a Changed Files card (strict cross-platform parity with Kotlin `TurnChangesAnchorResolver`).
public enum TurnChangesAnchorResolver {
    public static func resolve(
        steps: [CascadeStep],
        isConversationRunning: Bool,
        isReadOnly: Bool = false
    ) -> [TurnChangesAnchor] {
        guard !isReadOnly, !steps.isEmpty else { return [] }

        var turns: [[CascadeStep]] = []
        var current: [CascadeStep] = []
        for step in steps {
            let isConfirmedUser = step.type == .userInput && !step.isQueuedInOutbox
            if isConfirmedUser {
                if !current.isEmpty {
                    turns.append(current)
                }
                current = [step]
            } else if !step.isQueuedInOutbox {
                current.append(step)
            }
        }
        if !current.isEmpty {
            turns.append(current)
        }
        guard !turns.isEmpty else { return [] }

        var anchors: [TurnChangesAnchor] = []
        let lastTurnIdx = turns.count - 1
        for (idx, turnSteps) in turns.enumerated() {
            let isLatest = idx == lastTurnIdx
            let agentSteps = turnSteps.filter { $0.type != .userInput }
            guard !agentSteps.isEmpty else { continue }

            let hasActiveStep = agentSteps.contains { step in
                !step.asksOnlyForReview && (
                    step.status == .inProgress
                        || step.status == .pending
                        || step.status == .waiting
                        || step.isWaitingForUser
                )
            }
            let hasPlanReviewPause = agentSteps.contains { $0.asksOnlyForReview }
            let isEnded = isLatest ? ((!isConversationRunning || hasPlanReviewPause) && !hasActiveStep) : true
            guard isEnded else { continue }

            let userStep = turnSteps.first(where: { $0.type == .userInput })
            let turnStartIdx = userStep?.stepIndex ?? turnSteps.first!.stepIndex
            let turnLastIdx = turnSteps.last!.stepIndex
            let queryStepIndex: Int
            if turnStartIdx > 0 {
                queryStepIndex = turnStartIdx
            } else if turnLastIdx > 0 {
                queryStepIndex = turnLastIdx
            } else {
                queryStepIndex = max(0, turnStartIdx)
            }

            let hasEditOrCommand = agentSteps.contains(where: stepHasEditOrCommand)

            let lastProse = agentSteps.last { step in
                (step.type == .plannerResponse || step.type == .notifyUser)
                    && !(step.plannerResponse?.response.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty ?? true)
            }
            guard let anchorStep = lastProse ?? agentSteps.last(where: { $0.hasRenderableChatContent }) else {
                continue
            }

            let turnKey = "s:\(turnStartIdx)-\(turnLastIdx):c:\(agentSteps.count)"
            anchors.append(
                TurnChangesAnchor(
                    turnStartStepIndex: turnStartIdx,
                    turnLastStepIndex: turnLastIdx,
                    queryStepIndex: queryStepIndex,
                    anchorStepId: anchorStep.id,
                    anchorStepIndex: anchorStep.stepIndex,
                    hasEditOrCommand: hasEditOrCommand,
                    isLatestTurn: isLatest,
                    turnKey: turnKey
                )
            )
        }
        return anchors
    }

    internal static func stepHasEditOrCommand(_ step: CascadeStep) -> Bool {
        if step.codeAction != nil || step.runCommand != nil { return true }
        if step.type == .codeAction || step.type == .runCommand || step.type == .commandStatus {
            return true
        }
        let tool = (step.mcpToolCall?.toolName ?? step.toolSummary)?
            .trimmingCharacters(in: .whitespacesAndNewlines)
            .lowercased() ?? ""
        guard !tool.isEmpty else { return false }
        return tool.contains("write")
            || tool.contains("edit")
            || tool.contains("replace")
            || tool.contains("patch")
            || tool.contains("command")
            || tool.contains("shell")
            || tool.contains("bash")
            || tool.contains("delete_file")
            || tool.contains("apply_diff")
    }
}

/// Shared EN/ZH formatting for the Turn Changed Files card, expanded file rows,
/// turn-scoped Review header, and VoiceOver labels.
public enum TurnChangesFormatting {
    public static let minusSign = "\u{2212}"

    public static func formatNumber(_ value: Int) -> String {
        let safe = max(0, value)
        let digits = String(safe)
        guard digits.count > 3 else { return digits }
        var out = ""
        out.reserveCapacity(digits.count + digits.count / 3)
        var rem = digits.count % 3
        if rem == 0 { rem = 3 }
        var idx = digits.startIndex
        let firstEnd = digits.index(idx, offsetBy: rem)
        out.append(contentsOf: digits[idx..<firstEnd])
        idx = firstEnd
        while idx < digits.endIndex {
            out.append(",")
            let next = digits.index(idx, offsetBy: 3)
            out.append(contentsOf: digits[idx..<next])
            idx = next
        }
        return out
    }

    public static func formatFilesChanged(_ count: Int, _ language: AppLanguage) -> String {
        let safe = max(0, count)
        let formatted = formatNumber(safe)
        return language.t(
            safe == 1 ? "\(formatted) file changed" : "\(formatted) files changed",
            "已更改 \(formatted) 个文件"
        )
    }

    public static func formatAdditions(_ additions: Int) -> String {
        "+\(formatNumber(additions))"
    }

    public static func formatDeletions(_ deletions: Int) -> String {
        "\(minusSign)\(formatNumber(deletions))"
    }

    public static func formatTurnReviewSubtitle(
        fileCount: Int,
        additions: Int,
        deletions: Int,
        language: AppLanguage
    ) -> String {
        let safe = max(0, fileCount)
        let formatted = formatNumber(safe)
        let filesPart = language.t(
            safe == 1 ? "\(formatted) file" : "\(formatted) files",
            "\(formatted) 个文件"
        )
        return "\(filesPart) · \(formatAdditions(additions)) \(formatDeletions(deletions))"
    }

    public static func formatAccessibilityHeader(
        fileCount: Int,
        additions: Int,
        deletions: Int,
        language: AppLanguage
    ) -> String {
        let filesText = formatFilesChanged(fileCount, language)
        let addText = formatNumber(additions)
        let delText = formatNumber(deletions)
        return language.t(
            "\(filesText), \(addText) \(additions == 1 ? "addition" : "additions"), \(delText) \(deletions == 1 ? "deletion" : "deletions")",
            "\(filesText)，新增 \(addText) 行，删除 \(delText) 行"
        )
    }

    public static func formatAccessibilityExpandState(_ expanded: Bool, _ language: AppLanguage) -> String {
        expanded ? language.t("Expanded", "已展开") : language.t("Collapsed", "已收起")
    }

    public static func formatAccessibilityFileRow(
        fileName: String,
        folder: String,
        additions: Int,
        deletions: Int,
        hasLineCounts: Bool,
        language: AppLanguage
    ) -> String {
        let cleanFolder = folder.trimmingCharacters(in: .whitespacesAndNewlines)
            .trimmingCharacters(in: CharacterSet(charactersIn: "/"))
        var parts: [String] = [fileName]
        if !cleanFolder.isEmpty {
            parts.append(cleanFolder)
        }
        if hasLineCounts {
            let addText = formatNumber(additions)
            let delText = formatNumber(deletions)
            parts.append(
                language.t(
                    "\(addText) \(additions == 1 ? "addition" : "additions"), \(delText) \(deletions == 1 ? "deletion" : "deletions")",
                    "新增 \(addText) 行，删除 \(delText) 行"
                )
            )
        }
        return parts.joined(separator: language.t(", ", "，"))
    }
}

/// Quantized top/bottom fade edge visibility for the expanded Changed Files list so scroll
/// callbacks only invalidate SwiftUI state when an edge crosses its visibility threshold.
public struct TurnChangesScrollFadeEdges: Equatable, Sendable {
    public let showTop: Bool
    public let showBottom: Bool

    public static let none = TurnChangesScrollFadeEdges(showTop: false, showBottom: false)

    public init(showTop: Bool, showBottom: Bool) {
        self.showTop = showTop
        self.showBottom = showBottom
    }
}

/// Deterministic height and fade calculations for the inline expanded Changed Files list.
/// Prevents two-pass `nil -> maxHeight -> actualHeight` ScrollView overshoots inside UIKit
/// self-sizing `UIHostingConfiguration` cells.
public enum TurnChangesListLayoutMetrics {
    /// Matches `MarkdownSurfaceRow`'s `60pt` minimum row height.
    public static let standardRowMinHeight: Double = 60
    /// Conservative single-row estimate at Accessibility Dynamic Type sizes.
    public static let accessibilityRowEstimatedHeight: Double = 96
    /// Hairline divider allowance between rows (`0` for a single file).
    public static let dividerHeight: Double = 1
    /// At `5+` rows (`5 * 60 = 300pt > 274pt`), the list is guaranteed to fill `Changes.list`.
    public static let scrollThresholdCount: Int = 5

    public static func initialViewportHeight(
        fileCount: Int,
        isAccessibilityText: Bool,
        maxHeight: Double
    ) -> Double {
        guard fileCount > 0, maxHeight > 0 else { return 0 }
        if fileCount >= scrollThresholdCount {
            return maxHeight
        }
        let rowHeight = isAccessibilityText ? accessibilityRowEstimatedHeight : standardRowMinHeight
        let dividers = Double(max(0, fileCount - 1)) * dividerHeight
        return min(maxHeight, Double(fileCount) * rowHeight + dividers)
    }

    public static func resolvedViewportHeight(
        fileCount: Int,
        measuredContentHeight: Double,
        isAccessibilityText: Bool,
        maxHeight: Double
    ) -> Double {
        guard fileCount > 0, maxHeight > 0 else { return 0 }
        if fileCount >= scrollThresholdCount {
            return maxHeight
        }
        if measuredContentHeight > 0.5 {
            return min(measuredContentHeight, maxHeight)
        }
        return initialViewportHeight(
            fileCount: fileCount,
            isAccessibilityText: isAccessibilityText,
            maxHeight: maxHeight
        )
    }

    public static func fadeEdges(
        contentHeight: Double,
        viewportHeight: Double,
        scrollOffsetY: Double,
        maxHeight: Double
    ) -> TurnChangesScrollFadeEdges {
        let hasOverflow = contentHeight > maxHeight + 1
        guard hasOverflow else { return .none }
        let effectiveViewport = viewportHeight > 0 ? viewportHeight : maxHeight
        let showTop = scrollOffsetY > 2
        let showBottom = (contentHeight - scrollOffsetY - effectiveViewport) > 2
        return TurnChangesScrollFadeEdges(showTop: showTop, showBottom: showBottom)
    }
}

