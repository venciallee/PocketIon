import Foundation

// MARK: - Bilingual Model Localization Helpers (English / Simplified Chinese)

public extension PrimaryTab {
    func localizedTitle(for language: AppLanguage) -> String {
        switch self {
        case .agents: return language.t("Agents", "Agent")
        case .automations: return language.t("Automations", "自动化")
        case .settings: return language.t("Settings", "设置")
        }
    }
}

public extension AgentsQuickFilter {
    func localizedTitle(for language: AppLanguage) -> String {
        switch self {
        case .all: return language.t("All", "全部")
        case .running: return language.t("Running", "运行中")
        case .needsYou: return language.t("Needs you", "待处理")
        case .unread: return language.t("Unread", "未读")
        }
    }
}

public extension DisplayGroupBy {
    func localizedTitle(for language: AppLanguage) -> String {
        switch self {
        case .project: return language.t("Project", "项目")
        case .host: return language.t("Device", "设备")
        case .none: return language.t("None", "不分组")
        }
    }
}

public extension ConversationSortField {
    func localizedTitle(for language: AppLanguage) -> String {
        switch self {
        case .lastUpdated: return language.t("Last Updated", "最近更新")
        case .dateCreated: return language.t("Date Created", "创建时间")
        case .title: return language.t("Title", "标题")
        }
    }
}

public extension ProjectRuntimeTarget {
    func localizedTitle(for language: AppLanguage) -> String {
        switch self {
        case .macBookPro: return PocketIonWords.thisComputer(language)
        case .cloud: return PocketIonWords.cloud(language)
        }
    }

    func localizedDescription(for language: AppLanguage) -> String {
        switch self {
        case .macBookPro:
            return language.t(
                "Runs on your paired computer with direct access to its files.",
                "在已配对的电脑上运行，可直接访问其中的文件。"
            )
        case .cloud:
            return language.t(
                "Runs in its own cloud VM and keeps working while your computer sleeps.",
                "在独立云端虚拟机中运行，电脑休眠时也可继续执行。"
            )
        }
    }
}

public extension ProjectSourceKind {
    func localizedTitle(for language: AppLanguage) -> String {
        switch self {
        case .noResource: return language.t("None", "不关联")
        case .githubRepo: return language.t("GitHub", "GitHub")
        case .driveFolder: return language.t("Google Drive", "Google Drive")
        }
    }
}

public extension ThinkingEffortLevel {
    func localizedTitle(for language: AppLanguage) -> String {
        switch self {
        case .low: return language.t("Low", "低")
        case .medium: return language.t("Medium", "中")
        case .high: return language.t("High", "高")
        case .extra: return language.t("Extra", "极高")
        }
    }
}

public extension CascadeExecutionMode {
    func localizedTitle(for language: AppLanguage) -> String {
        switch self {
        case .planning: return language.t("Planning", "规划")
        case .fast: return language.t("Fast", "快速")
        }
    }

    func localizedSummaryDescription(for language: AppLanguage) -> String {
        switch self {
        case .planning:
            return language.t(
                "Plans first and writes artifacts for you to review",
                "先制定计划并生成产物供你审核"
            )
        case .fast:
            return language.t(
                "Acts directly — best for small, local edits",
                "直接执行操作，适合轻量、局部的修改"
            )
        }
    }
}

public extension AgentPermissionPreset {
    func localizedTitle(for language: AppLanguage) -> String {
        switch self {
        case .requestReview: return language.t("Request Review", "请求审核")
        case .defaultPolicy: return language.t("Default", "默认")
        case .auto: return language.t("Auto", "自动")
        case .turbo: return language.t("Turbo", "极速")
        case .inheritGlobal: return language.t("Use Global Settings", "跟随全局设置")
        }
    }

