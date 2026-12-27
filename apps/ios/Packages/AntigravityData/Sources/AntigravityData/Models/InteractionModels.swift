import Foundation

/// Maps to `exa.cortex_pb.RequestedInteraction` (field 56 on `gemini_coder.Step`).
/// Authoritative specification of what interaction member the LanguageServer expects
/// in `HandleCascadeUserInteraction`.
public struct RequestedInteraction: Codable, Sendable, Equatable {
    public enum MemberKind: String, ResilientStringEnum {
        case deploy
        case runCommand
        case openBrowserUrl
        case runExtensionCode
        case executeBrowserJavascript
        case captureBrowserScreenshot
        case clickBrowserPixel
        case browserAction
        case openBrowserSetup
        case confirmBrowserSetup
        case sendCommandInput
        case readUrlContent
        case mcp
        case filePermission
        case elicitation
        case permission
        case askQuestion
        case approvalInteraction
        case executeUrl
        case downloadUrl
        case browserUpload
        case workflowScript

        public static var unknownFallback: MemberKind { .approvalInteraction }
    }

    /// Opens a web page. Its words may name one as well when it is something else.
    public var opensPage: Bool {
        switch kind {
        case .openBrowserUrl, .readUrlContent, .browserAction, .executeUrl, .downloadUrl:
            return true
        case .permission:
            let action = permission?.action.trimmingCharacters(in: .whitespacesAndNewlines).lowercased() ?? ""
            return ["read_url", "execute_url", "read_url_content"].contains(action)
        default:
            return false
        }
    }

    public var kind: MemberKind
    public var permission: PermissionInteractionSpec?
    public var filePermission: FilePermissionInteractionSpec?
    public var runCommand: RunCommandInteractionSpec?
    public var askQuestion: AskQuestionInteractionSpec?
    public var executeUrl: ExecuteUrlInteractionSpec?
    public var downloadUrl: DownloadUrlInteractionSpec?
    public var browserUpload: BrowserUploadInteractionSpec?
    public var workflowScript: WorkflowScriptInteractionSpec?
    public var mcpServerName: String?
    public var mcpToolName: String?
    public var pluginName: String?
    public var rawMemberKey: String?
    public var rawSummary: String?
    /// `true` when decoded from an unknown binary Protobuf oneof field number (no JSON member key known)
    /// so the client avoids sending a mismatched `approvalInteraction` payload that newer PCs silently drop.
    public var isUnrecognizedWireMember: Bool
    /// Raw Protobuf field number inside `RequestedInteraction` when `isUnrecognizedWireMember == true`.
    public var rawWireFieldNumber: Int?

    public init(
        kind: MemberKind,
        permission: PermissionInteractionSpec? = nil,
        filePermission: FilePermissionInteractionSpec? = nil,
        runCommand: RunCommandInteractionSpec? = nil,
        askQuestion: AskQuestionInteractionSpec? = nil,
        executeUrl: ExecuteUrlInteractionSpec? = nil,
        downloadUrl: DownloadUrlInteractionSpec? = nil,
        browserUpload: BrowserUploadInteractionSpec? = nil,
        workflowScript: WorkflowScriptInteractionSpec? = nil,
        mcpServerName: String? = nil,
        mcpToolName: String? = nil,
        pluginName: String? = nil,
        rawMemberKey: String? = nil,
        rawSummary: String? = nil,
        isUnrecognizedWireMember: Bool = false,
        rawWireFieldNumber: Int? = nil
    ) {
        self.kind = kind
        self.permission = permission
        self.filePermission = filePermission
        self.runCommand = runCommand
        self.askQuestion = askQuestion
        self.executeUrl = executeUrl
        self.downloadUrl = downloadUrl
        self.browserUpload = browserUpload
        self.workflowScript = workflowScript
        self.mcpServerName = mcpServerName
        self.mcpToolName = mcpToolName
        self.pluginName = pluginName
        self.rawMemberKey = rawMemberKey
        self.rawSummary = rawSummary
        self.isUnrecognizedWireMember = isUnrecognizedWireMember
        self.rawWireFieldNumber = rawWireFieldNumber
    }

