import SwiftUI
import AntigravityData

/// Floating, categorized `/` Slash Command & Skill autocomplete card aligned with
/// Antigravity 2.0 Web (`antigravity.google.com`) and `docs/ue/ios/ios-slash.png`.
///
/// Key layout invariants:
/// - Hosted in a parent `ZStack(alignment: .bottom)` above the composer card so it NEVER gets
///   trapped inside the Home project/branch card or crushed by the hero greeting + software keyboard.
/// - Computes explicit bounded height (`min(contentHeight, maxHeight)`) so SwiftUI's `ScrollView`
///   never collapses to a single clipped row, while scrolling smoothly across all matching commands
///   and dynamically discovered workspace/global/plugin skills.
public struct SlashCommandAutocompletePopupView: View {
    public var commands: [SlashCommandItem]
    public var workspaceName: String?
    public var language: AppLanguage
    public var maxHeight: CGFloat
    public var onSelect: (SlashCommandItem) -> Void
    public var onDismiss: () -> Void

    @Environment(\.colorScheme) private var colorScheme

    public init(
        commands: [SlashCommandItem],
        workspaceName: String? = nil,
        language: AppLanguage,
        maxHeight: CGFloat = 340,
        onSelect: @escaping (SlashCommandItem) -> Void,
        onDismiss: @escaping () -> Void
    ) {
        self.commands = commands
        self.workspaceName = workspaceName
        self.language = language
        self.maxHeight = maxHeight
        self.onSelect = onSelect
        self.onDismiss = onDismiss
    }

    private func estimatedContentHeight(actionCount: Int, skillCount: Int, pocketIonCount: Int) -> CGFloat {
        // Vertical ScrollView padding (12pt) + section headers + 52pt per row + 2pt spacing.
        var total: CGFloat = 14
        var itemCount = 0
        if actionCount > 0 {
            total += 28
            total += CGFloat(actionCount) * 52
            itemCount += 1 + actionCount
        }
        if skillCount > 0 {
            if actionCount > 0 {
                total += 9
                itemCount += 1
            }
            total += 28
            total += CGFloat(skillCount) * 52
            itemCount += 1 + skillCount
        }
        if pocketIonCount > 0 {
            if actionCount > 0 || skillCount > 0 {
                total += 9
                itemCount += 1
            }
            total += 28
            total += CGFloat(pocketIonCount) * 52
            itemCount += 1 + pocketIonCount
        }
        if itemCount > 1 {
            total += CGFloat(itemCount - 1) * PocketIonSpacing.s2
        }
        return max(72, total)
    }

    private func resolvedScrollHeight(actionCount: Int, skillCount: Int, pocketIonCount: Int) -> CGFloat {
        let desired = estimatedContentHeight(
            actionCount: actionCount,
            skillCount: skillCount,
            pocketIonCount: pocketIonCount
        )
        return min(desired, max(72, maxHeight))
    }

    private var skillsSectionTitle: String {
        if let workspaceName, !workspaceName.isEmpty {
            return language.t("Skills · \(workspaceName)", "技能 · \(workspaceName)")
        }
        return language.t("Skills", "技能")
    }

    private var highlightedRowFill: Color {
        colorScheme == .dark
            ? Color.white.opacity(0.08)
            : Color.black.opacity(0.05)
    }

    public var body: some View {
        let actionCommands = commands.filter { !$0.isSkillSection && !$0.isPocketIonSection }
        let skillCommands = commands.filter { $0.isSkillSection }
        let pocketIonCommands = commands.filter { $0.isPocketIonSection }
        let firstCommandId = actionCommands.first?.id ?? skillCommands.first?.id ?? pocketIonCommands.first?.id
        let scrollHeight = resolvedScrollHeight(
            actionCount: actionCommands.count,
            skillCount: skillCommands.count,
            pocketIonCount: pocketIonCommands.count
        )

        ScrollView(.vertical, showsIndicators: true) {
            LazyVStack(alignment: .leading, spacing: PocketIonSpacing.s2) {
                if !actionCommands.isEmpty {
                    sectionHeader(
                        language.t("Commands", "快捷指令"),
                        showsDismiss: true
                    )
                    ForEach(actionCommands) { cmd in
                        commandRow(cmd, isHighlighted: cmd.id == firstCommandId)
                    }
                }

                if !skillCommands.isEmpty {
                    if !actionCommands.isEmpty {
                        PocketIonInsetDivider(leadingInset: PocketIonSpacing.s10, trailingInset: PocketIonSpacing.s10)
                            .padding(.vertical, PocketIonSpacing.s4)
                    }
                    sectionHeader(
                        skillsSectionTitle,
                        showsDismiss: actionCommands.isEmpty
                    )
                    ForEach(skillCommands) { cmd in
                        commandRow(cmd, isHighlighted: cmd.id == firstCommandId)
                    }
                }

                if !pocketIonCommands.isEmpty {
                    if !actionCommands.isEmpty || !skillCommands.isEmpty {
                        PocketIonInsetDivider(leadingInset: PocketIonSpacing.s10, trailingInset: PocketIonSpacing.s10)
                            .padding(.vertical, PocketIonSpacing.s4)
                    }
                    sectionHeader(
                        language.t("PocketIon · Not sent to the agent", "PocketIon · 不会发送给代理"),
                        showsDismiss: actionCommands.isEmpty && skillCommands.isEmpty
                    )
                    ForEach(pocketIonCommands) { cmd in
                        commandRow(cmd, isHighlighted: cmd.id == firstCommandId)
                    }
                }
            }
            .padding(PocketIonSpacing.s6)
        }
        .frame(height: scrollHeight)
        .antigravitySoftVerticalScrollEdges()
        .antigravityLiquidGlassPopover(cornerRadius: PocketIonRadii.menu)
        .accessibilityElement(children: .contain)
        .accessibilityIdentifier("composer-slash-popup")
    }

