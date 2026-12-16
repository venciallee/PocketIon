import Foundation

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

        guard let brainIdx = components.firstIndex(where: { $0.lowercased() == "brain" }),
              brainIdx + 1 < components.count else {
            return nil
        }

        // Look for `steps/<number>/<filename>` after `brain/<id>`
        for idx in (brainIdx + 2)..<(components.count - 2) {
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
            verb = isChinese ? "列出" : "Listed"
        } else {
            verb = isChinese ? "读取" : "Read"
        }
        return (verb, target, nil, false)
    }

    /// Formats a single-string label for an agent brain step file (`"Read output.txt · step 52"`).
    public static func formatAgentStepFileLabel(
        _ raw: String,
        isChinese: Bool = false
    ) -> String? {
        guard let ref = parseAgentStepFile(raw) else { return nil }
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
