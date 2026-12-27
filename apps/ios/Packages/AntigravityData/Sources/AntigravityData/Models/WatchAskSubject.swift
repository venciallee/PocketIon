import Foundation

/// What an approval is about, when it is not a command. The Watch has the words for each.
public enum WatchAskKind: String, ResilientStringEnum, CaseIterable {
    case file, folder, webPage, terminalInput, download
    case tool, upload, browser, workflow, deployment, extensionAction
    /// It brings its own question.
    case other

    public static var unknownFallback: WatchAskKind { .other }
}

/// Sent beside `WatchPendingApproval.isWholeCommand`, which stays false for these: an older Watch app would call a
/// file a command.
public struct WatchAskSubject: Codable, Sendable, Equatable, Hashable {
    public var kind: WatchAskKind
    /// The file of a download, or the site of a browser action.
    public var name: String?
    /// Everything that would be allowed is in the text. Only then the Watch may offer Allow.
    public var isWhole: Bool

    public init(kind: WatchAskKind, name: String? = nil, isWhole: Bool = false) {
        self.kind = kind
        self.name = name
        self.isWhole = isWhole
    }

    /// `nil` when the request has to say it itself.
    func question(_ language: AppLanguage) -> String? {
        switch kind {
        case .file: return PocketIonWords.allowPath(language)
        case .folder: return PocketIonWords.allowFolder(language)
        case .webPage: return PocketIonWords.allowWebPage(language)
        case .terminalInput: return PocketIonWords.allowInput(language)
        case .download: return name.map { PocketIonWords.allowDownload($0, language) }
        case .tool: return PocketIonWords.allowTool(language)
        case .upload: return PocketIonWords.allowUpload(language)
        case .browser: return name.map { PocketIonWords.allowBrowser($0, language) }
        case .workflow: return PocketIonWords.allowWorkflow(language)
        case .deployment: return PocketIonWords.allowDeployment(language)
        case .extensionAction: return PocketIonWords.allowExtension(language)
        case .other: return nil
        }
    }
}

/// Turns a request into what the Watch shows of it: in the list, on the page and in the notification.
public enum WatchAskProjector {
    public struct Ask: Sendable, Equatable {
        public let subject: WatchAskSubject
        /// What would be allowed. `nil` when the request doesn't say.
        public let text: String?
        /// The question in the request's own words, for `.other`.
        public let question: String?
    }

    /// The command that would run, whole. `nil` when the request is about something else, also when it belongs to a
    /// command: input for one is not the command.
    public static func command(in step: CascadeStep?) -> String? {
        guard let step else { return nil }
        let request = step.effectiveRequestedInteraction
        if let kind = request?.kind, ![.runCommand, .permission, .approvalInteraction].contains(kind) { return nil }
        // Leaving the sandbox, or a file that a command wants, is more than running it.
        if request?.kind == .permission, trimmed(request?.permission?.action)?.lowercased() != "command" { return nil }
        return [step.runCommand?.proposedCommandLine, step.runCommand?.commandLine, request?.runCommand?.proposedCommandLine]
            .compactMap { $0 }
            .first { trimmed($0) != nil }
    }

    /// `nil` for a command and for a question to you.
    public static func ask(in step: CascadeStep?, _ language: AppLanguage) -> Ask? {
        guard let step, let request = step.effectiveRequestedInteraction else { return nil }
        switch request.kind {
        case .runCommand, .askQuestion, .elicitation: return nil
        case .filePermission: return path(request.filePermission, of: step)
        case .permission: return permission(request.permission, language)
        case .readUrlContent: return webPage(request.rawSummary)
        case .downloadUrl: return download(request.downloadUrl)
        case .sendCommandInput:
            // The iPhone keeps one text for it, and that may be the command's name instead of the input.
            return Ask(.terminalInput, request.rawSummary)
        case .mcp: return Ask(.tool, request.mcpToolName ?? request.rawSummary)
        case .browserUpload:
            let files = request.browserUpload.map { ($0.fileNames + ["→ \($0.origin)"]).joined(separator: "\n") }
            return Ask(.upload, files)
        case .workflowScript: return Ask(.workflow, request.workflowScript?.title)
        case .deploy: return Ask(.deployment, request.rawSummary)
        case .runExtensionCode: return Ask(.extensionAction, request.rawSummary)
        case .openBrowserUrl, .executeBrowserJavascript, .captureBrowserScreenshot, .clickBrowserPixel, .browserAction,
             .openBrowserSetup, .confirmBrowserSetup, .executeUrl:
            return Ask(.browser, request.rawSummary ?? request.executeUrl?.url, name: trimmed(request.executeUrl?.domain))
        case .approvalInteraction: return Ask(.other, request.rawSummary)
        }
    }

