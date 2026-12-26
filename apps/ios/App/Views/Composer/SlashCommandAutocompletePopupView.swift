import SwiftUI
import AntigravityData

/// Floating `/` Slash Command & Skill autocomplete card aligned with PocketIon UE v4
/// (`v2-ios-slash`, `v2-ds-composer-budget`).
///
/// Key layout invariants:
/// - Anchored 8 pt above the docked composer, growing upward to fit its rows up to 8 pt under the top bar.
/// - No section headers, no dividers, no close button: one muted hint line (`"Commands and skills"`)
///   and each row states its kind on the right (`Command`, `Skill`, or `PocketIon`).
/// - First row is highlighted and selected on Return; swipe down to dismiss.
/// - With no rows (a typed query that no loaded command matches yet) it shows one loading line.
public struct SlashCommandAutocompletePopupView: View {
    public var commands: [SlashCommandItem]
    public var workspaceName: String?
    public var language: AppLanguage
    public var maxHeight: CGFloat
    public var hasActiveQuery: Bool
    public var isLoading: Bool
    public var onRetry: (() -> Void)?
    public var onSelect: (SlashCommandItem) -> Void
    public var onTopCommandChanged: ((SlashCommandItem?) -> Void)?
    public var onDismiss: () -> Void

    @Environment(\.colorScheme) private var colorScheme
    @State private var measuredChromeHeight: CGFloat = 0
    @State private var measuredContentHeight: CGFloat = 0
    @State private var hasTriggeredOverscrollDismiss: Bool = false

    public init(
        commands: [SlashCommandItem],
        workspaceName: String? = nil,
        language: AppLanguage,
        maxHeight: CGFloat = 480,
        hasActiveQuery: Bool = false,
        isLoading: Bool = false,
        onRetry: (() -> Void)? = nil,
        onSelect: @escaping (SlashCommandItem) -> Void,
        onTopCommandChanged: ((SlashCommandItem?) -> Void)? = nil,
        onDismiss: @escaping () -> Void
    ) {
        self.commands = commands
        self.workspaceName = workspaceName
        self.language = language
        self.maxHeight = maxHeight
        self.hasActiveQuery = hasActiveQuery
        self.isLoading = isLoading
        self.onRetry = onRetry
        self.onSelect = onSelect
        self.onTopCommandChanged = onTopCommandChanged
        self.onDismiss = onDismiss
    }

    private var orderedCommands: [SlashCommandItem] {
        // When the user is actively filtering (`/mo`), preserve `SlashCommandItem.filterForDraft`'s
        // relevance ranking so exact/prefix skill matches (`/mobile-use`) stay ahead of weak
        // summary-substring matches on system commands (`/goal`, `/teamwork`).
        if hasActiveQuery {
            return commands
        }
        let actionCommands = commands.filter { !$0.isSkillSection && !$0.isPocketIonSection }
        let skillCommands = commands.filter { $0.isSkillSection }
        let pocketIonCommands = commands.filter { $0.isPocketIonSection }
        return actionCommands + skillCommands + pocketIonCommands
    }

    private var estimatedChromeHeight: CGFloat { 36 }

    /// The texts of a row don't grow, so neither does the row.
    private static let rowHeight: CGFloat = 48

    private func estimatedContentHeight(rowCount: Int) -> CGFloat {
        max(56, PocketIonSpacing.s6 + CGFloat(rowCount) * Self.rowHeight)
    }

    private func resolvedScrollHeight(rowCount: Int) -> CGFloat {
        let chromeHeight = measuredChromeHeight > 1 ? measuredChromeHeight : estimatedChromeHeight
        let availableScroll = max(56, maxHeight - chromeHeight)
        let desired = measuredContentHeight > 1 ? measuredContentHeight : estimatedContentHeight(rowCount: rowCount)
        return min(desired, availableScroll)
    }

    /// Five rows, or as many as fit above the keyboard.
    private var skeletonHeight: CGFloat {
        let chromeHeight = measuredChromeHeight > 1 ? measuredChromeHeight : estimatedChromeHeight
        let rows = CGFloat(PocketIonSpec.Limit.skeletonRows) * Self.rowHeight
        return min(rows, max(Self.rowHeight, maxHeight - chromeHeight))
    }

    private var highlightedRowFill: Color {
        colorScheme == .dark
            ? Color.white.opacity(0.08)
            : Color.black.opacity(0.07)
    }

