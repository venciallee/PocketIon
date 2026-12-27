import AntigravityData
import SwiftUI

private struct OpenToolDetailsKey: EnvironmentKey {
    static let defaultValue: (@MainActor (CascadeStep) -> Void)? = nil
}

extension EnvironmentValues {
    /// Opens a tool call or a web page the agent used. The conversation has the sheet, not the row: rows are reused.
    var openToolDetails: (@MainActor (CascadeStep) -> Void)? {
        get { self[OpenToolDetailsKey.self] }
        set { self[OpenToolDetailsKey.self] = newValue }
    }
}

/// What a tool call was given and gave back, or which web page was read. In the conversation it is one line. A call that
/// still runs when it is opened ends here too.
struct ToolDetailsSheetView: View {
    let store: AntigravitySessionStore
    let opened: CascadeStep
    let onClose: () -> Void

    var body: some View {
        ToolDetailsPage(
            step: store.currentStep(of: opened),
            workspacePath: store.activeSummary?.workspaceUri ?? store.selectedWorkspaceUri,
            onClose: onClose
        )
        .equatable()
    }
}

private struct ToolDetailsPage: View, Equatable {
    let step: CascadeStep
    let workspacePath: String?
    let onClose: () -> Void

    @Environment(\.appLanguage) private var lang
    @Environment(\.openURL) private var openURL
    @State private var didCopy = false
    @State private var copyResetTask: Task<Void, Never>?

    /// The conversation changes many times a second while the agent writes, this step seldom.
    nonisolated static func == (lhs: Self, rhs: Self) -> Bool {
        lhs.step == rhs.step && lhs.workspacePath == rhs.workspacePath
    }

    private var answer: String {
        step.plannerResponse?.response.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
    }

    private var address: URL? {
        guard step.mcpToolCall == nil, answer.isWebAddress else { return nil }
        return URL(string: answer)
    }

    private var arguments: String {
        let written = step.mcpToolCall?.argumentsPreview.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
        return written == "{}" ? "" : written
    }

    private var result: String {
        guard let mcp = step.mcpToolCall else { return address == nil ? answer : "" }
        return mcp.resultPreview?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
    }

    /// Only what the step says about its failure. The result of a failed call says it itself.
    private var failure: String {
        guard step.showsStepError else { return "" }
        let shown = step.resolveErrorPresentation()
        return [shown.headline, shown.detail]
            .compactMap { $0 }
            .filter { !$0.isEmpty && $0 != result && $0 != answer }
            .joined(separator: "\n")
    }

    private var state: String {
        if step.isRailFailed { return PocketIonConversationState.failed.word(lang) ?? "" }
        if step.isSkippedStep { return lang.t("Skipped", "已跳过") }
        if step.status == .inProgress || step.status == .pending { return PocketIonConversationState.running.word(lang) ?? "" }
        return PocketIonWords.finished(lang)
    }

    private var tool: String {
        guard let mcp = step.mcpToolCall else { return "" }
        return [mcp.pluginName, mcp.serverName, mcp.toolName]
            .compactMap { $0?.trimmingCharacters(in: .whitespacesAndNewlines) }
            .filter { !$0.isEmpty }
            .joined(separator: " · ")
    }

    private var copied: String {
        [tool, address?.absoluteString ?? "", arguments, result, failure]
            .filter { !$0.isEmpty }
            .joined(separator: "\n\n")
    }

    var body: some View {
        PocketIonModalSheet(
            .form,
            header: .title(
                step.stepSentence(workspacePath: workspacePath, isChinese: lang == .zhHans).text,
                subtitle: state
            ),
            action: .init(
                didCopy ? lang.t("Copied", "已复制") : lang.t("Copy", "复制"),
                systemImage: didCopy ? "checkmark" : "doc.on.doc",
                run: copy
            ),
            identifiers: .init(close: "btn-tool-details-close", action: "btn-tool-details-copy"),
            onClose: onClose
        ) {
            if !tool.isEmpty {
                section(lang.t("Tool", "工具"), tool)
            }
            if let address {
                PocketIonSheetSection(lang.t("Web page", "网页")) {
                    Button { openURL(address) } label: {
                        text(address.absoluteString, color: AntigravityTheme.accentPeriwinkle)
                    }
                    .buttonStyle(.plain)
                    .accessibilityHint(lang.t("Opens the page", "打开网页"))
                    .accessibilityIdentifier("btn-tool-details-open")
                }
            }
            if !arguments.isEmpty {
                section(lang.t("Input", "输入"), arguments)
            }
            if !failure.isEmpty {
                section(lang.t("Error", "错误"), failure, color: PocketIonAccentSlot.coral.textColor)
            }
            if !result.isEmpty {
                section(
                    lang.t("Output", "输出"),
                    result,
                    color: step.isRailFailed ? PocketIonAccentSlot.coral.textColor : AntigravityTheme.inkReading
                )
            }
        }
        .onDisappear { copyResetTask?.cancel() }
        .accessibilityIdentifier("sheet-tool-details")
    }

    private func section(_ title: String, _ content: String, color: Color = AntigravityTheme.inkReading) -> some View {
        // In parts, of which only those in sight are laid out: a log has thousands of lines.
        let parts = LongTextViewerChunker.lineChunks(content)
        return PocketIonSheetSection(title) {
            if parts.count > 1 {
                ForEach(parts) { part in
                    lines(part.text, color: color)
                        .textSelection(.enabled)
                        .padding(.horizontal, PocketIonSpec.Distance.inset)
                        .padding(.top, part.id == parts.first?.id ? PocketIonSpacing.s10 : 0)
                        .padding(.bottom, part.id == parts.last?.id ? PocketIonSpacing.s10 : 0)
                }
            } else {
                text(content, color: color).textSelection(.enabled)
            }
        }
    }

    private func text(_ content: String, color: Color) -> some View {
        lines(content, color: color)
            .pocketIonSheetRow(lines: 1, hasIcon: false)
    }

    private func lines(_ content: String, color: Color) -> some View {
        Text(content)
            .pocketIonFont(.monoRegular)
            .foregroundStyle(color)
            .multilineTextAlignment(.leading)
            .fixedSize(horizontal: false, vertical: true)
            .frame(maxWidth: .infinity, alignment: .leading)
    }

    private func copy() {
        MarkdownClipboardHelper.copyText(copied)
        didCopy = true
        copyResetTask?.cancel()
        copyResetTask = Task {
            do {
                try await Task.sleep(for: .seconds(PocketIonSpec.Wait.say))
                didCopy = false
            } catch {
                return // Copied again, or closed.
            }
        }
    }
}
