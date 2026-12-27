import Foundation

/// Single-sentence process step presentation matching Steps v4 (`v2-ds-steps-rail`).
///
/// Structured into `verb` (grey 400 / body 500 live), `objectText` (one step brighter 500;
/// monospace `0.9em` ONLY when `monoCommandFallback` is non-nil), and optional `metaSuffix` (muted).
/// `text` always holds the complete flat sentence for accessibility, full-screen titles, and tests.
public struct StepSentence: Equatable, Sendable {
    public let text: String
    public let monoCommandFallback: String?
    public let verb: String
    public let objectText: String?
    public let metaSuffix: String?
    /// The agent's own words, read out as one sentence and not in the parts they are drawn in.
    public let isSummary: Bool

    public init(
        text: String,
        monoCommandFallback: String? = nil,
        verb: String? = nil,
        objectText: String? = nil,
        metaSuffix: String? = nil,
        isSummary: Bool = false
    ) {
        self.text = text
        self.monoCommandFallback = monoCommandFallback
        self.verb = verb ?? text
        self.objectText = objectText
        self.metaSuffix = metaSuffix
        self.isSummary = isSummary
    }

    public static func fromParts(
        verb: String,
        objectText: String? = nil,
        metaSuffix: String? = nil,
        monoCommandFallback: String? = nil
    ) -> StepSentence {
        let cleanObj = (objectText?.isEmpty == false) ? objectText : nil
        let cleanMeta = (metaSuffix?.isEmpty == false) ? metaSuffix : nil
        var joined = verb
        if let cleanObj {
            if !verb.isEmpty && !verb.hasSuffix(" ") {
                joined += " "
            }
            joined += cleanObj
        }
        if let cleanMeta {
            joined += cleanMeta
        }
        return StepSentence(
            text: joined,
            monoCommandFallback: monoCommandFallback,
            verb: verb,
            objectText: cleanObj,
            metaSuffix: cleanMeta
        )
    }

    /// A pull request, an issue, a branch or a file, as an agent names them in its own sentence.
    private static let nameInSummary = try? NSRegularExpression(
        pattern: #"\bPR #\d+|#\d+\b|\b(?:feat|feature|fix|bugfix|hotfix|chore|refactor|docs|test|perf|release)/[\w./-]*\w|"#
            + #"[\w@-][\w@./-]*\.[A-Za-z][A-Za-z0-9]{0,7}\b(?![./\w])"#
    )
    /// The words around a name are never shortened, so a long sentence stays in one piece and ends in "…".
    private static let longestAroundName = 28

    /// The agent's own sentence. The name in it stands out, like the one behind a verb of ours; `text` stays as it was.
    public static func fromSummary(_ summary: String) -> StepSentence {
        let whole = NSRange(summary.startIndex..., in: summary)
        guard let match = nameInSummary?.firstMatch(in: summary, range: whole),
              let name = Range(match.range, in: summary),
              name.lowerBound > summary.startIndex,
              summary[..<name.lowerBound].hasSuffix(" ")
        else { return StepSentence(text: summary) }
        let before = summary[..<name.lowerBound].dropLast()
        let after = summary[name.upperBound...]
        guard !before.isEmpty, before.count + after.count <= longestAroundName else { return StepSentence(text: summary) }
        return StepSentence(
            text: summary,
            verb: String(before),
            objectText: String(summary[name]),
            metaSuffix: after.isEmpty ? nil : String(after),
            isSummary: true
        )
    }
}

/// Parsed metadata for an Antigravity agent step file under `…/brain/<id>/…/steps/<N>/<file>`.
public struct AgentStepFileReference: Equatable, Sendable {
    public let fileName: String
    public let stepNumber: Int

    public init(fileName: String, stepNumber: Int) {
        self.fileName = fileName
        self.stepNumber = stepNumber
    }
}

