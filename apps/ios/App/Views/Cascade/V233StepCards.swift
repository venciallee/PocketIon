import SwiftUI
import AntigravityData
#if canImport(UIKit)
import UIKit
#endif

// MARK: - Deterministic Client-Side Command Risk Analyzer (Boards 038, 039, 040, 157)

internal struct CommandRiskToken: Hashable, Sendable {
    let token: String
    let isCritical: Bool
}

internal struct CommandRiskReason: Identifiable, Hashable, Sendable {
    let id: String
    let slot: PocketIonAccentSlot
    let iconName: String
    let title: String
    let detail: String
}

internal enum CommandRiskAnalyzer {
    private struct Rule {
        let needle: String
        let displayToken: String
        let isCritical: Bool
        let category: String
    }

    private static let rules: [Rule] = [
        Rule(needle: "rm -rf", displayToken: "rm -rf", isCritical: true, category: "delete"),
        Rule(needle: "rm -r ", displayToken: "rm -r", isCritical: true, category: "delete"),
        Rule(needle: "rm -fr", displayToken: "rm -fr", isCritical: true, category: "delete"),
        Rule(needle: "git reset --hard", displayToken: "git reset --hard", isCritical: true, category: "git-destructive"),
        Rule(needle: "git push --force", displayToken: "git push --force", isCritical: true, category: "git-destructive"),
        Rule(needle: "git push -f", displayToken: "git push -f", isCritical: true, category: "git-destructive"),
        Rule(needle: "chmod 777", displayToken: "chmod 777", isCritical: true, category: "privilege"),
        Rule(needle: "mkfs", displayToken: "mkfs", isCritical: true, category: "delete"),
        Rule(needle: "dd if=", displayToken: "dd if=", isCritical: true, category: "delete"),
        Rule(needle: "--network host", displayToken: "--network host", isCritical: false, category: "network"),
        Rule(needle: "--network=host", displayToken: "--network=host", isCritical: false, category: "network"),
        Rule(needle: "--privileged", displayToken: "--privileged", isCritical: true, category: "privilege"),
        Rule(needle: "sudo ", displayToken: "sudo", isCritical: true, category: "privilege"),
        Rule(needle: "curl ", displayToken: "curl", isCritical: false, category: "network"),
        Rule(needle: "wget ", displayToken: "wget", isCritical: false, category: "network"),
        Rule(needle: "ssh ", displayToken: "ssh", isCritical: false, category: "network"),
        Rule(needle: "scp ", displayToken: "scp", isCritical: false, category: "network"),
        Rule(needle: "docker run", displayToken: "docker run", isCritical: false, category: "container"),
        Rule(needle: "chmod ", displayToken: "chmod", isCritical: false, category: "privilege"),
        Rule(needle: "chown ", displayToken: "chown", isCritical: false, category: "privilege"),
    ]

    static func detectTokens(in command: String) -> [CommandRiskToken] {
        guard !command.isEmpty else { return [] }
        let lower = command.lowercased()
        var found: [CommandRiskToken] = []
        var seen: Set<String> = []
        for rule in rules {
            if lower.contains(rule.needle), !seen.contains(rule.displayToken) {
                seen.insert(rule.displayToken)
                found.append(CommandRiskToken(token: rule.displayToken, isCritical: rule.isCritical))
            }
        }
        return found
    }

    static func riskReasons(in command: String, secondaryNote: String?, lang: AppLanguage) -> [CommandRiskReason] {
        let tokens = detectTokens(in: command)
        let lower = command.lowercased()
        var reasons: [CommandRiskReason] = []
        var addedCategories: Set<String> = []

        if tokens.contains(where: { $0.token == "--network host" || $0.token == "--network=host" || $0.token == "curl" || $0.token == "wget" || $0.token == "ssh" || $0.token == "scp" }) {
            addedCategories.insert("network")
            let networkTokens = tokens
                .filter { ["--network host", "--network=host", "curl", "wget", "ssh", "scp"].contains($0.token) }
                .map(\.token)
                .joined(separator: ", ")
            let detail: String = {
                if let hostMatch = extractFirstURLHost(in: command) {
                    return lang.t("Accesses network (\(networkTokens)) · \(hostMatch)", "访问网络（\(networkTokens)）· \(hostMatch)")
                }
                return lang.t("Uses network access (\(networkTokens))", "使用网络访问（\(networkTokens)）")
            }()
            reasons.append(
                CommandRiskReason(
                    id: "risk-network",
                    slot: .amber,
                    iconName: "globe",
                    title: lang.t("Network", "网络访问"),
                    detail: detail
                )
            )
        }

        if tokens.contains(where: { $0.token.hasPrefix("rm ") || $0.token == "mkfs" || $0.token == "dd if=" }) {
            addedCategories.insert("delete")
            let targetHint = extractRmTarget(in: command)
            let detail = targetHint.map {
                lang.t("Removes \($0)", "删除 \($0)")
            } ?? lang.t("Deletes files on the connected host", "在已连接主机上删除文件")
            reasons.append(
                CommandRiskReason(
                    id: "risk-delete",
                    slot: .coral,
                    iconName: "xmark",
                    title: lang.t("Deletes files", "删除文件"),
                    detail: detail
                )
            )
        }

        if tokens.contains(where: { $0.token.hasPrefix("git ") }) {
            addedCategories.insert("git-destructive")
            let matched = tokens.first(where: { $0.token.hasPrefix("git ") })?.token ?? "git"
            reasons.append(
                CommandRiskReason(
                    id: "risk-git",
                    slot: .coral,
                    iconName: "arrow.triangle.branch",
                    title: lang.t("Destructive Git action", "破坏性 Git 操作"),
                    detail: lang.t("Runs \(matched) on the repository", "在仓库中执行 \(matched)")
                )
            )
        }

        if tokens.contains(where: { ["sudo", "--privileged", "chmod 777", "chmod", "chown"].contains($0.token) }) {
            addedCategories.insert("privilege")
            let matched = tokens.first(where: { ["sudo", "--privileged", "chmod 777", "chmod", "chown"].contains($0.token) })?.token ?? "sudo"
            reasons.append(
                CommandRiskReason(
                    id: "risk-privilege",
                    slot: .amber,
                    iconName: "exclamationmark.triangle.fill",
                    title: lang.t("Elevated privileges", "高权限操作"),
                    detail: lang.t("Contains \(matched)", "包含 \(matched)")
                )
            )
        }

        if lower.contains("docker run"), !addedCategories.contains("network") {
            reasons.append(
                CommandRiskReason(
                    id: "risk-container",
                    slot: .amber,
                    iconName: "shippingbox.fill",
                    title: lang.t("Runs container", "运行容器"),
                    detail: lang.t("Executes a Docker container on the host", "在主机上执行 Docker 容器")
                )
            )
        }

        if let note = secondaryNote?.trimmingCharacters(in: .whitespacesAndNewlines), !note.isEmpty {
            reasons.append(
                CommandRiskReason(
                    id: "risk-host-note",
                    slot: .amber,
                    iconName: "shield.lefthalf.filled",
                    title: lang.t("Host policy", "主机策略"),
                    detail: note
                )
            )
        }

        if reasons.isEmpty {
            reasons.append(
                CommandRiskReason(
                    id: "risk-review-policy",
                    slot: .emerald,
                    iconName: "eye.fill",
                    title: lang.t("Request Review", "需要确认"),
                    detail: lang.t("Your current permission preset asks before running this command.", "当前权限策略要求在运行此命令前先经你确认。")
                )
            )
        }

        return reasons
    }

    static func highlightedCommand(_ command: String, fontSize: CGFloat = 12) -> AttributedString {
        var attributed = AttributedString(command)
        attributed.font = .system(size: fontSize, weight: .regular, design: .monospaced)
        attributed.foregroundColor = AntigravityTheme.inkLabel

        let tokens = detectTokens(in: command)
        guard !tokens.isEmpty else { return attributed }

        for risk in tokens {
            var searchStart = attributed.startIndex
            while searchStart < attributed.endIndex,
                  let range = attributed[searchStart..<attributed.endIndex].range(of: risk.token, options: .caseInsensitive) {
                if risk.isCritical {
                    attributed[range].foregroundColor = PocketIonAccentSlot.coral.textColor
                    attributed[range].backgroundColor = PocketIonAccentSlot.coral.swatchColor.opacity(0.22)
                } else {
                    attributed[range].foregroundColor = PocketIonAccentSlot.amber.textColor
                    attributed[range].backgroundColor = PocketIonAccentSlot.amber.swatchColor.opacity(0.20)
                }
                searchStart = range.upperBound
            }
        }
        return attributed
    }

    private static func extractFirstURLHost(in command: String) -> String? {
        for scheme in ["https://", "http://"] {
            if let range = command.range(of: scheme) {
                let tail = command[range.upperBound...]
                let host = tail.prefix { ch in
                    !ch.isWhitespace && ch != "/" && ch != "'" && ch != "\"" && ch != "\\" && ch != ";"
                }
                if !host.isEmpty {
                    return String(host)
                }
            }
        }
        return nil
    }

    private static func extractRmTarget(in command: String) -> String? {
        let lower = command.lowercased()
        for flag in ["rm -rf ", "rm -fr ", "rm -r "] {
            if let range = lower.range(of: flag) {
                let offset = lower.distance(from: lower.startIndex, to: range.upperBound)
                let idx = command.index(command.startIndex, offsetBy: offset)
                let rest = command[idx...].trimmingCharacters(in: .whitespaces)
                let target = rest.prefix { !$0.isWhitespace && $0 != ";" && $0 != "&" && $0 != "|" }
                if !target.isEmpty {
                    return String(target)
                }
            }
        }
        return nil
    }
}

