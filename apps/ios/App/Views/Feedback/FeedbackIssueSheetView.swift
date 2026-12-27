import SwiftUI
import AntigravityData
#if canImport(UIKit)
import UIKit
#endif

/// Full `/feedback` → GitHub Issue sheet (`v2-ds-feedback`):
/// - Composer (Bug|Idea segmented, Title, Details, Also included switches + Preview, Never included lock row)
/// - Preview page (exact title + Markdown body)
/// - Connect GitHub one-time Device Flow page (auto-posts on approval)
/// - Auto-dismisses and notifies caller on completion (direct API post or browser fallback) so
///   the composer draft clears immediately and an app-level toast confirms submission.
public struct FeedbackIssueSheetView: View {
    /// What opens inside the sheet, on top of the form.
    private enum Page: Hashable {
        case preview
        case connectGitHub
    }

    public let environment: FeedbackEnvironmentSnapshot
    public let language: AppLanguage
    public var onCompleted: (FeedbackSubmissionOutcome) -> Void
    public var onClose: () -> Void

    @Environment(\.openURL) private var openURL
    @State private var draft: FeedbackDraft
    @State private var path: [Page] = []
    @State private var isSubmitting: Bool = false
    @State private var activeError: FeedbackGitHubError? = nil
    @State private var deviceFlowCode: FeedbackDeviceFlowCode? = nil
    @State private var remainingSeconds: Int = 0
    @State private var copiedNotice: String? = nil
    @State private var authTask: Task<Void, Never>? = nil
    @State private var countdownTask: Task<Void, Never>? = nil
    /// GitHub has given a code and nobody has approved it yet. Going back then gives up on it.
    @State private var isAwaitingApproval = false
    private let initialTitle: String

    private var githubService: GitHubFeedbackService { GitHubFeedbackService.shared }

    public init(
        initialTitle: String? = nil,
        environment: FeedbackEnvironmentSnapshot,
        language: AppLanguage,
        onCompleted: @escaping (FeedbackSubmissionOutcome) -> Void = { _ in },
        onClose: @escaping () -> Void
    ) {
        self.environment = environment
        self.language = language
        self.onCompleted = onCompleted
        self.onClose = onClose
        let title = initialTitle?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
        self.initialTitle = title
        self._draft = State(initialValue: FeedbackDraft(
            kind: .bug,
            title: title,
            details: "",
            includeVersions: true,
            includeLastError: environment.hasLastError
        ))
    }

    /// Something typed would be lost.
    private var isDirty: Bool {
        draft.title != initialTitle || !draft.details.isEmpty
    }

    public var body: some View {
        PocketIonSheetStack(path: $path) {
            composePage
        } destination: { page in
            switch page {
            case .preview: previewPage
            case .connectGitHub: connectGitHubPage
            }
        }
        .onChange(of: path) { _, path in
            if isAwaitingApproval && !path.contains(.connectGitHub) { cancelAuthTasks() }
        }
        .onDisappear {
            cancelAuthTasks()
        }
        .accessibilityElement(children: .contain)
        .accessibilityIdentifier("sheet-feedback-github")
    }

    // MARK: - 1. The form

