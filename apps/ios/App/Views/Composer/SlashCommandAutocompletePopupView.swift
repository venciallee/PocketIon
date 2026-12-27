import SwiftUI
import AntigravityData

/// Commands and skills while you type `/` (UE `v2-ios-slash`). It brings the rows; `PocketIonSuggestionPanel` is the rest.
/// The host shows it as long as a command is being typed, also when nothing matches.
public struct SlashCommandAutocompletePopupView: View {
    private let commands: [SlashCommandItem]
    private let query: String
    private let language: AppLanguage
    private let maxHeight: CGFloat
    private let isLoading: Bool
    private let onRetry: (() -> Void)?
    private let onSelect: (SlashCommandItem) -> Void
    private let onTopCommandChanged: ((SlashCommandItem?) -> Void)?
    private let onDismiss: () -> Void

    /// - Parameter query: the letters after the `/`, as they were typed. Empty for a `/` alone.
    public init(
        commands: [SlashCommandItem],
        query: String = "",
        language: AppLanguage,
        maxHeight: CGFloat = 480,
        isLoading: Bool = false,
        onRetry: (() -> Void)? = nil,
        onSelect: @escaping (SlashCommandItem) -> Void,
        onTopCommandChanged: ((SlashCommandItem?) -> Void)? = nil,
        onDismiss: @escaping () -> Void
    ) {
        self.commands = commands
        self.query = query
        self.language = language
        self.maxHeight = maxHeight
        self.isLoading = isLoading
        self.onRetry = onRetry
        self.onSelect = onSelect
        self.onTopCommandChanged = onTopCommandChanged
        self.onDismiss = onDismiss
    }

    private var orderedCommands: [SlashCommandItem] {
        // While you filter (`/mo`), the order of `SlashCommandItem.filterForDraft` stays, so an exact match
        // (`/mobile-use`) is ahead of one that only has the letters in its description (`/goal`).
        guard query.isEmpty else { return commands }
        let actionCommands = commands.filter { !$0.isSkillSection && !$0.isPocketIonSection }
        let skillCommands = commands.filter { $0.isSkillSection }
        let pocketIonCommands = commands.filter { $0.isPocketIonSection }
        return actionCommands + skillCommands + pocketIonCommands
    }

    private var trailing: PocketIonSuggestionTrailing {
        if isLoading { return .working(on: language.t("skills", "技能"), identifier: "composer-slash-loading") }
        if let onRetry { return .retry(identifier: "composer-slash-retry", action: onRetry) }
        return .nothing
    }

    private var emptyLine: PocketIonSuggestionEmptyLine {
        isLoading
            ? .waiting(for: language.t("skills", "技能"), identifier: "composer-slash-awaiting")
            : .says(PocketIonWords.noMatches(query, language), identifier: "composer-slash-empty")
    }

    public var body: some View {
        let items = orderedCommands
        let first = items.first
        PocketIonSuggestionPanel(
            hint: language.t("Commands and skills", "命令与技能"),
            hintIdentifier: "composer-slash-hint",
            trailing: trailing,
            rowCount: items.count,
            emptyLine: emptyLine,
            language: language,
            maxHeight: maxHeight,
            accessibilityIdentifier: "composer-slash-popup",
            onDismiss: onDismiss
        ) {
            ForEach(items) { command in
                row(command, isHighlighted: command.id == first?.id)
            }
        }
        .onChange(of: first?.id, initial: true) { _, _ in
            onTopCommandChanged?(first)
        }
    }

    private func row(_ command: SlashCommandItem, isHighlighted: Bool) -> some View {
        PocketIonSuggestionRow(
            title: command.command,
            isMono: true,
            badge: command.requiresPaidPlan ? "Pro" : nil,
            line: TimedText([localizedSummary(for: command)], nil, language),
            kind: localizedKind(for: command),
            isHighlighted: isHighlighted,
            identifier: "composer-slash-item-\(command.command.dropFirst())",
            action: { onSelect(command) }
        ) {
            AntigravityIconBadge(systemName: command.icon.sfSymbolName, slot: accentSlot(for: command))
        }
    }

    private func localizedKind(for cmd: SlashCommandItem) -> String {
        if cmd.isPocketIonSection {
            return "PocketIon"
        }
        if cmd.isSkillSection {
            return language.t("Skill", "技能")
        }
        return language.t("Command", "命令")
    }

    private func accentSlot(for cmd: SlashCommandItem) -> PocketIonAccentSlot {
        if cmd.isPocketIonSection {
            return .neutral
        }
        if cmd.isSkillSection {
            return .cyan
        }
        switch cmd.command.lowercased() {
        case "/plan", "/model":
            return .ionBlue
        case "/btw", "/swarm", "/teamwork", "/boost", "/grill-me", "/generative_ui":
            return .violet
        case "/review", "/learn", "/browser", "/new", "/clear", "/conversations":
            return .emerald
        case "/compact":
            return .neutral
        case "/schedule", "/goal", "/automation":
            return .amber
        case "/permissions":
            return .coral
        default:
            return .ionBlue
        }
    }

    private func localizedSummary(for cmd: SlashCommandItem) -> String {
        guard language == .zhHans else { return cmd.summary }
        switch cmd.command.lowercased() {
        case "/plan": return "先探索代码库，再起草可审查的分步实施计划"
        case "/grill-me": return "逐题访谈对齐需求与设计决策，再开始执行"
        case "/goal": return "持续自主推进与验证，直至完整达成目标"
        case "/compact": return "压缩总结当前对话上下文以释放窗口，可附带后续指令"
        case "/schedule": return "在当前对话内设置一次性定时提醒或周期任务"
        case "/browser": return "调用浏览器子 Agent 浏览网页、排查问题或交互测试"
        case "/boost": return "多个 Agent 深度推理与对抗验证，攻克复杂难题"
        case "/swarm": return "并行调度多个具名 Agent 与验证者协作完成大任务"
        case "/teamwork": return "组建自主 Agent 团队协同推进大型多阶段项目"
        case "/run-workflow": return "生成并审批 Python 动态编排脚本，并行/流水线执行"
        case "/learn": return "将本次对话的经验与纠偏沉淀为持久化规则和技能"
        case "/automation": return "交互式引导创建跨项目定时循环自动化任务"
        case "/plugin": return "安装、启停、管理或创建扩展插件（技能/规则/MCP）"
        case "/new": return "清空当前对话视图并新建一段全新对话（别名 /clear）"
        case "/model": return "打开模型与思考深度选择器"
        case "/permissions": return "切换当前对话的权限预设（审查/默认/自动/极速）"
        case "/generative_ui": return "在对话内渲染交互式 HTML 图表、架构图与控件"
        case "/agy-customizations": return "查看与编写规则、技能、插件、Hook 与 MCP 配置"
        case "/antigravity-guide": return "内置 Antigravity 2.0 功能与工作流速查指南"
        case "/conversations": return "列出、搜索、重命名、置顶、归档或新建本地对话"
        case "/mcp-app-development": return "构建、打包、主题化与调试交互式 MCP Apps"
        case "/migrate-agent-settings": return "从 Claude Code / Codex / Cursor / Gemini CLI 导入配置"
        case "/migrate-workflows": return "将旧版 Workflows 迁移为现代 Agent Skills"
        case "/feedback": return "在 GitHub 上为 PocketIon 提交问题或建议"
        default: return cmd.summary
        }
    }
}