// MARK: - UE v3 Plain Process Rows (Subagent, Workflow, Swarm & Ask History)

/// Shared plain grey process-layer row (`v2_process.py` `row()`):
/// 13pt secondary/muted text, 28pt min height, optional trailing muted chevron,
/// zero card fill, zero border, zero icon badge, and zero per-step clock.
private struct ProcessPlainSentenceRow: View {
    let text: String
    var textColor: Color = AntigravityTheme.inkSecondary
    var showsChevron: Bool = true
    var isChevronExpanded: Bool = false

    var body: some View {
        HStack(alignment: .center, spacing: 8) {
            Text(text)
                .font(.system(size: 13, weight: .regular))
                .foregroundStyle(textColor)
                .lineLimit(2)
                .multilineTextAlignment(.leading)
                .fixedSize(horizontal: false, vertical: true)
            if showsChevron {
                Spacer(minLength: 4)
                Image(systemName: "chevron.right")
                    .font(.system(size: 11, weight: .medium))
                    .foregroundStyle(AntigravityTheme.inkMuted)
                    .rotationEffect(.degrees(isChevronExpanded ? 90 : 0))
            }
        }
        .padding(.vertical, 4)
        .frame(maxWidth: .infinity, minHeight: 28, alignment: .leading)
        .contentShape(Rectangle())
    }
}

internal struct SubagentStepCardView: View {
    let subagent: SubagentPayload
    let onStop: () -> Void
    var agentCount: Int = 1
    var doneCountOverride: Int? = nil
    var onOpenActivity: (() -> Void)? = nil
    @Environment(\.appLanguage) private var lang
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @State private var isExpanded: Bool = false

    private var isRunning: Bool {
        subagent.status == .inProgress || subagent.status == .waiting
    }

    private var totalCount: Int {
        max(1, agentCount)
    }

    private var doneCount: Int {
        if let doneCountOverride {
            return max(0, min(totalCount, doneCountOverride))
        }
        return subagent.status == .done ? 1 : 0
    }

    private var sentenceText: String {
        let total = totalCount
        let done = doneCount
        if total == 1 {
            return lang.t(
                "1 agent split the work · \(done) done",
                "1 位代理协作 · 已完成 \(done) 项"
            )
        }
        return lang.t(
            "\(total) agents split the work · \(done) done",
            "\(total) 位代理协作 · 已完成 \(done) 项"
        )
    }

    var body: some View {
        VStack(alignment: .leading, spacing: 0) {
            Button {
                AntigravityHaptics.selection()
                if let onOpenActivity {
                    onOpenActivity()
                } else {
                    let anim = isExpanded
                        ? AntigravityMotion.collapseHeight(reduceMotion: reduceMotion)
                        : AntigravityMotion.expandHeight(reduceMotion: reduceMotion)
                    withAnimation(anim) {
                        isExpanded.toggle()
                    }
                }
            } label: {
                ProcessPlainSentenceRow(
                    text: sentenceText,
                    showsChevron: true,
                    isChevronExpanded: onOpenActivity == nil && isExpanded
                )
            }
            .buttonStyle(.plain)
            .accessibilityIdentifier("row-subagent-step-\(subagent.subagentId)")

            if onOpenActivity == nil && isExpanded {
                VStack(alignment: .leading, spacing: 6) {
                    let roleTitle = subagent.role.trimmingCharacters(in: .whitespacesAndNewlines)
                    if !roleTitle.isEmpty {
                        Text("\(roleTitle) · \(subagent.typeName) · \(subagent.modelLabel)")
                            .font(.system(size: 12, design: .monospaced))
                            .foregroundStyle(AntigravityTheme.inkMuted)
                            .fixedSize(horizontal: false, vertical: true)
                    } else {
                        Text("\(subagent.typeName) · \(subagent.modelLabel)")
                            .font(.system(size: 12, design: .monospaced))
                            .foregroundStyle(AntigravityTheme.inkMuted)
                            .fixedSize(horizontal: false, vertical: true)
                    }

                    let trimmedSummary = subagent.summary.trimmingCharacters(in: .whitespacesAndNewlines)
                    if !trimmedSummary.isEmpty {
                        Text(trimmedSummary)
                            .font(.system(size: 13))
                            .foregroundStyle(AntigravityTheme.inkSecondary)
                            .fixedSize(horizontal: false, vertical: true)
                    }

                    if isRunning {
                        Button(action: onStop) {
                            Text(lang.t("Stop subagent", "停止子代理"))
                                .font(.system(size: 12.5, weight: .medium))
                                .foregroundStyle(PocketIonAccentSlot.coral.textColor)
                        }
                        .buttonStyle(.plain)
                    }
                }
                .padding(.leading, 16)
                .padding(.bottom, 6)
                .transition(.opacity)
            }
        }
    }
}

internal struct DynamicWorkflowStepCardView: View {
    let workflow: DynamicWorkflowPayload
    var onOpenActivity: (() -> Void)? = nil
    @Environment(\.appLanguage) private var lang
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @State private var isExpanded: Bool = false

    private var workflowName: String {
        let phase = workflow.currentPhase.trimmingCharacters(in: .whitespacesAndNewlines)
        if !phase.isEmpty {
            return phase
        }
        let desc = workflow.description.trimmingCharacters(in: .whitespacesAndNewlines)
        if !desc.isEmpty {
            return desc
        }
        return lang.t("workflow", "工作流")
    }

    private var phaseCount: Int {
        max(1, workflow.phases.isEmpty ? workflow.totalAgents : workflow.phases.count)
    }

    private var sentenceText: String {
        let count = phaseCount
        let enPhases = count == 1 ? "1 phase" : "\(count) phases"
        return lang.t(
            "Ran the \(workflowName) workflow · \(enPhases)",
            "已运行 \(workflowName) 工作流 · \(count) 阶段"
        )
    }

    var body: some View {
        VStack(alignment: .leading, spacing: 0) {
            Button {
                AntigravityHaptics.selection()
                if let onOpenActivity {
                    onOpenActivity()
                } else {
                    let anim = isExpanded
                        ? AntigravityMotion.collapseHeight(reduceMotion: reduceMotion)
                        : AntigravityMotion.expandHeight(reduceMotion: reduceMotion)
                    withAnimation(anim) {
                        isExpanded.toggle()
                    }
                }
            } label: {
                ProcessPlainSentenceRow(
                    text: sentenceText,
                    showsChevron: true,
                    isChevronExpanded: onOpenActivity == nil && isExpanded
                )
            }
            .buttonStyle(.plain)
            .accessibilityIdentifier("row-workflow-step-\(workflow.workflowId)")

            if onOpenActivity == nil && isExpanded {
                VStack(alignment: .leading, spacing: 6) {
                    let desc = workflow.description.trimmingCharacters(in: .whitespacesAndNewlines)
                    if !desc.isEmpty {
                        Text(desc)
                            .font(.system(size: 13))
                            .foregroundStyle(AntigravityTheme.inkSecondary)
                            .fixedSize(horizontal: false, vertical: true)
                    }

                    ForEach(workflow.phases) { phase in
                        HStack(spacing: 8) {
                            ZStack {
                                Circle()
                                    .strokeBorder(AntigravityTheme.inkMuted, lineWidth: 1.3)
                                if phase.isCompleted {
                                    Image(systemName: "checkmark")
                                        .font(.system(size: 8, weight: .bold))
                                        .foregroundStyle(AntigravityTheme.inkMuted)
                                }
                            }
                            .frame(width: 14, height: 14)

                            Text(phase.name)
                                .font(.system(size: 12.5))
                                .foregroundStyle(
                                    phase.isCompleted
                                        ? AntigravityTheme.inkMuted
                                        : AntigravityTheme.inkSecondary
                                )
                                .fixedSize(horizontal: false, vertical: true)
                        }
                    }

                    if !workflow.pythonScript.isEmpty {
                        ScrollView(.horizontal, showsIndicators: false) {
                            Text(workflow.pythonScript)
                                .font(.system(size: 11, design: .monospaced))
                                .foregroundStyle(AntigravityTheme.inkMuted)
                                .textSelection(.enabled)
                                .padding(.horizontal, 10)
                                .padding(.vertical, 7)
                        }
                        .frame(maxWidth: .infinity, alignment: .leading)
                        .background(
                            AntigravityTheme.surfaceCodeBlock,
                            in: RoundedRectangle(cornerRadius: 10, style: .continuous)
                        )
                    }
                }
                .padding(.leading, 16)
                .padding(.bottom, 6)
                .transition(.opacity)
            }
        }
    }
}

internal struct SwarmStepCardView: View {
    let board: SwarmBoardPayload
    let onOpenBoard: () -> Void
    @Environment(\.appLanguage) private var lang

    private var totalCount: Int {
        board.members.count
    }

    private var doneCount: Int {
        board.members.filter { member in
            member.status == .done || member.status == .waiting
        }.count
    }

    private var sentenceText: String {
        let total = max(1, totalCount)
        let done = doneCount
        if total == 1 {
            return lang.t(
                "1 agent split the work · \(done) done",
                "1 位代理协作 · 已完成 \(done) 项"
            )
        }
        return lang.t(
            "\(total) agents split the work · \(done) done",
            "\(total) 位代理协作 · 已完成 \(done) 项"
        )
    }

    var body: some View {
        Button {
            AntigravityHaptics.selection()
            onOpenBoard()
        } label: {
            ProcessPlainSentenceRow(
                text: sentenceText,
                showsChevron: true
            )
        }
        .buttonStyle(.plain)
        .accessibilityIdentifier("row-swarm-step-\(board.swarmId)")
    }
}

/// Kind of resolved or desktop-only permission ask rendered in the process layer (UE v3 `v2-ios-steps-asks`).
public enum ProcessAskHistoryKind: Sendable, Equatable {
    case allowed(subject: String)
    case denied(subject: String)
    case desktopOnly
}