    private var composePage: some View {
        PocketIonModalSheet(
            .form,
            header: .title(language.t("Report on GitHub", "在 GitHub 反馈问题"), wayOut: .cancel),
            isDirty: isDirty,
            identifiers: .init(cancel: "btn-feedback-close"),
            onClose: {
                cancelAuthTasks()
                onClose()
            }
        ) {
            Text(language.t(
                "Public issue · \(PocketIonAppMetadata.githubOwner)/\(PocketIonAppMetadata.githubRepo)",
                "公开 Issue · \(PocketIonAppMetadata.githubOwner)/\(PocketIonAppMetadata.githubRepo)"
            ))
            .pocketIonFont(.footnote)
            .foregroundStyle(AntigravityTheme.inkSecondary)

            // Kind segmented control (Bug | Idea)
            Picker(language.t("Kind", "类型"), selection: $draft.kind) {
                ForEach(FeedbackKind.allCases) { kind in
                    Text(kind.localizedLabel(for: language)).tag(kind)
                }
            }
            .pickerStyle(.segmented)
            .accessibilityIdentifier("picker-feedback-kind")
            .onChange(of: draft.kind) { _, _ in AntigravityHaptics.changed() }

            PocketIonSheetSection(language.t("Title", "标题")) {
                let example = language.t("Short summary of what happened", "用一句话概括遇到的问题或建议")
                TextField(
                    example,
                    text: $draft.title,
                    prompt: Text(example).foregroundStyle(AntigravityTheme.inkMuted)
                )
                .pocketIonFont(.callout)
                .foregroundStyle(AntigravityTheme.inkReading)
                .tint(AntigravityTheme.accentPeriwinkle)
                .pocketIonSheetRow(lines: 1, hasIcon: false)
                .accessibilityIdentifier("input-feedback-title")
            }

            PocketIonSheetSection(PocketIonWords.whatHappened(language)) {
                TextEditor(text: $draft.details)
                    .pocketIonFont(.callout)
                    .foregroundStyle(AntigravityTheme.inkReading)
                    .tint(AntigravityTheme.accentPeriwinkle)
                    .scrollContentBackground(.hidden)
                    .frame(minHeight: 96, maxHeight: 160)
                    // The editor has a margin of its own inside.
                    .padding(.horizontal, -5)
                    .pocketIonSheetRow(hasIcon: false)
                    .accessibilityLabel(PocketIonWords.whatHappened(language))
                    .accessibilityIdentifier("input-feedback-details")
            }

            // Also included + Preview
            VStack(alignment: .leading, spacing: PocketIonPopupSpec.underTitle) {
                PocketIonSheetSection(language.t("Also included", "同时附带")) {
                    Toggle(isOn: $draft.includeVersions) {
                        included(PocketIonWords.versions(language), environment.versionsSummaryLine)
                    }
                    .pocketIonSheetRow(hasIcon: false)
                    .accessibilityIdentifier("switch-feedback-versions")
                    .onChange(of: draft.includeVersions) { _, _ in AntigravityHaptics.changed() }

                    if let errorSummary = environment.lastErrorSummaryLine {
                        Toggle(isOn: $draft.includeLastError) {
                            included(language.t("Last error", "最近一次错误"), errorSummary, isMonospaced: true)
                        }
                        .pocketIonSheetRow(hasIcon: false)
                        .accessibilityIdentifier("switch-feedback-last-error")
                        .onChange(of: draft.includeLastError) { _, _ in AntigravityHaptics.changed() }
                    }

                    Button {
                        path = [.preview]
                    } label: {
                        PocketIonListRow(
                            title: language.t("Preview", "预览正文"),
                            showsChevron: true
                        )
                    }
                    .buttonStyle(.pocketIonRow)
                    .accessibilityIdentifier("btn-feedback-preview")
                }

                // Never included lock row
                HStack(alignment: .top, spacing: PocketIonSpacing.s8) {
                    Image(systemName: "lock.fill")
                        .font(.system(size: PocketIonMetrics.IconSize.inline, weight: .semibold))
                        .foregroundStyle(AntigravityTheme.inkSecondary)
                        .padding(.top, PocketIonSpacing.s2)
                    Text(language.t(
                        "Never included: conversations, prompts, code, file paths, computer names, or screenshots.",
                        "绝不附带：对话内容、提示词、代码、文件路径、电脑名称或截图。"
                    ))
                    .pocketIonFont(.caption1, maxPointSize: 13)
                    .foregroundStyle(AntigravityTheme.inkSecondary)
                    .fixedSize(horizontal: false, vertical: true)
                }
                .padding(.horizontal, PocketIonSpec.Distance.inset)
            }

            // Error banner (if previous submit failed)
            if let err = activeError {
                errorBanner(err)
            }

            if let copiedNotice {
                Text(copiedNotice)
                    .pocketIonFont(.caption1, maxPointSize: 13)
                    .foregroundStyle(PocketIonAccentSlot.emerald.textColor)
                    .frame(maxWidth: .infinity, alignment: .center)
            }

            // Footer attribution + CTAs
            VStack(spacing: PocketIonSpacing.s8) {
                Text(footerNoticeText)
                    .pocketIonFont(.caption1, maxPointSize: 13)
                    .foregroundStyle(AntigravityTheme.inkSecondary)
                    .multilineTextAlignment(.center)
                    .frame(maxWidth: .infinity)

                if activeError == .issuesDisabled {
                    PocketIonCapsuleButton(
                        language.t("Copy report", "复制反馈内容"),
                        systemImage: "doc.on.doc",
                        role: .prominent,
                        size: .large,
                        isFullWidth: true,
                        accessibilityIdentifier: "btn-feedback-copy-report"
                    ) {
                        copyFullReport()
                    }
                } else {
                    PocketIonCapsuleButton(
                        primaryCtaTitle,
                        systemImage: primaryCtaSystemImage,
                        role: .prominent,
                        size: .large,
                        isFullWidth: true,
                        isLoading: isSubmitting,
                        workingLabel: language.t("Posting…", "正在提交…"),
                        accessibilityIdentifier: "btn-feedback-submit"
                    ) {
                        handlePrimarySubmit()
                    }
                    .disabled(!draft.canSubmit)
                }

                if activeError?.mayHavePosted == true {
                    PocketIonCapsuleButton(
                        language.t("Check on GitHub", "前往 GitHub 确认"),
                        systemImage: "arrow.up.right",
                        role: .secondary,
                        size: .regular,
                        isFullWidth: true,
                        accessibilityIdentifier: "btn-feedback-check-github"
                    ) {
                        if let url = URL(string: PocketIonAppMetadata.feedbackURLString) {
                            openURL(url)
                        }
                    }
                }

                if usesDirectBrowserSubmit {
                    Button {
                        copyFullReport()
                    } label: {
                        Text(language.t("Copy report", "复制反馈内容"))
                            .pocketIonFont(.footnote, maxPointSize: 14)
                            .fontWeight(.medium)
                            .foregroundStyle(AntigravityTheme.inkSecondary)
                            .padding(.vertical, PocketIonSpacing.s6)
                    }
                    .buttonStyle(.plain)
                    .disabled(!draft.canSubmit)
                    .accessibilityIdentifier("btn-feedback-copy-report")
                } else {
                    Button {
                        openInBrowserFallback()
                    } label: {
                        Text(language.t("Open in browser instead", "改在浏览器中打开"))
                            .pocketIonFont(.footnote, maxPointSize: 14)
                            .fontWeight(.medium)
                            .foregroundStyle(AntigravityTheme.inkSecondary)
                            .padding(.vertical, PocketIonSpacing.s6)
                    }
                    .buttonStyle(.plain)
                    .disabled(!draft.canSubmit)
                    .accessibilityIdentifier("btn-feedback-open-browser")
                }
            }
        }
    }

