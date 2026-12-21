import SwiftUI
import AntigravityData
#if canImport(UIKit)
import UIKit
#endif

/// Full `/feedback` → GitHub Issue sheet (`v2-ds-feedback`):
/// - Composer (Bug|Idea segmented, Title, Details, Also included switches + Preview, Never included lock row)
/// - Preview subview (exact title + Markdown body)
/// - Connect GitHub one-time Device Flow subview (auto-posts on approval)
/// - Issue #N posted confirmation sheet
/// - Honest failure banner + `Open in browser instead` fallback (works offline from the Antigravity host).
public struct FeedbackIssueSheetView: View {
    private enum SheetStep: Equatable {
        case compose
        case preview
        case connectGitHub
        case posted(FeedbackPostedIssue)
    }

    public let environment: FeedbackEnvironmentSnapshot
    public let language: AppLanguage
    public var onPosted: () -> Void
    public var onClose: () -> Void

    @Environment(\.openURL) private var openURL
    @State private var draft: FeedbackDraft
    @State private var step: SheetStep = .compose
    @State private var isSubmitting: Bool = false
    @State private var activeError: FeedbackGitHubError? = nil
    @State private var deviceFlowCode: FeedbackDeviceFlowCode? = nil
    @State private var remainingSeconds: Int = 0
    @State private var copiedNotice: String? = nil
    @State private var authTask: Task<Void, Never>? = nil
    @State private var countdownTask: Task<Void, Never>? = nil

    private var githubService: GitHubFeedbackService { GitHubFeedbackService.shared }

    public init(
        initialTitle: String? = nil,
        environment: FeedbackEnvironmentSnapshot,
        language: AppLanguage,
        onPosted: @escaping () -> Void = {},
        onClose: @escaping () -> Void
    ) {
        self.environment = environment
        self.language = language
        self.onPosted = onPosted
        self.onClose = onClose
        self._draft = State(initialValue: FeedbackDraft(
            kind: .bug,
            title: initialTitle?.trimmingCharacters(in: .whitespacesAndNewlines) ?? "",
            details: "",
            includeVersions: true,
            includeLastError: environment.hasLastError
        ))
    }