/// Plain grey process-layer sentence for ask history ("You allowed …", "You denied …",
/// "This ask can only be answered on your computer") with no card, border, or icon badge.
public struct ProcessAskHistoryRowView: View {
    public let kind: ProcessAskHistoryKind
    public let accessibilityId: String?
    public let onTap: (() -> Void)?
    @Environment(\.appLanguage) private var lang

    public init(
        kind: ProcessAskHistoryKind,
        accessibilityId: String? = nil,
        onTap: (() -> Void)? = nil
    ) {
        self.kind = kind
        self.accessibilityId = accessibilityId
        self.onTap = onTap
    }

    private var sentenceText: String {
        switch kind {
        case let .allowed(subject):
            let trimmed = subject.trimmingCharacters(in: .whitespacesAndNewlines)
            if trimmed.isEmpty {
                return lang.t("You allowed this request", "你已允许此请求")
            }
            return lang.t("You allowed \(trimmed)", "你已允许 \(trimmed)")
        case let .denied(subject):
            let trimmed = subject.trimmingCharacters(in: .whitespacesAndNewlines)
            if trimmed.isEmpty {
                return lang.t("You denied this request", "你已拒绝此请求")
            }
            return lang.t("You denied \(trimmed)", "你已拒绝 \(trimmed)")
        case .desktopOnly:
            return lang.t(
                "This ask can only be answered on your computer",
                "此请求只能在电脑上处理"
            )
        }
    }

    private var textColor: Color {
        switch kind {
        case .allowed, .denied:
            return AntigravityTheme.inkSecondary
        case .desktopOnly:
            return AntigravityTheme.inkMuted
        }
    }

    public var body: some View {
        let row = ProcessPlainSentenceRow(
            text: sentenceText,
            textColor: textColor,
            showsChevron: false
        )
        if let onTap {
            Button {
                AntigravityHaptics.selection()
                onTap()
            } label: {
                row
            }
            .buttonStyle(.plain)
            .accessibilityIdentifier(accessibilityId ?? "row-ask-history")
        } else {
            row
                .accessibilityIdentifier(accessibilityId ?? "row-ask-history")
        }
    }
}

internal struct McpToolStepCardView: View {
    let mcp: McpToolCallPayload
    @Environment(\.appLanguage) private var lang
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @State private var isExpanded: Bool = false

    private var trimmedArgs: String {
        let trimmed = mcp.argumentsPreview.trimmingCharacters(in: .whitespacesAndNewlines)
        return trimmed == "{}" ? "" : trimmed
    }

    private var subtitleText: String? {
        if !trimmedArgs.isEmpty {
            return trimmedArgs
        }
        return mcp.pluginName
    }

    private var hasExpandablePayload: Bool {
        !trimmedArgs.isEmpty || !(mcp.resultPreview?.isEmpty ?? true)
    }

    var body: some View {
        PocketIonGroupedCard(cornerRadius: PocketIonRadii.card) {
            VStack(alignment: .leading, spacing: 0) {
                Button {
                    guard hasExpandablePayload else { return }
                    AntigravityHaptics.selection()
                    let anim = isExpanded
                        ? AntigravityMotion.collapseHeight(reduceMotion: reduceMotion)
                        : AntigravityMotion.expandHeight(reduceMotion: reduceMotion)
                    withAnimation(anim) {
                        isExpanded.toggle()
                    }
                } label: {
                    PocketIonListRow(
                        leading: .badge(
                            systemName: "puzzlepiece.extension.fill",
                            slot: mcp.isError ? .coral : .cyan
                        ),
                        title: "\(mcp.serverName) · \(mcp.toolName)",
                        subtitle: subtitleText,
                        minHeight: PocketIonSpacing.streamCardMinHeight
                    ) {
                        Text(mcp.isError ? lang.t("Failed", "失败") : lang.t("Done", "完成"))
                            .pocketIonFont(.caption1, maxPointSize: 14)
                            .fontWeight(.semibold)
                            .foregroundStyle(
                                mcp.isError
                                    ? PocketIonAccentSlot.coral.textColor
                                    : PocketIonAccentSlot.emerald.textColor
                            )
                    }
                }
                .buttonStyle(.plain)

                if isExpanded, let res = mcp.resultPreview, !res.isEmpty {
                    PocketIonInsetDivider()
                    Text(res)
                        .pocketIonFont(.monoSmall, maxPointSize: 14)
                        .foregroundStyle(mcp.isError ? PocketIonAccentSlot.coral.textColor : AntigravityTheme.inkLabel)
                        .lineLimit(8)
                        .padding(PocketIonSpacing.s10)
                        .frame(maxWidth: .infinity, alignment: .leading)
                        .background(
                            AntigravityTheme.surfaceCodeBlock,
                            in: RoundedRectangle(cornerRadius: PocketIonRadii.codeBlock, style: .continuous)
                        )
                        .padding(.horizontal, PocketIonSpacing.s14)
                        .padding(.vertical, PocketIonSpacing.s10)
                        .transition(.opacity)
                }
            }
        }
    }
}

internal struct VoiceCallSummaryCardView: View {
    let summary: VoiceCallTranscriptSummary
    @Environment(\.appLanguage) private var lang
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @State private var isExpanded: Bool = false

    var body: some View {
        PocketIonDisclosureCard(
            isExpanded: $isExpanded,
            cornerRadius: PocketIonRadii.card
        ) {
            HStack(spacing: PocketIonSpacing.s12) {
                AntigravityIconBadge(systemName: "waveform", slot: .ionBlue)
                Text(summary.summaryText)
                    .pocketIonFont(.subheadSemibold, maxPointSize: 17)
                    .foregroundStyle(AntigravityTheme.inkReading)
                    .multilineTextAlignment(.leading)
            }
            .padding(.leading, PocketIonSpacing.s16)
            .padding(.vertical, PocketIonSpacing.s10)
        } expandedContent: {
            VStack(alignment: .leading, spacing: PocketIonSpacing.s6) {
                PocketIonInsetDivider()
                ForEach(summary.turns) { turn in
                    Text("\(turn.isUser ? lang.t("You", "我") : "Agent"): \(turn.transcript)")
                        .pocketIonFont(.footnote, maxPointSize: 15)
                        .foregroundStyle(AntigravityTheme.inkSecondary)
                }
                .padding(.leading, PocketIonSpacing.rowDividerInset)
                .padding(.trailing, PocketIonSpacing.s14)
                .padding(.vertical, PocketIonSpacing.s8)
            }
        }
    }
}

internal struct GitHubPRStatusPillsRow: View {
    let pullRequests: [GitHubPullRequestInfo]
    var onAppearPRs: () -> Void = {}
    var onOpenPR: (GitHubPullRequestInfo) -> Void = { _ in }

    @Environment(\.openURL) private var openURL

    private func slot(for state: GitHubPullRequestInfo.PRState) -> PocketIonAccentSlot {
        switch state {
        case .open: return .emerald
        case .merged: return .violet
        case .closed: return .coral
        case .draft, .unknown: return .neutral
        }
    }

    private func iconName(for state: GitHubPullRequestInfo.PRState) -> String {
        switch state {
        case .merged: return "arrow.triangle.merge"
        case .closed: return "xmark.circle"
        case .open, .draft, .unknown: return "arrow.triangle.pull"
        }
    }

    var body: some View {
        ScrollView(.horizontal, showsIndicators: false) {
            HStack(spacing: PocketIonSpacing.s8) {
                ForEach(pullRequests) { pr in
                    if let url = URL(string: pr.url) {
                        let accentSlot = slot(for: pr.state)
                        Button {
                            AntigravityHaptics.selection()
                            onOpenPR(pr)
                            openURL(url)
                        } label: {
                            HStack(spacing: PocketIonSpacing.s6) {
                                Image(systemName: iconName(for: pr.state))
                                    .font(.system(size: 11, weight: .semibold))
                                Text("\(pr.ownerRepo) #\(pr.number)")
                                    .pocketIonFont(.monoSmall, maxPointSize: 14)
                                    .fontWeight(.semibold)
                                if pr.state != .unknown {
                                    Text(pr.state.rawValue.uppercased())
                                        .pocketIonFont(.caption2Bold, maxPointSize: 12)
                                        .padding(.horizontal, 6)
                                        .padding(.vertical, 2)
                                        .background(accentSlot.softCarrierFill, in: Capsule())
                                }
                            }
                            .foregroundStyle(accentSlot.textColor)
                            .padding(.horizontal, PocketIonSpacing.s10)
                            .padding(.vertical, PocketIonSpacing.s6)
                            .background(AntigravityTheme.surfaceCard, in: Capsule())
                            .overlay(Capsule().stroke(accentSlot.swatchColor.opacity(0.30), lineWidth: 1))
                        }
                        .buttonStyle(.plain)
                    }
                }
            }
            .padding(.vertical, 1)
            .padding(.horizontal, 1)
        }
        .task(id: pullRequests.map(\.canonicalKey).joined(separator: ",")) {
            onAppearPRs()
        }
    }
}

// MARK: - Step Inline & Docked Approval Card (Boards 034, 035, 038, 039, 040, 077, 157)

public enum ApprovalCardPresentationStyle: Sendable, Equatable {
    /// Floating Liquid Glass dock above composer (`r=26`, `50pt` CTAs — Boards 034/035/038/039).
    case docked
    /// Solid grouped card inside transcript stream (`r=18`, `40pt` CTAs — Board 077).
    case inlineCard
}

public struct StepInlineApprovalCardView: View {
    @Bindable public var store: AntigravitySessionStore
    public let step: CascadeStep
    public let requested: RequestedInteraction
    public var presentationStyle: ApprovalCardPresentationStyle