    private func included(_ title: String, _ summary: String, isMonospaced: Bool = false) -> some View {
        VStack(alignment: .leading, spacing: PocketIonSpacing.s2) {
            Text(title)
                .pocketIonFont(.calloutSemibold)
                .foregroundStyle(AntigravityTheme.inkReading)
            Text(summary)
                .pocketIonFont(isMonospaced ? .monoRegular : .footnote)
                .foregroundStyle(AntigravityTheme.inkSecondary)
                .lineLimit(2)
        }
    }

    private var usesDirectBrowserSubmit: Bool {
        !githubService.isConnected && !githubService.isDeviceFlowConfigured
    }

    private var footerNoticeText: String {
        if let handle = githubService.connectedHandle, githubService.isConnected {
            return language.t("Posts publicly as @\(handle)", "将以 @\(handle) 身份公开发布")
        }
        if usesDirectBrowserSubmit {
            return language.t(
                "Opens a pre-filled public issue on github.com/\(PocketIonAppMetadata.githubOwner)/\(PocketIonAppMetadata.githubRepo).",
                "将在浏览器打开已预填内容的 GitHub Issue 页面，确认后提交。"
            )
        }
        return language.t(
            "First time: connect GitHub with a one-time code.",
            "首次使用需通过一次性验证码连接 GitHub。"
        )
    }

    private var primaryCtaSystemImage: String {
        usesDirectBrowserSubmit ? "arrow.up.right" : "paperplane.fill"
    }

    private var primaryCtaTitle: String {
        if usesDirectBrowserSubmit {
            return language.t("Open on GitHub", "前往 GitHub 提交")
        }
        if activeError?.requiresReconnect == true {
            return language.t("Connect again", "重新连接 GitHub")
        }
        if activeError != nil {
            return PocketIonWords.retry(language)
        }
        if githubService.isConnected {
            return language.t("Post issue", "提交 Issue")
        }
        return language.t("Continue with GitHub", "连接 GitHub 并提交")
    }