    private enum CodingKeys: String, CodingKey {
        case kind, permission, filePermission, runCommand, askQuestion, executeUrl, downloadUrl
        case browserUpload, workflowScript, mcpServerName, mcpToolName, pluginName
        case rawMemberKey, rawSummary, isUnrecognizedWireMember, rawWireFieldNumber
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        self.kind = (try? c.decode(MemberKind.self, forKey: .kind)) ?? .approvalInteraction
        self.permission = try c.decodeIfPresent(PermissionInteractionSpec.self, forKey: .permission)
        self.filePermission = try c.decodeIfPresent(FilePermissionInteractionSpec.self, forKey: .filePermission)
        self.runCommand = try c.decodeIfPresent(RunCommandInteractionSpec.self, forKey: .runCommand)
        self.askQuestion = try c.decodeIfPresent(AskQuestionInteractionSpec.self, forKey: .askQuestion)
        self.executeUrl = try c.decodeIfPresent(ExecuteUrlInteractionSpec.self, forKey: .executeUrl)
        self.downloadUrl = try c.decodeIfPresent(DownloadUrlInteractionSpec.self, forKey: .downloadUrl)
        self.browserUpload = try c.decodeIfPresent(BrowserUploadInteractionSpec.self, forKey: .browserUpload)
        self.workflowScript = try c.decodeIfPresent(WorkflowScriptInteractionSpec.self, forKey: .workflowScript)
        self.mcpServerName = try c.decodeIfPresent(String.self, forKey: .mcpServerName)
        self.mcpToolName = try c.decodeIfPresent(String.self, forKey: .mcpToolName)
        self.pluginName = try c.decodeIfPresent(String.self, forKey: .pluginName)
        self.rawMemberKey = try c.decodeIfPresent(String.self, forKey: .rawMemberKey)
        self.rawSummary = try c.decodeIfPresent(String.self, forKey: .rawSummary)
        self.isUnrecognizedWireMember = try c.decodeIfPresent(Bool.self, forKey: .isUnrecognizedWireMember) ?? false
        self.rawWireFieldNumber = try c.decodeIfPresent(Int.self, forKey: .rawWireFieldNumber)
    }
}

public enum PersistSuggestionType: Int, Codable, Sendable {
    case unspecified = 0
    case suggested = 1
    case blocked = 2
}

/// Outside-of-project or tool permission gate (`PermissionInteractionSpec` field 21).
public struct PermissionInteractionSpec: Codable, Sendable, Equatable {
    public var action: String
    public var target: String
    public var suggestedPersistPattern: String?
    public var persistSuggestionType: PersistSuggestionType
    public var reason: String?
    public var pluginName: String?
    public var toolIconName: String?
    public var actionDescription: String?
    public var shellName: String?

    public init(
        action: String,
        target: String,
        suggestedPersistPattern: String? = nil,
        persistSuggestionType: PersistSuggestionType = .suggested,
        reason: String? = nil,
        pluginName: String? = nil,
        toolIconName: String? = nil,
        actionDescription: String? = nil,
        shellName: String? = nil
    ) {
        self.action = action
        self.target = target
        self.suggestedPersistPattern = suggestedPersistPattern
        self.persistSuggestionType = persistSuggestionType
        self.reason = reason
        self.pluginName = pluginName
        self.toolIconName = toolIconName
        self.actionDescription = actionDescription
        self.shellName = shellName
    }
}

/// Built-in browser navigation / actuation approval (`execute_url`, v2.30.0+).
public struct ExecuteUrlInteractionSpec: Codable, Sendable, Equatable {
    public var url: String
    public var domain: String
    public var isRedirect: Bool

    public init(url: String, domain: String, isRedirect: Bool = false) {
        self.url = url
        self.domain = domain
        self.isRedirect = isRedirect
    }
}

/// Built-in browser file download approval (`download_url`, v2.31.0+).
public struct DownloadUrlInteractionSpec: Codable, Sendable, Equatable {
    public var url: String
    public var origin: String
    public var fileName: String
    public var mimeType: String
    public var destinationFolder: String

    public init(
        url: String,
        origin: String,
        fileName: String,
        mimeType: String = "application/octet-stream",
        destinationFolder: String = "~/Downloads"
    ) {
        self.url = url
        self.origin = origin
        self.fileName = fileName
        self.mimeType = mimeType
        self.destinationFolder = destinationFolder
    }
}

