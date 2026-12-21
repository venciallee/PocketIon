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

    /// Single concise human-readable risk line for the v3 Simple approval panel.
    /// Returns `nil` when no risk token is detected and no explicit risk warning note is present.
    static func riskSummaryLine(in command: String, secondaryNote: String?, lang: AppLanguage) -> String? {
        let tokens = detectTokens(in: command)
        let lower = command.lowercased()
        var clauses: [String] = []
        var addedNetwork = false

        if let netFlag = tokens.first(where: { $0.token == "--network host" || $0.token == "--network=host" }) {
            addedNetwork = true
            clauses.append(lang.t("uses \(netFlag.token)", "使用 \(netFlag.token)"))
        } else if let netTool = tokens.first(where: { ["curl", "wget", "ssh", "scp"].contains($0.token) }) {
            addedNetwork = true
            clauses.append(lang.t("accesses the network via \(netTool.token)", "通过 \(netTool.token) 访问网络"))
        }

        if tokens.contains(where: { $0.token.hasPrefix("rm ") || $0.token == "mkfs" || $0.token == "dd if=" }) {
            if let target = extractRmTarget(in: command) {
                clauses.append(lang.t("deletes \(target)", "删除 \(target)"))
            } else {
                clauses.append(lang.t("deletes files", "删除文件"))
            }
        }

        if let gitToken = tokens.first(where: { $0.token.hasPrefix("git ") }) {
            clauses.append(lang.t("runs \(gitToken.token)", "执行破坏性操作 \(gitToken.token)"))
        }

        if let privToken = tokens.first(where: { ["sudo", "--privileged", "chmod 777", "chmod", "chown"].contains($0.token) }) {
            clauses.append(lang.t("uses elevated privileges (\(privToken.token))", "使用高权限（\(privToken.token)）"))
        }

        if lower.contains("docker run"), !addedNetwork, clauses.isEmpty {
            clauses.append(lang.t("runs a Docker container", "运行 Docker 容器"))
        }

        if !clauses.isEmpty {
            let shown = Array(clauses.prefix(2))
            let joined: String
            if shown.count == 2 {
                joined = lang.t("\(shown[0]) and \(shown[1])", "\(shown[0])并\(shown[1])")
            } else {
                joined = shown[0]
            }
            if !lang.isChinese, let first = joined.first {
                return first.uppercased() + joined.dropFirst()
            }
            return joined
        }

        if let note = secondaryNote?.trimmingCharacters(in: .whitespacesAndNewlines), !note.isEmpty {
            return note
        }

        return nil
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

/// Plain grey process-layer sentence for ask history ("You allowed … · 2m ago", "You denied … · 2m ago",
/// "This ask can only be answered on your computer") with no card, border, or icon badge.
public struct ProcessAskHistoryRowView: View {
    public let kind: ProcessAskHistoryKind
    public let createdAt: Date?
    public let accessibilityId: String?
    public let onTap: (() -> Void)?
    @Environment(\.appLanguage) private var lang

    public init(
        kind: ProcessAskHistoryKind,
        createdAt: Date? = nil,
        accessibilityId: String? = nil,
        onTap: (() -> Void)? = nil
    ) {
        self.kind = kind
        self.createdAt = createdAt
        self.accessibilityId = accessibilityId
        self.onTap = onTap
    }

    private var sentenceText: String {
        let base: String
        switch kind {
        case let .allowed(subject):
            let trimmed = subject.trimmingCharacters(in: .whitespacesAndNewlines)
            if trimmed.isEmpty {
                base = lang.t("You allowed this request", "你已允许此请求")
            } else {
                base = lang.t("You allowed \(trimmed)", "你已允许 \(trimmed)")
            }
        case let .denied(subject):
            let trimmed = subject.trimmingCharacters(in: .whitespacesAndNewlines)
            if trimmed.isEmpty {
                base = lang.t("You denied this request", "你已拒绝此请求")
            } else {
                base = lang.t("You denied \(trimmed)", "你已拒绝 \(trimmed)")
            }
        case .desktopOnly:
            return lang.t(
                "This ask can only be answered on your computer",
                "此请求只能在电脑上处理"
            )
        }
        if let relativeTime = ChatRelativeTimeFormatter.format(date: createdAt, language: lang) {
            return "\(base) · \(relativeTime)"
        }
        return base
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

// MARK: - Step Inline & Docked Approval Panel (v3 Simple — One-at-a-Time Multi-Ask)

public enum ApprovalCardPresentationStyle: Sendable, Equatable {
    /// Floating Liquid Glass dock above composer (`r=26`, `16pt` padding, `50pt` CTAs).
    case docked
    /// Solid grouped card inside transcript stream or sheet (`r=18`, `16pt` padding, `36pt` CTAs).
    case inlineCard
}

public struct StepInlineApprovalCardView: View {
    @Bindable public var store: AntigravitySessionStore
    public let step: CascadeStep
    public let requested: RequestedInteraction
    public var presentationStyle: ApprovalCardPresentationStyle
    public var pendingAskIndex: Int
    public var pendingAskTotal: Int

    public init(
        store: AntigravitySessionStore,
        step: CascadeStep,
        requested: RequestedInteraction,
        presentationStyle: ApprovalCardPresentationStyle = .docked,
        pendingAskIndex: Int = 1,
        pendingAskTotal: Int = 1
    ) {
        self.store = store
        self.step = step
        self.requested = requested
        self.presentationStyle = presentationStyle
        self.pendingAskIndex = pendingAskIndex
        self.pendingAskTotal = pendingAskTotal
    }

    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    private var lang: AppLanguage { store.appearancePreferences.language }

    private struct CardDescriptor {
        let title: String
        let detail: String
        let riskNote: String?
        let isMonospaced: Bool
        let supportsScopedAllow: Bool
        let isCommandApproval: Bool
        let mcpSubject: ApprovalDisplayFormatter.MCPToolSubject?
        let remembersPattern: String?

        init(
            title: String,
            detail: String,
            riskNote: String?,
            isMonospaced: Bool,
            supportsScopedAllow: Bool,
            isCommandApproval: Bool,
            mcpSubject: ApprovalDisplayFormatter.MCPToolSubject? = nil,
            remembersPattern: String? = nil
        ) {
            self.title = title
            self.detail = detail
            self.riskNote = riskNote
            self.isMonospaced = isMonospaced
            self.supportsScopedAllow = supportsScopedAllow
            self.isCommandApproval = isCommandApproval
            self.mcpSubject = mcpSubject
            self.remembersPattern = remembersPattern
        }
    }

    @State private var isCommandExpanded: Bool = false

    private var descriptor: CardDescriptor {
        switch requested.kind {
        case .runCommand:
            let resolvedCmd = requested.runCommand?.proposedCommandLine
                ?? step.runCommand?.proposedCommandLine
                ?? step.runCommand?.commandLine
                ?? ""
            return CardDescriptor(
                title: lang.t("Run this command?", "运行此命令？"),
                detail: resolvedCmd.isEmpty
                    ? lang.t("Confirm pending terminal command", "确认待执行的终端命令")
                    : resolvedCmd,
                riskNote: nil,
                isMonospaced: !resolvedCmd.isEmpty,
                supportsScopedAllow: InteractionBuilder.supportsWireScope(for: requested),
                isCommandApproval: true
            )
        case .permission:
            let spec = requested.permission
            let action = spec?.action ?? "action"
            let lowerAction = action.lowercased()
            let target = spec?.target ?? "*"
            let allowScopes = InteractionBuilder.supportsWireScope(for: requested)
            let isUnsandboxed = (lowerAction == "unsandboxed")
            let isCommand = (lowerAction == "command" || isUnsandboxed)
            let isFile = ApprovalDisplayFormatter.isFileAction(action)
            let isMCP = ApprovalDisplayFormatter.isMCPAction(action)
            let title = ApprovalDisplayFormatter.permissionQuestionTitle(
                action: action,
                fallbackDescription: spec?.actionDescription,
                pluginName: spec?.pluginName,
                language: lang
            )
            let detail = ApprovalDisplayFormatter.formattedPermissionTarget(action: action, target: target)
            let mcpSubject = isMCP
                ? ApprovalDisplayFormatter.parseMCPToolSubject(target: target, serverHint: spec?.pluginName)
                : nil
            let remembers = allowScopes
                ? ApprovalDisplayFormatter.remembersPatternLabel(spec: spec, displayedSubject: detail)
                : nil
            let cautionNote = isUnsandboxed
                ? lang.t(
                    "Runs outside the sandbox with full network and disk access",
                    "将在沙箱外运行，并拥有完整的网络与磁盘访问权限"
                )
                : spec?.reason
            return CardDescriptor(
                title: title,
                detail: detail.isEmpty ? action : detail,
                riskNote: cautionNote,
                isMonospaced: isCommand || isFile || isMCP || lowerAction == "list_dir" || lowerAction == "create_directory",
                supportsScopedAllow: allowScopes,
                isCommandApproval: isCommand,
                mcpSubject: mcpSubject,
                remembersPattern: remembers
            )
        case .filePermission:
            let rawPath = requested.filePermission?.absolutePathUri
                ?? step.viewFile?.fileUri
                ?? step.codeAction?.targetFileUri
                ?? ""
            let cleanedPath = ApprovalDisplayFormatter.abbreviateHomePath(rawPath)
            let isDir = requested.filePermission?.isDirectory ?? (step.type == .listDirectory)
            return CardDescriptor(
                title: isDir
                    ? lang.t("Allow access to this folder?", "允许访问此文件夹？")
                    : lang.t("Allow access to this path?", "允许访问此路径？"),
                detail: cleanedPath.isEmpty
                    ? lang.t("Confirm access to workspace or external file", "确认访问工作区或外部文件")
                    : cleanedPath,
                riskNote: requested.filePermission?.blockReason,
                isMonospaced: !cleanedPath.isEmpty,
                supportsScopedAllow: InteractionBuilder.supportsWireScope(for: requested),
                isCommandApproval: false
            )
        case .executeUrl, .openBrowserUrl, .browserAction, .executeBrowserJavascript,
             .captureBrowserScreenshot, .clickBrowserPixel, .openBrowserSetup, .confirmBrowserSetup:
            let domain = requested.executeUrl?.domain ?? lang.t("Browser", "浏览器")
            let detail = requested.executeUrl?.url
                ?? requested.rawSummary
                ?? lang.t("Allow agent to continue browser action", "允许 Agent 继续执行浏览器操作")
            return CardDescriptor(
                title: lang.t("Allow browser action on \(domain)?", "允许在 \(domain) 执行浏览器操作？"),
                detail: detail.isEmpty ? lang.t("Allow agent to continue browser action", "允许 Agent 继续执行浏览器操作") : detail,
                riskNote: nil,
                isMonospaced: requested.executeUrl?.url != nil,
                supportsScopedAllow: InteractionBuilder.supportsWireScope(for: requested),
                isCommandApproval: false
            )
        case .downloadUrl:
            let file = requested.downloadUrl?.fileName ?? "file"
            let origin = requested.downloadUrl?.origin ?? ""
            return CardDescriptor(
                title: lang.t("Allow downloading \(file)?", "允许下载 \(file)？"),
                detail: lang.t("From \(origin) → \(requested.downloadUrl?.destinationFolder ?? "~/Downloads")", "从 \(origin) → \(requested.downloadUrl?.destinationFolder ?? "~/Downloads")"),
                riskNote: nil,
                isMonospaced: true,
                supportsScopedAllow: InteractionBuilder.supportsWireScope(for: requested),
                isCommandApproval: false
            )
        case .browserUpload:
            let files = requested.browserUpload?.fileNames.joined(separator: ", ") ?? "files"
            return CardDescriptor(
                title: lang.t("Allow uploading files?", "允许上传文件？"),
                detail: lang.t("Upload \(files) to \(requested.browserUpload?.origin ?? "site")", "上传 \(files) 至 \(requested.browserUpload?.origin ?? "站点")"),
                riskNote: nil,
                isMonospaced: false,
                supportsScopedAllow: false,
                isCommandApproval: false
            )
        case .workflowScript:
            return CardDescriptor(
                title: lang.t("Allow running workflow script?", "允许运行动态工作流脚本？"),
                detail: requested.workflowScript?.title ?? lang.t("Python orchestrator script", "Python 编排脚本"),
                riskNote: nil,
                isMonospaced: false,
                supportsScopedAllow: false,
                isCommandApproval: false
            )
        case .mcp:
            let server = (requested.mcpServerName ?? step.mcpToolCall?.serverName ?? "")
                .trimmingCharacters(in: .whitespacesAndNewlines)
            let rawTool = (requested.mcpToolName ?? step.mcpToolCall?.toolName ?? "")
                .trimmingCharacters(in: .whitespacesAndNewlines)
            let rawSubject = !rawTool.isEmpty ? rawTool : (requested.rawSummary ?? server)
            let mcpSubject = ApprovalDisplayFormatter.parseMCPToolSubject(target: rawSubject, serverHint: server)
            return CardDescriptor(
                title: lang.t("Allow this MCP tool?", "允许使用此 MCP 工具？"),
                detail: mcpSubject.tool,
                riskNote: nil,
                isMonospaced: true,
                supportsScopedAllow: InteractionBuilder.supportsWireScope(for: requested),
                isCommandApproval: false,
                mcpSubject: mcpSubject
            )
        case .sendCommandInput:
            let stdinText = requested.rawSummary ?? step.runCommand?.commandLine ?? lang.t("Send input to running terminal process", "向运行中的终端进程发送输入")
            return CardDescriptor(
                title: lang.t("Allow sending terminal input?", "允许发送终端输入？"),
                detail: stdinText,
                riskNote: nil,
                isMonospaced: true,
                supportsScopedAllow: false,
                isCommandApproval: true
            )
        case .readUrlContent:
            let rawUrl = requested.rawSummary?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
            return CardDescriptor(
                title: lang.t("Allow fetching this URL?", "允许读取此网页？"),
                detail: rawUrl.isEmpty ? lang.t("Allow agent to fetch external web content", "允许 Agent 读取外部网页内容") : rawUrl,
                riskNote: nil,
                isMonospaced: !rawUrl.isEmpty,
                supportsScopedAllow: InteractionBuilder.supportsWireScope(for: requested),
                isCommandApproval: false
            )
        case .deploy:
            return CardDescriptor(
                title: lang.t("Allow this deployment?", "允许执行部署？"),
                detail: requested.rawSummary ?? lang.t("Allow agent to proceed with deployment", "允许 Agent 执行部署"),
                riskNote: nil,
                isMonospaced: false,
                supportsScopedAllow: false,
                isCommandApproval: false
            )
        case .runExtensionCode:
            return CardDescriptor(
                title: lang.t("Allow extension action?", "允许执行扩展操作？"),
                detail: requested.rawSummary ?? lang.t("Allow agent to execute IDE extension action", "允许 Agent 执行 IDE 扩展操作"),
                riskNote: nil,
                isMonospaced: false,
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
            if fallbackDetail.lowercased().hasPrefix("mcp:") {
                let mcpSubject = ApprovalDisplayFormatter.parseMCPToolSubject(target: fallbackDetail)
                return CardDescriptor(
                    title: lang.t("Allow this MCP tool?", "允许使用此 MCP 工具？"),
                    detail: mcpSubject.tool,
                    riskNote: nil,
                    isMonospaced: true,
                    supportsScopedAllow: InteractionBuilder.supportsWireScope(for: requested),
                    isCommandApproval: false,
                    mcpSubject: mcpSubject
                )
            }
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
                title: title,
                detail: fallbackDetail,
                riskNote: nil,
                isMonospaced: false,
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
        if requested.kind == .askQuestion || requested.kind == .elicitation {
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

    // MARK: - Desktop-Only Ask Process Line (UE v3 Simple)

    private var approveOnDesktopCard: some View {
        ProcessAskHistoryRowView(
            kind: .desktopOnly,
            accessibilityId: "card-step-approval-desktop-required-\(step.stepIndex)",
            onTap: {
                store.syncStepsForCascade(step.cascadeId, pollUntilIdle: false, forceRefresh: true)
            }
        )
    }

    // MARK: - v3 Simple Approval Panel (`v2-ios-chat`, `v2-ios-approval-long`, `v2-ios-steps-asks`)

    private var standardApprovalCard: some View {
        let info = descriptor
        let lineMetrics = ApprovalCodeWellMetrics.measure(info.detail)
        let riskLine: String? = {
            if info.isCommandApproval {
                return CommandRiskAnalyzer.riskSummaryLine(
                    in: info.detail,
                    secondaryNote: info.riskNote,
                    lang: lang
                )
            }
            let trimmed = info.riskNote?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
            return trimmed.isEmpty ? nil : trimmed
        }()
        let isSubmitting = store.isSubmittingApproval(for: step)
        let failureMessage = store.approvalFailureMessage(for: step)?.trimmingCharacters(in: .whitespacesAndNewlines)
        let isDocked = (presentationStyle == .docked)
        let cardCornerRadius: CGFloat = isDocked ? PocketIonRadii.dock : PocketIonRadii.card
        let cardShape = RoundedRectangle(cornerRadius: cardCornerRadius, style: .continuous)
        let isStaticCommandFixture = store.isVerificationMode && !store.isLiveBackendConnected && requested.kind == .runCommand
        let cardAccessibilityId = isStaticCommandFixture ? "card-command-approval" : "card-step-approval-\(step.stepIndex)"
        let denyAccessibilityId = isStaticCommandFixture ? "btn-command-deny" : "btn-step-deny-\(step.stepIndex)"
        let allowAccessibilityId = isStaticCommandFixture ? "btn-command-allow-faceid" : "btn-step-approve-\(step.stepIndex)"
        let safeTotal = max(1, pendingAskTotal)
        let safeIndex = min(max(1, pendingAskIndex), safeTotal)
        let subagentSourceLabel: String? = {
            guard step.isSubagentWaitingStep else { return nil }
            let trimmedRole = step.subagentRole?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
            return trimmedRole.isEmpty ? lang.t("Subagent", "子代理") : trimmedRole
        }()

        return VStack(alignment: .leading, spacing: PocketIonSpacing.s12) {
            if let subagentSourceLabel {
                HStack(spacing: PocketIonSpacing.s6) {
                    Circle()
                        .fill(AntigravityTheme.statusWaiting)
                        .frame(width: 7, height: 7)
                        .accessibilityHidden(true)
                    Text(subagentSourceLabel)
                        .pocketIonFont(.footnoteSemibold, maxPointSize: 15)
                        .foregroundStyle(AntigravityTheme.inkSecondary)
                        .lineLimit(1)
                }
                .accessibilityIdentifier("label-approval-subagent-source")
            }

            // 1. Title row: question as title + optional muted right-aligned "1 of 3" queue counter
            HStack(alignment: .firstTextBaseline, spacing: PocketIonSpacing.s10) {
                Text(info.title)
                    .pocketIonFont(.headline, maxPointSize: 20)
                    .foregroundStyle(AntigravityTheme.inkReading)
                    .lineLimit(2)
                    .fixedSize(horizontal: false, vertical: true)
                    .frame(maxWidth: .infinity, alignment: .leading)

                if safeTotal > 1 {
                    Text(lang.t("\(safeIndex) of \(safeTotal)", "\(safeIndex) / \(safeTotal)"))
                        .pocketIonFont(.footnote, maxPointSize: 15)
                        .foregroundStyle(AntigravityTheme.inkMuted)
                        .monospacedDigit()
                        .fixedSize(horizontal: true, vertical: false)
                        .accessibilityIdentifier("label-approval-queue-count")
                }
            }

            // Transparent submission failure feedback (never silently drop approval errors)
            if !isSubmitting, let failure = failureMessage, !failure.isEmpty {
                HStack(alignment: .top, spacing: PocketIonSpacing.s6) {
                    Image(systemName: "exclamationmark.circle.fill")
                        .font(.system(size: 13, weight: .semibold))
                        .foregroundStyle(PocketIonAccentSlot.coral.swatchColor)
                        .padding(.top, 1.5)
                        .accessibilityHidden(true)
                    Text(
                        lang.t(
                            "Submission failed: \(failure). Please try again.",
                            "刚才提交失败：\(failure)，请重试"
                        )
                    )
                    .pocketIonFont(.footnote, maxPointSize: 15)
                    .foregroundStyle(PocketIonAccentSlot.coral.textColor)
                    .fixedSize(horizontal: false, vertical: true)
                }
                .accessibilityIdentifier("label-approval-failure-\(step.stepIndex)")
            }

            // 2. Single risk line (ONLY when classifier marks command risky or explicit risk warning exists)
            if let riskLine {
                HStack(alignment: .center, spacing: PocketIonSpacing.s6) {
                    Image(systemName: "exclamationmark.triangle.fill")
                        .font(.system(size: 13, weight: .semibold))
                        .foregroundStyle(PocketIonAccentSlot.amber.swatchColor)
                        .accessibilityHidden(true)
                    Text(riskLine)
                        .font(.footnote)
                        .foregroundStyle(AntigravityTheme.inkSecondary)
                        .lineLimit(1)
                        .truncationMode(.tail)
                }
                .accessibilityIdentifier("label-approval-risk-\(step.stepIndex)")
            }

            // 3. Subject / Code well: MCP tool well (mono tool + muted server) or wrapped code well
            if let mcpSubject = info.mcpSubject {
                HStack(alignment: .firstTextBaseline, spacing: PocketIonSpacing.s10) {
                    Text(ApprovalDisplayFormatter.wrappableCodeWellText(mcpSubject.tool))
                        .font(.system(size: 12.5, design: .monospaced))
                        .foregroundStyle(AntigravityTheme.inkReading)
                        .lineLimit(3)
                        .fixedSize(horizontal: false, vertical: true)
                        .frame(maxWidth: .infinity, alignment: .leading)
                    if let server = mcpSubject.server, !server.isEmpty {
                        Text(server)
                            .font(.system(size: 12, weight: .regular))
                            .foregroundStyle(AntigravityTheme.inkMuted)
                            .lineLimit(1)
                            .truncationMode(.tail)
                            .fixedSize(horizontal: true, vertical: false)
                    }
                }
                .padding(.horizontal, PocketIonSpacing.s12)
                .padding(.vertical, PocketIonSpacing.s10)
                .background(
                    RoundedRectangle(cornerRadius: 14, style: .continuous)
                        .fill(AntigravityTheme.surfaceCodeBlock)
                )
                .accessibilityIdentifier("card-approval-mcp-subject-\(step.stepIndex)")
            } else if !info.detail.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
                ApprovalScrollableCodeBox(
                    text: info.detail,
                    isMonospaced: info.isMonospaced,
                    lineSpacing: 3.5,
                    horizontalPadding: PocketIonSpacing.s12,
                    verticalPadding: PocketIonSpacing.s10,
                    maxHeight: isCommandExpanded ? 320 : .infinity,
                    maxCollapsedLines: lineMetrics.shouldCollapse ? ApprovalCodeWellMetrics.maxCollapsedLines : nil,
                    showsContainerChrome: true,
                    fadePillTitle: lineMetrics.shouldCollapse
                        ? (isCommandExpanded
                            ? lang.t("Collapse", "收起")
                            : lang.t("Show all \(lineMetrics.displayLineCount) lines", "显示全部 \(lineMetrics.displayLineCount) 行"))
                        : nil,
                    isExpanded: isCommandExpanded,
                    expandPillAccessibilityIdentifier: "btn-approval-expand-\(step.stepIndex)",
                    onToggleExpand: lineMetrics.shouldCollapse ? {
                        let anim = isCommandExpanded
                            ? AntigravityMotion.collapseHeight(reduceMotion: reduceMotion)
                            : AntigravityMotion.expandHeight(reduceMotion: reduceMotion)
                        withAnimation(anim) {
                            isCommandExpanded.toggle()
                        }
                    } : nil
                )
            }

            // 4. Action buttons: Deny + Allow (this time), followed by one-tap remembered scope row when supported on the wire
            if store.approvalNeedsCheck(store.activeCascadeId) {
                Button(lang.t("Approval unconfirmed · Check status", "审批结果待核对 · 查询状态")) {
                    let cid = store.activeCascadeId
                    Task { await store.checkPendingApproval(cid) }
                }
                .accessibilityIdentifier("btn-chat-check-approval")
            } else {
                PocketIonApprovalActionPair(
                    denyTitle: lang.t("Deny", "拒绝"),
                    allowTitle: isSubmitting ? lang.t("Allowing…", "允许中…") : lang.t("Allow", "允许"),
                    allowSystemImage: nil,
                    isSubmitting: isSubmitting,
                    denyWidth: 104,
                    denyRole: isDocked ? .glass : .secondary,
                    spacing: PocketIonSpacing.s8,
                    buttonSize: isDocked ? .large : .compact,
                    denyAccessibilityIdentifier: denyAccessibilityId,
                    allowAccessibilityIdentifier: allowAccessibilityId,
                    allowAccessibilityHint: nil,
                    onDeny: {
                        resolve(decision: .reject)
                    },
                    onAllow: {
                        resolve(decision: .allowOnce)
                    }
                )

                if info.supportsScopedAllow {
                    let allowAlways = (riskLine == nil)
                    VStack(spacing: 4) {
                        HStack(spacing: PocketIonSpacing.s8) {
                            Button {
                                AntigravityHaptics.selection()
                                resolve(decision: .allowInConversation)
                            } label: {
                                Text(lang.t("Allow in this chat", "本会话内允许"))
                                    .font(.system(size: 15, weight: .semibold))
                                    .foregroundStyle(AntigravityTheme.inkReading)
                                    .lineLimit(1)
                                    .minimumScaleFactor(0.85)
                                    .frame(maxWidth: .infinity, minHeight: 44)
                                    .contentShape(Capsule())
                            }
                            .buttonStyle(.plain)
                            .disabled(isSubmitting)
                            .accessibilityIdentifier("btn-step-allow-chat-\(step.stepIndex)")

                            if allowAlways {
                                Button {
                                    AntigravityHaptics.selection()
                                    resolve(decision: .alwaysAllow)
                                } label: {
                                    Text(lang.t("Always allow", "始终允许"))
                                        .font(.system(size: 15, weight: .semibold))
                                        .foregroundStyle(AntigravityTheme.inkReading)
                                        .lineLimit(1)
                                        .minimumScaleFactor(0.85)
                                        .frame(maxWidth: .infinity, minHeight: 44)
                                        .contentShape(Capsule())
                                }
                                .buttonStyle(.plain)
                                .disabled(isSubmitting)
                                .accessibilityIdentifier("btn-step-allow-always-\(step.stepIndex)")
                            }
                        }

                        if let remembers = info.remembersPattern, !remembers.isEmpty {
                            HStack(spacing: 4) {
                                Text(lang.t("Remembers", "将记住"))
                                    .font(.system(size: 12, weight: .regular))
                                    .foregroundStyle(AntigravityTheme.inkMuted)
                                Text(remembers)
                                    .font(.system(size: 11.5, design: .monospaced))
                                    .foregroundStyle(AntigravityTheme.inkSecondary)
                                    .lineLimit(1)
                                    .truncationMode(.middle)
                            }
                            .frame(maxWidth: .infinity, alignment: .center)
                            .accessibilityIdentifier("label-approval-remembers-\(step.stepIndex)")
                        }
                    }
                    .padding(.top, -6)
                }
            }
        }
        .padding(PocketIonSpacing.s16)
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
        .accessibilityElement(children: .contain)
        .accessibilityIdentifier(cardAccessibilityId)
    }
}

/// Self-sizing wrapped subject/code well for v3 Simple approval panels.
/// Always wraps lines at spaces (never disables wrapping for long single-line commands).
/// When collapsed past 8 lines, renders a plain leading inline toggle button underneath the well.
internal struct ApprovalScrollableCodeBox: View {
    let text: String
    let highlightedText: AttributedString?
    let isMonospaced: Bool
    let lineSpacing: CGFloat
    let horizontalPadding: CGFloat
    let verticalPadding: CGFloat
    let bottomExtraPadding: CGFloat
    let maxHeight: CGFloat
    let maxCollapsedLines: Int?
    let showsContainerChrome: Bool
    let fadePillTitle: String?
    let isExpanded: Bool
    let expandPillAccessibilityIdentifier: String?
    let onTapCollapsed: (() -> Void)?
    let onToggleExpand: (() -> Void)?

    init(
        text: String,
        highlightedText: AttributedString? = nil,
        isMonospaced: Bool = true,
        lineSpacing: CGFloat = 3.5,
        horizontalPadding: CGFloat = 12,
        verticalPadding: CGFloat = 10,
        bottomExtraPadding: CGFloat = 0,
        maxHeight: CGFloat = .infinity,
        maxCollapsedLines: Int? = nil,
        wrapLines: Bool = true,
        showsBottomFade: Bool = false,
        showsContainerChrome: Bool = true,
        fadePillTitle: String? = nil,
        isExpanded: Bool = false,
        expandPillAccessibilityIdentifier: String? = nil,
        onTapCollapsed: (() -> Void)? = nil,
        onToggleExpand: (() -> Void)? = nil
    ) {
        _ = wrapLines
        _ = showsBottomFade
        self.text = text
        self.highlightedText = highlightedText
        self.isMonospaced = isMonospaced
        self.lineSpacing = lineSpacing
        self.horizontalPadding = horizontalPadding
        self.verticalPadding = verticalPadding
        self.bottomExtraPadding = bottomExtraPadding
        self.maxHeight = maxHeight
        self.maxCollapsedLines = maxCollapsedLines
        self.showsContainerChrome = showsContainerChrome
        self.fadePillTitle = fadePillTitle
        self.isExpanded = isExpanded
        self.expandPillAccessibilityIdentifier = expandPillAccessibilityIdentifier
        self.onTapCollapsed = onTapCollapsed
        self.onToggleExpand = onToggleExpand
    }

    @ViewBuilder
    private var renderedText: some View {
        let wrappable = ApprovalDisplayFormatter.wrappableCodeWellText(text)
        if let highlightedText {
            Text(highlightedText)
        } else if isMonospaced {
            Text(wrappable)
                .font(.system(size: 13, design: .monospaced))
                .foregroundStyle(AntigravityTheme.inkLabel)
        } else {
            Text(wrappable)
                .font(.footnote)
                .foregroundStyle(AntigravityTheme.inkLabel)
        }
    }

    private func wrappedText(lineLimit: Int?) -> some View {
        renderedText
            .lineSpacing(lineSpacing)
            .lineLimit(lineLimit)
            .fixedSize(horizontal: false, vertical: true)
            .frame(maxWidth: .infinity, alignment: .leading)
            .padding(.horizontal, horizontalPadding)
            .padding(.top, verticalPadding)
            .padding(.bottom, verticalPadding + bottomExtraPadding)
    }

    @ViewBuilder
    private var coreBox: some View {
        if !isExpanded, let limit = maxCollapsedLines {
            wrappedText(lineLimit: limit)
                .textSelection(.enabled)
        } else if maxHeight.isFinite {
            wrappedText(lineLimit: nil)
                .hidden()
                .accessibilityHidden(true)
                .frame(minHeight: 40, maxHeight: maxHeight, alignment: .topLeading)
                .clipped()
                .overlay {
                    ScrollView(.vertical, showsIndicators: isExpanded) {
                        wrappedText(lineLimit: nil)
                            .textSelection(.enabled)
                    }
                }
        } else {
            wrappedText(lineLimit: nil)
                .textSelection(.enabled)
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

    @ViewBuilder
    private var styledCodeWell: some View {
        let shape = RoundedRectangle(cornerRadius: 14, style: .continuous)
        if showsContainerChrome {
            interactiveCoreBox
                .background(AntigravityTheme.surfaceCodeBlock, in: shape)
                .clipShape(shape)
        } else {
            interactiveCoreBox
        }
    }

    var body: some View {
        VStack(alignment: .leading, spacing: PocketIonSpacing.s4) {
            styledCodeWell

            if let toggleTitle = fadePillTitle, let onToggleExpand {
                Button {
                    AntigravityHaptics.selection()
                    onToggleExpand()
                } label: {
                    HStack(spacing: PocketIonSpacing.s4) {
                        Text(toggleTitle)
                            .pocketIonFont(.footnoteSemibold, maxPointSize: 15)
                        Image(systemName: isExpanded ? "chevron.up" : "chevron.down")
                            .font(.system(size: 11, weight: .semibold))
                    }
                    .foregroundStyle(AntigravityTheme.inkSecondary)
                    .padding(.horizontal, 2)
                    .frame(minHeight: 32, alignment: .leading)
                    .contentShape(Rectangle())
                }
                .buttonStyle(.plain)
                .accessibilityLabel(toggleTitle)
                .accessibilityValue(isExpanded ? "Expanded" : "Collapsed")
                .accessibilityIdentifier(expandPillAccessibilityIdentifier ?? "btn-approval-expand")
            }
        }
    }
}

// MARK: - Inline Generic Interaction Card

internal struct InlineGenericInteractionCardView: View {
    @Bindable var store: AntigravitySessionStore
    let step: CascadeStep
    let interaction: RequestedInteraction

    private var lang: AppLanguage { store.appearancePreferences.language }

    var body: some View {
        PocketIonGroupedCard(cornerRadius: PocketIonRadii.card) {
            VStack(alignment: .leading, spacing: PocketIonSpacing.s12) {
                VStack(alignment: .leading, spacing: PocketIonSpacing.s4) {
                    Text(
                        interaction.kind == .askQuestion
                            ? lang.t("Question pending", "待回答问题")
                            : lang.t("Permission required", "需要权限审批")
                    )
                    .pocketIonFont(.headline, maxPointSize: 19)
                    .foregroundStyle(AntigravityTheme.inkReading)

                    let subtitle = interaction.askQuestion?.question
                        ?? interaction.filePermission?.absolutePathUri
                        ?? interaction.permission?.target
                        ?? lang.t("Workspace action", "工作区操作")
                    Text(subtitle)
                        .pocketIonFont(interaction.kind == .askQuestion ? .footnote : .mono, maxPointSize: 15)
                        .foregroundStyle(AntigravityTheme.inkSecondary)
                        .fixedSize(horizontal: false, vertical: true)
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
                        denyWidth: 104,
                        denyRole: .secondary,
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
            .padding(PocketIonSpacing.s16)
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