    private func errorBanner(_ error: FeedbackGitHubError) -> some View {
        HStack(alignment: .top, spacing: PocketIonSpacing.s8) {
            Image(systemName: "exclamationmark.triangle.fill")
                .font(.system(size: PocketIonMetrics.IconSize.badge, weight: .semibold))
                .foregroundStyle(PocketIonAccentSlot.coral.glyphColor)
                .padding(.top, PocketIonSpacing.s2)
            VStack(alignment: .leading, spacing: PocketIonSpacing.s2) {
                Text(error.localizedHeadline(for: language))
                    .pocketIonFont(.footnote, maxPointSize: 14)
                    .fontWeight(.semibold)
                    .foregroundStyle(AntigravityTheme.inkReading)
                Text(error.localizedDetail(for: language))
                    .pocketIonFont(.caption1, maxPointSize: 13)
                    .foregroundStyle(AntigravityTheme.inkSecondary)
                    .fixedSize(horizontal: false, vertical: true)
            }
        }
        .frame(maxWidth: .infinity, alignment: .leading)
        .padding(PocketIonSpacing.s12)
        .background(PocketIonAccentSlot.coral.softCarrierFill, in: RoundedRectangle(cornerRadius: PocketIonRadii.iconBadge, style: .continuous))
        .accessibilityIdentifier("banner-feedback-error")
    }

    // MARK: - 2. Preview

    private var previewPage: some View {
        let renderedTitle = FeedbackMarkdownBuilder.issueTitle(for: draft)
        let renderedBody = FeedbackMarkdownBuilder.issueBody(for: draft, environment: environment)

        return PocketIonModalSheet(
            .form,
            header: .title(language.t("Issue preview", "Issue 预览"), wayOut: .back),
            identifiers: .init(back: "btn-feedback-back")
        ) {
            PocketIonSheetSection {
                Text(renderedTitle)
                    .pocketIonFont(.calloutSemibold)
                    .foregroundStyle(AntigravityTheme.inkReading)
                    .fixedSize(horizontal: false, vertical: true)
                    .frame(maxWidth: .infinity, alignment: .leading)
                    .pocketIonSheetRow(lines: 1, hasIcon: false)
                Text(renderedBody)
                    .pocketIonFont(.monoRegular)
                    .foregroundStyle(AntigravityTheme.inkSecondary)
                    .textSelection(.enabled)
                    .fixedSize(horizontal: false, vertical: true)
                    .frame(maxWidth: .infinity, alignment: .leading)
                    .pocketIonSheetRow(hasIcon: false)
            }

            Text(language.t(
                "GitHub ignores API labels from non-maintainers, so PocketIon prefixes \(draft.kind.titlePrefix) onto the title instead.",
                "GitHub 会忽略非维护者通过 API 提交的标签，因此 PocketIon 会自动在标题前添加 \(draft.kind.titlePrefix) 前缀。"
            ))
            .pocketIonFont(.caption1, maxPointSize: 13)
            .foregroundStyle(AntigravityTheme.inkMuted)
        } pinned: {
            PocketIonSheetPinnedButton(
                primaryCtaTitle,
                systemImage: primaryCtaSystemImage,
                isFilled: true,
                isLoading: isSubmitting,
                workingLabel: language.t("Posting…", "正在提交…"),
                accessibilityIdentifier: "btn-feedback-preview-submit"
            ) {
                path = []
                handlePrimarySubmit()
            }
            .disabled(!draft.canSubmit)
        }
        .accessibilityIdentifier("view-feedback-preview")
    }

    // MARK: - 3. Connect GitHub (Device Flow)

