import Foundation

/// Maps to `exa.cortex_pb.CortexStepStatus` (binary field 4 on `gemini_coder.Step`).
public enum CortexStepStatus: Int, Codable, Sendable, CaseIterable {
    case unspecified = 0
    case pending = 1
    case inProgress = 2
    case done = 3
    case error = 4
    case cancelled = 5
    case blocked = 7
    case waiting = 9

    public var jsonName: String {
        switch self {
        case .unspecified: return "CORTEX_STEP_STATUS_UNSPECIFIED"
        case .pending: return "CORTEX_STEP_STATUS_PENDING"
        case .inProgress: return "CORTEX_STEP_STATUS_IN_PROGRESS"
        case .done: return "CORTEX_STEP_STATUS_DONE"
        case .error: return "CORTEX_STEP_STATUS_ERROR"
        case .cancelled: return "CORTEX_STEP_STATUS_CANCELLED"
        case .blocked: return "CORTEX_STEP_STATUS_BLOCKED"
        case .waiting: return "CORTEX_STEP_STATUS_WAITING"
        }
    }

    public var displayBadgeText: String {
        switch self {
        case .unspecified: return "IDLE"
        case .pending: return "QUEUED"
        case .inProgress: return "RUNNING"
        case .done: return "DONE"
        case .error: return "ERROR"
        case .cancelled: return "STOPPED"
        case .blocked: return "BLOCKED"
        case .waiting: return "WAITING"
        }
    }

    public static func from(jsonName: String) -> CortexStepStatus {
        for status in Self.allCases where status.jsonName == jsonName {
            return status
        }
        let upper = jsonName.trimmingCharacters(in: .whitespacesAndNewlines).uppercased()
        if upper.contains("WAITING") || upper.contains("NEEDS_USER") || upper.contains("APPROVAL") || upper.contains("PAUSED") {
            return .waiting
        }
        if upper.contains("BLOCKED") {
            return .blocked
        }
        if upper.contains("RUNNING")
            || upper.contains("IN_PROGRESS")
            || upper.contains("GENERAT")
            || upper.contains("THINK")
            || upper.contains("PROCESS")
            || upper.contains("WORK")
            || upper.contains("ACTIVE")
            || upper.contains("BUSY")
            || upper.contains("STREAMING")
            || upper.contains("EXECUTING") {
            return .inProgress
        }
        if upper.contains("PENDING") || upper.contains("QUEUED") {
            return .pending
        }
        if upper.contains("ERROR") || upper.contains("FAIL") {
            return .error
        }
        if upper.contains("CANCEL") || upper.contains("ABORT") || upper.contains("STOP") || upper.contains("INTERRUPT") || upper.contains("SKIP") {
            return .cancelled
        }
        if upper.contains("DONE") || upper.contains("COMPLETE") || upper.contains("FINISH") {
            return .done
        }
        // Maps `CASCADE_RUN_STATUS_IDLE` and `UNSPECIFIED` cleanly to `.unspecified` (`IDLE`)
        return .unspecified
    }

    /// Maps upstream numeric `CascadeRunStatus` enum values (verified against Antigravity
    /// Browser `v2.42.0` `M.CascadeRunStatus`):
    /// `0 = UNSPECIFIED`, `1 = IDLE`, `2 = RUNNING`, `3 = CANCELING`, `4 = BUSY`.
    public static func from(cascadeRunStatusCode code: Int) -> CortexStepStatus {
        switch code {
        case 2, 4: return .inProgress
        case 3: return .cancelled
        default: return .unspecified
        }
    }
}

/// Maps to `exa.cortex_pb.CortexStepType` (binary field 1 on `gemini_coder.Step`).
public enum CortexStepType: Int, Codable, Sendable, CaseIterable {
    case unspecified = 0
    case codeAction = 5
    case viewFile = 8
    case listDirectory = 9
    case userInput = 14
    case plannerResponse = 15
    case generateImage = 17
    case runCommand = 21
    case checkpoint = 23
    case commandStatus = 28
    case readUrlContent = 31
    case viewContentChunk = 32
    case search = 33
    case workspaceApi = 47
    case taskBoundary = 81
    case notifyUser = 82
    case codeAcknowledgement = 83
    case browserSubagent = 85
    case ephemeralMessage = 90
    case conversationHistory = 98
    case knowledgeArtifacts = 99
    case sendCommandInput = 100
    case subagentInvocation = 130
    case dynamicWorkflow = 131
    case swarmBoard = 132
    case mcpToolCall = 133
    case backgroundTask = 134
    case sideQuestion = 135
    case errorMessage = 136
    case generic = 137

    public var jsonName: String {
        switch self {
        case .unspecified: return "CORTEX_STEP_TYPE_UNSPECIFIED"
        case .codeAction: return "CORTEX_STEP_TYPE_CODE_ACTION"
        case .viewFile: return "CORTEX_STEP_TYPE_VIEW_FILE"
        case .listDirectory: return "CORTEX_STEP_TYPE_LIST_DIRECTORY"
        case .userInput: return "CORTEX_STEP_TYPE_USER_INPUT"
        case .plannerResponse: return "CORTEX_STEP_TYPE_PLANNER_RESPONSE"
        case .generateImage: return "CORTEX_STEP_TYPE_GENERATE_IMAGE"
        case .runCommand: return "CORTEX_STEP_TYPE_RUN_COMMAND"
        case .checkpoint: return "CORTEX_STEP_TYPE_CHECKPOINT"
        case .commandStatus: return "CORTEX_STEP_TYPE_COMMAND_STATUS"
        case .readUrlContent: return "CORTEX_STEP_TYPE_READ_URL_CONTENT"
        case .viewContentChunk: return "CORTEX_STEP_TYPE_VIEW_CONTENT_CHUNK"
        case .search: return "CORTEX_STEP_TYPE_SEARCH"
        case .workspaceApi: return "CORTEX_STEP_TYPE_WORKSPACE_API"
        case .taskBoundary: return "CORTEX_STEP_TYPE_TASK_BOUNDARY"
        case .notifyUser: return "CORTEX_STEP_TYPE_NOTIFY_USER"
        case .codeAcknowledgement: return "CORTEX_STEP_TYPE_CODE_ACKNOWLEDGEMENT"
        case .browserSubagent: return "CORTEX_STEP_TYPE_BROWSER_SUBAGENT"
        case .ephemeralMessage: return "CORTEX_STEP_TYPE_EPHEMERAL_MESSAGE"
        case .conversationHistory: return "CORTEX_STEP_TYPE_CONVERSATION_HISTORY"
        case .knowledgeArtifacts: return "CORTEX_STEP_TYPE_KNOWLEDGE_ARTIFACTS"
        case .sendCommandInput: return "CORTEX_STEP_TYPE_SEND_COMMAND_INPUT"
        case .subagentInvocation: return "CORTEX_STEP_TYPE_SUBAGENT_INVOCATION"
        case .dynamicWorkflow: return "CORTEX_STEP_TYPE_DYNAMIC_WORKFLOW"
        case .swarmBoard: return "CORTEX_STEP_TYPE_SWARM_BOARD"
        case .mcpToolCall: return "CORTEX_STEP_TYPE_MCP_TOOL_CALL"
        case .backgroundTask: return "CORTEX_STEP_TYPE_BACKGROUND_TASK"
        case .sideQuestion: return "CORTEX_STEP_TYPE_SIDE_QUESTION"
        case .errorMessage: return "CORTEX_STEP_TYPE_ERROR_MESSAGE"
        case .generic: return "CORTEX_STEP_TYPE_GENERIC"
        }
    }

    /// True if this step represents a file read, directory scan, search, file edit, or generic tool
    /// call that can be grouped into a collapsible `Working` / `Worked for` evidence row when consecutive.
    public var isGroupableEvidenceStep: Bool {
        switch self {
        case .codeAction, .viewFile, .listDirectory, .search, .viewContentChunk,
             .runCommand, .readUrlContent, .browserSubagent, .mcpToolCall, .subagentInvocation, .generic:
            return true
        default:
            return false
        }
    }
}

/// Thumbs up / thumbs down sentiment rating for an assistant response step,
/// matching Antigravity Browser's `FeedbackKind` (`"positive"` / `"negative"`).
public enum MessageFeedbackKind: String, ResilientStringEnum, Hashable, CaseIterable {
    case positive = "positive"
    case negative = "negative"

    public static var unknownFallback: MessageFeedbackKind { .positive }
}

// MARK: - 7-Segment Task Progress & Checklist (UE07, UE13)

/// Status of an individual checklist item inside a `TaskBoundaryPayload` (`UE07`).
public enum TaskChecklistStatus: String, ResilientStringEnum, CaseIterable {
    case done
    case inProgress
    case waiting
    case pending

    public static var unknownFallback: TaskChecklistStatus { .pending }
}

/// Status of an individual checklist item emitted by Antigravity `update_steps`.
public enum StepPlanStatus: String, ResilientStringEnum, CaseIterable {
    case done = "done"
    case inProgress = "in_progress"
    case pending = "pending"
    case skipped = "skipped"
    case failed = "failed"

    public static var unknownFallback: StepPlanStatus { .pending }

    public static func fromWireValue(_ raw: String?) -> StepPlanStatus {
        guard let raw else { return .pending }
        let normalized = raw.trimmingCharacters(in: .whitespacesAndNewlines)
            .lowercased()
            .replacingOccurrences(of: "-", with: "_")
        switch normalized {
        case "done", "completed", "complete":
            return .done
        case "in_progress", "inprogress", "running", "active":
            return .inProgress
        case "skipped", "skip", "cancelled", "canceled":
            return .skipped
        case "failed", "fail", "error":
            return .failed
        default:
            return .pending
        }
    }
}

public struct StepPlanItem: Codable, Sendable, Equatable, Identifiable {
    public var id: String { "\(status.rawValue)-\(title)" }
    public var title: String
    public var status: StepPlanStatus

    public init(title: String, status: StepPlanStatus = .pending) {
        self.title = title
        self.status = status
    }
}

public enum StepPlanOverallStatus: String, Sendable, Equatable, CaseIterable {
    case completed
    case inProgress
    case failed
    case pending
}

public struct StepPlanPayload: Codable, Sendable, Equatable {
    public var steps: [StepPlanItem]

    public init(steps: [StepPlanItem] = []) {
        self.steps = steps
    }

    public var totalCount: Int { steps.count }
    public var completedCount: Int { steps.filter { $0.status == .done }.count }
    public var isAllDone: Bool { totalCount > 0 && completedCount == totalCount }
    public var progressFraction: Double {
        guard totalCount > 0 else { return 0 }
        return min(1.0, max(0.0, Double(completedCount) / Double(totalCount)))
    }
    public var overallStatus: StepPlanOverallStatus {
        guard !steps.isEmpty else { return .pending }
        if steps.contains(where: { $0.status == .failed }) { return .failed }
        let hasInProgress = steps.contains(where: { $0.status == .inProgress })
        let hasPending = steps.contains(where: { $0.status == .pending })
        if !hasInProgress && !hasPending && completedCount > 0 { return .completed }
        if hasInProgress || completedCount > 0 { return .inProgress }
        return .pending
    }

    public static func parseFromJSONString(_ raw: String?) -> StepPlanPayload? {
        guard let raw else { return nil }
        let trimmed = raw.trimmingCharacters(in: .whitespacesAndNewlines)
        guard trimmed.hasPrefix("["),
              let data = trimmed.data(using: .utf8),
              let arr = try? JSONSerialization.jsonObject(with: data) as? [[String: Any]] else {
            return nil
        }
        let parsed: [StepPlanItem] = arr.compactMap { obj in
            let titleRaw = (obj["title"] as? String)
                ?? (obj["text"] as? String)
                ?? (obj["label"] as? String)
            guard let title = titleRaw?.trimmingCharacters(in: .whitespacesAndNewlines),
                  !title.isEmpty else {
                return nil
            }
            let status = StepPlanStatus.fromWireValue(obj["status"] as? String)
            return StepPlanItem(title: title, status: status)
        }
        return parsed.isEmpty ? nil : StepPlanPayload(steps: parsed)
    }

    /// Parses Antigravity `stepRenderInfo.markdown` checklist lines emitted under
    /// `CLIENT_TRAJECTORY_VERBOSITY_PROD_UI` (where `generic.args.steps` is stripped):
    /// `- [x] Done`, `- [>] In progress`, `- [ ] Pending`, `- [-] Skipped`, `- [!] Failed`.
    public static func parseFromMarkdown(_ raw: String?) -> StepPlanPayload? {
        guard let raw, !raw.isEmpty else { return nil }
        var items: [StepPlanItem] = []
        for rawLine in raw.split(whereSeparator: \.isNewline) {
            let trimmed = rawLine.trimmingCharacters(in: .whitespaces)
            guard trimmed.hasPrefix("- [") || trimmed.hasPrefix("* [") else { continue }
            let afterOpen = trimmed.index(trimmed.startIndex, offsetBy: 3)
            guard let closeIdx = trimmed[afterOpen...].firstIndex(of: "]") else { continue }
            let marker = String(trimmed[afterOpen..<closeIdx])
            let status: StepPlanStatus
            switch marker {
            case "x", "X": status = .done
            case ">", "~": status = .inProgress
            case " ", "": status = .pending
            case "-": status = .skipped
            case "!": status = .failed
            default: continue
            }
            let titleStart = trimmed.index(after: closeIdx)
            let title = trimmed[titleStart...].trimmingCharacters(in: .whitespaces)
            if !title.isEmpty {
                items.append(StepPlanItem(title: title, status: status))
            }
        }
        return items.isEmpty ? nil : StepPlanPayload(steps: items)
    }
}

/// Checklist row rendered beneath the segmented progress bar in `CascadeChatViewController` (`UE07`).
public struct TaskChecklistItem: Codable, Sendable, Equatable, Identifiable {
    public typealias Status = TaskChecklistStatus

    public var id: String
    public var title: String
    public var status: TaskChecklistStatus
    public var trailingBadge: String?

    public init(
        id: String,
        title: String,
        status: TaskChecklistStatus,
        trailingBadge: String? = nil
    ) {
        self.id = id
        self.title = title
        self.status = status
        self.trailingBadge = trailingBadge
    }
}

/// Segmented task progress card payload (`Task · 4 of 7 done · 2m 41s` in `UE07`).
public struct TaskBoundaryPayload: Codable, Sendable, Equatable {
    public var taskName: String
    public var taskStatus: String
    public var taskSummary: String
    public var completedCount: Int
    public var totalCount: Int
    public var elapsedLabel: String
    public var checklist: [TaskChecklistItem]

    public init(
        taskName: String,
        taskStatus: String,
        taskSummary: String,
        completedCount: Int = 4,
        totalCount: Int = 7,
        elapsedLabel: String = "2m 41s",
        checklist: [TaskChecklistItem] = []
    ) {
        self.taskName = taskName
        self.taskStatus = taskStatus
        self.taskSummary = taskSummary
        self.completedCount = completedCount
        self.totalCount = totalCount
        self.elapsedLabel = elapsedLabel
        self.checklist = checklist
    }

    public var completedItems: Int {
        get { completedCount }
        set { completedCount = newValue }
    }

    public var totalItems: Int {
        get { totalCount }
        set { totalCount = newValue }
    }

    public var progressFraction: Double {
        guard totalCount > 0 else { return 0 }
        return min(1.0, max(0.0, Double(completedCount) / Double(totalCount)))
    }
}

// MARK: - Step Payloads

public struct PlannerResponsePayload: Codable, Sendable, Equatable {
    public var response: String
    public var thinking: String?
    public var thinkingDurationSeconds: Double?
    public var messageId: String?
    public var referencedFiles: [String]

    public init(
        response: String,
        thinking: String? = nil,
        thinkingDurationSeconds: Double? = nil,
        messageId: String? = nil,
        referencedFiles: [String] = []
    ) {
        self.response = response
        self.thinking = thinking
        self.thinkingDurationSeconds = thinkingDurationSeconds
        self.messageId = messageId
        self.referencedFiles = referencedFiles
    }
}

public struct RunCommandPayload: Codable, Sendable, Equatable {
    public var commandId: String
    public var commandLine: String
    public var proposedCommandLine: String?
    public var cwd: String
    public var exitCode: Int?
    public var outputPreview: String?
    public var durationMs: Int?
    public var summary: String?

    public init(
        commandId: String,
        commandLine: String,
        proposedCommandLine: String? = nil,
        cwd: String,
        exitCode: Int? = nil,
        outputPreview: String? = nil,
        durationMs: Int? = nil,
        summary: String? = nil
    ) {
        self.commandId = commandId
        self.commandLine = commandLine
        self.proposedCommandLine = proposedCommandLine
        self.cwd = cwd
        self.exitCode = exitCode
        self.outputPreview = outputPreview
        self.durationMs = durationMs
        self.summary = summary
    }

    public var isFailedExit: Bool {
        guard let exitCode else { return false }
        return exitCode != 0
    }

    public static func splitOutputLines(_ rawOutput: String) -> [String] {
        var trimmed = rawOutput
        while trimmed.hasSuffix("\n") || trimmed.hasSuffix("\r") {
            trimmed.removeLast()
        }
        guard !trimmed.isEmpty else { return [] }
        return trimmed
            .replacingOccurrences(of: "\r\n", with: "\n")
            .split(separator: "\n", omittingEmptySubsequences: false)
            .map(String.init)
    }

    public static func tailOutputPreview(
        _ rawOutput: String,
        maxTailLines: Int = 7
    ) -> (totalLines: Int, hiddenAboveCount: Int, tailLines: [String]) {
        let lines = splitOutputLines(rawOutput)
        guard !lines.isEmpty else { return (0, 0, []) }
        let limit = Swift.max(1, maxTailLines)
        if lines.count <= limit {
            return (lines.count, 0, lines)
        }
        let hidden = lines.count - limit
        return (lines.count, hidden, Array(lines.suffix(limit)))
    }
}

public struct CodeActionPayload: Codable, Sendable, Equatable {
    public var targetFileUri: String
    public var description: String
    public var additions: Int
    public var deletions: Int
    public var isArtifactFile: Bool
    public var startLine: Int?
    public var endLine: Int?
    public var diffPreviewLines: [String]
    public var fileContent: String?
    public var isUserFacingArtifact: Bool?

    public init(
        targetFileUri: String,
        description: String,
        additions: Int,
        deletions: Int,
        isArtifactFile: Bool = false,
        startLine: Int? = nil,
        endLine: Int? = nil,
        diffPreviewLines: [String] = [],
        fileContent: String? = nil,
        isUserFacingArtifact: Bool? = nil
    ) {
        self.targetFileUri = targetFileUri
        self.description = description
        self.additions = additions
        self.deletions = deletions
        self.isArtifactFile = isArtifactFile
        self.startLine = startLine
        self.endLine = endLine
        self.diffPreviewLines = diffPreviewLines
        self.fileContent = fileContent
        self.isUserFacingArtifact = isUserFacingArtifact
    }

    public static func isPlaceholderUri(_ uri: String?) -> Bool {
        let trimmed = uri?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
        return trimmed.isEmpty
            || trimmed.caseInsensitiveCompare("workspace/file") == .orderedSame
            || trimmed.caseInsensitiveCompare("file://workspace/file") == .orderedSame
    }

    public static func isPlaceholderDescription(_ description: String?) -> Bool {
        let trimmed = description?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
        return trimmed.isEmpty
            || trimmed.caseInsensitiveCompare("Modified file") == .orderedSame
            || trimmed.caseInsensitiveCompare("Updated file") == .orderedSame
    }

    public var hasResolvedFilePath: Bool {
        !Self.isPlaceholderUri(targetFileUri)
    }

    public var hasMeaningfulDescription: Bool {
        !Self.isPlaceholderDescription(description)
    }

    public var fileName: String {
        guard hasResolvedFilePath else { return "" }
        return URL(string: targetFileUri)?.lastPathComponent ?? (targetFileUri as NSString).lastPathComponent
    }

    public var isUrlArtifact: Bool {
        hasResolvedFilePath && UrlArtifactBookmark.isUrlArtifactPath(targetFileUri)
    }

    public var parsedUrlArtifact: UrlArtifactBookmark? {
        guard isUrlArtifact else { return nil }
        return UrlArtifactBookmark.parse(content: fileContent, artifactPath: targetFileUri)
    }
}

public struct ViewFilePayload: Codable, Sendable, Equatable {
    public var fileUri: String
    public var startLine: Int
    public var endLine: Int
    public var totalLines: Int
    public var fileContent: String?

    public init(
        fileUri: String,
        startLine: Int = 1,
        endLine: Int = 120,
        totalLines: Int = 240,
        fileContent: String? = nil
    ) {
        self.fileUri = fileUri
        self.startLine = startLine
        self.endLine = endLine
        self.totalLines = totalLines
        self.fileContent = fileContent
    }

    public var fileName: String {
        URL(string: fileUri)?.lastPathComponent ?? (fileUri as NSString).lastPathComponent
    }
}

public struct SearchPayload: Codable, Sendable, Equatable {
    public var query: String
    public var scopeDirectory: String
    public var matchCount: Int

    public init(query: String, scopeDirectory: String, matchCount: Int) {
        self.query = query
        self.scopeDirectory = scopeDirectory
        self.matchCount = matchCount
    }
}

public struct ErrorMessagePayload: Codable, Sendable, Equatable {
    public var message: String
    public var detail: String?
    public var errorCode: String?

    public init(
        message: String = "",
        detail: String? = nil,
        errorCode: String? = nil
    ) {
        self.message = message
        self.detail = detail
        self.errorCode = errorCode
    }
}

/// Structured, compact UI presentation derived from a `CascadeStep` error payload.
///
/// Splits legacy ` · `-concatenated protobuf dumps and verbose multi-line diagnostic blocks
/// (`Sherlog:`, `TraceID:`, `Headers:`, HTTP/gRPC stack traces) into a concise 1–2 line summary
/// plus an expandable full diagnostic body, keeping collapsed mobile error cards compact like Desktop.
public struct ErrorMessagePresentation: Sendable, Equatable {
    public let headline: String?
    public let shortReason: String?
    public let detail: String?
    public let errorCode: String?
    public let errorId: String?

    public init(
        headline: String? = nil,
        shortReason: String? = nil,
        detail: String? = nil,
        errorCode: String? = nil,
        errorId: String? = nil
    ) {
        self.headline = headline
        self.shortReason = shortReason
        self.detail = detail
        self.errorCode = errorCode
        self.errorId = errorId
    }

    public var hasExpandableContent: Bool {
        if let detail, !detail.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty { return true }
        if let errorId, !errorId.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty { return true }
        if let shortReason, !shortReason.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty { return true }
        return (headline?.count ?? 0) > 88
    }
}

public struct StepMediaAttachment: Codable, Equatable, Hashable, Sendable, Identifiable {
    public var id: String
    public var label: String
    public var mimeType: String
    public var inlineBase64Data: String?
    public var thumbnailBase64Data: String?
    public var uri: String?

    public init(
        id: String,
        label: String,
        mimeType: String = "image/jpeg",
        inlineBase64Data: String? = nil,
        thumbnailBase64Data: String? = nil,
        uri: String? = nil
    ) {
        self.id = id
        self.label = label
        self.mimeType = mimeType
        self.inlineBase64Data = inlineBase64Data
        self.thumbnailBase64Data = thumbnailBase64Data
        self.uri = uri
    }

    public var isImage: Bool {
        mimeType.lowercased().hasPrefix("image/")
            || Self.hasImageExtension(label)
            || Self.hasImageExtension(uri)
    }

    public var hasInlineVisualData: Bool {
        !(inlineBase64Data?.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty ?? true)
            || !(thumbnailBase64Data?.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty ?? true)
    }

    public var hasFetchableRemoteURI: Bool {
        guard let raw = uri?.trimmingCharacters(in: .whitespacesAndNewlines), !raw.isEmpty else {
            return false
        }
        let lower = raw.lowercased()
        return lower.hasPrefix("http://")
            || lower.hasPrefix("https://")
            || lower.hasPrefix("file://")
            || raw.hasPrefix("/")
    }

    public func compactedForDiskCache(maxInlineCharsWhenRemoteURI: Int = 128_000) -> StepMediaAttachment {
        if hasFetchableRemoteURI,
           !(thumbnailBase64Data?.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty ?? true),
           (inlineBase64Data?.count ?? 0) > maxInlineCharsWhenRemoteURI {
            var copy = self
            copy.inlineBase64Data = nil
            return copy
        }
        return self
    }

    private static let imageExtensions: Set<String> = [
        "png", "jpg", "jpeg", "webp", "gif", "heic", "heif", "bmp", "svg",
    ]

    public static func hasImageExtension(_ pathOrName: String?) -> Bool {
        guard let raw = pathOrName?.trimmingCharacters(in: .whitespacesAndNewlines), !raw.isEmpty else {
            return false
        }
        let clean = raw.split(separator: "?", maxSplits: 1).first.map(String.init) ?? raw
        let withoutFragment = clean.split(separator: "#", maxSplits: 1).first.map(String.init) ?? clean
        let ext = (withoutFragment as NSString).pathExtension.lowercased()
        return !ext.isEmpty && imageExtensions.contains(ext)
    }