/// Shared display-path formatting and sanitization for chat process rows, tool summaries,
/// and command lines.
///
/// Rules (matching `v2-ds-process-weight`):
/// - Never render a raw `file://` URL or a `/Users/<name>` / `/home/<name>` home path.
/// - Workspace files render relative to the workspace root.
/// - Files outside the workspace collapse the user's home prefix to `~/…`.
/// - Agent brain step files (`…/brain/<id>/…/steps/52/output.txt`) render as
///   `"Read output.txt · step 52"` (zh: `"读取 output.txt · 第 52 步"`).
public enum StepDisplayPathFormatter {

    /// Strips `file://`, percent-decodes, relativizes against `workspacePath` when inside
    /// the workspace, and collapses `/Users/<name>/` or `/home/<name>/` to `~/`.
    public static func cleanDisplayPath(
        _ raw: String,
        workspacePath: String? = nil
    ) -> String {
        let stripped = stripFileSchemeAndDecode(raw)
        guard !stripped.isEmpty else { return "" }

        if let workspacePath {
            let cleanWorkspace = stripFileSchemeAndDecode(workspacePath).trimmingTrailingSlashes()
            if !cleanWorkspace.isEmpty {
                if stripped == cleanWorkspace {
                    return "."
                }
                let prefix = cleanWorkspace + "/"
                if stripped.hasPrefix(prefix) {
                    return String(stripped.dropFirst(prefix.count))
                }
            }
        }

        return collapseHomeDirectoryPrefix(stripped)
    }

    /// Steps v4 "Names, not paths": extracts the bare file name (or `dir/` for folders) from any
    /// path, including paths outside the workspace or home directory (e.g. `/tmp/worktree/.../bucket.go`
    /// -> `bucket.go`). Full paths remain in detail sheets via `cleanDisplayPath`.
    public static func shortDisplayName(
        _ raw: String,
        isDirectory: Bool = false
    ) -> String {
        let stripped = stripFileSchemeAndDecode(raw).trimmingCharacters(in: .whitespacesAndNewlines)
        guard !stripped.isEmpty else { return "" }
        var trimmed = stripped
        while trimmed.count > 1 && (trimmed.hasSuffix("/") || trimmed.hasSuffix("\\")) {
            trimmed.removeLast()
        }
        if trimmed == "/" || trimmed == "\\" { return "/" }
        if trimmed == "." { return isDirectory ? "./" : "." }
        let base: String
        if let lastSep = trimmed.lastIndex(where: { $0 == "/" || $0 == "\\" }) {
            base = String(trimmed[trimmed.index(after: lastSep)...]).trimmingCharacters(in: .whitespacesAndNewlines)
        } else {
            base = trimmed
        }
        guard !base.isEmpty else { return "" }
        return isDirectory ? "\(base)/" : base
    }

    /// Extracts just the host name from a URL for Steps v4 web-read rows
    /// (e.g. `https://docs.github.com/en/rest/issues` -> `docs.github.com`).
    public static func shortHostName(_ rawUrl: String) -> String {
        let trimmed = rawUrl.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmed.isEmpty else { return "" }
        let afterScheme: Substring
        if let range = trimmed.range(of: "://") {
            afterScheme = trimmed[range.upperBound...]
        } else {
            afterScheme = Substring(trimmed)
        }
        let authority: Substring
        if let sep = afterScheme.firstIndex(where: { $0 == "/" || $0 == "?" || $0 == "#" }) {
            authority = afterScheme[..<sep]
        } else {
            authority = afterScheme
        }
        let withoutUser: Substring
        if let at = authority.lastIndex(of: "@") {
            withoutUser = authority[authority.index(after: at)...]
        } else {
            withoutUser = authority
        }
        let host: String
        if withoutUser.hasPrefix("[") {
            host = String(withoutUser)
        } else if let colon = withoutUser.firstIndex(of: ":") {
            host = String(withoutUser[..<colon])
        } else {
            host = String(withoutUser)
        }
        let cleaned = host.trimmingCharacters(in: .whitespacesAndNewlines)
        return cleaned.isEmpty ? trimmed : cleaned
    }