/// One-time browser file upload confirmation (required even in Turbo preset).
public struct BrowserUploadInteractionSpec: Codable, Sendable, Equatable {
    public var origin: String
    public var fileNames: [String]

    public init(origin: String, fileNames: [String]) {
        self.origin = origin
        self.fileNames = fileNames
    }
}

/// Dynamic Workflows (`/run-workflow`, v2.32.0+) Python script approval prompt.
public struct WorkflowScriptInteractionSpec: Codable, Sendable, Equatable {
    public var title: String
    public var pythonScript: String
    public var phaseNames: [String]

    public init(title: String, pythonScript: String, phaseNames: [String] = []) {
        self.title = title
        self.pythonScript = pythonScript
        self.phaseNames = phaseNames
    }
}

/// File access gate (`FilePermissionInteractionSpec` field 19).
public struct FilePermissionInteractionSpec: Codable, Sendable, Equatable {
    public var absolutePathUri: String
    public var isDirectory: Bool
    public var blockReason: String?

    public init(absolutePathUri: String, isDirectory: Bool = false, blockReason: String? = nil) {
        self.absolutePathUri = absolutePathUri
        self.isDirectory = isDirectory
        self.blockReason = blockReason
    }
}

/// Command approval gate (`RunCommandInteractionSpec` field 3).
public struct RunCommandInteractionSpec: Codable, Sendable, Equatable {
    public var proposedCommandLine: String
    public var cwd: String
    public var isDaemon: Bool

    public init(proposedCommandLine: String, cwd: String, isDaemon: Bool = false) {
        self.proposedCommandLine = proposedCommandLine
        self.cwd = cwd
        self.isDaemon = isDaemon
    }
}

/// Interactive multiple-choice question (`AskQuestionInteractionSpec` field 22).
public struct AskQuestionInteractionSpec: Codable, Sendable, Equatable {
    public var question: String
    public var options: [String]
    public var isMultiSelect: Bool
    public var optionIdByLabel: [String: String]
    /// How many the agent asked in one go. Only the first one is in here.
    public var questionCount: Int

    public init(
        question: String,
        options: [String],
        isMultiSelect: Bool = false,
        optionIdByLabel: [String: String] = [:],
        questionCount: Int = 1
    ) {
        self.question = question
        self.options = options
        self.isMultiSelect = isMultiSelect
        self.optionIdByLabel = optionIdByLabel
        self.questionCount = max(1, questionCount)
    }

    private enum CodingKeys: String, CodingKey {
        case question
        case options
        case isMultiSelect
        case optionIdByLabel
        case questionCount
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        self.question = try c.decode(String.self, forKey: .question)
        self.options = try c.decode([String].self, forKey: .options)
        self.isMultiSelect = try c.decodeIfPresent(Bool.self, forKey: .isMultiSelect) ?? false
        self.optionIdByLabel = try c.decodeIfPresent([String: String].self, forKey: .optionIdByLabel) ?? [:]
        self.questionCount = max(1, try c.decodeIfPresent(Int.self, forKey: .questionCount) ?? 1)
    }
}

// MARK: - Multi-Step Structured Question Wizard (UE10)

/// Single step in the multi-question interactive stepper card (`✓ 1 Storage`, `2 Actions`, `3 Retention` in `UE10`).
public struct StructuredQuestionStepItem: Codable, Sendable, Equatable, Identifiable {
    public var id: String
    public var stepNumber: Int
    public var shortTabTitle: String
    public var questionTitle: String
    public var options: [String]
    public var selectedOptions: Set<String>
    public var customWriteIn: String
    public var isCompleted: Bool
    public var isMultiSelect: Bool

    public init(
        id: String,
        stepNumber: Int,
        shortTabTitle: String,
        questionTitle: String,
        options: [String],
        selectedOptions: Set<String> = [],
        customWriteIn: String = "",
        isCompleted: Bool = false,
        isMultiSelect: Bool = true
    ) {
        self.id = id
        self.stepNumber = stepNumber
        self.shortTabTitle = shortTabTitle
        self.questionTitle = questionTitle
        self.options = options
        self.selectedOptions = selectedOptions
        self.customWriteIn = customWriteIn
        self.isCompleted = isCompleted
        self.isMultiSelect = isMultiSelect
    }
}