    /// Why Cloud has one row less, with the names the rows have.
    static func whereAutoRuns(_ language: AppLanguage) -> String {
        let auto = AgentPermissionPreset.auto.localizedTitle(for: language)
        let review = AgentPermissionPreset.requestReview.localizedTitle(for: language)
        let turbo = AgentPermissionPreset.turbo.localizedTitle(for: language)
        return language.t(
            "\(auto) runs only on your own computer. Cloud offers \(review) or \(turbo).",
            "“\(auto)”仅在你自己的电脑上运行。云端提供“\(review)”或“\(turbo)”。"
        )
    }

    func localizedSummaryDescription(for language: AppLanguage) -> String {
        switch self {
        case .requestReview, .defaultPolicy:
            return language.t("Runs in sandbox; asks before sensitive operations.", "沙箱内自动运行，敏感操作前征求确认。")
        case .auto:
            return language.t("Automatically decide if commands run.", "自动判断是否直接执行命令。")
        case .turbo:
            return language.t("Run all commands without restrictions.", "无限制自动执行所有命令。")
        case .inheritGlobal:
            return language.t(
                "Follows the permissions set on your computer or in Cloud.",
                "沿用电脑或云端的全局权限设置。"
            )
        }
    }

    func localizedShortDescription(for language: AppLanguage) -> String {
        switch self {
        case .requestReview, .defaultPolicy:
            return language.t(
                "Sandboxed terminal commands run safely; asks before sensitive actions or when unsandboxed.",
                "有终端沙箱时安全自动执行，敏感操作或无沙箱时先征求确认。"
            )
        case .auto:
            return language.t(
                "Sandboxed by default; safe outside-sandbox commands auto-evaluated.",
                "默认沙箱运行；沙箱外安全命令自动评估放行。"
            )
        case .turbo:
            return language.t(
                "Unrestricted local commands and file access (sensitive browser gates remain).",
                "无限制本地命令与文件访问（仍保留敏感浏览器确认门控）。"
            )
        case .inheritGlobal:
            return language.t(
                "Follows the permissions set on your computer or in Cloud.",
                "沿用电脑或云端的全局权限设置。"
            )
        }
    }
}

public extension AppAppearanceMode {
    func localizedTitle(for language: AppLanguage) -> String {
        switch self {
        case .system: return language.t("System", "跟随系统")
        case .dark: return language.t("Dark", "深色")
        case .light: return language.t("Light", "浅色")
        }
    }
}

public extension InterfaceLayoutMode {
    func localizedTitle(for language: AppLanguage) -> String {
        switch self {
        case .softwareEngineering: return language.t("Software Engineering", "软件工程")
        case .knowledgeWork: return language.t("Knowledge Work", "知识工作")
        }
    }
}

public extension AutomationSectionKind {
    func localizedTitle(for language: AppLanguage) -> String {
        switch self {
        case .scheduled: return language.t("SCHEDULED", "定时")
        case .alwaysOn: return language.t("ALWAYS ON", "常驻运行")
        case .paused: return language.t("PAUSED", "已暂停")
        }
    }
}

public extension AutomationRunStatus {
    func localizedTitle(for language: AppLanguage) -> String {
        switch self {
        case .succeeded: return language.t("Succeeded", "成功")
        case .needsReview: return language.t("Needs review", "待审核")
        case .failed: return language.t("Failed", "失败")
        case .starting: return language.t("Starting", "正在启动")
        case .running: return language.t("Running", "运行中")
        }
    }

    /// What the form says about approvals. It names the state as the list does.
    static func deniedApprovalNote(for language: AppLanguage) -> String {
        let state = AutomationRunStatus.needsReview.localizedTitle(for: language)
        return language.t(
            "Anything that needs approval is denied and marked \(state).",
            "需要确认的操作会被拒绝，并标记为“\(state)”。"
        )
    }
}

public extension AutomationItem {
    /// `lastRunText` in the app's language. A reason or another text of the computer stays as it is: `错误 · timed out`.
    func localizedLastRunText(for language: AppLanguage) -> String {
        lastRunText.components(separatedBy: " · ").map { Self.localizedRunWord($0, language) }.joined(separator: " · ")
    }