    /// Formats a concise output-source step sentence for reading an earlier command's `output.txt`
    /// on the Steps v4 rail (matching live/done tense).
    public static func outputSourceSentence(
        source: String,
        isLive: Bool = false,
        isChinese: Bool = false
    ) -> StepSentence {
        let cleanSource = source.trimmingCharacters(in: .whitespacesAndNewlines)
        if isChinese {
            let verb = isLive ? "正在读取" : "读取"
            return StepSentence.fromParts(verb: verb, objectText: cleanSource, metaSuffix: " 的输出")
        }
        let verb = isLive ? "Reading the output of" : "Read the output of"
        return StepSentence.fromParts(verb: verb, objectText: cleanSource)
    }

    /// O(1) lookup variant backed by a precomputed `stepIndex -> CascadeStep` map for list rendering.
    public static func outputSource(for step: CascadeStep, stepsByIndex: [Int: CascadeStep]) -> String? {
        guard step.activityLabel == nil, let uri = step.viewFile?.fileUri, let ref = parseAgentStepFile(uri),
              ref.fileName == "output.txt", ref.stepNumber < step.stepIndex,
              let source = stepsByIndex[ref.stepNumber],
              source.cascadeId == step.cascadeId,
              let command = source.runCommand else { return nil }
        let words = command.commandLine.split(whereSeparator: { $0.isWhitespace })
        guard let program = words.first else { return nil }
        let name = String(program.split(separator: "/").last ?? program)
        guard name.allSatisfy({ $0.isLetter || $0.isNumber || "._-".contains($0) }) else { return nil }
        if ["go", "git", "gh", "swift", "npm", "cargo"].contains(name),
           words.count > 1, words[1].allSatisfy({ $0.isLetter || $0 == "-" }), !words[1].hasPrefix("-") {
            return String("\(name) \(words[1])".prefix(32))
        }
        return String(name.prefix(32))
    }

    /// Concise ask title for the amber `Waiting for you · <ask>` tail row on the Steps v4 rail.
    public static func waitingAskTitle(
        for step: CascadeStep,
        isChinese: Bool = false
    ) -> String {
        let req = step.effectiveRequestedInteraction
        switch req?.kind {
        case .runCommand:
            return isChinese ? "运行命令" : "Run a command"
        case .filePermission:
            return isChinese ? "访问文件" : "File access"
        case .permission:
            return permissionAskTitle(action: req?.permission?.action ?? "", isChinese: isChinese)
        case .mcp:
            return isChinese ? "调用 MCP 工具" : "Run an MCP tool"
        case .askQuestion, .elicitation:
            return isChinese ? "回答问题" : "Answer a question"
        case .executeUrl, .downloadUrl, .openBrowserUrl, .readUrlContent:
            return isChinese ? "打开网页" : "Open a URL"
        case .browserUpload:
            return isChinese ? "上传文件" : "Upload a file"
        case .workflowScript:
            return isChinese ? "运行工作流" : "Run a workflow"
        default:
            if step.type == .runCommand {
                return isChinese ? "运行命令" : "Run a command"
            }
            return isChinese ? "需要确认" : "Approve action"
        }
    }

    /// The line and the panel under it name the same thing: compare `ApprovalDisplayFormatter.permissionQuestionTitle`.
    private static func permissionAskTitle(action: String, isChinese: Bool) -> String {
        switch action.trimmingCharacters(in: .whitespacesAndNewlines).lowercased() {
        case "command", "unsandboxed":
            return isChinese ? "运行命令" : "Run a command"
        case "write_file", "edit_file":
            return isChinese ? "写入文件" : "Write a file"
        case "read_file":
            return isChinese ? "读取文件" : "Read a file"
        case "list_dir":
            return isChinese ? "访问文件夹" : "Open a folder"
        case "delete_file":
            return isChinese ? "删除文件" : "Delete a file"
        case "create_directory":
            return isChinese ? "创建文件夹" : "Create a folder"
        case "mcp", "mcp_tool", "use_mcp_tool", "mcp_tool_call":
            return isChinese ? "调用 MCP 工具" : "Run an MCP tool"
        case "read_url", "execute_url", "read_url_content":
            return isChinese ? "打开网页" : "Open a URL"
        default:
            return isChinese ? "授予权限" : "Grant permission"
        }
    }

