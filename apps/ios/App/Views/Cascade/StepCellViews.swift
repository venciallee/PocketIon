import SwiftUI
import AntigravityData
#if canImport(UIKit)
import UIKit
#endif

// MARK: - UE07 Native Chat Stream Cards (`StepCellViews.swift`)

/// Previous user prompt bubble with context chips `[@transfers.go]` `[Skill · go-testing]`
/// and Antigravity Remote Control–aligned metadata/action footer (`just now  ⧉  ↩`).
public struct UserPromptContextBubbleView: View {
    public let promptText: String?
    public let contextChips: [String]
    public let userInputItems: [UserInputItem]
    public let attachedMedia: [StepMediaAttachment]
    public let store: AntigravitySessionStore?
    public let isQueuedInOutbox: Bool
    public let deliveryStrategy: MessageDeliveryStrategy
    public let showsPendingSteerBadge: Bool
    public let isTargetHostOnline: Bool?
    public let createdAt: Date?
    public let stepIndex: Int?
    public let showFooterActions: Bool
    public let isAnimatedRelativeTime: Bool
    public let isRevertEligible: Bool
    public let onRequestRevert: (() -> Void)?
    public let failedSendError: String?
    public let failedSendAttemptCount: Int
    public let retryingStatus: KmpOutboxRetryInfo?
    public let onRetryFailedSend: (() -> Void)?
    public let onEditFailedSend: (() -> Void)?
    public let onDismissFailedSend: (() -> Void)?
    @Environment(\.appLanguage) private var lang
    @Environment(\.antigravityInspectArtifact) private var parentInspectArtifact
    @Environment(\.antigravityOpenImagePreview) private var parentOpenImagePreview
    @Environment(\.antigravityOpenLongText) private var parentOpenLongText
    @Environment(\.antigravityInlineTextSelectionEnabled) private var inlineTextSelectionEnabled
    @Environment(\.knownCommands) private var knownCommands
    @State private var didCopyPrompt: Bool = false
    @State private var isConfirmingRevert: Bool = false
    @State private var imagePreviewPresentation: ImagePreviewPresentation? = nil
    @State private var localLongTextPresentation: LongTextPresentation? = nil
    @State private var attachedArtifactURI: String? = nil

    public init(
        promptText: String? = nil,
        contextChips: [String] = ["@transfers.go", "Skill · go-testing"],
        userInputItems: [UserInputItem] = [],
        attachedMedia: [StepMediaAttachment] = [],
        store: AntigravitySessionStore? = nil,
        isQueuedInOutbox: Bool = false,
        deliveryStrategy: MessageDeliveryStrategy = .unspecified,
        showsPendingSteerBadge: Bool = false,
        isTargetHostOnline: Bool? = nil,
        createdAt: Date? = nil,
        stepIndex: Int? = nil,
        showFooterActions: Bool = false,
        isAnimatedRelativeTime: Bool = true,
        isRevertEligible: Bool = true,
        onRequestRevert: (() -> Void)? = nil,
        failedSendError: String? = nil,
        failedSendAttemptCount: Int = 0,
        retryingStatus: KmpOutboxRetryInfo? = nil,
        onRetryFailedSend: (() -> Void)? = nil,
        onEditFailedSend: (() -> Void)? = nil,
        onDismissFailedSend: (() -> Void)? = nil
    ) {
        self.promptText = promptText
        self.contextChips = contextChips
        self.userInputItems = userInputItems
        self.attachedMedia = attachedMedia
        self.store = store
        self.isQueuedInOutbox = isQueuedInOutbox
        self.deliveryStrategy = deliveryStrategy
        self.showsPendingSteerBadge = showsPendingSteerBadge
        self.isTargetHostOnline = isTargetHostOnline
        self.createdAt = createdAt
        self.stepIndex = stepIndex
        self.showFooterActions = showFooterActions
        self.isAnimatedRelativeTime = isAnimatedRelativeTime
        self.isRevertEligible = isRevertEligible
        self.onRequestRevert = onRequestRevert
        self.failedSendError = failedSendError
        self.failedSendAttemptCount = failedSendAttemptCount
        self.retryingStatus = retryingStatus
        self.onRetryFailedSend = onRetryFailedSend
        self.onEditFailedSend = onEditFailedSend
        self.onDismissFailedSend = onDismissFailedSend
    }

    private var isFailedSend: Bool {
        failedSendError != nil
    }

    /// Fast O(N) UTF-8 byte scan identifying plain single-paragraph user messages that contain
    /// zero Markdown/HTML/URL syntax so they bypass `AntigravityMarkdownView`, `MarkdownASTCache`,
    /// `AttributedString`, and `OpenURLAction` while rendering identically to `.userBubble`.
    internal static func isPlainSingleParagraphText(_ text: String) -> Bool {
        guard !text.isEmpty else { return false }
        for byte in text.utf8 {
            switch byte {
            case 0x0A, 0x0D, // \n, \r
                 0x21, // !
                 0x23, // #
                 0x24, // $
                 0x26, // &
                 0x2A, // *
                 0x2F, // / (paths, URLs, /commands)
                 0x3A, // : (http:, https:, file:)
                 0x3C, // <
                 0x3E, // >
                 0x5B, // [
                 0x5C, // \
                 0x5D, // ]
                 0x5F, // _
                 0x60, // `
                 0x7C, // |
                 0x7E: // ~
                return false
            default:
                continue
            }
        }
        return true
    }

    private var copyablePromptText: String {
        let raw = promptText?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
        guard !raw.isEmpty || !userInputItems.isEmpty else { return "" }
        let parsed = UserPromptCapsuleParser.parse(
            promptText: raw.isEmpty ? nil : raw,
            attachedMentions: contextChips,
            userInputItems: userInputItems,
            known: knownCommands
        )
        return parsed.hasInlineCapsules ? parsed.copyText : raw
    }

    private func queuedRetryStatusLabel(canSendNow: Bool) -> String {
        if let retry = retryingStatus, retry.maxAttempts > 0 {
            if retry.isRetryingNow {
                let currentAttempt = min(retry.attemptCount + 1, retry.maxAttempts)
                return lang.t(
                    "Retrying (\(currentAttempt)/\(retry.maxAttempts))…",
                    "正在重试 (\(currentAttempt)/\(retry.maxAttempts))…"
                )
            }
            if retry.attemptCount > 0 {
                return lang.t(
                    "Retrying (\(retry.attemptCount)/\(retry.maxAttempts)) · Waiting…",
                    "已重试 \(retry.attemptCount)/\(retry.maxAttempts) · 等待重连…"
                )
            }
        }
        return canSendNow
            ? lang.t("Queued · Retrying…", "已排队 · 正在重发…")
            : lang.t("Queued · Waiting for connection", "已排队 · 等待重连")
    }

    private func openImagePreview(_ presentation: ImagePreviewPresentation) {
        if let parentOpenImagePreview {
            parentOpenImagePreview(presentation)
        } else {
            imagePreviewPresentation = presentation
        }
    }

    private func openArtifactURI(_ uri: String) {
        if let parentInspectArtifact {
            parentInspectArtifact(uri)
        } else {
            attachedArtifactURI = uri
        }
    }

    private func openLongText(_ presentation: LongTextPresentation) {
        if let parentOpenLongText {
            parentOpenLongText(presentation)
        } else {
            localLongTextPresentation = presentation
        }
    }

    public var body: some View {
        let base = bubbleContent
            .onChange(of: stepIndex) { _, _ in
                if didCopyPrompt { didCopyPrompt = false }
                if isConfirmingRevert { isConfirmingRevert = false }
            }
        if onRequestRevert != nil && parentOpenImagePreview != nil && parentInspectArtifact != nil && parentOpenLongText != nil {
            // Fast path inside `CascadeChatViewController`: all modals are hoisted to one root host
            // so scrolling through dozens of user bubbles registers zero per-cell presentation anchors.
            base
        } else {
            base
                .pocketIonAlert(.revertConversation(lang, files: []), isPresented: $isConfirmingRevert, language: lang) {
                    guard let stepIndex else { return }
                    store?.revertConversationToStep(
                        stepIndex - 1,
                        conversationOnly: false,
                        restoredDraftText: promptText,
                        restoredUserInputItems: userInputItems,
                        longTextLimit: LongTextDeviceThreshold.lineLimit
                    )
                }
                .background {
                    // Isolate fullScreenCover/image-preview modal host onto a dedicated sibling anchor
                    // so SwiftUI never stacks two presentation hosts on the same view (CLI-IOS-008).
                    #if os(iOS)
                    Color.clear
                        .frame(width: 0, height: 0)
                        .fullScreenCover(item: $imagePreviewPresentation) { presentation in
                            FullScreenImagePreviewSheet(
                                items: presentation.items,
                                initialIndex: presentation.initialIndex,
                                store: store
                            )
                        }
                    #else
                    Color.clear
                        .frame(width: 0, height: 0)
                        .sheet(item: $imagePreviewPresentation) { presentation in
                            FullScreenImagePreviewSheet(
                                items: presentation.items,
                                initialIndex: presentation.initialIndex,
                                store: store
                            )
                        }
                    #endif
                }
                .background {
                    #if os(iOS)
                    Color.clear
                        .frame(width: 0, height: 0)
                        .fullScreenCover(item: $localLongTextPresentation) { presentation in
                            LongTextViewerView(
                                card: presentation.card,
                                store: store,
                                onClose: { localLongTextPresentation = nil }
                            )
                        }
                    #else
                    Color.clear
                        .frame(width: 0, height: 0)
                        .sheet(item: $localLongTextPresentation) { presentation in
                            LongTextViewerView(
                                card: presentation.card,
                                store: store,
                                onClose: { localLongTextPresentation = nil }
                            )
                        }
                    #endif
                }
                .remoteArtifactCover(uri: $attachedArtifactURI, store: store)
        }
    }

    private var bubbleContent: some View {
        let bubbleShape = UnevenRoundedRectangle(
            topLeadingRadius: 20,
            bottomLeadingRadius: 20,
            bottomTrailingRadius: 6,
            topTrailingRadius: 20,
            style: .continuous
        )
        let isDimmed = isFailedSend || isQueuedInOutbox
        let bubbleOpacity: Double = isDimmed ? 0.70 : 1.0
        let imageMedia = attachedMedia.filter(\.isImage)
        let nonImageMedia = attachedMedia.filter { !$0.isImage && $0.uri?.isEmpty == false }
        let handledMediaLabelsLower = Set((imageMedia + nonImageMedia).map { $0.label.lowercased() })
        let rawRemainingContextChips = contextChips.filter { !handledMediaLabelsLower.contains($0.lowercased()) }
        let longTextSplit = LongText.split(
            promptText: promptText,
            userInputItems: userInputItems,
            limit: LongTextDeviceThreshold.lineLimit
        )
        let effectiveBubbleText = longTextSplit.bubblePromptText
        let parsedPrompt = UserPromptCapsuleParser.parse(
            promptText: effectiveBubbleText,
            attachedMentions: rawRemainingContextChips,
            userInputItems: longTextSplit.bubbleUserInputItems,
            known: knownCommands
        )
        let hasTextBubbleBody = !(effectiveBubbleText?.isEmpty ?? true)
            || !parsedPrompt.segments.isEmpty
            || !parsedPrompt.remainingChips.isEmpty
            || !nonImageMedia.isEmpty

        return VStack(alignment: .trailing, spacing: PocketIonSpacing.s6) {
                if !imageMedia.isEmpty {
                    if imageMedia.count == 1, let only = imageMedia.first {
                        StepMediaThumbnailView(
                            media: only,
                            store: store,
                            width: 210,
                            height: 150,
                            cornerRadius: PocketIonRadii.codeBlock
                        ) {
                            openImagePreview(
                                ImagePreviewPresentation(
                                    items: imageMedia.map { ImagePreviewItem.fromStepMedia($0, stepIndex: stepIndex) },
                                    initialIndex: 0
                                )
                            )
                        }
                    } else {
                        let thumbnailSide: CGFloat = 88
                        let stripWidth = CGFloat(imageMedia.count) * thumbnailSide
                            + CGFloat(max(0, imageMedia.count - 1)) * PocketIonSpacing.s8
                        ScrollView(.horizontal, showsIndicators: false) {
                            HStack(spacing: PocketIonSpacing.s8) {
                                ForEach(Array(imageMedia.enumerated()), id: \.element.id) { idx, media in
                                    StepMediaThumbnailView(
                                        media: media,
                                        store: store,
                                        width: thumbnailSide,
                                        height: thumbnailSide,
                                        cornerRadius: PocketIonRadii.codeBlock
                                    ) {
                                        openImagePreview(
                                            ImagePreviewPresentation(
                                                items: imageMedia.map { ImagePreviewItem.fromStepMedia($0, stepIndex: stepIndex) },
                                                initialIndex: idx
                                            )
                                        )
                                    }
                                }
                            }
                        }
                        .scrollBounceBehavior(.basedOnSize, axes: .horizontal)
                        .frame(maxWidth: stripWidth)
                    }
                }

                if longTextSplit.hasCards {
                    VStack(alignment: .trailing, spacing: PocketIonSpacing.s6) {
                        ForEach(longTextSplit.cards) { card in
                            let sourceId = "longtext-step-\(stepIndex ?? -1)-\(card.index)"
                            LongTextCardView(
                                card: card,
                                sourceId: sourceId,
                                opacity: bubbleOpacity,
                                lang: lang
                            ) {
                                openLongText(LongTextPresentation(sourceId: sourceId, card: card))
                            }
                            .equatable()
                        }
                    }
                }

                if hasTextBubbleBody {
                    VStack(alignment: .leading, spacing: PocketIonSpacing.s6) {
                        if parsedPrompt.hasInlineCapsules {
                            UserPromptInlineTextView(
                                parsed: parsedPrompt,
                                foregroundOpacity: bubbleOpacity
                            )
                            .environment(\.openURL, OpenURLAction { url in
                                if let pr = AntigravityMarkdownParser.extractGitHubPRLinks(from: url.absoluteString).first {
                                    Task { @MainActor in
                                        store?.markPullRequestOpenedExternally(pr)
                                    }
                                }
                                return .systemAction
                            })
                        } else if let effectiveBubbleText, !effectiveBubbleText.isEmpty {
                            if Self.isPlainSingleParagraphText(effectiveBubbleText) {
                                SafeChunkedPlainTextView(
                                    text: effectiveBubbleText,
                                    style: MarkdownRenderVariant.userBubble.textStyle,
                                    color: isDimmed
                                        ? MarkdownRenderVariant.userBubble.textColor.opacity(bubbleOpacity)
                                        : MarkdownRenderVariant.userBubble.textColor,
                                    allowsTextSelection: inlineTextSelectionEnabled
                                )
                            } else {
                                AntigravityMarkdownView(
                                    markdown: effectiveBubbleText,
                                    variant: .userBubble,
                                    store: store,
                                    foregroundOpacity: bubbleOpacity
                                )
                            }
                        }

                        if !parsedPrompt.remainingChips.isEmpty {
                            PromptCapsuleWordsView(
                                capsules: parsedPrompt.remainingChips,
                                foregroundOpacity: bubbleOpacity
                            )
                            .environment(\.openURL, OpenURLAction { url in
                                if let pr = AntigravityMarkdownParser.extractGitHubPRLinks(from: url.absoluteString).first {
                                    Task { @MainActor in
                                        store?.markPullRequestOpenedExternally(pr)
                                    }
                                }
                                return .systemAction
                            })
                        }

                        ForEach(nonImageMedia) { file in
                            let address = file.uri ?? ""
                            SentFileButton(name: file.label, address: address, foregroundOpacity: bubbleOpacity) {
                                openArtifactURI(address)
                            }
                        }
                    }
                    .padding(.horizontal, PocketIonSpacing.s16)
                    .padding(.vertical, PocketIonSpacing.s12)
                    .background(
                        isDimmed
                            ? AntigravityTheme.surfaceBubble.opacity(bubbleOpacity)
                            : AntigravityTheme.surfaceBubble,
                        in: bubbleShape
                    )
                    .userBubbleWidth()
                }

                // Board 078 Queued Status Row Below Bubble
                if isQueuedInOutbox && !isFailedSend {
                    let canSendNow = isTargetHostOnline ?? (store?.canReplayQueuedMessageNow() ?? false)
                    HStack(spacing: PocketIonSpacing.s8) {
                        if retryingStatus?.isRetryingNow == true {
                            PocketIonRingSpinner(
                                size: PocketIonSpec.Ring.inline,
                                tint: AntigravityTheme.inkSecondary,
                                respectsShowDelay: false
                            )
                        }
                        Text(queuedRetryStatusLabel(canSendNow: canSendNow))
                            .pocketIonFont(.caption1)
                            .foregroundStyle(AntigravityTheme.inkSecondary)

                        if canSendNow, let store {
                            Button {
                                AntigravityHaptics.sent()
                                Task { await store.replayPendingOutboxNow() }
                            } label: {
                                Text(lang.t("Send now", "立即发送"))
                                    .pocketIonFont(.caption1Bold)
                                    .foregroundStyle(AntigravityTheme.inkReading)
                            }
                            .buttonStyle(.plain)
                            .accessibilityIdentifier("btn-user-queued-send-now")
                        }
                    }
                    .padding(.trailing, PocketIonSpacing.s2)
                    .accessibilityIdentifier("step-user-queued-badge")
                }

                if let failedReason = failedSendError {
                    failedSendActionRow(reason: failedReason)
                }

                if showsPendingSteerBadge && deliveryStrategy == .nextInvocation && !isQueuedInOutbox && !isFailedSend {
                    HStack(spacing: PocketIonSpacing.s4) {
                        Image(systemName: "bolt.fill")
                            .font(.system(size: PocketIonMetrics.IconSize.inline, weight: .bold))
                        Text(lang.t("Steered · Next step", "已引导 · 下一步生效"))
                            .pocketIonFont(.caption1Bold)
                    }
                    .foregroundStyle(PocketIonAccentSlot.amber.textColor)
                    .accessibilityIdentifier("step-user-steered-badge")
                }
        }
        .frame(maxWidth: .infinity, alignment: .trailing)
    }

    @ViewBuilder
    private func failedSendActionRow(reason: String) -> some View {
        let trimmedReason = reason.trimmingCharacters(in: .whitespacesAndNewlines)
        let retrySuffix: String = failedSendAttemptCount > 0
            ? lang.t(" (retried \(failedSendAttemptCount)×)", "（已重试 \(failedSendAttemptCount) 次）")
            : ""
        let missingSkill = MissingSkill.name(in: trimmedReason)
        let summaryLabel: String = if let missingSkill {
            PocketIonWords.couldntFind(missingSkill, lang)
        } else {
            [PocketIonWords.couldntSend(lang), PocketIonStoredErrorWords.why(
                reason,
                computer: store?.openConversationComputerName(lang),
                lang,
                isCloudRelay: store?.isOverRelay == true
            )]
                .compactMap { $0 }
                .joined(separator: " · ") + retrySuffix
        }

        VStack(alignment: .trailing, spacing: PocketIonSpacing.s6) {
            HStack(spacing: PocketIonSpacing.s6) {
                Image(systemName: "exclamationmark.triangle.fill")
                    .font(.system(size: PocketIonMetrics.IconSize.inline, weight: .semibold))
                    .foregroundStyle(PocketIonAccentSlot.coral.textColor)

                Text(summaryLabel)
                    .pocketIonFont(.caption1)
                    .foregroundStyle(PocketIonAccentSlot.coral.textColor)
                    .multilineTextAlignment(.trailing)
                    .lineLimit(2)
                    .fixedSize(horizontal: false, vertical: true)
                    .accessibilityIdentifier("step-user-failed-reason")
            }

            HStack(spacing: PocketIonSpacing.s8) {
                if let onDismissFailedSend {
                    PocketIonCapsuleButton(
                        PocketIonWords.delete(lang),
                        role: .quietDestructive,
                        size: .compact,
                        accessibilityIdentifier: "btn-user-failed-dismiss",
                        action: onDismissFailedSend
                    )
                }

                // Sent again, it would fail again: a message with a skill that is gone is edited instead.
                if let sendAgain = missingSkill == nil ? onRetryFailedSend : onEditFailedSend {
                    PocketIonCapsuleButton(
                        missingSkill == nil ? PocketIonWords.retry(lang) : PocketIonWords.edit(lang),
                        systemImage: missingSkill == nil ? "arrow.clockwise" : "pencil",
                        role: .secondary,
                        size: .compact,
                        accessibilityIdentifier: missingSkill == nil ? "btn-user-failed-retry" : "btn-user-failed-edit",
                        action: sendAgain
                    )
                }
            }
        }
        .padding(.trailing, PocketIonSpacing.s2)
        .accessibilityElement(children: .contain)
        .accessibilityIdentifier("step-user-failed-actions")
    }

}

/// Subtle left-aligned footer row beneath the latest completed assistant reply (`Copy · Fork · Good · Bad · time`),
/// aligned with UE v3 Simple (`v2-ios-steps-messages`). Older replies rely on long-press context menu only.
private struct AssistantMessageFooterRow: View {
    let proseText: String
    let stepIndex: Int
    let selectedFeedback: MessageFeedbackKind?
    let onSelectFeedback: (MessageFeedbackKind) -> Void
    var forkTargets: [ForkConversationTarget] = []
    var isHistoricalFork: Bool = false
    var isForking: Bool = false
    var createdAt: Date? = nil
    var onFork: (ForkConversationTarget) -> Void = { _ in }
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @Environment(\.appLanguage) private var lang
    @Environment(\.dynamicTypeSize) private var textSize
    @State private var didCopy: Bool = false
    @State private var showFeedbackToast: Bool = false
    @State private var feedbackToastTask: Task<Void, Never>? = nil

    private func forkTargetTitle(_ target: ForkConversationTarget) -> String {
        switch target {
        case .newWorktree:
            return lang.t("Fork in new worktree", "在新的 Worktree 中分叉")
        case .newWorkspace:
            return lang.t("Fork in new project", "在新的项目中分叉")
        case .currentWorkspace, .unspecified:
            return lang.t("Fork in current folder", "在当前文件夹中分叉")
        }
    }

