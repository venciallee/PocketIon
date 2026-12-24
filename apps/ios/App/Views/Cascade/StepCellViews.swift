import SwiftUI
import AntigravityData
#if canImport(UIKit)
import UIKit
#endif

// MARK: - UE07 Native Chat Stream Cards (`StepCellViews.swift`)

/// Concise relative-timestamp formatter matching Antigravity Remote Control (`just now`, `2m ago`, `1h ago`).
public enum ChatRelativeTimeFormatter: Sendable {
    public static func format(date: Date?, now: Date = Date(), language: AppLanguage) -> String? {
        guard let date, date.timeIntervalSince1970 > 1_000_000_000 else { return nil }
        let elapsedSeconds = max(0, Int(now.timeIntervalSince(date)))
        if elapsedSeconds < 60 {
            return language.t("just now", "刚刚")
        }
        let minutes = elapsedSeconds / 60
        if minutes < 60 {
            return language.t("\(minutes)m ago", "\(minutes)分钟前")
        }
        let hours = minutes / 60
        if hours < 24 {
            return language.t("\(hours)h ago", "\(hours)小时前")
        }
        let days = hours / 24
        if days < 30 {
            return language.t("\(days)d ago", "\(days)天前")
        }
        return date.formatted(.dateTime.month(.abbreviated).day())
    }
}

/// Renders relative timestamps without creating a per-row `TimelineView` timer for historical
/// messages (>= 1 hour old) so scrolling long conversations never mounts dozens of live timers.
private struct RelativeTimeLabelView: View {
    let date: Date
    let isAnimated: Bool
    let lang: AppLanguage