    public init(
        store: AntigravitySessionStore,
        step: CascadeStep,
        requested: RequestedInteraction,
        presentationStyle: ApprovalCardPresentationStyle = .docked
    ) {
        self.store = store
        self.step = step
        self.requested = requested
        self.presentationStyle = presentationStyle
    }

    @Environment(\.colorScheme) private var colorScheme
    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    private var lang: AppLanguage { store.appearancePreferences.language }

    private struct CardDescriptor {
        let icon: String
        let slot: PocketIonAccentSlot
        let title: String
        let detail: String
        let secondaryNote: String?
        let supportsScopedAllow: Bool
        let isCommandApproval: Bool
    }

    @State private var isCommandExpanded: Bool = false
    @State private var isCommandDetailSheetPresented: Bool = false

    private var hostPresetSubtitle: String {
        let hostName = store.activeSummary?.originHostName ?? store.activeHost.hostname
        let preset = store.effectivePermissionPreset(for: step.cascadeId.isEmpty ? nil : step.cascadeId)
        let presetTitle: String = {
            switch preset {
            case .turbo: return lang.t("Turbo", "极速模式")
            case .auto: return lang.t("Auto", "自动模式")
            case .requestReview, .defaultPolicy, .inheritGlobal: return lang.t("Request Review", "需经确认")
            }
        }()
        if hostName.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
            return presetTitle
        }
        return "\(hostName) · \(presetTitle)"
    }

    private var descriptor: CardDescriptor {
        switch requested.kind {
        case .runCommand:
            let resolvedCmd = requested.runCommand?.proposedCommandLine
                ?? step.runCommand?.proposedCommandLine
                ?? step.runCommand?.commandLine
                ?? ""
            return CardDescriptor(
                icon: "terminal.fill",
                slot: .amber,
                title: lang.t("Run this command?", "运行此命令？"),
                detail: resolvedCmd.isEmpty
                    ? lang.t("Confirm pending terminal command", "确认待执行的终端命令")
                    : resolvedCmd,
                secondaryNote: nil,
                supportsScopedAllow: true,
                isCommandApproval: true
            )
        case .permission:
            let spec = requested.permission
            let action = spec?.action ?? "action"
            let lowerAction = action.lowercased()
            let target = spec?.target ?? "*"
            let allowScopes = (spec?.persistSuggestionType != .blocked)
            let isUnsandboxed = (lowerAction == "unsandboxed")
            let isCommand = (lowerAction == "command" || isUnsandboxed)
            let isFile = ApprovalDisplayFormatter.isFileAction(action)
            let icon: String = {
                if isUnsandboxed { return "exclamationmark.triangle.fill" }
                if isCommand { return "terminal.fill" }
                if lowerAction == "list_dir" || lowerAction == "create_directory" { return "folder.fill" }
                if isFile { return "doc.text.fill" }
                return "checkmark.shield.fill"
            }()
            let slot: PocketIonAccentSlot = {
                if isUnsandboxed || isCommand { return .amber }
                if isFile || lowerAction == "list_dir" || lowerAction == "create_directory" { return .neutral }
                return .ionBlue
            }()
            let title = ApprovalDisplayFormatter.permissionQuestionTitle(
                action: action,
                fallbackDescription: spec?.actionDescription,
                pluginName: spec?.pluginName,
                language: lang
            )
            let detail = ApprovalDisplayFormatter.formattedPermissionTarget(action: action, target: target)
            let cautionNote = isUnsandboxed
                ? lang.t(
                    "Confirm the command is safe to run outside the sandbox with full network and disk access.",
                    "请确认该命令安全，它将在沙箱外运行并拥有完整的网络与磁盘访问权限。"
                )
                : spec?.reason
            return CardDescriptor(
                icon: icon,
                slot: slot,
                title: title,
                detail: detail.isEmpty ? action : detail,
                secondaryNote: cautionNote,
                supportsScopedAllow: allowScopes,
                isCommandApproval: isCommand
            )
        case .filePermission:
            let rawPath = requested.filePermission?.absolutePathUri
                ?? step.viewFile?.fileUri
                ?? step.codeAction?.targetFileUri
                ?? ""
            let cleanedPath = ApprovalDisplayFormatter.abbreviateHomePath(rawPath)
            let isDir = requested.filePermission?.isDirectory ?? (step.type == .listDirectory)
            return CardDescriptor(
                icon: isDir ? "folder.fill" : "doc.text.fill",
                slot: .neutral,
                title: isDir
                    ? lang.t("Allow access to this folder?", "允许访问此文件夹？")
                    : lang.t("Allow access to this path?", "允许访问此路径？"),
                detail: cleanedPath.isEmpty
                    ? lang.t("Confirm access to workspace or external file", "确认访问工作区或外部文件")
                    : cleanedPath,
                secondaryNote: requested.filePermission?.blockReason,
                supportsScopedAllow: true,
                isCommandApproval: false
            )
        case .executeUrl, .openBrowserUrl, .browserAction, .executeBrowserJavascript,
             .captureBrowserScreenshot, .clickBrowserPixel, .openBrowserSetup, .confirmBrowserSetup:
            let domain = requested.executeUrl?.domain ?? lang.t("Browser", "浏览器")
            let detail = requested.executeUrl?.url
                ?? requested.rawSummary
                ?? lang.t("Allow agent to continue browser action", "允许 Agent 继续执行浏览器操作")
            return CardDescriptor(
                icon: "globe",
                slot: .emerald,
                title: lang.t("Allow browser action on \(domain)?", "允许在 \(domain) 执行浏览器操作？"),
                detail: detail.isEmpty ? lang.t("Allow agent to continue browser action", "允许 Agent 继续执行浏览器操作") : detail,
                secondaryNote: nil,
                supportsScopedAllow: true,
                isCommandApproval: false
            )
        case .downloadUrl:
            let file = requested.downloadUrl?.fileName ?? "file"
            let origin = requested.downloadUrl?.origin ?? ""
            return CardDescriptor(
                icon: "arrow.down.circle.fill",
                slot: .ionBlue,
                title: lang.t("Allow downloading \(file)?", "允许下载 \(file)？"),
                detail: lang.t("From \(origin) → \(requested.downloadUrl?.destinationFolder ?? "~/Downloads")", "从 \(origin) → \(requested.downloadUrl?.destinationFolder ?? "~/Downloads")"),
                secondaryNote: nil,
                supportsScopedAllow: true,
                isCommandApproval: false
            )
        case .browserUpload:
            let files = requested.browserUpload?.fileNames.joined(separator: ", ") ?? "files"
            return CardDescriptor(
                icon: "arrow.up.doc.fill",
                slot: .amber,
                title: lang.t("Allow uploading files?", "允许上传文件？"),
                detail: lang.t("Upload \(files) to \(requested.browserUpload?.origin ?? "site")", "上传 \(files) 至 \(requested.browserUpload?.origin ?? "站点")"),
                secondaryNote: nil,
                supportsScopedAllow: false,
                isCommandApproval: false
            )
        case .workflowScript:
            return CardDescriptor(
                icon: "sparkles",
                slot: .ionBlue,
                title: lang.t("Allow running workflow script?", "允许运行动态工作流脚本？"),
                detail: requested.workflowScript?.title ?? lang.t("Python orchestrator script", "Python 编排脚本"),
                secondaryNote: nil,
                supportsScopedAllow: false,
                isCommandApproval: false
            )
        case .mcp:
            let server = requested.mcpServerName ?? step.mcpToolCall?.serverName ?? "MCP"
            let tool = requested.mcpToolName ?? step.mcpToolCall?.toolName ?? "tool"
            return CardDescriptor(
                icon: "puzzlepiece.extension.fill",
                slot: .cyan,
                title: lang.t("Allow \(server) tool action?", "允许调用 \(server) 工具？"),
                detail: tool,
                secondaryNote: requested.rawSummary,
                supportsScopedAllow: true,
                isCommandApproval: false
            )
        case .sendCommandInput:
            let stdinText = requested.rawSummary ?? step.runCommand?.commandLine ?? lang.t("Send input to running terminal process", "向运行中的终端进程发送输入")
            return CardDescriptor(
                icon: "terminal.fill",
                slot: .amber,
                title: lang.t("Allow sending terminal input?", "允许发送终端输入？"),
                detail: stdinText,
                secondaryNote: nil,
                supportsScopedAllow: false,
                isCommandApproval: true
            )
        case .readUrlContent:
            return CardDescriptor(
                icon: "link",
                slot: .ionBlue,
                title: lang.t("Allow fetching this URL?", "允许读取此网页？"),
                detail: requested.rawSummary ?? lang.t("Allow agent to fetch external web content", "允许 Agent 读取外部网页内容"),
                secondaryNote: nil,
                supportsScopedAllow: true,
                isCommandApproval: false
            )
        case .deploy:
            return CardDescriptor(
                icon: "paperplane.fill",
                slot: .amber,
                title: lang.t("Allow this deployment?", "允许执行部署？"),
                detail: requested.rawSummary ?? lang.t("Allow agent to proceed with deployment", "允许 Agent 执行部署"),
                secondaryNote: nil,
                supportsScopedAllow: false,
                isCommandApproval: false
            )
        case .runExtensionCode:
            return CardDescriptor(
                icon: "puzzlepiece.extension.fill",
                slot: .cyan,
                title: lang.t("Allow extension action?", "允许执行扩展操作？"),
                detail: requested.rawSummary ?? lang.t("Allow agent to execute IDE extension action", "允许 Agent 执行 IDE 扩展操作"),
                secondaryNote: nil,
                supportsScopedAllow: false,
                isCommandApproval: false
            )
        default:
            let fallbackCandidates: [String?] = [
                requested.rawSummary,
                requested.filePermission.map { ApprovalDisplayFormatter.abbreviateHomePath($0.absolutePathUri) },
                step.viewFile.map { ApprovalDisplayFormatter.abbreviateHomePath($0.fileUri) },
                step.codeAction.map { ApprovalDisplayFormatter.abbreviateHomePath($0.targetFileUri) },
                step.search?.query,
                step.runCommand?.commandLine
            ]
            let fallbackDetail = fallbackCandidates
                .compactMap { $0?.trimmingCharacters(in: .whitespacesAndNewlines) }
                .first(where: { !$0.isEmpty })
                ?? lang.t("Step \(step.stepIndex + 1) is waiting for your approval to continue.", "第 \(step.stepIndex + 1) 步正等待你的审批以继续。")
            let title: String = {
                if step.type == .notifyUser {
                    return lang.t("Ready for your review", "等待你的审查")
                }
                if let key = requested.rawMemberKey, !key.isEmpty, key != "approvalInteraction" {
                    return lang.t("Allow \(key)?", "允许 \(key)？")
                }
                return lang.t("Allow this action?", "允许执行此操作？")
            }()
            return CardDescriptor(
                icon: "checkmark.shield.fill",
                slot: .amber,
                title: title,
                detail: fallbackDetail,
                secondaryNote: nil,
                supportsScopedAllow: false,
                isCommandApproval: false
            )
        }
    }

    private func resolve(decision: InteractionDecision, denialFeedback: String? = nil) {
        guard !store.isSubmittingApproval(for: step) else { return }
        store.resolveWaitingStep(
            stepIndex: step.stepIndex,
            decision: decision,
            stepOverride: step,
            denialFeedback: denialFeedback
        )
    }

    public var body: some View {
        let isStaticVerificationFixture = store.isVerificationMode && !store.isLiveBackendConnected
        if requested.kind == .runCommand && isStaticVerificationFixture {
            let resolvedCmd = requested.runCommand?.proposedCommandLine
                ?? step.runCommand?.proposedCommandLine
                ?? step.runCommand?.commandLine
                ?? ""
            InlineCommandApprovalCardView(
                store: store,
                commandLine: resolvedCmd,
                stepIndex: step.stepIndex,
                hostName: store.activeSummary?.originHostName ?? store.activeHost.hostname
            )
        } else if requested.kind == .askQuestion || requested.kind == .elicitation {
            questionPendingCard
        } else if requested.isUnrecognizedWireMember && (requested.rawMemberKey?.isEmpty != false) {
            approveOnDesktopCard
        } else {
            standardApprovalCard
        }
    }

    // MARK: - Question Pending Inline Card

    private var questionPendingCard: some View {
        Button {
            AntigravityHaptics.selection()
            store.syncActiveLiveQuestionFromSteps(stepIndex: step.stepIndex)
            store.presentedSheet = .askQuestion(stepIndex: step.stepIndex)
        } label: {
            PocketIonGroupedCard(cornerRadius: PocketIonRadii.card) {
                PocketIonListRow(
                    leading: .badge(systemName: "bubble.left.fill", slot: .violet),
                    title: lang.t("Question pending", "待回答问题"),
                    subtitle: requested.askQuestion?.question
                        ?? requested.rawSummary
                        ?? lang.t("Tap to answer agent question", "点击回答 Agent 的问题"),
                    minHeight: PocketIonSpacing.listRowHeightSubtitle
                ) {
                    Text(lang.t("Answer", "回答"))
                        .pocketIonFont(.footnoteSemibold, maxPointSize: 15)
                        .foregroundStyle(AntigravityTheme.monochromeCTAForeground)
                        .padding(.horizontal, PocketIonSpacing.s12)
                        .frame(minHeight: 32)
                        .background(AntigravityTheme.monochromeCTABackground, in: Capsule())
                }
            }
        }
        .buttonStyle(.plain)
        .accessibilityIdentifier("card-step-approval-\(step.stepIndex)")
    }

    // MARK: - Board 077 Approve on Desktop Card

    private var approveOnDesktopCard: some View {
        Button {
            AntigravityHaptics.selection()
            store.syncStepsForCascade(step.cascadeId, pollUntilIdle: false, forceRefresh: true)
        } label: {
            PocketIonGroupedCard(cornerRadius: PocketIonRadii.card) {
                PocketIonListRow(
                    leading: .bareSymbol(
                        systemName: "laptopcomputer",
                        color: AntigravityTheme.inkSecondary,
                        size: 16
                    ),
                    title: lang.t("Approve on Desktop", "请在桌面端处理此审批"),
                    subtitle: lang.t(
                        "This phone can't show this request. Open it on your computer.",
                        "手机端暂不支持此请求，请在电脑上处理。"
                    ),
                    minHeight: PocketIonSpacing.listRowHeightSubtitle
                )
            }
        }
        .buttonStyle(.plain)
        .accessibilityIdentifier("btn-step-approval-refresh-\(step.stepIndex)")
        .accessibilityElement(children: .contain)
        .accessibilityIdentifier("card-step-approval-desktop-required-\(step.stepIndex)")
    }

    // MARK: - Board 034/035/038/039/077 Standardized 2-CTA Approval Card

    private var standardApprovalCard: some View {
        let info = descriptor
        let lineCount = max(1, info.detail.split(separator: "\n", omittingEmptySubsequences: false).count)
        let isLongCommand = info.isCommandApproval && (lineCount > 3 || info.detail.count > 120)
        let riskTokens = info.isCommandApproval ? CommandRiskAnalyzer.detectTokens(in: info.detail) : []
        let isSubmitting = store.isSubmittingApproval(for: step)
        let failureMessage = store.approvalFailureMessage(for: step)?.trimmingCharacters(in: .whitespacesAndNewlines)
        let isDocked = (presentationStyle == .docked)
        let cardCornerRadius: CGFloat = isDocked ? PocketIonRadii.dock : PocketIonRadii.card
        let cardShape = RoundedRectangle(cornerRadius: cardCornerRadius, style: .continuous)

        return VStack(alignment: .leading, spacing: isDocked ? PocketIonSpacing.s10 : PocketIonSpacing.s12) {
            if let subRole = step.subagentRole?.trimmingCharacters(in: .whitespacesAndNewlines), !subRole.isEmpty {
                HStack(spacing: PocketIonSpacing.s6) {
                    Image(systemName: step.subagentTypeName?.lowercased() == "browser" ? "globe" : "cpu")
                        .font(.system(size: 11.5, weight: .semibold))
                        .foregroundStyle(AntigravityTheme.inkSecondary)
                    Text(subRole)
                        .pocketIonFont(.caption1, maxPointSize: 14)
                        .fontWeight(.semibold)
                        .foregroundStyle(AntigravityTheme.inkSecondary)
                        .lineLimit(1)
                }
            }

            // Header row: 34×28 semantic badge + title/subtitle + Details (or chevron for inline cards)
            HStack(alignment: .center, spacing: PocketIonSpacing.s10) {
                AntigravityIconBadge(systemName: info.icon, slot: info.slot)
                    .accessibilityHidden(true)

                VStack(alignment: .leading, spacing: PocketIonSpacing.s2) {
                    Text(info.title)
                        .pocketIonFont(isDocked ? .subheadSemibold : .chrome, maxPointSize: 18)
                        .foregroundStyle(AntigravityTheme.inkReading)
                        .lineLimit(2)
                        .fixedSize(horizontal: false, vertical: true)

                    Text(isDocked ? hostPresetSubtitle : info.detail)
                        .pocketIonFont(isDocked ? .caption1 : .monoSmall, maxPointSize: 14)
                        .foregroundStyle(AntigravityTheme.inkSecondary)
                        .lineLimit(1)
                        .truncationMode(.middle)
                }
                .frame(maxWidth: .infinity, alignment: .leading)

                if isDocked {
                    Button {
                        AntigravityHaptics.lightImpact()
                        isCommandDetailSheetPresented = true
                    } label: {
                        Text(lang.t("Details", "详情"))
                            .pocketIonFont(.chrome, maxPointSize: 16)
                            .foregroundStyle(AntigravityTheme.inkSecondary)
                            .padding(.horizontal, PocketIonSpacing.s6)
                            .frame(minHeight: 32)
                    }
                    .buttonStyle(.plain)
                    .accessibilityIdentifier("btn-approval-fullscreen-\(step.stepIndex)")
                } else {
                    Button {
                        AntigravityHaptics.lightImpact()
                        isCommandDetailSheetPresented = true
                    } label: {
                        Image(systemName: "chevron.right")
                            .font(.system(size: 13, weight: .semibold))
                            .foregroundStyle(AntigravityTheme.inkSecondary)
                            .frame(width: 28, height: 28)
                            .contentShape(Rectangle())
                    }
                    .buttonStyle(.plain)
                    .accessibilityLabel(lang.t("Details & always allow", "详情与始终允许"))
                    .accessibilityIdentifier("btn-approval-fullscreen-\(step.stepIndex)")
                }
            }
            .contentShape(Rectangle())
            .onTapGesture {
                AntigravityHaptics.lightImpact()
                isCommandDetailSheetPresented = true
            }

            if !isSubmitting, let failure = failureMessage, !failure.isEmpty {
                HStack(alignment: .top, spacing: PocketIonSpacing.s6) {
                    Image(systemName: "exclamationmark.circle.fill")
                        .font(.system(size: 12, weight: .semibold))
                        .foregroundStyle(PocketIonAccentSlot.coral.swatchColor)
                        .padding(.top, 1.5)
                    Text(
                        lang.t(
                            "Submission failed: \(failure). Please try again.",
                            "刚才提交失败：\(failure)，请重试"
                        )
                    )
                    .pocketIonFont(.caption1, maxPointSize: 14)
                    .foregroundStyle(PocketIonAccentSlot.coral.textColor)
                    .fixedSize(horizontal: false, vertical: true)
                }
                .accessibilityIdentifier("label-approval-failure-\(step.stepIndex)")
            }

            // Board 038 / 039 / 157: Risk tokens ALWAYS visible above code box (no animation)
            if !riskTokens.isEmpty {
                riskTokensBanner(tokens: riskTokens)
            } else if let note = info.secondaryNote?.trimmingCharacters(in: .whitespacesAndNewlines), !note.isEmpty {
                HStack(alignment: .top, spacing: PocketIonSpacing.s6) {
                    Image(systemName: "exclamationmark.triangle.fill")
                        .font(.system(size: 12, weight: .semibold))
                        .foregroundStyle(PocketIonAccentSlot.amber.swatchColor)
                        .padding(.top, 1.5)
                    Text(note)
                        .pocketIonFont(.caption1, maxPointSize: 15)
                        .foregroundStyle(AntigravityTheme.inkSecondary)
                        .fixedSize(horizontal: false, vertical: true)
                }
            }

            // Code box for docked approvals or multi-line commands (Boards 034/038/039/157)
            if isDocked || info.isCommandApproval {
                ApprovalScrollableCodeBox(
                    text: info.detail,
                    highlightedText: info.isCommandApproval ? CommandRiskAnalyzer.highlightedCommand(info.detail, fontSize: 12) : nil,
                    lineSpacing: 3.0,
                    horizontalPadding: PocketIonSpacing.s12,
                    verticalPadding: PocketIonSpacing.s10,
                    bottomExtraPadding: isLongCommand ? (isCommandExpanded ? 44 : 30) : 0,
                    maxHeight: isLongCommand ? (isCommandExpanded ? 320 : 84) : 108,
                    wrapLines: !isLongCommand,
                    showsBottomFade: isLongCommand && !isCommandExpanded,
                    showsContainerChrome: true,
                    fadePillTitle: isLongCommand
                        ? (isCommandExpanded
                            ? lang.t("Collapse", "收起")
                            : lang.t("Show all \(lineCount) lines", "展开全部 \(lineCount) 行"))
                        : nil,
                    isExpanded: isCommandExpanded,
                    expandPillAccessibilityIdentifier: "btn-approval-expand-\(step.stepIndex)",
                    onToggleExpand: isLongCommand ? {
                        let anim = isCommandExpanded
                            ? AntigravityMotion.collapseHeight(reduceMotion: reduceMotion)
                            : AntigravityMotion.expandHeight(reduceMotion: reduceMotion)
                        withAnimation(anim) {
                            isCommandExpanded.toggle()
                        }
                    } : nil
                )
            }

            // Action CTA pair: Deny (96pt) + Allow (flex-1 monochrome prominent, Face ID on commands)
            PocketIonApprovalActionPair(
                denyTitle: lang.t("Deny", "拒绝"),
                allowTitle: lang.t("Allow", "允许"),
                allowSystemImage: info.isCommandApproval ? "checkmark" : nil,
                isSubmitting: isSubmitting,
                denyWidth: PocketIonMetrics.Button.approvalDenyWidth,
                buttonSize: isDocked ? .large : .compact,
                denyAccessibilityIdentifier: "btn-step-deny-\(step.stepIndex)",
                allowAccessibilityIdentifier: "btn-step-approve-\(step.stepIndex)",
                onDeny: {
                    resolve(decision: .reject)
                },
                onAllow: {
                    resolve(decision: .allowOnce)
                }
            )
            .contextMenu {
                if info.supportsScopedAllow {
                    Button {
                        resolve(decision: .allowInConversation)
                    } label: {
                        Label(
                            lang.t("Always allow in this conversation", "本对话内始终允许"),
                            systemImage: "checkmark.circle"
                        )
                    }
                    Button {
                        resolve(decision: .alwaysAllow)
                    } label: {
                        Label(
                            lang.t("Always allow", "始终允许"),
                            systemImage: "checkmark.shield"
                        )
                    }
                }
                Button {
                    isCommandDetailSheetPresented = true
                } label: {
                    Label(
                        lang.t("View details / Deny with note", "查看详情 / 附说明拒绝"),
                        systemImage: "doc.text.magnifyingglass"
                    )
                }
            }
        }
        .padding(isDocked ? PocketIonSpacing.s14 : PocketIonSpacing.s16)
        .background {
            if isDocked {
                Color.clear
                    .antigravityLiquidGlass(in: cardShape, isInteractive: false)
            } else {
                cardShape
                    .fill(AntigravityTheme.surfaceCard)
                    .overlay(cardShape.strokeBorder(AntigravityTheme.cardBorder, lineWidth: 1))
            }
        }
        .onChange(of: step.stepIndex) { _, _ in
            isCommandExpanded = false
        }
        .onChange(of: step.cascadeId) { _, _ in
            isCommandExpanded = false
        }
        .sheet(isPresented: $isCommandDetailSheetPresented) {
            ApprovalCommandDetailSheet(
                title: lang.t("Command details", "命令详情"),
                commandText: info.detail,
                reasonText: info.secondaryNote,
                hostName: store.activeSummary?.originHostName ?? store.activeHost.hostname,
                cwd: requested.runCommand?.cwd ?? store.activeSummary?.workspaceUri,
                branchName: store.activeSummary?.projectSlug,
                stepIndex: step.stepIndex,
                taskTitle: store.activeSummary?.title,
                supportsScopedAllow: info.supportsScopedAllow,
                isCommandApproval: info.isCommandApproval,
                isSubmitting: isSubmitting,
                lang: lang,
                onDecision: { decision, feedback in
                    resolve(decision: decision, denialFeedback: feedback)
                    isCommandDetailSheetPresented = false
                }
            )
            .pocketIonModalSheetPresentation(preset: .tallLarge)
        }
        .accessibilityElement(children: .contain)
        .accessibilityIdentifier("card-step-approval-\(step.stepIndex)")
    }

    private func riskTokensBanner(tokens: [CommandRiskToken]) -> some View {
        let shown = Array(tokens.prefix(3))
        var text = AttributedString(lang.t("Contains ", "包含 "))
        text.font = .system(size: 12.5, weight: .regular)
        text.foregroundColor = AntigravityTheme.inkSecondary

        for (index, item) in shown.enumerated() {
            if index > 0 {
                var joiner = AttributedString(index == shown.count - 1 ? lang.t(" and ", " 和 ") : ", ")
                joiner.font = .system(size: 12.5, weight: .regular)
                joiner.foregroundColor = AntigravityTheme.inkSecondary
                text.append(joiner)
            }
            var tokenAttr = AttributedString(item.token)
            tokenAttr.font = .system(size: 12, weight: .bold, design: .monospaced)
            tokenAttr.foregroundColor = item.isCritical
                ? PocketIonAccentSlot.coral.textColor
                : PocketIonAccentSlot.amber.textColor
            text.append(tokenAttr)
        }

        return HStack(spacing: PocketIonSpacing.s6) {
            Image(systemName: "exclamationmark.triangle.fill")
                .font(.system(size: 12.5, weight: .semibold))
                .foregroundStyle(PocketIonAccentSlot.amber.swatchColor)
                .accessibilityHidden(true)
            Text(text)
                .lineLimit(2)
                .fixedSize(horizontal: false, vertical: true)
        }
    }
}