    private func forkTargetSubtitle(_ target: ForkConversationTarget) -> String {
        switch target {
        case .newWorktree:
            return lang.t(
                "Creates a git worktree of this repository, with a working copy of its own.",
                "为当前仓库创建新的 Git Worktree，拥有独立工作副本。"
            )
        case .newWorkspace:
            return isHistoricalFork
                ? lang.t(
                    "A copy of the project as it was at this step.",
                    "复制项目在此步骤时的状态。"
                )
                : lang.t(
                    "A full copy of this project, uncommitted changes included.",
                    "完整复制当前项目，包括未提交的改动。"
                )
        case .currentWorkspace, .unspecified:
            return isHistoricalFork
                ? lang.t(
                    "Rewinds the conversation only. Files in this folder stay as they are now.",
                    "仅分叉对话上下文到此步骤，当前文件夹的文件保持不变。"
                )
                : lang.t(
                    "Keeps working in this folder. Nothing is copied.",
                    "继续在当前文件夹工作，不复制文件。"
                )
        }
    }

    private func thumbForeground(for kind: MessageFeedbackKind) -> Color {
        guard let selectedFeedback else {
            return AntigravityTheme.inkSecondary
        }
        return selectedFeedback == kind
            ? AntigravityTheme.inkReading
            : AntigravityTheme.inkMuted.opacity(0.45)
    }

    /// Each button looks 32 wide with 4 between them; its touch target takes the gaps, and the space above up to 44.
    private static let buttonSize: CGFloat = 32
    private static let hitWidth: CGFloat = 36
    private static let hitHeight: CGFloat = 44
    /// Space between the reply and the buttons.
    private static let topSpacing: CGFloat = 8
    /// The first glyph stands on the text's margin.
    private static let leadingOffset: CGFloat = -7

    private func actionIcon(_ systemName: String, color: Color, isLit: Bool = false) -> some View {
        Image(systemName: systemName)
            .font(.subheadline)
            .foregroundStyle(color)
            .frame(width: Self.buttonSize, height: Self.buttonSize)
            .background(Circle().fill(isLit ? AntigravityTheme.surfaceWell : Color.clear))
            .frame(width: Self.hitWidth, height: Self.hitHeight, alignment: .bottom)
            .contentShape(Rectangle())
    }

    var body: some View {
        VStack(alignment: .leading, spacing: PocketIonSpacing.s6) {
            HStack(alignment: .bottom, spacing: 0) {
                Button {
                    MarkdownClipboardHelper.copyText(proseText)
                    didCopy = true
                    Task { @MainActor in
                        try? await Task.sleep(nanoseconds: 1_500_000_000)
                        didCopy = false
                    }
                } label: {
                    actionIcon(
                        didCopy ? "checkmark" : "doc.on.doc",
                        color: didCopy ? PocketIonAccentSlot.emerald.textColor : AntigravityTheme.inkSecondary,
                        isLit: didCopy
                    )
                }
                .buttonStyle(.plain)
                .accessibilityLabel(didCopy ? lang.t("Copied", "已复制") : lang.t("Copy response", "复制回复"))
                .accessibilityIdentifier("btn-assistant-copy-\(stepIndex)")

                if !forkTargets.isEmpty {
                    if isForking {
                        PocketIonRingSpinner(
                            size: PocketIonSpec.Ring.inline,
                            tint: AntigravityTheme.inkSecondary,
                            respectsShowDelay: false,
                            label: lang.t("Creating the forked conversation", "正在创建分叉对话")
                        )
                        .frame(width: Self.hitWidth, height: Self.buttonSize)
                        .accessibilityIdentifier("btn-assistant-fork-\(stepIndex)")
                    } else {
                        Menu {
                            ForEach(forkTargets, id: \.self) { target in
                                Button {
                                    onFork(target)
                                } label: {
                                    Text(forkTargetTitle(target))
                                    Text(forkTargetSubtitle(target))
                                    Image(systemName: target == .newWorktree ? "arrow.triangle.branch" : "folder")
                                }
                            }
                        } label: {
                            actionIcon("arrow.triangle.branch", color: AntigravityTheme.inkSecondary)
                        }
                        .buttonStyle(.plain)
                        .accessibilityLabel(lang.t("Fork conversation", "分叉对话"))
                        .accessibilityIdentifier("btn-assistant-fork-\(stepIndex)")
                    }
                }

                Button {
                    onSelectFeedback(.positive)
                } label: {
                    let isSelected = selectedFeedback == .positive
                    actionIcon(
                        isSelected ? "hand.thumbsup.fill" : "hand.thumbsup",
                        color: thumbForeground(for: .positive),
                        isLit: isSelected
                    )
                }
                .buttonStyle(.plain)
                .accessibilityLabel(lang.t("Good response", "赞"))
                .accessibilityValue(selectedFeedback == .positive ? "selected" : "unselected")
                .accessibilityAddTraits(selectedFeedback == .positive ? .isSelected : [])
                .accessibilityIdentifier("btn-assistant-thumbs-up-\(stepIndex)")

                Button {
                    onSelectFeedback(.negative)
                } label: {
                    let isSelected = selectedFeedback == .negative
                    actionIcon(
                        isSelected ? "hand.thumbsdown.fill" : "hand.thumbsdown",
                        color: thumbForeground(for: .negative),
                        isLit: isSelected
                    )
                }
                .buttonStyle(.plain)
                .accessibilityLabel(lang.t("Bad response", "踩"))
                .accessibilityValue(selectedFeedback == .negative ? "selected" : "unselected")
                .accessibilityAddTraits(selectedFeedback == .negative ? .isSelected : [])
                .accessibilityIdentifier("btn-assistant-thumbs-down-\(stepIndex)")

                TimedText(createdAt, lang) { $0 ?? "" }
                    .font(.caption)
                    .foregroundStyle(AntigravityTheme.inkMuted)
                    .lineLimit(1)
                    .fixedSize()
                    .frame(minHeight: Self.buttonSize)
                    .padding(.leading, PocketIonSpacing.s6)
                    // The time isn't inside a button, so it grows with the text of the reply.
                    .dynamicTypeSize(textSize)

                Spacer(minLength: 0)
            }
            // The buttons keep their size, so their glyphs stop growing before they fill it.
            .dynamicTypeSize(...DynamicTypeSize.xxxLarge)
            .padding(.leading, Self.leadingOffset - (Self.hitWidth - Self.buttonSize) / 2)

            if showFeedbackToast {
                Text(lang.t("Thanks for your feedback!", "感谢你的反馈！"))
                    .pocketIonFont(.footnote)
                    .foregroundStyle(AntigravityTheme.inkReading)
                    .padding(.horizontal, PocketIonSpacing.s12)
                    .padding(.vertical, PocketIonSpacing.s8)
                    .frame(maxWidth: .infinity, alignment: .leading)
                    .background(AntigravityTheme.surfaceCard)
                    .overlay(
                        RoundedRectangle(cornerRadius: PocketIonRadii.codeBlock, style: .continuous)
                            .stroke(AntigravityTheme.glassHairline, lineWidth: 0.75)
                    )
                    .clipShape(RoundedRectangle(cornerRadius: PocketIonRadii.codeBlock, style: .continuous))
                    .accessibilityIdentifier("toast-assistant-feedback-\(stepIndex)")
                    .transition(.opacity)
            }
        }
        .padding(.top, Self.topSpacing - (Self.hitHeight - Self.buttonSize))
        .onChange(of: selectedFeedback) { _, newValue in
            feedbackToastTask?.cancel()
            feedbackToastTask = nil
            if newValue != nil {
                withAnimation(AntigravityMotion.fade(0.16, reduceMotion: reduceMotion)) {
                    showFeedbackToast = true
                }
                feedbackToastTask = Task { @MainActor in
                    try? await Task.sleep(nanoseconds: 2_000_000_000)
                    guard !Task.isCancelled else { return }
                    withAnimation(AntigravityMotion.fade(0.16, reduceMotion: reduceMotion)) {
                        showFeedbackToast = false
                    }
                }
            } else {
                withAnimation(AntigravityMotion.fade(0.12, reduceMotion: reduceMotion)) {
                    showFeedbackToast = false
                }
            }
        }
        .onDisappear {
            feedbackToastTask?.cancel()
            feedbackToastTask = nil
        }
    }
}

/// Collapsible `✦ Thought for 14s ⌄` reasoning card (`row-thought-14s` — Boards 075 & 157).
public struct CollapsibleThoughtRowView: View {
    public let durationSeconds: Int
    public let reasoningSummary: String
    public let isStreaming: Bool
    public let startedAt: Date?
    public let store: AntigravitySessionStore?
    @Environment(\.appLanguage) private var lang
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @State private var isExpanded: Bool = false

    public init(
        durationSeconds: Int = 14,
        reasoningSummary: String = "Inspected internal/middleware router chain, verified token-bucket concurrency lock contention, and prepared vegeta load profile.",
        isStreaming: Bool = false,
        startedAt: Date? = nil,
        store: AntigravitySessionStore? = nil
    ) {
        self.durationSeconds = durationSeconds
        self.reasoningSummary = reasoningSummary
        self.isStreaming = isStreaming
        self.startedAt = startedAt
        self.store = store
    }

    private var thoughtLabel: String {
        PocketIonWords.thoughtFor(PocketIonTime.took(durationSeconds, lang), lang)
    }

    public var body: some View {
        PocketIonGroupedCard {
            Button {
                let nextExpanded = !isExpanded
                let anim = nextExpanded
                    ? AntigravityMotion.expandHeight(reduceMotion: reduceMotion)
                    : AntigravityMotion.collapseHeight(reduceMotion: reduceMotion)
                withAnimation(anim) {
                    isExpanded = nextExpanded
                }
            } label: {
                HStack(spacing: PocketIonSpacing.rowLeadToTextGap) {
                    Group {
                        if isStreaming {
                            PocketIonRingSpinner(
                                size: PocketIonSpec.Ring.inline,
                                tint: AntigravityTheme.inkReading,
                                respectsShowDelay: false
                            )
                        } else {
                            Image(systemName: "sparkles")
                                .font(.system(size: 15, weight: .medium))
                                .foregroundStyle(AntigravityTheme.inkSecondary)
                        }
                    }
                    .frame(width: PocketIonSpacing.rowLeadSlotWidth, alignment: .center)

                    if isStreaming {
                        Text(PocketIonWords.nowThinking(lang))
                            .pocketIonFont(.subheadSemibold)
                            .foregroundStyle(AntigravityTheme.inkReading)
                    } else {
                        Text(thoughtLabel)
                            .pocketIonFont(.subheadSemibold)
                            .foregroundStyle(AntigravityTheme.inkReading)
                    }

                    Spacer(minLength: PocketIonSpacing.s8)

                    Image(systemName: "chevron.right")
                        .font(.system(size: PocketIonMetrics.IconSize.inline, weight: .semibold))
                        .foregroundStyle(AntigravityTheme.inkSecondary)
                        .rotationEffect(.degrees(isExpanded ? 90 : 0))
                        .animation(AntigravityMotion.chevronRotate(reduceMotion: reduceMotion), value: isExpanded)
                }
                .padding(.leading, PocketIonSpacing.rowLeadingInset)
                .padding(.trailing, PocketIonSpacing.rowTrailingInset)
                .padding(.vertical, PocketIonSpacing.s12)
                .frame(minHeight: PocketIonSpacing.streamCardMinHeight)
                .contentShape(Rectangle())
            }
            .buttonStyle(.plain)
            .accessibilityIdentifier("row-thought-14s")

            if isExpanded {
                Rectangle()
                    .fill(AntigravityTheme.glassHairline)
                    .frame(height: 1)

                let trimmed = reasoningSummary.trimmingCharacters(in: .whitespacesAndNewlines)
                Group {
                    if !trimmed.isEmpty {
                        AntigravityMarkdownView(markdown: reasoningSummary, variant: .thought, store: store)
                    } else if isStreaming {
                        Text(lang.t("Reading the project and planning the next steps…", "正在阅读项目并规划下一步…"))
                            .pocketIonFont(.footnote)
                            .foregroundStyle(AntigravityTheme.inkSecondary)
                    }
                }
                .padding(.horizontal, PocketIonSpacing.s16)
                .padding(.vertical, PocketIonSpacing.s12)
                .frame(maxWidth: .infinity, alignment: .leading)
                .transition(.opacity)
            }
        }
        .onChange(of: reasoningSummary) { _, _ in
            if isExpanded { isExpanded = false }
        }
    }
}

/// Embedded **Implementation Plan** artifact card (`card-artifact-plan` — Boards 034 & 035).
public struct EmbeddedImplementationPlanCardView: View {
    public let title: String
    public let statusSubtitle: String
    public let onTap: () -> Void

    public init(
        title: String = "Implementation Plan",
        statusSubtitle: String = "Approved · 2 comments addressed",
        onTap: @escaping () -> Void
    ) {
        self.title = title
        self.statusSubtitle = statusSubtitle
        self.onTap = onTap
    }

    public var body: some View {
        Button {
            onTap()
        } label: {
            PocketIonGroupedCard {
                PocketIonListRow(
                    leading: .badge(systemName: "doc.text.fill", slot: .violet),
                    title: title,
                    subtitle: statusSubtitle,
                    showsChevron: true,
                    minHeight: 56,
                    trailingInset: PocketIonSpacing.rowTrailingInset
                )
            }
        }
        .buttonStyle(.pocketIonRow)
        .accessibilityIdentifier("card-artifact-plan")
    }
}

/// **7-Segment Task Progress Card** (`card-task-progress-7seg` — Board 076):
/// Renders exact UE07 showcase fixture when initialized with defaults, and renders real live
/// `TaskBoundaryPayload` (`taskName`, `taskStatus`, `taskSummary`, `checklist`) on live sessions.
public struct SevenSegmentTaskProgressCardView: View {
    public let completedCount: Int
    public let totalCount: Int
    public let elapsedLabel: String
    public let taskName: String?
    public let taskStatus: String?
    public let taskSummary: String?
    public let checklist: [TaskChecklistItem]?
    @Environment(\.appLanguage) private var lang

    public init(
        completedCount: Int = 4,
        totalCount: Int = 7,
        elapsedLabel: String = "2m 41s",
        taskName: String? = nil,
        taskStatus: String? = nil,
        taskSummary: String? = nil,
        checklist: [TaskChecklistItem]? = nil
    ) {
        self.completedCount = completedCount
        self.totalCount = totalCount
        self.elapsedLabel = elapsedLabel
        self.taskName = taskName
        self.taskStatus = taskStatus
        self.taskSummary = taskSummary
        self.checklist = checklist
    }

    private var isStaticShowcaseMode: Bool {
        taskName == nil && taskStatus == nil && taskSummary == nil && checklist == nil
    }

    private var headerTitle: String {
        if let taskName, !taskName.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
            if totalCount > 0 {
                return "\(taskName) · \(completedCount)/\(totalCount)"
            }
            return taskName
        }
        return lang.t(
            "Task · \(completedCount) of \(totalCount) done",
            "任务 · 已完成 \(completedCount)/\(totalCount)"
        )
    }

    public var body: some View {
        VStack(alignment: .leading, spacing: PocketIonSpacing.s8) {
            HStack(spacing: PocketIonSpacing.s8) {
                Text(headerTitle)
                    .pocketIonFont(.subheadSemibold)
                    .fontWeight(.bold)
                    .foregroundStyle(AntigravityTheme.inkReading)
                    .lineLimit(2)
                Spacer(minLength: PocketIonSpacing.s6)
                if !elapsedLabel.isEmpty {
                    Text(elapsedLabel)
                        .pocketIonFont(.monoRegular)
                        .foregroundStyle(AntigravityTheme.inkSecondary)
                }
            }

            if totalCount > 0 {
                PocketIonSegmentedProgressBar(
                    completedCount: completedCount,
                    totalCount: min(12, totalCount),
                    completedSlot: .ionBlue,
                    activeSlot: .amber,
                    isActivePulsing: !isStaticShowcaseMode
                )
            }

            if isStaticShowcaseMode {
                VStack(alignment: .leading, spacing: PocketIonSpacing.s8) {
                    HStack(spacing: PocketIonSpacing.s8) {
                        Image(systemName: "checkmark")
                            .font(.system(size: PocketIonMetrics.IconSize.inline, weight: .bold))
                            .foregroundStyle(PocketIonAccentSlot.emerald.textColor)
                            .frame(width: 14)
                        Text("Wire limiter into router")
                            .pocketIonFont(.footnote)
                            .foregroundStyle(AntigravityTheme.inkReading)
                        Spacer()
                    }

                    HStack(spacing: PocketIonSpacing.s8) {
                        Image(systemName: "checkmark")
                            .font(.system(size: PocketIonMetrics.IconSize.inline, weight: .bold))
                            .foregroundStyle(PocketIonAccentSlot.emerald.textColor)
                            .frame(width: 14)
                        Text("go test ./internal/...")
                            .pocketIonFont(.monoRegular)
                            .foregroundStyle(AntigravityTheme.inkReading)
                        Spacer()
                        Text("42 passed")
                            .pocketIonFont(.footnoteSemibold)
                            .foregroundStyle(PocketIonAccentSlot.emerald.textColor)
                    }

                    HStack(spacing: PocketIonSpacing.s8) {
                        PocketIonStatusDot(slot: .amber, diameter: 8)
                            .frame(width: 14)
                        Text("Load test with vegeta")
                            .pocketIonFont(.footnoteSemibold)
                            .foregroundStyle(PocketIonAccentSlot.amber.textColor)
                        Spacer()
                    }
                }
            } else if let checklist, !checklist.isEmpty {
                VStack(alignment: .leading, spacing: PocketIonSpacing.s8) {
                    ForEach(checklist) { item in
                        HStack(spacing: PocketIonSpacing.s8) {
                            checklistStatusIcon(for: item.status)
                            Text(item.title)
                                .pocketIonFont((item.status == .waiting || item.status == .inProgress) ? .footnoteSemibold : .footnote)
                                .foregroundStyle(checklistTextColor(for: item.status))
                                .lineLimit(2)
                            Spacer()
                            if let badge = item.trailingBadge, !badge.isEmpty {
                                Text(badge)
                                    .pocketIonFont(.caption1Bold)
                                    .foregroundStyle(PocketIonAccentSlot.emerald.textColor)
                            }
                        }
                    }
                }
            } else {
                VStack(alignment: .leading, spacing: PocketIonSpacing.s4) {
                    if let status = taskStatus?.trimmingCharacters(in: .whitespacesAndNewlines), !status.isEmpty {
                        HStack(spacing: PocketIonSpacing.s8) {
                            PocketIonRingSpinner(
                                size: PocketIonSpec.Ring.inline,
                                tint: AntigravityTheme.inkReading,
                                respectsShowDelay: false
                            )
                            Text(status)
                                .pocketIonFont(.footnoteSemibold)
                                .foregroundStyle(AntigravityTheme.inkReading)
                                .fixedSize(horizontal: false, vertical: true)
                        }
                    }
                    if let summary = taskSummary?.trimmingCharacters(in: .whitespacesAndNewlines),
                       !summary.isEmpty,
                       summary != taskStatus?.trimmingCharacters(in: .whitespacesAndNewlines) {
                        Text(summary)
                            .pocketIonFont(.footnote)
                            .foregroundStyle(AntigravityTheme.inkSecondary)
                            .fixedSize(horizontal: false, vertical: true)
                    }
                }
            }
        }
        .padding(.top, PocketIonSpacing.s12)
        .padding(.bottom, PocketIonSpacing.s12)
        .padding(.leading, PocketIonSpacing.s16)
        .padding(.trailing, PocketIonSpacing.rowTrailingInset)
        .background(AntigravityTheme.surfaceCard)
        .clipShape(RoundedRectangle(cornerRadius: PocketIonRadii.card, style: .continuous))
        .overlay(
            RoundedRectangle(cornerRadius: PocketIonRadii.card, style: .continuous)
                .strokeBorder(AntigravityTheme.glassHairline, lineWidth: 1)
        )
        .accessibilityElement(children: .contain)
        .accessibilityIdentifier("card-task-progress-7seg")
    }

    @ViewBuilder
    private func checklistStatusIcon(for status: TaskChecklistStatus) -> some View {
        switch status {
        case .done:
            Image(systemName: "checkmark")
                .font(.system(size: PocketIonMetrics.IconSize.inline, weight: .bold))
                .foregroundStyle(PocketIonAccentSlot.emerald.textColor)
                .frame(width: 14)
        case .waiting:
            PocketIonStatusDot(slot: .amber, diameter: 8)
                .frame(width: 14)
        case .inProgress:
            PocketIonRingSpinner(size: PocketIonSpec.Ring.inline, tint: AntigravityTheme.inkReading, respectsShowDelay: false)
                .frame(width: 14)
        case .pending:
            Circle()
                .strokeBorder(AntigravityTheme.inkMuted, lineWidth: 1.5)
                .frame(width: 10, height: 10)
                .frame(width: 14)
        }
    }

    private func checklistTextColor(for status: TaskChecklistStatus) -> Color {
        switch status {
        case .waiting: return PocketIonAccentSlot.amber.textColor
        case .inProgress, .done: return AntigravityTheme.inkReading
        case .pending: return AntigravityTheme.inkSecondary
        }
    }
}

/// **Inline `Run this command?` v2 Liquid Glass Approval Card** (`card-command-approval` — Boards 034, 038, 039):
/// Displays monospaced command with risk highlighting, left `Deny` (`btn-command-deny`)
/// and right monochrome prominent `Allow` (`btn-command-allow-faceid`).
public struct InlineCommandApprovalCardView: View {
    private enum ResolutionOutcome {
        case denied
        case approvedFaceID
    }

    @Bindable public var store: AntigravitySessionStore
    public let commandLine: String
    public let stepIndex: Int?
    public let hostName: String?
    @State private var resolutionState: ResolutionOutcome? = nil

    public init(
        store: AntigravitySessionStore,
        commandLine: String = "vegeta attack -rate=2000/s -duration=30s \\\n  -targets=load/transfers.txt | vegeta\nreport",
        stepIndex: Int? = nil,
        hostName: String? = nil
    ) {
        self.store = store
        self.commandLine = commandLine
        self.stepIndex = stepIndex
        self.hostName = hostName
    }

    private var lang: AppLanguage { store.appearancePreferences.language }

    private var headerTitle: String {
        switch resolutionState {
        case .denied:
            return lang.t("Command denied", "已拒绝执行")
        case .approvedFaceID:
            return lang.t("Command approved", "已批准执行")
        case nil:
            return PocketIonWords.runThisCommand(lang)
        }
    }

    private var displayCommandLine: String {
        let trimmed = commandLine.trimmingCharacters(in: .whitespacesAndNewlines)
        return trimmed.isEmpty ? lang.t("Confirm pending terminal command", "确认待执行的终端命令") : commandLine
    }

