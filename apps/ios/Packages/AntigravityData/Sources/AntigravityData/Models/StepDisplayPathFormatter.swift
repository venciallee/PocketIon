import Foundation

/// Single-sentence process step presentation matching Antigravity desktop (`v2-ds-process-weight`).
/// When `monoCommandFallback` is non-nil (a `run_command` without `toolSummary`), the UI renders
/// `"Ran "` (zh `"运行 "`) followed by `monoCommandFallback` in mono.
public struct StepSentence: Equatable, Sendable {
    public let text: String
    public let monoCommandFallback: String?

    public init(text: String, monoCommandFallback: String? = nil) {
        self.text = text
        self.monoCommandFallback = monoCommandFallback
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
    /// zh `运行` / `读取` / `编辑` / `搜索` / `浏览` / `思考 Ns`) + the tool's summary/target.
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
                    if step.status == .inProgress || step.status == .pending {
                        return StepSentence(text: isChinese ? "正在监听 \(target)…" : "Watching \(target)…")
                    }
                    if cmd.isFailedExit { return StepSentence(text: isChinese ? "监听 \(target)" : "Watch \(target)") }
                    return StepSentence(text: isChinese ? "已监听 \(target)" : "Watched \(target)")
                }
                if step.status == .inProgress || step.status == .pending {
                    if step.toolAction != nil || cleanSummary.lowercased().hasPrefix("running ") { return StepSentence(text: cleanSummary) }
                    return StepSentence(text: isChinese ? "正在运行 \(cleanSummary)" : "Running \(cleanSummary)")
                }
                let verb = isChinese ? "运行" : "Ran"
                let lower = cleanSummary.lowercased()
                let alreadyPrefixed = isChinese
                    ? cleanSummary.hasPrefix("运行")
                    : (lower.hasPrefix("ran ") || lower == "ran")
                let sentence = alreadyPrefixed ? cleanSummary : "\(verb) \(cleanSummary)"
                return StepSentence(text: sentence)
            }
            let clean = sanitizeDisplayText(cmd.commandLine, workspacePath: workspacePath, isChinese: isChinese)
            let words = clean.split(whereSeparator: { $0.isWhitespace })
            let safe = words.prefix(while: { word in
                !word.contains("=") && !word.contains("://") && !word.hasPrefix("--") &&
                    !["-p", "-H", "-u", "&&", "||", "|", ";"].contains(String(word))
            }).joined(separator: " ")
            guard !safe.isEmpty else { return StepSentence(text: isChinese ? "终端操作" : "Terminal action") }
            let short = String(safe.prefix(32)) + (safe.count > 32 || safe != words.joined(separator: " ") ? "…" : "")
            let live = step.status == .inProgress || step.status == .pending
            let verb = live ? (isChinese ? "正在运行" : "Running") : (isChinese ? "运行" : "Ran")
            return StepSentence(text: "\(verb) \(short)", monoCommandFallback: short)
        }

        if let label = step.activityLabel, step.codeAction == nil {
            return StepSentence(text: sanitizeDisplayText(label, workspacePath: workspacePath, isChinese: isChinese))
        }
        if let ca = step.codeAction {
            let rawPath = ca.targetFileUri.isEmpty ? ca.fileName : ca.targetFileUri
            let cleanTarget = ca.hasResolvedFilePath
                ? cleanDisplayPath(rawPath, workspacePath: workspacePath)
                : ""
            let target = cleanTarget.isEmpty ? cleanDisplayPath(ca.fileName, workspacePath: workspacePath) : cleanTarget
            if target.isEmpty {
                return StepSentence(text: isChinese ? "编辑文件" : "Edited file")
            }
            return StepSentence(text: isChinese ? "编辑 \(target)" : "Edited \(target)")
        }

        if let vf = step.viewFile {
            if step.type == .listDirectory {
                let rawPath = vf.fileUri.isEmpty ? vf.fileName : vf.fileUri
                let target = cleanDisplayPath(rawPath, workspacePath: workspacePath)
                if target.isEmpty {
                    return StepSentence(text: isChinese ? "浏览工作区" : "Explored workspace")
                }
                return StepSentence(text: isChinese ? "浏览 \(target)" : "Explored \(target)")
            }
            if let agentLabel = formatAgentStepFileLabel(vf.fileUri, isChinese: isChinese) {
                return StepSentence(text: agentLabel)
            }
            let rawPath = vf.fileUri.isEmpty ? vf.fileName : vf.fileUri
            let cleanTarget = cleanDisplayPath(rawPath, workspacePath: workspacePath)
            let target = cleanTarget.isEmpty ? cleanDisplayPath(vf.fileName, workspacePath: workspacePath) : cleanTarget
            if target.isEmpty {
                return StepSentence(text: isChinese ? "读取文件" : "Read file")
            }
            return StepSentence(text: isChinese ? "读取 \(target)" : "Read \(target)")
        }

        if let sc = step.search {
            let cleanQuery = sanitizeDisplayText(
                sc.query.trimmingCharacters(in: .whitespacesAndNewlines),
                workspacePath: workspacePath,
                isChinese: isChinese
            )
            if cleanQuery.isEmpty {
                return StepSentence(text: isChinese ? "搜索工作区" : "Searched workspace")
            }
            return StepSentence(text: isChinese ? "搜索 \(cleanQuery)" : "Searched \(cleanQuery)")
        }

        if step.type == .readUrlContent {
            let rawUrl = step.plannerResponse?.response.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
            let cleanUrl = sanitizeDisplayText(rawUrl, workspacePath: workspacePath, isChinese: isChinese)
            if cleanUrl.isEmpty {
                return StepSentence(text: isChinese ? "读取网页" : "Read web page")
            }
            return StepSentence(text: isChinese ? "读取 \(cleanUrl)" : "Read \(cleanUrl)")
        }

        if step.type == .browserSubagent {
            let raw = (step.plannerResponse?.response ?? step.displayToolSummary ?? "")
                .trimmingCharacters(in: .whitespacesAndNewlines)
            let clean = sanitizeDisplayText(raw, workspacePath: workspacePath, isChinese: isChinese)
            if clean.isEmpty {
                return StepSentence(text: isChinese ? "浏览网页" : "Explored web page")
            }
            return StepSentence(text: isChinese ? "浏览 \(clean)" : "Explored \(clean)")
        }

        if let thinking = step.plannerResponse?.thinking?.trimmingCharacters(in: .whitespacesAndNewlines),
           !thinking.isEmpty {
            let seconds = Int(step.plannerResponse?.thinkingDurationSeconds ?? 0)
            if seconds > 0 {
                return StepSentence(text: isChinese ? "思考 \(seconds)s" : "Thought for \(seconds)s")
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
            return StepSentence(text: cleanSummary)
        }

        return StepSentence(text: isChinese ? "执行工具" : "Ran tool")
    }

    /// Formats a single-string label for an agent brain step file (`"Read output.txt · step 52"`).
    public static func formatAgentStepFileLabel(
        _ raw: String,
        isChinese: Bool = false
    ) -> String? {
        guard let ref = parseAgentStepFile(raw) else { return nil }
        if ref.fileName == "output.txt" { return isChinese ? "读取之前命令的输出" : "Read an earlier command’s output" }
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