/// Single-pass self-sizing scrollable code box for approval cards (Boards 038, 039, 157).
/// Supports inline risk-token highlighting, 3-line collapsed fade mask (`56pt`), and centered
/// floating `PocketIonCollapsedCodeFadePill` (`"Show all N lines"` ↔ `"Collapse"`).
internal struct ApprovalScrollableCodeBox: View {
    let text: String
    let highlightedText: AttributedString?
    let lineSpacing: CGFloat
    let horizontalPadding: CGFloat
    let verticalPadding: CGFloat
    let bottomExtraPadding: CGFloat
    let maxHeight: CGFloat
    let wrapLines: Bool
    let showsBottomFade: Bool
    let showsContainerChrome: Bool
    let fadePillTitle: String?
    let isExpanded: Bool
    let expandPillAccessibilityIdentifier: String?
    let onTapCollapsed: (() -> Void)?
    let onToggleExpand: (() -> Void)?

    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    init(
        text: String,
        highlightedText: AttributedString? = nil,
        lineSpacing: CGFloat = 2.5,
        horizontalPadding: CGFloat = 12,
        verticalPadding: CGFloat = 10,
        bottomExtraPadding: CGFloat = 0,
        maxHeight: CGFloat = 104,
        wrapLines: Bool = true,
        showsBottomFade: Bool = false,
        showsContainerChrome: Bool = true,
        fadePillTitle: String? = nil,
        isExpanded: Bool = false,
        expandPillAccessibilityIdentifier: String? = nil,
        onTapCollapsed: (() -> Void)? = nil,
        onToggleExpand: (() -> Void)? = nil
    ) {
        self.text = text
        self.highlightedText = highlightedText
        self.lineSpacing = lineSpacing
        self.horizontalPadding = horizontalPadding
        self.verticalPadding = verticalPadding
        self.bottomExtraPadding = bottomExtraPadding
        self.maxHeight = maxHeight
        self.wrapLines = wrapLines
        self.showsBottomFade = showsBottomFade
        self.showsContainerChrome = showsContainerChrome
        self.fadePillTitle = fadePillTitle
        self.isExpanded = isExpanded
        self.expandPillAccessibilityIdentifier = expandPillAccessibilityIdentifier
        self.onTapCollapsed = onTapCollapsed
        self.onToggleExpand = onToggleExpand
    }