    public var body: some View {
        let riskLine = CommandRiskAnalyzer.riskSummaryLine(in: displayCommandLine, secondaryNote: nil, lang: lang)
        let lineMetrics = ApprovalCodeWellMetrics.measure(displayCommandLine)

        VStack(alignment: .leading, spacing: PocketIonSpacing.s12) {
            Text(headerTitle)
                .pocketIonFont(.headline, maxPointSize: 20)
                .foregroundStyle(AntigravityTheme.inkReading)
                .lineLimit(2)
                .fixedSize(horizontal: false, vertical: true)
                .frame(maxWidth: .infinity, alignment: .leading)

            if let riskLine {
                HStack(alignment: .center, spacing: PocketIonSpacing.s6) {
                    Image(systemName: "exclamationmark.triangle.fill")
                        .font(.system(size: 13, weight: .semibold))
                        .foregroundStyle(PocketIonAccentSlot.amber.swatchColor)
                        .accessibilityHidden(true)
                    Text(riskLine)
                        .font(.footnote)
                        .foregroundStyle(AntigravityTheme.inkSecondary)
                        .lineLimit(1)
                        .truncationMode(.tail)
                }
            }

            ApprovalScrollableCodeBox(
                text: displayCommandLine,
                isMonospaced: true,
                lineSpacing: 3.5,
                horizontalPadding: PocketIonSpacing.s12,
                verticalPadding: PocketIonSpacing.s12,
                maxHeight: .infinity,
                maxCollapsedLines: lineMetrics.shouldCollapse ? ApprovalCodeWellMetrics.maxCollapsedLines : nil,
                showsContainerChrome: true
            )

            PocketIonApprovalActionPair(
                denyTitle: PocketIonWords.deny(lang),
                allowTitle: PocketIonWords.allow(lang),
                allowSystemImage: nil,
                denyWidth: 104,
                denyRole: .glass,
                denyAccessibilityIdentifier: "btn-command-deny",
                allowAccessibilityIdentifier: "btn-command-allow-faceid",
                onDeny: {
                    resolutionState = .denied
                    if let targetIdx = stepIndex ?? store.pendingWaitingStep?.stepIndex {
                        store.resolveWaitingStep(stepIndex: targetIdx, decision: .reject)
                    }
                },
                onAllow: {
                    commitDirectApproval()
                }
            )
        }
        .padding(PocketIonSpacing.s16)
        .antigravityLiquidGlass(
            in: RoundedRectangle(cornerRadius: PocketIonRadii.dock, style: .continuous),
            isInteractive: false
        )
        .accessibilityElement(children: .contain)
        .accessibilityIdentifier("card-command-approval")
    }

    private func commitDirectApproval() {
        resolutionState = .approvedFaceID
        if let targetIdx = stepIndex ?? store.pendingWaitingStep?.stepIndex {
            store.resolveWaitingStep(stepIndex: targetIdx, decision: .allowOnce)
        }
    }
}

// MARK: - Live Trajectory Step Cell Views (Preserved & Expanded for Full Compatibility)

/// The mark of the plan item that a running turn is at.
private struct StepPlanFourDotIndicatorView: View {
    let isAnimated: Bool
    let tint: Color
    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    private static let dotSize: CGFloat = 3.2
    private static let spacing: CGFloat = 2.6
    /// Full sinusoidal pulse period (`0.75s` half-cycle matching the intended gentle pulse).
    private static let cycleDuration: Double = 1.5

    var body: some View {
        let animate = isAnimated && !reduceMotion
        // Drive the 2x2 dot pulse with a self-contained `TimelineView` + `Canvas` instead of
        // `withAnimation(.repeatForever)` in `.onAppear`: repeating SwiftUI transactions inside
        // `UICollectionView` `UIHostingConfiguration` cells leak onto the enclosing `Button` and make the whole
        // list flash.
        Group {
            if animate {
                TimelineView(.animation(minimumInterval: 1.0 / 24.0)) { context in
                    let t = context.date.timeIntervalSinceReferenceDate
                    let wave = 0.5 - 0.5 * cos(t * (2.0 * .pi / Self.cycleDuration))
                    fourDotCanvas(
                        diagonalAlphaA: 0.35 + 0.60 * wave,
                        diagonalAlphaB: 0.95 - 0.60 * wave
                    )
                }
            } else {
                fourDotCanvas(diagonalAlphaA: 0.95, diagonalAlphaB: 0.95)
            }
        }
        .accessibilityHidden(true)
    }

    private func fourDotCanvas(diagonalAlphaA: Double, diagonalAlphaB: Double) -> some View {
        Canvas { ctx, size in
            let d = Self.dotSize
            let s = Self.spacing
            let gridSide = d * 2 + s
            let originX = (size.width - gridSide) * 0.5
            let originY = (size.height - gridSide) * 0.5
            let colorA = tint.opacity(diagonalAlphaA)
            let colorB = tint.opacity(diagonalAlphaB)

            ctx.fill(
                Path(ellipseIn: CGRect(x: originX, y: originY, width: d, height: d)),
                with: .color(colorA)
            )
            ctx.fill(
                Path(ellipseIn: CGRect(x: originX + d + s, y: originY, width: d, height: d)),
                with: .color(colorB)
            )
            ctx.fill(
                Path(ellipseIn: CGRect(x: originX, y: originY + d + s, width: d, height: d)),
                with: .color(colorB)
            )
            ctx.fill(
                Path(ellipseIn: CGRect(x: originX + d + s, y: originY + d + s, width: d, height: d)),
                with: .color(colorA)
            )
        }
    }
}

// MARK: - Steps v4 Rail Primitives (`v2_steps_rail.py`: one rail, one line, names not paths)

/// At the default text size. Rows multiply these by the reader's text size (`MarkdownTextMetrics.scale`).
public enum StepsRailMetrics {
    /// Gutter width (`22pt` iOS per `v2_steps_rail.py` `SZ['ios']`).
    public static let gutterWidth: CGFloat = 22
    /// Single-line row height (`34pt` iOS; center `c = 17pt`).
    public static let rowHeight: CGFloat = 34
    /// Gap radius around each mark (`c - 8` top, `c + 8` bottom -> ~4pt breathing gap around marks).
    public static let markGapRadius: CGFloat = 8
    public static let lineWidth: CGFloat = 1
    /// Text column leading inset past the 22pt gutter (`4pt`).
    public static let textLeadingFromGutter: CGFloat = 4
    /// Mono command fallback font size (`0.9em` = `13.5pt`).
    public static let monoFontSize: CGFloat = 13.5
    /// Inline diff counter font size (`0.82em` = `12.3pt`).
    public static let diffFontSize: CGFloat = 12.3
    /// Inline disclosure chevron box (`11pt`, `5pt` right after text).
    public static let chevronSize: CGFloat = 11
    public static let chevronLeadingGap: CGFloat = 5
    public static let diffLeadingGap: CGFloat = 6
    public static let doneDotSize: CGFloat = 5
    public static let statusDotSize: CGFloat = 6
    public static let foldRingSize: CGFloat = 7
    public static let skipRingSize: CGFloat = 8
    public static let spinnerSize: CGFloat = 12
    public static let spinnerStrokeWidth: CGFloat = 1.8
    public static let ringStrokeWidth: CGFloat = 1.5
    /// A note on the rail: its text is 5 away from the rows around it.
    public static let noteVerticalInset: CGFloat = 5
    /// Work line, live line, background tasks line: one line of text in a 52 pt button.
    public static let lineTextHeight: CGFloat = 20
    /// Ring at the start of the live line and of the background tasks line.
    public static let lineRingSize: CGFloat = 13
    public static let lineRingGap: CGFloat = 8
    /// The plan of a finished turn, under its open line.
    public static let planRowHeight: CGFloat = 28
    public static let planMarkSize: CGFloat = 15
    public static let planMarkGap: CGFloat = 8
    public static let planLeadingInset: CGFloat = 3
    public static let planBottomSpacing: CGFloat = 6
    public static let expandSpring: Animation = AntigravityMotion.expandHeight()
}

public enum StepsRailMarkKind: Equatable, Sendable {
    case done
    case live
    case fail
    case wait
    case fold
    case skip
}

public enum StepsRailChevronDirection: Equatable, Sendable {
    case right
    case down
}

/// The chevron after a line or a step: an 11 pt box with a 3 x 6 stroke in it. The SF Symbol of that size is half as big
/// again. It turns down when its row is open.
private struct StepsRailChevronView: View {
    let isOpen: Bool
    let scale: CGFloat
    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    var body: some View {
        StepsRailChevronShape()
            .stroke(
                AntigravityTheme.inkMuted,
                style: StrokeStyle(lineWidth: 1.1 * scale, lineCap: .round, lineJoin: .round)
            )
            .frame(width: StepsRailMetrics.chevronSize * scale, height: StepsRailMetrics.chevronSize * scale)
            .rotationEffect(.degrees(isOpen ? 90 : 0))
            .animation(reduceMotion ? nil : .easeOut(duration: 0.25), value: isOpen)
            .accessibilityHidden(true)
    }
}

private struct StepsRailChevronShape: Shape {
    func path(in rect: CGRect) -> Path {
        let unit = min(rect.width, rect.height) / 24
        var path = Path()
        path.move(to: CGPoint(x: rect.minX + 9 * unit, y: rect.minY + 6 * unit))
        path.addLine(to: CGPoint(x: rect.minX + 15 * unit, y: rect.minY + 12 * unit))
        path.addLine(to: CGPoint(x: rect.minX + 9 * unit, y: rect.minY + 18 * unit))
        return path
    }
}

private extension View {
    /// 20 above, one line of text, 12 below: all of it is the button, and the line stands closer to what follows.
    func stepsLineFrame(scale: CGFloat, top: CGFloat = ChatRowSpacingPolicy.lineTop) -> some View {
        frame(maxWidth: .infinity, minHeight: StepsRailMetrics.lineTextHeight * scale, alignment: .leading)
            .padding(.top, top)
            .padding(.bottom, ChatRowSpacingPolicy.lineBottom)
            .contentShape(Rectangle())
    }
}

/// Draws the 22pt rail gutter with a 1pt vertical line (`c - 8` top, `c + 8` bottom extending
/// past any expanded inline detail) and the centered status mark (`done`, `live`, `fail`, `wait`,
/// `fold`, `skip`). Uses `Canvas` with zero `GeometryReader` inside scroll containers.
private struct StepsRailGutterView: View {
    let mark: StepsRailMarkKind
    let position: EvidenceRowPosition
    let shouldAnimateLive: Bool
    let rowHeight: CGFloat

    private var hasTopLine: Bool {
        position == .middle || position == .last
    }

    private var hasBottomLine: Bool {
        position == .first || position == .middle
    }

    var body: some View {
        let centerY = rowHeight / 2
        let gapR = StepsRailMetrics.markGapRadius
        let lineW = StepsRailMetrics.lineWidth
        ZStack(alignment: .top) {
            Canvas { ctx, size in
                let centerX = size.width / 2
                let railColor = AntigravityTheme.stepsRailLine

                if hasTopLine {
                    let topEnd = max(0, centerY - gapR)
                    if topEnd > 0 {
                        let rect = CGRect(x: centerX - lineW / 2, y: 0, width: lineW, height: topEnd)
                        ctx.fill(Path(rect), with: .color(railColor))
                    }
                }
                if hasBottomLine {
                    let botStart = centerY + gapR
                    if size.height > botStart {
                        let rect = CGRect(x: centerX - lineW / 2, y: botStart, width: lineW, height: size.height - botStart)
                        ctx.fill(Path(rect), with: .color(railColor))
                    }
                }

                switch mark {
                case .done:
                    let d = StepsRailMetrics.doneDotSize
                    let circle = CGRect(x: centerX - d / 2, y: centerY - d / 2, width: d, height: d)
                    ctx.fill(Path(ellipseIn: circle), with: .color(AntigravityTheme.stepsRailDoneDot))
                case .fail:
                    let d = StepsRailMetrics.statusDotSize
                    let circle = CGRect(x: centerX - d / 2, y: centerY - d / 2, width: d, height: d)
                    ctx.fill(Path(ellipseIn: circle), with: .color(AntigravityTheme.statusError))
                case .wait:
                    let d = StepsRailMetrics.statusDotSize
                    let circle = CGRect(x: centerX - d / 2, y: centerY - d / 2, width: d, height: d)
                    ctx.fill(Path(ellipseIn: circle), with: .color(AntigravityTheme.statusWaiting))
                case .fold:
                    let sw = StepsRailMetrics.ringStrokeWidth
                    let d = StepsRailMetrics.foldRingSize - sw
                    let circle = CGRect(x: centerX - d / 2, y: centerY - d / 2, width: d, height: d)
                    ctx.stroke(Path(ellipseIn: circle), with: .color(AntigravityTheme.inkMuted), lineWidth: sw)
                case .skip:
                    let sw = StepsRailMetrics.ringStrokeWidth
                    let d = StepsRailMetrics.skipRingSize - sw
                    let circle = CGRect(x: centerX - d / 2, y: centerY - d / 2, width: d, height: d)
                    ctx.stroke(
                        Path(ellipseIn: circle),
                        with: .color(AntigravityTheme.inkMuted),
                        style: StrokeStyle(lineWidth: sw, dash: [2.2, 2.0])
                    )
                case .live:
                    if !shouldAnimateLive {
                        let sw = StepsRailMetrics.spinnerStrokeWidth
                        let d = StepsRailMetrics.spinnerSize - sw
                        let r = d / 2
                        let circle = CGRect(x: centerX - r, y: centerY - r, width: d, height: d)
                        ctx.stroke(Path(ellipseIn: circle), with: .color(AntigravityTheme.inkSecondary.opacity(0.16)), lineWidth: sw)
                        var arc = Path()
                        arc.addArc(
                            center: CGPoint(x: centerX, y: centerY),
                            radius: r,
                            startAngle: .degrees(-90),
                            endAngle: .degrees(160),
                            clockwise: false
                        )
                        ctx.stroke(
                            arc,
                            with: .color(AntigravityTheme.inkSecondary),
                            style: StrokeStyle(lineWidth: sw, lineCap: .round)
                        )
                    }
                }
            }

            if mark == .live && shouldAnimateLive {
                PocketIonRingSpinner(
                    size: StepsRailMetrics.spinnerSize,
                    tint: AntigravityTheme.inkSecondary,
                    respectsShowDelay: false
                )
                .frame(width: StepsRailMetrics.gutterWidth, height: rowHeight, alignment: .center)
            }
        }
        .frame(width: StepsRailMetrics.gutterWidth)
        .frame(maxHeight: .infinity)
        .allowsHitTesting(false)
        .accessibilityHidden(true)
    }
}

/// Wraps a single Steps v4 rail row + optional inline expanded detail so the left hairline
/// stretches continuously past any expanded detail box.
private struct StepsRailRowContainer<Row: View, Detail: View>: View {
    let mark: StepsRailMarkKind
    let position: EvidenceRowPosition
    let shouldAnimateLive: Bool
    @ViewBuilder let row: () -> Row
    @ViewBuilder let detail: () -> Detail
    @Environment(\.dynamicTypeSize) private var textSize

    init(
        mark: StepsRailMarkKind,
        position: EvidenceRowPosition,
        shouldAnimateLive: Bool = true,
        @ViewBuilder row: @escaping () -> Row,
        @ViewBuilder detail: @escaping () -> Detail
    ) {
        self.mark = mark
        self.position = position
        self.shouldAnimateLive = shouldAnimateLive
        self.row = row
        self.detail = detail
    }

    var body: some View {
        let scale = max(1, MarkdownTextStyle.cell.metrics(at: textSize).scale)
        let rowHeight = StepsRailMetrics.rowHeight * scale
        let wraps = textSize.isAccessibilitySize
        VStack(alignment: .leading, spacing: 0) {
            row()
                .padding(.leading, StepsRailMetrics.textLeadingFromGutter)
                // A row that wraps keeps its first line where the mark is.
                .padding(.vertical, wraps ? (rowHeight - StepsRailMetrics.lineTextHeight * scale) / 2 : 0)
                .frame(maxWidth: .infinity, minHeight: rowHeight, maxHeight: wraps ? nil : rowHeight, alignment: .leading)
            detail()
        }
        .frame(maxWidth: .infinity, alignment: .leading)
        .padding(.leading, StepsRailMetrics.gutterWidth)
        .background(alignment: .leading) {
            StepsRailGutterView(
                mark: mark,
                position: position,
                shouldAnimateLive: shouldAnimateLive,
                rowHeight: rowHeight
            )
        }
    }
}

/// One-line Steps v4 sentence (`15pt`), weighting verb 400 (`inkSecondary`), object 500 (`inkBody`;
/// mono `13.5pt` only for command fallback), live body 500 + object `inkReading` 500 + tabular clock,
/// middle-truncating ONLY the object so file extensions remain readable, with the 11pt muted chevron
/// sitting 5pt immediately after the text (never pinned to the screen edge).
/// At the accessibility text sizes it is one text that wraps: nothing is cut that isn't cut at 100 %.
private struct StepsRailSentenceLineView: View {
    let sentence: StepSentence
    let isLive: Bool
    let isFailed: Bool
    let isSkipped: Bool
    let diffAdditions: Int
    let diffDeletions: Int
    let chevron: StepsRailChevronDirection?
    let liveClockStartedAt: Date?
    let liveClockFallbackSeconds: Int?
    let shouldAnimateLive: Bool
    let lang: AppLanguage
    /// Replaces "· failed" when the row stands for several steps ("· 2 failed").
    var failedSuffix: String?
    var chevronGap: CGFloat = StepsRailMetrics.chevronLeadingGap
    @Environment(\.dynamicTypeSize) private var textSize

    private var verbColor: Color {
        isLive ? AntigravityTheme.inkLabel : AntigravityTheme.inkSecondary
    }

    private var objectColor: Color {
        isLive ? AntigravityTheme.inkReading : AntigravityTheme.inkLabel
    }

    var body: some View {
        if textSize.isAccessibilitySize {
            wrapping
        } else {
            oneLine
        }
    }

    private var wrapping: some View {
        let type = MarkdownTextStyle.cell.metrics(at: textSize)
        return HStack(alignment: .center, spacing: 0) {
            VStack(alignment: .leading, spacing: 0) {
                Text(wholeText(type))
                    .multilineTextAlignment(.leading)
                    .fixedSize(horizontal: false, vertical: true)
                if isLive {
                    LiveTurnClockLabelOnlyView(
                        startedAt: liveClockStartedAt,
                        fallbackDurationSeconds: liveClockFallbackSeconds,
                        shouldAnimateLive: shouldAnimateLive,
                        fontSize: type.pointSize,
                        gap: "",
                        lang: lang
                    )
                }
            }
            if let chevron, !isSkipped {
                StepsRailChevronView(isOpen: chevron == .down, scale: type.scale)
                    .padding(.leading, chevronGap)
            }
            Spacer(minLength: 0)
        }
    }

    /// The parts of `oneLine` in one text.
    private func wholeText(_ type: MarkdownTextMetrics) -> AttributedString {
        func part(_ text: String, _ weight: Font.Weight, _ color: Color) -> AttributedString {
            var part = AttributedString(text)
            part.font = .system(size: type.pointSize, weight: weight)
            part.foregroundColor = color
            return part
        }
        if isSkipped {
            var text = part(sentence.text, .regular, AntigravityTheme.inkMuted)
            text.strikethroughStyle = .single
            return text
        }
        var text = AttributedString()
        if let object = sentence.objectText, !object.isEmpty {
            if !sentence.verb.isEmpty {
                text += part(sentence.verb + " ", isLive ? .medium : .regular, verbColor)
            }
            var name = part(object, .medium, objectColor)
            if sentence.monoCommandFallback != nil {
                name.font = .system(size: StepsRailMetrics.monoFontSize * type.scale, weight: .medium, design: .monospaced)
            }
            text += name
            if let meta = sentence.metaSuffix, !meta.isEmpty {
                text += part(meta, .regular, AntigravityTheme.inkMuted)
            }
        } else {
            text += part(sentence.text, isLive ? .medium : .regular, verbColor)
        }
        if isFailed {
            text += part(failedSuffix ?? lang.t(" · failed", " · 失败"), .regular, PocketIonAccentSlot.coral.textColor)
        }
        if diffAdditions > 0 {
            text += part(" +\(diffAdditions)", .regular, PocketIonAccentSlot.emerald.textColor)
        }
        if diffDeletions > 0 {
            text += part(" −\(diffDeletions)", .regular, PocketIonAccentSlot.coral.textColor)
        }
        return text
    }

    private var oneLine: some View {
        let type = MarkdownTextStyle.cell.metrics(at: textSize)
        return HStack(alignment: .center, spacing: 0) {
            if isSkipped {
                Text(sentence.text)
                    .font(.system(size: type.pointSize, weight: .regular))
                    .foregroundStyle(AntigravityTheme.inkMuted)
                    .strikethrough(true, color: AntigravityTheme.inkMuted)
                    .lineLimit(1)
                    .truncationMode(.tail)
                    .layoutPriority(-1)
            } else if let obj = sentence.objectText, !obj.isEmpty {
                if !sentence.verb.isEmpty {
                    Text(sentence.verb + " ")
                        .font(.system(size: type.pointSize, weight: isLive ? .medium : .regular))
                        .foregroundStyle(verbColor)
                        .lineLimit(1)
                        .fixedSize(horizontal: true, vertical: false)
                        .accessibilityLabel(sentence.isSummary ? sentence.text : sentence.verb)
                }
                Text(obj)
                    .font(
                        sentence.monoCommandFallback != nil
                            ? .system(size: StepsRailMetrics.monoFontSize * type.scale, weight: .medium, design: .monospaced)
                            : .system(size: type.pointSize, weight: .medium)
                    )
                    .foregroundStyle(objectColor)
                    .lineLimit(1)
                    .truncationMode(.middle)
                    .layoutPriority(-1)
                    .accessibilityHidden(sentence.isSummary)
                if let meta = sentence.metaSuffix, !meta.isEmpty {
                    Text(meta)
                        .font(.system(size: type.pointSize, weight: .regular))
                        .foregroundStyle(AntigravityTheme.inkMuted)
                        .lineLimit(1)
                        .fixedSize(horizontal: true, vertical: false)
                        .accessibilityHidden(sentence.isSummary)
                }
            } else {
                Text(sentence.text)
                    .font(.system(size: type.pointSize, weight: isLive ? .medium : .regular))
                    .foregroundStyle(verbColor)
                    .lineLimit(1)
                    .truncationMode(.tail)
                    .layoutPriority(-1)
            }

            if isFailed && !isSkipped {
                Text(failedSuffix ?? lang.t(" · failed", " · 失败"))
                    .font(.system(size: type.pointSize))
                    .foregroundStyle(PocketIonAccentSlot.coral.textColor)
                    .lineLimit(1)
                    .fixedSize(horizontal: true, vertical: false)
            }

            if (diffAdditions > 0 || diffDeletions > 0) && !isSkipped {
                HStack(spacing: PocketIonSpacing.s4) {
                    if diffAdditions > 0 {
                        Text("+\(diffAdditions)")
                            .foregroundStyle(PocketIonAccentSlot.emerald.textColor)
                    }
                    if diffDeletions > 0 {
                        Text("−\(diffDeletions)")
                            .foregroundStyle(PocketIonAccentSlot.coral.textColor)
                    }
                }
                .font(.system(size: StepsRailMetrics.diffFontSize * type.scale, weight: .regular, design: .monospaced))
                .monospacedDigit()
                .lineLimit(1)
                .fixedSize(horizontal: true, vertical: false)
                .padding(.leading, StepsRailMetrics.diffLeadingGap)
            }

            if isLive {
                LiveTurnClockLabelOnlyView(
                    startedAt: liveClockStartedAt,
                    fallbackDurationSeconds: liveClockFallbackSeconds,
                    shouldAnimateLive: shouldAnimateLive,
                    fontSize: type.pointSize,
                    lang: lang
                )
                .fixedSize(horizontal: true, vertical: false)
            }

            if let chevron, !isSkipped {
                StepsRailChevronView(isOpen: chevron == .down, scale: type.scale)
                    .padding(.leading, chevronGap)
            }

            Spacer(minLength: 0)
        }
    }
}