    /// Detects an agent brain step artifact path (`…/brain/<id>/…/steps/<N>/<filename>`).
    public static func parseAgentStepFile(_ raw: String) -> AgentStepFileReference? {
        let stripped = stripFileSchemeAndDecode(raw)
        guard !stripped.isEmpty else { return nil }
        let components = stripped
            .split(separator: "/", omittingEmptySubsequences: true)
            .map(String.init)
        guard components.count >= 5 else { return nil }

        guard let brainIdx = components.firstIndex(where: { $0.lowercased() == "brain" }) else {
            return nil
        }

        // Look for `steps/<number>/<filename>` after `brain/<id>`.
        // Guard `searchStart < searchEnd` so paths ending near `brain/` (for example
        // `…/brain/<id>/implementation_plan.md`) never trap on an invalid Swift Range.
        let searchStart = brainIdx + 2
        let searchEnd = components.count - 2
        guard searchStart < searchEnd else {
            return nil
        }

        for idx in searchStart..<searchEnd {
            if components[idx].lowercased() == "steps",
               let stepNum = Int(components[idx + 1]),
               stepNum >= 0 {
                let fileName = components.last?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
                if !fileName.isEmpty {
                    return AgentStepFileReference(fileName: fileName, stepNumber: stepNum)
                }
            }
        }
        return nil
    }

    /// Formats a file read step (`view_file` / `list_dir`) according to the v2 process-layer rules.
    /// Returns `(verb, object, isAgentStepFile)` so callers can weight the verb `.regular` and
    /// object `.medium`.
    public static func formatReadStepParts(
        uri: String,
        fallbackFileName: String,
        isDirectory: Bool = false,
        workspacePath: String? = nil,
        isChinese: Bool = false
    ) -> (verb: String, object: String, metaSuffix: String?, isAgentStepFile: Bool) {
        if let agentRef = parseAgentStepFile(uri) {
            if agentRef.fileName == "output.txt" {
                return (isChinese ? "读取" : "Read", isChinese ? "之前命令的输出" : "an earlier command’s output", nil, true)
            }
            let verb = isChinese ? "读取" : "Read"
            let suffix = isChinese ? "第 \(agentRef.stepNumber) 步" : "step \(agentRef.stepNumber)"
            return (verb, agentRef.fileName, suffix, true)
        }
        let cleaned = cleanDisplayPath(uri, workspacePath: workspacePath)
        let target = cleaned.isEmpty
            ? cleanDisplayPath(fallbackFileName, workspacePath: workspacePath)
            : cleaned
        let verb: String
        if isDirectory {
            verb = isChinese ? "浏览" : "Explored"
        } else {
            verb = isChinese ? "读取" : "Read"
        }
        return (verb, target, nil, false)
    }

    /// Formats a step into one plain grey sentence (`v2-ds-process-weight` & `v2-ds-turn-expanded`):
    /// our verb (`Ran` / `Read` / `Edited` / `Searched` / `Explored` / `Thought for Ns`;
    /// zh `运行` / `读取` / `编辑` / `搜索` / `浏览` / `思考了 Ns`) + the tool's summary/target.
    /// Fallback when a `run_command` has no `toolSummary`: `"Ran "` + command in mono.
    public static func outputSource(for step: CascadeStep, steps: [CascadeStep]) -> String? {
        guard step.activityLabel == nil, let uri = step.viewFile?.fileUri, let ref = parseAgentStepFile(uri),
              ref.fileName == "output.txt", ref.stepNumber < step.stepIndex,
              let source = steps.last(where: { $0.cascadeId == step.cascadeId && $0.stepIndex == ref.stepNumber }),
              let command = source.runCommand else { return nil }
        let words = command.commandLine.split(whereSeparator: { $0.isWhitespace })
        guard let program = words.first else { return nil }
        let name = String(program.split(separator: "/").last ?? program)
        guard name.allSatisfy({ $0.isLetter || $0.isNumber || "._-".contains($0) }) else { return nil }
        if ["go", "git", "gh", "swift", "npm", "cargo"].contains(name),
           words.count > 1, words[1].allSatisfy({ $0.isLetter || $0 == "-" }), !words[1].hasPrefix("-") {
            return String("\(name) \(words[1])".prefix(32))
        }
        return String(name.prefix(32))
    }