    public var body: some View {
        NavigationStack {
            Group {
                switch step {
                case .compose:
                    composeView
                case .preview:
                    previewView
                case .connectGitHub:
                    connectGitHubView
                case .posted(let issue):
                    postedView(issue: issue)
                }
            }
            .background(AntigravityTheme.canvasObsidian.ignoresSafeArea())
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    if step == .preview || step == .connectGitHub {
                        Button(language.t("Back", "返回")) {
                            cancelAuthTasks()
                            step = .compose
                        }
                        .accessibilityIdentifier("btn-feedback-back")
                    } else if case .posted = step {
                        EmptyView()
                    } else {
                        Button(language.t("Close", "关闭")) {
                            cancelAuthTasks()
                            onClose()
                        }
                        .accessibilityIdentifier("btn-feedback-close")
                    }
                }
            }
        }
        .onDisappear {
            cancelAuthTasks()
        }
        .accessibilityElement(children: .contain)
        .accessibilityIdentifier("sheet-feedback-github")
    }

    // MARK: - 1. Composer View

    private var composeView: some View {
        ScrollView(.vertical, showsIndicators: false) {
            VStack(alignment: .leading, spacing: PocketIonSpacing.s14) {
                VStack(alignment: .leading, spacing: 2) {
                    Text(language.t("Report on GitHub", "在 GitHub 反馈问题"))
                        .pocketIonFont(.title3, maxPointSize: 22)
                        .fontWeight(.bold)
                        .foregroundStyle(AntigravityTheme.inkReading)
                    Text(language.t(
                        "Public issue · \(PocketIonAppMetadata.githubOwner)/\(PocketIonAppMetadata.githubRepo)",
                        "公开 Issue · \(PocketIonAppMetadata.githubOwner)/\(PocketIonAppMetadata.githubRepo)"
                    ))
                    .pocketIonFont(.caption1, maxPointSize: 13)
                    .foregroundStyle(AntigravityTheme.inkSecondary)
                }

                // Kind segmented control (Bug | Idea)
                Picker(language.t("Kind", "类型"), selection: $draft.kind) {
                    ForEach(FeedbackKind.allCases) { kind in
                        Text(kind.localizedLabel(for: language)).tag(kind)
                    }
                }
                .pickerStyle(.segmented)
                .accessibilityIdentifier("picker-feedback-kind")

                // Title (required)
                VStack(alignment: .leading, spacing: PocketIonSpacing.s6) {
                    Text(language.t("Title", "标题"))
                        .pocketIonFont(.caption1, maxPointSize: 13)
                        .fontWeight(.semibold)
                        .foregroundStyle(AntigravityTheme.inkSecondary)
                    TextField(
                        language.t("Short summary of what happened", "用一句话概括遇到的问题或建议"),
                        text: $draft.title
                    )
                    .pocketIonFont(.body, maxPointSize: 16)
                    .padding(.horizontal, PocketIonSpacing.s12)
                    .padding(.vertical, PocketIonSpacing.s10)
                    .background(AntigravityTheme.surfaceElevated, in: RoundedRectangle(cornerRadius: PocketIonRadii.iconBadge, style: .continuous))
                    .overlay(
                        RoundedRectangle(cornerRadius: PocketIonRadii.iconBadge, style: .continuous)
                            .strokeBorder(AntigravityTheme.cardBorder, lineWidth: 1)
                    )
                    .accessibilityIdentifier("input-feedback-title")
                }

                // What happened (optional multiline)
                VStack(alignment: .leading, spacing: PocketIonSpacing.s6) {
                    Text(language.t("What happened", "详细说明（可选）"))
                        .pocketIonFont(.caption1, maxPointSize: 13)
                        .fontWeight(.semibold)
                        .foregroundStyle(AntigravityTheme.inkSecondary)
                    TextEditor(text: $draft.details)
                        .pocketIonFont(.body, maxPointSize: 15)
                        .scrollContentBackground(.hidden)
                        .frame(minHeight: 96, maxHeight: 160)
                        .padding(PocketIonSpacing.s10)
                        .background(AntigravityTheme.surfaceElevated, in: RoundedRectangle(cornerRadius: PocketIonRadii.iconBadge, style: .continuous))
                        .overlay(
                            RoundedRectangle(cornerRadius: PocketIonRadii.iconBadge, style: .continuous)
                                .strokeBorder(AntigravityTheme.cardBorder, lineWidth: 1)
                        )
                        .accessibilityIdentifier("input-feedback-details")
                }

                // Also included + Preview
                VStack(alignment: .leading, spacing: PocketIonSpacing.s8) {
                    HStack {
                        PocketIonSectionEyebrow(language.t("Also included", "同时附带"))
                        Spacer()
                        Button {
                            AntigravityHaptics.selection()
                            step = .preview
                        } label: {
                            HStack(spacing: 4) {
                                Text(language.t("Preview", "预览正文"))
                                Image(systemName: "chevron.right")
                                    .font(.system(size: 11, weight: .semibold))
                            }
                            .pocketIonFont(.caption1, maxPointSize: 13)
                            .fontWeight(.semibold)
                            .foregroundStyle(PocketIonAccentSlot.ionBlue.textColor)
                        }
                        .buttonStyle(.plain)
                        .accessibilityIdentifier("btn-feedback-preview")
                    }

                    PocketIonGroupedCard {
                        Toggle(isOn: $draft.includeVersions) {
                            VStack(alignment: .leading, spacing: 2) {
                                Text(language.t("Versions", "版本信息"))
                                    .pocketIonFont(.subhead, maxPointSize: 15)
                                    .fontWeight(.medium)
                                    .foregroundStyle(AntigravityTheme.inkReading)
                                Text(environment.versionsSummaryLine)
                                    .pocketIonFont(.caption2, maxPointSize: 12)
                                    .foregroundStyle(AntigravityTheme.inkSecondary)
                                    .lineLimit(2)
                            }
                        }
                        .padding(.horizontal, PocketIonSpacing.s14)
                        .padding(.vertical, PocketIonSpacing.s10)
                        .accessibilityIdentifier("switch-feedback-versions")

                        if let errorSummary = environment.lastErrorSummaryLine {
                            PocketIonInsetDivider()
                            Toggle(isOn: $draft.includeLastError) {
                                VStack(alignment: .leading, spacing: 2) {
                                    Text(language.t("Last error", "最近一次错误"))
                                        .pocketIonFont(.subhead, maxPointSize: 15)
                                        .fontWeight(.medium)
                                        .foregroundStyle(AntigravityTheme.inkReading)
                                    Text(errorSummary)
                                        .pocketIonFont(.mono, maxPointSize: 12)
                                        .foregroundStyle(AntigravityTheme.inkSecondary)
                                        .lineLimit(1)
                                }
                            }
                            .padding(.horizontal, PocketIonSpacing.s14)
                            .padding(.vertical, PocketIonSpacing.s10)
                            .accessibilityIdentifier("switch-feedback-last-error")
                        }
                    }

                    // Never included lock row
                    HStack(alignment: .top, spacing: PocketIonSpacing.s8) {
                        Image(systemName: "lock.fill")
                            .font(.system(size: 12, weight: .semibold))
                            .foregroundStyle(PocketIonAccentSlot.emerald.glyphColor)
                            .padding(.top, 2)
                        Text(language.t(
                            "Never included: conversations, prompts, code, file paths, host names, or screenshots.",
                            "绝不附带：对话内容、提示词、代码、文件路径、主机名或截图。"
                        ))
                        .pocketIonFont(.caption1, maxPointSize: 13)
                        .foregroundStyle(AntigravityTheme.inkSecondary)
                        .fixedSize(horizontal: false, vertical: true)
                    }
                    .padding(.horizontal, PocketIonSpacing.s4)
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
                VStack(spacing: PocketIonSpacing.s10) {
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
                            accessibilityIdentifier: "btn-feedback-submit"
                        ) {
                            handlePrimarySubmit()
                        }
                        .disabled(!draft.canSubmit || isSubmitting)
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
                            AntigravityHaptics.selection()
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
                            AntigravityHaptics.selection()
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
                .padding(.top, PocketIonSpacing.s4)
            }
            .padding(.horizontal, PocketIonSpacing.s16)
            .padding(.top, PocketIonSpacing.s8)
            .padding(.bottom, PocketIonSpacing.s28)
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

    private var primaryCtaSystemImage: String? {
        if isSubmitting { return nil }
        return usesDirectBrowserSubmit ? "arrow.up.right" : "paperplane.fill"
    }

    private var primaryCtaTitle: String {
        if isSubmitting {
            return language.t("Posting…", "正在提交…")
        }
        if usesDirectBrowserSubmit {
            return language.t("Open on GitHub", "前往 GitHub 提交")
        }
        if activeError?.requiresReconnect == true {
            return language.t("Connect again", "重新连接 GitHub")
        }
        if activeError != nil {
            return language.t("Try again", "重试提交")
        }
        if githubService.isConnected {
            return language.t("Post issue", "提交 Issue")
        }
        return language.t("Continue with GitHub", "连接 GitHub 并提交")
    }

    private func errorBanner(_ error: FeedbackGitHubError) -> some View {
        HStack(alignment: .top, spacing: PocketIonSpacing.s10) {
            Image(systemName: "exclamationmark.triangle.fill")
                .font(.system(size: 15, weight: .semibold))
                .foregroundStyle(PocketIonAccentSlot.coral.glyphColor)
                .padding(.top, 2)
            VStack(alignment: .leading, spacing: 3) {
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

    // MARK: - 2. Preview Subview

    private var previewView: some View {
        let renderedTitle = FeedbackMarkdownBuilder.issueTitle(for: draft)
        let renderedBody = FeedbackMarkdownBuilder.issueBody(for: draft, environment: environment)

        return ScrollView(.vertical, showsIndicators: false) {
            VStack(alignment: .leading, spacing: PocketIonSpacing.s14) {
                Text(language.t("Issue preview", "Issue 预览"))
                    .pocketIonFont(.title3, maxPointSize: 22)
                    .fontWeight(.bold)
                    .foregroundStyle(AntigravityTheme.inkReading)

                PocketIonGroupedCard {
                    VStack(alignment: .leading, spacing: PocketIonSpacing.s10) {
                        Text(renderedTitle)
                            .pocketIonFont(.headline, maxPointSize: 17)
                            .foregroundStyle(AntigravityTheme.inkReading)

                        PocketIonInsetDivider()

                        Text(renderedBody)
                            .pocketIonFont(.mono, maxPointSize: 13)
                            .foregroundStyle(AntigravityTheme.inkSecondary)
                            .textSelection(.enabled)
                            .fixedSize(horizontal: false, vertical: true)
                    }
                    .padding(PocketIonSpacing.s14)
                }

                Text(language.t(
                    "GitHub ignores API labels from non-maintainers, so PocketIon prefixes \(draft.kind.titlePrefix) onto the title instead.",
                    "GitHub 会忽略非维护者通过 API 提交的标签，因此 PocketIon 会自动在标题前添加 \(draft.kind.titlePrefix) 前缀。"
                ))
                .pocketIonFont(.caption1, maxPointSize: 13)
                .foregroundStyle(AntigravityTheme.inkMuted)

                PocketIonCapsuleButton(
                    primaryCtaTitle,
                    systemImage: primaryCtaSystemImage,
                    role: .prominent,
                    size: .large,
                    isFullWidth: true,
                    isLoading: isSubmitting,
                    accessibilityIdentifier: "btn-feedback-preview-submit"
                ) {
                    step = .compose
                    handlePrimarySubmit()
                }
                .disabled(!draft.canSubmit || isSubmitting)
            }
            .padding(.horizontal, PocketIonSpacing.s16)
            .padding(.top, PocketIonSpacing.s10)
            .padding(.bottom, PocketIonSpacing.s28)
        }
        .accessibilityIdentifier("view-feedback-preview")
    }

    // MARK: - 3. Connect GitHub Device Flow Subview

    private var connectGitHubView: some View {
        ScrollView(.vertical, showsIndicators: false) {
            VStack(alignment: .leading, spacing: PocketIonSpacing.s16) {
                Text(language.t("Connect GitHub", "连接 GitHub"))
                    .pocketIonFont(.title3, maxPointSize: 22)
                    .fontWeight(.bold)
                    .foregroundStyle(AntigravityTheme.inkReading)

                if let code = deviceFlowCode {
                    // One-time code box
                    HStack {
                        Text(code.userCode)
                            .font(.system(size: 26, weight: .bold, design: .monospaced))
                            .foregroundStyle(AntigravityTheme.inkReading)
                            .textSelection(.enabled)
                        Spacer()
                        Button {
                            copyText(code.userCode, notice: language.t("Code copied", "验证码已复制"))
                        } label: {
                            Label(language.t("Copy", "复制"), systemImage: "doc.on.doc")
                                .pocketIonFont(.caption1, maxPointSize: 14)
                                .fontWeight(.semibold)
                                .foregroundStyle(PocketIonAccentSlot.ionBlue.textColor)
                                .padding(.horizontal, PocketIonSpacing.s10)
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
                    PocketIonGroupedCard {
                        VStack(alignment: .leading, spacing: 0) {
                            ForEach(Array(steps.enumerated()), id: \.offset) { idx, line in
                                HStack(alignment: .top, spacing: PocketIonSpacing.s10) {
                                    Text("\(idx + 1)")
                                        .pocketIonFont(.caption1, maxPointSize: 13)
                                        .fontWeight(.bold)
                                        .foregroundStyle(PocketIonAccentSlot.ionBlue.textColor)
                                        .frame(width: 22, height: 22)
                                        .background(PocketIonAccentSlot.ionBlue.softCarrierFill, in: Circle())
                                    Text(line)
                                        .pocketIonFont(.footnote, maxPointSize: 14)
                                        .foregroundStyle(AntigravityTheme.inkReading)
                                }
                                .padding(.horizontal, PocketIonSpacing.s14)
                                .padding(.vertical, PocketIonSpacing.s10)
                                if idx < steps.count - 1 {
                                    PocketIonInsetDivider()
                                }
                            }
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
                        ProgressView()
                            .controlSize(.small)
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
                        copyText(code.userCode, notice: language.t("Code copied", "验证码已复制"))
                        if let url = URL(string: code.verificationUri) {
                            openURL(url)
                        }
                    }
                } else {
                    HStack(spacing: PocketIonSpacing.s10) {
                        ProgressView()
                        Text(language.t("Requesting one-time code from GitHub…", "正在向 GitHub 获取一次性验证码…"))
                            .pocketIonFont(.footnote, maxPointSize: 15)
                            .foregroundStyle(AntigravityTheme.inkSecondary)
                    }
                    .padding(.vertical, PocketIonSpacing.s20)
                }
            }
            .padding(.horizontal, PocketIonSpacing.s16)
            .padding(.top, PocketIonSpacing.s10)
            .padding(.bottom, PocketIonSpacing.s28)
        }
        .accessibilityIdentifier("view-feedback-connect-github")
    }

    // MARK: - 4. Posted Confirmation Sheet

    private func postedView(issue: FeedbackPostedIssue) -> some View {
        VStack(spacing: PocketIonSpacing.s16) {
            Spacer()

            Image(systemName: "checkmark.circle.fill")
                .font(.system(size: 52, weight: .semibold))
                .foregroundStyle(PocketIonAccentSlot.emerald.glyphColor)

            Text(language.t("Issue #\(issue.number) posted", "Issue #\(issue.number) 已提交"))
                .pocketIonFont(.title2, maxPointSize: 24)
                .fontWeight(.bold)
                .foregroundStyle(AntigravityTheme.inkReading)

            Text(issue.title)
                .pocketIonFont(.subhead, maxPointSize: 16)
                .foregroundStyle(AntigravityTheme.inkSecondary)
                .multilineTextAlignment(.center)
                .padding(.horizontal, PocketIonSpacing.s20)

            if let copiedNotice {
                Text(copiedNotice)
                    .pocketIonFont(.caption1, maxPointSize: 13)
                    .foregroundStyle(PocketIonAccentSlot.emerald.textColor)
            }

            VStack(spacing: PocketIonSpacing.s10) {
                PocketIonCapsuleButton(
                    language.t("Open on GitHub", "在 GitHub 打开"),
                    systemImage: "arrow.up.right",
                    role: .prominent,
                    size: .large,
                    isFullWidth: true,
                    accessibilityIdentifier: "btn-feedback-posted-open"
                ) {
                    if let url = URL(string: issue.htmlURL) {
                        openURL(url)
                    }
                }

                PocketIonCapsuleButton(
                    language.t("Copy link", "复制链接"),
                    systemImage: "link",
                    role: .secondary,
                    size: .regular,
                    isFullWidth: true,
                    accessibilityIdentifier: "btn-feedback-posted-copy"
                ) {
                    copyText(issue.htmlURL, notice: language.t("Link copied", "已复制链接"))
                }

                PocketIonCapsuleButton(
                    language.t("Done", "完成"),
                    role: .secondary,
                    size: .regular,
                    isFullWidth: true,
                    accessibilityIdentifier: "btn-feedback-posted-done"
                ) {
                    onClose()
                }
            }
            .padding(.horizontal, PocketIonSpacing.s16)
            .padding(.top, PocketIonSpacing.s8)

            Spacer()
        }
        .accessibilityIdentifier("view-feedback-posted")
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
        authTask = Task {
            do {
                let posted = try await githubService.postIssue(draft: draft, environment: environment)
                isSubmitting = false
                activeError = nil
                step = .posted(posted)
                onPosted()
            } catch let err as FeedbackGitHubError {
                isSubmitting = false
                activeError = err
            } catch is CancellationError {
                isSubmitting = false
            } catch {
                isSubmitting = false
                activeError = .unknown(error.localizedDescription)
            }
        }
    }

    private func beginGitHubDeviceFlow() {
        deviceFlowCode = nil
        activeError = nil
        step = .connectGitHub
        authTask?.cancel()
        authTask = Task {
            do {
                let code = try await githubService.startDeviceFlow()
                deviceFlowCode = code
                remainingSeconds = code.expiresInSeconds
                startCountdown(seconds: code.expiresInSeconds)
                _ = try await githubService.pollForAuthorization(deviceFlow: code)
                countdownTask?.cancel()
                step = .compose
                submitIssueNow()
            } catch let err as FeedbackGitHubError {
                countdownTask?.cancel()
                activeError = err
                step = .compose
            } catch is CancellationError {
                countdownTask?.cancel()
            } catch {
                countdownTask?.cancel()
                activeError = .unknown(error.localizedDescription)
                step = .compose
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
    }

    private func copyFullReport() {
        let title = FeedbackMarkdownBuilder.issueTitle(for: draft)
        let body = FeedbackMarkdownBuilder.issueBody(for: draft, environment: environment)
        copyText("\(title)\n\n\(body)", notice: language.t("Report copied", "已复制反馈内容"))
    }

    private func copyText(_ text: String, notice: String) {
        #if canImport(UIKit)
        UIPasteboard.general.string = text
        #endif
        AntigravityHaptics.selection()
        copiedNotice = notice
    }

    private func formatCountdown(_ seconds: Int) -> String {
        let clamped = max(0, seconds)
        let mins = clamped / 60
        let secs = clamped % 60
        return String(format: "%d:%02d", mins, secs)
    }
}