    private var connectGitHubPage: some View {
        PocketIonModalSheet(
            .form,
            header: .title(language.t("Connect GitHub", "连接 GitHub"), wayOut: .back),
            identifiers: .init(back: "btn-feedback-back")
        ) {
            if let code = deviceFlowCode {
                // One-time code box
                HStack {
                    Text(code.userCode)
                        .pocketIonFont(.title1)
                        .monospaced()
                        .foregroundStyle(AntigravityTheme.inkReading)
                        .textSelection(.enabled)
                    Spacer()
                    Button {
                        copyText(code.userCode, notice: PocketIonWords.copied(language.t("Code", "验证码"), language))
                    } label: {
                        Label(language.t("Copy", "复制"), systemImage: "doc.on.doc")
                            .pocketIonFont(.caption1, maxPointSize: 14)
                            .fontWeight(.semibold)
                            .foregroundStyle(PocketIonAccentSlot.ionBlue.textColor)
                            .padding(.horizontal, PocketIonSpacing.s12)
                            .padding(.vertical, PocketIonSpacing.s6)
                            .background(PocketIonAccentSlot.ionBlue.softCarrierFill, in: Capsule())
                    }
                    .buttonStyle(.plain)
                    .accessibilityIdentifier("btn-feedback-copy-device-code")
                }
                .padding(PocketIonSpacing.s16)
                .background(AntigravityTheme.surfaceElevated, in: RoundedRectangle(cornerRadius: PocketIonRadii.card, style: .continuous))
                .overlay(
                    RoundedRectangle(cornerRadius: PocketIonRadii.card, style: .continuous)
                        .strokeBorder(AntigravityTheme.cardBorder, lineWidth: 1)
                )

                // 3 numbered steps
                let steps = [
                    language.t("Tap “Open GitHub” below — your code is copied automatically.", "点击下方「打开 GitHub」，验证码会自动复制。"),
                    language.t("Paste the code and approve PocketIon Feedback.", "粘贴验证码并确认授权 PocketIon Feedback。"),
                    language.t("Return here — your issue will post automatically.", "返回此处后，Issue 将自动提交。")
                ]
                PocketIonSheetSection {
                    ForEach(Array(steps.enumerated()), id: \.offset) { index, line in
                        HStack(alignment: .firstTextBaseline, spacing: PocketIonSpacing.s8) {
                            Text("\(index + 1).")
                                .monospacedDigit()
                                .foregroundStyle(AntigravityTheme.inkSecondary)
                            Text(line)
                                .foregroundStyle(AntigravityTheme.inkReading)
                                .fixedSize(horizontal: false, vertical: true)
                                .frame(maxWidth: .infinity, alignment: .leading)
                        }
                        .pocketIonFont(.subhead)
                        .pocketIonSheetRow(lines: 1, hasIcon: false)
                        .accessibilityElement(children: .combine)
                    }
                }

                // Green scope shield
                HStack(spacing: PocketIonSpacing.s8) {
                    Image(systemName: "checkmark.shield.fill")
                        .foregroundStyle(PocketIonAccentSlot.emerald.glyphColor)
                    Text(language.t(
                        "Only opens issues in \(PocketIonAppMetadata.githubOwner)/\(PocketIonAppMetadata.githubRepo)",
                        "仅限在 \(PocketIonAppMetadata.githubOwner)/\(PocketIonAppMetadata.githubRepo) 中提交 Issue"
                    ))
                    .pocketIonFont(.caption1, maxPointSize: 13)
                    .foregroundStyle(PocketIonAccentSlot.emerald.textColor)
                }
                .padding(PocketIonSpacing.s12)
                .frame(maxWidth: .infinity, alignment: .leading)
                .background(PocketIonAccentSlot.emerald.softCarrierFill, in: RoundedRectangle(cornerRadius: PocketIonRadii.iconBadge, style: .continuous))

                // Live polling countdown
                HStack(spacing: PocketIonSpacing.s8) {
                    PocketIonRingSpinner(size: PocketIonSpec.Ring.inline)
                    Text(language.t(
                        "Waiting for approval · \(formatCountdown(remainingSeconds))",
                        "等待授权确认 · \(formatCountdown(remainingSeconds))"
                    ))
                    .pocketIonFont(.caption1, maxPointSize: 13)
                    .foregroundStyle(AntigravityTheme.inkSecondary)
                }

                PocketIonCapsuleButton(
                    language.t("Open GitHub", "打开 GitHub"),
                    systemImage: "arrow.up.right",
                    role: .prominent,
                    size: .large,
                    isFullWidth: true,
                    accessibilityIdentifier: "btn-feedback-open-github-device"
                ) {
                    copyText(code.userCode, notice: PocketIonWords.copied(language.t("Code", "验证码"), language))
                    if let url = URL(string: code.verificationUri) {
                        openURL(url)
                    }
                }
            } else {
                HStack(spacing: PocketIonSpacing.s8) {
                    PocketIonRingSpinner()
                    Text(language.t("Requesting one-time code from GitHub…", "正在向 GitHub 获取一次性验证码…"))
                        .pocketIonFont(.footnote, maxPointSize: 15)
                        .foregroundStyle(AntigravityTheme.inkSecondary)
                }
                .padding(.vertical, PocketIonSpacing.s20)
            }
        }
        .accessibilityIdentifier("view-feedback-connect-github")
    }