public typealias StructuredQuestionStep = StructuredQuestionStepItem

/// User decision mode when answering a permission gate or structured question.
public enum InteractionDecision: Sendable, Equatable {
    case allowOnce
    case allowWithFaceID
    case alwaysAllowInTurn
    case allowInConversation
    case alwaysAllow
    case allowWithModifiedCommand(String)
    case answerQuestion(selectedOptions: [String], customWriteIn: String?)
    case reject

    var isAnswer: Bool {
        if case .answerQuestion = self { true } else { false }
    }
}

// MARK: - Typed Sendable HandleCascadeUserInteraction Payload

/// Strictly typed, `Sendable` representation of `exa.cortex_pb.CascadeUserInteraction`
/// safe to pass across Swift 6 actor isolation boundaries.
public struct CascadeUserInteractionPayload: Codable, Sendable, Equatable {
    public struct RunCommandAnswer: Codable, Sendable, Equatable {
        public var confirm: Bool
        public var proposedCommandLine: String
        public var submittedCommandLine: String
        public var faceIdVerified: Bool

        public init(
            confirm: Bool,
            proposedCommandLine: String,
            submittedCommandLine: String,
            faceIdVerified: Bool = false
        ) {
            self.confirm = confirm
            self.proposedCommandLine = proposedCommandLine
            self.submittedCommandLine = submittedCommandLine
            self.faceIdVerified = faceIdVerified
        }
    }

    public struct PermissionAnswer: Codable, Sendable, Equatable {
        public var allow: Bool
        public var grantPatterns: [String]
        public var scope: String

        public init(allow: Bool, grantPatterns: [String] = [], scope: String = "PERMISSION_SCOPE_ONCE") {
            self.allow = allow
            self.grantPatterns = grantPatterns
            self.scope = scope
        }
    }

    public struct FilePermissionAnswer: Codable, Sendable, Equatable {
        public var allow: Bool
        public var scope: String
        public var absolutePathUri: String?

        public init(allow: Bool, scope: String = "PERMISSION_SCOPE_ONCE", absolutePathUri: String? = nil) {
            self.allow = allow
            self.scope = scope
            self.absolutePathUri = absolutePathUri
        }
    }

    public struct AskQuestionAnswer: Codable, Sendable, Equatable {
        public var selectedOptions: [String]
        public var customResponse: String?

        public init(selectedOptions: [String], customResponse: String? = nil) {
            self.selectedOptions = selectedOptions
            self.customResponse = customResponse
        }
    }

    public var cascadeId: String
    public var stepIndex: Int
    public var kind: RequestedInteraction.MemberKind
    public var workspaceUri: String?
    public var runCommand: RunCommandAnswer?
    public var permission: PermissionAnswer?
    public var filePermission: FilePermissionAnswer?
    public var askQuestion: AskQuestionAnswer?
    public var genericConfirm: Bool?
    public var approvalScope: String?
    public var rawMemberKey: String?
    public var trajectoryId: String?

    /// Authoritative `CascadeUserInteraction.trajectory_id` (falls back to `cascadeId`).
    public var effectiveTrajectoryId: String {
        let trimmed = trajectoryId?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
        return trimmed.isEmpty ? cascadeId : trimmed
    }

    public init(
        cascadeId: String,
        stepIndex: Int,
        kind: RequestedInteraction.MemberKind,
        workspaceUri: String? = nil,
        runCommand: RunCommandAnswer? = nil,
        permission: PermissionAnswer? = nil,
        filePermission: FilePermissionAnswer? = nil,
        askQuestion: AskQuestionAnswer? = nil,
        genericConfirm: Bool? = nil,
        approvalScope: String? = nil,
        rawMemberKey: String? = nil,
        trajectoryId: String? = nil
    ) {
        self.cascadeId = cascadeId
        self.stepIndex = stepIndex
        self.kind = kind
        self.workspaceUri = workspaceUri
        self.runCommand = runCommand
        self.permission = permission
        self.filePermission = filePermission
        self.askQuestion = askQuestion
        self.genericConfirm = genericConfirm
        self.approvalScope = approvalScope
        self.rawMemberKey = rawMemberKey
        self.trajectoryId = trajectoryId
    }
}