    private func sectionHeader(_ title: String, showsDismiss: Bool) -> some View {
        HStack(spacing: PocketIonSpacing.s8) {
            Text(title)
                .pocketIonFont(.caption1, maxPointSize: 14)
                .fontWeight(.semibold)
                .foregroundStyle(AntigravityTheme.inkSecondary)
                .lineLimit(1)

            Spacer(minLength: PocketIonSpacing.s4)

            if showsDismiss {
                Button(action: onDismiss) {
                    Image(systemName: "xmark")
                        .font(.system(size: 11, weight: .semibold))
                        .foregroundStyle(AntigravityTheme.inkSecondary)
                        .frame(width: 24, height: 24)
                        .contentShape(Circle())
                }
                .buttonStyle(.plain)
                .accessibilityLabel(language.t("Dismiss slash commands", "关闭快捷指令列表"))
                .accessibilityIdentifier("composer-slash-dismiss")
            }
        }
        .padding(.horizontal, PocketIonSpacing.s10)
        .padding(.top, PocketIonSpacing.s4)
        .padding(.bottom, PocketIonSpacing.s2)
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

                VStack(alignment: .leading, spacing: PocketIonSpacing.s2) {
                    HStack(spacing: PocketIonSpacing.s6) {
                        Text(cmd.command)
                            .pocketIonFont(.mono, maxPointSize: 16)
                            .fontWeight(.semibold)
                            .foregroundStyle(AntigravityTheme.inkReading)
                            .lineLimit(1)

                        if cmd.requiresPaidPlan {
                            badgePill(
                                title: "Pro",
                                foreground: PocketIonAccentSlot.ionBlue.textColor,
                                background: PocketIonAccentSlot.ionBlue.softCarrierFill
                            )
                        } else if let scope = cmd.scopeLabel, !scope.isEmpty {
                            badgePill(
                                title: localizedScope(scope),
                                foreground: AntigravityTheme.inkSecondary,
                                background: AntigravityTheme.surfaceWell
                            )
                        }
                    }

                    Text(localizedSummary(for: cmd))
                        .pocketIonFont(.caption1, maxPointSize: 14)
                        .foregroundStyle(AntigravityTheme.inkSecondary)
                        .lineLimit(1)
                        .truncationMode(.tail)
                }

                Spacer(minLength: PocketIonSpacing.s4)
            }
            .padding(.horizontal, PocketIonSpacing.s10)
            .padding(.vertical, PocketIonSpacing.s6)
            .frame(minHeight: 48, alignment: .leading)
            .background(
                RoundedRectangle(cornerRadius: 16, style: .continuous)
                    .fill(isHighlighted ? highlightedRowFill : Color.clear)
            )
            .contentShape(Rectangle())
        }
        .buttonStyle(AntigravityTactileButtonStyle(pressedScale: 0.985, pressedOpacity: 0.88))
        .accessibilityIdentifier("composer-slash-item-\(cmd.command.dropFirst())")
    }

    private func accentSlot(for cmd: SlashCommandItem) -> PocketIonAccentSlot {
        switch cmd.command.lowercased() {
        case "/plan", "/model":
            return .ionBlue
        case "/swarm", "/teamwork", "/boost", "/grill-me", "/generative_ui":
            return .violet
        case "/compact", "/browser", "/run-workflow", "/btw", "/feedback":
            return .cyan
        case "/schedule", "/goal", "/automation":
            return .amber
        case "/learn", "/new", "/clear", "/conversations":
            return .emerald
        case "/permissions":
            return .coral
        default:
            return cmd.isSkillSection ? .violet : .ionBlue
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

    private func localizedScope(_ scope: String) -> String {
        switch scope.lowercased() {
        case "workspace", "project": return language.t("Project", "项目")
        case "global": return language.t("Global", "全局")
        case "plugin": return language.t("Plugin", "插件")
        case "built-in": return language.t("Built-in", "内置")
        default: return scope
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