    public static func stepSentence(
        for step: CascadeStep,
        workspacePath: String? = nil,
        isChinese: Bool = false
    ) -> StepSentence {
        if step.isErrorMessageStep {
            let presentation = step.resolveErrorPresentation()
            let singleLine = (presentation.headline ?? presentation.shortReason ?? presentation.detail)?
                .replacingOccurrences(of: "\r\n", with: " ")
                .replacingOccurrences(of: "\n", with: " ")
                .trimmingCharacters(in: .whitespacesAndNewlines)
            let cleanLine = (singleLine?.isEmpty == false) ? singleLine : nil
            let code = presentation.errorCode?.trimmingCharacters(in: .whitespacesAndNewlines)
            let cleanCode = (code?.isEmpty == false) ? code : nil
            let summary: String
            if let cleanCode, let cleanLine {
                summary = cleanLine.localizedCaseInsensitiveContains(cleanCode) ? cleanLine : "\(cleanCode) · \(cleanLine)"
            } else if let cleanLine {
                summary = cleanLine
            } else if let cleanCode {
                summary = isChinese ? "\(cleanCode) · 已重试的瞬时错误" : "\(cleanCode) · Transient error (retried)"
            } else {
                summary = isChinese ? "已重试的瞬时错误" : "Transient error (retried)"
            }
            return StepSentence(text: summary)
        }
        let isLive = step.status == .inProgress || step.status == .pending
        if let cmd = step.runCommand {
            if let rawSummary = (step.activityLabel ?? cmd.summary)?.trimmingCharacters(in: .whitespacesAndNewlines),
               !rawSummary.isEmpty, rawSummary != cmd.commandLine.trimmingCharacters(in: .whitespacesAndNewlines) {
                let cleanSummary = sanitizeDisplayText(
                    rawSummary,
                    workspacePath: workspacePath,
                    isChinese: isChinese
                )
                if cleanSummary.lowercased().hasPrefix("watch ") {
                    let target = cleanSummary.dropFirst(6)
                    if isLive {
                        return StepSentence(text: isChinese ? "正在监听 \(target)…" : "Watching \(target)…")
                    }
                    if cmd.isFailedExit { return StepSentence(text: isChinese ? "监听 \(target)" : "Watch \(target)") }
                    return StepSentence(text: isChinese ? "已监听 \(target)" : "Watched \(target)")
                }
                let firstScalar = cleanSummary.unicodeScalars.first
                let looksLikeFullSentence = firstScalar.map { $0.properties.isUppercase || $0.value >= 0x4E00 } ?? false
                if isLive {
                    if step.toolAction != nil || looksLikeFullSentence || cleanSummary.lowercased().hasPrefix("running ") {
                        return .fromSummary(cleanSummary)
                    }
                    return .fromSummary(isChinese ? "正在运行 \(cleanSummary)" : "Running \(cleanSummary)")
                }
                let verb = isChinese ? "运行" : "Ran"
                let lower = cleanSummary.lowercased()
                let alreadyPrefixed = isChinese
                    ? (cleanSummary.hasPrefix("运行") || looksLikeFullSentence)
                    : (lower.hasPrefix("ran ") || lower == "ran" || looksLikeFullSentence)
                let sentence = alreadyPrefixed ? cleanSummary : "\(verb) \(cleanSummary)"
                return .fromSummary(sentence)
            }
            let clean = sanitizeDisplayText(cmd.commandLine, workspacePath: workspacePath, isChinese: isChinese)
            let words = clean.split(whereSeparator: { $0.isWhitespace })
            let safe = words.prefix(while: { word in
                !word.contains("=") && !word.contains("://") && !word.hasPrefix("--") &&
                    !["-p", "-H", "-u", "&&", "||", "|", ";"].contains(String(word))
            }).joined(separator: " ")
            guard !safe.isEmpty else { return StepSentence(text: isChinese ? "终端操作" : "Terminal action") }
            let short = String(safe.prefix(32)) + (safe.count > 32 || safe != words.joined(separator: " ") ? "…" : "")
            let verb = isLive ? (isChinese ? "正在运行" : "Running") : (isChinese ? "运行" : "Ran")
            return StepSentence.fromParts(verb: verb, objectText: short, monoCommandFallback: short)
        }

        if let mcp = step.mcpToolCall {
            let server = mcp.serverName.trimmingCharacters(in: .whitespacesAndNewlines)
            let meta = server.isEmpty ? nil : " · \(server)"
            if let label = step.activityLabel {
                return .fromParts(
                    verb: sanitizeDisplayText(label, workspacePath: workspacePath, isChinese: isChinese),
                    metaSuffix: meta
                )
            }
            let verb = isLive ? (isChinese ? "正在运行" : "Running") : (isChinese ? "运行" : "Ran")
            let tool = mcp.toolName.trimmingCharacters(in: .whitespacesAndNewlines)
            return .fromParts(verb: verb, objectText: tool.isEmpty ? (isChinese ? "工具" : "tool") : tool, metaSuffix: meta)
        }

        if let label = step.activityLabel, step.codeAction == nil {
            return .fromSummary(sanitizeDisplayText(label, workspacePath: workspacePath, isChinese: isChinese))
        }
        if let ca = step.codeAction {
            let rawPath = ca.targetFileUri.isEmpty ? ca.fileName : ca.targetFileUri
            let shortName = ca.hasResolvedFilePath ? shortDisplayName(rawPath) : ""
            let target = shortName.isEmpty ? shortDisplayName(ca.fileName) : shortName
            let verb = isLive ? (isChinese ? "正在编辑" : "Editing") : (isChinese ? "编辑" : "Edited")
            if target.isEmpty {
                return StepSentence(text: isLive ? (isChinese ? "正在编辑文件" : "Editing file") : (isChinese ? "编辑文件" : "Edited file"))
            }
            return StepSentence.fromParts(verb: verb, objectText: target)
        }

        if let vf = step.viewFile {
            if step.type == .listDirectory {
                let rawPath = vf.fileUri.isEmpty ? vf.fileName : vf.fileUri
                let target = shortDisplayName(rawPath, isDirectory: true)
                let verb = isLive ? (isChinese ? "正在浏览" : "Exploring") : (isChinese ? "浏览" : "Explored")
                if target.isEmpty {
                    return StepSentence(text: isLive ? (isChinese ? "正在浏览项目" : "Exploring the project") : (isChinese ? "浏览项目" : "Explored the project"))
                }
                return StepSentence.fromParts(verb: verb, objectText: target)
            }
            if let ref = parseAgentStepFile(vf.fileUri) {
                if ref.fileName == "output.txt" {
                    let label: String
                    if isLive {
                        label = isChinese ? "正在读取之前命令的输出" : "Reading an earlier command’s output"
                    } else {
                        label = isChinese ? "读取之前命令的输出" : "Read an earlier command’s output"
                    }
                    return StepSentence(text: label)
                }
                let verb = isLive ? (isChinese ? "正在读取" : "Reading") : (isChinese ? "读取" : "Read")
                let meta = isChinese ? " · 第 \(ref.stepNumber) 步" : " · step \(ref.stepNumber)"
                return StepSentence.fromParts(verb: verb, objectText: ref.fileName, metaSuffix: meta)
            }
            let rawPath = vf.fileUri.isEmpty ? vf.fileName : vf.fileUri
            let shortName = shortDisplayName(rawPath)
            let target = shortName.isEmpty ? shortDisplayName(vf.fileName) : shortName
            let verb = isLive ? (isChinese ? "正在读取" : "Reading") : (isChinese ? "读取" : "Read")
            if target.isEmpty {
                return StepSentence(text: isLive ? (isChinese ? "正在读取文件" : "Reading file") : (isChinese ? "读取文件" : "Read file"))
            }
            return StepSentence.fromParts(verb: verb, objectText: target)
        }

        if let sc = step.search {
            let cleanQuery = sanitizeDisplayText(
                sc.query.trimmingCharacters(in: .whitespacesAndNewlines),
                workspacePath: workspacePath,
                isChinese: isChinese
            )
            if cleanQuery.isEmpty {
                return StepSentence(
                    text: isLive
                        ? (isChinese ? "正在搜索项目" : "Searching the project")
                        : (isChinese ? "搜索项目" : "Searched the project")
                )
            }
            let verb = isLive
                ? (isChinese ? "正在搜索" : "Searching for")
                : (isChinese ? "搜索" : "Searched for")
            return StepSentence.fromParts(verb: verb, objectText: "“\(cleanQuery)”")
        }

        if step.type == .readUrlContent {
            let rawUrl = step.plannerResponse?.response.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
            let host = shortHostName(rawUrl)
            let verb = isLive ? (isChinese ? "正在读取" : "Reading") : (isChinese ? "读取" : "Read")
            if host.isEmpty {
                return StepSentence(text: isLive ? (isChinese ? "正在读取网页" : "Reading web page") : (isChinese ? "读取网页" : "Read web page"))
            }
            return StepSentence.fromParts(verb: verb, objectText: host)
        }

        if step.type == .browserSubagent {
            let raw = (step.plannerResponse?.response ?? step.displayToolSummary ?? "")
                .trimmingCharacters(in: .whitespacesAndNewlines)
            let clean = raw.contains("://")
                ? shortHostName(raw)
                : sanitizeDisplayText(raw, workspacePath: workspacePath, isChinese: isChinese)
            let verb = isLive ? (isChinese ? "正在浏览" : "Exploring") : (isChinese ? "浏览" : "Explored")
            if clean.isEmpty {
                return StepSentence(text: isLive ? (isChinese ? "正在浏览网页" : "Exploring web page") : (isChinese ? "浏览网页" : "Explored web page"))
            }
            return StepSentence.fromParts(verb: verb, objectText: clean)
        }

        if let sub = step.subagent {
            let role = sub.role.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty
                ? (sub.typeName.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty
                    ? (isChinese ? "子 Agent" : "subagent")
                    : sub.typeName.trimmingCharacters(in: .whitespacesAndNewlines))
                : sub.role.trimmingCharacters(in: .whitespacesAndNewlines)
            let verb = isLive ? (isChinese ? "正在运行" : "Running") : (isChinese ? "运行" : "Ran")
            return StepSentence.fromParts(verb: verb, objectText: role)
        } else if step.type == .subagentInvocation {
            let verb = isLive ? (isChinese ? "正在运行" : "Running") : (isChinese ? "运行" : "Ran")
            return StepSentence.fromParts(verb: verb, objectText: isChinese ? "子 Agent" : "subagent")
        }

        if let thinking = step.plannerResponse?.thinking?.trimmingCharacters(in: .whitespacesAndNewlines),
           !thinking.isEmpty {
            if isLive {
                return StepSentence(text: isChinese ? "正在思考" : "Thinking")
            }
            let seconds = Int(step.plannerResponse?.thinkingDurationSeconds ?? 0)
            if seconds > 0 {
                let language: AppLanguage = isChinese ? .zhHans : .english
                return StepSentence(text: PocketIonWords.thoughtFor(PocketIonTime.took(seconds, language), language))
            }
            return StepSentence(text: isChinese ? "思考" : "Thought")
        }

        if let rawSummary = step.displayToolSummary?.trimmingCharacters(in: .whitespacesAndNewlines),
           !rawSummary.isEmpty {
            let cleanSummary = sanitizeDisplayText(
                rawSummary,
                workspacePath: workspacePath,
                isChinese: isChinese
            )
            return .fromSummary(cleanSummary)
        }

        return StepSentence(
            text: isLive
                ? (isChinese ? "正在执行工具" : "Running tool")
                : (isChinese ? "执行工具" : "Ran tool")
        )
    }