    @ViewBuilder
    private var renderedText: some View {
        if let highlightedText {
            Text(highlightedText)
        } else {
            Text(text)
                .font(.system(size: 12, design: .monospaced))
                .foregroundStyle(AntigravityTheme.inkLabel)
        }
    }

    private var wrappedText: some View {
        renderedText
            .lineSpacing(lineSpacing)
            .fixedSize(horizontal: false, vertical: true)
            .frame(maxWidth: .infinity, alignment: .leading)
            .padding(.horizontal, horizontalPadding)
            .padding(.top, verticalPadding)
            .padding(.bottom, verticalPadding + bottomExtraPadding)
    }

    private var unwrappedSizingStub: some View {
        let lineCount = max(1, text.split(separator: "\n", omittingEmptySubsequences: false).count)
        let stub = Array(repeating: "M", count: lineCount).joined(separator: "\n")
        return Text(stub)
            .font(.system(size: 12, design: .monospaced))
            .lineSpacing(lineSpacing)
            .fixedSize(horizontal: false, vertical: true)
            .frame(maxWidth: .infinity, alignment: .leading)
            .padding(.horizontal, horizontalPadding)
            .padding(.top, verticalPadding)
            .padding(.bottom, verticalPadding + bottomExtraPadding)
    }

    private var unwrappedText: some View {
        renderedText
            .lineSpacing(lineSpacing)
            .fixedSize(horizontal: true, vertical: true)
            .frame(maxWidth: .infinity, alignment: .leading)
            .padding(.horizontal, horizontalPadding)
            .padding(.top, verticalPadding)
            .padding(.bottom, verticalPadding + bottomExtraPadding)
    }