    var body: some View {
        let shouldTick = isAnimated && Date().timeIntervalSince(date) < 3600
        if shouldTick {
            TimelineView(.periodic(from: .now, by: 60.0)) { context in
                if let label = ChatRelativeTimeFormatter.format(date: date, now: context.date, language: lang) {
                    Text(label)
                        .font(.caption)
                        .foregroundStyle(AntigravityTheme.inkMuted)
                }
            }
        } else if let label = ChatRelativeTimeFormatter.format(date: date, language: lang) {
            Text(label)
                .font(.caption)
                .foregroundStyle(AntigravityTheme.inkMuted)
        }
    }
}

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
    public let onDismissFailedSend: (() -> Void)?
    @Environment(\.appLanguage) private var lang
    @Environment(\.antigravityInspectArtifact) private var parentInspectArtifact
    @Environment(\.antigravityOpenImagePreview) private var parentOpenImagePreview
    @Environment(\.antigravityOpenLongText) private var parentOpenLongText
    @Environment(\.antigravityInlineTextSelectionEnabled) private var inlineTextSelectionEnabled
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
        onDismissFailedSend: (() -> Void)? = nil
    ) {
        self.promptText = promptText
        self.contextChips = contextChips
        self.userInputItems = userInputItems
        self.attachedMedia = attachedMedia
        self.store = store
        self.isQueuedInOutbox = isQueuedInOutbox
        self.deliveryStrategy = deliveryStrategy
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
            userInputItems: userInputItems
        )
        return parsed.hasInlineCapsules ? parsed.accessibilityText : raw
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
                .alert(
                    lang.t("Revert conversation to this message?", "回退对话到此消息？"),
                    isPresented: $isConfirmingRevert
                ) {
                    Button(lang.t("Cancel", "取消"), role: .cancel) {}
                    Button(lang.t("Revert", "回退"), role: .destructive) {
                        if let stepIndex {
                            store?.revertConversationToStep(
                                stepIndex - 1,
                                conversationOnly: false,
                                restoredDraftText: promptText,
                                restoredUserInputItems: userInputItems,
                                longTextLimit: LongTextDeviceThreshold.lineLimit
                            )
                        }
                    }
                } message: {
                    Text(lang.t(
                        "This message and subsequent steps will be removed, and its text will return to the composer.",
                        "此消息及之后的步骤将被移除，原消息会回填到输入框以便重新编辑。"
                    ))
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
                .sheet(
                    isPresented: Binding(
                        get: { attachedArtifactURI != nil },
                        set: { if !$0 { attachedArtifactURI = nil } }
                    )
                ) {
                    if let uri = attachedArtifactURI {
                        RemoteArtifactPreviewSheet(uri: uri, store: store)
                    }
                }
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
            userInputItems: longTextSplit.bubbleUserInputItems
        )
        let hasTextBubbleBody = !(effectiveBubbleText?.isEmpty ?? true)
            || !parsedPrompt.segments.isEmpty
            || !parsedPrompt.remainingChips.isEmpty

        return VStack(alignment: .trailing, spacing: PocketIonSpacing.s6) {
                // Board 078 Attachment Chips ABOVE User Bubble (`28pt`, `r=14`, MIT file icon + mono filename)
                if !nonImageMedia.isEmpty {
                    let chipsRow = HStack(spacing: PocketIonSpacing.s6) {
                        ForEach(nonImageMedia) { media in
                            Button {
                                if let uri = media.uri, !uri.isEmpty {
                                    AntigravityHaptics.selection()
                                    openArtifactURI(uri)
                                }
                            } label: {
                                HStack(spacing: 5) {
                                    AntigravityFileIconView(
                                        path: media.uri ?? media.label,
                                        size: 14,
                                        style: .bare
                                    )
                                    Text(media.label)
                                        .font(.system(size: 12, weight: .medium, design: .monospaced))
                                        .foregroundStyle(AntigravityTheme.inkReading)
                                        .lineLimit(1)
                                }
                                .padding(.horizontal, PocketIonSpacing.s10)
                                .frame(height: 28)
                                .background(AntigravityTheme.attachmentChipFill, in: Capsule())
                                .overlay(
                                    Capsule()
                                        .strokeBorder(AntigravityTheme.attachmentChipBorder, lineWidth: 1)
                                )
                                .fixedSize(horizontal: true, vertical: false)
                            }
                            .buttonStyle(.plain)
                        }
                    }
                    ViewThatFits(in: .horizontal) {
                        chipsRow
                        ScrollView(.horizontal, showsIndicators: false) {
                            chipsRow
                        }
                    }
                }

                if !imageMedia.isEmpty {
                    if imageMedia.count == 1, let only = imageMedia.first {
                        StepMediaThumbnailView(
                            media: only,
                            store: store,
                            width: 210,
                            height: 150,
                            cornerRadius: 16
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
                                        cornerRadius: 14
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
                    VStack(alignment: .trailing, spacing: 6) {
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
                    VStack(alignment: .leading, spacing: 7) {
                        if parsedPrompt.hasInlineCapsules {
                            UserPromptInlineTextView(
                                parsed: parsedPrompt,
                                foregroundOpacity: bubbleOpacity
                            )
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
                            let chipsRow = HStack(spacing: PocketIonSpacing.s6) {
                                ForEach(parsedPrompt.remainingChips, id: \.self) { chip in
                                    PromptCapsulePillView(capsule: chip)
                                }
                            }
                            ViewThatFits(in: .horizontal) {
                                chipsRow
                                ScrollView(.horizontal, showsIndicators: false) {
                                    chipsRow
                                }
                            }
                            .opacity(bubbleOpacity)
                        }
                    }
                    .padding(.horizontal, PocketIonSpacing.s14)
                    .padding(.vertical, PocketIonSpacing.s10)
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
                                size: 11,
                                tint: AntigravityTheme.inkSecondary,
                                respectsShowDelay: false
                            )
                        }
                        Text(queuedRetryStatusLabel(canSendNow: canSendNow))
                            .font(.system(size: 12))
                            .foregroundStyle(AntigravityTheme.inkSecondary)

                        if canSendNow, let store {
                            Button {
                                Task { await store.replayPendingOutboxNow() }
                            } label: {
                                Text(lang.t("Send now", "立即发送"))
                                    .font(.system(size: 12, weight: .semibold))
                                    .foregroundStyle(AntigravityTheme.inkReading)
                            }
                            .buttonStyle(.plain)
                            .accessibilityIdentifier("btn-user-queued-send-now")
                        }
                    }
                    .padding(.trailing, 2)
                    .accessibilityIdentifier("step-user-queued-badge")
                }

                if let failedReason = failedSendError {
                    failedSendActionRow(reason: failedReason)
                }

                if deliveryStrategy == .nextInvocation && !isQueuedInOutbox && !isFailedSend {
                    HStack(spacing: 4) {
                        Image(systemName: "bolt.fill")
                            .font(.system(size: 10, weight: .bold))
                        Text(lang.t("Steered · Next step", "已引导 · 下一步生效"))
                            .font(.system(size: 11.5, weight: .medium))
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
        let summaryLabel: String = trimmedReason.isEmpty
            ? lang.t("Send failed\(retrySuffix)", "发送失败\(retrySuffix)")
            : lang.t("Send failed · \(trimmedReason)\(retrySuffix)", "发送失败 · \(trimmedReason)\(retrySuffix)")

        HStack(spacing: PocketIonSpacing.s6) {
            Image(systemName: "exclamationmark.triangle.fill")
                .font(.system(size: 11.5, weight: .semibold))
                .foregroundStyle(PocketIonAccentSlot.coral.textColor)

            Text(summaryLabel)
                .font(.system(size: 12))
                .foregroundStyle(PocketIonAccentSlot.coral.textColor)
                .multilineTextAlignment(.trailing)
                .lineLimit(2)
                .fixedSize(horizontal: false, vertical: true)
                .accessibilityIdentifier("step-user-failed-reason")

            if let onRetryFailedSend {
                Text("·")
                    .font(.system(size: 12))
                    .foregroundStyle(PocketIonAccentSlot.coral.textColor)
                Button {
                    AntigravityHaptics.selection()
                    onRetryFailedSend()
                } label: {
                    Text(lang.t("Retry", "重试"))
                        .font(.system(size: 12, weight: .bold))
                        .foregroundStyle(PocketIonAccentSlot.coral.textColor)
                }
                .buttonStyle(.plain)
                .accessibilityIdentifier("btn-user-failed-retry")
            }

            if let onDismissFailedSend {
                Text("·")
                    .font(.system(size: 12))
                    .foregroundStyle(AntigravityTheme.inkMuted)
                Button {
                    AntigravityHaptics.selection()
                    onDismissFailedSend()
                } label: {
                    Text(lang.t("Delete", "删除"))
                        .font(.system(size: 12, weight: .medium))
                        .foregroundStyle(AntigravityTheme.inkSecondary)
                }
                .buttonStyle(.plain)
                .accessibilityIdentifier("btn-user-failed-dismiss")
            }
        }
        .padding(.trailing, 2)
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
    var isAnimatedRelativeTime: Bool = true
    var onFork: (ForkConversationTarget) -> Void = { _ in }
    @Environment(\.appLanguage) private var lang
    @State private var didCopy: Bool = false
    @State private var showFeedbackToast: Bool = false
    @State private var feedbackToastTask: Task<Void, Never>? = nil

    private func triggerHaptic() {
        #if canImport(UIKit)
        UIImpactFeedbackGenerator(style: .light).impactOccurred()
        #endif
    }

    private func forkTargetTitle(_ target: ForkConversationTarget) -> String {
        switch target {
        case .newWorktree:
            return lang.t("Fork in New Git Worktree", "在新的 Git Worktree 中分叉")
        case .newWorkspace:
            return lang.t("Fork in New Workspace", "在新的工作区中分叉")
        case .currentWorkspace, .unspecified:
            return lang.t("Fork in Current Folder", "在当前文件夹中分叉")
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
                    "A copy of the workspace snapshot recorded at this step.",
                    "复制此步骤记录的工作区快照。"
                )
                : lang.t(
                    "A full copy of this workspace, uncommitted changes included.",
                    "完整复制当前工作区，包括未提交的改动。"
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
                        PocketIonRingSpinner(size: 13, tint: AntigravityTheme.inkSecondary, respectsShowDelay: false)
                            .frame(width: Self.hitWidth, height: Self.buttonSize)
                            .accessibilityLabel(lang.t("Creating Fork...", "正在分叉对话…"))
                            .accessibilityIdentifier("btn-assistant-fork-\(stepIndex)")
                    } else {
                        Menu {
                            ForEach(forkTargets, id: \.self) { target in
                                Button {
                                    triggerHaptic()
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
                        .accessibilityLabel(lang.t("Fork Conversation", "分叉对话"))
                        .accessibilityIdentifier("btn-assistant-fork-\(stepIndex)")
                    }
                }

                Button {
                    triggerHaptic()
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
                    triggerHaptic()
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

                if let createdAt, createdAt.timeIntervalSince1970 > 1_000_000_000 {
                    RelativeTimeLabelView(
                        date: createdAt,
                        isAnimated: isAnimatedRelativeTime,
                        lang: lang
                    )
                    .frame(height: Self.buttonSize)
                    .padding(.leading, 6)
                }

                Spacer(minLength: 0)
            }
            // The buttons keep their size, so their glyphs stop growing before they fill it.
            .dynamicTypeSize(...DynamicTypeSize.xxxLarge)
            .padding(.leading, Self.leadingOffset - (Self.hitWidth - Self.buttonSize) / 2)

            if showFeedbackToast {
                Text(lang.t("Thanks for your feedback!", "感谢您的反馈！"))
                    .font(.system(size: 12.5, weight: .regular))
                    .foregroundStyle(AntigravityTheme.inkReading)
                    .padding(.horizontal, 12)
                    .padding(.vertical, 8)
                    .frame(maxWidth: .infinity, alignment: .leading)
                    .background(AntigravityTheme.surfaceCard)
                    .overlay(
                        RoundedRectangle(cornerRadius: 10, style: .continuous)
                            .stroke(AntigravityTheme.glassHairline, lineWidth: 0.75)
                    )
                    .clipShape(RoundedRectangle(cornerRadius: 10, style: .continuous))
                    .accessibilityIdentifier("toast-assistant-feedback-\(stepIndex)")
                    .transition(.opacity)
            }
        }
        .padding(.top, Self.topSpacing - (Self.hitHeight - Self.buttonSize))
        .onChange(of: selectedFeedback) { _, newValue in
            feedbackToastTask?.cancel()
            feedbackToastTask = nil
            if newValue != nil {
                withAnimation(.easeOut(duration: 0.16)) {
                    showFeedbackToast = true
                }
                feedbackToastTask = Task { @MainActor in
                    try? await Task.sleep(nanoseconds: 2_000_000_000)
                    guard !Task.isCancelled else { return }
                    withAnimation(.easeIn(duration: 0.16)) {
                        showFeedbackToast = false
                    }
                }
            } else {
                withAnimation(.easeIn(duration: 0.12)) {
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

    public var body: some View {
        PocketIonGroupedCard {
            Button {
                AntigravityHaptics.selection()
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
                                size: 14,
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
                        Text(lang.t("Thinking…", "思考中…"))
                            .font(.system(size: 14, weight: .semibold))
                            .foregroundStyle(AntigravityTheme.inkReading)
                    } else {
                        Text(lang.t("Thought for \(durationSeconds)s", "思考了 \(durationSeconds) 秒"))
                            .font(.system(size: 14, weight: .semibold))
                            .foregroundStyle(AntigravityTheme.inkReading)
                    }

                    Spacer(minLength: PocketIonSpacing.s8)

                    Image(systemName: "chevron.right")
                        .font(.system(size: 12.5, weight: .semibold))
                        .foregroundStyle(AntigravityTheme.inkSecondary)
                        .rotationEffect(.degrees(isExpanded ? 90 : 0))
                        .animation(AntigravityMotion.chevronRotate(reduceMotion: reduceMotion), value: isExpanded)
                }
                .padding(.leading, PocketIonSpacing.rowLeadingInset)
                .padding(.trailing, PocketIonSpacing.s14)
                .padding(.vertical, PocketIonSpacing.s10)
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
                        Text(lang.t("Analyzing workspace context and planning next steps…", "正在分析工作区上下文并规划下一步…"))
                            .font(.system(size: 13.5))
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
            AntigravityHaptics.selection()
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
        .buttonStyle(AntigravityTactileButtonStyle(pressedScale: 0.99, pressedOpacity: 0.94))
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
        VStack(alignment: .leading, spacing: PocketIonSpacing.s10) {
            HStack(spacing: PocketIonSpacing.s8) {
                Text(headerTitle)
                    .font(.system(size: 14, weight: .bold))
                    .foregroundStyle(AntigravityTheme.inkReading)
                    .lineLimit(2)
                Spacer(minLength: PocketIonSpacing.s6)
                if !elapsedLabel.isEmpty {
                    Text(elapsedLabel)
                        .font(.system(size: 12.5, weight: .regular, design: .monospaced))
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
                    HStack(spacing: PocketIonSpacing.s10) {
                        Image(systemName: "checkmark")
                            .font(.system(size: 11.5, weight: .bold))
                            .foregroundStyle(PocketIonAccentSlot.emerald.textColor)
                            .frame(width: 14)
                        Text("Wire limiter into router")
                            .font(.system(size: 13.5))
                            .foregroundStyle(AntigravityTheme.inkReading)
                        Spacer()
                    }

                    HStack(spacing: PocketIonSpacing.s10) {
                        Image(systemName: "checkmark")
                            .font(.system(size: 11.5, weight: .bold))
                            .foregroundStyle(PocketIonAccentSlot.emerald.textColor)
                            .frame(width: 14)
                        Text("go test ./internal/...")
                            .font(.system(size: 13, design: .monospaced))
                            .foregroundStyle(AntigravityTheme.inkReading)
                        Spacer()
                        Text("42 passed")
                            .font(.system(size: 12.5, weight: .semibold))
                            .foregroundStyle(PocketIonAccentSlot.emerald.textColor)
                    }

                    HStack(spacing: PocketIonSpacing.s10) {
                        PocketIonStatusDot(slot: .amber, diameter: 8)
                            .frame(width: 14)
                        Text("Load test with vegeta")
                            .font(.system(size: 13.5, weight: .semibold))
                            .foregroundStyle(PocketIonAccentSlot.amber.textColor)
                        Spacer()
                    }
                }
            } else if let checklist, !checklist.isEmpty {
                VStack(alignment: .leading, spacing: PocketIonSpacing.s8) {
                    ForEach(checklist) { item in
                        HStack(spacing: PocketIonSpacing.s10) {
                            checklistStatusIcon(for: item.status)
                            Text(item.title)
                                .font(.system(
                                    size: 13.5,
                                    weight: (item.status == .waiting || item.status == .inProgress) ? .semibold : .regular
                                ))
                                .foregroundStyle(checklistTextColor(for: item.status))
                                .lineLimit(2)
                            Spacer()
                            if let badge = item.trailingBadge, !badge.isEmpty {
                                Text(badge)
                                    .font(.system(size: 12, weight: .semibold))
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
                                size: 12,
                                tint: AntigravityTheme.inkReading,
                                respectsShowDelay: false
                            )
                            Text(status)
                                .font(.system(size: 13.5, weight: .semibold))
                                .foregroundStyle(AntigravityTheme.inkReading)
                                .fixedSize(horizontal: false, vertical: true)
                        }
                    }
                    if let summary = taskSummary?.trimmingCharacters(in: .whitespacesAndNewlines),
                       !summary.isEmpty,
                       summary != taskStatus?.trimmingCharacters(in: .whitespacesAndNewlines) {
                        Text(summary)
                            .font(.system(size: 13))
                            .foregroundStyle(AntigravityTheme.inkSecondary)
                            .fixedSize(horizontal: false, vertical: true)
                    }
                }
            }
        }
        .padding(.top, PocketIonSpacing.s12)
        .padding(.bottom, PocketIonSpacing.s12)
        .padding(.leading, PocketIonSpacing.s16)
        .padding(.trailing, PocketIonSpacing.s14)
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
                .font(.system(size: 11.5, weight: .bold))
                .foregroundStyle(PocketIonAccentSlot.emerald.textColor)
                .frame(width: 14)
        case .waiting:
            PocketIonStatusDot(slot: .amber, diameter: 8)
                .frame(width: 14)
        case .inProgress:
            PocketIonRingSpinner(size: 13, tint: AntigravityTheme.inkReading, respectsShowDelay: false)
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
            return lang.t("Run this command?", "运行此命令？")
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
                verticalPadding: PocketIonSpacing.s10,
                maxHeight: .infinity,
                maxCollapsedLines: lineMetrics.shouldCollapse ? ApprovalCodeWellMetrics.maxCollapsedLines : nil,
                showsContainerChrome: true
            )

            PocketIonApprovalActionPair(
                denyTitle: lang.t("Deny", "拒绝"),
                allowTitle: lang.t("Allow", "允许"),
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

/// Read-only live TODO checklist hairline box rendered from Antigravity `update_steps` payloads
/// (UE v3 `v2-ios-steps-plan` / `v2_process.py` `plan()`).
/// Displays a single transparent hairline box with one row per item — no card fill, no header,
/// and no progress bar or count. Tapping the box opens plan review when `onOpenPlanReview` is provided.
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
        // `UICollectionView` `UIHostingConfiguration` cells leak onto the enclosing `StepPlanCardView`
        // / `Button` and cause the entire TODO card to flash in opacity.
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

public struct StepPlanCardView: View {
    public let plan: StepPlanPayload
    public let isLive: Bool
    public let groupId: String
    public let onOpenPlanReview: (() -> Void)?
    @Environment(\.appLanguage) private var lang
    @Environment(\.displayScale) private var displayScale

    public init(
        plan: StepPlanPayload,
        isLive: Bool,
        groupId: String,
        onOpenPlanReview: (() -> Void)? = nil
    ) {
        self.plan = plan
        self.isLive = isLive
        self.groupId = groupId
        self.onOpenPlanReview = onOpenPlanReview
    }

    public var body: some View {
        let shape = RoundedRectangle(cornerRadius: 14, style: .continuous)
        let box = VStack(alignment: .leading, spacing: 0) {
            ForEach(Array(plan.steps.enumerated()), id: \.offset) { _, item in
                HStack(alignment: .center, spacing: 10) {
                    statusIcon(for: item.status)
                    Text(item.title)
                        .font(.footnote)
                        .foregroundStyle(textColor(for: item.status))
                        .strikethrough(item.status == .skipped, color: AntigravityTheme.inkMuted)
                        .lineLimit(2)
                        .fixedSize(horizontal: false, vertical: true)
                    Spacer(minLength: 0)
                }
                .frame(minHeight: 28, alignment: .leading)
            }
        }
        .padding(.vertical, 6)
        .padding(.horizontal, 12)
        .frame(maxWidth: .infinity, alignment: .leading)
        .overlay(
            shape
                .strokeBorder(AntigravityTheme.glassHairline, lineWidth: 1.0 / max(1.0, displayScale))
        )
        .contentShape(shape)

        Group {
            if let onOpenPlanReview {
                Button {
                    AntigravityHaptics.selection()
                    onOpenPlanReview()
                } label: {
                    box
                }
                .buttonStyle(.plain)
                .accessibilityHint(lang.t("Opens plan review", "打开计划详情"))
                .accessibilityIdentifier("card-step-plan-\(groupId)")
            } else {
                box
                    .accessibilityElement(children: .contain)
                    .accessibilityIdentifier("card-step-plan-\(groupId)")
            }
        }
        .transaction { $0.animation = nil }
    }

    @ViewBuilder
    private func statusIcon(for status: StepPlanStatus) -> some View {
        switch status {
        case .done:
            ZStack {
                Circle()
                    .strokeBorder(AntigravityTheme.inkMuted, lineWidth: 1.4)
                Image(systemName: "checkmark")
                    .font(.system(size: 9, weight: .bold))
                    .foregroundStyle(AntigravityTheme.inkMuted)
                    .frame(width: 10, height: 10)
            }
            .frame(width: 16, height: 16)
        case .inProgress:
            StepPlanFourDotIndicatorView(
                isAnimated: isLive,
                tint: AntigravityTheme.inkReading
            )
            .frame(width: 16, height: 16)
        case .pending:
            Circle()
                .strokeBorder(AntigravityTheme.inkMuted, lineWidth: 1.4)
                .frame(width: 16, height: 16)
        case .skipped:
            ZStack {
                Circle()
                    .strokeBorder(AntigravityTheme.inkMuted, lineWidth: 1.4)
                Image(systemName: "minus")
                    .font(.system(size: 8.5, weight: .semibold))
                    .foregroundStyle(AntigravityTheme.inkMuted)
                    .frame(width: 10, height: 10)
            }
            .frame(width: 16, height: 16)
        case .failed:
            ZStack {
                Circle()
                    .strokeBorder(PocketIonAccentSlot.coral.textColor, lineWidth: 1.4)
                Image(systemName: "xmark")
                    .font(.system(size: 8.5, weight: .bold))
                    .foregroundStyle(PocketIonAccentSlot.coral.textColor)
                    .frame(width: 10, height: 10)
            }
            .frame(width: 16, height: 16)
        }
    }

    private func textColor(for status: StepPlanStatus) -> Color {
        switch status {
        case .inProgress:
            return AntigravityTheme.inkReading
        case .done, .pending, .skipped:
            return AntigravityTheme.inkMuted
        case .failed:
            return PocketIonAccentSlot.coral.textColor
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
    public static let expandSpring: Animation = .spring(response: 0.32, dampingFraction: 0.90)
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
        let rowHeight = StepsRailMetrics.rowHeight * max(1, MarkdownTextStyle.cell.metrics(at: textSize).scale)
        VStack(alignment: .leading, spacing: 0) {
            row()
                .padding(.leading, StepsRailMetrics.textLeadingFromGutter)
                .frame(maxWidth: .infinity, minHeight: rowHeight, maxHeight: rowHeight, alignment: .leading)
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
        let type = MarkdownTextStyle.cell.metrics(at: textSize)
        HStack(alignment: .center, spacing: 0) {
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
                if let meta = sentence.metaSuffix, !meta.isEmpty {
                    Text(meta)
                        .font(.system(size: type.pointSize, weight: .regular))
                        .foregroundStyle(AntigravityTheme.inkMuted)
                        .lineLimit(1)
                        .fixedSize(horizontal: true, vertical: false)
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
                HStack(spacing: 4) {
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
                    fontSize: type.pointSize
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

    @ViewBuilder
    private func clockText(_ label: String?) -> some View {
        if let label, !label.isEmpty {
            Text("  \(label)")
                .font(.system(size: fontSize, weight: .regular))
                .monospacedDigit()
                .foregroundStyle(AntigravityTheme.inkMuted)
                .lineLimit(1)
        }
    }

    var body: some View {
        if let startedAt, startedAt.timeIntervalSince1970 > 1_000_000_000 {
            if shouldAnimateLive {
                TimelineView(.periodic(from: .now, by: 1.0)) { context in
                    let elapsed = max(1, Int(context.date.timeIntervalSince(startedAt)))
                    clockText(CascadeEvidenceGroupMetadata.formatClockElapsedSeconds(elapsed))
                }
            } else {
                let elapsed = fallbackDurationSeconds ?? max(1, Int(Date().timeIntervalSince(startedAt)))
                clockText(CascadeEvidenceGroupMetadata.formatClockElapsedSeconds(elapsed))
            }
        } else if let fallbackDurationSeconds, fallbackDurationSeconds > 0 {
            clockText(CascadeEvidenceGroupMetadata.formatClockElapsedSeconds(fallbackDurationSeconds))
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
        AntigravityRunningArcIndicatorView(
            isAnimated: isAnimated,
            size: StepsRailMetrics.lineRingSize,
            tint: AntigravityTheme.inkSecondary
        )
        .frame(width: StepsRailMetrics.lineRingSize, height: StepsRailMetrics.lineRingSize)
        .accessibilityHidden(true)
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
            AntigravityHaptics.selection()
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
        .accessibilityHint(lang.t("Opens Tasks", "打开任务"))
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
            AntigravityHaptics.selection()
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
            AntigravityHaptics.selection()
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
        let text = (displayLabel?.isEmpty == false) ? displayLabel! : lang.t("Working…", "执行中…")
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
            VStack(alignment: .leading, spacing: 6) {
                Text("$ \(sanitizedCommandLine)")
                    .font(.caption.monospaced())
                    .foregroundStyle(AntigravityTheme.inkLabel)
                    .lineSpacing(4)
                    .fixedSize(horizontal: false, vertical: true)
                    .multilineTextAlignment(.leading)
                    .frame(maxWidth: .infinity, alignment: .leading)

                if !tail.tailLines.isEmpty {
                    VStack(alignment: .leading, spacing: 2) {
                        if tail.hiddenAboveCount > 0 {
                            Text(
                                lang.t(
                                    "··· \(tail.hiddenAboveCount) lines above",
                                    "··· 上方还有 \(tail.hiddenAboveCount) 行"
                                )
                            )
                            .font(.caption.monospaced())
                            .foregroundStyle(AntigravityTheme.inkMuted)
                            .padding(.bottom, 2)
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

                HStack(spacing: 14) {
                    Button {
                        AntigravityHaptics.selection()
                        MarkdownClipboardHelper.copyText(command.commandLine)
                        didCopyCommand = true
                        Task { @MainActor in
                            try? await Task.sleep(nanoseconds: 1_400_000_000)
                            didCopyCommand = false
                        }
                    } label: {
                        HStack(spacing: 4) {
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
                            AntigravityHaptics.selection()
                            onOpenFullScreen()
                        } label: {
                            HStack(spacing: 4) {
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
            .padding(.horizontal, 11)
            .padding(.vertical, 9)
            .frame(maxWidth: .infinity, alignment: .leading)
            .background(AntigravityTheme.surfaceCodeBlock, in: RoundedRectangle(cornerRadius: 12, style: .continuous))
            .overlay(
                RoundedRectangle(cornerRadius: 12, style: .continuous)
                    .strokeBorder(AntigravityTheme.glassHairline, lineWidth: 1)
            )
            .padding(.leading, StepsRailMetrics.textLeadingFromGutter)
            .padding(.bottom, 8)
            .transition(.opacity.animation(.easeOut(duration: 0.15)))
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
                AntigravityHaptics.selection()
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

/// Read-only full-screen command detail sheet (`v2-ios-command-detail`, UE v3 Simple).
/// Opened from an expanded ran command's "Full screen" button: step sentence + duration subtitle,
/// full wrapped command well, scrollable output, and a single full-width tonal `Copy` action.
public struct CommandOutputFullScreenSheetView: View {
    public let commandLine: String
    public let output: String
    public let exitCode: Int?
    public let durationMs: Int?
    public let hostLabel: String?
    public let isRunning: Bool
    public let lang: AppLanguage
    public let stepSentence: String?
    public let onDismiss: () -> Void

    @State private var didCopy: Bool = false
    @State private var copyResetTask: Task<Void, Never>? = nil

    public init(
        commandLine: String,
        output: String,
        exitCode: Int? = nil,
        durationMs: Int? = nil,
        hostLabel: String? = nil,
        isRunning: Bool = false,
        lang: AppLanguage,
        stepSentence: String? = nil,
        onDismiss: @escaping () -> Void
    ) {
        self.commandLine = commandLine
        self.output = output
        self.exitCode = exitCode
        self.durationMs = durationMs
        self.hostLabel = hostLabel
        self.isRunning = isRunning
        self.lang = lang
        self.stepSentence = stepSentence
        self.onDismiss = onDismiss
    }

    private var lines: [String] {
        RunCommandPayload.splitOutputLines(output)
    }

    private var resolvedTitle: String {
        if let sentence = stepSentence?.trimmingCharacters(in: .whitespacesAndNewlines),
           !sentence.isEmpty {
            return sentence
        }
        return isRunning
            ? lang.t("Running command", "正在运行命令")
            : lang.t("Ran a command", "运行了命令")
    }

    private var resolvedSubtitle: String? {
        let durationLabel = RunCommandPayload.formatDuration(ms: durationMs)
        if isRunning {
            if let durationLabel {
                return lang.t("Running · \(durationLabel)", "运行中 · \(durationLabel)")
            }
            return lang.t("Running…", "运行中…")
        }
        if let durationLabel {
            if let code = exitCode, code != 0 {
                return lang.t("Finished in \(durationLabel) · exit \(code)", "用时 \(durationLabel) · 退出码 \(code)")
            }
            return lang.t("Finished in \(durationLabel)", "用时 \(durationLabel)")
        }
        if let code = exitCode, code != 0 {
            return lang.t("Exited with code \(code)", "退出码 \(code)")
        }
        return lang.t("Finished", "已完成")
    }

    public var body: some View {
        let allLines = lines

        VStack(alignment: .leading, spacing: 14) {
            // Header: step sentence (`17pt semibold`), subtitle (`Finished in <dur>`), + close `✕` glass button
            HStack(alignment: .top, spacing: PocketIonSpacing.s12) {
                VStack(alignment: .leading, spacing: 2) {
                    Text(resolvedTitle)
                        .font(.system(size: 17, weight: .semibold))
                        .foregroundStyle(AntigravityTheme.inkReading)
                        .lineSpacing(3)
                        .fixedSize(horizontal: false, vertical: true)
                        .accessibilityAddTraits(.isHeader)

                    if let subtitle = resolvedSubtitle {
                        Text(subtitle)
                            .font(.system(size: 13))
                            .monospacedDigit()
                            .foregroundStyle(AntigravityTheme.inkSecondary)
                            .lineLimit(1)
                    }
                }
                .frame(maxWidth: .infinity, alignment: .leading)

                PocketIonSheetNestedIconButton(
                    systemImage: "xmark",
                    diameter: 36,
                    iconSize: 14,
                    iconWeight: .bold,
                    accessibilityLabel: lang.t("Close", "关闭"),
                    accessibilityIdentifier: "btn-command-output-close",
                    action: onDismiss
                )
            }
            .padding(.horizontal, 18)
            .padding(.top, PocketIonSpacing.s14)

            // Scrollable command code well (wrapped, never truncated) + command output below
            ScrollView(.vertical, showsIndicators: true) {
                LazyVStack(alignment: .leading, spacing: 0) {
                    Text(commandLine)
                        .font(.system(size: 12, design: .monospaced))
                        .foregroundStyle(AntigravityTheme.inkReading)
                        .lineSpacing(4)
                        .lineLimit(nil)
                        .multilineTextAlignment(.leading)
                        .fixedSize(horizontal: false, vertical: true)
                        .textSelection(.enabled)
                        .padding(.horizontal, 12)
                        .padding(.vertical, 10)
                        .frame(maxWidth: .infinity, alignment: .leading)
                        .background(AntigravityTheme.surfaceCodeBlock)
                        .clipShape(RoundedRectangle(cornerRadius: 14, style: .continuous))
                        .padding(.bottom, 14)

                    if !allLines.isEmpty {
                        ForEach(allLines.indices, id: \.self) { idx in
                            let line = allLines[idx]
                            Text(line.isEmpty ? " " : line)
                                .font(.system(size: 11, design: .monospaced))
                                .foregroundStyle(AntigravityTheme.inkSecondary)
                                .lineSpacing(4)
                                .lineLimit(nil)
                                .multilineTextAlignment(.leading)
                                .fixedSize(horizontal: false, vertical: true)
                                .frame(maxWidth: .infinity, alignment: .leading)
                                .textSelection(.enabled)
                                .padding(.horizontal, 2)
                                .padding(.vertical, 1)
                                .id(idx)
                        }
                    }
                }
                .padding(.horizontal, 18)
                .padding(.vertical, PocketIonSpacing.s4)
            }
            .antigravitySoftVerticalScrollEdges()
            .frame(maxWidth: .infinity, maxHeight: .infinity)

            // Single full-width bottom tonal button: `Copy` (`复制`), 50pt height
            Button {
                AntigravityHaptics.selection()
                let textToCopy = output.isEmpty ? commandLine : "\(commandLine)\n\n\(output)"
                MarkdownClipboardHelper.copyText(textToCopy)
                didCopy = true
                copyResetTask?.cancel()
                copyResetTask = Task { @MainActor in
                    try? await Task.sleep(nanoseconds: 1_500_000_000)
                    guard !Task.isCancelled else { return }
                    didCopy = false
                }
            } label: {
                HStack(spacing: PocketIonSpacing.s6) {
                    if didCopy {
                        Image(systemName: "checkmark")
                            .font(.system(size: 14, weight: .semibold))
                    }
                    Text(didCopy ? lang.t("Copied", "已复制") : lang.t("Copy", "复制"))
                        .font(.system(size: 15, weight: .semibold))
                }
                .foregroundStyle(
                    didCopy
                        ? PocketIonAccentSlot.emerald.textColor
                        : AntigravityTheme.inkReading
                )
                .frame(maxWidth: .infinity)
                .frame(height: PocketIonMetrics.Button.largeHeight)
                .pocketIonGlassNestedSurface(.sheetNestedControl, in: Capsule())
                .contentShape(Capsule())
            }
            .buttonStyle(AntigravityTactileButtonStyle(pressedScale: 0.97, pressedOpacity: 0.86))
            .accessibilityLabel(didCopy ? lang.t("Copied", "已复制") : lang.t("Copy", "复制"))
            .accessibilityIdentifier("btn-command-output-copy")
            .padding(.horizontal, 18)
            .padding(.bottom, PocketIonSpacing.s16)
        }
        .antigravityLiquidGlassSheetSurface(isNativeSheet: true)
        .onDisappear {
            copyResetTask?.cancel()
            copyResetTask = nil
        }
        .accessibilityIdentifier("sheet-command-output-fullscreen")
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
    public let isPlanExpanded: Bool
    public let isTrailingItem: Bool
    public let isCascadeStreaming: Bool
    public let shouldAnimateLive: Bool
    public let workspacePath: String?
    public let turnStartedAt: Date?
    public let lang: AppLanguage
    public let onToggleExpanded: () -> Void
    public let onTogglePlanExpanded: () -> Void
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
            && lhs.isPlanExpanded == rhs.isPlanExpanded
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
        isPlanExpanded: Bool,
        isTrailingItem: Bool,
        isCascadeStreaming: Bool,
        shouldAnimateLive: Bool,
        workspacePath: String? = nil,
        turnStartedAt: Date? = nil,
        lang: AppLanguage,
        onToggleExpanded: @escaping () -> Void,
        onTogglePlanExpanded: @escaping () -> Void,
        onOpenPlanReview: (() -> Void)? = nil
    ) {
        self.groupId = groupId
        self.stepCount = stepCount
        self.hasActiveStep = hasActiveStep
        self.metadata = metadata
        self.currentStep = currentStep
        self.resolvedOutcome = resolvedOutcome ?? metadata.outcome
        self.isExpanded = isExpanded
        self.isPlanExpanded = isPlanExpanded
        self.isTrailingItem = isTrailingItem
        self.isCascadeStreaming = isCascadeStreaming
        self.shouldAnimateLive = shouldAnimateLive
        self.workspacePath = workspacePath
        self.turnStartedAt = turnStartedAt
        self.lang = lang
        self.onToggleExpanded = onToggleExpanded
        self.onTogglePlanExpanded = onTogglePlanExpanded
        self.onOpenPlanReview = onOpenPlanReview
    }

    private var isActivelyRunning: Bool {
        isTrailingItem && isCascadeStreaming
    }

    private var canExpandActions: Bool {
        stepCount > 0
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
        let plan = metadata.stepPlan.flatMap { $0.steps.isEmpty ? nil : $0 }
        VStack(alignment: .leading, spacing: 0) {
            if isActivelyRunning {
                if let plan {
                    StepPlanCardView(
                        plan: plan,
                        isLive: shouldAnimateLive || hasActiveStep,
                        groupId: groupId,
                        onOpenPlanReview: onOpenPlanReview
                    )
                    .padding(.top, ChatRowSpacingPolicy.lineTop)
                }
                if currentStep != nil || trimmedActiveFocus != nil || hasActiveStep {
                    runningCurrentStepRow(for: currentStep)
                }
            } else {
                // Finished / stopped / failed turn ("Worked for 1h 30m · 6 edits, 12 commands ›").
                workLine(hasPlan: plan != nil)

                if let plan, isExpanded || isPlanExpanded {
                    FinishedStepPlanView(plan: plan, groupId: groupId, onOpenPlanReview: onOpenPlanReview)
                        // The rail goes on under it; without one, the next message does.
                        .padding(.bottom, isExpanded ? StepsRailMetrics.planBottomSpacing : ChatRowSpacingPolicy.message)
                }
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
        if isExpanded && canExpandActions {
            return StepSentence(text: lang.t("Working…", "执行中…"))
        }
        guard let step else {
            return StepSentence(text: lang.t("Thinking…", "思考中…"))
        }
        return step.stepSentence(workspacePath: workspacePath, isChinese: isZh)
    }

    @ViewBuilder
    private func runningCurrentStepRow(for step: CascadeStep?) -> some View {
        let sentence = runningStepSentence(for: step)
        let rowChevron: StepsRailChevronDirection? = canExpandActions ? (isExpanded ? .down : .right) : nil
        let content = StepsLiveLineView(
            sentence: sentence,
            chevron: rowChevron,
            clockStartedAt: resolvedTurnStartedAt,
            clockFallbackSeconds: metadata.cachedWorkedDurationSeconds,
            shouldAnimateLive: shouldAnimateLive,
            lang: lang
        )

        if canExpandActions {
            Button {
                AntigravityHaptics.selection()
                triggerToggleExpanded()
            } label: {
                content
            }
            .buttonStyle(.plain)
            .accessibilityValue(openStateLabel(isExpanded))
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
    private func workLine(hasPlan: Bool) -> some View {
        let type = MarkdownTextStyle.cell.metrics(at: textSize)
        let isExpandable = canExpandActions || hasPlan
        let isOpen = isExpanded || (!canExpandActions && isPlanExpanded)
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
            .lineLimit(1)
            .truncationMode(.tail)

            if isExpandable {
                StepsRailChevronView(isOpen: isOpen, scale: type.scale)
            }
        }
        .stepsLineFrame(scale: type.scale)

        if isExpandable {
            Button {
                if canExpandActions {
                    triggerToggleExpanded()
                } else {
                    onTogglePlanExpanded()
                }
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

/// The plan as it opens with the work line of a finished turn: plain rows without a box, what is done steps back.
private struct FinishedStepPlanView: View {
    let plan: StepPlanPayload
    let groupId: String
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
                AntigravityHaptics.selection()
                onOpenPlanReview()
            } label: {
                rows
            }
            .buttonStyle(.plain)
            .accessibilityHint(lang.t("Opens plan review", "打开计划详情"))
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
            .font(.system(size: 7 * scale, weight: .bold))
            .foregroundStyle(color)
    }

    private func textColor(for status: StepPlanStatus) -> Color {
        switch status {
        case .done, .skipped: return AntigravityTheme.inkMuted
        case .inProgress, .pending: return AntigravityTheme.inkLabel
        case .failed: return PocketIonAccentSlot.coral.textColor
        }
    }

    private func statusLabel(for status: StepPlanStatus) -> String {
        switch status {
        case .done: return lang.t("Done", "已完成")
        case .inProgress, .pending: return lang.t("Not done", "未完成")
        case .skipped: return lang.t("Skipped", "已跳过")
        case .failed: return lang.t("Failed", "失败")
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
            AntigravityHaptics.selection()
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
    public let onOpenFullScreenCommand: ((RunCommandPayload, Bool) -> Void)?
    /// Called before the row opens or closes its own detail, so the list can keep the row where it is.
    public let onWillToggleInlineDetail: () -> Void

    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @Environment(\.openURL) private var openURL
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
        onOpenFullScreenCommand: ((RunCommandPayload, Bool) -> Void)? = nil,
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
                    { handler(cmd, isCmdRunning) }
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
                    AntigravityHaptics.selection()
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
                        .padding(.bottom, 8)
                        .transition(.opacity.animation(.easeOut(duration: 0.15)))
                }
            }
        } else if step.type == .readUrlContent || step.type == .browserSubagent {
            let rawUrl = step.plannerResponse?.response.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
            StepsRailRowContainer(mark: railMark, position: position, shouldAnimateLive: shouldAnimateLive) {
                Button {
                    if let url = URL(string: rawUrl), url.scheme == "http" || url.scheme == "https" {
                        openURL(url)
                    }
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
        } else if let thinking = step.plannerResponse?.thinking?.trimmingCharacters(in: .whitespacesAndNewlines),
                  !thinking.isEmpty {
            StepsRailRowContainer(mark: railMark, position: position, shouldAnimateLive: shouldAnimateLive) {
                Button {
                    AntigravityHaptics.selection()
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
                        .padding(.bottom, 8)
                        .transition(.opacity.animation(.easeOut(duration: 0.15)))
                }
            }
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
    public let showAssistantFooter: Bool
    public let isLatestAssistantReply: Bool
    public let onRequestRevert: (() -> Void)?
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
        showAssistantFooter: Bool = true,
        isLatestAssistantReply: Bool = true,
        onRequestRevert: (() -> Void)? = nil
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
        self.showAssistantFooter = showAssistantFooter
        self.isLatestAssistantReply = isLatestAssistantReply
        self.onRequestRevert = onRequestRevert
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

    public var body: some View {
        let base = stepBodyContent
        if parentInspectArtifact != nil {
            base
        } else {
            base
                .sheet(
                    isPresented: Binding(
                        get: { previewArtifactURI != nil },
                        set: { if !$0 { previewArtifactURI = nil } }
                    )
                ) {
                    if let uri = previewArtifactURI {
                        RemoteArtifactPreviewSheet(uri: uri, store: store)
                    }
                }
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
                in: store.activeSteps,
                ignoringStepIndices: ignoredOptimisticIndices
            )
        }()
        let effectiveWaitingReq = isActiveWaiting ? step.effectiveRequestedInteraction : nil
        return VStack(alignment: .leading, spacing: 8) {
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
                UserPromptContextBubbleView(
                    promptText: step.userInput,
                    contextChips: step.attachedMentions,
                    userInputItems: step.userInputItems,
                    attachedMedia: step.attachedMedia,
                    store: store,
                    isQueuedInOutbox: step.isQueuedInOutbox,
                    deliveryStrategy: step.deliveryStrategy,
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

                            if showAssistantFooter && isLatestAssistantReply && !stepIsActive && shouldAnimateLive {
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
                                    isAnimatedRelativeTime: shouldAnimateLive,
                                    onFork: { target in
                                        store.forkConversation(fromStep: step, target: target)
                                    }
                                )
                            }
                        }
                    }
                    if !store.isVerificationMode,
                       let refs = step.plannerResponse?.referencedFiles,
                       !refs.isEmpty {
                        ReferencedFilePillsRow(paths: refs) { tappedPath in
                            let lower = tappedPath.lowercased()
                            if lower.contains("plan") && lower.hasSuffix(".md") {
                                store.currentRoute = .planReview
                            } else if store.activeArtifacts.contains(where: { $0.artifactPath == tappedPath }) {
                                store.presentedSheet = .richArtifactViewer(artifactPath: tappedPath)
                            } else if ResolvedEmbedResource.isPreviewableArtifactPath(tappedPath) {
                                openArtifactPreview(tappedPath)
                            } else {
                                MarkdownClipboardHelper.copyText(MarkdownLinkFormatting.cleanDisplayPath(tappedPath))
                            }
                        }
                        .padding(.top, gapBelowProse)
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
                    .padding(.top, 13)
                    .padding(.bottom, 5)
                }

            case .codeAction:
                if let ca = step.codeAction {
                    let cleanPath = MarkdownLinkFormatting.cleanDisplayPath(ca.targetFileUri)
                    let dirSubtitle: String? = {
                        let parent = (cleanPath as NSString).deletingLastPathComponent
                        guard !parent.isEmpty && parent != "/" && parent != "." else { return nil }
                        let parts = parent.split(separator: "/").suffix(2)
                        return parts.isEmpty ? nil : parts.joined(separator: "/") + "/"
                    }()
                    Button {
                        AntigravityHaptics.selection()
                        let embedKind = MarkdownEmbedKind.detect(from: ca.targetFileUri)
                        if ca.isArtifactFile || [.image, .video, .audio, .pdf, .document].contains(embedKind) {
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
                                VStack(alignment: .leading, spacing: 2) {
                                    Text(
                                        ca.hasResolvedFilePath
                                            ? lang.t("Edited \(ca.fileName)", "已编辑 \(ca.fileName)")
                                            : lang.t("Edited file", "已编辑文件")
                                    )
                                    .font(.system(size: 14, weight: .semibold))
                                    .foregroundStyle(AntigravityTheme.inkReading)
                                    .lineLimit(1)
                                    if let dirSubtitle {
                                        Text(dirSubtitle)
                                            .font(.system(size: 12, design: .monospaced))
                                            .foregroundStyle(AntigravityTheme.inkSecondary)
                                            .lineLimit(1)
                                            .truncationMode(.middle)
                                    }
                                }
                                Spacer(minLength: PocketIonSpacing.s6)
                                if ca.additions > 0 || ca.deletions > 0 {
                                    HStack(spacing: 4) {
                                        if ca.additions > 0 {
                                            Text("+\(ca.additions)")
                                                .foregroundStyle(PocketIonAccentSlot.emerald.textColor)
                                        }
                                        if ca.deletions > 0 {
                                            Text("−\(ca.deletions)")
                                                .foregroundStyle(PocketIonAccentSlot.coral.textColor)
                                        }
                                    }
                                    .font(.system(size: 12.5, weight: .medium, design: .monospaced))
                                }
                                Image(systemName: "chevron.right")
                                    .font(.system(size: 12, weight: .semibold))
                                    .foregroundStyle(AntigravityTheme.inkMuted)
                            }
                            .padding(.leading, PocketIonSpacing.rowLeadingInset)
                            .padding(.trailing, PocketIonSpacing.s14)
                            .padding(.vertical, PocketIonSpacing.s10)
                            .frame(minHeight: PocketIonSpacing.streamCardMinHeight)
                            .contentShape(Rectangle())
                        }
                    }
                    .buttonStyle(AntigravityTactileButtonStyle(pressedScale: 0.99, pressedOpacity: 0.94))
                }

            case .viewFile, .listDirectory, .viewContentChunk:
                if let vf = step.viewFile, !step.isWaitingForUser {
                    Button {
                        if step.type != .listDirectory {
                            let embedKind = MarkdownEmbedKind.detect(from: vf.fileUri)
                            if [.htmlWidget, .svg, .image, .video, .audio, .pdf, .document].contains(embedKind) {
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
                if let sc = step.search, !step.isWaitingForUser {
                    PocketIonGroupedCard {
                        PocketIonListRow(
                            leading: .bareSymbol(systemName: "magnifyingglass", color: AntigravityTheme.inkSecondary, size: 15),
                            title: sc.query,
                            minHeight: PocketIonSpacing.streamCardMinHeight,
                            trailingInset: PocketIonSpacing.rowTrailingInset
                        )
                    }
                }

            case .subagentInvocation:
                if let sub = step.subagent {
                    SubagentStepCardView(subagent: sub, onStop: {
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

            case .mcpToolCall:
                if let mcp = step.mcpToolCall {
                    McpToolStepCardView(mcp: mcp)
                }

            case .generateImage:
                if let prose = step.plannerResponse?.response, !prose.isEmpty {
                    AntigravityMarkdownView(markdown: prose, variant: .assistant, store: store)
                }

            case .readUrlContent, .browserSubagent:
                let title = step.type == .browserSubagent
                    ? lang.t("Browser subagent", "浏览器子代理")
                    : lang.t("Read web page", "读取网页")
                let urlSubtitle = step.plannerResponse?.response.trimmingCharacters(in: .whitespacesAndNewlines)
                PocketIonGroupedCard {
                    PocketIonListRow(
                        leading: .badge(
                            systemName: step.type == .browserSubagent ? "safari.fill" : "globe",
                            slot: .emerald
                        ),
                        title: title,
                        subtitle: urlSubtitle?.isEmpty == false ? urlSubtitle : nil,
                        subtitleIsMonospaced: step.type == .readUrlContent,
                        showsChevron: false,
                        minHeight: PocketIonSpacing.streamCardMinHeight,
                        trailingInset: PocketIonSpacing.rowTrailingInset
                    ) {
                        Image(systemName: "arrow.up.right")
                            .font(.system(size: 12, weight: .semibold))
                            .foregroundStyle(AntigravityTheme.inkSecondary)
                    }
                }

            case .errorMessage:
                ErrorMessageStepCardView(step: step, store: store)

            case .generic:
                if !step.isWaitingForUser,
                   let summary = step.displayToolSummary,
                   !summary.isEmpty {
                    HStack(spacing: 8) {
                        Image(systemName: "wrench.and.screwdriver")
                            .font(.system(size: 12))
                            .foregroundStyle(AntigravityTheme.inkSecondary)
                        Text(summary)
                            .font(.system(size: 13))
                            .foregroundStyle(AntigravityTheme.inkReading)
                            .lineLimit(2)
                        Spacer()
                    }
                    .padding(10)
                    .background(AntigravityTheme.surfaceCard)
                    .clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous))
                }

            default:
                if step.isErrorMessageStep {
                    ErrorMessageStepCardView(step: step, store: store)
                } else if step.isGenericToolStep || step.isUnrecognizedForwardStep {
                    if !step.isWaitingForUser,
                       let summary = step.displayToolSummary,
                       !summary.isEmpty {
                        HStack(spacing: 8) {
                            Image(systemName: "wrench.and.screwdriver")
                                .font(.system(size: 12))
                                .foregroundStyle(AntigravityTheme.inkSecondary)
                            Text(summary)
                                .font(.system(size: 13))
                                .foregroundStyle(AntigravityTheme.inkReading)
                                .lineLimit(2)
                            Spacer()
                        }
                        .padding(10)
                        .background(AntigravityTheme.surfaceCard)
                        .clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous))
                    }
                } else if let prose = step.plannerResponse?.response, !prose.isEmpty {
                    VStack(alignment: .leading, spacing: 10) {
                        AntigravityMarkdownView(markdown: prose, variant: .assistant, store: store)
                            .accessibilityElement(children: .contain)
                            .accessibilityIdentifier("step-prose-\(step.stepIndex)")

                        let referencedAutomations = InChatAutomationMatcher.matchedAutomations(
                            in: prose,
                            from: store.automations
                        )
                        if !referencedAutomations.isEmpty {
                            ForEach(referencedAutomations) { automation in
                                InChatAutomationCardView(
                                    item: automation,
                                    store: store,
                                    lang: store.appearancePreferences.language
                                )
                            }
                        }
                    }
                }
            }

            // Render interactive approval inline in static ESDD verification mode;
            // UE v3 Simple: in live mode, the bottom docked approval/question panel is the sole waiting signal —
            // never draw a duplicate "Waiting for your approval below" divider inside the transcript.
            // Resolved asks render as quiet grey process lines ("You allowed … · 2m ago").
            if let waitingReq = effectiveWaitingReq {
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
        lang.t(
            "Antigravity Desktop encountered an error while processing this turn.",
            "Antigravity 桌面端在处理本轮请求时遇到错误。"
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
        VStack(alignment: .leading, spacing: 6) {
            Button {
                withAnimation(.easeInOut(duration: 0.18)) {
                    isCompactExpanded.toggle()
                }
            } label: {
                HStack(spacing: 6) {
                    Image(systemName: "exclamationmark.circle")
                        .font(.system(size: 12.5, weight: .medium))
                        .foregroundStyle(AntigravityTheme.inkSecondary)
                    Text(collapsedSummaryLine)
                        .font(.system(size: 13, weight: .regular))
                        .foregroundStyle(AntigravityTheme.inkSecondary)
                        .lineLimit(1)
                        .truncationMode(.tail)
                    Image(systemName: isCompactExpanded ? "chevron.down" : "chevron.right")
                        .font(.system(size: 10, weight: .semibold))
                        .foregroundStyle(AntigravityTheme.inkSecondary)
                    Spacer(minLength: 0)
                }
                .frame(minHeight: 26)
                .contentShape(Rectangle())
            }
            .buttonStyle(.plain)
            .accessibilityIdentifier("row-step-error-collapsed-\(step.stepIndex)")

            if isCompactExpanded {
                VStack(alignment: .leading, spacing: 8) {
                    if let message = primaryMessage {
                        AntigravityMarkdownView(markdown: message, variant: .thought, store: store)
                    } else {
                        Text(fallbackErrorText)
                            .font(.system(size: 13))
                            .foregroundStyle(AntigravityTheme.inkSecondary)
                            .fixedSize(horizontal: false, vertical: true)
                    }

                    if let reason = shortReason {
                        Text(reason)
                            .font(.system(size: 12.5))
                            .foregroundStyle(AntigravityTheme.inkSecondary)
                            .fixedSize(horizontal: false, vertical: true)
                    }

                    detailDisclosureBlock

                    HStack(spacing: 8) {
                        copyDebugInfoButton
                        Spacer(minLength: 4)
                    }
                }
                .padding(10)
                .frame(maxWidth: .infinity, alignment: .leading)
                .background(AntigravityTheme.surfaceCard)
                .overlay(
                    RoundedRectangle(cornerRadius: 12, style: .continuous)
                        .stroke(AntigravityTheme.glassHairline, lineWidth: 1)
                )
                .clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous))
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
                    withAnimation(.easeInOut(duration: 0.18)) {
                        isDetailExpanded.toggle()
                    }
                } label: {
                    Text(coralStoppedErrorLine)
                        .font(.system(size: 13, weight: .regular))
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
                        AntigravityHaptics.selection()
                        store.retryErrorTurn(forErrorStepIndex: step.stepIndex)
                    } label: {
                        Text(lang.t("Retry", "重试"))
                            .font(.system(size: 13, weight: .bold))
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
                            .font(.system(size: 12))
                            .foregroundStyle(AntigravityTheme.inkSecondary)
                            .fixedSize(horizontal: false, vertical: true)
                    }

                    if let errId = errorIdLabel {
                        Text("Error ID: \(errId)")
                            .font(.system(size: 11, design: .monospaced))
                            .foregroundStyle(AntigravityTheme.inkMuted)
                            .textSelection(.enabled)
                    }

                    if let detail = detailText {
                        ScrollView(.vertical, showsIndicators: true) {
                            Text(detail)
                                .font(.system(size: 11.5, design: .monospaced))
                                .foregroundStyle(AntigravityTheme.inkSecondary)
                                .textSelection(.enabled)
                                .frame(maxWidth: .infinity, alignment: .leading)
                                .padding(PocketIonSpacing.s8)
                        }
                        .frame(maxHeight: 200)
                        .background(
                            AntigravityTheme.surfaceCodeBlock,
                            in: RoundedRectangle(cornerRadius: 10, style: .continuous)
                        )
                        .overlay(
                            RoundedRectangle(cornerRadius: 10, style: .continuous)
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
        .padding(.vertical, 2)
        .frame(maxWidth: .infinity, alignment: .leading)
        .accessibilityElement(children: .contain)
        .accessibilityIdentifier("step-error-\(step.stepIndex)")
    }

    @ViewBuilder
    private var detailDisclosureBlock: some View {
        if let detail = detailText {
            Button {
                withAnimation(.easeInOut(duration: 0.16)) {
                    isDetailExpanded.toggle()
                }
            } label: {
                HStack(spacing: 4) {
                    Text(isDetailExpanded
                         ? lang.t("Hide details", "收起详情")
                         : lang.t("Show details", "查看详情"))
                        .font(.system(size: 12, weight: .medium))
                    Image(systemName: isDetailExpanded ? "chevron.up" : "chevron.down")
                        .font(.system(size: 10, weight: .semibold))
                }
                .foregroundStyle(AntigravityTheme.inkSecondary)
            }
            .buttonStyle(.plain)

            if isDetailExpanded {
                ScrollView(.vertical, showsIndicators: true) {
                    Text(detail)
                        .font(.system(size: 11.5, design: .monospaced))
                        .foregroundStyle(AntigravityTheme.inkSecondary)
                        .textSelection(.enabled)
                        .frame(maxWidth: .infinity, alignment: .leading)
                        .padding(8)
                }
                .frame(maxHeight: 200)
                .background(AntigravityTheme.surfaceCodeBlock, in: RoundedRectangle(cornerRadius: 8, style: .continuous))
            }
        }
    }

    private var copyDebugInfoButton: some View {
        Button {
            copyDebugInfo()
        } label: {
            HStack(spacing: 4) {
                Image(systemName: didCopyDebugInfo ? "checkmark" : "doc.on.doc")
                    .font(.system(size: 10.5, weight: .semibold))
                Text(didCopyDebugInfo
                     ? lang.t("Copied", "已复制")
                     : lang.t("Copy debug info", "复制调试信息"))
                    .font(.system(size: 11.5, weight: .medium))
            }
            .foregroundStyle(AntigravityTheme.inkSecondary)
            .padding(.horizontal, 9)
            .padding(.vertical, 5)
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