    /// Formats a single-string label for an agent brain step file (`"Read output.txt · step 52"`).
    public static func formatAgentStepFileLabel(
        _ raw: String,
        isChinese: Bool = false,
        isLive: Bool = false
    ) -> String? {
        guard let ref = parseAgentStepFile(raw) else { return nil }
        if ref.fileName == "output.txt" {
            if isLive {
                return isChinese ? "正在读取之前命令的输出" : "Reading an earlier command’s output"
            }
            return isChinese ? "读取之前命令的输出" : "Read an earlier command’s output"
        }
        if isLive {
            return isChinese
                ? "正在读取 \(ref.fileName) · 第 \(ref.stepNumber) 步"
                : "Reading \(ref.fileName) · step \(ref.stepNumber)"
        }
        return isChinese
            ? "读取 \(ref.fileName) · 第 \(ref.stepNumber) 步"
            : "Read \(ref.fileName) · step \(ref.stepNumber)"
    }

    /// Sanitizes any raw `file://` URLs or `/Users/<name>/…` / `/home/<name>/…` paths embedded
    /// inside a step title, tool summary, command line, or output line.
    public static func sanitizeDisplayText(
        _ text: String,
        workspacePath: String? = nil,
        isChinese: Bool = false
    ) -> String {
        let trimmed = text.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmed.isEmpty else { return text }

        // Whole-string agent brain step file URI/path -> "Read output.txt · step 52"
        if !trimmed.contains(" "), let agentLabel = formatAgentStepFileLabel(trimmed, isChinese: isChinese) {
            return agentLabel
        }

        let nsText = text as NSString
        let fullRange = NSRange(location: 0, length: nsText.length)
        let matches = inlinePathRegex.matches(in: text, options: [], range: fullRange)
        guard !matches.isEmpty else { return text }

        var result = text
        for match in matches.reversed() {
            guard let swiftRange = Range(match.range, in: result) else { continue }
            let token = String(result[swiftRange])
            let replacement: String
            if let agentLabel = formatAgentStepFileLabel(token, isChinese: isChinese),
               match.range.location == 0 && match.range.length == nsText.length {
                replacement = agentLabel
            } else {
                replacement = cleanDisplayPath(token, workspacePath: workspacePath)
            }
            result.replaceSubrange(swiftRange, with: replacement)
        }
        return result
    }