    public static func inferMimeTypeFromPath(_ pathOrName: String?) -> String? {
        guard let raw = pathOrName?.trimmingCharacters(in: .whitespacesAndNewlines), !raw.isEmpty else {
            return nil
        }
        let clean = raw.split(separator: "?", maxSplits: 1).first.map(String.init) ?? raw
        let withoutFragment = clean.split(separator: "#", maxSplits: 1).first.map(String.init) ?? clean
        let ext = (withoutFragment as NSString).pathExtension.lowercased()
        switch ext {
        case "png": return "image/png"
        case "jpg", "jpeg": return "image/jpeg"
        case "webp": return "image/webp"
        case "gif": return "image/gif"
        case "heic": return "image/heic"
        case "heif": return "image/heif"
        case "bmp": return "image/bmp"
        case "svg": return "image/svg+xml"
        case "pdf": return "application/pdf"
        case "mp4", "mov", "webm", "mkv": return "video/mp4"
        case "m4a", "mp3", "wav", "aac": return "audio/m4a"
        default: return nil
        }
    }

    private static func isGenericAutoLabel(_ label: String) -> Bool {
        let lower = label.trimmingCharacters(in: .whitespacesAndNewlines).lowercased()
        return lower.isEmpty
            || lower.hasPrefix("image-")
            || lower.hasPrefix("media-")
            || lower.hasPrefix("media_")
    }

    public static func fromComposerChip(_ chip: ComposerAttachmentChip, index: Int = 0) -> StepMediaAttachment? {
        if chip.kind == .pastedText {
            return nil
        }
        let isImageChip = chip.kind == .imageScreenshot
            || (chip.mimeType?.lowercased().hasPrefix("image/") == true)
            || hasImageExtension(chip.label)
        let b64 = chip.inlineBase64Data?.trimmingCharacters(in: .whitespacesAndNewlines)
        if !isImageChip && (b64?.isEmpty ?? true) {
            return nil
        }
        let mime: String = {
            if let explicit = chip.mimeType?.trimmingCharacters(in: .whitespacesAndNewlines), !explicit.isEmpty {
                return explicit
            }
            if let inferred = inferMimeTypeFromPath(chip.label) {
                return inferred
            }
            switch chip.kind {
            case .imageScreenshot: return "image/jpeg"
            case .pdfDocument: return "application/pdf"
            case .audioRecording: return "audio/m4a"
            case .videoClip: return "video/mp4"
            default: return "application/octet-stream"
            }
        }()
        let lowerUri = chip.targetUri.lowercased()
        let safeUri: String? = (lowerUri.hasPrefix("http://")
            || lowerUri.hasPrefix("https://")
            || lowerUri.hasPrefix("file://")
            || lowerUri.hasPrefix("data:")) ? chip.targetUri : nil
        return StepMediaAttachment(
            id: chip.id.isEmpty ? "media-\(index)-\(chip.label)" : chip.id,
            label: chip.label.isEmpty ? "image-\(index + 1)" : chip.label,
            mimeType: mime,
            inlineBase64Data: (b64?.isEmpty == false) ? b64 : nil,
            thumbnailBase64Data: nil,
            uri: safeUri
        )
    }

    public static func mergeAttachmentLists(
        remote: [StepMediaAttachment],
        local: [StepMediaAttachment]
    ) -> [StepMediaAttachment] {
        guard !local.isEmpty else { return remote }
        guard !remote.isEmpty else { return local }
        var consumedLocalIndices = Set<Int>()
        var merged: [StepMediaAttachment] = remote.enumerated().map { idx, item in
            let matchedLocalIdx: Int? = local.indices.first(where: { li in
                !consumedLocalIndices.contains(li)
                    && local[li].label.caseInsensitiveCompare(item.label) == .orderedSame
                    && (local[li].hasInlineVisualData || !item.hasInlineVisualData)
            }) ?? local.indices.first(where: { li in
                guard !consumedLocalIndices.contains(li),
                      let rUri = item.uri, !rUri.isEmpty,
                      let lUri = local[li].uri, !lUri.isEmpty else { return false }
                return lUri.caseInsensitiveCompare(rUri) == .orderedSame
            }) ?? ((idx < local.count && !consumedLocalIndices.contains(idx)) ? idx : nil)

            guard let matchedLocalIdx else { return item }
            consumedLocalIndices.insert(matchedLocalIdx)
            let localItem = local[matchedLocalIdx]
            let preferredLabel: String
            if isGenericAutoLabel(item.label) && !isGenericAutoLabel(localItem.label) {
                preferredLabel = localItem.label
            } else {
                preferredLabel = item.label.isEmpty ? localItem.label : item.label
            }
            return StepMediaAttachment(
                id: localItem.hasInlineVisualData ? localItem.id : item.id,
                label: preferredLabel,
                mimeType: item.mimeType.isEmpty ? localItem.mimeType : item.mimeType,
                inlineBase64Data: item.inlineBase64Data ?? localItem.inlineBase64Data,
                thumbnailBase64Data: item.thumbnailBase64Data ?? localItem.thumbnailBase64Data,
                uri: item.uri ?? localItem.uri
            )
        }

        for li in local.indices where !consumedLocalIndices.contains(li) {
            let extra = local[li]
            let alreadyPresent = merged.contains { existing in
                existing.id == extra.id
                    || (existing.label.caseInsensitiveCompare(extra.label) == .orderedSame && existing.uri == extra.uri)
            }
            if !alreadyPresent {
                merged.append(extra)
            }
        }
        return merged
    }

    public static func mergeUserStepAttachments(
        remote: CascadeStep,
        local: CascadeStep
    ) -> CascadeStep {
        let mergedMedia = mergeAttachmentLists(remote: remote.attachedMedia, local: local.attachedMedia)
        var mergedMentions = remote.attachedMentions
        func appendMentionIfMissing(_ candidate: String) {
            let clean = candidate.trimmingCharacters(in: .whitespacesAndNewlines)
            guard !clean.isEmpty else { return }
            if !mergedMentions.contains(where: { $0.caseInsensitiveCompare(clean) == .orderedSame }) {
                mergedMentions.append(clean)
            }
        }
        for media in mergedMedia {
            appendMentionIfMissing(media.label)
        }
        if remote.attachedMentions.isEmpty {
            for mention in local.attachedMentions {
                appendMentionIfMissing(mention)
            }
        } else {
            for mention in local.attachedMentions where hasImageExtension(mention) {
                appendMentionIfMissing(mention)
            }
        }
        let mergedItems = remote.userInputItems.isEmpty ? local.userInputItems : remote.userInputItems
        if mergedMedia == remote.attachedMedia && mergedMentions == remote.attachedMentions && mergedItems == remote.userInputItems {
            return remote
        }
        var copy = remote
        copy.attachedMedia = mergedMedia
        copy.attachedMentions = mergedMentions
        copy.userInputItems = mergedItems
        return copy
    }

    private static func normalizeUserPrompt(_ text: String?) -> String {
        (text ?? "")
            .trimmingCharacters(in: .whitespacesAndNewlines)
            .components(separatedBy: .newlines)
            .map { $0.trimmingCharacters(in: .whitespaces) }
            .joined(separator: " ")
            .trimmingCharacters(in: .whitespacesAndNewlines)
            .lowercased()
    }

    private static func isSyntheticAttachmentPrompt(_ normalized: String) -> Bool {
        normalized.hasPrefix("inspect attached context:")
    }

    private static func promptsCompatible(localText: String?, remoteText: String?) -> Bool {
        let localNorm = normalizeUserPrompt(localText)
        let remoteNorm = normalizeUserPrompt(remoteText)
        if localNorm.isEmpty && remoteNorm.isEmpty { return true }
        if remoteNorm.isEmpty && isSyntheticAttachmentPrompt(localNorm) { return true }
        if localNorm.isEmpty || remoteNorm.isEmpty { return false }
        return localNorm == remoteNorm || remoteNorm.contains(localNorm) || localNorm.contains(remoteNorm)
    }

    private static func hasOverlappingAttachmentLabel(local: CascadeStep, remote: CascadeStep) -> Bool {
        var localLabels = Set<String>()
        for m in local.attachedMedia where !m.label.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
            localLabels.insert(m.label.lowercased())
        }
        for mention in local.attachedMentions where !mention.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
            localLabels.insert(mention.lowercased())
        }
        guard !localLabels.isEmpty else { return false }
        return remote.attachedMedia.contains { localLabels.contains($0.label.lowercased()) }
            || remote.attachedMentions.contains { localLabels.contains($0.lowercased()) }
    }

    public static func preserveLocalMediaAcrossSync(
        previous: [CascadeStep],
        incoming: [CascadeStep]
    ) -> [CascadeStep] {
        guard !previous.isEmpty && !incoming.isEmpty else { return incoming }
        let prevUserSteps = previous.filter { $0.type == .userInput }
        let prevRichSteps = prevUserSteps.filter { step in
            !step.attachedMedia.isEmpty || step.attachedMentions.contains { hasImageExtension($0) }
        }
        guard !prevRichSteps.isEmpty else { return incoming }

        let incomingUserSteps = incoming.filter { $0.type == .userInput }
        guard !incomingUserSteps.isEmpty else { return incoming }

        let prevRichByIndex = Dictionary(uniqueKeysWithValues: prevRichSteps.map { ($0.stepIndex, $0) })
        var consumedLocalIndices = Set<Int>()
        var matchedByRemoteIndex: [Int: CascadeStep] = [:]

        // Pass 1: Exact stepIndex match when prompt is compatible or attachment labels overlap.
        for remote in incomingUserSteps {
            guard let local = prevRichByIndex[remote.stepIndex],
                  !consumedLocalIndices.contains(local.stepIndex) else { continue }
            if promptsCompatible(localText: local.userInput, remoteText: remote.userInput)
                || hasOverlappingAttachmentLabel(local: local, remote: remote) {
                consumedLocalIndices.insert(local.stepIndex)
                matchedByRemoteIndex[remote.stepIndex] = local
            }
        }

        // Pass 2: USER_INPUT turn ordinal match (survives server inserting CHECKPOINT / housekeeping steps).
        if consumedLocalIndices.count < prevRichSteps.count {
            for (ordinal, remote) in incomingUserSteps.enumerated() {
                if matchedByRemoteIndex[remote.stepIndex] != nil { continue }
                guard ordinal < prevUserSteps.count else { continue }
                let local = prevUserSteps[ordinal]
                guard prevRichByIndex[local.stepIndex] != nil,
                      !consumedLocalIndices.contains(local.stepIndex) else { continue }
                if promptsCompatible(localText: local.userInput, remoteText: remote.userInput)
                    || hasOverlappingAttachmentLabel(local: local, remote: remote) {
                    consumedLocalIndices.insert(local.stepIndex)
                    matchedByRemoteIndex[remote.stepIndex] = local
                }
            }
        }

        // Pass 3: Partial-slice fallback via overlapping media label or unique normalized prompt.
        if consumedLocalIndices.count < prevRichSteps.count {
            let remainingRemote = incomingUserSteps.filter { matchedByRemoteIndex[$0.stepIndex] == nil }
            let remainingLocal = prevRichSteps.filter { !consumedLocalIndices.contains($0.stepIndex) }
            var remotePromptCounts: [String: Int] = [:]
            for r in remainingRemote {
                let norm = normalizeUserPrompt(r.userInput)
                if !norm.isEmpty { remotePromptCounts[norm, default: 0] += 1 }
            }
            var localPromptCounts: [String: Int] = [:]
            for l in remainingLocal {
                let norm = normalizeUserPrompt(l.userInput)
                if !norm.isEmpty { localPromptCounts[norm, default: 0] += 1 }
            }

            for remote in remainingRemote {
                if let byLabel = remainingLocal.first(where: { local in
                    !consumedLocalIndices.contains(local.stepIndex)
                        && hasOverlappingAttachmentLabel(local: local, remote: remote)
                }) {
                    consumedLocalIndices.insert(byLabel.stepIndex)
                    matchedByRemoteIndex[remote.stepIndex] = byLabel
                    continue
                }
                let remoteNorm = normalizeUserPrompt(remote.userInput)
                if !remoteNorm.isEmpty,
                   remotePromptCounts[remoteNorm] == 1,
                   localPromptCounts[remoteNorm] == 1,
                   let byUniquePrompt = remainingLocal.first(where: { local in
                       !consumedLocalIndices.contains(local.stepIndex)
                           && normalizeUserPrompt(local.userInput) == remoteNorm
                   }) {
                    consumedLocalIndices.insert(byUniquePrompt.stepIndex)
                    matchedByRemoteIndex[remote.stepIndex] = byUniquePrompt
                }
            }
        }

        guard !matchedByRemoteIndex.isEmpty else { return incoming }
        return incoming.map { step in
            guard let matchedLocal = matchedByRemoteIndex[step.stepIndex] else { return step }
            return mergeUserStepAttachments(remote: step, local: matchedLocal)
        }
    }
}

/// Unified logical identity of a user-initiated message spanning Composer -> Optimistic -> Outbox ->
/// Network -> Server Echo -> UI Display, scoped by account, host, and cascade.
public struct MessageIdentity: Codable, Sendable, Equatable, Hashable {
    public var clientMessageId: String
    public var accountScope: String
    public var hostId: String
    public var cascadeId: String
    public var serverStepIndex: Int?
    public var serverMessageId: String?
    public var createdAtMs: Int64
    public var sendSequence: Int64
    public var localDisplayId: String

    public init(
        clientMessageId: String,
        accountScope: String = "",
        hostId: String = "",
        cascadeId: String,
        serverStepIndex: Int? = nil,
        serverMessageId: String? = nil,
        createdAtMs: Int64,
        sendSequence: Int64,
        localDisplayId: String? = nil
    ) {
        self.clientMessageId = clientMessageId
        self.accountScope = accountScope
        self.hostId = hostId
        self.cascadeId = cascadeId
        self.serverStepIndex = serverStepIndex
        self.serverMessageId = serverMessageId
        self.createdAtMs = createdAtMs
        self.sendSequence = sendSequence
        self.localDisplayId = localDisplayId ?? clientMessageId
    }
}

/// Format-resilient attachment matching signature captured on send so image compression/re-encoding
/// or omitted server inline bytes never break 1-to-1 echo reconciliation.
public struct AttachmentMatchSignature: Codable, Sendable, Equatable {
    public var count: Int
    public var mimeTypes: [String]
    public var normalizedLabels: [String]
    public var normalizedUris: [String]
    public var localAttachmentIds: [String]

    public var isEmpty: Bool {
        count <= 0 && normalizedLabels.isEmpty && normalizedUris.isEmpty
    }

    public init(
        count: Int = 0,
        mimeTypes: [String] = [],
        normalizedLabels: [String] = [],
        normalizedUris: [String] = [],
        localAttachmentIds: [String] = []
    ) {
        self.count = count
        self.mimeTypes = mimeTypes
        self.normalizedLabels = normalizedLabels
        self.normalizedUris = normalizedUris
        self.localAttachmentIds = localAttachmentIds
    }

    public static func fromStep(_ step: CascadeStep) -> AttachmentMatchSignature {
        let media = step.attachedMedia
        let imageMentions = step.attachedMentions
            .map { $0.trimmingCharacters(in: .whitespacesAndNewlines).lowercased() }
            .filter { !$0.isEmpty && StepMediaAttachment.hasImageExtension($0) }
        var labels: [String] = []
        for m in media {
            let clean = m.label.trimmingCharacters(in: .whitespacesAndNewlines).lowercased()
            if !clean.isEmpty { labels.append(clean) }
        }
        for mention in imageMentions where !labels.contains(mention) {
            labels.append(mention)
        }
        let mimes = media
            .map { $0.mimeType.trimmingCharacters(in: .whitespacesAndNewlines).lowercased() }
            .filter { !$0.isEmpty }
        let uris = media.compactMap { m -> String? in
            let clean = m.uri?.trimmingCharacters(in: .whitespacesAndNewlines).lowercased() ?? ""
            return clean.isEmpty ? nil : clean
        }
        let ids = media.compactMap { m -> String? in
            let clean = m.id.trimmingCharacters(in: .whitespacesAndNewlines)
            return clean.isEmpty ? nil : clean
        }
        return AttachmentMatchSignature(
            count: max(media.count, imageMentions.count),
            mimeTypes: mimes,
            normalizedLabels: labels,
            normalizedUris: uris,
            localAttachmentIds: ids
        )
    }
}

/// Source classification governing merge semantics in `MessageEchoReconciler`.
public enum StepMergeSource: String, Sendable {
    case historyPage = "history-page"
    case tailPage = "tail-page"
    case streamDelta = "stream-delta"
    case reconnectCatchup = "reconnect-catchup"
    case diskCache = "disk-cache"
    case sendEcho = "send-echo"
    case fullSnapshot = "full-snapshot"
}

/// Represents a single step in a Cascade trajectory (`gemini_coder.Step`).
public struct CascadeStep: Codable, Sendable, Equatable, Identifiable {
    public var id: String { "\(cascadeId)-\(stepIndex)" }
    /// Stable UI identity preserved across optimistic send -> server confirmation -> draft migration.
    public var displayId: String {
        if let local = localDisplayId, !local.isEmpty { return local }
        return id
    }
    public var cascadeId: String
    public var stepIndex: Int
    public var type: CortexStepType
    public var status: CortexStepStatus
    public var createdAt: Date
    public var userInput: String?
    public var userInputItems: [UserInputItem]
    public var attachedMentions: [String]
    public var attachedMedia: [StepMediaAttachment]
    public var isQueuedInOutbox: Bool
    public var deliveryStrategy: MessageDeliveryStrategy
    public var plannerResponse: PlannerResponsePayload?
    public var taskBoundary: TaskBoundaryPayload?
    public var runCommand: RunCommandPayload?
    public var codeAction: CodeActionPayload?
    public var viewFile: ViewFilePayload?
    public var search: SearchPayload?
    public var errorMessage: ErrorMessagePayload?
    public var errorIsBenign: Bool
    public var executionId: String?
    public var completedAt: Date?
    public var movedToBackgroundAt: Date?
    public var toolSummary: String?
    public var toolAction: String?
    public var activityLabel: String? {
        (status == .inProgress || status == .pending) ? (toolAction ?? toolSummary) : (toolSummary ?? toolAction)
    }
    public var showsStepError: Bool { status == .error && !errorIsBenign }
    public var requestedInteraction: RequestedInteraction?
    public var recordedExecutionMode: CascadeExecutionMode?
    public var recordedModelId: String?
    public var subagent: SubagentPayload?
    public var dynamicWorkflow: DynamicWorkflowPayload?
    public var swarmBoard: SwarmBoardPayload?
    public var mcpToolCall: McpToolCallPayload?
    public var voiceSummary: VoiceCallTranscriptSummary?
    /// Raw upstream step type name/number preserved when a newer Desktop host emits an unrecognized `CortexStepType`.
    public var rawTypeName: String?
    /// Human-readable summary heuristically extracted from an unrecognized future step payload.
    public var fallbackSummary: String?
    /// Authoritative `metadata.sourceTrajectoryStepInfo.trajectoryId` when present on upstream steps.
    public var sourceTrajectoryId: String?
    /// Authoritative `metadata.sourceTrajectoryStepInfo.stepIndex` when present on upstream steps.
    public var sourceStepIndex: Int?
    /// Authoritative `metadata.sourceTrajectoryStepInfo.cascadeId` (or child subagent conversation ID).
    public var sourceCascadeId: String?
    /// Human-readable role label when this waiting step originated from a child subagent.
    public var subagentRole: String?
    /// Subagent type name (e.g. `"browser"`, `"research"`, `"self"`) when originated from a child subagent.
    public var subagentTypeName: String?
    /// Live focus phrase parsed from Antigravity `update_focus`.
    public var focusUpdate: String?
    /// Live TODO checklist snapshot parsed from Antigravity `update_steps`.
    public var stepPlan: StepPlanPayload?
    /// Stable client-generated message ID for locally initiated user turns (and echoed server steps).
    public var clientMessageId: String?
    /// Server-assigned message ID when provided by upstream RPCs.
    public var serverMessageId: String?
    /// Stable UI display ID carried across optimistic -> confirmed transitions.
    public var localDisplayId: String?
    /// True strictly for unconfirmed local optimistic placeholders (never treated as confirmed server steps).
    public var isOptimisticLocal: Bool

    public init(
        cascadeId: String,
        stepIndex: Int,
        type: CortexStepType,
        status: CortexStepStatus,
        createdAt: Date = Date(),
        userInput: String? = nil,
        userInputItems: [UserInputItem] = [],
        attachedMentions: [String] = [],
        attachedMedia: [StepMediaAttachment] = [],
        isQueuedInOutbox: Bool = false,
        deliveryStrategy: MessageDeliveryStrategy = .unspecified,
        plannerResponse: PlannerResponsePayload? = nil,
        taskBoundary: TaskBoundaryPayload? = nil,
        runCommand: RunCommandPayload? = nil,
        codeAction: CodeActionPayload? = nil,
        viewFile: ViewFilePayload? = nil,
        search: SearchPayload? = nil,
        errorMessage: ErrorMessagePayload? = nil,
        errorIsBenign: Bool = false,
        executionId: String? = nil,
        completedAt: Date? = nil,
        movedToBackgroundAt: Date? = nil,
        toolSummary: String? = nil,
        toolAction: String? = nil,
        requestedInteraction: RequestedInteraction? = nil,
        recordedExecutionMode: CascadeExecutionMode? = nil,
        recordedModelId: String? = nil,
        subagent: SubagentPayload? = nil,
        dynamicWorkflow: DynamicWorkflowPayload? = nil,
        swarmBoard: SwarmBoardPayload? = nil,
        mcpToolCall: McpToolCallPayload? = nil,
        voiceSummary: VoiceCallTranscriptSummary? = nil,
        rawTypeName: String? = nil,
        fallbackSummary: String? = nil,
        sourceTrajectoryId: String? = nil,
        sourceStepIndex: Int? = nil,
        sourceCascadeId: String? = nil,
        subagentRole: String? = nil,
        subagentTypeName: String? = nil,
        focusUpdate: String? = nil,
        stepPlan: StepPlanPayload? = nil,
        clientMessageId: String? = nil,
        serverMessageId: String? = nil,
        localDisplayId: String? = nil,
        isOptimisticLocal: Bool = false
    ) {
        self.cascadeId = cascadeId
        self.stepIndex = stepIndex
        self.type = type
        self.status = status
        self.createdAt = createdAt
        self.userInput = userInput
        self.userInputItems = userInputItems
        self.attachedMentions = attachedMentions
        self.attachedMedia = attachedMedia
        self.isQueuedInOutbox = isQueuedInOutbox
        self.deliveryStrategy = deliveryStrategy
        self.plannerResponse = plannerResponse
        self.taskBoundary = taskBoundary
        self.runCommand = runCommand
        self.codeAction = codeAction
        self.viewFile = viewFile
        self.search = search
        self.errorMessage = errorMessage
        self.errorIsBenign = errorIsBenign
        self.executionId = executionId
        self.completedAt = completedAt
        self.movedToBackgroundAt = movedToBackgroundAt
        self.toolSummary = toolSummary
        self.toolAction = toolAction
        self.requestedInteraction = requestedInteraction
        self.recordedExecutionMode = recordedExecutionMode
        self.recordedModelId = recordedModelId
        self.subagent = subagent
        self.dynamicWorkflow = dynamicWorkflow
        self.swarmBoard = swarmBoard
        self.mcpToolCall = mcpToolCall
        self.voiceSummary = voiceSummary
        self.rawTypeName = rawTypeName
        self.fallbackSummary = fallbackSummary
        self.sourceTrajectoryId = sourceTrajectoryId
        self.sourceStepIndex = sourceStepIndex
        self.sourceCascadeId = sourceCascadeId
        self.subagentRole = subagentRole
        self.subagentTypeName = subagentTypeName
        self.focusUpdate = focusUpdate
        self.stepPlan = stepPlan
        self.clientMessageId = clientMessageId
        self.serverMessageId = serverMessageId
        self.localDisplayId = localDisplayId
        self.isOptimisticLocal = isOptimisticLocal
    }