/// Isolated 1 Hz tabular-nums elapsed clock leaf (`  32:10`) for the Steps v4 live tail row.
private struct LiveTurnClockLabelOnlyView: View {
    let startedAt: Date?
    let fallbackDurationSeconds: Int?
    let shouldAnimateLive: Bool
    let fontSize: CGFloat
    /// Between the text and the time.
    var gap = "  "
    let lang: AppLanguage

    private func clockText(_ seconds: Int) -> some View {
        Text(gap + PocketIonTime.clock(seconds))
            .font(.system(size: fontSize, weight: .regular))
            .monospacedDigit()
            .foregroundStyle(AntigravityTheme.inkMuted)
            .lineLimit(1)
            .accessibilityLabel(PocketIonTime.took(seconds, style: .voice, lang))
    }

    var body: some View {
        if let startedAt, startedAt.timeIntervalSince1970 > 1_000_000_000 {
            if shouldAnimateLive {
                TimelineView(.periodic(from: .now, by: 1.0)) { context in
                    let elapsed = max(1, Int((PageNow.standsAt ?? context.date).timeIntervalSince(startedAt)))
                    clockText(elapsed)
                }
            } else {
                let elapsed = fallbackDurationSeconds ?? max(1, Int((PageNow.standsAt ?? Date()).timeIntervalSince(startedAt)))
                clockText(elapsed)
            }
        } else if let fallbackDurationSeconds, fallbackDurationSeconds > 0 {
            clockText(fallbackDurationSeconds)
        }
    }
}

/// `◌ Pushing the branch  2:14 ›`: what the agent is doing, at the end of a running turn. On the text's own margin and as
/// tall as the work line it becomes, so nothing moves when the turn ends.
private struct StepsLiveLineView: View {
    let sentence: StepSentence
    let chevron: StepsRailChevronDirection?
    let clockStartedAt: Date?
    let clockFallbackSeconds: Int?
    let shouldAnimateLive: Bool
    let lang: AppLanguage
    @Environment(\.dynamicTypeSize) private var textSize

    var body: some View {
        HStack(alignment: .center, spacing: StepsRailMetrics.lineRingGap) {
            StepsLineRingView(isAnimated: shouldAnimateLive)
            StepsRailSentenceLineView(
                sentence: sentence,
                isLive: true,
                isFailed: false,
                isSkipped: false,
                diffAdditions: 0,
                diffDeletions: 0,
                chevron: chevron,
                liveClockStartedAt: clockStartedAt,
                liveClockFallbackSeconds: clockFallbackSeconds,
                shouldAnimateLive: shouldAnimateLive,
                lang: lang,
                chevronGap: StepsRailMetrics.lineRingGap
            )
        }
        .stepsLineFrame(scale: MarkdownTextStyle.cell.metrics(at: textSize).scale)
    }
}

private struct StepsLineRingView: View {
    let isAnimated: Bool

    var body: some View {
        // The rail is drawn to this size.
        PocketIonRingSpinner(
            isAnimated: isAnimated,
            size: StepsRailMetrics.lineRingSize,
            tint: AntigravityTheme.inkSecondary
        )
    }
}

/// The live line before a work group takes it over (`Sending…`, `Working…`, `Thinking…`): the same line, without steps
/// to open yet, so nothing jumps between the two.
public struct StepsRailStandaloneLiveRowView: View, Equatable {
    public let sentence: String
    public let startedAt: Date?
    public let shouldAnimateLive: Bool
    public let lang: AppLanguage

    nonisolated public static func == (lhs: StepsRailStandaloneLiveRowView, rhs: StepsRailStandaloneLiveRowView) -> Bool {
        lhs.sentence == rhs.sentence
            && lhs.startedAt == rhs.startedAt
            && lhs.shouldAnimateLive == rhs.shouldAnimateLive
            && lhs.lang == rhs.lang
    }

    public init(
        sentence: String,
        startedAt: Date?,
        shouldAnimateLive: Bool,
        lang: AppLanguage
    ) {
        self.sentence = sentence
        self.startedAt = startedAt
        self.shouldAnimateLive = shouldAnimateLive
        self.lang = lang
    }

    public var body: some View {
        StepsLiveLineView(
            sentence: StepSentence(text: sentence),
            chevron: nil,
            clockStartedAt: startedAt,
            clockFallbackSeconds: nil,
            shouldAnimateLive: shouldAnimateLive,
            lang: lang
        )
    }
}

/// A quiet `"Stopped"` / `"已停止"` line under a turn that ended before producing a work group.
public struct StepsRailStandaloneStoppedRowView: View, Equatable {
    public let lang: AppLanguage
    @Environment(\.dynamicTypeSize) private var textSize

    nonisolated public static func == (lhs: StepsRailStandaloneStoppedRowView, rhs: StepsRailStandaloneStoppedRowView) -> Bool {
        lhs.lang == rhs.lang
    }

    public init(lang: AppLanguage) {
        self.lang = lang
    }

    public var body: some View {
        let type = MarkdownTextStyle.cell.metrics(at: textSize)
        Text(PocketIonWords.stopped(lang))
            .font(.system(size: type.pointSize))
            .foregroundStyle(AntigravityTheme.inkMuted)
            .lineLimit(textSize.isAccessibilitySize ? nil : 1)
            .truncationMode(.tail)
            .multilineTextAlignment(.leading)
            .stepsLineFrame(scale: type.scale)
    }
}

/// `◌ 1 task running ›`: tasks that go on after the turn. The live line's quiet twin, always last. Opens Tasks.
public struct ChatBackgroundTasksLineView: View, Equatable {
    public let count: Int
    public let topSpacing: CGFloat
    public let shouldAnimateLive: Bool
    public let lang: AppLanguage
    public let onOpen: () -> Void
    @Environment(\.dynamicTypeSize) private var textSize

    nonisolated public static func == (lhs: ChatBackgroundTasksLineView, rhs: ChatBackgroundTasksLineView) -> Bool {
        lhs.count == rhs.count
            && lhs.topSpacing == rhs.topSpacing
            && lhs.shouldAnimateLive == rhs.shouldAnimateLive
            && lhs.lang == rhs.lang
    }

    public init(
        count: Int,
        topSpacing: CGFloat,
        shouldAnimateLive: Bool,
        lang: AppLanguage,
        onOpen: @escaping () -> Void
    ) {
        self.count = count
        self.topSpacing = topSpacing
        self.shouldAnimateLive = shouldAnimateLive
        self.lang = lang
        self.onOpen = onOpen
    }

    public var body: some View {
        let type = MarkdownTextStyle.cell.metrics(at: textSize)
        Button {
            onOpen()
        } label: {
            HStack(alignment: .center, spacing: StepsRailMetrics.lineRingGap) {
                StepsLineRingView(isAnimated: shouldAnimateLive)
                HStack(alignment: .center, spacing: StepsRailMetrics.chevronLeadingGap) {
                    Text(
                        lang.t(
                            count == 1 ? "1 task running" : "\(count) tasks running",
                            "\(count) 个后台任务运行中"
                        )
                    )
                    .font(.system(size: type.pointSize))
                    .foregroundStyle(AntigravityTheme.inkMuted)
                    .lineLimit(1)
                    StepsRailChevronView(isOpen: false, scale: type.scale)
                }
            }
            .stepsLineFrame(scale: type.scale, top: topSpacing)
            .frame(minHeight: 44, alignment: .bottom)
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .accessibilityHint(PocketIonWords.openTasks(lang))
        .accessibilityIdentifier("chat-background-tasks-line")
    }
}

/// One stretch of work inside an open turn (`Edited 1 file, ran 2 commands ›`). It opens its steps under itself; the dot
/// and `· 2 failed` are coral when steps in it failed.
public struct StepsRailWorkRowView: View, Equatable {
    public let key: String
    public let summary: EvidenceWorkSummary
    public let expanded: Bool
    public let position: EvidenceRowPosition
    public let lang: AppLanguage
    public let onToggle: () -> Void

    nonisolated public static func == (lhs: StepsRailWorkRowView, rhs: StepsRailWorkRowView) -> Bool {
        lhs.key == rhs.key
            && lhs.summary == rhs.summary
            && lhs.expanded == rhs.expanded
            && lhs.position == rhs.position
            && lhs.lang == rhs.lang
    }

    public init(
        key: String,
        summary: EvidenceWorkSummary,
        expanded: Bool,
        position: EvidenceRowPosition,
        lang: AppLanguage,
        onToggle: @escaping () -> Void
    ) {
        self.key = key
        self.summary = summary
        self.expanded = expanded
        self.position = position
        self.lang = lang
        self.onToggle = onToggle
    }

    public var body: some View {
        let isZh = (lang == .zhHans)
        let failedSuffix = summary.formatFailedSuffix(isChinese: isZh)
        Button {
            onToggle()
        } label: {
            StepsRailRowContainer(
                mark: failedSuffix == nil ? .done : .fail,
                position: position,
                shouldAnimateLive: false
            ) {
                StepsRailSentenceLineView(
                    sentence: StepSentence(text: summary.formatTitle(isChinese: isZh)),
                    isLive: false,
                    isFailed: failedSuffix != nil,
                    isSkipped: false,
                    diffAdditions: 0,
                    diffDeletions: 0,
                    chevron: expanded ? .down : .right,
                    liveClockStartedAt: nil,
                    liveClockFallbackSeconds: nil,
                    shouldAnimateLive: false,
                    lang: lang,
                    failedSuffix: failedSuffix
                )
            } detail: {
                EmptyView()
            }
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .accessibilityValue(expanded ? lang.t("Expanded", "已展开") : lang.t("Collapsed", "已收起"))
        .accessibilityIdentifier("row-evidence-\(key)")
    }
}

/// What the agent said between two stretches of work, inside an open turn: its own words, whole, in the body colour.
/// It has no mark; the rail runs on beside it.
public struct StepsRailNoteRowView: View, Equatable {
    public let step: CascadeStep
    public let store: AntigravitySessionStore

    nonisolated public static func == (lhs: StepsRailNoteRowView, rhs: StepsRailNoteRowView) -> Bool {
        lhs.step == rhs.step
    }

    public init(step: CascadeStep, store: AntigravitySessionStore) {
        self.step = step
        self.store = store
    }

    public var body: some View {
        AntigravityMarkdownView(markdown: step.plannerResponse?.response ?? "", variant: .note, store: store)
            .padding(.vertical, StepsRailMetrics.noteVerticalInset)
            .padding(.leading, StepsRailMetrics.gutterWidth + StepsRailMetrics.textLeadingFromGutter)
            .frame(maxWidth: .infinity, alignment: .leading)
            .background(alignment: .leading) {
                Rectangle()
                    .fill(AntigravityTheme.stepsRailLine)
                    .frame(width: StepsRailMetrics.lineWidth)
                    .frame(width: StepsRailMetrics.gutterWidth)
                    .accessibilityHidden(true)
            }
            .accessibilityElement(children: .contain)
            .accessibilityIdentifier("row-evidence-note-\(step.stepIndex)")
    }
}

/// Collapsible group row (`Explored 4 files · 1 search ›`, `Ran 3 subagents ›`) rendered directly
/// on the Steps v4 rail (`v2_steps_rail.py`).
public struct StepsRailToolGroupRowView: View, Equatable {
    public let key: String
    public let summary: ToolGroupSummary
    public let expanded: Bool
    public let position: EvidenceRowPosition
    public let shouldAnimateLive: Bool
    public let lang: AppLanguage
    public let onToggle: () -> Void

    nonisolated public static func == (lhs: StepsRailToolGroupRowView, rhs: StepsRailToolGroupRowView) -> Bool {
        lhs.key == rhs.key
            && lhs.summary == rhs.summary
            && lhs.expanded == rhs.expanded
            && lhs.position == rhs.position
            && lhs.shouldAnimateLive == rhs.shouldAnimateLive
            && lhs.lang == rhs.lang
    }

    public init(
        key: String,
        summary: ToolGroupSummary,
        expanded: Bool,
        position: EvidenceRowPosition,
        shouldAnimateLive: Bool = true,
        lang: AppLanguage,
        onToggle: @escaping () -> Void
    ) {
        self.key = key
        self.summary = summary
        self.expanded = expanded
        self.position = position
        self.shouldAnimateLive = shouldAnimateLive
        self.lang = lang
        self.onToggle = onToggle
    }

    public var body: some View {
        let title = summary.formatTitle(isChinese: lang == .zhHans)
        Button {
            onToggle()
        } label: {
            StepsRailRowContainer(
                mark: summary.isLive ? .live : .done,
                position: position,
                shouldAnimateLive: shouldAnimateLive
            ) {
                StepsRailSentenceLineView(
                    sentence: StepSentence(text: title),
                    isLive: summary.isLive,
                    isFailed: false,
                    isSkipped: false,
                    diffAdditions: 0,
                    diffDeletions: 0,
                    chevron: expanded ? .down : .right,
                    liveClockStartedAt: nil,
                    liveClockFallbackSeconds: nil,
                    shouldAnimateLive: shouldAnimateLive,
                    lang: lang
                )
            } detail: {
                EmptyView()
            }
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .accessibilityValue(expanded ? lang.t("Expanded", "已展开") : lang.t("Collapsed", "已收起"))
        .accessibilityIdentifier(key)
    }
}

/// Synthetic live spinner tail on the Steps v4 rail while the agent is between tool calls
/// (`◌ Thinking…  32:10` / `◌ <focus>  32:10`).
public struct StepsRailLiveStatusRowView: View, Equatable {
    public let groupId: String
    public let label: String?
    public let position: EvidenceRowPosition
    public let turnStartedAt: Date?
    public let fallbackDurationSeconds: Int?
    public let shouldAnimateLive: Bool
    public let lang: AppLanguage

    nonisolated public static func == (lhs: StepsRailLiveStatusRowView, rhs: StepsRailLiveStatusRowView) -> Bool {
        lhs.groupId == rhs.groupId
            && lhs.label == rhs.label
            && lhs.position == rhs.position
            && lhs.turnStartedAt == rhs.turnStartedAt
            && lhs.fallbackDurationSeconds == rhs.fallbackDurationSeconds
            && lhs.shouldAnimateLive == rhs.shouldAnimateLive
            && lhs.lang == rhs.lang
    }

    public init(
        groupId: String,
        label: String?,
        position: EvidenceRowPosition,
        turnStartedAt: Date?,
        fallbackDurationSeconds: Int? = nil,
        shouldAnimateLive: Bool = true,
        lang: AppLanguage
    ) {
        self.groupId = groupId
        self.label = label
        self.position = position
        self.turnStartedAt = turnStartedAt
        self.fallbackDurationSeconds = fallbackDurationSeconds
        self.shouldAnimateLive = shouldAnimateLive
        self.lang = lang
    }

    public var body: some View {
        let displayLabel = label?.trimmingCharacters(in: .whitespacesAndNewlines)
        let text = (displayLabel?.isEmpty == false) ? displayLabel! : PocketIonWords.nowWorking(lang)
        StepsRailRowContainer(
            mark: .live,
            position: position,
            shouldAnimateLive: shouldAnimateLive
        ) {
            StepsRailSentenceLineView(
                sentence: StepSentence(text: text),
                isLive: true,
                isFailed: false,
                isSkipped: false,
                diffAdditions: 0,
                diffDeletions: 0,
                chevron: nil,
                liveClockStartedAt: turnStartedAt,
                liveClockFallbackSeconds: fallbackDurationSeconds,
                shouldAnimateLive: shouldAnimateLive,
                lang: lang
            )
        } detail: {
            EmptyView()
        }
        .accessibilityIdentifier("row-running-step-\(groupId)")
    }
}

/// Amber waiting tail row on the Steps v4 rail (`● Waiting for you · Run a command`, no chevron),
/// rendered directly above the approval panel (`v2-ios-steps-rail-waiting-light`).
public struct StepsRailWaitingRowView: View, Equatable {
    public let groupId: String
    public let step: CascadeStep
    public let position: EvidenceRowPosition
    public let lang: AppLanguage

    nonisolated public static func == (lhs: StepsRailWaitingRowView, rhs: StepsRailWaitingRowView) -> Bool {
        lhs.groupId == rhs.groupId
            && lhs.step == rhs.step
            && lhs.position == rhs.position
            && lhs.lang == rhs.lang
    }

    public init(
        groupId: String,
        step: CascadeStep,
        position: EvidenceRowPosition,
        lang: AppLanguage
    ) {
        self.groupId = groupId
        self.step = step
        self.position = position
        self.lang = lang
    }

    public var body: some View {
        let isZh = (lang == .zhHans)
        let askTitle = StepDisplayPathFormatter.waitingAskTitle(for: step, isChinese: isZh)
        let sentence = StepSentence.fromParts(
            verb: isZh ? "等待你确认 ·" : "Waiting for you ·",
            objectText: askTitle
        )
        StepsRailRowContainer(
            mark: .wait,
            position: position,
            shouldAnimateLive: false
        ) {
            StepsRailSentenceLineView(
                sentence: sentence,
                isLive: true,
                isFailed: false,
                isSkipped: false,
                diffAdditions: 0,
                diffDeletions: 0,
                chevron: nil,
                liveClockStartedAt: nil,
                liveClockFallbackSeconds: nil,
                shouldAnimateLive: false,
                lang: lang
            )
        } detail: {
            EmptyView()
        }
        .accessibilityIdentifier("row-waiting-rail-\(step.stepIndex)")
    }
}

/// Shared expandable command row implementing Steps v4 (`v2_steps_rail.py`: `rail()` + `term_detail()`).
private struct ExecutedCommandExpandableView: View {
    let showsStepError: Bool
    let command: RunCommandPayload
    let sentence: StepSentence
    let isRunning: Bool
    let isLiveTail: Bool
    let isSkipped: Bool
    let shouldAnimateLive: Bool
    let isExpanded: Bool
    let isInsideEvidenceCard: Bool
    let railPosition: EvidenceRowPosition
    let liveClockStartedAt: Date?
    let workspacePath: String?
    let lang: AppLanguage
    let onToggleExpanded: () -> Void
    let onOpenFullScreen: (() -> Void)?

    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @State private var didCopyCommand: Bool = false

    private var expandAnimation: Animation {
        reduceMotion
            ? .easeOut(duration: PocketIonMotionSpec.expandReduceMotionFadeDuration)
            : StepsRailMetrics.expandSpring
    }

    private var sanitizedCommandLine: String {
        StepDisplayPathFormatter.sanitizeDisplayText(
            command.commandLine,
            workspacePath: workspacePath,
            isChinese: lang == .zhHans
        )
    }

    private var outputTail: (totalLines: Int, hiddenAboveCount: Int, tailLines: [String]) {
        guard let raw = command.outputPreview, !raw.isEmpty else {
            return (0, 0, [])
        }
        let preview = RunCommandPayload.tailOutputPreview(raw, maxTailLines: 7)
        let isZh = (lang == .zhHans)
        let sanitizedLines = preview.tailLines.map { line in
            StepDisplayPathFormatter.sanitizeDisplayText(
                line,
                workspacePath: workspacePath,
                isChinese: isZh
            )
        }
        return (preview.totalLines, preview.hiddenAboveCount, sanitizedLines)
    }

    private var isFailed: Bool {
        showsStepError || command.isFailedExit
    }

    private var railMark: StepsRailMarkKind {
        if isSkipped { return .skip }
        if isFailed { return .fail }
        if isLiveTail || (isRunning && command.exitCode == nil) { return .live }
        return .done
    }