    // MARK: - Actions

    private func handlePrimarySubmit() {
        guard draft.canSubmit, !isSubmitting else { return }
        activeError = nil
        copiedNotice = nil
        if githubService.isConnected {
            submitIssueNow()
        } else if !githubService.isDeviceFlowConfigured {
            openInBrowserFallback()
        } else {
            beginGitHubDeviceFlow()
        }
    }

    private func submitIssueNow() {
        isSubmitting = true
        authTask?.cancel()
        let start = ContinuousClock.now
        authTask = Task {
            do {
                let posted = try await githubService.postIssue(draft: draft, environment: environment)
                isSubmitting = false
                activeError = nil
                cancelAuthTasks()
                AntigravityHaptics.ended(worked: true, since: start)
                onCompleted(.posted(posted))
                onClose()
            } catch let err as FeedbackGitHubError {
                isSubmitting = false
                activeError = err
                AntigravityHaptics.failed()
            } catch is CancellationError {
                isSubmitting = false
            } catch {
                isSubmitting = false
                activeError = .unknown(error.localizedDescription)
                AntigravityHaptics.failed()
            }
        }
    }

    private func beginGitHubDeviceFlow() {
        deviceFlowCode = nil
        activeError = nil
        isAwaitingApproval = true
        path = [.connectGitHub]
        authTask?.cancel()
        authTask = Task {
            do {
                let code = try await githubService.startDeviceFlow()
                deviceFlowCode = code
                remainingSeconds = code.expiresInSeconds
                startCountdown(seconds: code.expiresInSeconds)
                _ = try await githubService.pollForAuthorization(deviceFlow: code)
                countdownTask?.cancel()
                isAwaitingApproval = false
                path = []
                submitIssueNow()
            } catch let err as FeedbackGitHubError {
                countdownTask?.cancel()
                activeError = err
                isAwaitingApproval = false
                AntigravityHaptics.failed()
                path = []
            } catch is CancellationError {
                countdownTask?.cancel()
            } catch {
                countdownTask?.cancel()
                activeError = .unknown(error.localizedDescription)
                isAwaitingApproval = false
                AntigravityHaptics.failed()
                path = []
            }
        }
    }

    private func startCountdown(seconds: Int) {
        countdownTask?.cancel()
        countdownTask = Task {
            var current = seconds
            while current > 0 && !Task.isCancelled {
                remainingSeconds = current
                try? await Task.sleep(for: .seconds(1))
                current -= 1
            }
        }
    }

    private func cancelAuthTasks() {
        authTask?.cancel()
        authTask = nil
        countdownTask?.cancel()
        countdownTask = nil
        isAwaitingApproval = false
    }

    private func openInBrowserFallback() {
        let fallback = FeedbackMarkdownBuilder.browserFallbackURL(for: draft, environment: environment)
        if fallback.bodyCopiedSeparately {
            copyText(
                fallback.fullBodyMarkdown,
                notice: language.t("Report body copied — paste it into GitHub", "正文已复制，请在浏览器粘贴提交")
            )
        }
        if let url = URL(string: fallback.urlString) {
            openURL(url)
        }
        cancelAuthTasks()
        onCompleted(.openedInBrowser(bodyCopiedSeparately: fallback.bodyCopiedSeparately))
        onClose()
    }

    private func copyFullReport() {
        let title = FeedbackMarkdownBuilder.issueTitle(for: draft)
        let body = FeedbackMarkdownBuilder.issueBody(for: draft, environment: environment)
        copyText("\(title)\n\n\(body)", notice: PocketIonWords.copied(language.t("Report", "反馈内容"), language))
    }

    private func copyText(_ text: String, notice: String) {
        #if canImport(UIKit)
        UIPasteboard.general.string = text
        #endif
        copiedNotice = notice
    }

    private func formatCountdown(_ seconds: Int) -> String {
        PocketIonTime.clock(seconds)
    }
}