    private static func localizedRunWord(_ word: String, _ language: AppLanguage) -> String {
        switch word {
        case "Ran": return language.t("Ran", "已运行")
        case "Paused": return language.t("Paused", "已暂停")
        case "Created": return language.t("Created", "已创建")
        case "Resumed": return language.t("Resumed", "已恢复")
        case "Error": return language.t("Error", "错误")
        case "Starting...": return language.t("Starting…", "正在启动…")
        case "Restarting...": return language.t("Restarting…", "正在重启…")
        case awaitingRunReportText: return language.t("Triggered", "已触发")
        default:
            let status = AutomationRunStatus.allCases.first { $0.rawValue == word }
            return status?.localizedTitle(for: language) ?? word
        }
    }
}

public extension ContextCategory {
    func localizedTitle(for language: AppLanguage) -> String {
        switch self {
        case .files: return language.t("Files", "文件")
        case .folder: return language.t("Folder", "文件夹")
        case .mentions: return language.t("Mentions", "引用")
        case .rules: return language.t("Rules", "规则")
        case .plugins: return language.t("Plugins", "插件")
        case .actions: return language.t("Actions", "操作")
        case .skills: return language.t("Skills", "技能")
        case .drive: return language.t("Drive", "云端硬盘")
        }
    }
}

public extension DiffCompareMode {
    func localizedTitle(for language: AppLanguage) -> String {
        switch self {
        case .turn: return language.t("Per Turn", "按轮次")
        case .uncommitted: return language.t("Uncommitted", "未提交")
        case .branch: return language.t("Branch", "分支对比")
        case .agentEdits: return language.t("Agent Edits", "Agent 修改")
        }
    }
}

public extension CortexStepStatus {
    func localizedTitle(for language: AppLanguage) -> String {
        switch self {
        case .unspecified: return language.t("IDLE", "空闲")
        case .pending: return language.t("QUEUED", "排队中")
        case .inProgress: return language.t("RUNNING", "运行中")
        case .done: return language.t("DONE", "已完成")
        case .error: return language.t("ERROR", "错误")
        case .cancelled: return language.t("STOPPED", "已停止")
        case .blocked: return language.t("BLOCKED", "已阻塞")
        case .waiting: return language.t("WAITING", "等待中")
        }
    }
}

public enum AppLocalizationFormatter: Sendable {
    public static func localizeConnectionStatus(_ raw: String, language: AppLanguage) -> String {
        guard language.isChinese else { return raw }
        let trimmed = raw.trimmingCharacters(in: .whitespacesAndNewlines)
        switch trimmed.lowercased() {
        case "not connected":
            return "未连接"
        case "connected":
            return "已连接"
        case "connecting...", "connecting…":
            return "\(PocketIonWords.connecting(language))…"
        case "reconnecting...", "reconnecting…":
            return "正在重连…"
        case "offline":
            return "离线"
        case "cloud online · local hosts offline":
            return "云端在线 · 本地电脑离线"
        default:
            if trimmed.hasPrefix("Offline · ") {
                return "离线 · " + trimmed.dropFirst("Offline · ".count)
            }
            if trimmed.hasPrefix("Connected · ") {
                return "已连接 · " + trimmed.dropFirst("Connected · ".count)
            }
            if trimmed.hasPrefix("Connecting · ") {
                return "\(PocketIonWords.connecting(language)) · " + trimmed.dropFirst("Connecting · ".count)
            }
            if trimmed.hasSuffix(" · Offline") {
                return trimmed.dropLast(" · Offline".count) + " · 离线"
            }
            return raw
        }
    }

    public static func localizeAgentPersona(_ raw: String, language: AppLanguage) -> String {
        guard language.isChinese else { return raw }
        return raw.caseInsensitiveCompare("Default") == .orderedSame ? "默认" : raw
    }
}