    private var swipeDownDismissGesture: some Gesture {
        DragGesture(minimumDistance: 18, coordinateSpace: .local)
            .onEnded { value in
                if value.translation.height > 28 && value.translation.height > abs(value.translation.width) {
                    onDismiss()
                }
            }
    }

    public var body: some View {
        let items = orderedCommands
        let firstCommand = items.first

        VStack(alignment: .leading, spacing: 0) {
            HStack(spacing: PocketIonSpacing.s8) {
                Text(language.t("Commands and skills", "命令与技能"))
                    .font(.system(size: 13, weight: .semibold))
                    .foregroundStyle(AntigravityTheme.inkSecondary)
                    .lineLimit(1)
                    .truncationMode(.tail)
                Spacer(minLength: PocketIonSpacing.s4)
                if isLoading {
                    // The grey bars say it already.
                    if !items.isEmpty {
                        PocketIonRingSpinner(
                            size: PocketIonSpec.Ring.inline,
                            label: PocketIonWords.loading(language.t("skills", "技能"), language)
                        )
                        .accessibilityIdentifier("composer-slash-loading")
                    }
                } else if let onRetry {
                    Button(action: onRetry) {
                        Text(language.t("Retry", "重试"))
                            .font(.system(size: 13, weight: .semibold))
                            .foregroundStyle(AntigravityTheme.inkReading)
                    }
                    .buttonStyle(.plain)
                    .accessibilityIdentifier("composer-slash-retry")
                }
            }
            .padding(.horizontal, PocketIonSpacing.s16)
            .padding(.top, PocketIonSpacing.s14)
            .padding(.bottom, PocketIonSpacing.s6)
            .contentShape(Rectangle())
            .gesture(swipeDownDismissGesture)
            .onGeometryChange(for: CGFloat.self) { $0.size.height } action: { newHeight in
                if newHeight > 1, abs(measuredChromeHeight - newHeight) > 1 {
                    measuredChromeHeight = newHeight
                }
            }
            .accessibilityIdentifier("composer-slash-hint")

            if items.isEmpty {
                PocketIonSkeletonListCard(
                    label: language.t("skills", "技能"),
                    lines: 2,
                    hasLead: true,
                    isInBox: false,
                    fixedHeight: Self.rowHeight,
                    identifier: "composer-slash-awaiting"
                )
                .frame(height: skeletonHeight, alignment: .top)
                .clipped()
                .contentShape(Rectangle())
                .gesture(swipeDownDismissGesture)
            } else {
                commandList(items, firstCommand: firstCommand)
            }
        }
        .antigravityLiquidGlassPopover(cornerRadius: PocketIonRadii.menu)
        .onChange(of: firstCommand?.id, initial: true) { _, _ in
            onTopCommandChanged?(firstCommand)
        }
        .accessibilityElement(children: .contain)
        .accessibilityIdentifier("composer-slash-popup")
    }

    private func commandList(_ items: [SlashCommandItem], firstCommand: SlashCommandItem?) -> some View {
        ScrollView(.vertical, showsIndicators: true) {
            LazyVStack(alignment: .leading, spacing: 0) {
                ForEach(items) { cmd in
                    commandRow(cmd, isHighlighted: cmd.id == firstCommand?.id)
                }
            }
            .padding(.horizontal, PocketIonSpacing.s6)
            .padding(.bottom, PocketIonSpacing.s6)
            .onGeometryChange(for: CGFloat.self) { $0.size.height } action: { newHeight in
                if newHeight > 1, abs(measuredContentHeight - newHeight) > 1 {
                    measuredContentHeight = newHeight
                }
            }
        }
        .frame(height: resolvedScrollHeight(rowCount: items.count))
        .onScrollGeometryChange(for: Bool.self) { geometry in
            geometry.contentOffset.y < -44
        } action: { _, pulledPastTop in
            if pulledPastTop && !hasTriggeredOverscrollDismiss {
                hasTriggeredOverscrollDismiss = true
                onDismiss()
            } else if !pulledPastTop && hasTriggeredOverscrollDismiss {
                hasTriggeredOverscrollDismiss = false
            }
        }
        .antigravitySoftVerticalScrollEdges()
    }