    @ViewBuilder
    private var coreBox: some View {
        Group {
            if wrapLines {
                wrappedText
            } else {
                unwrappedSizingStub
            }
        }
        .hidden()
        .accessibilityHidden(true)
        .frame(minHeight: 40, maxHeight: maxHeight, alignment: .topLeading)
        .clipped()
        .overlay {
            if wrapLines {
                ScrollView(.vertical, showsIndicators: isExpanded) {
                    wrappedText
                        .textSelection(.enabled)
                }
            } else {
                ScrollView([.vertical, .horizontal], showsIndicators: isExpanded) {
                    unwrappedText
                        .textSelection(.enabled)
                }
            }
        }
        .overlay(alignment: .bottom) {
            if showsBottomFade {
                LinearGradient(
                    colors: [
                        AntigravityTheme.surfaceCodeBlock.opacity(0),
                        AntigravityTheme.surfaceCodeBlock
                    ],
                    startPoint: .top,
                    endPoint: .bottom
                )
                .frame(height: 56)
                .allowsHitTesting(false)
                .transition(.opacity)
                .animation(AntigravityMotion.fadeMaskOut(reduceMotion: reduceMotion), value: showsBottomFade)
            }
        }
        .overlay(alignment: .bottom) {
            if let fadePillTitle, let onToggleExpand {
                PocketIonCollapsedCodeFadePill(
                    title: fadePillTitle,
                    isExpanded: isExpanded,
                    action: onToggleExpand
                )
                .padding(.bottom, PocketIonSpacing.s8)
                .accessibilityIdentifier(expandPillAccessibilityIdentifier ?? "btn-approval-expand")
            }
        }
    }

    @ViewBuilder
    private var interactiveCoreBox: some View {
        if let onTapCollapsed {
            coreBox
                .contentShape(Rectangle())
                .onTapGesture {
                    onTapCollapsed()
                }
        } else {
            coreBox
        }
    }

    var body: some View {
        let shape = RoundedRectangle(cornerRadius: 14, style: .continuous)
        if showsContainerChrome {
            interactiveCoreBox
                .background(AntigravityTheme.surfaceCodeBlock, in: shape)
                .overlay(shape.strokeBorder(AntigravityTheme.glassHairline, lineWidth: 1))
                .clipShape(shape)
        } else {
            interactiveCoreBox
        }
    }
}

// MARK: - Board 040 Command Details Sheet (`040_iOS_命令详情`)

private struct ApprovalCommandDetailSheet: View {
    let title: String
    let commandText: String
    let reasonText: String?
    let hostName: String?
    let cwd: String?
    let branchName: String?
    let stepIndex: Int?
    let taskTitle: String?
    let supportsScopedAllow: Bool
    let isCommandApproval: Bool
    let isSubmitting: Bool
    let lang: AppLanguage
    let onDecision: ((InteractionDecision, String?) -> Void)?

    @Environment(\.dismiss) private var dismiss
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @State private var isCodeExpanded: Bool = false
    @State private var didCopy: Bool = false
    @State private var showMoreOptions: Bool = false
    @State private var denialNote: String = ""

    private var lineCount: Int {
        max(1, commandText.split(separator: "\n", omittingEmptySubsequences: false).count)
    }

    private var formattedHostPath: String? {
        let host = hostName?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
        let path = cwd.map { ApprovalDisplayFormatter.abbreviateHomePath($0) }?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
        if !host.isEmpty && !path.isEmpty {
            return "\(host) · \(path)"
        }
        if !host.isEmpty { return host }
        if !path.isEmpty { return path }
        return nil
    }

    private var riskReasons: [CommandRiskReason] {
        CommandRiskAnalyzer.riskReasons(in: commandText, secondaryNote: reasonText, lang: lang)
    }