    private enum CodingKeys: String, CodingKey {
        case cascadeId, stepIndex, type, status, createdAt, userInput, userInputItems, attachedMentions, attachedMedia, isQueuedInOutbox, deliveryStrategy
        case plannerResponse, taskBoundary, runCommand, codeAction, viewFile, search, errorMessage, errorIsBenign, requestedInteraction
        case recordedExecutionMode, recordedModelId, subagent, dynamicWorkflow, swarmBoard, mcpToolCall
        case voiceSummary, rawTypeName, fallbackSummary, sourceTrajectoryId, sourceStepIndex
        case sourceCascadeId, subagentRole, subagentTypeName
        case focusUpdate, stepPlan, executionId, completedAt, movedToBackgroundAt, toolSummary, toolAction
        case clientMessageId, serverMessageId, localDisplayId, isOptimisticLocal
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        self.cascadeId = try c.decode(String.self, forKey: .cascadeId)
        self.stepIndex = try c.decode(Int.self, forKey: .stepIndex)
        self.type = (try? c.decode(CortexStepType.self, forKey: .type)) ?? .unspecified
        self.status = (try? c.decode(CortexStepStatus.self, forKey: .status)) ?? .unspecified
        self.createdAt = try c.decodeIfPresent(Date.self, forKey: .createdAt) ?? Date(timeIntervalSince1970: 0)
        self.userInput = try c.decodeIfPresent(String.self, forKey: .userInput)
        self.userInputItems = try c.decodeIfPresent([UserInputItem].self, forKey: .userInputItems) ?? []
        self.attachedMentions = try c.decodeIfPresent([String].self, forKey: .attachedMentions) ?? []
        self.attachedMedia = try c.decodeIfPresent([StepMediaAttachment].self, forKey: .attachedMedia) ?? []
        self.isQueuedInOutbox = try c.decodeIfPresent(Bool.self, forKey: .isQueuedInOutbox) ?? false
        self.deliveryStrategy = try c.decodeIfPresent(MessageDeliveryStrategy.self, forKey: .deliveryStrategy) ?? .unspecified
        self.plannerResponse = try c.decodeIfPresent(PlannerResponsePayload.self, forKey: .plannerResponse)
        self.taskBoundary = try c.decodeIfPresent(TaskBoundaryPayload.self, forKey: .taskBoundary)
        self.runCommand = try c.decodeIfPresent(RunCommandPayload.self, forKey: .runCommand)
        self.codeAction = try c.decodeIfPresent(CodeActionPayload.self, forKey: .codeAction)
        self.viewFile = try c.decodeIfPresent(ViewFilePayload.self, forKey: .viewFile)
        self.search = try c.decodeIfPresent(SearchPayload.self, forKey: .search)
        self.executionId = try c.decodeIfPresent(String.self, forKey: .executionId)
        self.completedAt = try c.decodeIfPresent(Date.self, forKey: .completedAt)
        self.movedToBackgroundAt = try c.decodeIfPresent(Date.self, forKey: .movedToBackgroundAt)
        self.toolSummary = try c.decodeIfPresent(String.self, forKey: .toolSummary)
        self.toolAction = try c.decodeIfPresent(String.self, forKey: .toolAction)
        self.errorIsBenign = try c.decodeIfPresent(Bool.self, forKey: .errorIsBenign) ?? false
        self.errorMessage = try c.decodeIfPresent(ErrorMessagePayload.self, forKey: .errorMessage)
        self.requestedInteraction = try c.decodeIfPresent(RequestedInteraction.self, forKey: .requestedInteraction)
        self.recordedExecutionMode = try c.decodeIfPresent(CascadeExecutionMode.self, forKey: .recordedExecutionMode)
        self.recordedModelId = try c.decodeIfPresent(String.self, forKey: .recordedModelId)
        self.subagent = try c.decodeIfPresent(SubagentPayload.self, forKey: .subagent)
        self.dynamicWorkflow = try c.decodeIfPresent(DynamicWorkflowPayload.self, forKey: .dynamicWorkflow)
        self.swarmBoard = try c.decodeIfPresent(SwarmBoardPayload.self, forKey: .swarmBoard)
        self.mcpToolCall = try c.decodeIfPresent(McpToolCallPayload.self, forKey: .mcpToolCall)
        self.voiceSummary = try c.decodeIfPresent(VoiceCallTranscriptSummary.self, forKey: .voiceSummary)
        self.rawTypeName = try c.decodeIfPresent(String.self, forKey: .rawTypeName)
        self.fallbackSummary = try c.decodeIfPresent(String.self, forKey: .fallbackSummary)
        self.sourceTrajectoryId = try c.decodeIfPresent(String.self, forKey: .sourceTrajectoryId)
        self.sourceStepIndex = try c.decodeIfPresent(Int.self, forKey: .sourceStepIndex)
        self.sourceCascadeId = try c.decodeIfPresent(String.self, forKey: .sourceCascadeId)
        self.subagentRole = try c.decodeIfPresent(String.self, forKey: .subagentRole)
        self.subagentTypeName = try c.decodeIfPresent(String.self, forKey: .subagentTypeName)
        self.focusUpdate = try c.decodeIfPresent(String.self, forKey: .focusUpdate)
        self.stepPlan = try c.decodeIfPresent(StepPlanPayload.self, forKey: .stepPlan)
        self.clientMessageId = try c.decodeIfPresent(String.self, forKey: .clientMessageId)
        self.serverMessageId = try c.decodeIfPresent(String.self, forKey: .serverMessageId)
        self.localDisplayId = try c.decodeIfPresent(String.self, forKey: .localDisplayId)
        self.isOptimisticLocal = try c.decodeIfPresent(Bool.self, forKey: .isOptimisticLocal) ?? false
    }

    /// True when this step is paused waiting for explicit user approval, review, or structured input.
    public var isWaitingForUser: Bool {
        status == .waiting || status == .blocked
    }

    /// Returns `true` when a main-trajectory `WAITING`/`BLOCKED` step has already been superseded
    /// by a subsequent server-confirmed conversational or terminal step (e.g. an `askQuestion` gate
    /// that timed out or advanced on the server and was followed by a newer `plannerResponse` or
    /// confirmed `userInput`).
    ///
    /// Locally queued outbox items, mid-turn steered messages (`.nextInvocation`), and unconfirmed
    /// optimistic turns in `ignoringStepIndices` never supersede an active server waiting gate.
    public static func isSupersededWaitingStep(
        _ step: CascadeStep,
        in steps: [CascadeStep],
        ignoringStepIndices: Set<Int> = []
    ) -> Bool {
        guard step.isWaitingForUser, !step.isSubagentWaitingStep else { return false }
        return steps.contains { later in
            later.stepIndex > step.stepIndex
                && !later.isQueuedInOutbox
                && !ignoringStepIndices.contains(later.stepIndex)
                && !(later.type == .userInput && later.deliveryStrategy.isSteer)
                && (later.type == .userInput
                    || later.type == .plannerResponse
                    || later.type == .notifyUser
                    || later.type == .errorMessage)
        }
    }

    /// Returns `true` when a main-trajectory `WAITING`/`BLOCKED` step (including fallback copies
    /// stored in `pendingWaitingSteps` / `pendingSubagentWaitingStepsByCascadeId`) is already
    /// proven resolved or superseded by authoritative main-trajectory `steps`.
    ///
    /// Subagent waiting steps live in their own trajectory index space and always return `false`.
    public static func isResolvedOrSupersededMainWaitingStep(
        _ step: CascadeStep,
        in steps: [CascadeStep],
        ignoringStepIndices: Set<Int> = []
    ) -> Bool {
        if step.isSubagentWaitingStep { return false }
        guard step.isWaitingForUser else { return true }
        if steps.contains(where: { candidate in
            candidate.stepIndex == step.stepIndex
                && !candidate.isQueuedInOutbox
                && !ignoringStepIndices.contains(candidate.stepIndex)
                && !candidate.isWaitingForUser
        }) {
            return true
        }
        return isSupersededWaitingStep(step, in: steps, ignoringStepIndices: ignoringStepIndices)
    }

    /// Returns main-trajectory steps that are genuinely still waiting for user input, excluding
    /// stale waiting steps already superseded by later turns or responses.
    public static func activeMainWaitingSteps(
        in steps: [CascadeStep],
        ignoringStepIndices: Set<Int> = []
    ) -> [CascadeStep] {
        var hasWaiting = false
        for idx in steps.indices {
            if steps[idx].isWaitingForUser {
                hasWaiting = true
                break
            }
        }
        guard hasWaiting else { return [] }
        var out: [CascadeStep] = []
        for idx in steps.indices {
            if steps[idx].isWaitingForUser,
               !isSupersededWaitingStep(steps[idx], in: steps, ignoringStepIndices: ignoringStepIndices) {
                out.append(steps[idx])
            }
        }
        return out
    }

    public var effectiveApprovalTargetCascadeId: String {
        if let s = sourceCascadeId?.trimmingCharacters(in: .whitespacesAndNewlines), !s.isEmpty {
            return s
        }
        return cascadeId
    }

    public var waitingInteractionKey: String {
        let tid = isSubagentWaitingStep
            ? (sourceTrajectoryId?.trimmingCharacters(in: .whitespacesAndNewlines) ?? "")
            : ""
        return "\(effectiveApprovalTargetCascadeId)|\(tid)|\(sourceStepIndex ?? stepIndex)"
    }

    public var isSubagentWaitingStep: Bool {
        let hasRole = !(subagentRole?.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty ?? true)
        let hasType = !(subagentTypeName?.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty ?? true)
        let hasForeignCascade = {
            guard let s = sourceCascadeId?.trimmingCharacters(in: .whitespacesAndNewlines), !s.isEmpty else { return false }
            return s != cascadeId
        }()
        return hasRole || hasType || hasForeignCascade
    }

    /// Authoritative `requestedInteraction` if provided by the server, or a deterministic fallback
    /// synthesized from the step type & payload when `isWaitingForUser` is true so approval UI
    /// and `HandleCascadeUserInteraction` dispatch can never be missing on a waiting step.
    public var effectiveRequestedInteraction: RequestedInteraction? {
        if let requestedInteraction {
            return requestedInteraction
        }
        guard isWaitingForUser else {
            return nil
        }
        if let cmd = runCommand {
            let proposed = (cmd.proposedCommandLine?.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty == false)
                ? (cmd.proposedCommandLine ?? cmd.commandLine)
                : cmd.commandLine
            return RequestedInteraction(
                kind: .runCommand,
                runCommand: RunCommandInteractionSpec(
                    proposedCommandLine: proposed,
                    cwd: cmd.cwd.isEmpty ? "~" : cmd.cwd
                )
            )
        }
        if type == .runCommand {
            return RequestedInteraction(
                kind: .runCommand,
                runCommand: RunCommandInteractionSpec(
                    proposedCommandLine: "",
                    cwd: "~"
                )
            )
        }
        if type == .sendCommandInput {
            return RequestedInteraction(
                kind: .sendCommandInput,
                rawMemberKey: "sendCommandInput",
                rawSummary: plannerResponse?.response
            )
        }
        if let mcp = mcpToolCall {
            return RequestedInteraction(
                kind: .mcp,
                mcpServerName: mcp.serverName,
                mcpToolName: mcp.toolName,
                pluginName: mcp.pluginName,
                rawMemberKey: "mcp",
                rawSummary: mcp.argumentsPreview
            )
        }
        if type == .mcpToolCall {
            return RequestedInteraction(kind: .mcp, rawMemberKey: "mcp")
        }
        if let wf = dynamicWorkflow {
            return RequestedInteraction(
                kind: .workflowScript,
                workflowScript: WorkflowScriptInteractionSpec(
                    title: wf.description,
                    pythonScript: wf.pythonScript,
                    phaseNames: wf.phases.map(\.name)
                ),
                rawMemberKey: "workflowScript"
            )
        }
        if let vf = viewFile {
            return RequestedInteraction(
                kind: .filePermission,
                filePermission: FilePermissionInteractionSpec(
                    absolutePathUri: vf.fileUri,
                    isDirectory: type == .listDirectory
                ),
                rawMemberKey: "filePermission",
                rawSummary: vf.fileUri
            )
        }
        if let ca = codeAction {
            return RequestedInteraction(
                kind: .filePermission,
                filePermission: FilePermissionInteractionSpec(
                    absolutePathUri: ca.targetFileUri,
                    isDirectory: false
                ),
                rawMemberKey: "filePermission",
                rawSummary: ca.targetFileUri
            )
        }
        if let sc = search {
            return RequestedInteraction(
                kind: .permission,
                permission: PermissionInteractionSpec(
                    action: "search",
                    target: sc.scopeDirectory,
                    reason: sc.query
                ),
                rawMemberKey: "permission",
                rawSummary: "\(sc.query) in \(sc.scopeDirectory)"
            )
        }
        if let sub = subagent {
            let summary = sub.waitingApprovalTitle ?? "\(sub.role): \(sub.summary)"
            return RequestedInteraction(
                kind: .approvalInteraction,
                rawSummary: summary
            )
        }
        let prose = plannerResponse?.response.trimmingCharacters(in: .whitespacesAndNewlines)
        let summary = (prose?.isEmpty == false) ? prose : fallbackSummary
        return RequestedInteraction(
            kind: .approvalInteraction,
            rawSummary: summary
        )
    }

    /// Waits for a go-ahead on something written and names no action, so approving it runs nothing else.
    public var asksOnlyForReview: Bool {
        let isMessageStep = type == .plannerResponse || type == .notifyUser || type == .taskBoundary
        guard isWaitingForUser, isMessageStep, runCommand == nil, mcpToolCall == nil,
              let request = effectiveRequestedInteraction else { return false }
        let memberKey = request.rawMemberKey ?? ""
        return request.kind == .approvalInteraction
            && !request.isUnrecognizedWireMember
            && (memberKey.isEmpty || memberKey == request.kind.rawValue)
            && request.permission == nil
    }

    /// `true` when this step represents a standard upstream `CORTEX_STEP_TYPE_ERROR_MESSAGE` step
    /// (including legacy offline-cached steps decoded before explicit `errorMessage` support).
    public var isErrorMessageStep: Bool {
        type == .errorMessage
            || errorMessage != nil
            || (type == .unspecified && (rawTypeName ?? "").uppercased().contains("ERROR_MESSAGE"))
    }

    /// `true` when this step represents an Antigravity 2.0 unified `CORTEX_STEP_TYPE_GENERIC` tool call
    /// (including legacy offline-cached steps decoded before explicit `.generic` support).
    public var isGenericToolStep: Bool {
        type == .generic
            || (type == .unspecified && Self.isGenericRawTypeName(rawTypeName))
    }

    /// `true` when this step is an internal Desktop housekeeping / LLM system notice step
    /// (`CHECKPOINT`, `EPHEMERAL_MESSAGE`, `CORTEX_STEP_TYPE_SYSTEM_MESSAGE`, etc.) that Desktop
    /// hides from the user-facing transcript.
    public var isInternalHousekeepingStep: Bool {
        if isWaitingForUser || requestedInteraction != nil || isErrorMessageStep {
            return false
        }
        switch type {
        case .checkpoint, .ephemeralMessage, .conversationHistory, .codeAcknowledgement, .knowledgeArtifacts:
            return true
        case .unspecified, .generic:
            if Self.isInternalHousekeepingRawTypeName(rawTypeName) { return true }
            if Self.isInternalSystemMessageEnvelope(fallbackSummary) { return true }
            if Self.isInternalUiControlToolSummary(fallbackSummary) { return true }
            return false
        default:
            return false
        }
    }

    /// `true` when this step represents a newer Desktop `CortexStepType` unknown to this app build
    /// that carries user-visible metadata (`rawTypeName` or `fallbackSummary`).
    public var isUnrecognizedForwardStep: Bool {
        guard type == .unspecified, !isErrorMessageStep, !isInternalHousekeepingStep, !isGenericToolStep else { return false }
        let hasProse = !(plannerResponse?.response ?? "").trimmingCharacters(in: .whitespacesAndNewlines).isEmpty
        if hasProse { return false }
        let hasRawType = !(rawTypeName ?? "").trimmingCharacters(in: .whitespacesAndNewlines).isEmpty
        let hasSummary = !(fallbackSummary ?? "").trimmingCharacters(in: .whitespacesAndNewlines).isEmpty
        return hasRawType || hasSummary
    }

    /// Clean, human-readable one-line tool summary for `GENERIC` and unrecognized non-waiting
    /// tool steps rendered inside the collapsed `Working` / `Worked for` evidence group.
    /// Strips timestamp boilerplate and self-heals legacy cached raw parameter-key dumps
    /// (e.g. `WaitMsBeforeAsync · 10000 · toolSummary`).
    public var displayToolSummary: String? {
        Self.sanitizeToolFallbackSummary(activityLabel ?? fallbackSummary)
    }

    /// Returns true if this step carries user-visible chat, tool evidence, task progress, or approval UI.
    /// Filters out internal Desktop housekeeping steps (`CHECKPOINT`, `EPHEMERAL_MESSAGE`, `SYSTEM_MESSAGE`,
    /// `update_focus`, `update_steps`, empty tool-call wrappers) while collapsing non-waiting forward/generic
    /// tool steps into the compact `Working` / `Worked for` evidence row.
    /// Returns true ONLY when this step carries genuine human-readable user/agent text
    /// (non-blank user prompt/attachments, non-blank planner/agent response or thinking, or
    /// non-blank error message). Empty placeholders, tool-only execution rows, and housekeeping
    /// steps return false.
    public var hasReadableConversationText: Bool {
        if isInternalHousekeepingStep {
            return false
        }
        if isErrorMessageStep {
            return true
        }
        if isErrorMessageStep {
            let errText = errorMessage?.message.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
            let fbText = (fallbackSummary ?? "").trimmingCharacters(in: .whitespacesAndNewlines)
            return !errText.isEmpty || !fbText.isEmpty
        }
        switch type {
        case .userInput:
            let hasText = !(userInput ?? "").trimmingCharacters(in: .whitespacesAndNewlines).isEmpty
            return hasText || !userInputItems.isEmpty || !attachedMentions.isEmpty || !attachedMedia.isEmpty
        case .plannerResponse, .notifyUser:
            let hasResponse = !(plannerResponse?.response ?? "").trimmingCharacters(in: .whitespacesAndNewlines).isEmpty
            let hasThinking = !(plannerResponse?.thinking ?? "").trimmingCharacters(in: .whitespacesAndNewlines).isEmpty
            return hasResponse || hasThinking
        default:
            return !(plannerResponse?.response ?? "").trimmingCharacters(in: .whitespacesAndNewlines).isEmpty
        }
    }

    fileprivate var isExploration: Bool {
        !showsStepError && (type == .viewFile || type == .viewContentChunk || type == .search)
    }

    public var hasRenderableChatContent: Bool {
        if (isGenericToolStep || isUnrecognizedForwardStep), !isWaitingForUser, requestedInteraction == nil,
           !showsStepError, let text = fallbackSummary?.trimmingCharacters(in: .whitespacesAndNewlines),
           ["[quota]", "[board]", "[message]"].contains(where: { text.hasPrefix($0) }) { return false }
        if isWaitingForUser || requestedInteraction != nil || isErrorMessageStep {
            return true
        }
        if isInternalHousekeepingStep {
            return false
        }
        if isErrorMessageStep {
            return true
        }
        if voiceSummary != nil || subagent != nil || dynamicWorkflow != nil || swarmBoard != nil || mcpToolCall != nil {
            return true
        }
        if isGenericToolStep {
            let hasSummary = !(displayToolSummary ?? "").isEmpty
            return hasSummary
                || search != nil
                || runCommand != nil
                || viewFile != nil
                || codeAction != nil
                || status == .inProgress
                || status == .pending
        }
        switch type {
        case .userInput:
            let hasText = !(userInput ?? "").trimmingCharacters(in: .whitespacesAndNewlines).isEmpty
            return hasText || !userInputItems.isEmpty || !attachedMentions.isEmpty || !attachedMedia.isEmpty
        case .plannerResponse, .notifyUser:
            let hasResponse = !(plannerResponse?.response ?? "").trimmingCharacters(in: .whitespacesAndNewlines).isEmpty
            let hasThinking = !(plannerResponse?.thinking ?? "").trimmingCharacters(in: .whitespacesAndNewlines).isEmpty
            return hasResponse || hasThinking || status == .inProgress || status == .pending
        case .errorMessage:
            return true
        case .taskBoundary:
            return taskBoundary != nil
        case .runCommand:
            return runCommand != nil
        case .codeAction:
            return codeAction != nil
        case .viewFile, .viewContentChunk:
            return viewFile != nil
        case .search, .listDirectory:
            return search != nil || viewFile != nil
        case .subagentInvocation:
            return subagent != nil
        case .dynamicWorkflow:
            return dynamicWorkflow != nil
        case .swarmBoard:
            return swarmBoard != nil
        case .mcpToolCall:
            return mcpToolCall != nil
        case .generateImage, .readUrlContent, .browserSubagent:
            let hasResponse = !(plannerResponse?.response ?? "").trimmingCharacters(in: .whitespacesAndNewlines).isEmpty
            let hasRefs = !(plannerResponse?.referencedFiles.isEmpty ?? true)
            return hasResponse || hasRefs || viewFile != nil || search != nil || status == .inProgress
        case .unspecified:
            let hasResponse = !(plannerResponse?.response ?? "").trimmingCharacters(in: .whitespacesAndNewlines).isEmpty
            if hasResponse { return true }
            guard isUnrecognizedForwardStep else { return false }
            let hasSummary = !(displayToolSummary ?? "").isEmpty
            return hasSummary || status == .inProgress || status == .pending
        default:
            let hasResponse = !(plannerResponse?.response ?? "").trimmingCharacters(in: .whitespacesAndNewlines).isEmpty
            return hasResponse
        }
    }

    /// `true` when this step writes an actionable `.url.json` URL artifact (for example a GitHub PR
    /// or shared document bookmark) that should surface as a standalone link card in the chat
    /// timeline rather than folding into `Worked for … · 1 edit`.
    public var isStandaloneUrlArtifactCard: Bool {
        guard let ca = codeAction else { return false }
        return type == .codeAction
            && !showsStepError
            && status != .cancelled
            && ca.isUrlArtifact
            && ca.isUserFacingArtifact != false
    }

    public func resolveErrorPresentation() -> ErrorMessagePresentation {
        let primaryCandidates: [String?] = [errorMessage?.message, fallbackSummary, plannerResponse?.response]
        var rawPrimary: String? = nil
        for candidate in primaryCandidates {
            guard var cleaned = candidate?.trimmingCharacters(in: .whitespacesAndNewlines), !cleaned.isEmpty else {
                continue
            }
            if cleaned.hasPrefix("⚠️") {
                cleaned = String(cleaned.dropFirst()).trimmingCharacters(in: .whitespacesAndNewlines)
            }
            if !cleaned.isEmpty {
                rawPrimary = cleaned
                break
            }
        }
        let rawDetail: String? = {
            guard let trimmed = errorMessage?.detail?.trimmingCharacters(in: .whitespacesAndNewlines), !trimmed.isEmpty else {
                return nil
            }
            return trimmed
        }()
        let explicitCode: String? = {
            guard let raw = errorMessage?.errorCode?.trimmingCharacters(in: .whitespacesAndNewlines), !raw.isEmpty else {
                return nil
            }
            let upper = raw.uppercased()
            guard raw != "0", upper != "OK", upper != "ERROR", upper != "UNKNOWN", !upper.hasSuffix("_UNSPECIFIED") else {
                return nil
            }
            return raw
        }()

        var headline: String? = rawPrimary
        var detailSections: [String] = []

        if let current = headline {
            let dotSegments = current
                .components(separatedBy: " · ")
                .map { $0.trimmingCharacters(in: .whitespacesAndNewlines) }
                .filter { !$0.isEmpty }
            let shouldSplitDotDump = dotSegments.count >= 2 && (
                dotSegments.count >= 3
                    || dotSegments.dropFirst().contains(where: { Self.isDiagnosticErrorChunk($0) })
            )
            if shouldSplitDotDump {
                headline = dotSegments.first
                detailSections.append(contentsOf: dotSegments.dropFirst())
            }

            if let updated = headline, updated.contains("\n") {
                let normalized = updated.replacingOccurrences(of: "\r\n", with: "\n")
                let lines = normalized.components(separatedBy: "\n")
                var diagnosticStartIdx: Int? = nil
                if lines.count > 1 {
                    for idx in 1..<lines.count {
                        let trimmedLine = lines[idx].trimmingCharacters(in: .whitespacesAndNewlines)
                        if !trimmedLine.isEmpty && Self.isDiagnosticBoundaryLine(trimmedLine) {
                            diagnosticStartIdx = idx
                            break
                        }
                    }
                }
                if let splitIdx = diagnosticStartIdx {
                    let headPart = lines[0..<splitIdx].joined(separator: "\n").trimmingCharacters(in: .whitespacesAndNewlines)
                    let tailPart = lines[splitIdx...].joined(separator: "\n").trimmingCharacters(in: .whitespacesAndNewlines)
                    if !headPart.isEmpty && !tailPart.isEmpty {
                        headline = headPart
                        detailSections.insert(tailPart, at: 0)
                    }
                } else {
                    let nonEmptyLines = lines
                        .map { $0.trimmingCharacters(in: .whitespacesAndNewlines) }
                        .filter { !$0.isEmpty }
                    if nonEmptyLines.count >= 3 || (nonEmptyLines.count >= 2 && updated.count > 160) {
                        headline = nonEmptyLines.first
                        let rest = lines
                            .drop(while: { $0.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty })
                            .dropFirst()
                            .joined(separator: "\n")
                            .trimmingCharacters(in: .whitespacesAndNewlines)
                        if !rest.isEmpty {
                            detailSections.insert(rest, at: 0)
                        }
                    }
                }
            }
        }

        if let rawDetail, rawDetail != headline {
            let alreadyPresent = detailSections.contains { $0 == rawDetail || $0.contains(rawDetail) }
            if !alreadyPresent {
                detailSections.append(rawDetail)
            }
        }

        var seenDetails: Set<String> = []
        let dedupedDetails = detailSections
            .map { $0.trimmingCharacters(in: .whitespacesAndNewlines) }
            .filter { !$0.isEmpty && $0 != headline && seenDetails.insert($0).inserted }
        let mergedDetail: String? = dedupedDetails.isEmpty ? nil : dedupedDetails.joined(separator: "\n\n")

        let resolvedCode = explicitCode
            ?? Self.extractConciseStatusCode(from: headline)
            ?? Self.extractConciseStatusCode(from: mergedDetail)

        var shortReason: String? = nil
        if let headline, Self.isGenericErrorHeadline(headline), let mergedDetail {
            let candidateLine = mergedDetail
                .replacingOccurrences(of: "\r\n", with: "\n")
                .components(separatedBy: "\n")
                .map { $0.trimmingCharacters(in: .whitespacesAndNewlines) }
                .first(where: { !$0.isEmpty && !Self.isPureNoiseDiagnosticLine($0) })
            if let candidateLine,
               let cleaned = Self.cleanHumanReadableErrorReason(candidateLine),
               cleaned.caseInsensitiveCompare(headline) != .orderedSame {
                shortReason = cleaned
            }
        }

        let trimmedCid = cascadeId.trimmingCharacters(in: .whitespacesAndNewlines)
        let errorId = trimmedCid.isEmpty ? nil : "\(trimmedCid)-\(stepIndex)"

        return ErrorMessagePresentation(
            headline: headline,
            shortReason: shortReason,
            detail: mergedDetail,
            errorCode: resolvedCode,
            errorId: errorId
        )
    }