    private func commandRow(_ cmd: SlashCommandItem, isHighlighted: Bool) -> some View {
        Button {
            AntigravityHaptics.selection()
            onSelect(cmd)
        } label: {
            HStack(spacing: PocketIonSpacing.s12) {
                AntigravityIconBadge(
                    systemName: cmd.icon.sfSymbolName,
                    slot: accentSlot(for: cmd)
                )

                VStack(alignment: .leading, spacing: 1) {
                    HStack(spacing: PocketIonSpacing.s6) {
                        Text(cmd.command)
                            .font(.system(size: 15, weight: .semibold, design: .monospaced))
                            .foregroundStyle(AntigravityTheme.inkReading)
                            .lineLimit(1)

                        if cmd.requiresPaidPlan {
                            badgePill(
                                title: "Pro",
                                foreground: PocketIonAccentSlot.ionBlue.textColor,
                                background: PocketIonAccentSlot.ionBlue.softCarrierFill
                            )
                        }
                    }

                    Text(localizedSummary(for: cmd))
                        .font(.system(size: 12, weight: .regular))
                        .foregroundStyle(AntigravityTheme.inkSecondary)
                        .lineLimit(1)
                        .truncationMode(.tail)
                }
                .frame(maxWidth: .infinity, alignment: .leading)

                Text(localizedKind(for: cmd))
                    .font(.system(size: 13, weight: .regular))
                    .foregroundStyle(AntigravityTheme.inkMuted)
                    .lineLimit(1)
                    .fixedSize()
            }
            .padding(.horizontal, PocketIonSpacing.s10)
            .padding(.vertical, 5)
            .frame(minHeight: Self.rowHeight, alignment: .leading)
            .background(
                RoundedRectangle(cornerRadius: 16, style: .continuous)
                    .fill(isHighlighted ? highlightedRowFill : Color.clear)
            )
            .contentShape(Rectangle())
        }
        .buttonStyle(AntigravityTactileButtonStyle(pressedScale: 0.985, pressedOpacity: 0.88))
        .accessibilityIdentifier("composer-slash-item-\(cmd.command.dropFirst())")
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

    private func badgePill(title: String, foreground: Color, background: Color) -> some View {
        Text(title)
            .pocketIonFont(.caption2, maxPointSize: 13)
            .fontWeight(.semibold)
            .foregroundStyle(foreground)
            .padding(.horizontal, PocketIonSpacing.s6)
            .padding(.vertical, PocketIonSpacing.s2)
            .background(background, in: Capsule())
            .fixedSize()
    }

    private func localizedSummary(for cmd: SlashCommandItem) -> String {
        guard language == .zhHans else { return cmd.summary }
        switch cmd.command.lowercased() {
        case "/plan": return "先探索代码库，再起草可审查的分步实施计划"
        case "/grill-me": return "逐题访谈对齐需求与设计决策，再开始执行"
        case "/goal": return "持续自主推进与验证，直至完整达成目标"
        case "/compact": return "压缩总结当前对话上下文以释放窗口，可附带后续指令"
        case "/schedule": return "在当前对话内设置一次性定时提醒或周期任务"
        case "/browser": return "调用浏览器子代理浏览网页、排查问题或交互测试"
        case "/boost": return "多代理深度推理与对抗验证，攻克复杂难题"
        case "/swarm": return "并行调度多名具名工作代理与验证者协作完成大任务"
        case "/teamwork": return "组建自主代理团队协同推进大型多阶段项目"
        case "/run-workflow": return "生成并审批 Python 动态编排脚本，并行/流水线执行"
        case "/learn": return "将本次会话的经验与纠偏沉淀为持久化规则和技能"
        case "/automation": return "交互式引导创建跨项目定时循环自动化任务"
        case "/plugin": return "安装、启停、管理或创建扩展插件（技能/规则/MCP）"
        case "/new": return "清空当前会话视图并新建一段全新对话（别名 /clear）"
        case "/model": return "打开模型与思考深度选择器"
        case "/permissions": return "切换当前对话的权限预设（审查/默认/自动/极速）"
        case "/generative_ui": return "在对话内渲染交互式 HTML 图表、架构图与控件"
        case "/agy-customizations": return "查看与编写规则、技能、插件、Hook 与 MCP 配置"
        case "/antigravity-guide": return "内置 Antigravity 2.0 功能与工作流速查指南"
        case "/conversations": return "列出、搜索、重命名、置顶、归档或新建本地会话"
        case "/mcp-app-development": return "构建、打包、主题化与调试交互式 MCP Apps"
        case "/migrate-agent-settings": return "从 Claude Code / Codex / Cursor / Gemini CLI 导入配置"
        case "/migrate-workflows": return "将旧版 Workflows 迁移为现代 Agent Skills"
        case "/feedback": return "在 GitHub 上为 PocketIon 提交问题或建议"
        default: return cmd.summary
        }
    }
}