    @ViewBuilder
    private var detailBox: some View {
        if isExpanded {
            let tail = outputTail
            VStack(alignment: .leading, spacing: PocketIonSpacing.s6) {
                Text("$ \(sanitizedCommandLine)")
                    .font(.caption.monospaced())
                    .foregroundStyle(AntigravityTheme.inkLabel)
                    .lineSpacing(4)
                    .fixedSize(horizontal: false, vertical: true)
                    .multilineTextAlignment(.leading)
                    .frame(maxWidth: .infinity, alignment: .leading)

                if !tail.tailLines.isEmpty {
                    VStack(alignment: .leading, spacing: PocketIonSpacing.s2) {
                        if tail.hiddenAboveCount > 0 {
                            Text(
                                lang.t(
                                    "··· \(tail.hiddenAboveCount) lines above",
                                    "··· 上方还有 \(tail.hiddenAboveCount) 行"
                                )
                            )
                            .font(.caption.monospaced())
                            .foregroundStyle(AntigravityTheme.inkMuted)
                            .padding(.bottom, PocketIonSpacing.s2)
                        }
                        ForEach(tail.tailLines.indices, id: \.self) { idx in
                            let line = tail.tailLines[idx]
                            Text(line.isEmpty ? " " : line)
                                .font(.caption.monospaced())
                                .foregroundStyle(AntigravityTheme.inkSecondary)
                                .lineLimit(1)
                                .truncationMode(.tail)
                        }
                    }
                    .frame(maxWidth: .infinity, alignment: .leading)
                }

                HStack(spacing: PocketIonSpacing.s12) {
                    Button {
                        MarkdownClipboardHelper.copyText(command.commandLine)
                        didCopyCommand = true
                        Task { @MainActor in
                            try? await Task.sleep(nanoseconds: 1_400_000_000)
                            didCopyCommand = false
                        }
                    } label: {
                        HStack(spacing: PocketIonSpacing.s4) {
                            Image(systemName: didCopyCommand ? "checkmark" : "doc.on.doc")
                                .font(.caption.weight(.semibold))
                            Text(didCopyCommand ? lang.t("Copied", "已复制") : lang.t("Copy", "复制"))
                                .font(.caption.weight(.semibold))
                        }
                        .foregroundStyle(
                            didCopyCommand
                                ? PocketIonAccentSlot.emerald.textColor
                                : AntigravityTheme.inkSecondary
                        )
                    }
                    .buttonStyle(.plain)

                    if let onOpenFullScreen {
                        Button {
                            onOpenFullScreen()
                        } label: {
                            HStack(spacing: PocketIonSpacing.s4) {
                                Image(systemName: "arrow.up.left.and.arrow.down.right")
                                    .font(.caption.weight(.semibold))
                                Text(lang.t("Full screen", "全屏"))
                                    .font(.caption.weight(.semibold))
                            }
                            .foregroundStyle(AntigravityTheme.inkSecondary)
                        }
                        .buttonStyle(.plain)
                    }

                    Spacer(minLength: 0)
                }
            }
            .padding(.horizontal, PocketIonSpacing.s12)
            .padding(.vertical, PocketIonSpacing.s8)
            .frame(maxWidth: .infinity, alignment: .leading)
            .background(AntigravityTheme.surfaceCodeBlock, in: RoundedRectangle(cornerRadius: PocketIonRadii.codeBlock, style: .continuous))
            .overlay(
                RoundedRectangle(cornerRadius: PocketIonRadii.codeBlock, style: .continuous)
                    .strokeBorder(AntigravityTheme.glassHairline, lineWidth: 1)
            )
            .padding(.leading, StepsRailMetrics.textLeadingFromGutter)
            .padding(.bottom, PocketIonSpacing.s8)
            .transition(.opacity.animation(AntigravityMotion.fade(0.15, reduceMotion: reduceMotion)))
        }
    }

    var body: some View {
        let effectivePosition: EvidenceRowPosition = isInsideEvidenceCard ? railPosition : .only
        StepsRailRowContainer(
            mark: railMark,
            position: effectivePosition,
            shouldAnimateLive: shouldAnimateLive
        ) {
            Button {
                withAnimation(expandAnimation) {
                    onToggleExpanded()
                }
            } label: {
                StepsRailSentenceLineView(
                    sentence: sentence,
                    isLive: isLiveTail,
                    isFailed: isFailed,
                    isSkipped: isSkipped,
                    diffAdditions: 0,
                    diffDeletions: 0,
                    chevron: isExpanded ? .down : .right,
                    liveClockStartedAt: liveClockStartedAt,
                    liveClockFallbackSeconds: nil,
                    shouldAnimateLive: shouldAnimateLive,
                    lang: lang
                )
                .contentShape(Rectangle())
            }
            .buttonStyle(.plain)
        } detail: {
            detailBox
        }
    }
}

/// The whole output of a command (`v2-ios-command-detail`), from "Full screen" under a command that was opened. Nothing is
/// typed here, so it has Close.
public struct CommandOutputFullScreenSheetView: View {
    public let sentence: String
    public let commandLine: String
    public let output: String
    public let exitCode: Int?
    public let durationMs: Int?
    public let hostLabel: String?
    public let isRunning: Bool
    public let lang: AppLanguage
    public let onDismiss: () -> Void

    @State private var didCopy: Bool = false
    @State private var copyResetTask: Task<Void, Never>? = nil

    public init(
        sentence: String,
        commandLine: String,
        output: String,
        exitCode: Int? = nil,
        durationMs: Int? = nil,
        hostLabel: String? = nil,
        isRunning: Bool = false,
        lang: AppLanguage,
        onDismiss: @escaping () -> Void
    ) {
        self.sentence = sentence
        self.commandLine = commandLine
        self.output = output
        self.exitCode = exitCode
        self.durationMs = durationMs
        self.hostLabel = hostLabel
        self.isRunning = isRunning
        self.lang = lang
        self.onDismiss = onDismiss
    }

    private var lines: [String] {
        RunCommandPayload.splitOutputLines(output)
    }

    public var body: some View {
        PocketIonModalSheet(
            .form,
            header: .title(
                CommandOutputWords.title(sentence: sentence, commandLine: commandLine, language: lang),
                subtitle: CommandOutputWords.howItEnded(
                    exitCode: exitCode, durationMs: durationMs, isRunning: isRunning, language: lang
                )
            ),
            action: .init(
                didCopy ? lang.t("Copied", "已复制") : lang.t("Copy", "复制"),
                systemImage: didCopy ? "checkmark" : "doc.on.doc",
                run: copy
            ),
            identifiers: .init(close: "btn-command-output-close", action: "btn-command-output-copy"),
            onClose: onDismiss
        ) {
            PocketIonSheetSection(lang.t("Command", "命令")) {
                Text(commandLine)
                    .pocketIonFont(.monoRegular)
                    .foregroundStyle(AntigravityTheme.inkReading)
                    .fixedSize(horizontal: false, vertical: true)
                    .textSelection(.enabled)
                    .frame(maxWidth: .infinity, alignment: .leading)
                    .pocketIonSheetRow(lines: 1, hasIcon: false)
            }

            if !lines.isEmpty {
                PocketIonSheetSection(lang.t("Output", "输出")) { outputLines }
            }
        }
        .onDisappear {
            copyResetTask?.cancel()
            copyResetTask = nil
        }
        .accessibilityIdentifier("sheet-command-output-fullscreen")
    }

    /// Lines of one text, so nothing is drawn between them.
    private var outputLines: some View {
        let lines = self.lines
        return ForEach(lines.indices, id: \.self) { index in
            Text(lines[index].isEmpty ? " " : lines[index])
                .pocketIonFont(.monoSmall)
                .foregroundStyle(AntigravityTheme.inkSecondary)
                .fixedSize(horizontal: false, vertical: true)
                .textSelection(.enabled)
                .frame(maxWidth: .infinity, alignment: .leading)
                .padding(.horizontal, PocketIonSpec.Distance.inset)
                .padding(.top, index == 0 ? PocketIonSpacing.s12 : PocketIonSpacing.s2)
                .padding(.bottom, index == lines.count - 1 ? PocketIonSpacing.s12 : 0)
        }
    }