/// Shared Antigravity-Browser-aligned formatting for permission approval prompts
/// (human-readable question titles and clean `~/`-abbreviated paths without raw action prefixes).
public enum ApprovalDisplayFormatter: Sendable {
    private static let fileActions: Set<String> = [
        "write_file",
        "edit_file",
        "read_file",
        "list_dir",
        "delete_file",
        "create_directory"
    ]

    private static let mcpActions: Set<String> = [
        "mcp",
        "mcp_tool",
        "use_mcp_tool",
        "mcp_tool_call"
    ]

    public static func isFileAction(_ action: String) -> Bool {
        fileActions.contains(action.trimmingCharacters(in: .whitespacesAndNewlines).lowercased())
    }

    public static func isMCPAction(_ action: String) -> Bool {
        mcpActions.contains(action.trimmingCharacters(in: .whitespacesAndNewlines).lowercased())
    }

    public static func stripMCPPrefix(_ raw: String) -> String {
        let trimmed = raw.trimmingCharacters(in: .whitespacesAndNewlines)
        guard trimmed.lowercased().hasPrefix("mcp:") else { return trimmed }
        return String(trimmed.dropFirst(4)).trimmingCharacters(in: .whitespacesAndNewlines)
    }

    /// Structured MCP tool subject for Claude Design v3 approval well:
    /// monospace `tool` on the left, deduplicated muted `server` on the right.
    public struct MCPToolSubject: Equatable, Sendable {
        public let tool: String
        public let server: String?

        public init(tool: String, server: String?) {
            self.tool = tool
            self.server = server
        }
    }

    public static func deduplicateMCPServerName(_ rawServer: String) -> String {
        let trimmed = rawServer.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmed.isEmpty else { return "" }
        // Antigravity often encodes server names as `<name>_<name>` (e.g. `mobile-use_mobile-use`).
        let count = trimmed.count
        if count >= 3, count % 2 == 1 {
            let mid = trimmed.index(trimmed.startIndex, offsetBy: count / 2)
            if trimmed[mid] == "_" {
                let lhs = trimmed[..<mid]
                let rhs = trimmed[trimmed.index(after: mid)...]
                if lhs == rhs {
                    return String(lhs)
                }
            }
        }
        return trimmed
    }

    public static func parseMCPToolSubject(target: String, serverHint: String? = nil) -> MCPToolSubject {
        let clean = stripMCPPrefix(target)
        let hinted = deduplicateMCPServerName(serverHint ?? "")
        if let slashIdx = clean.lastIndex(of: "/") {
            let rawServer = String(clean[..<slashIdx]).trimmingCharacters(in: .whitespacesAndNewlines)
            let rawTool = String(clean[clean.index(after: slashIdx)...]).trimmingCharacters(in: .whitespacesAndNewlines)
            let resolvedServer = deduplicateMCPServerName(rawServer.isEmpty ? hinted : rawServer)
            let serverOut = (resolvedServer.isEmpty || resolvedServer.lowercased() == "mcp") ? nil : resolvedServer
            let toolOut = rawTool.isEmpty ? clean : rawTool
            return MCPToolSubject(tool: toolOut, server: serverOut)
        }
        let serverOut = (hinted.isEmpty || hinted.lowercased() == "mcp") ? nil : hinted
        return MCPToolSubject(tool: clean.isEmpty ? (serverOut ?? "MCP") : clean, server: serverOut)
    }

    /// Returns the human-readable remembered pattern (e.g. `go test *`) ONLY when the host's
    /// suggested persist pattern is broader/different than the displayed subject.
    public static func remembersPatternLabel(
        spec: PermissionInteractionSpec?,
        displayedSubject: String
    ) -> String? {
        guard let spec,
              spec.persistSuggestionType != .blocked,
              let raw = spec.suggestedPersistPattern?.trimmingCharacters(in: .whitespacesAndNewlines),
              !raw.isEmpty else {
            return nil
        }
        var clean = raw
        let actionPrefix = "\(spec.action)("
        if clean.lowercased().hasPrefix(actionPrefix.lowercased()), clean.hasSuffix(")") {
            clean = String(clean.dropFirst(actionPrefix.count).dropLast()).trimmingCharacters(in: .whitespacesAndNewlines)
        }
        if isMCPAction(spec.action) {
            clean = stripMCPPrefix(clean)
        }
        guard !clean.isEmpty else { return nil }
        let cleanSubject = displayedSubject.trimmingCharacters(in: .whitespacesAndNewlines)
        if clean == cleanSubject { return nil }
        if clean == spec.target.trimmingCharacters(in: .whitespacesAndNewlines) { return nil }
        if isMCPAction(spec.action) {
            let parsed = parseMCPToolSubject(target: spec.target)
            if clean == parsed.tool { return nil }
        }
        return clean
    }