    private static func path(_ spec: FilePermissionInteractionSpec?, of step: CascadeStep) -> Ask {
        let path = ApprovalDisplayFormatter.abbreviateHomePath(spec?.absolutePathUri ?? "")
        let isFolder = spec?.isDirectory == true
        // What would be written into a file can't be seen here.
        let isRead = step.codeAction == nil && (step.viewFile != nil || readingSteps.contains(step.type))
        // The path itself says that it is outside of the project. Any other reason is for the iPhone, which shows it.
        let isExplained = trimmed(spec?.blockReason).map { $0.localizedCaseInsensitiveContains("outside") } ?? true
        return Ask(isFolder ? .folder : .file, path, isWhole: isRead && isExplained)
    }

    private static let readingSteps: Set<CortexStepType> = [.viewFile, .listDirectory, .viewContentChunk]
    private static let readingActions: Set<String> = ["read_file", "list_dir"]

    private static func permission(_ spec: PermissionInteractionSpec?, _ language: AppLanguage) -> Ask {
        guard let spec else { return Ask(.other, nil) }
        let title = ApprovalDisplayFormatter.permissionQuestionTitle(
            action: spec.action, fallbackDescription: spec.actionDescription, pluginName: spec.pluginName, language: language
        )
        let text = ApprovalDisplayFormatter.formattedPermissionTarget(action: spec.action, target: spec.target)
        let isPath = trimmed(spec.target).map { $0 != "*" } ?? false
        let isRead = readingActions.contains(trimmed(spec.action)?.lowercased() ?? "") && isPath && trimmed(spec.reason) == nil
        return Ask(.other, text, question: title, isWhole: isRead)
    }

    private static func webPage(_ address: String?) -> Ask {
        guard let address = trimmed(address), let url = URL(string: address), url.host?.isEmpty == false,
              ["https", "http"].contains(url.scheme?.lowercased() ?? ""),
              !address.contains("…"), !address.hasSuffix("...") else {
            return Ask(.webPage, address)
        }
        let isSecure = address.lowercased().hasPrefix("https://")
        return Ask(.webPage, isSecure ? String(address.dropFirst("https://".count)) : address, isWhole: true)
    }

    private static func download(_ spec: DownloadUrlInteractionSpec?) -> Ask {
        guard let spec, let file = trimmed(spec.fileName) else { return Ask(.other, spec?.url) }
        let host = trimmed(URL(string: spec.url)?.host)
        let folder = trimmed(spec.destinationFolder)
        let text = [host ?? trimmed(spec.origin), folder.map { "→ \($0)" }].compactMap { $0 }.joined(separator: "\n")
        return Ask(.download, text, name: file, isWhole: host != nil && folder != nil)
    }

    public static func trimmed(_ text: String?) -> String? {
        let text = text?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
        return text.isEmpty ? nil : text
    }
}

private extension WatchAskProjector.Ask {
    /// Without a text nothing is whole.
    init(_ kind: WatchAskKind, _ text: String?, name: String? = nil, question: String? = nil, isWhole: Bool = false) {
        let text = WatchAskProjector.trimmed(text)
        self.init(
            subject: WatchAskSubject(kind: kind, name: name, isWhole: isWhole && text != nil),
            text: text,
            question: question
        )
    }
}