    public func formatErrorDebugInfo() -> String {
        let presentation = resolveErrorPresentation()
        var lines: [String] = []
        if !cascadeId.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
            lines.append("Trajectory ID: \(cascadeId)")
            lines.append("Error ID: \(cascadeId)-\(stepIndex)")
        }
        if let code = presentation.errorCode {
            lines.append("Error Code: \(code)")
        }
        if let primary = presentation.headline {
            lines.append("Message: \(primary)")
        }
        if let detail = presentation.detail, detail != presentation.headline {
            lines.append("")
            lines.append(detail)
        }
        return lines.joined(separator: "\n").trimmingCharacters(in: .whitespacesAndNewlines)
    }

    private static func firstRegexCapture(
        pattern: String,
        in text: String,
        caseInsensitive: Bool = false
    ) -> String? {
        let options: NSRegularExpression.Options = caseInsensitive ? [.caseInsensitive] : []
        guard let regex = try? NSRegularExpression(pattern: pattern, options: options) else { return nil }
        let nsText = text as NSString
        let range = NSRange(location: 0, length: nsText.length)
        guard let match = regex.firstMatch(in: text, options: [], range: range),
              match.numberOfRanges > 1 else {
            return nil
        }
        let captureRange = match.range(at: 1)
        guard captureRange.location != NSNotFound else { return nil }
        return nsText.substring(with: captureRange)
    }

    private static func regexMatches(
        pattern: String,
        in text: String,
        caseInsensitive: Bool = false
    ) -> Bool {
        let options: NSRegularExpression.Options = caseInsensitive ? [.caseInsensitive] : []
        guard let regex = try? NSRegularExpression(pattern: pattern, options: options) else { return false }
        let nsText = text as NSString
        let range = NSRange(location: 0, length: nsText.length)
        return regex.firstMatch(in: text, options: [], range: range) != nil
    }

    private static func isDiagnosticErrorChunk(_ chunk: String) -> Bool {
        let trimmed = chunk.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmed.isEmpty else { return false }
        if trimmed.contains("\n") { return true }
        return isDiagnosticBoundaryLine(trimmed)
            || regexMatches(pattern: #"^[A-Z][A-Z0-9_]{2,}(?:\s*\([^)]*\))?:\s*(.+)$"#, in: trimmed)
            || regexMatches(pattern: #"\(\s*code\s+([45]\d{2})\s*\)"#, in: trimmed, caseInsensitive: true)
    }

    private static func isDiagnosticBoundaryLine(_ trimmedLine: String) -> Bool {
        let lower = trimmedLine.lowercased()
        return lower.hasPrefix("sherlog:")
            || lower.hasPrefix("traceid:")
            || lower.hasPrefix("trace id:")
            || lower.hasPrefix("headers:")
            || lower.hasPrefix("rpc error:")
            || lower.hasPrefix("stack trace:")
            || lower.hasPrefix("stacktrace:")
            || lower.hasPrefix("traceback")
            || lower.hasPrefix("caused by:")
            || lower.hasPrefix("request id:")
            || lower.hasPrefix("{")
            || regexMatches(pattern: #"\bHTTP\s+([45]\d{2})\b"#, in: trimmedLine, caseInsensitive: true)
    }

    private static func isPureNoiseDiagnosticLine(_ trimmedLine: String) -> Bool {
        let lower = trimmedLine.lowercased()
        if lower.hasPrefix("sherlog:")
            || lower.hasPrefix("traceid:")
            || lower.hasPrefix("trace id:")
            || lower.hasPrefix("headers:")
            || lower.hasPrefix("stack trace:")
            || lower.hasPrefix("stacktrace:")
            || lower.hasPrefix("traceback")
            || lower.hasPrefix("request id:")
            || lower.hasPrefix("{")
            || lower.hasPrefix("[")
            || regexMatches(pattern: #"^HTTP\s+\d{3}(?:\s+[A-Za-z][A-Za-z\s-]{1,32})?$"#, in: trimmedLine, caseInsensitive: true) {
            return true
        }
        if lower.hasPrefix("rpc error:"),
           !regexMatches(pattern: #"\bdesc\s*=\s*(.+)$"#, in: trimmedLine, caseInsensitive: true) {
            return true
        }
        return false
    }

    private static func isGenericErrorHeadline(_ headline: String) -> Bool {
        let normalized = headline
            .trimmingCharacters(in: .whitespacesAndNewlines)
            .trimmingCharacters(in: CharacterSet(charactersIn: ".!。！"))
            .lowercased()
        return normalized == "agent execution terminated due to error"
            || normalized.hasPrefix("agent execution terminated")
            || normalized == "an error occurred"
            || normalized == "an unknown error occurred"
            || normalized == "unknown error"
            || normalized == "error"
            || normalized == "internal error"
            || normalized == "execution failed"
            || normalized == "request failed"
            || normalized == "turn failed"
    }

    private static func cleanHumanReadableErrorReason(_ line: String) -> String? {
        var cleaned = line.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !cleaned.isEmpty else { return nil }
        if cleaned.lowercased().hasPrefix("rpc error:") {
            cleaned = firstRegexCapture(pattern: #"\bdesc\s*=\s*(.+)$"#, in: cleaned, caseInsensitive: true)?
                .trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
        } else {
            if let strippedGrpc = firstRegexCapture(
                pattern: #"^[A-Z][A-Z0-9_]{2,}(?:\s*\([^)]*\))?:\s*(.+)$"#,
                in: cleaned
            )?.trimmingCharacters(in: .whitespacesAndNewlines), !strippedGrpc.isEmpty {
                cleaned = strippedGrpc
            }
            if let strippedHttp = firstRegexCapture(
                pattern: #"^HTTP\s+\d{3}[^:]*:\s*(.+)$"#,
                in: cleaned,
                caseInsensitive: true
            )?.trimmingCharacters(in: .whitespacesAndNewlines), !strippedHttp.isEmpty {
                cleaned = strippedHttp
            }
        }
        guard !cleaned.isEmpty, !isPureNoiseDiagnosticLine(cleaned) else { return nil }
        return cleaned
    }

    private static func extractConciseStatusCode(from text: String?) -> String? {
        guard let text, !text.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty else { return nil }
        if let httpCode = firstRegexCapture(pattern: #"\bHTTP\s+([45]\d{2})\b"#, in: text, caseInsensitive: true) {
            return "HTTP \(httpCode)"
        }
        if let parenCode = firstRegexCapture(pattern: #"\(\s*code\s+([45]\d{2})\s*\)"#, in: text, caseInsensitive: true) {
            return "HTTP \(parenCode)"
        }
        if let keyCode = firstRegexCapture(pattern: #"\bcode\s*=\s*([45]\d{2})\b"#, in: text, caseInsensitive: true) {
            return "HTTP \(keyCode)"
        }
        return nil
    }

    /// Self-heals legacy disk-cached steps that were mis-decoded before field 133 / binary string
    /// validation hardened `ProtobufStepCodec` — covering both:
    /// 1. Empty synthetic placeholder cards (`mcp · call` / `mcp · tool` with `{}` args and no
    ///    result/plugin, generated when pre-hardening field 133 or empty JSON `mcp` objects fell back to defaults).
    /// 2. Raw UTF-8 wire bytes dumped into `mcpToolCall.toolName` / `serverName` (e.g. `execute_url` / `github.com`).
    public func sanitizingLegacyCorruptedMcpStep() -> CascadeStep {
        guard let mcp = mcpToolCall else { return self }
        if !isWaitingForUser,
           requestedInteraction == nil,
           Self.isSyntheticPlaceholderMcp(mcp) {
            var healed = self
            healed.mcpToolCall = nil
            if healed.type == .mcpToolCall {
                healed.type = .unspecified
            }
            return healed
        }
        let corrupted = Self.hasBinaryWireControlChars(mcp.toolName) || Self.hasBinaryWireControlChars(mcp.serverName)
        guard corrupted else { return self }
        let tokens = Self.extractCleanTokensFromCorruptedWireText(toolName: mcp.toolName, serverName: mcp.serverName)
        var healed = self
        healed.mcpToolCall = nil
        if let browserIdx = tokens.firstIndex(where: { Self.isBrowserActionToken($0) }) {
            let action = tokens[browserIdx]
            let target = tokens.dropFirst(browserIdx + 1).first(where: { !Self.isBrowserActionToken($0) })
            let summary = String([action, target].compactMap { $0 }.joined(separator: " · ").prefix(240))
            healed.type = .browserSubagent
            if healed.plannerResponse == nil {
                healed.plannerResponse = PlannerResponsePayload(response: summary)
            }
            healed.rawTypeName = nil
            healed.fallbackSummary = nil
            return healed
        }
        let fallbackJoined = String(tokens.prefix(3).joined(separator: " · ").prefix(240))
        if healed.type == .mcpToolCall {
            healed.type = .unspecified
        }
        if healed.rawTypeName == nil {
            healed.rawTypeName = "STEP_TYPE_133"
        }
        if healed.fallbackSummary == nil && !fallbackJoined.isEmpty {
            healed.fallbackSummary = fallbackJoined
        }
        return healed
    }

    private static func isSyntheticPlaceholderMcp(_ mcp: McpToolCallPayload) -> Bool {
        let server = mcp.serverName.trimmingCharacters(in: .whitespacesAndNewlines).lowercased()
        let tool = mcp.toolName.trimmingCharacters(in: .whitespacesAndNewlines).lowercased()
        let args = mcp.argumentsPreview.trimmingCharacters(in: .whitespacesAndNewlines)
        let result = (mcp.resultPreview ?? "").trimmingCharacters(in: .whitespacesAndNewlines)
        let plugin = (mcp.pluginName ?? "").trimmingCharacters(in: .whitespacesAndNewlines)
        let placeholderServer = server.isEmpty || server == "mcp"
        let placeholderTool = tool.isEmpty || tool == "call" || tool == "tool"
        let emptyPayload = (args.isEmpty || args == "{}") && result.isEmpty && plugin.isEmpty
        return placeholderServer && placeholderTool && emptyPayload
    }

    private static func hasBinaryWireControlChars(_ text: String) -> Bool {
        for scalar in text.unicodeScalars {
            let v = scalar.value
            if v < 0x20 || v == 0x7F || v == 0xFFFD { return true }
        }
        return false
    }

    private static func isBrowserActionToken(_ token: String) -> Bool {
        let lower = token.trimmingCharacters(in: .whitespacesAndNewlines).lowercased()
        guard !lower.isEmpty else { return false }
        return lower == "execute_url"
            || lower == "open_browser_url"
            || lower == "browser_action"
            || lower == "execute_browser_javascript"
            || lower == "capture_browser_screenshot"
            || lower == "click_browser_pixel"
            || lower == "open_browser_setup"
            || lower == "confirm_browser_setup"
            || lower == "download_url"
            || lower == "browser_upload"
            || lower == "read_url_content"
            || lower == "fetch_url"
            || lower == "navigate"
            || lower.hasPrefix("browser_")
    }

    private static func extractProtoReadableStrings(_ data: Data, depth: Int = 3) -> [String] {
        guard !data.isEmpty, data.count <= 65_536 else { return [] }
        var offset = 0
        var found: [(Int, String)] = []
        func readVarint() -> UInt64? {
            var result: UInt64 = 0
            var shift: UInt64 = 0
            while offset < data.count {
                let byte = data[data.startIndex + offset]
                offset += 1
                result |= UInt64(byte & 0x7F) << shift
                if (byte & 0x80) == 0 { return result }
                shift += 7
                if shift >= 64 { return nil }
            }
            return nil
        }
        while offset < data.count {
            guard let tag = readVarint() else { return [] }
            let fieldNumber = Int(tag >> 3)
            let wireType = Int(tag & 0x07)
            guard fieldNumber > 0 && fieldNumber <= 536_870_911 else { return [] }
            switch wireType {
            case 0:
                guard readVarint() != nil else { return [] }
            case 1:
                guard offset + 8 <= data.count else { return [] }
                offset += 8
            case 2:
                guard let lenRaw = readVarint() else { return [] }
                let len = Int(lenRaw)
                guard len >= 0, offset + len <= data.count else { return [] }
                let slice = data.subdata(in: (data.startIndex + offset)..<(data.startIndex + offset + len))
                offset += len
                if (1...32).contains(fieldNumber), !slice.isEmpty {
                    if let str = String(data: slice, encoding: .utf8)?.trimmingCharacters(in: .whitespacesAndNewlines),
                       str.count >= 2,
                       !hasBinaryWireControlChars(str) {
                        found.append((fieldNumber, str))
                    } else if depth > 0 {
                        for sub in extractProtoReadableStrings(slice, depth: depth - 1) {
                            found.append((fieldNumber, sub))
                        }
                    }
                }
            case 5:
                guard offset + 4 <= data.count else { return [] }
                offset += 4
            default:
                return []
            }
        }
        var seen: Set<String> = []
        return found.sorted { $0.0 < $1.0 }.map(\.1).filter { seen.insert($0).inserted }
    }

    private static func extractCleanTokensFromCorruptedWireText(toolName: String, serverName: String) -> [String] {
        let protoTokens = extractProtoReadableStrings(Data(toolName.utf8), depth: 3)
        if !protoTokens.isEmpty { return protoTokens }
        var combined = ""
        if !serverName.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty,
           serverName.caseInsensitiveCompare("mcp") != .orderedSame {
            combined += serverName + "\n"
        }
        combined += toolName
        var fallback: [String] = []
        var current = ""
        func flush() {
            let trimmed = current.trimmingCharacters(in: .whitespacesAndNewlines)
            if trimmed.count >= 2 { fallback.append(trimmed) }
            current = ""
        }
        for scalar in combined.unicodeScalars {
            let v = scalar.value
            if v < 0x20 || v == 0x7F || v == 0xFFFD {
                flush()
            } else {
                current.unicodeScalars.append(scalar)
            }
        }
        flush()
        var seen: Set<String> = []
        return fallback.filter { seen.insert($0).inserted }
    }

    public static func isGenericRawTypeName(_ rawTypeName: String?) -> Bool {
        let upper = (rawTypeName ?? "").trimmingCharacters(in: .whitespacesAndNewlines).uppercased()
        return upper == "CORTEX_STEP_TYPE_GENERIC"
            || upper == "GENERIC"
            || upper == "CORTEX_STEP_TYPE_GENERIC_TOOL"
            || upper == "GENERIC_TOOL"
    }

    public static func isInternalHousekeepingRawTypeName(_ rawTypeName: String?) -> Bool {
        let upper = (rawTypeName ?? "").trimmingCharacters(in: .whitespacesAndNewlines).uppercased()
        guard !upper.isEmpty else { return false }
        return upper.contains("CHECKPOINT")
            || upper.contains("EPHEMERAL_MESSAGE")
            || upper.contains("SYSTEM_MESSAGE")
            || upper.contains("SYSTEM_PROMPT")
            || upper.contains("INTERNAL_MESSAGE")
            || upper.contains("CONVERSATION_HISTORY")
            || upper.contains("CODE_ACKNOWLEDGEMENT")
            || upper.contains("COMMAND_STATUS")
            || upper.contains("KNOWLEDGE_ARTIFACTS")
            || upper.contains("METADATA")
            || upper.contains("UPDATE_FOCUS")
            || upper.contains("UPDATE_STEPS")
    }

    public static func isInternalSystemMessageEnvelope(_ summary: String?) -> Bool {
        let trimmed = (summary ?? "").trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmed.isEmpty else { return false }
        let lower = trimmed.lowercased()
        return lower.hasPrefix("[message]")
            && (lower.contains("sender=system") || lower.contains("priority=message_priority_"))
    }

    /// Canonicalizes a trajectory step list by deduplicating by `stepIndex` (preserving valid
    /// timestamps when a newer update omits `createdAt`) and sorting strictly ascending by `stepIndex`.
    public static func canonicalizeSteps(_ steps: [CascadeStep]) -> [CascadeStep] {
        guard steps.count > 1 else { return steps }
        var alreadyCanonical = true
        for i in 1..<steps.count {
            if steps[i].stepIndex <= steps[i - 1].stepIndex {
                alreadyCanonical = false
                break
            }
        }
        if alreadyCanonical { return steps }
        var byIndex: [Int: CascadeStep] = [:]
        byIndex.reserveCapacity(steps.count)
        for step in steps {
            if var copy = Optional(step),
               copy.createdAt.timeIntervalSince1970 <= 1.0,
               let prev = byIndex[step.stepIndex],
               prev.createdAt.timeIntervalSince1970 > 1.0 {
                copy.createdAt = prev.createdAt
                byIndex[step.stepIndex] = copy
            } else {
                byIndex[step.stepIndex] = step
            }
        }
        return byIndex.values.sorted { $0.stepIndex < $1.stepIndex }
    }

    /// An update may leave out the time of a step that had one. Usually every step has its time, and then this is
    /// `merged` itself: a streamed answer comes through here many times a second.
    public static func keepingKnownTimes(of existing: [CascadeStep], in merged: [CascadeStep]) -> [CascadeStep] {
        guard !existing.isEmpty, merged.contains(where: { !$0.hasKnownTime }) else { return merged }
        let known = Dictionary(
            existing.map { ($0.stepIndex, $0) }, uniquingKeysWith: { _, latest in latest }
        ).filter(\.value.hasKnownTime)
        return merged.map { step in
            guard !step.hasKnownTime, let before = known[step.stepIndex] else { return step }
            var copy = step
            copy.createdAt = before.createdAt
            return copy
        }
    }

    private var hasKnownTime: Bool { createdAt.timeIntervalSince1970 > 1.0 }

    /// Detects corrupted or mis-indexed cached trajectories (duplicate/non-ascending `stepIndex`
    /// or >5-minute backward timestamp regression across major user/assistant turns) so the sync
    /// layer automatically self-heals with a clean full fetch instead of trusting stale disk cache.
    public static func hasSuspiciousStepOrdering(in steps: [CascadeStep]) -> Bool {
        guard steps.count > 1 else { return false }
        for i in 1..<steps.count {
            if steps[i].stepIndex <= steps[i - 1].stepIndex {
                return true
            }
        }
        var maxSeenTurnTs: TimeInterval = 0
        for step in steps {
            let ts = step.createdAt.timeIntervalSince1970
            guard ts > 1_000_000_000 else { continue }
            let isMajorTurnStep = step.type == .userInput
                || ((step.type == .plannerResponse || step.type == .notifyUser)
                    && !(step.plannerResponse?.response ?? "").trimmingCharacters(in: .whitespacesAndNewlines).isEmpty)
            guard isMajorTurnStep else { continue }
            if maxSeenTurnTs > 0 && ts + 300.0 < maxSeenTurnTs {
                return true
            }
            if ts > maxSeenTurnTs {
                maxSeenTurnTs = ts
            }
        }
        return false
    }

    /// Returns the 0-based array index of the earliest non-outbox step that is still in a
    /// non-terminal state (`.inProgress`, `.pending`, `.waiting`, or `.blocked`), or `nil` if all
    /// steps have settled. Incremental delta sync backtracks to this index so async/background
    /// steps that finish after newer steps are appended never stay stuck at `.inProgress`.
    public static func earliestNonTerminalStepIndex(in steps: [CascadeStep]) -> Int? {
        steps.firstIndex(where: { step in
            !step.isQueuedInOutbox && (
                step.status == .inProgress
                    || step.status == .pending
                    || step.status == .waiting
                    || step.status == .blocked
            )
        })
    }

    /// Returns the **server absolute `stepIndex`** of the earliest non-outbox non-terminal step,
    /// or `nil` when all steps are settled. Safe to pass directly to server RPC page bounds
    /// even when `steps` is a tail slice starting at `stepIndex > 0` or has disjoint intervals.
    public static func earliestNonTerminalServerStepIndex(in steps: [CascadeStep]) -> Int? {
        steps.first(where: { step in
            !step.isQueuedInOutbox && (
                step.status == .inProgress
                    || step.status == .pending
                    || step.status == .waiting
                    || step.status == .blocked
            )
        })?.stepIndex
    }

    public struct StepInterval: Equatable, Hashable, Sendable {
        public let startIndex: Int
        public let endIndexExclusive: Int
        public var count: Int { max(0, endIndexExclusive - startIndex) }

        public init(startIndex: Int, endIndexExclusive: Int) {
            self.startIndex = startIndex
            self.endIndexExclusive = endIndexExclusive
        }

        public func contains(_ stepIndex: Int) -> Bool {
            stepIndex >= startIndex && stepIndex < endIndexExclusive
        }
    }

    public static func coveredStepIntervals(in steps: [CascadeStep]) -> [StepInterval] {
        let indices = Array(Set(steps.lazy.filter { !$0.isQueuedInOutbox && $0.stepIndex >= 0 }.map(\.stepIndex))).sorted()
        guard let first = indices.first else { return [] }
        var out: [StepInterval] = []
        var start = first
        var prev = first
        for cur in indices.dropFirst() {
            if cur == prev + 1 {
                prev = cur
            } else {
                out.append(StepInterval(startIndex: start, endIndexExclusive: prev + 1))
                start = cur
                prev = cur
            }
        }
        out.append(StepInterval(startIndex: start, endIndexExclusive: prev + 1))
        return out
    }

    public static func missingStepIntervals(in steps: [CascadeStep], totalStepCount: Int) -> [StepInterval] {
        guard totalStepCount > 0 else { return [] }
        let covered = coveredStepIntervals(in: steps)
        guard !covered.isEmpty else { return [StepInterval(startIndex: 0, endIndexExclusive: totalStepCount)] }
        var gaps: [StepInterval] = []
        var cursor = 0
        for interval in covered {
            if interval.startIndex >= totalStepCount { break }
            let clampedStart = max(0, interval.startIndex)
            let clampedEnd = min(totalStepCount, interval.endIndexExclusive)
            if clampedStart > cursor {
                gaps.append(StepInterval(startIndex: cursor, endIndexExclusive: clampedStart))
            }
            if clampedEnd > cursor {
                cursor = clampedEnd
            }
        }
        if cursor < totalStepCount {
            gaps.append(StepInterval(startIndex: cursor, endIndexExclusive: totalStepCount))
        }
        return gaps
    }

    public static func isStepRangeCovered(in steps: [CascadeStep], startIndex: Int, endIndexExclusive: Int) -> Bool {
        guard endIndexExclusive > startIndex else { return true }
        let safeStart = max(0, startIndex)
        return coveredStepIntervals(in: steps).contains { $0.startIndex <= safeStart && $0.endIndexExclusive >= endIndexExclusive }
    }

    public static func nextMissingRangeBefore(in steps: [CascadeStep], beforeStepIndex: Int, pageSize: Int) -> StepInterval? {
        guard beforeStepIndex > 0 else { return nil }
        let boundedSize = max(1, pageSize)
        let windowStart = max(0, beforeStepIndex - boundedSize)
        guard let highestGap = missingStepIntervals(in: steps, totalStepCount: beforeStepIndex)
            .last(where: { $0.endIndexExclusive > windowStart }) else {
            return nil
        }
        let endExclusive = min(highestGap.endIndexExclusive, beforeStepIndex)
        let start = max(windowStart, highestGap.startIndex)
        guard endExclusive > start else { return nil }
        return StepInterval(startIndex: start, endIndexExclusive: endExclusive)
    }

    /// Returns `true` when `steps` contains at least 2 steps with strictly consecutive server
    /// indices `base, base + 1, ..., base + count - 1` (`base >= 0`), whether starting at step 0
    /// or a server-hydrated tail slice (`base > 0`).
    public static func hasContiguousStepRange(in steps: [CascadeStep]) -> Bool {
        guard steps.count >= 2,
              let firstIdx = steps.first?.stepIndex,
              let lastIdx = steps.last?.stepIndex,
              firstIdx >= 0,
              lastIdx == firstIdx + steps.count - 1 else {
            return false
        }
        for i in 1..<steps.count {
            if steps[i].stepIndex != firstIdx + i {
                return false
            }
        }
        return true
    }

    /// Returns the highest server step count covered by `steps` (`max(count, last.stepIndex + 1)`),
    /// so tail-cached slices (`790..837`) accurately compare against `summary.stepCount` (`838`).
    public static func coveredStepExtent(in steps: [CascadeStep]) -> Int {
        guard let lastIdx = steps.last?.stepIndex else { return 0 }
        return lastIdx >= 0 ? max(steps.count, lastIdx + 1) : steps.count
    }

    /// Returns `true` when `steps` is a healthy server-hydrated contiguous tail slice
    /// (`first.stepIndex > 0`, `count >= 2`, renderable chat content, not an optimistic-only
    /// `USER_INPUT` stub). Used to distinguish on-demand earlier history from incomplete stubs.
    public static func isHydratedTailSlice(in steps: [CascadeStep]) -> Bool {
        guard hasContiguousStepRange(in: steps),
              (steps.first?.stepIndex ?? 0) > 0,
              !steps.allSatisfy({ $0.type == .userInput }) else {
            return false
        }
        return steps.contains(where: \.hasRenderableChatContent)
    }

    /// Returns the genuinely active trailing step in the latest turn, if any.
    /// Buried historical steps that retained `.inProgress`/`.pending` after subsequent tool calls or
    /// completed assistant replies are ignored so stale server step statuses never hijack UI state.
    public static func activeTrailingStep(in steps: [CascadeStep]) -> CascadeStep? {
        guard !steps.isEmpty else { return nil }
        return steps.withUnsafeBufferPointer { buf -> CascadeStep? in
            let count = buf.count
            var turnStart = 0
            var i = count - 1
            while i >= 0 {
                if buf[i].type == .userInput {
                    turnStart = i + 1
                    break
                }
                i -= 1
            }
            guard turnStart < count else { return nil }
            var lastMeaningfulIdx = count - 1
            while lastMeaningfulIdx >= turnStart && buf[lastMeaningfulIdx].isInternalHousekeepingStep {
                lastMeaningfulIdx -= 1
            }
            guard lastMeaningfulIdx >= turnStart else { return nil }
            if buf[lastMeaningfulIdx].isErrorMessageStep
                || buf[lastMeaningfulIdx].status == .cancelled {
                return nil
            }
            if (buf[lastMeaningfulIdx].type == .plannerResponse || buf[lastMeaningfulIdx].type == .notifyUser),
               buf[lastMeaningfulIdx].status == .done,
               !(buf[lastMeaningfulIdx].plannerResponse?.response ?? "").trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
                return nil
            }
            func isStepActive(at idx: Int) -> Bool {
                buf[idx].status == .inProgress || (buf[idx].status == .pending && !buf[idx].isQueuedInOutbox)
            }
            if isStepActive(at: lastMeaningfulIdx) {
                return buf[lastMeaningfulIdx]
            }
            let isTrailingEvidence = (buf[lastMeaningfulIdx].type.isGroupableEvidenceStep || buf[lastMeaningfulIdx].isGenericToolStep)
                && !buf[lastMeaningfulIdx].isWaitingForUser
                && buf[lastMeaningfulIdx].requestedInteraction == nil
            guard isTrailingEvidence else { return nil }
            var cursor = lastMeaningfulIdx - 1
            while cursor >= turnStart {
                if buf[cursor].isInternalHousekeepingStep {
                    cursor -= 1
                    continue
                }
                let sameEvidenceBlock = (buf[cursor].type.isGroupableEvidenceStep || buf[cursor].isGenericToolStep)
                    && !buf[cursor].isWaitingForUser
                    && buf[cursor].requestedInteraction == nil
                if !sameEvidenceBlock { break }
                if isStepActive(at: cursor) { return buf[cursor] }
                cursor -= 1
            }
            return nil
        }
    }

    public static func hasActiveTrailingStep(in steps: [CascadeStep]) -> Bool {
        activeTrailingStep(in: steps) != nil
    }

    public static func hasTrailingActiveStep(in steps: [CascadeStep]) -> Bool {
        hasActiveTrailingStep(in: steps)
    }

    /// Returns `true` when `steps` has an active trailing step that is not obviously stale
    /// compared to `now` (default threshold 120s). Prevents a 90-minute-old zombie step from
    /// flipping an already-settled idle summary back into `Running`.
    public static func hasFreshActiveTrailingStep(
        in steps: [CascadeStep],
        now: Date = Date(),
        maxStaleAgeSeconds: TimeInterval = 120.0
    ) -> Bool {
        guard let active = activeTrailingStep(in: steps) else { return false }
        let ts = active.createdAt.timeIntervalSince1970
        guard ts > 1_000_000_000 else { return true }
        return now.timeIntervalSince(active.createdAt) <= maxStaleAgeSeconds
    }

    /// Detects Antigravity UI-control tools (`update_focus`, `update_steps`) whose raw payloads
    /// drive live status/checklist state in Antigravity Web and must never render as chat cards
    /// or noise rows (including legacy disk-cached steps).
    public static func isInternalUiControlToolSummary(_ summary: String?) -> Bool {
        let trimmed = (summary ?? "").trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmed.isEmpty else { return false }
        let lower = trimmed.lowercased()
        if lower == "update_focus" || lower == "update_steps"
            || lower.hasPrefix("update_focus · ") || lower.hasPrefix("update_steps · ") {
            return true
        }
        if lower.hasPrefix("focus · ") { return true }
        if lower.hasPrefix("steps · [") && (lower.contains("\"status\"") || lower.contains("\"title\"")) {
            return true
        }
        if lower.hasPrefix("[{") && lower.contains("\"status\"") && lower.contains("\"title\"") {
            return true
        }
        return false
    }

    private static let boilerplateToolArgKeys: Set<String> = [
        "waitmsbeforeasync",
        "toolsummary",
        "bypasssandbox",
        "isdaemon",
        "notificationtimeoutseconds",
        "commandline",
        "cwd",
        "startline",
        "endline",
        "byteoffset",
        "overwrite",
        "append",
        "exacttiming",
        "maxiterations",
        "timercondition",
        "durationseconds",
        "path",
        "content",
        "target",
        "replacement",
        "edits",
        "model",
        "workspace",
        "typename",
        "taskid",
        "recipient",
        "conversationids",
        "action"
    ]

    private static let commandArgKeys: Set<String> = [
        "waitmsbeforeasync",
        "commandline",
        "bypasssandbox",
        "isdaemon",
        "notificationtimeoutseconds",
        "toolsummary"
    ]

    private static let fileArgKeys: Set<String> = [
        "path",
        "startline",
        "endline",
        "byteoffset",
        "overwrite",
        "append",
        "target",
        "replacement",
        "edits"
    ]

    private static func looksLikeRawJSONPayload(_ text: String) -> Bool {
        let trimmed = text.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmed.isEmpty else { return false }
        if trimmed.hasPrefix("{\"") || trimmed.hasPrefix("[{") {
            return true
        }
        if trimmed.hasPrefix("{") && trimmed.contains("\":") {
            return true
        }
        if trimmed.hasPrefix("[") && trimmed.contains("{\"") {
            return true
        }
        if (trimmed.hasPrefix("{") && trimmed.hasSuffix("}"))
            || (trimmed.hasPrefix("[") && trimmed.hasSuffix("]")) {
            if let data = trimmed.data(using: .utf8),
               let obj = try? JSONSerialization.jsonObject(with: data),
               obj is [String: Any] || obj is [Any] {
                return true
            }
        }
        return false
    }

    public static func sanitizeToolFallbackSummary(_ rawSummary: String?) -> String? {
        let trimmed = (rawSummary ?? "").trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmed.isEmpty else { return nil }
        var withoutTimestamp = trimmed
        if let range = withoutTimestamp.range(of: " · Created At:") {
            withoutTimestamp = String(withoutTimestamp[..<range.lowerBound])
        }
        if let range = withoutTimestamp.range(of: "\nCreated At:") {
            withoutTimestamp = String(withoutTimestamp[..<range.lowerBound])
        }
        withoutTimestamp = withoutTimestamp.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !withoutTimestamp.isEmpty else { return nil }
        if looksLikeRawJSONPayload(withoutTimestamp) {
            return nil
        }
        let lowerHead = withoutTimestamp.lowercased()
        if lowerHead.hasPrefix("created at:")
            && (lowerHead.contains("completed at:") || lowerHead.hasSuffix("ok")) {
            return nil
        }
        let parts = withoutTimestamp
            .components(separatedBy: " · ")
            .map { $0.trimmingCharacters(in: .whitespacesAndNewlines) }
            .filter { !$0.isEmpty }
        if parts.count >= 2 {
            let allBoilerplate = parts.allSatisfy { token in
                let lt = token.lowercased()
                return boilerplateToolArgKeys.contains(lt)
                    || lt == "true"
                    || lt == "false"
                    || token.allSatisfy(\.isNumber)
            }
            if allBoilerplate {
                let lowerParts = parts.map { $0.lowercased() }
                if lowerParts.contains(where: { commandArgKeys.contains($0) }) {
                    return "Ran command"
                }
                if lowerParts.contains(where: { fileArgKeys.contains($0) }) {
                    return "File operation"
                }
                return nil
            }
        }
        return withoutTimestamp
    }

    /// Returns the terminal status (`.error`, `.cancelled`, or `.done`) of the latest turn
    /// (steps after the last `.userInput`), ignoring trailing internal housekeeping steps.
    /// A trailing `ERROR_MESSAGE`, `CANCELLED`, or completed assistant reply terminates execution
    /// even if an earlier buried step (such as a `TASK_BOUNDARY`, thinking step, or pre-restart
    /// tool step) still carries `.inProgress`.
    public static func latestTurnTerminalStatus(in steps: [CascadeStep]) -> CortexStepStatus? {
        guard !steps.isEmpty else { return nil }
        return steps.withUnsafeBufferPointer { buf -> CortexStepStatus? in
            let count = buf.count
            var turnStart = 0
            var i = count - 1
            while i >= 0 {
                if buf[i].type == .userInput {
                    turnStart = i + 1
                    break
                }
                i -= 1
            }
            guard turnStart < count else { return nil }
            var lastMeaningfulIdx = count - 1
            while lastMeaningfulIdx >= turnStart && buf[lastMeaningfulIdx].isInternalHousekeepingStep {
                lastMeaningfulIdx -= 1
            }
            guard lastMeaningfulIdx >= turnStart else { return nil }
            if buf[lastMeaningfulIdx].isErrorMessageStep {
                return .error
            }
            if buf[lastMeaningfulIdx].status == .cancelled {
                return .cancelled
            }
            var j = lastMeaningfulIdx
            while j >= turnStart {
                if !buf[j].isInternalHousekeepingStep,
                   (buf[j].status == .waiting || buf[j].status == .blocked) {
                    return nil
                }
                j -= 1
            }
            if (buf[lastMeaningfulIdx].type == .plannerResponse || buf[lastMeaningfulIdx].type == .notifyUser),
               buf[lastMeaningfulIdx].status == .done,
               !(buf[lastMeaningfulIdx].plannerResponse?.response ?? "").trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
                return .done
            }
            return nil
        }
    }

    public static func hasTerminalTurnOutcome(in steps: [CascadeStep]) -> Bool {
        latestTurnTerminalStatus(in: steps) != nil
    }

    /// Returns `true` when the latest turn in `steps` ends on a completed non-waiting
    /// tool/evidence step (or a thinking-only prelude without assistant response text), with
    /// no terminal reply/error/cancellation and no pending waiting approval/question.
    /// Used to absorb brief transient `running -> idle` summary blips between consecutive tool calls.
    public static func endsOnCompletedMidTurnEvidenceStep(in steps: [CascadeStep]) -> Bool {
        guard !steps.isEmpty, latestTurnTerminalStatus(in: steps) == nil else { return false }
        return steps.withUnsafeBufferPointer { buf -> Bool in
            let count = buf.count
            var turnStart = 0
            var i = count - 1
            while i >= 0 {
                if buf[i].type == .userInput {
                    turnStart = i + 1
                    break
                }
                i -= 1
            }
            guard turnStart < count else { return false }
            var lastMeaningfulIdx = count - 1
            while lastMeaningfulIdx >= turnStart && buf[lastMeaningfulIdx].isInternalHousekeepingStep {
                lastMeaningfulIdx -= 1
            }
            guard lastMeaningfulIdx >= turnStart else { return false }
            var j = lastMeaningfulIdx
            while j >= turnStart {
                let step = buf[j]
                if !step.isInternalHousekeepingStep {
                    if step.isWaitingForUser
                        || step.requestedInteraction != nil
                        || step.status == .waiting
                        || step.status == .blocked {
                        return false
                    }
                }
                j -= 1
            }
            let last = buf[lastMeaningfulIdx]
            if last.isErrorMessageStep || last.status == .cancelled {
                return false
            }
            if last.type == .plannerResponse || last.type == .notifyUser {
                let hasResponseText = !(last.plannerResponse?.response ?? "")
                    .trimmingCharacters(in: .whitespacesAndNewlines)
                    .isEmpty
                if hasResponseText { return false }
                return last.status == .done
            }
            let isToolOrEvidence = last.type.isGroupableEvidenceStep
                || last.isGenericToolStep
                || last.type == .taskBoundary
            return isToolOrEvidence && (last.status == .done || last.status == .error)
        }
    }

    /// Returns `true` when `steps` contains a non-queued `.userInput` step with no subsequent
    /// non-housekeeping step (such as a reply, tool call, error, or cancellation).
    /// Cached trajectories ending on an unanswered user prompt must never skip remote refresh
    /// via the 0-RTT idle cache fast-path and must keep the loading indicator visible while
    /// fetching the missing assistant turn.
    public static func hasUnansweredLatestUserTurn(in steps: [CascadeStep]) -> Bool {
        guard let lastUserIdx = steps.lastIndex(where: { $0.type == .userInput }) else {
            return false
        }
        let lastUser = steps[lastUserIdx]
        if lastUser.isQueuedInOutbox || lastUser.status == .error || lastUser.status == .cancelled {
            return false
        }
        return !steps[(lastUserIdx + 1)...].contains { !$0.isInternalHousekeepingStep }
    }

    /// Returns the step IDs of mid-turn steered (`NEXT_INVOCATION`) user messages that are still
    /// waiting for the agent's next step and should display the transient `Steered · Next step`
    /// badge.
    ///
    /// Once any subsequent non-housekeeping agent/tool/reply step (or normal non-steer user turn)
    /// appears after a steered step, or once the session finishes/stops streaming for an already
    /// server-committed steer (`!isOptimisticLocal`), the badge clears automatically while keeping
    /// `step.deliveryStrategy` intact for internal revert and waiting-gate checks.
    public static func pendingSteerBadgeStepIds(
        in steps: [CascadeStep],
        isSessionStreaming: Bool
    ) -> Set<String> {
        guard !steps.isEmpty else { return [] }
        var pendingIds: Set<String> = []
        for step in steps.reversed() {
            if step.isInternalHousekeepingStep { continue }
            if step.type == .userInput {
                if step.isQueuedInOutbox { continue }
                if step.deliveryStrategy == .nextInvocation {
                    let isFailedOrCancelled = step.status == .error || step.status == .cancelled
                    if !isFailedOrCancelled && (isSessionStreaming || step.isOptimisticLocal) {
                        pendingIds.insert(step.id)
                    }
                    continue
                }
                // Any normal delivered user turn supersedes earlier steers.
                break
            }
            // Any non-housekeeping agent/tool/reply/error step means earlier steers have already
            // reached the next step and been consumed.
            break
        }
        return pendingIds
    }

    /// Returns `true` only when `errorStepIndex` is the latest renderable non-housekeeping step
    /// in `steps` and represents an error step — i.e., this error actually terminated the active
    /// turn. Earlier, superseded, or auto-retried errors (such as `API error (attempt 1)` followed
    /// by a subsequent retry step or newer turn) return `false` so the UI can collapse them into
    /// a subtle single-line gray disclosure row instead of a prominent red error card.
    public static func isTerminalErrorStep(in steps: [CascadeStep], errorStepIndex: Int) -> Bool {
        guard let lastRenderable = steps.last(where: { $0.hasRenderableChatContent }) else { return false }
        return lastRenderable.stepIndex == errorStepIndex
            && (lastRenderable.isErrorMessageStep || lastRenderable.status == .error)
    }

    /// Returns `true` only when `errorStepIndex` is the latest renderable non-housekeeping step
    /// in `steps` and represents an error step.
    public static func canRetryErrorStep(in steps: [CascadeStep], errorStepIndex: Int) -> Bool {
        isTerminalErrorStep(in: steps, errorStepIndex: errorStepIndex)
    }

    /// Resolves the retry prompt for a terminated error turn: re-sends the last user prompt when the
    /// agent failed immediately before producing substantive progress, or sends `"Continue"` otherwise.
    public static func resolveErrorTurnRetryPrompt(in steps: [CascadeStep], errorStepIndex: Int) -> String {
        let searchEnd = steps.lastIndex(where: { $0.stepIndex == errorStepIndex }) ?? steps.count
        let prefix = steps[0..<searchEnd]
        guard let lastUserIdx = prefix.lastIndex(where: { $0.type == .userInput }) else {
            return "Continue"
        }
        let userText = (prefix[lastUserIdx].userInput ?? "").trimmingCharacters(in: .whitespacesAndNewlines)
        guard !userText.isEmpty else { return "Continue" }
        let between = prefix[(lastUserIdx + 1)...]
        let hasSubstantiveProgress = between.contains { step in
            if step.isInternalHousekeepingStep || step.isErrorMessageStep { return false }
            switch step.type {
            case .plannerResponse, .notifyUser:
                return !(step.plannerResponse?.response ?? "").trimmingCharacters(in: .whitespacesAndNewlines).isEmpty
            case .codeAction, .runCommand, .viewFile, .viewContentChunk, .search, .listDirectory,
                 .subagentInvocation, .dynamicWorkflow, .swarmBoard, .mcpToolCall,
                 .browserSubagent, .readUrlContent, .generateImage, .generic:
                return true
            default:
                return step.isGenericToolStep || step.isUnrecognizedForwardStep
            }
        }
        return hasSubstantiveProgress ? "Continue" : userText
    }
}

public enum CascadeEvidenceGroupOutcome: String, Sendable, Equatable {
    case completed
    case stopped
    case failed
}

public struct CascadeEvidenceGroupMetadata: Sendable, Equatable {
    public var absorbedThinkingSeconds: Int
    public var startedAt: Date?
    public var endedAt: Date?
    public var latestFocus: String?
    public var stepPlan: StepPlanPayload?
    public var hasActiveWork: Bool
    public var cachedWorkedDurationSeconds: Int?
    public var filesChangedCount: Int
    public var failedCommandCount: Int
    public var commandsCount: Int
    public var filesReadCount: Int
    public var searchesCount: Int
    public var subagentsCount: Int
    public var failedStepsCount: Int
    public var outcome: CascadeEvidenceGroupOutcome
    /// The turn in order (notes and the work between them). Empty unless `TurnFoldPolicy.fold` merged the group.
    public var segments: [EvidenceSegment]

    public var changedFileCount: Int {
        get { filesChangedCount }
        set { filesChangedCount = newValue }
    }

    public static let empty = CascadeEvidenceGroupMetadata()

    public init(
        absorbedThinkingSeconds: Int = 0,
        startedAt: Date? = nil,
        endedAt: Date? = nil,
        latestFocus: String? = nil,
        stepPlan: StepPlanPayload? = nil,
        hasActiveWork: Bool = false,
        cachedWorkedDurationSeconds: Int? = nil,
        filesChangedCount: Int = 0,
        failedCommandCount: Int = 0,
        commandsCount: Int = 0,
        filesReadCount: Int = 0,
        searchesCount: Int = 0,
        subagentsCount: Int = 0,
        failedStepsCount: Int = 0,
        outcome: CascadeEvidenceGroupOutcome = .completed,
        segments: [EvidenceSegment] = []
    ) {
        self.absorbedThinkingSeconds = absorbedThinkingSeconds
        self.startedAt = startedAt
        self.endedAt = endedAt
        self.latestFocus = latestFocus
        self.stepPlan = stepPlan
        self.hasActiveWork = hasActiveWork
        self.cachedWorkedDurationSeconds = cachedWorkedDurationSeconds
        self.filesChangedCount = filesChangedCount
        self.failedCommandCount = failedCommandCount
        self.commandsCount = commandsCount
        self.filesReadCount = filesReadCount
        self.searchesCount = searchesCount
        self.subagentsCount = subagentsCount
        self.failedStepsCount = failedStepsCount
        self.outcome = outcome
        self.segments = segments
    }

    public static func countDistinctChangedFiles(in steps: [CascadeStep]) -> Int {
        var uniqueKeys = Set<String>()
        var anonymousCount = 0
        for step in steps {
            guard let ca = step.codeAction, !ca.isUrlArtifact else { continue }
            let uri = ca.targetFileUri.trimmingCharacters(in: .whitespacesAndNewlines)
            let name = ca.fileName.trimmingCharacters(in: .whitespacesAndNewlines)
            let key = !uri.isEmpty ? uri : name
            if !key.isEmpty {
                uniqueKeys.insert(key)
            } else {
                anonymousCount += 1
            }
        }
        return uniqueKeys.count + anonymousCount
    }

    public static func countFailedCommands(in steps: [CascadeStep]) -> Int {
        steps.reduce(into: 0) { count, step in
            if let cmd = step.runCommand, cmd.isFailedExit {
                count += 1
            }
        }
    }

    public static func countCommands(in steps: [CascadeStep]) -> Int {
        steps.reduce(into: 0) { count, step in
            if step.runCommand != nil || step.type == .runCommand { count += 1 }
        }
    }

    public static func countFilesRead(in steps: [CascadeStep]) -> Int {
        steps.reduce(into: 0) { count, step in
            switch step.type {
            case .viewFile, .listDirectory, .viewContentChunk, .readUrlContent:
                count += 1
            default:
                break
            }
        }
    }

    public static func countSearches(in steps: [CascadeStep]) -> Int {
        steps.reduce(into: 0) { count, step in
            if step.type == .search || step.search != nil { count += 1 }
        }
    }

    public static func countSubagents(in steps: [CascadeStep]) -> Int {
        steps.reduce(into: 0) { count, step in
            if step.type == .subagentInvocation || step.subagent != nil { count += 1 }
        }
    }

    public static func countFailedSteps(in steps: [CascadeStep]) -> Int {
        steps.reduce(into: 0) { count, step in
            if step.isRailFailed { count += 1 }
        }
    }

    public func formatFoldCountsSummary(isChinese: Bool = false) -> String? {
        Self.formatFoldCountsSummary(
            edits: filesChangedCount,
            commands: commandsCount,
            subagents: subagentsCount,
            reads: filesReadCount,
            searches: searchesCount,
            isChinese: isChinese
        )
    }

    public static func formatFoldCountsSummary(
        edits: Int,
        commands: Int,
        subagents: Int,
        reads: Int,
        searches: Int,
        isChinese: Bool = false
    ) -> String? {
        var primary: [String] = []
        if edits > 0 {
            primary.append(isChinese ? "编辑 \(edits) 个文件" : (edits == 1 ? "1 edit" : "\(edits) edits"))
        }
        if commands > 0 {
            primary.append(isChinese ? "运行 \(commands) 条命令" : (commands == 1 ? "1 command" : "\(commands) commands"))
        }
        if primary.count >= 2 {
            return primary.prefix(2).joined(separator: isChinese ? "，" : ", ")
        }
        var secondary: [(Int, String)] = []
        if subagents > 0 {
            secondary.append((subagents, isChinese ? "运行 \(subagents) 个子 Agent" : (subagents == 1 ? "1 subagent" : "\(subagents) subagents")))
        }
        if reads > 0 {
            secondary.append((reads, isChinese ? "读取 \(reads) 个文件" : (reads == 1 ? "1 file read" : "\(reads) files read")))
        }
        if searches > 0 {
            secondary.append((searches, isChinese ? "搜索 \(searches) 次" : (searches == 1 ? "1 search" : "\(searches) searches")))
        }
        secondary.sort { $0.0 > $1.0 }
        let combined = Array((primary + secondary.map(\.1)).prefix(2))
        guard !combined.isEmpty else { return nil }
        return combined.joined(separator: isChinese ? "，" : ", ")
    }

    /// The work line: `"Worked for 6m · 1 edit, 14 commands"`. Time, then the two biggest kinds of work, never a
    /// failed count: a step that failed and was retried is counted inside the line (`EvidenceWorkSummary`).
    public func formatFoldTitle(
        resolvedOutcome: CascadeEvidenceGroupOutcome? = nil,
        durationSeconds: Int,
        isChinese: Bool = false
    ) -> String {
        let effectiveOutcome = resolvedOutcome ?? outcome
        let dur = PocketIonTime.took(Swift.max(1, durationSeconds), isChinese ? .zhHans : .english)
        let base: String
        switch effectiveOutcome {
        case .completed:
            base = isChinese ? "工作了 \(dur)" : "Worked for \(dur)"
        case .stopped:
            base = isChinese ? "已停止 · 用时 \(dur)" : "Stopped after \(dur)"
        case .failed:
            base = isChinese ? "运行失败 · 用时 \(dur)" : "Failed after \(dur)"
        }
        if let counts = formatFoldCountsSummary(isChinese: isChinese) {
            return "\(base) · \(counts)"
        }
        return base
    }

    /// Only for a turn that failed itself (`outcome == .failed`); a finished turn's line never shows it.
    public func formatFoldFailedSuffix(isChinese: Bool = false) -> String? {
        Self.formatFailedCountSuffix(failedStepsCount, isChinese: isChinese)
    }

    /// `" · 1 failed"` / `" · 1 项失败"`, or `nil` when nothing failed.
    public static func formatFailedCountSuffix(_ failed: Int, isChinese: Bool = false) -> String? {
        guard failed > 0 else { return nil }
        return isChinese ? " · \(failed) 项失败" : " · \(failed) failed"
    }
}

/// Groups contiguous intermediate thinking, tool calls, `update_focus`, and `update_steps` into a
/// single collapsible work group (matching Antigravity Web 2.38.0), while keeping user inputs,
/// assistant prose replies, errors, and waiting gates standalone.
public enum CascadeDisplayItem: Identifiable, Sendable, Equatable {
    case single(CascadeStep)
    case evidenceGroup(id: String, steps: [CascadeStep], metadata: CascadeEvidenceGroupMetadata = .empty)

    public var id: String {
        switch self {
        case .single(let step):
            return "\(step.displayId)-\(step.type.rawValue)"
        case .evidenceGroup(let groupId, _, _):
            return groupId
        }
    }

    /// Returns `true` when this display item is the trailing item in the chat timeline and is
    /// already rendering an active inline progress indicator (`<focus> Xs` or `Working… Xs`),
    /// so the chat screen can suppress a redundant bottom `Working…` footer underneath it.
    ///
    /// A trailing `.evidenceGroup` while the session is still streaming stays merged in its live
    /// running state across inter-step gaps (after a tool completes and before the next step or
    /// prose reply arrives), preventing a jarring `Worked for Xs ›` + separate `Working…` split.
    public func isActivelyShowingInlineProgress(
        isTrailingItem: Bool,
        isSessionStreaming: Bool
    ) -> Bool {
        guard isTrailingItem && isSessionStreaming else { return false }
        switch self {
        case .evidenceGroup:
            return true
        case .single(let step):
            guard step.type == .plannerResponse || step.type == .notifyUser,
                  step.status == .inProgress || step.status == .pending else {
                return false
            }
            let thinking = (step.plannerResponse?.thinking ?? "").trimmingCharacters(in: .whitespacesAndNewlines)
            let prose = (step.plannerResponse?.response ?? "").trimmingCharacters(in: .whitespacesAndNewlines)
            return !thinking.isEmpty && prose.isEmpty
        }
    }

    /// Index of the first step this item stands for, a folded note included; `nil` for a plan without steps.
    public var firstStepIndex: Int? {
        switch self {
        case .single(let step):
            return step.stepIndex
        case .evidenceGroup(_, let steps, let metadata):
            return (metadata.segments.first?.firstStep ?? steps.first)?.stepIndex
        }
    }

    /// Index of the last step this item stands for; see `firstStepIndex`.
    public var lastStepIndex: Int? {
        switch self {
        case .single(let step):
            return step.stepIndex
        case .evidenceGroup(_, let steps, let metadata):
            return (metadata.segments.last?.lastStep ?? steps.last)?.stepIndex
        }
    }

    /// Returns `true` when this item shows the step at `stepIndex`: itself, as a work step, or as a note that
    /// `TurnFoldPolicy.fold` moved into the turn's line.
    public func containsStepIndex(_ stepIndex: Int) -> Bool {
        switch self {
        case .single(let step):
            return step.stepIndex == stepIndex
        case .evidenceGroup(_, let steps, let metadata):
            return steps.contains { $0.stepIndex == stepIndex } || metadata.segments.contains {
                if case .note(let note) = $0 { return note.stepIndex == stepIndex }
                return false
            }
        }
    }

    private static func isThinkingOnlyPlannerStep(_ step: CascadeStep) -> Bool {
        guard step.type == .plannerResponse || step.type == .notifyUser else { return false }
        guard !step.isWaitingForUser, step.requestedInteraction == nil, step.status != .error else { return false }
        guard step.voiceSummary == nil else { return false }
        let prose = (step.plannerResponse?.response ?? "").trimmingCharacters(in: .whitespacesAndNewlines)
        return prose.isEmpty
    }

    /// Returns the ID of the active trailing work item in the current turn.
    /// Skips trailing waiting/approval `.single` steps so the preceding `.evidenceGroup`
    /// stays in live Plan + focus-row presentation while waiting for user approval.
    public static func effectiveTrailingWorkItemId(in items: [CascadeDisplayItem]) -> String? {
        guard !items.isEmpty else { return nil }
        var idx = items.count - 1
        while idx >= 0 {
            if case .single(let step) = items[idx], step.isWaitingForUser {
                idx -= 1
                continue
            }
            return items[idx].id
        }
        return items.last?.id
    }

    public static func buildDisplayItems(from steps: [CascadeStep]) -> [CascadeDisplayItem] {
        // Precompute per-turn recovery: an ERROR_MESSAGE step followed later in the SAME turn
        // (before the next confirmed non-queued USER_INPUT) by non-error agent progress
        // (any non-error renderable agent step, or an EPHEMERAL_MESSAGE carrying focus/plan)
        // was auto-retried and recovered in-turn, so it folds into the turn's work group
        // instead of splitting the timeline or marking preceding work `Failed after`.
        var recoveredTransientErrorIndices = Array(repeating: false, count: steps.count)
        var hasAgentProgressAhead = false
        for idx in stride(from: steps.count - 1, through: 0, by: -1) {
            let rawStep = steps[idx]
            if rawStep.type == .userInput && !rawStep.isQueuedInOutbox {
                hasAgentProgressAhead = false
                continue
            }
            if rawStep.isErrorMessageStep {
                if hasAgentProgressAhead {
                    recoveredTransientErrorIndices[idx] = true
                }
                continue
            }
            let hasFocus = !(rawStep.focusUpdate?.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty ?? true)
            let hasPlan = !(rawStep.stepPlan?.steps.isEmpty ?? true)
            if hasFocus || hasPlan {
                hasAgentProgressAhead = true
                continue
            }
            let sanitized = rawStep.sanitizingLegacyCorruptedMcpStep()
            if sanitized.hasRenderableChatContent &&
                sanitized.type != .userInput &&
                !sanitized.isErrorMessageStep {
                hasAgentProgressAhead = true
            }
        }

        var result: [CascadeDisplayItem] = []
        var bufferSteps: [CascadeStep] = []
        var bufferFirstIdx: Int? = nil
        var bufferCascadeId: String? = nil
        var bufferAbsorbedThinkingSec = 0
        var execution: String?
        var executionStart: Date?
        var executionEnd: Date?
        var precedingSeconds: TimeInterval = 0
        var hasWireTiming = false
        var bufferStart: Date? = nil
        var bufferEnd: Date? = nil
        var bufferFocus: String? = nil
        var bufferStepPlan: StepPlanPayload? = nil
        var bufferHasActiveWork = false
        var latestPlanGroupResultIdxInTurn: Int? = nil
        var urlCardResultIdxByPathInTurn: [String: Int] = [:]

        func recordMeta(_ step: CascadeStep, markActiveWork: Bool = true) {
            if bufferFirstIdx == nil { bufferFirstIdx = step.stepIndex }
            if bufferCascadeId == nil { bufferCascadeId = step.cascadeId }
            if step.createdAt.timeIntervalSince1970 > 1_000_000_000 {
                if executionStart == nil || execution != step.executionId {
                    if let start = executionStart, let end = executionEnd {
                        precedingSeconds += max(0, end.timeIntervalSince(start))
                    }
                    executionStart = step.createdAt
                    execution = step.executionId
                }
                let moved = step.movedToBackgroundAt.flatMap { $0 >= step.createdAt ? $0 : nil }
                let completed = step.completedAt.flatMap { $0 >= step.createdAt ? $0 : nil }
                executionEnd = moved ?? completed ?? step.createdAt
                hasWireTiming = hasWireTiming || execution != nil || moved != nil || completed != nil
                if bufferStart == nil || step.createdAt < bufferStart! {
                    bufferStart = step.createdAt
                }
                if bufferEnd == nil || step.createdAt > bufferEnd! {
                    bufferEnd = step.createdAt
                }
            }
            if markActiveWork && (step.status == .inProgress || step.status == .pending) {
                bufferHasActiveWork = true
            }
        }

        func resetBuffer() {
            bufferSteps.removeAll()
            bufferFirstIdx = nil
            bufferCascadeId = nil
            bufferAbsorbedThinkingSec = 0
            execution = nil
            executionStart = nil
            executionEnd = nil
            precedingSeconds = 0
            hasWireTiming = false
            bufferStart = nil
            bufferEnd = nil
            bufferFocus = nil
            bufferStepPlan = nil
            bufferHasActiveWork = false
        }

        func flushBuffer(followingStandaloneStep: CascadeStep? = nil) {
            let plan = bufferStepPlan.flatMap { $0.steps.isEmpty ? nil : $0 }
            let shouldEmit = !bufferSteps.isEmpty || plan != nil || bufferHasActiveWork
            guard shouldEmit else {
                resetBuffer()
                return
            }
            let firstIdx = bufferFirstIdx ?? bufferSteps.first?.stepIndex ?? 0
            let cid = bufferCascadeId ?? bufferSteps.first?.cascadeId ?? "cas"
            var effectivePlan = plan
            if effectivePlan != nil {
                if let prevIdx = latestPlanGroupResultIdxInTurn,
                   prevIdx < result.count,
                   case .evidenceGroup(let prevId, let prevSteps, var prevMeta) = result[prevIdx],
                   prevMeta.stepPlan != nil {
                    prevMeta.stepPlan = nil
                    result[prevIdx] = .evidenceGroup(id: prevId, steps: prevSteps, metadata: prevMeta)
                }
                latestPlanGroupResultIdxInTurn = result.count
            } else if let prevIdx = latestPlanGroupResultIdxInTurn,
                      prevIdx < result.count,
                      case .evidenceGroup(let prevId, let prevSteps, var prevMeta) = result[prevIdx],
                      let carriedPlan = prevMeta.stepPlan {
                prevMeta.stepPlan = nil
                result[prevIdx] = .evidenceGroup(id: prevId, steps: prevSteps, metadata: prevMeta)
                effectivePlan = carriedPlan
                latestPlanGroupResultIdxInTurn = result.count
            }
            let groupOutcome: CascadeEvidenceGroupOutcome = {
                if let next = followingStandaloneStep {
                    if next.isErrorMessageStep || next.showsStepError {
                        return .failed
                    }
                    if next.status == .cancelled {
                        return .stopped
                    }
                    return .completed
                }
                if bufferHasActiveWork {
                    return .completed
                }
                if let last = bufferSteps.last, last.showsStepError && !last.isErrorMessageStep {
                    return .failed
                }
                if bufferSteps.last?.status == .cancelled {
                    return .stopped
                }
                return .completed
            }()
            let filesChangedCount = CascadeEvidenceGroupMetadata.countDistinctChangedFiles(in: bufferSteps)
            let failedCommandCount = CascadeEvidenceGroupMetadata.countFailedCommands(in: bufferSteps)
            let commandsCount = CascadeEvidenceGroupMetadata.countCommands(in: bufferSteps)
            let filesReadCount = CascadeEvidenceGroupMetadata.countFilesRead(in: bufferSteps)
            let searchesCount = CascadeEvidenceGroupMetadata.countSearches(in: bufferSteps)
            let subagentsCount = CascadeEvidenceGroupMetadata.countSubagents(in: bufferSteps)
            let failedStepsCount = CascadeEvidenceGroupMetadata.countFailedSteps(in: bufferSteps)
            let rawMetadata = CascadeEvidenceGroupMetadata(
                absorbedThinkingSeconds: bufferAbsorbedThinkingSec,
                startedAt: bufferStart,
                endedAt: bufferEnd,
                latestFocus: bufferFocus,
                stepPlan: effectivePlan,
                hasActiveWork: bufferHasActiveWork,
                filesChangedCount: filesChangedCount,
                failedCommandCount: failedCommandCount,
                commandsCount: commandsCount,
                filesReadCount: filesReadCount,
                searchesCount: searchesCount,
                subagentsCount: subagentsCount,
                failedStepsCount: failedStepsCount,
                outcome: groupOutcome
            )
            let cachedDuration: Int
            if hasWireTiming, let start = executionStart, let end = executionEnd {
                cachedDuration = max(1, Int(precedingSeconds + max(0, end.timeIntervalSince(start))))
            } else {
                cachedDuration = bufferSteps.resolveWorkedDurationSeconds(metadata: rawMetadata)
            }
            var metadata = rawMetadata
            metadata.cachedWorkedDurationSeconds = cachedDuration
            result.append(
                .evidenceGroup(
                    id: "\(cid)-group-\(firstIdx)",
                    steps: bufferSteps,
                    metadata: metadata
                )
            )
            resetBuffer()
        }

        for (idx, rawStep) in steps.enumerated() {
            let step = rawStep.sanitizingLegacyCorruptedMcpStep()

            let focusText = step.focusUpdate?.trimmingCharacters(in: .whitespacesAndNewlines)
            let validFocus = (focusText?.isEmpty == false) ? focusText : nil
            let validPlan = step.stepPlan.flatMap { $0.steps.isEmpty ? nil : $0 }
            if validFocus != nil || validPlan != nil {
                recordMeta(step)
                if let validFocus { bufferFocus = validFocus }
                if let validPlan { bufferStepPlan = validPlan }
                continue
            }

            guard step.hasRenderableChatContent else { continue }

            if step.type == .userInput {
                flushBuffer()
                latestPlanGroupResultIdxInTurn = nil
                urlCardResultIdxByPathInTurn.removeAll()
                result.append(.single(step))
            } else if isThinkingOnlyPlannerStep(step) {
                let hasThinkingContent = !(step.plannerResponse?.thinking ?? "")
                    .trimmingCharacters(in: .whitespacesAndNewlines)
                    .isEmpty
                let thinkSec = Int(step.plannerResponse?.thinkingDurationSeconds ?? 0)
                let hasActiveStream = step.status == .inProgress || step.status == .pending
                if hasThinkingContent || thinkSec > 0 || !bufferSteps.isEmpty || bufferStepPlan != nil || bufferFocus != nil {
                    recordMeta(
                        step,
                        markActiveWork: hasThinkingContent || !bufferSteps.isEmpty || bufferStepPlan != nil || bufferFocus != nil || !hasActiveStream
                    )
                    if thinkSec > 0 { bufferAbsorbedThinkingSec += thinkSec }
                }
            } else if step.type == .taskBoundary {
                flushBuffer(followingStandaloneStep: step)
                result.append(.single(step))
            } else if recoveredTransientErrorIndices[idx] {
                recordMeta(step, markActiveWork: false)
                bufferSteps.append(step)
            } else if (step.type.isGroupableEvidenceStep || step.isGenericToolStep || step.isUnrecognizedForwardStep)
                && !step.isWaitingForUser
                && step.requestedInteraction == nil
                && !step.isStandaloneUrlArtifactCard {
                recordMeta(step)
                bufferSteps.append(step)
            } else {
                if (step.type == .plannerResponse || step.type == .notifyUser)
                    && (!bufferSteps.isEmpty || bufferStepPlan != nil || bufferHasActiveWork) {
                    let thinkSec = Int(step.plannerResponse?.thinkingDurationSeconds ?? 0)
                    if thinkSec > 0 { bufferAbsorbedThinkingSec += thinkSec }
                }
                flushBuffer(followingStandaloneStep: step)
                if step.isStandaloneUrlArtifactCard {
                    let key = UrlArtifactBookmark.canonicalPath(step.codeAction?.targetFileUri ?? "").lowercased()
                    if !key.isEmpty, let prevIdx = urlCardResultIdxByPathInTurn[key], prevIdx < result.count {
                        result[prevIdx] = .single(step)
                    } else {
                        if !key.isEmpty { urlCardResultIdxByPathInTurn[key] = result.count }
                        result.append(.single(step))
                    }
                } else {
                    result.append(.single(step))
                }
            }
        }
        flushBuffer()
        return result
    }

    /// Finds the last `.evidenceGroup` within the trailing turn (after the last confirmed `USER_INPUT`).
    public static func activeTurnTrailingEvidenceGroup(
        in items: [CascadeDisplayItem]
    ) -> (id: String, steps: [CascadeStep], metadata: CascadeEvidenceGroupMetadata)? {
        for item in items.reversed() {
            switch item {
            case .evidenceGroup(let id, let steps, let metadata):
                return (id, steps, metadata)
            case .single(let step):
                if step.type == .userInput && !step.isQueuedInOutbox {
                    return nil
                }
            }
        }
        return nil
    }

    /// Host-supplied start timestamp for the active turn's clock (`now - startedAt`).
    /// Reads the trailing evidence group's `metadata.startedAt` (never resets to `Date()` on view appear).
    public static func activeTurnStartedAt(in items: [CascadeDisplayItem]) -> Date? {
        if let trailingGroup = activeTurnTrailingEvidenceGroup(in: items) {
            // A folded line covers the whole turn; the clock keeps counting from its last stretch of work.
            for case .work(let lastWork) in trailingGroup.metadata.segments.reversed() {
                if let first = lastWork.first(where: { $0.createdAt.timeIntervalSince1970 > 1_000_000_000 }) {
                    return first.createdAt
                }
                break
            }
            if let started = trailingGroup.metadata.startedAt,
               started.timeIntervalSince1970 > 1_000_000_000 {
                return started
            }
            if let earliestStepDate = trailingGroup.steps
                .map(\.createdAt)
                .filter({ $0.timeIntervalSince1970 > 1_000_000_000 })
                .min() {
                return earliestStepDate
            }
        }
        for item in items.reversed() {
            guard case .single(let step) = item else { continue }
            if step.type == .userInput && !step.isQueuedInOutbox {
                return step.createdAt.timeIntervalSince1970 > 1_000_000_000 ? step.createdAt : nil
            }
        }
        return nil
    }

    /// Current activity detail for the top status strip: trailing evidence group's `latestFocus` only.
    public static func activeTurnLatestFocus(in items: [CascadeDisplayItem]) -> String? {
        guard let raw = activeTurnTrailingEvidenceGroup(in: items)?.metadata.latestFocus else {
            return nil
        }
        let trimmed = raw.trimmingCharacters(in: .whitespacesAndNewlines)
        return trimmed.isEmpty ? nil : trimmed
    }

    public enum TrailingLiveStatusKind: String, Sendable, Equatable, Hashable {
        case sending
        case working
        case thinking
        case focus
        case subagentsRunning
        case backgroundWorking
    }

    public struct TrailingLiveStatus: Sendable, Equatable, Hashable {
        public let kind: TrailingLiveStatusKind
        public let focusText: String?

        public init(kind: TrailingLiveStatusKind, focusText: String? = nil) {
            self.kind = kind
            self.focusText = focusText
        }

        public var showsClock: Bool {
            kind != .sending && kind != .subagentsRunning && kind != .backgroundWorking
        }
    }

    /// Resolves the single trailing inline live status row below the chat timeline.
    ///
    /// Preserves UE v3 Simple "one focus per state":
    /// - Returns `nil` when offline/reconnecting, stopped, failed, awaiting user approval, empty,
    ///   or when a collapsed trailing `evidenceGroup` already renders its own live line.
    /// - Shows `.sending` while an online send RPC is in flight and Antigravity has not emitted
    ///   any post-user step or focus yet.
    /// - Transitions cleanly to Antigravity's returned focus (`.focus`), active thinking (`.thinking`),
    ///   or host-accepted `.working` once sent.
    public static func resolveTrailingLiveStatus(
        in items: [CascadeDisplayItem],
        steps: [CascadeStep],
        isSending: Bool,
        isCascadeStreaming: Bool,
        isOfflineReconnecting: Bool,
        isTurnStopped: Bool = false,
        hasPendingWaitingStep: Bool = false,
        trailingEvidenceHeaderRendersLiveLine: Bool = false,
        hasFailedSend: Bool = false,
        hasQueuedOutbox: Bool = false,
        hasRunningSubagents: Bool = false,
        isBackgroundWorking: Bool = false
    ) -> TrailingLiveStatus? {
        if isOfflineReconnecting
            || isTurnStopped
            || hasPendingWaitingStep
            || hasFailedSend
            || trailingEvidenceHeaderRendersLiveLine
            || items.isEmpty {
            return nil
        }

        var hasServerResponseAfterLastUser = false
        var hasThinkingInTrailingTurn = false
        for step in steps.reversed() {
            if step.type == .userInput {
                if !step.isQueuedInOutbox { break }
                continue
            }
            let hasFocusUpdate = !(step.focusUpdate?.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty ?? true)
            let hasStepPlan = !(step.stepPlan?.steps.isEmpty ?? true)
            if step.hasRenderableChatContent || hasFocusUpdate || hasStepPlan {
                hasServerResponseAfterLastUser = true
            }
            if step.type == .plannerResponse || step.type == .notifyUser {
                let hasThinkingText = !(step.plannerResponse?.thinking?
                    .trimmingCharacters(in: .whitespacesAndNewlines)
                    .isEmpty ?? true)
                let hasThinkingDuration = (step.plannerResponse?.thinkingDurationSeconds ?? 0) > 0
                if hasThinkingText || hasThinkingDuration {
                    hasThinkingInTrailingTurn = true
                }
            }
        }

        if let latestFocus = activeTurnLatestFocus(in: items), isCascadeStreaming {
            return TrailingLiveStatus(kind: .focus, focusText: latestFocus)
        }
        if isSending && !hasQueuedOutbox && !hasServerResponseAfterLastUser {
            return TrailingLiveStatus(kind: .sending)
        }
        if isCascadeStreaming && !hasQueuedOutbox {
            return hasThinkingInTrailingTurn
                ? TrailingLiveStatus(kind: .thinking)
                : TrailingLiveStatus(kind: .working)
        }
        if !hasQueuedOutbox && hasRunningSubagents {
            return TrailingLiveStatus(kind: .subagentsRunning)
        }
        if !hasQueuedOutbox && isBackgroundWorking {
            return TrailingLiveStatus(kind: .backgroundWorking)
        }
        return nil
    }

    /// Returns `true` when the trailing turn ended in `.stopped` (cancelled by the user) and no
    /// trailing `.evidenceGroup` or error step is already displaying a `"Stopped …"` status line.
    public static func shouldShowStandaloneStoppedLine(
        in items: [CascadeDisplayItem],
        trailingTurnOutcome: CascadeEvidenceGroupOutcome,
        isSending: Bool,
        isCascadeStreaming: Bool,
        hasPendingWaitingStep: Bool = false,
        hasFailedSend: Bool = false,
        hasTrailingLiveStatus: Bool = false
    ) -> Bool {
        guard trailingTurnOutcome == .stopped,
              !isSending,
              !isCascadeStreaming,
              !hasPendingWaitingStep,
              !hasFailedSend,
              !hasTrailingLiveStatus,
              !items.isEmpty else {
            return false
        }
        guard let lastNonQueued = items.last(where: { item in
            if case .single(let step) = item { return !step.isQueuedInOutbox }
            return true
        }) else {
            return false
        }
        switch lastNonQueued {
        case .evidenceGroup:
            return false
        case .single(let step):
            return !step.isErrorMessageStep && !step.showsStepError
        }
    }

    /// Active step plan (`update_steps`) for the trailing turn (scanning all groups after the last user input).
    public static func activeTurnStepPlan(in items: [CascadeDisplayItem]) -> StepPlanPayload? {
        for item in items.reversed() {
            switch item {
            case .evidenceGroup(_, _, let metadata):
                if let plan = metadata.stepPlan, !plan.steps.isEmpty {
                    return plan
                }
            case .single(let step):
                if step.type == .userInput && !step.isQueuedInOutbox {
                    return nil
                }
            }
        }
        return nil
    }

    /// Returns the set of assistant step IDs (`CascadeStep.id`) eligible to render the
    /// turn-level response footer (`Copy`, `Fork`, `👍`, `👎`, relative timestamp).
    ///
    /// A single assistant turn (between one confirmed `USER_INPUT` and the next, or the end of
    /// the timeline) frequently emits multiple intermediate `PLANNER_RESPONSE` progress updates
    /// interleaved with tool work (`Worked for ...`). Only the **final** completed assistant
    /// prose step of a finished turn should display the footer — never intermediate narration
    /// steps, and never while the trailing turn is still actively streaming, paused on a
    /// trailing approval gate, or terminated by an error step.
    public static func assistantFooterEligibleStepIds(
        in items: [CascadeDisplayItem],
        isSessionStreaming: Bool
    ) -> Set<String> {
        guard !items.isEmpty else { return [] }
        var eligible = Set<String>()

        func isTurnBoundaryUserItem(_ item: CascadeDisplayItem) -> Bool {
            guard case .single(let step) = item else { return false }
            return step.type == .userInput && !step.isQueuedInOutbox
        }

        func isCompletedAssistantProse(_ step: CascadeStep) -> Bool {
            guard step.type == .plannerResponse || step.type == .notifyUser else { return false }
            guard step.status != .error,
                  step.status != .inProgress,
                  step.status != .pending,
                  step.status != .waiting,
                  step.status != .blocked,
                  !step.isWaitingForUser else {
                return false
            }
            let prose = (step.plannerResponse?.response ?? "").trimmingCharacters(in: .whitespacesAndNewlines)
            return !prose.isEmpty
        }

        func blocksTrailingTurnFooter(_ item: CascadeDisplayItem) -> Bool {
            switch item {
            case .evidenceGroup:
                return false
            case .single(let step):
                return step.isWaitingForUser
                    || step.effectiveRequestedInteraction != nil
                    || step.status == .waiting
                    || step.status == .blocked
                    || step.isErrorMessageStep
                    || step.status == .error
            }
        }

        var turnStart = 0
        while turnStart < items.count {
            if isTurnBoundaryUserItem(items[turnStart]) {
                turnStart += 1
                continue
            }
            var turnEnd = turnStart
            while turnEnd < items.count && !isTurnBoundaryUserItem(items[turnEnd]) {
                turnEnd += 1
            }
            let isTrailingTurn = (turnEnd == items.count)
            if !(isTrailingTurn && isSessionStreaming) {
                var lastProseIdx: Int? = nil
                var i = turnEnd - 1
                while i >= turnStart {
                    if case .single(let step) = items[i], isCompletedAssistantProse(step) {
                        lastProseIdx = i
                        break
                    }
                    i -= 1
                }
                if let lastProseIdx {
                    var blocked = false
                    if isTrailingTurn && (lastProseIdx + 1) < turnEnd {
                        for j in (lastProseIdx + 1)..<turnEnd {
                            if blocksTrailingTurnFooter(items[j]) {
                                blocked = true
                                break
                            }
                        }
                    }
                    if !blocked, case .single(let finalStep) = items[lastProseIdx] {
                        eligible.insert(finalStep.id)
                    }
                }
            }
            turnStart = turnEnd
        }

        return eligible
    }
}

public extension CascadeStep {
    /// True when this step renders a visible row inside an expanded `CascadeDisplayItem.evidenceGroup`.
    var isRailFailed: Bool {
        showsStepError || (isErrorMessageStep && !errorIsBenign) || runCommand?.isFailedExit == true || mcpToolCall?.isError == true
    }

    var isSkippedStep: Bool {
        status == .cancelled
            && !showsStepError
            && requestedInteraction == nil
            && type != .userInput
            && type != .plannerResponse
            && type != .notifyUser
    }

    var hasVisibleEvidenceRowContent: Bool {
        if isInternalHousekeepingStep {
            return false
        }
        if isErrorMessageStep {
            return true
        }
        if codeAction != nil || viewFile != nil || search != nil || runCommand != nil || subagent != nil
            || mcpToolCall != nil {
            return true
        }
        if type == .readUrlContent || type == .browserSubagent || type == .subagentInvocation {
            return true
        }
        if let summary = displayToolSummary, !summary.isEmpty {
            return true
        }
        return (isGenericToolStep || isUnrecognizedForwardStep)
            && (status == .inProgress || status == .pending)
    }
}

/// Corner-radius / rail-segment position of an individual flattened step row inside an expanded `.evidenceGroup`.
public enum EvidenceRowPosition: Sendable, Equatable {
    case only
    case first
    case middle
    case last
}

/// Flat, viewport-virtualizable chat timeline row projected from `[CascadeDisplayItem]` and
/// `expandedEvidenceGroupIds`. Expanding a work group with hundreds of tool steps emits one
/// `.evidenceGroupHeader` plus individual top-level `.evidenceStepRow` items so `LazyVStack`
/// only materializes visible viewport rows instead of one giant offscreen-clipped container.
public struct ToolGroupSummary: Sendable, Equatable {
    public fileprivate(set) var files = 0
    public fileprivate(set) var searches = 0
    public fileprivate(set) var commands = 0
    public fileprivate(set) var edits = 0
    public fileprivate(set) var subagents = 0
    public fileprivate(set) var other = false
    public fileprivate(set) var isLive = false

    public init(
        files: Int = 0,
        searches: Int = 0,
        commands: Int = 0,
        edits: Int = 0,
        subagents: Int = 0,
        other: Bool = false,
        isLive: Bool = false
    ) {
        self.files = files
        self.searches = searches
        self.commands = commands
        self.edits = edits
        self.subagents = subagents
        self.other = other
        self.isLive = isLive
    }

    public func formatTitle(isChinese: Bool = false) -> String {
        if subagents > 0 && files == 0 && searches == 0 && commands == 0 && edits == 0 && !other {
            if isLive {
                return isChinese ? "正在运行 \(subagents) 个子 Agent" : (subagents == 1 ? "Running 1 subagent" : "Running \(subagents) subagents")
            }
            return isChinese ? "运行了 \(subagents) 个子 Agent" : (subagents == 1 ? "Ran 1 subagent" : "Ran \(subagents) subagents")
        }
        var parts: [String] = []
        if files > 0 {
            parts.append(isChinese ? "浏览了 \(files) 个文件" : (files == 1 ? "Explored 1 file" : "Explored \(files) files"))
        } else if other {
            parts.append(isChinese ? "已查看" : "Explored")
        }
        if searches > 0 {
            parts.append(isChinese ? "\(searches) 次搜索" : (searches == 1 ? "1 search" : "\(searches) searches"))
        }
        if commands > 0 {
            let verb = parts.isEmpty ? "Ran" : "ran"
            parts.append(isChinese ? "执行了 \(commands) 条命令" : (commands == 1 ? "\(verb) 1 command" : "\(verb) \(commands) commands"))
        }
        if edits > 0 {
            let verb = parts.isEmpty ? "Edited" : "edited"
            parts.append(isChinese ? "编辑了 \(edits) 个文件" : (edits == 1 ? "\(verb) 1 file" : "\(verb) \(edits) files"))
        }
        if subagents > 0 {
            parts.append(isChinese ? "\(subagents) 个子 Agent" : (subagents == 1 ? "1 subagent" : "\(subagents) subagents"))
        }
        return parts.joined(separator: " · ")
    }
}

/// Counts of one stretch of work (two steps or more) between two notes of an open folded turn:
/// `"Edited 1 file, ran 2 commands"`.
public struct EvidenceWorkSummary: Sendable, Equatable {
    public let edits: Int
    public let commands: Int
    public let reads: Int
    public let searches: Int
    public let subagents: Int
    /// Steps that failed (and were retried): the suffix and the mark are coral when this is above 0.
    public let failed: Int
    /// Steps of no counted kind; named only when nothing else can be.
    public let otherTools: Int

    public init(
        edits: Int = 0,
        commands: Int = 0,
        reads: Int = 0,
        searches: Int = 0,
        subagents: Int = 0,
        failed: Int = 0,
        otherTools: Int = 0
    ) {
        self.edits = edits
        self.commands = commands
        self.reads = reads
        self.searches = searches
        self.subagents = subagents
        self.failed = failed
        self.otherTools = otherTools
    }

    public init(steps: [CascadeStep]) {
        let edits = CascadeEvidenceGroupMetadata.countDistinctChangedFiles(in: steps)
        let commands = CascadeEvidenceGroupMetadata.countCommands(in: steps)
        let reads = CascadeEvidenceGroupMetadata.countFilesRead(in: steps)
        let searches = CascadeEvidenceGroupMetadata.countSearches(in: steps)
        let subagents = CascadeEvidenceGroupMetadata.countSubagents(in: steps)
        self.init(
            edits: edits,
            commands: commands,
            reads: reads,
            searches: searches,
            subagents: subagents,
            failed: CascadeEvidenceGroupMetadata.countFailedSteps(in: steps),
            otherTools: edits + commands + reads + searches + subagents == 0 ? steps.count : 0
        )
    }

    /// The two biggest kinds, edits and commands before the rest.
    public func formatTitle(isChinese: Bool = false) -> String {
        if isChinese {
            return CascadeEvidenceGroupMetadata.formatFoldCountsSummary(
                edits: edits,
                commands: commands,
                subagents: subagents,
                reads: reads,
                searches: searches,
                isChinese: true
            ) ?? "使用 \(otherTools) 个工具"
        }
        func count(_ n: Int, _ one: String, _ many: String) -> String { n == 1 ? "1 \(one)" : "\(n) \(many)" }
        var parts: [String] = []
        if edits > 0 { parts.append("edited \(count(edits, "file", "files"))") }
        if commands > 0 { parts.append("ran \(count(commands, "command", "commands"))") }
        if parts.count < 2 {
            let rest = [
                (subagents, "ran \(count(subagents, "subagent", "subagents"))"),
                (reads, "read \(count(reads, "file", "files"))"),
                (searches, "searched \(count(searches, "time", "times"))")
            ]
            parts += rest.filter { $0.0 > 0 }.sorted { $0.0 > $1.0 }.map(\.1)
        }
        if parts.isEmpty { parts.append("used \(count(otherTools, "tool", "tools"))") }
        let title = parts.prefix(2).joined(separator: ", ")
        return title.prefix(1).uppercased() + title.dropFirst()
    }

    /// `" · 1 failed"` / `" · 1 项失败"`, or `nil`.
    public func formatFailedSuffix(isChinese: Bool = false) -> String? {
        CascadeEvidenceGroupMetadata.formatFailedCountSuffix(failed, isChinese: isChinese)
    }
}

public enum CascadeTimelineRow: Identifiable, Sendable, Equatable {
    case singleStep(CascadeStep, isTrailingItem: Bool)
    case evidenceGroupHeader(
        groupId: String,
        stepCount: Int,
        hasActiveStep: Bool,
        metadata: CascadeEvidenceGroupMetadata,
        currentStep: CascadeStep?,
        isExpanded: Bool,
        isTrailingItem: Bool
    )
    case toolGroup(key: String, summary: ToolGroupSummary, expanded: Bool, position: EvidenceRowPosition = .middle)
    case evidenceStepRow(
        groupId: String,
        step: CascadeStep,
        position: EvidenceRowPosition,
        isLiveTail: Bool = false
    )
    case evidenceShowMoreRow(
        groupId: String,
        remainingCount: Int,
        position: EvidenceRowPosition = .first
    )
    case evidenceLiveStatusRow(
        groupId: String,
        label: String?,
        position: EvidenceRowPosition = .last
    )
    case evidenceWaitingRow(
        groupId: String,
        step: CascadeStep,
        position: EvidenceRowPosition = .last
    )
    /// A note the agent wrote between two stretches of work, inside an open folded turn: body text on the rail,
    /// without a mark (`TurnFoldPolicy`).
    case evidenceNoteRow(
        groupId: String,
        step: CascadeStep,
        position: EvidenceRowPosition = .middle
    )
    /// One stretch of work (two steps or more) between two notes of an open folded turn. `key` toggles it through
    /// `expandedEvidenceGroupIds`; when open, its steps follow as `.evidenceStepRow`s and `.evidenceShowMoreRow`
    /// (`groupId == key`) pages the earlier ones.
    case evidenceWorkRow(
        groupId: String,
        key: String,
        summary: EvidenceWorkSummary,
        expanded: Bool,
        position: EvidenceRowPosition = .middle
    )

    public var id: String {
        switch self {
        case .singleStep(let step, _):
            return "\(step.displayId)-\(step.type.rawValue)"
        case .evidenceGroupHeader(let groupId, _, _, _, _, _, _):
            return groupId
        case .toolGroup(let key, _, _, _):
            return key
        case .evidenceStepRow(let groupId, let step, _, _):
            return "\(groupId)-step-\(step.displayId)"
        case .evidenceShowMoreRow(let groupId, _, _):
            return "\(groupId)-show-more"
        case .evidenceLiveStatusRow(let groupId, _, _):
            return "\(groupId)-live-status"
        case .evidenceWaitingRow(let groupId, let step, _):
            return "\(groupId)-waiting-\(step.displayId)"
        case .evidenceNoteRow(let groupId, let step, _):
            return "\(groupId)-note-\(step.id)"
        case .evidenceWorkRow(_, let key, _, _, _):
            return key
        }
    }

    public static let defaultInitialExpandedStepLimit: Int = 3

    private static func withRailPosition(_ row: CascadeTimelineRow, _ position: EvidenceRowPosition) -> CascadeTimelineRow {
        switch row {
        case .evidenceShowMoreRow(let groupId, let remaining, _):
            return .evidenceShowMoreRow(groupId: groupId, remainingCount: remaining, position: position)
        case .toolGroup(let key, let summary, let expanded, _):
            return .toolGroup(key: key, summary: summary, expanded: expanded, position: position)
        case .evidenceStepRow(let groupId, let step, _, let isLiveTail):
            return .evidenceStepRow(groupId: groupId, step: step, position: position, isLiveTail: isLiveTail)
        case .evidenceLiveStatusRow(let groupId, let label, _):
            return .evidenceLiveStatusRow(groupId: groupId, label: label, position: position)
        case .evidenceWaitingRow(let groupId, let step, _):
            return .evidenceWaitingRow(groupId: groupId, step: step, position: position)
        case .evidenceNoteRow(let groupId, let step, _):
            return .evidenceNoteRow(groupId: groupId, step: step, position: position)
        case .evidenceWorkRow(let groupId, let key, let summary, let expanded, _):
            return .evidenceWorkRow(groupId: groupId, key: key, summary: summary, expanded: expanded, position: position)
        case .singleStep, .evidenceGroupHeader:
            return row
        }
    }

    /// Key of the row that stands for one stretch of work inside a folded turn.
    static func workRowKey(_ steps: [CascadeStep]) -> String {
        "work-\(steps.first?.id ?? "")"
    }

    /// Rows under the line of a folded turn: its notes, and one row for each stretch of work between them.
    private static func appendSegmentRows(
        _ segments: [EvidenceSegment],
        to rows: inout [CascadeTimelineRow],
        groupId: String,
        expandedEvidenceGroupIds: Set<String>,
        additionalEvidenceStepsByGroup: [String: Int],
        initialExpandedStepLimit: Int?
    ) {
        for segment in segments {
            switch segment {
            case .note(let step):
                rows.append(.evidenceNoteRow(groupId: groupId, step: step))
            case .work(let steps):
                let visible = steps.filter(\.hasVisibleEvidenceRowContent)
                if visible.count < 2 || visible.allSatisfy(\.isErrorMessageStep) {
                    rows += visible.map { .evidenceStepRow(groupId: groupId, step: $0, position: .middle) }
                    continue
                }
                let key = workRowKey(steps)
                let open = expandedEvidenceGroupIds.contains(key)
                rows.append(
                    .evidenceWorkRow(groupId: groupId, key: key, summary: EvidenceWorkSummary(steps: steps), expanded: open)
                )
                guard open else { continue }
                let limit = initialExpandedStepLimit.flatMap { $0 > 0 ? $0 : nil } ?? visible.count
                let start = max(0, visible.count - limit - (additionalEvidenceStepsByGroup[key] ?? 0))
                if start > 0 {
                    rows.append(.evidenceShowMoreRow(groupId: key, remainingCount: start, position: .middle))
                }
                rows += visible[start...].map { .evidenceStepRow(groupId: groupId, step: $0, position: .middle) }
            }
        }
    }

    /// Id of the row `flatten` draws for the step at `stepIndex`, or `nil` when no item holds it (search, jump to a
    /// step). Inside a folded turn it is the turn's line while that is closed; once open, the note's row, the step's
    /// row, or the row of a closed stretch of work.
    public static func rowId(
        forStepIndex stepIndex: Int,
        in items: [CascadeDisplayItem],
        expandedEvidenceGroupIds: Set<String> = []
    ) -> String? {
        guard let item = items.first(where: { $0.containsStepIndex(stepIndex) }) else { return nil }
        guard case .evidenceGroup(let groupId, let steps, let metadata) = item,
              expandedEvidenceGroupIds.contains(groupId) else {
            return item.id
        }
        for segment in metadata.segments {
            switch segment {
            case .note(let note):
                if note.stepIndex == stepIndex {
                    return CascadeTimelineRow.evidenceNoteRow(groupId: groupId, step: note).id
                }
            case .work(let work):
                let visibleWork = work.filter(\.hasVisibleEvidenceRowContent)
                if work.contains(where: { $0.stepIndex == stepIndex }),
                   visibleWork.count > 1,
                   !visibleWork.allSatisfy(\.isErrorMessageStep) {
                    let key = workRowKey(work)
                    if !expandedEvidenceGroupIds.contains(key) { return key }
                }
            }
        }
        guard let step = steps.first(where: { $0.stepIndex == stepIndex }), step.hasVisibleEvidenceRowContent else {
            return groupId
        }
        return CascadeTimelineRow.evidenceStepRow(groupId: groupId, step: step, position: .middle).id
    }

    public static func flatten(
        items: [CascadeDisplayItem],
        expandedEvidenceGroupIds: Set<String>,
        trailingDisplayItemId: String? = nil,
        additionalEvidenceStepsByGroup: [String: Int] = [:],
        initialExpandedStepLimit: Int? = nil,
        autoExpandTrailingRunning: Bool = false,
        trailingWaitingStep: CascadeStep? = nil,
        collapsedLiveEvidenceGroupIds: Set<String> = []
    ) -> [CascadeTimelineRow] {
        let effectiveTrailingId = trailingDisplayItemId ?? CascadeDisplayItem.effectiveTrailingWorkItemId(in: items)
        var rows: [CascadeTimelineRow] = []
        rows.reserveCapacity(items.count)
        var attachedWaitingRow = false

        for item in items {
            let isTrailing = (item.id == effectiveTrailingId)
            switch item {
            case .single(let step):
                rows.append(.singleStep(step, isTrailingItem: isTrailing))

            case .evidenceGroup(let groupId, let steps, let metadata):
                let isAutoRail = isTrailing
                    && autoExpandTrailingRunning
                    && !collapsedLiveEvidenceGroupIds.contains(groupId)
                let wantsRows = isAutoRail || expandedEvidenceGroupIds.contains(groupId)
                let active = steps.last { !$0.isErrorMessageStep && ($0.status == .inProgress || $0.status == .pending) && $0.hasVisibleEvidenceRowContent }
                let currentStep = active ?? steps.last { !$0.isErrorMessageStep && $0.hasVisibleEvidenceRowContent }
                let hasActiveStep = metadata.hasActiveWork || active != nil
                let segments = metadata.segments
                let hasVisibleSteps = steps.contains(where: \.hasVisibleEvidenceRowContent)
                let hasRows = hasVisibleSteps || !segments.isEmpty
                let isExpanded = wantsRows && (hasRows || (isTrailing && trailingWaitingStep != nil))
                var resolvedMetadata = metadata
                // The rows below carry the segments; the header stays cheap to compare.
                resolvedMetadata.segments = []
                if resolvedMetadata.cachedWorkedDurationSeconds == nil {
                    resolvedMetadata.cachedWorkedDurationSeconds = steps.resolveWorkedDurationSeconds(metadata: metadata)
                }
                if resolvedMetadata.filesChangedCount == 0 && !steps.isEmpty {
                    resolvedMetadata.filesChangedCount = CascadeEvidenceGroupMetadata.countDistinctChangedFiles(in: steps)
                }
                if resolvedMetadata.failedCommandCount == 0 && !steps.isEmpty {
                    resolvedMetadata.failedCommandCount = CascadeEvidenceGroupMetadata.countFailedCommands(in: steps)
                }
                if resolvedMetadata.commandsCount == 0 && !steps.isEmpty {
                    resolvedMetadata.commandsCount = CascadeEvidenceGroupMetadata.countCommands(in: steps)
                }
                if resolvedMetadata.filesReadCount == 0 && !steps.isEmpty {
                    resolvedMetadata.filesReadCount = CascadeEvidenceGroupMetadata.countFilesRead(in: steps)
                }
                if resolvedMetadata.searchesCount == 0 && !steps.isEmpty {
                    resolvedMetadata.searchesCount = CascadeEvidenceGroupMetadata.countSearches(in: steps)
                }
                if resolvedMetadata.subagentsCount == 0 && !steps.isEmpty {
                    resolvedMetadata.subagentsCount = CascadeEvidenceGroupMetadata.countSubagents(in: steps)
                }
                if resolvedMetadata.failedStepsCount == 0 && !steps.isEmpty {
                    resolvedMetadata.failedStepsCount = CascadeEvidenceGroupMetadata.countFailedSteps(in: steps)
                }
                rows.append(
                    .evidenceGroupHeader(
                        groupId: groupId,
                        stepCount: hasVisibleSteps ? steps.count : segments.count,
                        hasActiveStep: hasActiveStep,
                        metadata: resolvedMetadata,
                        currentStep: currentStep,
                        isExpanded: isExpanded,
                        isTrailingItem: isTrailing
                    )
                )
                if isExpanded {
                    let railStartIdx = rows.count
                    appendSegmentRows(
                        segments,
                        to: &rows,
                        groupId: groupId,
                        expandedEvidenceGroupIds: expandedEvidenceGroupIds,
                        additionalEvidenceStepsByGroup: additionalEvidenceStepsByGroup,
                        initialExpandedStepLimit: initialExpandedStepLimit
                    )
                    // A folded turn is drawn from its segments above; a plain group from its steps.
                    let visibleSteps = segments.isEmpty ? steps.filter(\.hasVisibleEvidenceRowContent) : []
                    let total = visibleSteps.count
                    let limit = initialExpandedStepLimit.flatMap { $0 > 0 ? $0 : nil } ?? total
                    let start = max(0, total - limit - (additionalEvidenceStepsByGroup[groupId] ?? 0))
                    if start > 0 {
                        rows.append(.evidenceShowMoreRow(groupId: groupId, remainingCount: start))
                    }
                    var end = start
                    var open = true
                    for idx in start..<total {
                        let step = visibleSteps[idx]
                        if idx == end {
                            end = idx + 1
                            open = true
                            let isSubagentRun = step.type == .subagentInvocation || step.subagent != nil
                            let webGroup = step.executionId != nil && !step.isErrorMessageStep
                            let isCurrentLiveTail = isTrailing
                                && trailingWaitingStep == nil
                                && idx == total - 1
                                && (step.status == .inProgress || step.status == .pending)
                            if isSubagentRun {
                                while end < total && (visibleSteps[end].type == .subagentInvocation || visibleSteps[end].subagent != nil) {
                                    end += 1
                                }
                                if end - idx > 1 {
                                    let key = "subagents-" + step.id
                                    let anyLive = visibleSteps[idx..<end].contains { $0.status == .inProgress || $0.status == .pending }
                                    open = expandedEvidenceGroupIds.contains(key)
                                    rows.append(
                                        .toolGroup(
                                            key: key,
                                            summary: ToolGroupSummary(subagents: end - idx, isLive: anyLive),
                                            expanded: open
                                        )
                                    )
                                }
                            } else if !isCurrentLiveTail && (webGroup || step.isExploration) {
                                while end < total && !visibleSteps[end].isErrorMessageStep && visibleSteps[end].executionId == step.executionId &&
                                        (webGroup || visibleSteps[end].isExploration) {
                                    let nextStep = visibleSteps[end]
                                    let isNextLiveTail = isTrailing
                                        && trailingWaitingStep == nil
                                        && end == total - 1
                                        && (nextStep.status == .inProgress || nextStep.status == .pending)
                                    if isNextLiveTail { break }
                                    end += 1
                                }
                                if end - idx > 1 && end - idx < total - start {
                                    let key = "tools-" + (webGroup ? step.id : visibleSteps[end - 1].id)
                                    var summary = ToolGroupSummary()
                                    for member in visibleSteps[idx..<end] {
                                        if member.runCommand != nil || member.type == .runCommand { summary.commands += 1 }
                                        else if member.codeAction?.isUrlArtifact == true { summary.other = true }
                                        else if member.codeAction != nil || member.type == .codeAction { summary.edits += 1 }
                                        else if member.type == .subagentInvocation || member.subagent != nil { summary.subagents += 1 }
                                        else if member.type == .search { summary.searches += 1 }
                                        else if member.isExploration { summary.files += 1 }
                                        else { summary.other = true }
                                    }
                                    open = expandedEvidenceGroupIds.contains(key)
                                    rows.append(.toolGroup(key: key, summary: summary, expanded: open))
                                }
                            }
                        }
                        guard open else { continue }
                        let isLiveStep = isTrailing
                            && trailingWaitingStep == nil
                            && idx == total - 1
                            && (step.status == .inProgress || step.status == .pending)
                        rows.append(.evidenceStepRow(groupId: groupId, step: step, position: .middle, isLiveTail: isLiveStep))
                    }
                    if isTrailing, let waitingStep = trailingWaitingStep {
                        rows.append(.evidenceWaitingRow(groupId: groupId, step: waitingStep))
                        attachedWaitingRow = true
                    }
                    let railCount = rows.count - railStartIdx
                    for offset in 0..<railCount {
                        let pos: EvidenceRowPosition
                        if railCount == 1 {
                            pos = .only
                        } else if offset == 0 {
                            pos = .first
                        } else if offset == railCount - 1 {
                            pos = .last
                        } else {
                            pos = .middle
                        }
                        rows[railStartIdx + offset] = withRailPosition(rows[railStartIdx + offset], pos)
                    }
                }
            }
        }
        if let waitingStep = trailingWaitingStep, !attachedWaitingRow {
            rows.append(
                .evidenceWaitingRow(
                    groupId: "waiting-\(waitingStep.cascadeId)",
                    step: waitingStep,
                    position: .only
                )
            )
        }
        return rows
    }
}

public extension Array where Element == CascadeStep {
    func resolveWorkedDurationSeconds(metadata: CascadeEvidenceGroupMetadata = .empty) -> Int {
        if let cached = metadata.cachedWorkedDurationSeconds, cached > 0 {
            return cached
        }
        var totalMs = 0
        var thinkSec = 0.0
        var firstValidDate: Date? = nil
        var lastValidDate: Date? = nil
        for step in self {
            if let ms = step.runCommand?.durationMs {
                totalMs += ms
            }
            if let t = step.plannerResponse?.thinkingDurationSeconds {
                thinkSec += t
            }
            if step.createdAt.timeIntervalSince1970 > 1_000_000_000 {
                if firstValidDate == nil { firstValidDate = step.createdAt }
                lastValidDate = step.createdAt
            }
        }
        let sumSec = (totalMs / 1000) + Int(thinkSec) + metadata.absorbedThinkingSeconds
        let spanStart = metadata.startedAt ?? firstValidDate
        let spanEnd = metadata.endedAt ?? lastValidDate
        let timeDiffSec: Int
        if let spanStart, let spanEnd, spanEnd > spanStart {
            timeDiffSec = Swift.max(0, Int(spanEnd.timeIntervalSince(spanStart)))
        } else {
            timeDiffSec = 0
        }
        return Swift.max(1, Swift.max(sumSec, timeDiffSec))
    }
}

/// Shared title placeholder detection and step-based title derivation (1:1 parity with KMP `CascadeSummaryTitleResolver`).
public enum CascadeSummaryTitleResolver {
    public static let placeholderTitle: String = "New Conversation"
    public static let untitledFallback: String = "Untitled conversation"

    public static func isPlaceholderTitle(_ title: String?) -> Bool {
        let trimmed = title?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
        return trimmed.isEmpty || trimmed.caseInsensitiveCompare(placeholderTitle) == .orderedSame
    }

    public static func cleanSingleLine(_ raw: String?) -> String? {
        guard let raw else { return nil }
        let collapsed = raw
            .replacingOccurrences(of: "\r", with: " ")
            .replacingOccurrences(of: "\n", with: " ")
            .split(whereSeparator: { $0 == " " || $0 == "\t" })
            .joined(separator: " ")
            .trimmingCharacters(in: .whitespacesAndNewlines)
        return collapsed.isEmpty ? nil : collapsed
    }

    public static func truncateTitle(_ text: String, maxLength: Int = 64) -> String {
        let trimmed = text.trimmingCharacters(in: .whitespacesAndNewlines)
        guard trimmed.count > maxLength else { return trimmed }
        let limit = max(1, maxLength - 1)
        return String(trimmed.prefix(limit)).trimmingCharacters(in: .whitespacesAndNewlines) + "…"
    }

    public static func deriveTitle(from steps: [CascadeStep], maxLength: Int = 64) -> String? {
        if let firstUser = steps.first(where: { $0.type == .userInput }),
           let firstPrompt = LongText.singleLinePreview(
               promptText: firstUser.userInput,
               userInputItems: firstUser.userInputItems
           ) ?? cleanSingleLine(firstUser.userInput) {
            return truncateTitle(firstPrompt, maxLength: maxLength)
        }
        if let rawTask = steps.first(where: { $0.type == .taskBoundary })?.taskBoundary?.taskName,
           let firstTask = cleanSingleLine(rawTask) {
            return truncateTitle(firstTask, maxLength: maxLength)
        }
        if let replyRaw = steps.first(where: { $0.type == .plannerResponse || $0.type == .notifyUser })?.plannerResponse?.response {
            for rawLine in replyRaw.components(separatedBy: .newlines) {
                let cleaned = rawLine.trimmingCharacters(in: CharacterSet(charactersIn: "#*-> \t\r"))
                if let single = cleanSingleLine(cleaned) {
                    return truncateTitle(single, maxLength: maxLength)
                }
            }
        }
        return nil
    }

    public static func cleanPreviewFirstLine(_ raw: String?, maxLength: Int = 140) -> String? {
        guard let raw, !raw.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty else { return nil }
        for rawLine in raw.components(separatedBy: .newlines) {
            let trimmed = rawLine.trimmingCharacters(in: .whitespacesAndNewlines)
            if trimmed.isEmpty || trimmed.hasPrefix("```") { continue }
            let stripped = trimmed
                .trimmingCharacters(in: CharacterSet(charactersIn: "#*->` \t\r"))
                .replacingOccurrences(of: "**", with: "")
                .replacingOccurrences(of: "__", with: "")
                .replacingOccurrences(of: "`", with: "")
                .trimmingCharacters(in: .whitespacesAndNewlines)
            if let single = cleanSingleLine(stripped) {
                return truncateTitle(single, maxLength: maxLength)
            }
        }
        return nil
    }

    /// Derives a single-line preview of the latest turn outcome from already-fetched `steps`
    /// (zero extra network requests — piggybacks on Smart Preload and chat visits).
    public static func deriveLastMessagePreview(from steps: [CascadeStep], maxLength: Int = 140) -> String? {
        guard !steps.isEmpty else { return nil }
        let turnTail: ArraySlice<CascadeStep>
        if let lastUserIdx = steps.lastIndex(where: { $0.type == .userInput }),
           lastUserIdx + 1 < steps.count {
            turnTail = steps[(lastUserIdx + 1)...]
        } else {
            turnTail = steps[...]
        }

        let lastError = turnTail.last(where: { $0.type == .errorMessage || $0.errorMessage != nil })
        let errorSummary: String? = lastError?.errorMessage.flatMap { err in
            cleanPreviewFirstLine(err.message, maxLength: maxLength)
                ?? cleanPreviewFirstLine(err.detail, maxLength: maxLength)
                ?? cleanPreviewFirstLine(err.errorCode, maxLength: maxLength)
        }
        if lastError != nil,
           let finalStep = turnTail.last,
           finalStep.type == .errorMessage || finalStep.status == .error,
           let errorSummary {
            let lower = errorSummary.lowercased()
            let prefixed = (lower.hasPrefix("failed") || errorSummary.hasPrefix("失败"))
                ? errorSummary
                : "Failed · \(errorSummary)"
            return truncateTitle(prefixed, maxLength: maxLength)
        }

        for step in turnTail.reversed() {
            if step.type == .notifyUser || step.type == .plannerResponse,
               let line = cleanPreviewFirstLine(step.plannerResponse?.response, maxLength: maxLength) {
                return line
            }
        }
        if let errorSummary {
            return truncateTitle("Failed · \(errorSummary)", maxLength: maxLength)
        }
        return nil
    }
}

/// Summary item emitted by `JetboxSubscribeToSummaries` and `GetAllCascadeTrajectories` (`UE01`, `UE03`, `UE04`, `UE13`).
public struct CascadeSummary: Codable, Sendable, Equatable, Identifiable {
    public var id: String { cascadeId }
    public var cascadeId: String
    public var title: String
    public var projectSlug: String
    public var workspaceUri: String
    public var branchName: String
    public var status: CortexStepStatus {
        didSet {
            if status != oldValue { wasRunningWhenHostWasLost = false }
        }
    }
    public var stepCount: Int
    public var currentStepIndex: Int
    public var totalSteps: Int
    /// 1970 when the computer sent no time. Shown with `PocketIonTime.agoOrNil`.
    public var updatedAt: Date
    public var statusSubtitle: String
    public var isPinned: Bool
    public var isArchived: Bool
    public var isUnread: Bool
    public var modelLabel: String
    public var pendingInteractionTitle: String?
    public var lastMessagePreview: String?
    public var totalAdditions: Int
    public var totalDeletions: Int
    public var isCloud: Bool
    public var cloudProjectId: String?
    public var localProjectId: String?
    public var originInstanceUuid: String?
    public var originHostName: String?
    public var lastUserViewTime: Date?
    public var permissionPreset: AgentPermissionPreset?
    public var hasResolvedTitle: Bool
    public var trajectoryId: String?
    public var pendingWaitingSteps: [CascadeStep]
    public var blockedSubagentCount: Int
    public var notFullyIdle: Bool
    public var hasActivity: Bool
    public var hasRunningSubagents: Bool
    public var backgroundTaskCount: Int
    public var hasAuthoritativeAnnotations: Bool
    public var hasExplicitStatus: Bool
    public var hasAuthoritativeActivityState: Bool
    /// It ran when its computer was lost, and the computer has not said since whether it still does.
    /// Home keeps such a row, everything else sees an idle conversation. Any new status ends it, and it is not saved.
    public internal(set) var wasRunningWhenHostWasLost = false

    /// The cloud answered with its latest conversations and this one is not among them, so it does not run.
    internal func withoutLostRun() -> CascadeSummary {
        var copy = self
        copy.wasRunningWhenHostWasLost = false
        return copy
    }

    public var needsTitleHydration: Bool {
        !hasResolvedTitle || CascadeSummaryTitleResolver.isPlaceholderTitle(title)
    }

    /// True when the main turn status itself is settled idle (`IDLE` / `UNSPECIFIED` / `DONE`).
    public var isIdleRunStatus: Bool {
        status == .done || status == .unspecified
    }

    /// True when the main LLM turn is idle with no active subagents, yet Antigravity reports
    /// active background work (`notFullyIdle` or `backgroundTaskCount > 0`), matching
    /// Antigravity Browser `v2.42.0` `Yn.isBackgroundWorking`.
    public var isBackgroundWorking: Bool {
        isIdleRunStatus && !hasRunningSubagents && (notFullyIdle || backgroundTaskCount > 0)
    }

    /// True when the main LLM turn or any child subagent is actively executing, matching
    /// Antigravity Browser `v2.42.0` `Yn.isWorking`.
    public var isActivelyWorking: Bool {
        status == .inProgress || status == .pending || hasRunningSubagents
    }

    /// True when this conversation counts as Running in lists, filters, widgets, and
    /// Dynamic Island / Live Activity (either main/subagent working OR background tasks running),
    /// excluding waiting/blocked/error/cancelled states.
    public var isEffectivelyRunning: Bool {
        status != .waiting
            && status != .blocked
            && status != .error
            && status != .cancelled
            && (isActivelyWorking || isBackgroundWorking)
    }

    /// A row that comes without a time has 1970 here and shows none.
    var hasKnownTime: Bool { updatedAt.timeIntervalSince1970 > 0 }

    /// A row that came without a time keeps the time that is known.
    mutating func keepTime(of known: CascadeSummary) {
        if !hasKnownTime { updatedAt = known.updatedAt }
    }

    /// Whether something happened here after `known`. Without two times to compare, the end of a run says so.
    func isLater(than known: CascadeSummary) -> Bool {
        if hasKnownTime && known.hasKnownTime { return updatedAt.timeIntervalSince(known.updatedAt) > 0.5 }
        func isRun(_ status: CortexStepStatus) -> Bool { status == .inProgress || status == .pending }
        return isRun(known.status) && hasExplicitStatus && !isRun(status)
    }

    /// Display count for `"N task(s) running"` when background tasks are active.
    public var effectiveRunningBackgroundTaskCount: Int {
        if status == .error || status == .cancelled { return 0 }
        if backgroundTaskCount > 0 { return backgroundTaskCount }
        return isBackgroundWorking ? 1 : 0
    }

    public init(
        cascadeId: String,
        title: String,
        projectSlug: String = "",
        workspaceUri: String,
        branchName: String = "main",
        status: CortexStepStatus,
        stepCount: Int,
        currentStepIndex: Int = 1,
        totalSteps: Int = 7,
        updatedAt: Date = Date(),
        statusSubtitle: String = "",
        isPinned: Bool = false,
        isArchived: Bool = false,
        isUnread: Bool = false,
        modelLabel: String = "Gemini 3.1 Pro",
        pendingInteractionTitle: String? = nil,
        lastMessagePreview: String? = nil,
        totalAdditions: Int = 0,
        totalDeletions: Int = 0,
        isCloud: Bool? = nil,
        cloudProjectId: String? = nil,
        localProjectId: String? = nil,
        originInstanceUuid: String? = nil,
        originHostName: String? = nil,
        lastUserViewTime: Date? = nil,
        permissionPreset: AgentPermissionPreset? = nil,
        hasResolvedTitle: Bool? = nil,
        trajectoryId: String? = nil,
        pendingWaitingSteps: [CascadeStep] = [],
        blockedSubagentCount: Int = 0,
        notFullyIdle: Bool = false,
        hasActivity: Bool = false,
        hasRunningSubagents: Bool = false,
        backgroundTaskCount: Int = 0,
        hasAuthoritativeAnnotations: Bool = false,
        hasExplicitStatus: Bool = true,
        hasAuthoritativeActivityState: Bool = false
    ) {
        self.cascadeId = cascadeId
        self.title = title
        self.projectSlug = projectSlug
        self.workspaceUri = workspaceUri
        self.branchName = branchName
        self.status = status
        self.stepCount = stepCount
        self.currentStepIndex = currentStepIndex
        self.totalSteps = totalSteps
        self.updatedAt = updatedAt
        self.statusSubtitle = statusSubtitle.isEmpty ? status.displayBadgeText : statusSubtitle
        self.isPinned = isPinned
        self.isArchived = isArchived
        self.isUnread = isUnread
        self.modelLabel = modelLabel
        self.pendingInteractionTitle = pendingInteractionTitle
        self.lastMessagePreview = lastMessagePreview
        self.totalAdditions = totalAdditions
        self.totalDeletions = totalDeletions
        self.isCloud = isCloud ?? AntigravityCloudDetector.isCloudWorkspaceURI(workspaceUri, cascadeId: cascadeId)
        self.cloudProjectId = cloudProjectId
        self.localProjectId = localProjectId
        self.originInstanceUuid = originInstanceUuid
        self.originHostName = originHostName
        self.lastUserViewTime = lastUserViewTime
        self.permissionPreset = permissionPreset
        self.hasResolvedTitle = hasResolvedTitle ?? !CascadeSummaryTitleResolver.isPlaceholderTitle(title)
        self.trajectoryId = trajectoryId
        self.pendingWaitingSteps = pendingWaitingSteps
        self.blockedSubagentCount = blockedSubagentCount
        self.notFullyIdle = notFullyIdle
        self.hasActivity = hasActivity
        self.hasRunningSubagents = hasRunningSubagents
        self.backgroundTaskCount = max(0, backgroundTaskCount)
        self.hasAuthoritativeAnnotations = hasAuthoritativeAnnotations
        self.hasExplicitStatus = hasExplicitStatus
        self.hasAuthoritativeActivityState = hasAuthoritativeActivityState
    }

    private enum CodingKeys: String, CodingKey {
        case cascadeId
        case title
        case projectSlug
        case workspaceUri
        case branchName
        case status
        case stepCount
        case currentStepIndex
        case totalSteps
        case updatedAt
        case statusSubtitle
        case isPinned
        case isArchived
        case isUnread
        case modelLabel
        case pendingInteractionTitle
        case lastMessagePreview
        case totalAdditions
        case totalDeletions
        case isCloud
        case cloudProjectId
        case localProjectId
        case originInstanceUuid
        case originHostName
        case lastUserViewTime
        case permissionPreset
        case hasResolvedTitle
        case trajectoryId
        case pendingWaitingSteps
        case blockedSubagentCount
        case notFullyIdle
        case hasActivity
        case hasRunningSubagents
        case backgroundTaskCount
    }

    public init(from decoder: Decoder) throws {
        let container = try decoder.container(keyedBy: CodingKeys.self)
        let cid = try container.decode(String.self, forKey: .cascadeId)
        let wsUri = try container.decode(String.self, forKey: .workspaceUri)
        let decodedStatus = try container.decode(CortexStepStatus.self, forKey: .status)
        let rawSub = try container.decodeIfPresent(String.self, forKey: .statusSubtitle) ?? ""
        let decodedTitle = try container.decode(String.self, forKey: .title)

        self.cascadeId = cid
        self.title = decodedTitle
        self.projectSlug = try container.decodeIfPresent(String.self, forKey: .projectSlug) ?? ""
        self.workspaceUri = wsUri
        self.branchName = try container.decodeIfPresent(String.self, forKey: .branchName) ?? "main"
        self.status = decodedStatus
        self.stepCount = try container.decodeIfPresent(Int.self, forKey: .stepCount) ?? 0
        self.currentStepIndex = try container.decodeIfPresent(Int.self, forKey: .currentStepIndex) ?? 1
        self.totalSteps = try container.decodeIfPresent(Int.self, forKey: .totalSteps) ?? 7
        self.updatedAt = try container.decodeIfPresent(Date.self, forKey: .updatedAt) ?? Date(timeIntervalSince1970: 0)
        self.statusSubtitle = rawSub.isEmpty ? decodedStatus.displayBadgeText : rawSub
        self.isPinned = try container.decodeIfPresent(Bool.self, forKey: .isPinned) ?? false
        self.isArchived = try container.decodeIfPresent(Bool.self, forKey: .isArchived) ?? false
        self.isUnread = try container.decodeIfPresent(Bool.self, forKey: .isUnread) ?? false
        self.modelLabel = try container.decodeIfPresent(String.self, forKey: .modelLabel) ?? "Gemini 3.1 Pro"
        self.pendingInteractionTitle = try container.decodeIfPresent(String.self, forKey: .pendingInteractionTitle)
        self.lastMessagePreview = try container.decodeIfPresent(String.self, forKey: .lastMessagePreview)
        self.totalAdditions = try container.decodeIfPresent(Int.self, forKey: .totalAdditions) ?? 0
        self.totalDeletions = try container.decodeIfPresent(Int.self, forKey: .totalDeletions) ?? 0
        self.isCloud = try container.decodeIfPresent(Bool.self, forKey: .isCloud)
            ?? AntigravityCloudDetector.isCloudWorkspaceURI(wsUri, cascadeId: cid)
        self.cloudProjectId = try container.decodeIfPresent(String.self, forKey: .cloudProjectId)
        self.localProjectId = try container.decodeIfPresent(String.self, forKey: .localProjectId)
        self.originInstanceUuid = try container.decodeIfPresent(String.self, forKey: .originInstanceUuid)
        self.originHostName = try container.decodeIfPresent(String.self, forKey: .originHostName)
        self.lastUserViewTime = try container.decodeIfPresent(Date.self, forKey: .lastUserViewTime)
        self.permissionPreset = try container.decodeIfPresent(AgentPermissionPreset.self, forKey: .permissionPreset)
        self.hasResolvedTitle = try container.decodeIfPresent(Bool.self, forKey: .hasResolvedTitle)
            ?? !CascadeSummaryTitleResolver.isPlaceholderTitle(decodedTitle)
        self.trajectoryId = try container.decodeIfPresent(String.self, forKey: .trajectoryId)
        self.pendingWaitingSteps = try container.decodeIfPresent([CascadeStep].self, forKey: .pendingWaitingSteps) ?? []
        self.blockedSubagentCount = try container.decodeIfPresent(Int.self, forKey: .blockedSubagentCount) ?? 0
        self.notFullyIdle = try container.decodeIfPresent(Bool.self, forKey: .notFullyIdle) ?? false
        self.hasActivity = try container.decodeIfPresent(Bool.self, forKey: .hasActivity) ?? false
        self.hasRunningSubagents = try container.decodeIfPresent(Bool.self, forKey: .hasRunningSubagents) ?? false
        self.backgroundTaskCount = max(0, try container.decodeIfPresent(Int.self, forKey: .backgroundTaskCount) ?? 0)
        self.hasAuthoritativeAnnotations = false
        self.hasExplicitStatus = true
        self.hasAuthoritativeActivityState = false
    }
}

public enum WaitingInteractionPreviewFormatter {
    public static func formatPreview(step: CascadeStep, includeSubagentRole: Bool = true) -> String? {
        let req = step.effectiveRequestedInteraction ?? step.requestedInteraction
        let base: String? = {
            if let s = step.runCommand?.proposedCommandLine?.trimmingCharacters(in: .whitespacesAndNewlines), !s.isEmpty { return s }
            if let s = step.runCommand?.commandLine.trimmingCharacters(in: .whitespacesAndNewlines), !s.isEmpty { return s }
            if let s = req?.runCommand?.proposedCommandLine.trimmingCharacters(in: .whitespacesAndNewlines), !s.isEmpty { return s }
            if let s = req?.askQuestion?.question.trimmingCharacters(in: .whitespacesAndNewlines), !s.isEmpty { return s }
            if let perm = req?.permission {
                let lowerAction = perm.action.trimmingCharacters(in: .whitespacesAndNewlines).lowercased()
                let desc = perm.actionDescription?.trimmingCharacters(in: .whitespacesAndNewlines).nilIfEmpty
                let pattern = perm.suggestedPersistPattern?.trimmingCharacters(in: .whitespacesAndNewlines).nilIfEmpty
                let targetRaw = perm.target.trimmingCharacters(in: .whitespacesAndNewlines)
                let target = (!targetRaw.isEmpty && targetRaw != "*") ? targetRaw : nil
                if lowerAction == "execute_url" {
                    let hostOrUrl = pattern ?? target ?? perm.reason?.trimmingCharacters(in: .whitespacesAndNewlines).nilIfEmpty
                    let headline = desc ?? "Allow executing actions on this URL?"
                    return hostOrUrl.map { "\(headline) (\($0))" } ?? headline
                }
                if let desc, let target { return "\(desc) · \(target)" }
                if let desc { return desc }
                if let target { return "\(perm.action)(\(target))" }
                return perm.action
            }
            if let eu = req?.executeUrl {
                let domain = eu.domain.trimmingCharacters(in: .whitespacesAndNewlines)
                if !domain.isEmpty { return "Allow executing actions on \(domain)" }
                let url = eu.url.trimmingCharacters(in: .whitespacesAndNewlines)
                if !url.isEmpty { return url }
            }
            if let s = req?.filePermission?.absolutePathUri.trimmingCharacters(in: .whitespacesAndNewlines), !s.isEmpty { return s }
            if let s = req?.mcpToolName?.trimmingCharacters(in: .whitespacesAndNewlines), !s.isEmpty { return s }
            if let s = req?.rawSummary?.trimmingCharacters(in: .whitespacesAndNewlines), !s.isEmpty { return s }
            if let s = step.fallbackSummary?.trimmingCharacters(in: .whitespacesAndNewlines), !s.isEmpty { return s }
            return nil
        }()
        guard let base else { return nil }
        if includeSubagentRole,
           let role = step.subagentRole?.trimmingCharacters(in: .whitespacesAndNewlines),
           !role.isEmpty {
            return "\(role) · \(base)"
        }
        return base
    }
}

private extension String {
    var nilIfEmpty: String? { isEmpty ? nil : self }
}