    var body: some View {
        PocketIonModalSheet(
            title: title,
            isPresentedAsNativeSheet: true,
            contentHorizontalPadding: PocketIonSpacing.s14,
            contentSpacing: PocketIonSpacing.s14,
            leading: { EmptyView() },
            trailing: {
                PocketIonSheetNestedIconButton(
                    systemImage: "xmark",
                    diameter: 40,
                    iconSize: 15,
                    iconWeight: .bold,
                    accessibilityLabel: lang.t("Close", "关闭"),
                    accessibilityIdentifier: "btn-close-command-details"
                ) {
                    dismiss()
                }
            },
            content: {
                // Code preview card with line-count toggle pill & copy
                ZStack(alignment: .bottomTrailing) {
                    ScrollView([.vertical, .horizontal], showsIndicators: true) {
                        Text(isCommandApproval ? CommandRiskAnalyzer.highlightedCommand(commandText, fontSize: 11.5) : AttributedString(commandText))
                            .font(.system(size: 11.5, design: .monospaced))
                            .lineSpacing(3)
                            .textSelection(.enabled)
                            .frame(maxWidth: .infinity, alignment: .leading)
                            .padding(PocketIonSpacing.s12)
                            .padding(.bottom, 32)
                    }
                    .frame(minHeight: 72, maxHeight: isCodeExpanded ? 360 : 150)

                    HStack(spacing: PocketIonSpacing.s6) {
                        Button {
                            AntigravityHaptics.lightImpact()
                            MarkdownClipboardHelper.copyText(commandText)
                            withAnimation(AntigravityMotion.stateTint(reduceMotion: reduceMotion)) {
                                didCopy = true
                            }
                            Task { @MainActor in
                                try? await Task.sleep(for: .seconds(1.5))
                                withAnimation(AntigravityMotion.stateTint(reduceMotion: reduceMotion)) {
                                    didCopy = false
                                }
                            }
                        } label: {
                            HStack(spacing: 4) {
                                Image(systemName: didCopy ? "checkmark" : "doc.on.doc")
                                    .font(.system(size: 11, weight: .semibold))
                                Text(didCopy ? lang.t("Copied", "已复制") : lang.t("Copy", "复制"))
                                    .pocketIonFont(.caption1, maxPointSize: 14)
                                    .fontWeight(.semibold)
                            }
                            .foregroundStyle(didCopy ? PocketIonAccentSlot.emerald.textColor : AntigravityTheme.inkReading)
                            .padding(.horizontal, PocketIonSpacing.s10)
                            .frame(height: 26)
                            .background(AntigravityTheme.surfaceWell.opacity(0.92), in: Capsule())
                        }
                        .buttonStyle(.plain)

                        Button {
                            AntigravityHaptics.selection()
                            let anim = isCodeExpanded
                                ? AntigravityMotion.collapseHeight(reduceMotion: reduceMotion)
                                : AntigravityMotion.expandHeight(reduceMotion: reduceMotion)
                            withAnimation(anim) {
                                isCodeExpanded.toggle()
                            }
                        } label: {
                            HStack(spacing: 4) {
                                Image(systemName: isCodeExpanded ? "arrow.down.right.and.arrow.up.left" : "arrow.up.left.and.arrow.down.right")
                                    .font(.system(size: 11, weight: .semibold))
                                Text(lang.t("\(lineCount) lines", "\(lineCount) 行"))
                                    .pocketIonFont(.caption1, maxPointSize: 14)
                                    .fontWeight(.semibold)
                            }
                            .foregroundStyle(AntigravityTheme.inkReading)
                            .padding(.horizontal, PocketIonSpacing.s10)
                            .frame(height: 26)
                            .background(AntigravityTheme.surfaceWell.opacity(0.92), in: Capsule())
                        }
                        .buttonStyle(.plain)
                    }
                    .padding(.trailing, PocketIonSpacing.s10)
                    .padding(.bottom, PocketIonSpacing.s8)
                }
                .background(
                    AntigravityTheme.surfaceCodeBlock,
                    in: RoundedRectangle(cornerRadius: 14, style: .continuous)
                )
                .overlay(
                    RoundedRectangle(cornerRadius: 14, style: .continuous)
                        .strokeBorder(AntigravityTheme.glassHairline, lineWidth: 1)
                )
                .clipShape(RoundedRectangle(cornerRadius: 14, style: .continuous))

                // Context grouped card (Host/Path + Agent Step)
                if formattedHostPath != nil || stepIndex != nil {
                    PocketIonSheetNestedCard {
                        if let hostPath = formattedHostPath {
                            PocketIonListRow(
                                leading: .badge(systemName: "folder.fill", slot: .neutral),
                                title: hostPath,
                                subtitle: branchName?.isEmpty == false ? branchName : nil,
                                minHeight: PocketIonSpacing.listRowHeightSubtitle
                            )
                        }
                        if formattedHostPath != nil && stepIndex != nil {
                            PocketIonInsetDivider()
                        }
                        if let stepIndex {
                            PocketIonListRow(
                                leading: .badge(systemName: "doc.text.fill", slot: .violet),
                                title: lang.t("Requested by the agent · step \(stepIndex + 1)", "由 Agent 请求 · 第 \(stepIndex + 1) 步"),
                                subtitle: taskTitle,
                                minHeight: PocketIonSpacing.listRowHeightSubtitle
                            )
                        }
                    }
                }

                // "Why it needs you" structured risk section
                PocketIonSectionEyebrow(lang.t("Why it needs you", "需要你确认的原因"))

                PocketIonSheetNestedCard {
                    ForEach(Array(riskReasons.enumerated()), id: \.element.id) { idx, reason in
                        if idx > 0 {
                            PocketIonInsetDivider()
                        }
                        PocketIonListRow(
                            leading: .badge(systemName: reason.iconName, slot: reason.slot),
                            title: reason.title,
                            subtitle: reason.detail,
                            minHeight: PocketIonSpacing.listRowHeightSubtitle
                        )
                    }
                }

                // Scoped Allow / Deny with Feedback disclosure (preserves all RPC approval options)
                if onDecision != nil {
                    PocketIonDisclosureCard(
                        isExpanded: $showMoreOptions,
                        cornerRadius: PocketIonRadii.groupInSheet,
                        usesSheetNesting: true
                    ) {
                        Text(lang.t("More options (always allow / deny note)", "更多选项（始终允许 / 拒绝说明）"))
                            .pocketIonFont(.footnoteSemibold, maxPointSize: 16)
                            .foregroundStyle(AntigravityTheme.inkSecondary)
                            .padding(.leading, PocketIonSpacing.s16)
                            .padding(.vertical, PocketIonSpacing.s12)
                    } expandedContent: {
                        VStack(alignment: .leading, spacing: PocketIonSpacing.s10) {
                            if supportsScopedAllow {
                                PocketIonCapsuleButton(
                                    lang.t("Always allow in this conversation", "本对话内始终允许"),
                                    systemImage: "checkmark.circle",
                                    role: .secondary,
                                    size: .regular,
                                    isFullWidth: true
                                ) {
                                    onDecision?(.allowInConversation, nil)
                                }

                                PocketIonCapsuleButton(
                                    lang.t("Always allow", "始终允许"),
                                    systemImage: "checkmark.shield",
                                    role: .secondary,
                                    size: .regular,
                                    isFullWidth: true
                                ) {
                                    onDecision?(.alwaysAllow, nil)
                                }
                            }

                            VStack(alignment: .leading, spacing: PocketIonSpacing.s8) {
                                TextField(
                                    lang.t("Tell the agent what to do instead (optional)", "告诉 Agent 改怎么做（可选）"),
                                    text: $denialNote,
                                    axis: .vertical
                                )
                                .pocketIonFont(.footnote, maxPointSize: 16)
                                .foregroundStyle(AntigravityTheme.inkReading)
                                .lineLimit(1...3)
                                .padding(.horizontal, PocketIonSpacing.s12)
                                .padding(.vertical, PocketIonSpacing.s10)
                                .background(
                                    AntigravityTheme.surfaceCodeBlock,
                                    in: RoundedRectangle(cornerRadius: PocketIonRadii.codeBlock, style: .continuous)
                                )
                                .overlay(
                                    RoundedRectangle(cornerRadius: PocketIonRadii.codeBlock, style: .continuous)
                                        .strokeBorder(AntigravityTheme.glassHairline, lineWidth: 1)
                                )

                                if !denialNote.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
                                    PocketIonCapsuleButton(
                                        lang.t("Deny with feedback", "附说明拒绝"),
                                        role: .destructive,
                                        size: .regular,
                                        isFullWidth: true
                                    ) {
                                        onDecision?(.reject, denialNote.trimmingCharacters(in: .whitespacesAndNewlines))
                                    }
                                }
                            }
                        }
                        .padding(.horizontal, PocketIonSpacing.s14)
                        .padding(.bottom, PocketIonSpacing.s14)
                    }
                }

                Text(
                    lang.t(
                        "Approving allows this exact command once. It never changes your permission preset.",
                        "批准仅允许执行这一次完全相同的命令，不会修改你的权限策略。"
                    )
                )
                .pocketIonFont(.footnote, maxPointSize: 15)
                .foregroundStyle(AntigravityTheme.inkSecondary)
                .padding(.horizontal, PocketIonSpacing.s4)
                .fixedSize(horizontal: false, vertical: true)
            },
            footer: {
                if let onDecision {
                    PocketIonApprovalActionPair(
                        denyTitle: lang.t("Deny", "拒绝"),
                        allowTitle: lang.t("Allow", "允许"),
                        allowSystemImage: isCommandApproval ? "checkmark" : nil,
                        isSubmitting: isSubmitting,
                        denyWidth: 110,
                        buttonSize: .regular,
                        denyAccessibilityIdentifier: "btn-command-detail-deny",
                        allowAccessibilityIdentifier: "btn-command-detail-allow",
                        onDeny: { onDecision(.reject, nil) },
                        onAllow: { onDecision(.allowOnce, nil) }
                    )
                    .padding(.horizontal, PocketIonSpacing.s14)
                    .padding(.top, PocketIonSpacing.s8)
                    .padding(.bottom, PocketIonSpacing.s16)
                }
            }
        )
    }
}

// MARK: - Inline Generic Interaction Card (Board 077)

internal struct InlineGenericInteractionCardView: View {
    @Bindable var store: AntigravitySessionStore
    let step: CascadeStep
    let interaction: RequestedInteraction

    private var lang: AppLanguage { store.appearancePreferences.language }

    var body: some View {
        PocketIonGroupedCard(cornerRadius: PocketIonRadii.card) {
            VStack(alignment: .leading, spacing: PocketIonSpacing.s12) {
                HStack(spacing: PocketIonSpacing.s12) {
                    AntigravityIconBadge(
                        systemName: interaction.kind == .askQuestion ? "bubble.left.fill" : "checkmark.shield.fill",
                        slot: interaction.kind == .askQuestion ? .violet : .amber
                    )
                    VStack(alignment: .leading, spacing: PocketIonSpacing.s2) {
                        Text(
                            interaction.kind == .askQuestion
                                ? lang.t("Question pending", "待回答问题")
                                : lang.t("Permission required", "需要权限审批")
                        )
                        .pocketIonFont(.chrome, maxPointSize: 17)
                        .foregroundStyle(AntigravityTheme.inkReading)

                        let subtitle = interaction.askQuestion?.question
                            ?? interaction.filePermission?.absolutePathUri
                            ?? interaction.permission?.target
                            ?? lang.t("Workspace action", "工作区操作")
                        Text(subtitle)
                            .pocketIonFont(interaction.kind == .askQuestion ? .caption1 : .monoSmall, maxPointSize: 14)
                            .foregroundStyle(AntigravityTheme.inkSecondary)
                            .lineLimit(2)
                    }
                    Spacer(minLength: 0)
                }

                if interaction.askQuestion != nil {
                    PocketIonCapsuleButton(
                        lang.t("Review & Answer", "查看并回答"),
                        role: .prominent,
                        size: .regular,
                        isFullWidth: true
                    ) {
                        store.presentedSheet = .askQuestion(stepIndex: step.stepIndex)
                    }
                } else {
                    PocketIonApprovalActionPair(
                        denyTitle: lang.t("Deny", "拒绝"),
                        allowTitle: lang.t("Allow", "允许"),
                        allowSystemImage: nil,
                        denyWidth: PocketIonMetrics.Button.approvalDenyWidth,
                        buttonSize: .compact,
                        onDeny: {
                            store.resolveWaitingStep(stepIndex: step.stepIndex, decision: .reject, stepOverride: step)
                        },
                        onAllow: {
                            store.resolveWaitingStep(stepIndex: step.stepIndex, decision: .allowOnce, stepOverride: step)
                        }
                    )
                }
            }
            .padding(.horizontal, PocketIonSpacing.s16)
            .padding(.vertical, PocketIonSpacing.s14)
        }
    }
}

// MARK: - Referenced Artifact / File Pills (Board 078 MIT File Icons)

internal struct ReferencedFilePillsRow: View {
    let paths: [String]
    let onTap: (String) -> Void

    var body: some View {
        ScrollView(.horizontal, showsIndicators: false) {
            HStack(spacing: PocketIonSpacing.s6) {
                ForEach(paths, id: \.self) { rawPath in
                    Button {
                        AntigravityHaptics.selection()
                        onTap(rawPath)
                    } label: {
                        HStack(spacing: 5) {
                            AntigravityFileIconView(path: rawPath, size: 15, style: .bare)
                            Text(MarkdownLinkFormatting.shortFileBadge(rawPath))
                                .pocketIonFont(.monoSmall, maxPointSize: 14)
                                .foregroundStyle(AntigravityTheme.inkReading)
                                .lineLimit(1)
                        }
                        .padding(.horizontal, 10)
                        .frame(height: 28)
                        .background(AntigravityTheme.attachmentChipFill, in: Capsule())
                        .overlay(
                            Capsule()
                                .strokeBorder(AntigravityTheme.attachmentChipBorder, lineWidth: 1)
                        )
                    }
                    .buttonStyle(.plain)
                }
            }
        }
    }
}