    public static func abbreviateHomePath(_ raw: String) -> String {
        let trimmed = raw
            .trimmingCharacters(in: .whitespacesAndNewlines)
            .replacingOccurrences(of: "file://", with: "")
        guard !trimmed.isEmpty else { return "" }
        for prefix in ["/Users/", "/home/"] where trimmed.hasPrefix(prefix) {
            let rest = String(trimmed.dropFirst(prefix.count))
            if let slashIdx = rest.firstIndex(of: "/"), slashIdx > rest.startIndex {
                let tail = rest[rest.index(after: slashIdx)...]
                return "~/\(tail)"
            } else if !rest.isEmpty && !rest.contains("/") {
                return "~"
            }
            return trimmed
        }
        let lower = trimmed.lowercased()
        if lower.count >= 10,
           lower[lower.index(lower.startIndex, offsetBy: 1)] == ":",
           String(lower.dropFirst(2).prefix(7)) == "\\users\\" {
            let rest = String(trimmed.dropFirst(9))
            if let sepIdx = rest.firstIndex(of: "\\"), sepIdx > rest.startIndex {
                let tail = rest[rest.index(after: sepIdx)...]
                return "~\\\(tail)"
            }
        }
        return trimmed
    }

    public static func permissionQuestionTitle(
        action: String,
        fallbackDescription: String? = nil,
        pluginName: String? = nil,
        language: AppLanguage = .english
    ) -> String {
        switch action.trimmingCharacters(in: .whitespacesAndNewlines).lowercased() {
        case "write_file", "edit_file":
            return language.t("Allow write access to this path?", "允许写入此路径？")
        case "read_file":
            return language.t("Allow read access to this path?", "允许读取此路径？")
        case "list_dir":
            return PocketIonWords.allowFolder(language)
        case "delete_file":
            return language.t("Allow deleting this path?", "允许删除此路径？")
        case "create_directory":
            return language.t("Allow creating this folder?", "允许创建此文件夹？")
        case "unsandboxed":
            return language.t("Allow running outside sandbox?", "允许在沙箱外运行此命令？")
        case "command":
            return PocketIonWords.runThisCommand(language)
        case "mcp", "mcp_tool", "use_mcp_tool", "mcp_tool_call":
            return PocketIonWords.allowTool(language)
        default:
            let desc = fallbackDescription?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
            if !desc.isEmpty {
                return desc
            }
            let pluginSuffix = pluginName
                .map { $0.trimmingCharacters(in: .whitespacesAndNewlines) }
                .flatMap { $0.isEmpty ? nil : " [\($0)]" } ?? ""
            return language.t("Allow this action?\(pluginSuffix)", "允许执行此操作？\(pluginSuffix)")
        }
    }

    public static func formattedPermissionTarget(action: String, target: String) -> String {
        let cleanAction = action.trimmingCharacters(in: .whitespacesAndNewlines)
        let lowerAction = cleanAction.lowercased()
        let cleanTarget = target.trimmingCharacters(in: .whitespacesAndNewlines)
        if lowerAction == "command" || lowerAction == "unsandboxed" {
            return cleanTarget.isEmpty ? cleanAction : cleanTarget
        }
        if mcpActions.contains(lowerAction) {
            let resolved = cleanTarget.isEmpty || cleanTarget == "*" ? cleanAction : cleanTarget
            return stripMCPPrefix(resolved)
        }
        if fileActions.contains(lowerAction) {
            if !cleanTarget.isEmpty && cleanTarget != "*" {
                return abbreviateHomePath(cleanTarget)
            }
            return cleanAction
        }
        if !cleanTarget.isEmpty && cleanTarget != "*" {
            return "\(cleanAction): \(cleanTarget)"
        }
        return cleanAction
    }