    private func copy() {
        MarkdownClipboardHelper.copyText(output.isEmpty ? commandLine : "\(commandLine)\n\n\(output)")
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

/// Pure value-type header for an evidence/work group rendered as its own top-level `LazyVStack` item.
/// Conforms to `Equatable` (excluding callbacks) and never captures `@Bindable store` or the full
/// `[CascadeStep]` array so scrolling and streaming never re-diff untouched group headers.
public struct CascadeEvidenceGroupHeaderView: View, Equatable {
    public let groupId: String
    public let stepCount: Int
    public let hasActiveStep: Bool
    public let metadata: CascadeEvidenceGroupMetadata
    public let currentStep: CascadeStep?
    public let resolvedOutcome: CascadeEvidenceGroupOutcome
    public let isExpanded: Bool
    /// The reader opened this turn's work. A plan without steps opens too, and there are no rows under it then.
    public let isOpen: Bool
    public let isTrailingItem: Bool
    public let isCascadeStreaming: Bool
    public let shouldAnimateLive: Bool
    public let workspacePath: String?
    public let turnStartedAt: Date?
    public let lang: AppLanguage
    public let onToggleExpanded: () -> Void
    public let onOpenPlanReview: (() -> Void)?
    @Environment(\.dynamicTypeSize) private var textSize

    nonisolated public static func == (lhs: CascadeEvidenceGroupHeaderView, rhs: CascadeEvidenceGroupHeaderView) -> Bool {
        lhs.groupId == rhs.groupId
            && lhs.stepCount == rhs.stepCount
            && lhs.hasActiveStep == rhs.hasActiveStep
            && lhs.metadata == rhs.metadata
            && lhs.currentStep == rhs.currentStep
            && lhs.resolvedOutcome == rhs.resolvedOutcome
            && lhs.isExpanded == rhs.isExpanded
            && lhs.isOpen == rhs.isOpen
            && lhs.isTrailingItem == rhs.isTrailingItem
            && lhs.isCascadeStreaming == rhs.isCascadeStreaming
            && lhs.shouldAnimateLive == rhs.shouldAnimateLive
            && lhs.workspacePath == rhs.workspacePath
            && lhs.turnStartedAt == rhs.turnStartedAt
            && lhs.lang == rhs.lang
    }

    public init(
        groupId: String,
        stepCount: Int,
        hasActiveStep: Bool,
        metadata: CascadeEvidenceGroupMetadata,
        currentStep: CascadeStep? = nil,
        resolvedOutcome: CascadeEvidenceGroupOutcome? = nil,
        isExpanded: Bool,
        isOpen: Bool,
        isTrailingItem: Bool,
        isCascadeStreaming: Bool,
        shouldAnimateLive: Bool,
        workspacePath: String? = nil,
        turnStartedAt: Date? = nil,
        lang: AppLanguage,
        onToggleExpanded: @escaping () -> Void,
        onOpenPlanReview: (() -> Void)? = nil
    ) {
        self.groupId = groupId
        self.stepCount = stepCount
        self.hasActiveStep = hasActiveStep
        self.metadata = metadata
        self.currentStep = currentStep
        self.resolvedOutcome = resolvedOutcome ?? metadata.outcome
        self.isExpanded = isExpanded
        self.isOpen = isOpen || isExpanded
        self.isTrailingItem = isTrailingItem
        self.isCascadeStreaming = isCascadeStreaming
        self.shouldAnimateLive = shouldAnimateLive
        self.workspacePath = workspacePath
        self.turnStartedAt = turnStartedAt
        self.lang = lang
        self.onToggleExpanded = onToggleExpanded
        self.onOpenPlanReview = onOpenPlanReview
    }

    private var isActivelyRunning: Bool {
        isTrailingItem && isCascadeStreaming
    }

    /// The turn's to-do list. It always opens with the work, whether the turn is running or over.
    private var plan: StepPlanPayload? {
        metadata.stepPlan.flatMap { $0.steps.isEmpty ? nil : $0 }
    }

    private var canOpen: Bool {
        stepCount > 0 || plan != nil
    }

    private var baseDurationSeconds: Int {
        max(1, metadata.cachedWorkedDurationSeconds ?? 1)
    }

    private var resolvedTurnStartedAt: Date? {
        if let turnStartedAt, turnStartedAt.timeIntervalSince1970 > 1_000_000_000 {
            return turnStartedAt
        }
        if let groupStartedAt = metadata.startedAt, groupStartedAt.timeIntervalSince1970 > 1_000_000_000 {
            return groupStartedAt
        }
        if let stepDate = currentStep?.createdAt, stepDate.timeIntervalSince1970 > 1_000_000_000 {
            return stepDate
        }
        return nil
    }

    private var trimmedActiveFocus: String? {
        guard let raw = metadata.latestFocus?.trimmingCharacters(in: .whitespacesAndNewlines),
              !raw.isEmpty else {
            return nil
        }
        return raw
    }

    private func triggerToggleExpanded() {
        // Toggle directly without wrapping in a SwiftUI `withAnimation` transaction: the chat
        // timeline is backed by UIKit `UICollectionViewDiffableDataSource` (`animatingDifferences: false`),
        // and leaking a SwiftUI spring transaction across `UIViewControllerRepresentable` /
        // `UIHostingConfiguration` causes cell height/chevron flicker during row insertion.
        onToggleExpanded()
    }

    public var body: some View {
        VStack(alignment: .leading, spacing: 0) {
            if !isActivelyRunning {
                // Finished / stopped / failed turn ("Worked for 1h 30m · 6 edits, 12 commands ›").
                workLine
            } else if currentStep != nil || trimmedActiveFocus != nil || hasActiveStep || plan != nil {
                runningCurrentStepRow(for: currentStep)
            }

            if let plan, isOpen {
                StepPlanListView(
                    plan: plan,
                    groupId: groupId,
                    isRunning: isActivelyRunning,
                    isAnimated: shouldAnimateLive,
                    onOpenPlanReview: onOpenPlanReview
                )
                // The rail goes on under it; without one, the next message does.
                .padding(.bottom, isExpanded ? StepsRailMetrics.planBottomSpacing : ChatRowSpacingPolicy.message)
            }
        }
    }

    private func runningStepSentence(for step: CascadeStep?) -> StepSentence {
        let isZh = (lang == .zhHans)
        if let cleanFocus = trimmedActiveFocus.map({
            StepDisplayPathFormatter.sanitizeDisplayText($0, workspacePath: workspacePath, isChinese: isZh)
        }), !cleanFocus.isEmpty {
            return StepSentence(text: cleanFocus)
        }
        if isOpen && canOpen {
            return StepSentence(text: PocketIonWords.nowWorking(lang))
        }
        guard let step else {
            let currentItem = plan?.steps.first { $0.status == .inProgress }?.title
                .trimmingCharacters(in: .whitespacesAndNewlines)
            if let currentItem, !currentItem.isEmpty {
                return StepSentence(text: currentItem)
            }
            return StepSentence(text: PocketIonWords.nowThinking(lang))
        }
        return step.stepSentence(workspacePath: workspacePath, isChinese: isZh)
    }

    @ViewBuilder
    private func runningCurrentStepRow(for step: CascadeStep?) -> some View {
        let sentence = runningStepSentence(for: step)
        let rowChevron: StepsRailChevronDirection? = canOpen ? (isOpen ? .down : .right) : nil
        let content = StepsLiveLineView(
            sentence: sentence,
            chevron: rowChevron,
            clockStartedAt: resolvedTurnStartedAt,
            clockFallbackSeconds: metadata.cachedWorkedDurationSeconds,
            shouldAnimateLive: shouldAnimateLive,
            lang: lang
        )

        if canOpen {
            Button {
                triggerToggleExpanded()
            } label: {
                content
            }
            .buttonStyle(.plain)
            .accessibilityValue(openStateLabel(isOpen))
            .accessibilityIdentifier("row-running-step-\(groupId)")
        } else {
            content
                .accessibilityIdentifier("row-running-step-\(groupId)")
        }
    }

    private func openStateLabel(_ isOpen: Bool) -> String {
        isOpen ? lang.t("Expanded", "已展开") : lang.t("Collapsed", "已收起")
    }

    @ViewBuilder
    private var workLine: some View {
        let type = MarkdownTextStyle.cell.metrics(at: textSize)
        let label = HStack(alignment: .center, spacing: StepsRailMetrics.chevronLeadingGap) {
            Text(
                metadata.formatFoldTitle(
                    resolvedOutcome: resolvedOutcome,
                    durationSeconds: baseDurationSeconds,
                    isChinese: lang == .zhHans
                )
            )
            .font(.system(size: type.pointSize))
            // Coral only when the turn itself failed; a step that failed and was retried is coral inside.
            .foregroundStyle(resolvedOutcome == .failed ? PocketIonAccentSlot.coral.textColor : AntigravityTheme.inkMuted)
            .lineLimit(textSize.isAccessibilitySize ? nil : 1)
            .truncationMode(.tail)
            .multilineTextAlignment(.leading)

            if canOpen {
                StepsRailChevronView(isOpen: isOpen, scale: type.scale)
            }
        }
        .stepsLineFrame(scale: type.scale)

        if canOpen {
            Button {
                triggerToggleExpanded()
            } label: {
                label
            }
            .buttonStyle(.plain)
            .accessibilityValue(openStateLabel(isOpen))
            .accessibilityIdentifier("row-worked-for-\(groupId)")
        } else {
            label
                .accessibilityIdentifier("row-worked-for-\(groupId)")
        }
    }
}

/// The to-do list (`update_steps`) of a turn, as it opens with its work: plain rows without a box, what is done steps back.
private struct StepPlanListView: View {
    let plan: StepPlanPayload
    let groupId: String
    /// In a turn that is over, an item that was in progress is one that isn't done.
    let isRunning: Bool
    let isAnimated: Bool
    let onOpenPlanReview: (() -> Void)?
    @Environment(\.appLanguage) private var lang
    @Environment(\.dynamicTypeSize) private var textSize

    var body: some View {
        let type = MarkdownTextStyle.cell.metrics(at: textSize)
        let rows = VStack(alignment: .leading, spacing: 0) {
            ForEach(Array(plan.steps.enumerated()), id: \.offset) { _, item in
                HStack(alignment: .center, spacing: StepsRailMetrics.planMarkGap) {
                    mark(for: item.status, scale: type.scale)
                    Text(item.title)
                        .font(.system(size: type.pointSize))
                        .foregroundStyle(textColor(for: item.status))
                        .strikethrough(item.status == .skipped, color: AntigravityTheme.inkMuted)
                        .lineLimit(2)
                        .multilineTextAlignment(.leading)
                }
                .frame(minHeight: StepsRailMetrics.planRowHeight * max(1, type.scale), alignment: .leading)
                .accessibilityElement(children: .combine)
                .accessibilityValue(statusLabel(for: item.status))
            }
        }
        .padding(.leading, StepsRailMetrics.planLeadingInset)
        .frame(maxWidth: .infinity, alignment: .leading)
        .contentShape(Rectangle())

        if let onOpenPlanReview {
            Button {
                onOpenPlanReview()
            } label: {
                rows
            }
            .buttonStyle(.plain)
            .accessibilityHint(PocketIonWords.openPlan(lang))
            .accessibilityIdentifier("card-step-plan-\(groupId)")
        } else {
            rows
                .accessibilityElement(children: .contain)
                .accessibilityIdentifier("card-step-plan-\(groupId)")
        }
    }

    @ViewBuilder
    private func mark(for status: StepPlanStatus, scale: CGFloat) -> some View {
        let size = StepsRailMetrics.planMarkSize * scale
        ZStack {
            switch status {
            case .done:
                Circle()
                    .fill(AntigravityTheme.inkReading.opacity(0.1))
                glyph("checkmark", color: AntigravityTheme.inkSecondary, scale: scale)
            case .failed:
                Circle()
                    .strokeBorder(PocketIonAccentSlot.coral.textColor, lineWidth: StepsRailMetrics.ringStrokeWidth)
                glyph("xmark", color: PocketIonAccentSlot.coral.textColor, scale: scale)
            case .skipped:
                Circle()
                    .strokeBorder(AntigravityTheme.inkMuted, lineWidth: StepsRailMetrics.ringStrokeWidth)
                glyph("minus", color: AntigravityTheme.inkMuted, scale: scale)
            case .inProgress where isRunning:
                StepPlanFourDotIndicatorView(isAnimated: isAnimated, tint: AntigravityTheme.inkReading)
            case .inProgress, .pending:
                Circle()
                    .strokeBorder(AntigravityTheme.inkMuted, lineWidth: StepsRailMetrics.ringStrokeWidth)
            }
        }
        .frame(width: size, height: size)
        .accessibilityHidden(true)
    }

    private func glyph(_ systemName: String, color: Color, scale: CGFloat) -> some View {
        Image(systemName: systemName)
            // ui-standard-allow: ios-icon-size miniature glyph inside step-rail bullet circle
            .font(.system(size: 7 * scale, weight: .bold))
            .foregroundStyle(color)
    }

    private func textColor(for status: StepPlanStatus) -> Color {
        switch status {
        case .done, .skipped: return AntigravityTheme.inkMuted
        case .inProgress where isRunning: return AntigravityTheme.inkReading
        case .inProgress, .pending: return AntigravityTheme.inkLabel
        case .failed: return PocketIonAccentSlot.coral.textColor
        }
    }

    private func statusLabel(for status: StepPlanStatus) -> String {
        switch status {
        case .done: return PocketIonWords.finished(lang)
        case .inProgress where isRunning: return lang.t("In progress", "进行中")
        case .inProgress, .pending: return lang.t("Not done", "未完成")
        case .skipped: return lang.t("Skipped", "已跳过")
        case .failed: return PocketIonConversationState.failed.word(lang) ?? ""
        }
    }
}

/// Reveal the preceding slice above the current steps — first item on the Steps v4 rail
/// with a hollow ring mark (`76 earlier steps ›`).
public struct CascadeEvidenceShowMoreRowView: View, Equatable {
    public let groupId: String
    public let remainingCount: Int
    public let position: EvidenceRowPosition
    public let lang: AppLanguage
    public let onShowMore: () -> Void
    @State private var revealing = false

    nonisolated public static func == (lhs: CascadeEvidenceShowMoreRowView, rhs: CascadeEvidenceShowMoreRowView) -> Bool {
        lhs.groupId == rhs.groupId
            && lhs.remainingCount == rhs.remainingCount
            && lhs.position == rhs.position
            && lhs.lang == rhs.lang
    }

    public init(
        groupId: String,
        remainingCount: Int,
        position: EvidenceRowPosition = .first,
        lang: AppLanguage,
        onShowMore: @escaping () -> Void
    ) {
        self.groupId = groupId
        self.remainingCount = remainingCount
        self.position = position
        self.lang = lang
        self.onShowMore = onShowMore
    }

    public var body: some View {
        Button {
            guard !revealing else { return }
            revealing = true
        } label: {
            StepsRailRowContainer(
                mark: revealing ? .live : .fold,
                position: position,
                shouldAnimateLive: true
            ) {
                StepsRailSentenceLineView(
                    sentence: StepSentence(
                        text: lang.t(
                            "\(remainingCount) earlier steps",
                            "前面还有 \(remainingCount) 步"
                        )
                    ),
                    isLive: false,
                    isFailed: false,
                    isSkipped: false,
                    diffAdditions: 0,
                    diffDeletions: 0,
                    chevron: revealing ? nil : .right,
                    liveClockStartedAt: nil,
                    liveClockFallbackSeconds: nil,
                    shouldAnimateLive: true,
                    lang: lang
                )
            } detail: {
                EmptyView()
            }
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .disabled(revealing)
        .task(id: revealing) {
            guard revealing else { return }
            await Task.yield()
            guard !Task.isCancelled else { return }
            onShowMore()
        }
        .onChange(of: remainingCount) { _, _ in revealing = false }
        .accessibilityIdentifier("row-worked-for-show-more-\(groupId)")
    }
}

/// Individual virtualized row on the Steps v4 rail (`v2_steps_rail.py`):
/// 22pt rail gutter + 1px hairline + status mark + 1-line sentence (15pt) + inline 11pt chevron.
public struct CascadeEvidenceStepRowView: View, Equatable {
    public let groupId: String?
    public let outputSource: String?
    public let step: CascadeStep
    public let position: EvidenceRowPosition
    public let isLiveTail: Bool
    public let isTerminalExpanded: Bool
    public let turnStartedAt: Date?
    public let shouldAnimateLive: Bool
    public let workspacePath: String?
    public let lang: AppLanguage
    public let onOpenCodeAction: (CodeActionPayload, Int) -> Void
    public let onOpenViewFile: (ViewFilePayload, Int) -> Void
    public let onToggleTerminalOutput: (String) -> Void
    public let onOpenFullScreenCommand: ((RunCommandPayload, String, Bool) -> Void)?
    /// Called before the row opens or closes its own detail, so the list can keep the row where it is.
    public let onWillToggleInlineDetail: () -> Void

    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @Environment(\.openToolDetails) private var openToolDetails
    @State private var isInlineDetailExpanded: Bool = false

    nonisolated public static func == (lhs: CascadeEvidenceStepRowView, rhs: CascadeEvidenceStepRowView) -> Bool {
        lhs.groupId == rhs.groupId
            && lhs.step == rhs.step
            && lhs.position == rhs.position
            && lhs.isLiveTail == rhs.isLiveTail
            && lhs.outputSource == rhs.outputSource
            && lhs.isTerminalExpanded == rhs.isTerminalExpanded
            && lhs.turnStartedAt == rhs.turnStartedAt
            && lhs.shouldAnimateLive == rhs.shouldAnimateLive
            && lhs.workspacePath == rhs.workspacePath
            && lhs.lang == rhs.lang
    }

    public init(
        groupId: String? = nil,
        step: CascadeStep,
        outputSource: String? = nil,
        position: EvidenceRowPosition,
        isLiveTail: Bool = false,
        isTerminalExpanded: Bool,
        turnStartedAt: Date? = nil,
        shouldAnimateLive: Bool = true,
        workspacePath: String? = nil,
        lang: AppLanguage,
        onOpenCodeAction: @escaping (CodeActionPayload, Int) -> Void,
        onOpenViewFile: @escaping (ViewFilePayload, Int) -> Void,
        onToggleTerminalOutput: @escaping (String) -> Void,
        onOpenFullScreenCommand: ((RunCommandPayload, String, Bool) -> Void)? = nil,
        onWillToggleInlineDetail: @escaping () -> Void = {}
    ) {
        self.groupId = groupId
        self.step = step
        self.outputSource = outputSource
        self.position = position
        self.isLiveTail = isLiveTail
        self.isTerminalExpanded = isTerminalExpanded
        self.turnStartedAt = turnStartedAt
        self.shouldAnimateLive = shouldAnimateLive
        self.workspacePath = workspacePath
        self.lang = lang
        self.onOpenCodeAction = onOpenCodeAction
        self.onOpenViewFile = onOpenViewFile
        self.onToggleTerminalOutput = onToggleTerminalOutput
        self.onOpenFullScreenCommand = onOpenFullScreenCommand
        self.onWillToggleInlineDetail = onWillToggleInlineDetail
    }

    private var isStepLive: Bool {
        isLiveTail || step.status == .inProgress || step.status == .pending
    }

    private var railMark: StepsRailMarkKind {
        if step.isSkippedStep { return .skip }
        if step.isRailFailed { return .fail }
        if isStepLive { return .live }
        return .done
    }

    private var inlineExpandAnimation: Animation {
        reduceMotion
            ? .easeOut(duration: PocketIonMotionSpec.expandReduceMotionFadeDuration)
            : StepsRailMetrics.expandSpring
    }

    public var body: some View {
        rowContent
            .frame(maxWidth: .infinity, alignment: .leading)
    }

    @ViewBuilder
    private var rowContent: some View {
        let isZh = (lang == .zhHans)
        let sentence = outputSource.map {
            StepDisplayPathFormatter.outputSourceSentence(source: $0, isLive: isStepLive, isChinese: isZh)
        } ?? step.stepSentence(workspacePath: workspacePath, isChinese: isZh)
        let skipped = step.isSkippedStep
        let failed = step.isRailFailed

        if let cmd = step.runCommand {
            let isCmdRunning = step.status == .inProgress || step.status == .pending
            ExecutedCommandExpandableView(
                showsStepError: step.showsStepError,
                command: cmd,
                sentence: sentence,
                isRunning: isCmdRunning,
                isLiveTail: isLiveTail,
                isSkipped: skipped,
                shouldAnimateLive: shouldAnimateLive,
                isExpanded: isTerminalExpanded,
                isInsideEvidenceCard: true,
                railPosition: position,
                liveClockStartedAt: isLiveTail ? turnStartedAt : nil,
                workspacePath: workspacePath,
                lang: lang,
                onToggleExpanded: { onToggleTerminalOutput(step.id) },
                onOpenFullScreen: onOpenFullScreenCommand.map { handler in
                    { handler(cmd, sentence.text, isCmdRunning) }
                }
            )
        } else if let ca = step.codeAction {
            StepsRailRowContainer(mark: railMark, position: position, shouldAnimateLive: shouldAnimateLive) {
                Button {
                    onOpenCodeAction(ca, step.stepIndex)
                } label: {
                    StepsRailSentenceLineView(
                        sentence: sentence,
                        isLive: isLiveTail,
                        isFailed: failed,
                        isSkipped: skipped,
                        diffAdditions: ca.additions,
                        diffDeletions: ca.deletions,
                        chevron: isLiveTail ? nil : .right,
                        liveClockStartedAt: isLiveTail ? turnStartedAt : nil,
                        liveClockFallbackSeconds: nil,
                        shouldAnimateLive: shouldAnimateLive,
                        lang: lang
                    )
                    .contentShape(Rectangle())
                }
                .buttonStyle(.plain)
            } detail: {
                EmptyView()
            }
        } else if let vf = step.viewFile {
            StepsRailRowContainer(mark: railMark, position: position, shouldAnimateLive: shouldAnimateLive) {
                Button {
                    onOpenViewFile(vf, step.stepIndex)
                } label: {
                    StepsRailSentenceLineView(
                        sentence: sentence,
                        isLive: isLiveTail,
                        isFailed: failed,
                        isSkipped: skipped,
                        diffAdditions: 0,
                        diffDeletions: 0,
                        chevron: isLiveTail ? nil : .right,
                        liveClockStartedAt: isLiveTail ? turnStartedAt : nil,
                        liveClockFallbackSeconds: nil,
                        shouldAnimateLive: shouldAnimateLive,
                        lang: lang
                    )
                    .contentShape(Rectangle())
                }
                .buttonStyle(.plain)
            } detail: {
                EmptyView()
            }
        } else if let sc = step.search {
            let sanitizedQuery = StepDisplayPathFormatter.sanitizeDisplayText(
                sc.query,
                workspacePath: workspacePath,
                isChinese: isZh
            )
            StepsRailRowContainer(mark: railMark, position: position, shouldAnimateLive: shouldAnimateLive) {
                Button {
                    onWillToggleInlineDetail()
                    withAnimation(inlineExpandAnimation) {
                        isInlineDetailExpanded.toggle()
                    }
                } label: {
                    StepsRailSentenceLineView(
                        sentence: sentence,
                        isLive: isLiveTail,
                        isFailed: failed,
                        isSkipped: skipped,
                        diffAdditions: 0,
                        diffDeletions: 0,
                        chevron: isLiveTail ? nil : (isInlineDetailExpanded ? .down : .right),
                        liveClockStartedAt: isLiveTail ? turnStartedAt : nil,
                        liveClockFallbackSeconds: nil,
                        shouldAnimateLive: shouldAnimateLive,
                        lang: lang
                    )
                    .contentShape(Rectangle())
                }
                .buttonStyle(.plain)
            } detail: {
                if isInlineDetailExpanded, !sanitizedQuery.isEmpty {
                    Text(sanitizedQuery)
                        .font(.caption.monospaced())
                        .foregroundStyle(AntigravityTheme.inkSecondary)
                        .fixedSize(horizontal: false, vertical: true)
                        .padding(.leading, StepsRailMetrics.textLeadingFromGutter)
                        .padding(.bottom, PocketIonSpacing.s8)
                        .transition(.opacity.animation(AntigravityMotion.fade(0.15, reduceMotion: reduceMotion)))
                }
            }
        } else if step.mcpToolCall != nil || step.type == .readUrlContent || step.type == .browserSubagent {
            StepsRailRowContainer(mark: railMark, position: position, shouldAnimateLive: shouldAnimateLive) {
                Button {
                    openToolDetails?(step)
                } label: {
                    StepsRailSentenceLineView(
                        sentence: sentence,
                        isLive: isLiveTail,
                        isFailed: failed,
                        isSkipped: skipped,
                        diffAdditions: 0,
                        diffDeletions: 0,
                        chevron: isLiveTail ? nil : .right,
                        liveClockStartedAt: isLiveTail ? turnStartedAt : nil,
                        liveClockFallbackSeconds: nil,
                        shouldAnimateLive: shouldAnimateLive,
                        lang: lang
                    )
                    .contentShape(Rectangle())
                }
                .buttonStyle(.plain)
                .accessibilityIdentifier("row-tool-\(step.stepIndex)")
            } detail: {
                EmptyView()
            }
        } else if let thinking = step.plannerResponse?.thinking?.trimmingCharacters(in: .whitespacesAndNewlines),
                  !thinking.isEmpty {
            StepsRailRowContainer(mark: railMark, position: position, shouldAnimateLive: shouldAnimateLive) {
                Button {
                    onWillToggleInlineDetail()
                    withAnimation(inlineExpandAnimation) {
                        isInlineDetailExpanded.toggle()
                    }
                } label: {
                    StepsRailSentenceLineView(
                        sentence: sentence,
                        isLive: isLiveTail,
                        isFailed: failed,
                        isSkipped: skipped,
                        diffAdditions: 0,
                        diffDeletions: 0,
                        chevron: isLiveTail ? nil : (isInlineDetailExpanded ? .down : .right),
                        liveClockStartedAt: isLiveTail ? turnStartedAt : nil,
                        liveClockFallbackSeconds: nil,
                        shouldAnimateLive: shouldAnimateLive,
                        lang: lang
                    )
                    .contentShape(Rectangle())
                }
                .buttonStyle(.plain)
            } detail: {
                if isInlineDetailExpanded {
                    Text(thinking)
                        .font(.footnote)
                        .foregroundStyle(AntigravityTheme.inkSecondary)
                        .fixedSize(horizontal: false, vertical: true)
                        .padding(.leading, StepsRailMetrics.textLeadingFromGutter)
                        .padding(.bottom, PocketIonSpacing.s8)
                        .transition(.opacity.animation(AntigravityMotion.fade(0.15, reduceMotion: reduceMotion)))
                }
            }
        } else if step.isErrorMessageStep {
            StepsRailRowContainer(mark: railMark, position: position, shouldAnimateLive: shouldAnimateLive) {
                Button {
                    onWillToggleInlineDetail()
                    withAnimation(inlineExpandAnimation) {
                        isInlineDetailExpanded.toggle()
                    }
                } label: {
                    StepsRailSentenceLineView(
                        sentence: sentence,
                        isLive: false,
                        isFailed: failed,
                        isSkipped: skipped,
                        diffAdditions: 0,
                        diffDeletions: 0,
                        chevron: isInlineDetailExpanded ? .down : .right,
                        liveClockStartedAt: nil,
                        liveClockFallbackSeconds: nil,
                        shouldAnimateLive: shouldAnimateLive,
                        lang: lang,
                        failedSuffix: ""
                    )
                    .contentShape(Rectangle())
                }
                .buttonStyle(.plain)
                .accessibilityIdentifier("row-step-error-collapsed-\(step.stepIndex)")
            } detail: {
                if isInlineDetailExpanded {
                    RailRecoveredErrorDetailView(step: step, lang: lang)
                        .padding(.leading, StepsRailMetrics.textLeadingFromGutter)
                        .padding(.bottom, PocketIonSpacing.s8)
                        .transition(.opacity.animation(AntigravityMotion.fade(0.15, reduceMotion: reduceMotion)))
                }
            }
            .accessibilityElement(children: .contain)
            .accessibilityIdentifier("step-error-\(step.stepIndex)")
        } else {
            StepsRailRowContainer(mark: railMark, position: position, shouldAnimateLive: shouldAnimateLive) {
                StepsRailSentenceLineView(
                    sentence: sentence,
                    isLive: isLiveTail,
                    isFailed: failed,
                    isSkipped: skipped,
                    diffAdditions: 0,
                    diffDeletions: 0,
                    chevron: nil,
                    liveClockStartedAt: isLiveTail ? turnStartedAt : nil,
                    liveClockFallbackSeconds: nil,
                    shouldAnimateLive: shouldAnimateLive,
                    lang: lang
                )
            } detail: {
                EmptyView()
            }
        }
    }
}

/// Bounded `@MainActor` cache for `AutomationMentions.newlyNamed(...)` so scrolling through
/// multi-KB assistant replies never re-lowercases full Markdown + embedded HTML payloads on the
/// main thread. Caches only matched IDs and resolves live `AutomationItem` instances on every read
/// so toggling enabled/running/prompt state is always reflected immediately.
@MainActor
internal enum AutomationMentionsCache {
    private struct Key: Hashable {
        let cascadeId: String
        let stepIndex: Int
        let proseByteCount: Int
        let proseHash: Int
        let automationsFingerprint: Int
        let computerKey: String
    }

    private static var storage: [Key: [String]] = [:]
    private static var order: [Key] = []
    private static let maxEntries = 256

    static func clearAll() {
        storage.removeAll()
        order.removeAll()
    }

    static func newlyNamed(
        cascadeId: String,
        prose: String,
        stepIndex: Int,
        automations: [AutomationItem],
        originInstanceUuid: String?,
        activeInstanceUuid: String,
        steps: () -> [CascadeStep]
    ) -> [AutomationItem] {
        guard !prose.isEmpty, !automations.isEmpty else { return [] }
        var hasher = Hasher()
        hasher.combine(automations.count)
        for item in automations {
            hasher.combine(item.id)
            hasher.combine(item.title)
            hasher.combine(item.originInstanceUuid)
        }
        let origin = originInstanceUuid?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
        let computerKey = origin.isEmpty ? activeInstanceUuid : origin
        let key = Key(
            cascadeId: cascadeId,
            stepIndex: stepIndex,
            proseByteCount: prose.utf8.count,
            proseHash: prose.hashValue,
            automationsFingerprint: hasher.finalize(),
            computerKey: computerKey
        )
        if let matchedIds = storage[key] {
            guard !matchedIds.isEmpty else { return [] }
            return matchedIds.compactMap { id in
                automations.first { item in
                    let itemOrigin = item.originInstanceUuid?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
                    let itemComputer = itemOrigin.isEmpty ? activeInstanceUuid : itemOrigin
                    return item.id == id && itemComputer == computerKey
                }
            }
        }
        let resolved = AutomationMentions.newlyNamed(
            in: prose,
            stepIndex: stepIndex,
            automations: automations,
            originInstanceUuid: originInstanceUuid,
            activeInstanceUuid: activeInstanceUuid,
            steps: steps
        )
        let matchedIds = resolved.map(\.id)
        if storage[key] == nil {
            order.append(key)
            if order.count > maxEntries, let evicted = order.first {
                order.removeFirst()
                storage.removeValue(forKey: evicted)
            }
        }
        storage[key] = matchedIds
        return resolved
    }
}

/// Trailing chrome rendered beneath a block-virtualized assistant reply (automation cards,
/// latest-reply Copy/Fork/Good/Bad footer, referenced file pills, and voice call summary).
internal struct AssistantReplyTrailingView: View {
    @Bindable var store: AntigravitySessionStore
    let step: CascadeStep
    let isCloudConversation: Bool
    let isTrailingItem: Bool
    let hasWorkspace: Bool
    let isHistoricalFork: Bool
    let showAssistantFooter: Bool
    let isLatestAssistantReply: Bool
    let feedback: MessageFeedbackKind?
    let isForkingConversation: Bool
    let namedAutomations: [AutomationItem]

    @Environment(\.antigravityInspectArtifact) private var parentInspectArtifact

    private var lang: AppLanguage { store.appearancePreferences.language }

    private var shouldAnimateLive: Bool {
        !store.isVerificationMode || store.isLiveBackendConnected
    }

    var body: some View {
        let prose = step.plannerResponse?.response ?? ""
        let stepIsActive = (step.status == .inProgress || step.status == .pending)
            && store.isCascadeStreamingForDisplay
            && isTrailingItem
        let gapBelowProse: CGFloat = prose.isEmpty ? 0 : 8

        VStack(alignment: .leading, spacing: 0) {
            if !stepIsActive && !namedAutomations.isEmpty {
                ForEach(namedAutomations) { automation in
                    InChatAutomationCardView(item: automation, store: store, lang: lang)
                        .padding(.top, PocketIonSpacing.s12)
                }
            }

            let showsFooterActions = showAssistantFooter && isLatestAssistantReply && !stepIsActive && shouldAnimateLive && !prose.isEmpty
            TurnBottomCardsSlotView(
                store: store,
                step: step,
                isStepActive: stepIsActive,
                hasFooterActionsBelow: showsFooterActions
            )

            if showsFooterActions {
                let canFork = store.canForkStep(
                    step,
                    isCloudConversation: isCloudConversation,
                    isStepActivelyStreaming: stepIsActive
                )
                let forkTargets = canFork
                    ? ForkConversationResult.availableTargets(hasWorkspace: hasWorkspace)
                    : []
                AssistantMessageFooterRow(
                    proseText: prose,
                    stepIndex: step.stepIndex,
                    selectedFeedback: feedback,
                    onSelectFeedback: { kind in
                        store.toggleStepFeedback(for: step, kind: kind)
                    },
                    forkTargets: forkTargets,
                    isHistoricalFork: isHistoricalFork,
                    isForking: isForkingConversation,
                    createdAt: step.createdAt,
                    onFork: { target in
                        store.forkConversation(fromStep: step, target: target)
                    }
                )
            }

            if !store.isVerificationMode, let voice = step.voiceSummary {
                VoiceCallSummaryCardView(summary: voice)
                    .padding(.top, gapBelowProse)
            }
        }
        .frame(maxWidth: .infinity, alignment: .leading)
    }
}

public struct CascadeStepCellView: View {
    @Bindable public var store: AntigravitySessionStore
    public let step: CascadeStep
    public let isTargetHostOnline: Bool?
    public let isCloudConversation: Bool
    public let isTrailingItem: Bool
    public let precomputedHasWorkspace: Bool?
    public let precomputedLatestConversationalStepIndex: Int?
    public let precomputedLastUserStepIndex: Int?
    public let precomputedIsHistoricalFork: Bool?
    public let precomputedIsLastUserStep: Bool?
    public let precomputedShowsPendingSteerBadge: Bool?
    public let showAssistantFooter: Bool
    public let isLatestAssistantReply: Bool
    public let onRequestRevert: (() -> Void)?
    /// Puts a message that wasn't sent back into the box, with the words that the store doesn't have yet.
    public let onEditFailedSend: (() -> Void)?
    @Environment(\.antigravityInspectArtifact) private var parentInspectArtifact
    @State private var previewArtifactURI: String? = nil

    public init(
        store: AntigravitySessionStore,
        step: CascadeStep,
        isTargetHostOnline: Bool? = nil,
        isCloudConversation: Bool = false,
        isTrailingItem: Bool = true,
        precomputedHasWorkspace: Bool? = nil,
        precomputedLatestConversationalStepIndex: Int? = nil,
        precomputedLastUserStepIndex: Int? = nil,
        precomputedIsHistoricalFork: Bool? = nil,
        precomputedIsLastUserStep: Bool? = nil,
        precomputedShowsPendingSteerBadge: Bool? = nil,
        showAssistantFooter: Bool = true,
        isLatestAssistantReply: Bool = true,
        onRequestRevert: (() -> Void)? = nil,
        onEditFailedSend: (() -> Void)? = nil
    ) {
        self.store = store
        self.step = step
        self.isTargetHostOnline = isTargetHostOnline
        self.isCloudConversation = isCloudConversation
        self.isTrailingItem = isTrailingItem
        self.precomputedHasWorkspace = precomputedHasWorkspace
        self.precomputedLatestConversationalStepIndex = precomputedLatestConversationalStepIndex
        self.precomputedLastUserStepIndex = precomputedLastUserStepIndex
        self.precomputedIsHistoricalFork = precomputedIsHistoricalFork
        self.precomputedIsLastUserStep = precomputedIsLastUserStep
        self.precomputedShowsPendingSteerBadge = precomputedShowsPendingSteerBadge
        self.showAssistantFooter = showAssistantFooter
        self.isLatestAssistantReply = isLatestAssistantReply
        self.onRequestRevert = onRequestRevert
        self.onEditFailedSend = onEditFailedSend
    }

    private func openArtifactPreview(_ uri: String) {
        if let parentInspectArtifact {
            parentInspectArtifact(uri)
        } else {
            previewArtifactURI = uri
        }
    }

    private var lang: AppLanguage { store.appearancePreferences.language }

    private var shouldAnimateLive: Bool {
        !store.isVerificationMode || store.isLiveBackendConnected
    }

    /// The step as it is drawn on the rail: one line, no card of its own.
    private var quietLine: some View {
        CascadeEvidenceStepRowView(
            step: step,
            position: .only,
            isTerminalExpanded: false,
            shouldAnimateLive: shouldAnimateLive,
            workspacePath: store.activeSummary?.workspaceUri ?? store.selectedWorkspaceUri,
            lang: lang,
            onOpenCodeAction: { _, _ in },
            onOpenViewFile: { _, _ in },
            onToggleTerminalOutput: { _ in }
        )
    }

    /// The automations a reply names, each once: a later reply that names one again has no second card.
    @ViewBuilder
    private func automationCards(in prose: String, isStreaming: Bool = false) -> some View {
        if !isStreaming, !store.automations.isEmpty {
            let named = AutomationMentionsCache.newlyNamed(
                cascadeId: step.cascadeId,
                prose: prose,
                stepIndex: step.stepIndex,
                automations: store.automations,
                originInstanceUuid: store.openConversationComputerId,
                activeInstanceUuid: store.activeHost.instanceId,
                steps: { store.untrackedStepsSnapshot(for: step.cascadeId) }
            )
            ForEach(named) { automation in
                InChatAutomationCardView(item: automation, store: store, lang: lang)
                    .padding(.top, PocketIonSpacing.s12)
            }
        }
    }

    public var body: some View {
        let base = stepBodyContent
        if parentInspectArtifact != nil {
            base
        } else {
            base
                .remoteArtifactCover(uri: $previewArtifactURI, store: store)
        }
    }

    private var stepBodyContent: some View {
        let isActiveWaiting: Bool = {
            guard step.isWaitingForUser else { return false }
            let ignoredOptimisticIndices = store.unconfirmedOptimisticStepIndices(
                for: step.cascadeId.isEmpty ? store.activeCascadeId : step.cascadeId
            )
            return !CascadeStep.isSupersededWaitingStep(
                step,
                // ui-perf-allow: ios-stepcell-active-steps-subscription (only evaluated on waiting-for-user steps that must clear when superseded)
                in: store.activeSteps,
                ignoringStepIndices: ignoredOptimisticIndices
            )
        }()
        let effectiveWaitingReq = isActiveWaiting ? step.effectiveRequestedInteraction : nil
        return VStack(alignment: .leading, spacing: PocketIonSpacing.s8) {
            switch step.type {
            case .userInput:
                let matchedFailedSend: PersistedFailedSendRecord? = {
                    guard let failed = store.lastFailedSendByCascadeId[step.cascadeId] else { return nil }
                    if step.stepIndex == failed.stepIndex { return failed }
                    let trimmedStep = step.userInput?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
                    let trimmedFailed = failed.message.trimmingCharacters(in: .whitespacesAndNewlines)
                    let isLastUserStep: Bool = {
                        if let precomputedIsLastUserStep {
                            return precomputedIsLastUserStep
                        }
                        let lastUserIdx = precomputedLastUserStepIndex
                            ?? store.stepsByCascadeId[step.cascadeId]?.last(where: { $0.type == .userInput })?.stepIndex
                        return step.stepIndex == lastUserIdx
                    }()
                    if isLastUserStep && !trimmedFailed.isEmpty && trimmedStep == trimmedFailed {
                        return failed
                    }
                    return nil
                }()
                let eligibleForRevert = matchedFailedSend == nil && store.isStepRevertible(
                    step,
                    isCloudConversation: isCloudConversation
                )
                let showsPendingSteerBadge: Bool = {
                    if let precomputedShowsPendingSteerBadge {
                        return precomputedShowsPendingSteerBadge
                    }
                    guard step.deliveryStrategy == .nextInvocation, !step.isQueuedInOutbox else { return false }
                    let steps = store.untrackedStepsSnapshot(for: step.cascadeId)
                    return CascadeStep.pendingSteerBadgeStepIds(
                        in: steps,
                        isSessionStreaming: store.isCascadeStreamingForDisplay
                    ).contains(step.id)
                }()
                UserPromptContextBubbleView(
                    promptText: step.userInput,
                    contextChips: step.attachedMentions,
                    userInputItems: step.userInputItems,
                    attachedMedia: step.attachedMedia,
                    store: store,
                    isQueuedInOutbox: step.isQueuedInOutbox,
                    deliveryStrategy: step.deliveryStrategy,
                    showsPendingSteerBadge: showsPendingSteerBadge,
                    isTargetHostOnline: isTargetHostOnline,
                    createdAt: step.createdAt,
                    stepIndex: step.stepIndex,
                    showFooterActions: false,
                    isAnimatedRelativeTime: shouldAnimateLive,
                    isRevertEligible: eligibleForRevert,
                    onRequestRevert: eligibleForRevert ? onRequestRevert : nil,
                    failedSendError: matchedFailedSend?.errorMessage,
                    failedSendAttemptCount: matchedFailedSend?.attemptCount ?? 0,
                    retryingStatus: step.isQueuedInOutbox ? store.retryingOutboxByCascadeId[step.cascadeId] : nil,
                    onRetryFailedSend: matchedFailedSend != nil ? {
                        store.retryLastFailedSend(for: step.cascadeId)
                    } : nil,
                    onEditFailedSend: matchedFailedSend != nil ? {
                        if let onEditFailedSend { onEditFailedSend() } else { store.editFailedSend(for: step.cascadeId) }
                    } : nil,
                    onDismissFailedSend: matchedFailedSend != nil ? {
                        store.dismissFailedSend(for: step.cascadeId)
                    } : nil
                )
                .accessibilityElement(children: .contain)
                .accessibilityIdentifier("step-user-\(step.stepIndex)")

            case .plannerResponse, .notifyUser:
                let stepIsActive = (step.status == .inProgress || step.status == .pending)
                    && store.isCascadeStreamingForDisplay
                    && isTrailingItem
                let prose = step.plannerResponse?.response ?? ""
                let gapBelowProse: CGFloat = prose.isEmpty ? 0 : 8

                VStack(alignment: .leading, spacing: 0) {
                    if !prose.isEmpty {
                        if step.showsStepError {
                            ErrorMessageStepCardView(step: step, store: store)
                        } else {
                            AntigravityMarkdownView(markdown: prose, variant: .assistant, store: store)
                                .accessibilityElement(children: .contain)
                                .accessibilityIdentifier("step-prose-\(step.stepIndex)")

                            automationCards(in: prose, isStreaming: stepIsActive)

                            let showsFooterActions = showAssistantFooter && isLatestAssistantReply && !stepIsActive && shouldAnimateLive
                            TurnBottomCardsSlotView(
                                store: store,
                                step: step,
                                isStepActive: stepIsActive,
                                hasFooterActionsBelow: showsFooterActions
                            )

                            if showsFooterActions {
                                let canFork = store.canForkStep(
                                    step,
                                    isCloudConversation: isCloudConversation,
                                    isStepActivelyStreaming: stepIsActive
                                )
                                let hasWorkspace: Bool = {
                                    if let precomputedHasWorkspace {
                                        return precomputedHasWorkspace
                                    }
                                    return !(store.activeSummary?.workspaceUri
                                        .trimmingCharacters(in: .whitespacesAndNewlines)
                                        .isEmpty ?? true)
                                }()
                                let forkTargets = canFork
                                    ? ForkConversationResult.availableTargets(hasWorkspace: hasWorkspace)
                                    : []
                                let isHistoricalFork: Bool = {
                                    if let precomputedIsHistoricalFork {
                                        return precomputedIsHistoricalFork
                                    }
                                    if let latestIdx = precomputedLatestConversationalStepIndex {
                                        return step.stepIndex < latestIdx
                                    }
                                    // ui-perf-allow: ios-stepcell-active-steps-subscription (standalone preview fallback when precomputed indices are omitted)
                                    return store.activeSteps.contains { other in
                                        other.stepIndex > step.stepIndex
                                            && (other.type == .userInput || other.type == .plannerResponse || other.type == .notifyUser)
                                    }
                                }()
                                AssistantMessageFooterRow(
                                    proseText: prose,
                                    stepIndex: step.stepIndex,
                                    selectedFeedback: store.feedbackKind(for: step),
                                    onSelectFeedback: { kind in
                                        store.toggleStepFeedback(for: step, kind: kind)
                                    },
                                    forkTargets: forkTargets,
                                    isHistoricalFork: isHistoricalFork,
                                    isForking: store.isForkingConversation,
                                    createdAt: step.createdAt,
                                    onFork: { target in
                                        store.forkConversation(fromStep: step, target: target)
                                    }
                                )
                            }
                        }
                    }
                    if !store.isVerificationMode, let voice = step.voiceSummary {
                        VoiceCallSummaryCardView(summary: voice)
                            .padding(.top, gapBelowProse)
                    }
                }

            case .taskBoundary:
                if let tb = step.taskBoundary {
                    SevenSegmentTaskProgressCardView(
                        completedCount: tb.completedCount,
                        totalCount: tb.totalCount,
                        elapsedLabel: tb.elapsedLabel,
                        taskName: tb.taskName,
                        taskStatus: tb.taskStatus,
                        taskSummary: tb.taskSummary,
                        checklist: tb.checklist
                    )
                }

            case .runCommand:
                // Never render an unexecuted `WAITING`/`BLOCKED` approval command as a standalone
                // terminal pill under `Worked for ...` (active gates render via `effectiveWaitingReq`,
                // and superseded gates were never executed).
                if let cmd = step.runCommand, !step.isWaitingForUser {
                    let isExpanded = store.isTerminalOutputExpanded(for: step)
                    let isCmdRunning = step.status == .inProgress || step.status == .pending
                    let hostLabel: String? = {
                        let origin = store.activeSummary?.originHostName?.trimmingCharacters(in: .whitespacesAndNewlines)
                        if let origin, !origin.isEmpty { return origin }
                        let active = store.activeHost.hostname.trimmingCharacters(in: .whitespacesAndNewlines)
                        return active.isEmpty ? nil : active
                    }()
                    let workspacePath = store.activeSummary?.workspaceUri ?? store.selectedWorkspaceUri
                    let cmdSentence = step.stepSentence(workspacePath: workspacePath, isChinese: lang == .zhHans)
                    ExecutedCommandExpandableView(
                        showsStepError: step.showsStepError,
                        command: cmd,
                        sentence: cmdSentence,
                        isRunning: isCmdRunning,
                        isLiveTail: false,
                        isSkipped: step.isSkippedStep,
                        shouldAnimateLive: shouldAnimateLive,
                        isExpanded: isExpanded,
                        isInsideEvidenceCard: false,
                        railPosition: .only,
                        liveClockStartedAt: nil,
                        workspacePath: workspacePath,
                        lang: lang,
                        onToggleExpanded: {
                            store.toggleTerminalOutputExpanded(for: step)
                        },
                        onOpenFullScreen: {
                            store.presentedSheet = .commandOutput(
                                sentence: cmdSentence.text,
                                commandLine: cmd.commandLine,
                                output: cmd.outputPreview ?? "",
                                exitCode: cmd.exitCode,
                                durationMs: cmd.durationMs,
                                hostLabel: hostLabel,
                                isRunning: isCmdRunning
                            )
                        }
                    )
                    // With its 34 row it takes the 52 of a work line, its words on the same height.
                    .padding(.top, PocketIonSpacing.s12)
                    .padding(.bottom, PocketIonSpacing.s6)
                }

            case .codeAction:
                if let ca = step.codeAction {
                    if ca.isUrlArtifact {
                        UrlArtifactConversationCardView(
                            stepIndex: step.stepIndex,
                            codeAction: ca,
                            store: store,
                            openArtifactPreview: openArtifactPreview
                        )
                    } else {
                    let cleanPath = MarkdownLinkFormatting.cleanDisplayPath(ca.targetFileUri)
                    let dirSubtitle: String? = {
                        let parent = (cleanPath as NSString).deletingLastPathComponent
                        guard !parent.isEmpty && parent != "/" && parent != "." else { return nil }
                        let parts = parent.split(separator: "/").suffix(2)
                        return parts.isEmpty ? nil : parts.joined(separator: "/") + "/"
                    }()
                    Button {
                        let embedKind = MarkdownEmbedKind.detect(from: ca.targetFileUri)
                        if ca.isArtifactFile || embedKind.isBinaryRichPreview {
                            openArtifactPreview(ca.targetFileUri)
                        } else {
                            store.presentedSheet = .fileDiffPreview(filePath: ca.targetFileUri, stepIndex: step.stepIndex)
                        }
                    } label: {
                        PocketIonGroupedCard {
                            HStack(spacing: PocketIonSpacing.rowLeadToTextGap) {
                                AntigravityFileIconView(
                                    path: ca.targetFileUri.isEmpty ? ca.fileName : ca.targetFileUri,
                                    size: 20,
                                    style: .neutralCapsule
                                )
                                VStack(alignment: .leading, spacing: PocketIonSpacing.s2) {
                                    Text(
                                        ca.hasResolvedFilePath
                                            ? lang.t("Edited \(ca.fileName)", "已编辑 \(ca.fileName)")
                                            : lang.t("Edited file", "已编辑文件")
                                    )
                                    .pocketIonFont(.subheadSemibold)
                                    .foregroundStyle(AntigravityTheme.inkReading)
                                    .lineLimit(1)
                                    if let dirSubtitle {
                                        Text(dirSubtitle)
                                            .pocketIonFont(.monoSmall)
                                            .foregroundStyle(AntigravityTheme.inkSecondary)
                                            .lineLimit(1)
                                            .truncationMode(.middle)
                                    }
                                }
                                Spacer(minLength: PocketIonSpacing.s6)
                                if ca.additions > 0 || ca.deletions > 0 {
                                    HStack(spacing: PocketIonSpacing.s4) {
                                        if ca.additions > 0 {
                                            Text("+\(ca.additions)")
                                                .foregroundStyle(PocketIonAccentSlot.emerald.textColor)
                                        }
                                        if ca.deletions > 0 {
                                            Text("−\(ca.deletions)")
                                                .foregroundStyle(PocketIonAccentSlot.coral.textColor)
                                        }
                                    }
                                    .pocketIonFont(.monoRegular)
                                    .fontWeight(.medium)
                                }
                                Image(systemName: "chevron.right")
                                    .font(.system(size: PocketIonMetrics.IconSize.inline, weight: .semibold))
                                    .foregroundStyle(AntigravityTheme.inkMuted)
                            }
                            .padding(.leading, PocketIonSpacing.rowLeadingInset)
                            .padding(.trailing, PocketIonSpacing.rowTrailingInset)
                            .padding(.vertical, PocketIonSpacing.s12)
                            .frame(minHeight: PocketIonSpacing.streamCardMinHeight)
                            .contentShape(Rectangle())
                        }
                    }
                    .buttonStyle(.pocketIonRow)
                    }
                }

            case .viewFile, .listDirectory, .viewContentChunk:
                if let vf = step.viewFile, !step.isWaitingForUser {
                    Button {
                        if step.type != .listDirectory {
                            let embedKind = MarkdownEmbedKind.detect(from: vf.fileUri)
                            if embedKind.prefersRichPreviewForViewFile {
                                openArtifactPreview(vf.fileUri)
                            } else {
                                store.presentedSheet = .fileDiffPreview(filePath: vf.fileUri, stepIndex: step.stepIndex)
                            }
                        }
                    } label: {
                        PocketIonGroupedCard {
                            PocketIonListRow(
                                leading: .fileIcon(
                                    path: vf.fileUri.isEmpty ? vf.fileName : vf.fileUri,
                                    isDirectory: step.type == .listDirectory
                                ),
                                title: vf.fileName,
                                showsChevron: step.type != .listDirectory,
                                minHeight: PocketIonSpacing.streamCardMinHeight,
                                trailingInset: PocketIonSpacing.rowTrailingInset
                            )
                        }
                    }
                    .buttonStyle(.plain)
                }

            case .search:
                if step.search != nil, !step.isWaitingForUser {
                    quietLine
                }

            case .subagentInvocation:
                if let sub = step.subagent {
                    SubagentStepCardView(subagent: sub, onStop: {
                        AntigravityHaptics.sent()
                        store.stopSubagent(sub.subagentId)
                    })
                }

            case .dynamicWorkflow:
                if let wf = step.dynamicWorkflow {
                    DynamicWorkflowStepCardView(workflow: wf)
                }

            case .swarmBoard:
                if let board = step.swarmBoard {
                    SwarmStepCardView(board: board) {
                        store.presentedSheet = .swarmBoard(stepIndex: step.stepIndex)
                    }
                }

            case .mcpToolCall, .readUrlContent, .browserSubagent:
                // Only one that was asked about stands alone. While it waits, the card above the composer asks.
                if !step.isWaitingForUser, step.mcpToolCall != nil || step.type != .mcpToolCall {
                    quietLine
                }

            case .generateImage:
                if let prose = step.plannerResponse?.response, !prose.isEmpty {
                    AntigravityMarkdownView(markdown: prose, variant: .assistant, store: store)
                }

            case .errorMessage:
                ErrorMessageStepCardView(step: step, store: store)

            case .generic:
                if !step.isWaitingForUser,
                   let summary = step.displayToolSummary,
                   !summary.isEmpty {
                    HStack(spacing: PocketIonSpacing.s8) {
                        Image(systemName: "wrench.and.screwdriver")
                            .font(.system(size: PocketIonMetrics.IconSize.inline))
                            .foregroundStyle(AntigravityTheme.inkSecondary)
                        Text(summary)
                            .pocketIonFont(.footnote)
                            .foregroundStyle(AntigravityTheme.inkReading)
                            .lineLimit(2)
                        Spacer()
                    }
                    .padding(PocketIonSpacing.s12)
                    .background(AntigravityTheme.surfaceCard)
                    .clipShape(RoundedRectangle(cornerRadius: PocketIonRadii.codeBlock, style: .continuous))
                }

            default:
                if step.isErrorMessageStep {
                    ErrorMessageStepCardView(step: step, store: store)
                } else if step.isGenericToolStep || step.isUnrecognizedForwardStep {
                    if !step.isWaitingForUser,
                       let summary = step.displayToolSummary,
                       !summary.isEmpty {
                        HStack(spacing: PocketIonSpacing.s8) {
                            Image(systemName: "wrench.and.screwdriver")
                                .font(.system(size: PocketIonMetrics.IconSize.inline))
                                .foregroundStyle(AntigravityTheme.inkSecondary)
                            Text(summary)
                                .pocketIonFont(.footnote)
                                .foregroundStyle(AntigravityTheme.inkReading)
                                .lineLimit(2)
                            Spacer()
                        }
                        .padding(PocketIonSpacing.s12)
                        .background(AntigravityTheme.surfaceCard)
                        .clipShape(RoundedRectangle(cornerRadius: PocketIonRadii.codeBlock, style: .continuous))
                    }
                } else if let prose = step.plannerResponse?.response, !prose.isEmpty {
                    VStack(alignment: .leading, spacing: 0) {
                        AntigravityMarkdownView(markdown: prose, variant: .assistant, store: store)
                            .accessibilityElement(children: .contain)
                            .accessibilityIdentifier("step-prose-\(step.stepIndex)")
                        automationCards(
                            in: prose,
                            isStreaming: step.status == .inProgress || step.status == .pending
                        )
                    }
                }
            }

            // Render interactive approval inline in static ESDD verification mode;
            // UE v3 Simple: in live mode, the bottom docked approval/question panel is the sole waiting signal —
            // never draw a duplicate "Waiting for your approval below" divider inside the transcript.
            // Resolved asks render as quiet grey process lines ("You allowed … · 2m ago").
            if let waitingReq = effectiveWaitingReq, !step.asksOnlyForReview {
                let isDockedLiveApproval = shouldAnimateLive || (
                    store.pendingWaitingStep?.id == step.id
                        && waitingReq.kind != .askQuestion
                        && waitingReq.kind != .elicitation
                        && store.activeCascadeId != "cas-rate-limiter"
                )
                if !isDockedLiveApproval {
                    StepInlineApprovalCardView(
                        store: store,
                        step: step,
                        requested: waitingReq,
                        presentationStyle: .inlineCard
                    )
                }
            } else if !step.isWaitingForUser,
                      let resolvedReq = step.requestedInteraction,
                      resolvedReq.kind != .askQuestion,
                      resolvedReq.kind != .elicitation,
                      !(
                          (step.type == .plannerResponse || step.type == .notifyUser)
                              && resolvedReq.kind == .approvalInteraction
                              && !resolvedReq.isUnrecognizedWireMember
                              && resolvedReq.permission == nil
                      ),
                      !(step.type == .runCommand && step.runCommand != nil && step.status != .cancelled) {
                ProcessAskHistoryRowView(
                    kind: resolvedAskHistoryKind(for: step, requested: resolvedReq),
                    createdAt: step.createdAt,
                    accessibilityId: "row-ask-history-\(step.stepIndex)"
                )
            }
        }
    }

    private func resolvedAskHistoryKind(
        for step: CascadeStep,
        requested: RequestedInteraction
    ) -> ProcessAskHistoryKind {
        if requested.isUnrecognizedWireMember && (requested.rawMemberKey ?? "").isEmpty {
            return .desktopOnly
        }
        let subject: String = {
            switch requested.kind {
            case .runCommand:
                return requested.runCommand?.proposedCommandLine
                    ?? step.runCommand?.proposedCommandLine
                    ?? step.runCommand?.commandLine
                    ?? ""
            case .permission:
                let action = requested.permission?.action ?? ""
                let target = requested.permission?.target ?? ""
                return ApprovalDisplayFormatter.formattedPermissionTarget(action: action, target: target)
            case .filePermission:
                return MarkdownLinkFormatting.cleanDisplayPath(requested.filePermission?.absolutePathUri ?? "")
            case .mcp:
                return requested.mcpToolName ?? requested.mcpServerName ?? step.mcpToolCall?.toolName ?? ""
            case .executeUrl, .openBrowserUrl, .browserAction, .confirmBrowserSetup:
                return requested.executeUrl?.url ?? requested.downloadUrl?.url ?? requested.rawSummary ?? ""
            default:
                return requested.rawSummary ?? step.displayToolSummary ?? ""
            }
        }()
        let singleLineSubject = subject
            .replacingOccurrences(of: "\r\n", with: "\n")
            .split(separator: "\n", omittingEmptySubsequences: true)
            .first
            .map(String.init) ?? ""
        return step.status == .cancelled
            ? .denied(subject: singleLineSubject)
            : .allowed(subject: singleLineSubject)
    }
}

/// First-class error renderer for upstream `CORTEX_STEP_TYPE_ERROR_MESSAGE` steps
/// (including legacy offline-cached steps decoded before explicit `errorMessage` support).
///
/// - Terminal errors (UE v3 Simple `v2-*-steps-messages`): one quiet coral line
///   `"Stopped · <error message>"` with an inline bold `"Retry"` button on the right — no heavy
///   bordered card. Tapping the coral line expands technical details (`Error ID`, trace, `Copy debug info`)
///   when diagnostic metadata is present.
/// - Non-terminal / recovered / auto-retried errors collapse into a subtle single-line gray disclosure row.
private struct ErrorMessageStepCardView: View {
    let step: CascadeStep
    let store: AntigravitySessionStore
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @Environment(\.appLanguage) private var lang
    @State private var isCompactExpanded: Bool = false
    @State private var isDetailExpanded: Bool = false
    @State private var didCopyDebugInfo: Bool = false

    private var presentation: ErrorMessagePresentation {
        step.resolveErrorPresentation()
    }

    private var primaryMessage: String? {
        presentation.headline
    }

    private var fallbackErrorText: String {
        PocketIonComputerWords.fill(
            PocketIonWords.ranIntoProblem(PocketIonComputerWords.place, lang),
            store.openConversationComputerName(lang),
            lang
        )
    }

    private var displayHeadline: String {
        primaryMessage ?? fallbackErrorText
    }

    private var shortReason: String? {
        presentation.shortReason
    }

    private var detailText: String? {
        presentation.detail
    }

    private var rawErrorCode: String? {
        presentation.errorCode
    }

    private var errorIdLabel: String? {
        presentation.errorId
    }

    private var isTerminalError: Bool {
        // ui-perf-allow: ios-stepcell-active-steps-subscription (error card only; must hide retry if a newer step follows)
        CascadeStep.isTerminalErrorStep(in: store.activeSteps, errorStepIndex: step.stepIndex)
    }

    private var canRetryThisError: Bool {
        !store.isCascadeStreamingForDisplay && isTerminalError
    }

    private var collapsedSummaryLine: String {
        let singleLineMsg = primaryMessage?
            .replacingOccurrences(of: "\r\n", with: " ")
            .replacingOccurrences(of: "\n", with: " ")
            .trimmingCharacters(in: .whitespacesAndNewlines)
        if let code = rawErrorCode, let msg = singleLineMsg, !msg.isEmpty {
            return msg.localizedCaseInsensitiveContains(code) ? msg : "\(code) · \(msg)"
        }
        if let msg = singleLineMsg, !msg.isEmpty {
            return msg
        }
        if let code = rawErrorCode {
            return "\(code) · \(lang.t("Transient error (retried)", "已重试的瞬时错误"))"
        }
        return lang.t("Transient error (retried)", "已重试的瞬时错误")
    }

    private func copyDebugInfo() {
        let payload = step.formatErrorDebugInfo()
        guard !payload.isEmpty else { return }
        #if canImport(UIKit)
        UIPasteboard.general.string = payload
        #endif
        didCopyDebugInfo = true
        Task { @MainActor in
            try? await Task.sleep(nanoseconds: 1_500_000_000)
            didCopyDebugInfo = false
        }
    }

    var body: some View {
        if isTerminalError {
            terminalErrorCardBody
        } else {
            compactRecoveredErrorBody
        }
    }

    private var compactRecoveredErrorBody: some View {
        VStack(alignment: .leading, spacing: PocketIonSpacing.s6) {
            Button {
                withAnimation(AntigravityMotion.contentCrossfade(reduceMotion: reduceMotion)) {
                    isCompactExpanded.toggle()
                }
            } label: {
                HStack(spacing: PocketIonSpacing.s6) {
                    Image(systemName: "exclamationmark.circle")
                        .font(.system(size: PocketIonMetrics.IconSize.inline, weight: .medium))
                        .foregroundStyle(AntigravityTheme.inkSecondary)
                    Text(collapsedSummaryLine)
                        .pocketIonFont(.footnote)
                        .foregroundStyle(AntigravityTheme.inkSecondary)
                        .lineLimit(1)
                        .truncationMode(.tail)
                    Image(systemName: isCompactExpanded ? "chevron.down" : "chevron.right")
                        .font(.system(size: PocketIonMetrics.IconSize.inline, weight: .semibold))
                        .foregroundStyle(AntigravityTheme.inkSecondary)
                    Spacer(minLength: 0)
                }
                .frame(minHeight: 26)
                .contentShape(Rectangle())
            }
            .buttonStyle(.plain)
            .accessibilityIdentifier("row-step-error-collapsed-\(step.stepIndex)")

            if isCompactExpanded {
                VStack(alignment: .leading, spacing: PocketIonSpacing.s8) {
                    if let message = primaryMessage {
                        AntigravityMarkdownView(markdown: message, variant: .thought, store: store)
                    } else {
                        Text(fallbackErrorText)
                            .pocketIonFont(.footnote)
                            .foregroundStyle(AntigravityTheme.inkSecondary)
                            .fixedSize(horizontal: false, vertical: true)
                    }

                    if let reason = shortReason {
                        Text(reason)
                            .pocketIonFont(.footnote)
                            .foregroundStyle(AntigravityTheme.inkSecondary)
                            .fixedSize(horizontal: false, vertical: true)
                    }

                    detailDisclosureBlock

                    HStack(spacing: PocketIonSpacing.s8) {
                        copyDebugInfoButton
                        Spacer(minLength: PocketIonSpacing.s4)
                    }
                }
                .padding(PocketIonSpacing.s12)
                .frame(maxWidth: .infinity, alignment: .leading)
                .background(AntigravityTheme.surfaceCard)
                .overlay(
                    RoundedRectangle(cornerRadius: PocketIonRadii.codeBlock, style: .continuous)
                        .stroke(AntigravityTheme.glassHairline, lineWidth: 1)
                )
                .clipShape(RoundedRectangle(cornerRadius: PocketIonRadii.codeBlock, style: .continuous))
            }
        }
        .accessibilityElement(children: .contain)
        .accessibilityIdentifier("step-error-\(step.stepIndex)")
    }

    private var coralStoppedErrorLine: String {
        let singleLine = displayHeadline
            .replacingOccurrences(of: "\r\n", with: " ")
            .replacingOccurrences(of: "\n", with: " ")
            .trimmingCharacters(in: .whitespacesAndNewlines)
        let lower = singleLine.lowercased()
        if lower.hasPrefix("stopped ·") || singleLine.hasPrefix("已停止 ·") {
            return singleLine
        }
        return lang.t("Stopped · \(singleLine)", "已停止 · \(singleLine)")
    }

    private var terminalErrorCardBody: some View {
        let canExpand = presentation.hasExpandableContent

        return VStack(alignment: .leading, spacing: PocketIonSpacing.s8) {
            // UE v3 Simple (`v2-*-steps-messages`): one coral line "Stopped · <error>" + inline bold Retry.
            HStack(alignment: .firstTextBaseline, spacing: PocketIonSpacing.s8) {
                Button {
                    guard canExpand else { return }
                    withAnimation(AntigravityMotion.contentCrossfade(reduceMotion: reduceMotion)) {
                        isDetailExpanded.toggle()
                    }
                } label: {
                    Text(coralStoppedErrorLine)
                        .pocketIonFont(.footnote)
                        .foregroundStyle(PocketIonAccentSlot.coral.textColor)
                        .lineLimit(isDetailExpanded ? nil : 2)
                        .truncationMode(.tail)
                        .multilineTextAlignment(.leading)
                        .fixedSize(horizontal: false, vertical: true)
                        .frame(maxWidth: .infinity, alignment: .leading)
                        .contentShape(Rectangle())
                }
                .buttonStyle(.plain)
                .accessibilityIdentifier("btn-step-error-toggle-\(step.stepIndex)")

                if canRetryThisError {
                    Button {
                        store.retryErrorTurn(forErrorStepIndex: step.stepIndex)
                    } label: {
                        Text(PocketIonWords.retry(lang))
                            .pocketIonFont(.footnoteSemibold)
                            .fontWeight(.bold)
                            .foregroundStyle(AntigravityTheme.inkReading)
                            .frame(minHeight: 28)
                    }
                    .buttonStyle(.plain)
                    .accessibilityIdentifier("btn-step-error-retry-\(step.stepIndex)")
                }
            }
            .frame(minHeight: 28)

            if isDetailExpanded {
                VStack(alignment: .leading, spacing: PocketIonSpacing.s8) {
                    if let reason = shortReason {
                        Text(reason)
                            .pocketIonFont(.caption1)
                            .foregroundStyle(AntigravityTheme.inkSecondary)
                            .fixedSize(horizontal: false, vertical: true)
                    }

                    if let errId = errorIdLabel {
                        Text(lang.t("Error ID: \(errId)", "错误 ID：\(errId)"))
                            .pocketIonFont(.caption2)
                            .monospaced()
                            .foregroundStyle(AntigravityTheme.inkMuted)
                            .textSelection(.enabled)
                    }

                    if let detail = detailText {
                        ScrollView(.vertical, showsIndicators: true) {
                            Text(detail)
                                .pocketIonFont(.monoSmall)
                                .foregroundStyle(AntigravityTheme.inkSecondary)
                                .textSelection(.enabled)
                                .frame(maxWidth: .infinity, alignment: .leading)
                                .padding(PocketIonSpacing.s8)
                        }
                        .frame(maxHeight: 200)
                        .background(
                            AntigravityTheme.surfaceCodeBlock,
                            in: RoundedRectangle(cornerRadius: PocketIonRadii.codeBlock, style: .continuous)
                        )
                        .overlay(
                            RoundedRectangle(cornerRadius: PocketIonRadii.codeBlock, style: .continuous)
                                .strokeBorder(AntigravityTheme.glassHairline, lineWidth: 1)
                        )
                    }

                    HStack(spacing: PocketIonSpacing.s8) {
                        copyDebugInfoButton
                        Spacer(minLength: 0)
                    }
                }
                .accessibilityIdentifier("panel-step-error-details-\(step.stepIndex)")
            }
        }
        .padding(.vertical, PocketIonSpacing.s2)
        .frame(maxWidth: .infinity, alignment: .leading)
        .accessibilityElement(children: .contain)
        .accessibilityIdentifier("step-error-\(step.stepIndex)")
    }

    @ViewBuilder
    private var detailDisclosureBlock: some View {
        if let detail = detailText {
            Button {
                withAnimation(AntigravityMotion.fade(0.16, reduceMotion: reduceMotion)) {
                    isDetailExpanded.toggle()
                }
            } label: {
                HStack(spacing: PocketIonSpacing.s4) {
                    Text(isDetailExpanded
                         ? lang.t("Hide details", "收起详情")
                         : lang.t("Show details", "查看详情"))
                        .pocketIonFont(.caption1Bold)
                    Image(systemName: isDetailExpanded ? "chevron.up" : "chevron.down")
                        .font(.system(size: PocketIonMetrics.IconSize.inline, weight: .semibold))
                }
                .foregroundStyle(AntigravityTheme.inkSecondary)
            }
            .buttonStyle(.plain)

            if isDetailExpanded {
                ScrollView(.vertical, showsIndicators: true) {
                    Text(detail)
                        .pocketIonFont(.monoSmall)
                        .foregroundStyle(AntigravityTheme.inkSecondary)
                        .textSelection(.enabled)
                        .frame(maxWidth: .infinity, alignment: .leading)
                        .padding(PocketIonSpacing.s8)
                }
                .frame(maxHeight: 200)
                .background(AntigravityTheme.surfaceCodeBlock, in: RoundedRectangle(cornerRadius: PocketIonRadii.codeBlock, style: .continuous))
            }
        }
    }

    private var copyDebugInfoButton: some View {
        Button {
            copyDebugInfo()
        } label: {
            HStack(spacing: PocketIonSpacing.s4) {
                Image(systemName: didCopyDebugInfo ? "checkmark" : "doc.on.doc")
                    .font(.system(size: PocketIonMetrics.IconSize.inline, weight: .semibold))
                Text(didCopyDebugInfo
                     ? lang.t("Copied", "已复制")
                     : lang.t("Copy debug info", "复制诊断信息"))
                    .pocketIonFont(.caption1Bold)
            }
            .foregroundStyle(AntigravityTheme.inkSecondary)
            .padding(.horizontal, PocketIonSpacing.s8)
            .padding(.vertical, PocketIonSpacing.s4)
            .background(AntigravityTheme.surfaceSubtleBox, in: Capsule())
            .overlay(
                Capsule()
                    .stroke(AntigravityTheme.glassHairline, lineWidth: 0.75)
            )
        }
        .buttonStyle(.plain)
        .accessibilityIdentifier("btn-step-error-copy-\(step.stepIndex)")
    }
}

/// Inline disclosure detail for an auto-retried error step folded inside an expanded work rail.
private struct RailRecoveredErrorDetailView: View {
    let step: CascadeStep
    let lang: AppLanguage
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @State private var isDetailExpanded: Bool = false
    @State private var didCopyDebugInfo: Bool = false

    private var presentation: ErrorMessagePresentation {
        step.resolveErrorPresentation()
    }

    private func copyDebugInfo() {
        let payload = step.formatErrorDebugInfo()
        guard !payload.isEmpty else { return }
        #if canImport(UIKit)
        UIPasteboard.general.string = payload
        #endif
        didCopyDebugInfo = true
        Task { @MainActor in
            try? await Task.sleep(nanoseconds: 1_500_000_000)
            didCopyDebugInfo = false
        }
    }

    var body: some View {
        VStack(alignment: .leading, spacing: PocketIonSpacing.s8) {
            if let message = presentation.headline {
                Text(message)
                    .pocketIonFont(.footnote)
                    .foregroundStyle(AntigravityTheme.inkReading)
                    .textSelection(.enabled)
                    .fixedSize(horizontal: false, vertical: true)
            }
            if let reason = presentation.shortReason {
                Text(reason)
                    .pocketIonFont(.footnote)
                    .foregroundStyle(AntigravityTheme.inkSecondary)
                    .fixedSize(horizontal: false, vertical: true)
            }
            if let detail = presentation.detail {
                Button {
                    withAnimation(AntigravityMotion.fade(0.16, reduceMotion: reduceMotion)) {
                        isDetailExpanded.toggle()
                    }
                } label: {
                    HStack(spacing: PocketIonSpacing.s4) {
                        Text(isDetailExpanded
                             ? lang.t("Hide details", "收起详情")
                             : lang.t("Show details", "查看详情"))
                            .pocketIonFont(.caption1Bold)
                        Image(systemName: isDetailExpanded ? "chevron.up" : "chevron.down")
                            .font(.system(size: PocketIonMetrics.IconSize.inline, weight: .semibold))
                    }
                    .foregroundStyle(AntigravityTheme.inkSecondary)
                }
                .buttonStyle(.plain)
                .accessibilityIdentifier("btn-step-error-toggle-\(step.stepIndex)")

                if isDetailExpanded {
                    ScrollView(.vertical, showsIndicators: true) {
                        Text(detail)
                            .pocketIonFont(.monoSmall)
                            .foregroundStyle(AntigravityTheme.inkSecondary)
                            .textSelection(.enabled)
                            .frame(maxWidth: .infinity, alignment: .leading)
                            .padding(PocketIonSpacing.s8)
                    }
                    .frame(maxHeight: 200)
                    .background(
                        AntigravityTheme.surfaceCodeBlock,
                        in: RoundedRectangle(cornerRadius: PocketIonRadii.codeBlock, style: .continuous)
                    )
                    .accessibilityIdentifier("panel-step-error-details-\(step.stepIndex)")
                }
            }
            HStack(spacing: PocketIonSpacing.s8) {
                Button {
                    copyDebugInfo()
                } label: {
                    HStack(spacing: PocketIonSpacing.s4) {
                        Image(systemName: didCopyDebugInfo ? "checkmark" : "doc.on.doc")
                            .font(.system(size: PocketIonMetrics.IconSize.inline, weight: .semibold))
                        Text(didCopyDebugInfo
                             ? lang.t("Copied", "已复制")
                             : lang.t("Copy debug info", "复制诊断信息"))
                            .pocketIonFont(.caption1Bold)
                    }
                    .foregroundStyle(AntigravityTheme.inkSecondary)
                    .padding(.horizontal, PocketIonSpacing.s8)
                    .padding(.vertical, PocketIonSpacing.s4)
                    .background(AntigravityTheme.surfaceSubtleBox, in: Capsule())
                    .overlay(
                        Capsule()
                            .stroke(AntigravityTheme.glassHairline, lineWidth: 0.75)
                    )
                }
                .buttonStyle(.plain)
                .accessibilityIdentifier("btn-step-error-copy-\(step.stepIndex)")
                Spacer(minLength: PocketIonSpacing.s4)
            }
        }
        .padding(PocketIonSpacing.s12)
        .frame(maxWidth: .infinity, alignment: .leading)
        .background(AntigravityTheme.surfaceCard)
        .overlay(
            RoundedRectangle(cornerRadius: PocketIonRadii.codeBlock, style: .continuous)
                .stroke(AntigravityTheme.glassHairline, lineWidth: 1)
        )
        .clipShape(RoundedRectangle(cornerRadius: PocketIonRadii.codeBlock, style: .continuous))
    }
}

/// Conversation link card for an actionable `.url.json` URL artifact (such as a GitHub Pull Request
/// or shared document bookmark), matching PocketIon's unified reply surface (`MarkdownSurfaceRow`).
private struct UrlArtifactConversationCardView: View {
    let stepIndex: Int
    let codeAction: CodeActionPayload
    let store: AntigravitySessionStore
    let openArtifactPreview: (String) -> Void

    @Environment(\.appLanguage) private var lang
    @Environment(\.openURL) private var openURL
    @State private var remoteBookmark: UrlArtifactBookmark?

    private var resolvedBookmark: UrlArtifactBookmark? {
        if let direct = codeAction.parsedUrlArtifact {
            return direct
        }
        if let cached = store.cachedEmbedResource(for: codeAction.targetFileUri)?.textContent,
           let parsed = UrlArtifactBookmark.parse(content: cached, artifactPath: codeAction.targetFileUri) {
            return parsed
        }
        return remoteBookmark
    }

    private var resolvedPullRequest: GitHubPullRequestInfo? {
        guard let url = resolvedBookmark?.url,
              let extracted = AntigravityMarkdownParser.extractGitHubPRLinks(from: url).first else {
            return nil
        }
        return store.resolvedPullRequest(extracted)
    }

    private var displayTitle: String {
        if let title = resolvedBookmark?.title.trimmingCharacters(in: .whitespacesAndNewlines),
           !title.isEmpty {
            return title
        }
        return UrlArtifactBookmark.fallbackTitle(from: codeAction.targetFileUri)
    }

    private var displaySubtitle: String {
        if let pr = resolvedPullRequest {
            let stateText: String? = {
                switch pr.state {
                case .open: return lang.t("Open", "已打开")
                case .merged: return lang.t("Merged", "已合并")
                case .closed: return lang.t("Closed", "已关闭")
                case .draft: return lang.t("Draft", "草稿")
                case .unknown: return nil
                }
            }()
            let prRef = pr.ownerRepo.isEmpty ? "#\(pr.number)" : "\(pr.ownerRepo) #\(pr.number)"
            let parts = [stateText, prRef, pr.checksSummary.isEmpty ? nil : pr.checksSummary]
                .compactMap { $0 }
                .filter { !$0.isEmpty }
            if !parts.isEmpty {
                return parts.joined(separator: " · ")
            }
        }
        if let desc = resolvedBookmark?.description?.trimmingCharacters(in: .whitespacesAndNewlines),
           !desc.isEmpty {
            return desc
        }
        if let host = resolvedBookmark?.host, !host.isEmpty {
            return host
        }
        return lang.t("Link", "链接")
    }

    private var leadingIcon: (name: String, color: Color) {
        if let pr = resolvedPullRequest {
            let color: Color = {
                switch pr.state {
                case .open: return PocketIonAccentSlot.emerald.glyphColor
                case .merged: return PocketIonAccentSlot.violet.glyphColor
                case .closed: return PocketIonAccentSlot.coral.glyphColor
                case .draft, .unknown: return AntigravityTheme.inkSecondary
                }
            }()
            return ("arrow.triangle.pull", color)
        }
        if let url = resolvedBookmark?.url.lowercased() {
            if url.contains("docs.google.com/document") {
                return ("doc.text.fill", AntigravityTheme.inkSecondary)
            }
            if url.contains("docs.google.com/spreadsheets") {
                return ("tablecells.fill", AntigravityTheme.inkSecondary)
            }
            if url.contains("docs.google.com/presentation") {
                return ("play.rectangle.fill", AntigravityTheme.inkSecondary)
            }
            if url.contains("drive.google.com") {
                return ("folder.fill", AntigravityTheme.inkSecondary)
            }
        }
        return ("globe", AntigravityTheme.inkSecondary)
    }

    private var resolvedURL: URL? {
        guard let raw = resolvedBookmark?.url,
              UrlArtifactBookmark.isValidHttpUrl(raw) else {
            return nil
        }
        return URL(string: raw)
    }

    var body: some View {
        let icon = leadingIcon
        let url = resolvedURL
        Button {
            if let url {
                if let pr = resolvedPullRequest {
                    store.markPullRequestOpenedExternally(pr)
                }
                openURL(url)
            } else {
                openArtifactPreview(codeAction.targetFileUri)
            }
        } label: {
            MarkdownSurfaceRow(
                title: displayTitle,
                subtitle: displaySubtitle,
                icon: {
                    Image(systemName: icon.name)
                        .font(.system(size: 18, weight: .medium))
                        .foregroundStyle(icon.color)
                },
                trailing: {
                    if url != nil {
                        Image(systemName: "arrow.up.right")
                            .font(.system(size: PocketIonMetrics.IconSize.inline, weight: .medium))
                            .foregroundStyle(AntigravityTheme.inkMuted)
                            .accessibilityHidden(true)
                    } else {
                        MarkdownRowChevron()
                    }
                }
            )
            .markdownSurface()
        }
        .buttonStyle(.pocketIonRow)
        .accessibilityElement(children: .combine)
        .accessibilityLabel("\(displayTitle), \(displaySubtitle)")
        .accessibilityAddTraits(url != nil ? .isLink : .isButton)
        .accessibilityIdentifier("step-url-artifact-\(stepIndex)")
        .contextMenu {
            if let rawUrl = resolvedBookmark?.url {
                Button {
                    MarkdownClipboardHelper.copyText(rawUrl)
                } label: {
                    Label(lang.t("Copy link", "复制链接"), systemImage: "doc.on.doc")
                }
            }
        }
        .task(id: codeAction.targetFileUri) {
            guard codeAction.parsedUrlArtifact == nil, remoteBookmark == nil else { return }
            let normalizedTarget = UrlArtifactBookmark.canonicalPath(codeAction.targetFileUri).lowercased()
            if let matched = store.activeArtifacts.first(where: {
                UrlArtifactBookmark.canonicalPath($0.artifactPath).lowercased() == normalizedTarget
            }), let parsed = UrlArtifactBookmark.parse(
                content: matched.content,
                artifactPath: matched.artifactPath,
                fallbackTitleOverride: matched.title
            ) {
                remoteBookmark = parsed
                return
            }
            guard !store.isVerificationMode, store.canAskConversationComputer else { return }
            if let loaded = await store.resolveEmbedResource(uri: codeAction.targetFileUri),
               let parsed = UrlArtifactBookmark.parse(content: loaded.textContent, artifactPath: codeAction.targetFileUri) {
                remoteBookmark = parsed
            }
        }
        .task(id: resolvedPullRequest?.canonicalKey ?? "") {
            guard !store.isVerificationMode,
                  let pr = resolvedPullRequest,
                  pr.state == .unknown else {
                return
            }
            store.resolveGitHubPullRequests([pr], forceRefresh: false)
        }
    }
}