    // MARK: - Private Helpers

    private static let inlinePathRegex: NSRegularExpression = {
        // Matches `file:///...` or absolute home paths `/Users/<name>...` / `/home/<name>...`
        // stopping before whitespace or common delimiter quotes/brackets.
        let pattern = #"file://[^\s"'`<>)\]]+|(?<![A-Za-z0-9_~])/(?:Users|home)/[^/\s"'`<>)\]]+(?:/[^\s"'`<>)\]]*)?"#
        return try! NSRegularExpression(pattern: pattern, options: [.caseInsensitive])
    }()

    private static func stripFileSchemeAndDecode(_ raw: String) -> String {
        var s = raw.trimmingCharacters(in: .whitespacesAndNewlines)
        if s.lowercased().hasPrefix("file://") {
            s = String(s.dropFirst("file://".count))
        }
        if let decoded = s.removingPercentEncoding {
            s = decoded
        }
        return s
    }

    private static func collapseHomeDirectoryPrefix(_ path: String) -> String {
        for root in ["/Users/", "/home/"] {
            if path.hasPrefix(root) {
                let afterRoot = path.dropFirst(root.count)
                if let slashIdx = afterRoot.firstIndex(of: "/") {
                    let remainder = afterRoot[afterRoot.index(after: slashIdx)...]
                    return remainder.isEmpty ? "~" : "~/" + remainder
                } else if !afterRoot.isEmpty {
                    return "~"
                }
            }
        }
        return path
    }
}

private extension String {
    func trimmingTrailingSlashes() -> String {
        var copy = self
        while copy.count > 1 && copy.hasSuffix("/") {
            copy.removeLast()
        }
        return copy
    }
}

public extension CascadeStep {
    /// Single-sentence process description (`v2-ds-process-weight` & `v2-ds-turn-expanded`).
    func stepSentence(
        workspacePath: String? = nil,
        isChinese: Bool = false
    ) -> StepSentence {
        StepDisplayPathFormatter.stepSentence(
            for: self,
            workspacePath: workspacePath,
            isChinese: isChinese
        )
    }
}