    /// Inserts zero-width break opportunities (`\u{200B}`) after `/` so long file paths and URLs
    /// wrap cleanly at spaces and slashes without horizontal scrolling.
    public static func wrappableCodeWellText(_ raw: String) -> String {
        guard raw.contains("/") else { return raw }
        var out = String()
        out.reserveCapacity(raw.count + 16)
        let scalars = Array(raw.unicodeScalars)
        for idx in scalars.indices {
            let s = scalars[idx]
            out.unicodeScalars.append(s)
            if s == "/" && idx + 1 < scalars.count {
                let next = scalars[idx + 1]
                if next != "/" && next != " " && next != "\n" && next != "\r" && next != "\t" && next != "\u{200B}" {
                    out.unicodeScalars.append("\u{200B}")
                }
            }
        }
        return out
    }
}

/// Deterministic explicit + word/slash-wrapped line measurement for v3 Simple approval code wells.
/// Shows up to 8 lines; collapses ONLY when at least 2 lines would be hidden (`> 9` lines) so
/// there is never a toggle for a single extra line.
public struct ApprovalCodeWellMetrics: Equatable, Sendable {
    public static let maxCollapsedLines: Int = 8
    public static let minHiddenLinesForToggle: Int = 2

    public let explicitLineCount: Int
    public let wrappedLineCount: Int
    public let displayLineCount: Int
    public let shouldCollapse: Bool

    public static func measure(
        _ text: String,
        maxCollapsedLines: Int = maxCollapsedLines,
        maxCharsPerLine: Int = 42
    ) -> ApprovalCodeWellMetrics {
        let rawLines = text.split(separator: "\n", omittingEmptySubsequences: false)
        let explicit = max(1, rawLines.count)
        let width = max(16, maxCharsPerLine)
        var wrapped = 0
        for line in rawLines {
            wrapped += wrappedVisualLines(for: line, maxCharsPerLine: width)
        }
        wrapped = max(explicit, wrapped)

        let explicitExceeds = (explicit - maxCollapsedLines) >= minHiddenLinesForToggle
        let wrappedExceeds = (wrapped - maxCollapsedLines) >= minHiddenLinesForToggle
        let shouldCollapse = explicitExceeds || wrappedExceeds
        let displayCount = explicitExceeds ? explicit : wrapped

        return ApprovalCodeWellMetrics(
            explicitLineCount: explicit,
            wrappedLineCount: wrapped,
            displayLineCount: max(2, displayCount),
            shouldCollapse: shouldCollapse
        )
    }

    private static func wrappedVisualLines(for line: Substring, maxCharsPerLine: Int) -> Int {
        guard !line.isEmpty else { return 1 }
        var segments: [Int] = []
        var currentSegLen = 0
        for ch in line {
            if ch == " " {
                if currentSegLen > 0 {
                    segments.append(currentSegLen)
                    currentSegLen = 0
                }
                segments.append(-1)
            } else if ch == "/" {
                currentSegLen += 1
                segments.append(currentSegLen)
                currentSegLen = 0
            } else {
                currentSegLen += 1
            }
        }
        if currentSegLen > 0 {
            segments.append(currentSegLen)
        }

        var visualLines = 1
        var currentLen = 0
        var pendingSpace = false
        for seg in segments {
            if seg == -1 {
                pendingSpace = (currentLen > 0)
                continue
            }
            let sep = pendingSpace ? 1 : 0
            if currentLen == 0 {
                if seg <= maxCharsPerLine {
                    currentLen = seg
                } else {
                    let chunks = (seg + maxCharsPerLine - 1) / maxCharsPerLine
                    visualLines += max(0, chunks - 1)
                    let rem = seg % maxCharsPerLine
                    currentLen = rem == 0 ? maxCharsPerLine : rem
                }
            } else if currentLen + sep + seg <= maxCharsPerLine {
                currentLen += sep + seg
            } else {
                visualLines += 1
                if seg <= maxCharsPerLine {
                    currentLen = seg
                } else {
                    let chunks = (seg + maxCharsPerLine - 1) / maxCharsPerLine
                    visualLines += max(0, chunks - 1)
                    let rem = seg % maxCharsPerLine
                    currentLen = rem == 0 ? maxCharsPerLine : rem
                }
            }
            pendingSpace = false
        }
        return visualLines
    }
}
