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
    let fontSize: CGFloat
    let lang: AppLanguage

    var body: some View {
        let shouldTick = isAnimated && Date().timeIntervalSince(date) < 3600
        if shouldTick {
            TimelineView(.periodic(from: .now, by: 60.0)) { context in
                if let label = ChatRelativeTimeFormatter.format(date: date, now: context.date, language: lang) {
                    Text(label)
                        .font(.system(size: fontSize, weight: .regular))
                        .foregroundStyle(AntigravityTheme.inkMuted)
                }
            }
        } else if let label = ChatRelativeTimeFormatter.format(date: date, language: lang) {
            Text(label)
                .font(.system(size: fontSize, weight: .regular))
                .foregroundStyle(AntigravityTheme.inkMuted)
        }
    }
}

/// Previous user prompt bubble with context chips `[@transfers.go]` `[Skill · go-testing]`
/// and Antigravity Remote Control–aligned metadata/action footer (`just now  ⧉  ↩`).
public struct UserPromptContextBubbleView: View {
    public let promptText: String?
    public let contextChips: [String]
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
    @State private var didCopyPrompt: Bool = false
    @State private var isConfirmingRevert: Bool = false
    @State private var imagePreviewPresentation: ImagePreviewPresentation? = nil
    @State private var attachedArtifactURI: String? = nil

    public init(
        promptText: String? = nil,
        contextChips: [String] = ["@transfers.go", "Skill · go-testing"],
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

    private var copyablePromptText: String {
        let raw = promptText?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
        guard !raw.isEmpty else { return "" }
        let parsed = UserPromptCapsuleParser.parse(promptText: raw, attachedMentions: contextChips)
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

    public var body: some View {
        let base = bubbleContent
            .onChange(of: stepIndex) { _, _ in
                if didCopyPrompt { didCopyPrompt = false }
                if isConfirmingRevert { isConfirmingRevert = false }
            }
        if onRequestRevert != nil && parentOpenImagePreview != nil && parentInspectArtifact != nil {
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
                                restoredDraftText: promptText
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
        let imageMedia = attachedMedia.filter(\.isImage)
        let nonImageMedia = attachedMedia.filter { !$0.isImage && $0.uri?.isEmpty == false }
        let handledMediaLabelsLower = Set((imageMedia + nonImageMedia).map { $0.label.lowercased() })
        let rawRemainingContextChips = contextChips.filter { !handledMediaLabelsLower.contains($0.lowercased()) }
        let parsedPrompt = UserPromptCapsuleParser.parse(
            promptText: promptText,
            attachedMentions: rawRemainingContextChips
        )
        let hasTextBubbleBody = !(promptText?.isEmpty ?? true)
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

                if hasTextBubbleBody {
                    VStack(alignment: .leading, spacing: 7) {
                        if let promptText, !promptText.isEmpty {
                            if parsedPrompt.hasInlineCapsules {
                                UserPromptInlineTextView(parsed: parsedPrompt)
                            } else {
                                AntigravityMarkdownView(markdown: promptText, variant: .userBubble, store: store)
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
                        }
                    }
                    .padding(.horizontal, PocketIonSpacing.s14)
                    .padding(.vertical, PocketIonSpacing.s10)
                    .background(AntigravityTheme.surfaceBubble, in: bubbleShape)
                    .opacity((isFailedSend || isQueuedInOutbox) ? 0.70 : 1.0)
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

    var body: some View {
        VStack(alignment: .leading, spacing: PocketIonSpacing.s6) {
            // Board 078 32×32 circular toolbar buttons (`gap: 4pt`)
            HStack(spacing: PocketIonSpacing.s4) {
                Button {
                    MarkdownClipboardHelper.copyText(proseText)
                    didCopy = true
                    Task { @MainActor in
                        try? await Task.sleep(nanoseconds: 1_500_000_000)
                        didCopy = false
                    }
                } label: {
                    Image(systemName: didCopy ? "checkmark" : "doc.on.doc")
                        .font(.system(size: 15, weight: .regular))
                        .foregroundStyle(didCopy ? PocketIonAccentSlot.emerald.textColor : AntigravityTheme.inkSecondary)
                        .frame(width: 32, height: 32)
                        .background(Circle().fill(didCopy ? AntigravityTheme.surfaceWell : Color.clear))
                        .contentShape(Circle())
                }
                .buttonStyle(.plain)
                .accessibilityLabel(didCopy ? lang.t("Copied", "已复制") : lang.t("Copy response", "复制回复"))
                .accessibilityIdentifier("btn-assistant-copy-\(stepIndex)")

                if !forkTargets.isEmpty {
                    if isForking {
                        PocketIonRingSpinner(size: 13, tint: AntigravityTheme.inkSecondary, respectsShowDelay: false)
                            .frame(width: 32, height: 32)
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
                            Image(systemName: "arrow.triangle.branch")
                                .font(.system(size: 15, weight: .regular))
                                .foregroundStyle(AntigravityTheme.inkSecondary)
                                .frame(width: 32, height: 32)
                                .contentShape(Circle())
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
                    Image(systemName: isSelected ? "hand.thumbsup.fill" : "hand.thumbsup")
                        .font(.system(size: 15, weight: .regular))
                        .foregroundStyle(thumbForeground(for: .positive))
                        .frame(width: 32, height: 32)
                        .background(Circle().fill(isSelected ? AntigravityTheme.surfaceWell : Color.clear))
                        .contentShape(Circle())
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
                    Image(systemName: isSelected ? "hand.thumbsdown.fill" : "hand.thumbsdown")
                        .font(.system(size: 15, weight: .regular))
                        .foregroundStyle(thumbForeground(for: .negative))
                        .frame(width: 32, height: 32)
                        .background(Circle().fill(isSelected ? AntigravityTheme.surfaceWell : Color.clear))
                        .contentShape(Circle())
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
                        fontSize: 12,
                        lang: lang
                    )
                    .padding(.leading, 4)
                }

                Spacer(minLength: 0)
            }
            .padding(.leading, -6)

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
        .padding(.top, 2)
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
                    minHeight: 56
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
    @State private var pulsePhase: Bool = false

    var body: some View {
        let dotSize: CGFloat = 3.2
        let spacing: CGFloat = 2.6
        let animate = isAnimated && !reduceMotion
        VStack(spacing: spacing) {
            HStack(spacing: spacing) {
                Circle()
                    .fill(tint.opacity(animate && pulsePhase ? 0.35 : 0.95))
                    .frame(width: dotSize, height: dotSize)
                Circle()
                    .fill(tint.opacity(animate && !pulsePhase ? 0.35 : 0.95))
                    .frame(width: dotSize, height: dotSize)
            }
            HStack(spacing: spacing) {
                Circle()
                    .fill(tint.opacity(animate && !pulsePhase ? 0.35 : 0.95))
                    .frame(width: dotSize, height: dotSize)
                Circle()
                    .fill(tint.opacity(animate && pulsePhase ? 0.35 : 0.95))
                    .frame(width: dotSize, height: dotSize)
            }
        }
        .onAppear {
            guard animate else { return }
            withAnimation(.easeInOut(duration: 0.75).repeatForever(autoreverses: true)) {
                pulsePhase = true
            }
        }
        .onChange(of: animate) { _, newValue in
            if newValue {
                withAnimation(.easeInOut(duration: 0.75).repeatForever(autoreverses: true)) {
                    pulsePhase = true
                }
            } else {
                pulsePhase = false
            }
        }
        .accessibilityHidden(true)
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
                        .font(.system(size: 13, weight: .regular))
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

private enum EvidenceCardMetrics {
    static let stepIndent: CGFloat = 16
    static let trailingInset: CGFloat = 2
    static let rowMinHeight: CGFloat = 28
    static let summaryMinHeight: CGFloat = 44
    static let processTopSpacing: CGFloat = 6
    static let processBottomSpacing: CGFloat = 10
    static let expandSpring: Animation = .spring(response: 0.32, dampingFraction: 0.90)
}

/// Renders a single-sentence process step (`Ran …`, `Read …`, `Edited …`, etc.) using Dynamic Type
/// `.footnote` in `inkSecondary`, switching the trailing command fallback to monospaced when present.
private func stepSentenceText(_ sentence: StepSentence, lang: AppLanguage) -> Text {
    if let monoCommand = sentence.monoCommandFallback, !monoCommand.isEmpty {
        return Text(String(sentence.text.dropLast(monoCommand.count)))
            .font(.footnote)
            .foregroundStyle(AntigravityTheme.inkSecondary)
            + Text(monoCommand)
                .font(.footnote.monospaced())
                .foregroundStyle(AntigravityTheme.inkSecondary)
    }
    return Text(sentence.text)
        .font(.footnote)
        .foregroundStyle(AntigravityTheme.inkSecondary)
}

/// Leaf view that owns the single host-anchored live turn clock (`now - startedAt`) on the active
/// turn's live running line (`v2-ds-turn-states` / `v2_process.live`). Isolated inside `TimelineView`
/// so 1 Hz ticks never re-diff parent chat cells. The spinner is the only motion — zero shimmer.
internal struct LiveTurnClockSentenceView: View {
    let sentence: String
    let startedAt: Date?
    let fallbackDurationSeconds: Int?
    let shouldAnimateLive: Bool

    private func formattedLine(clockLabel: String?) -> some View {
        let base = Text(sentence)
            .font(.footnote.weight(.medium))
            .foregroundStyle(AntigravityTheme.inkSecondary)

        let combined: Text = {
            guard let clockLabel, !clockLabel.isEmpty else {
                return base
            }
            return base + Text("  \(clockLabel)")
                .font(.footnote.monospacedDigit())
                .foregroundStyle(AntigravityTheme.inkMuted)
        }()

        return combined
            .lineLimit(2)
            .multilineTextAlignment(.leading)
            .fixedSize(horizontal: false, vertical: true)
    }

    var body: some View {
        if let startedAt, startedAt.timeIntervalSince1970 > 1_000_000_000 {
            if shouldAnimateLive {
                TimelineView(.periodic(from: .now, by: 1.0)) { context in
                    let elapsed = max(1, Int(context.date.timeIntervalSince(startedAt)))
                    formattedLine(
                        clockLabel: CascadeEvidenceGroupMetadata.formatWorkedDurationSeconds(elapsed)
                    )
                }
            } else {
                let elapsed = fallbackDurationSeconds ?? max(1, Int(Date().timeIntervalSince(startedAt)))
                formattedLine(
                    clockLabel: CascadeEvidenceGroupMetadata.formatWorkedDurationSeconds(elapsed)
                )
            }
        } else if let fallbackDurationSeconds, fallbackDurationSeconds > 0 {
            formattedLine(
                clockLabel: CascadeEvidenceGroupMetadata.formatWorkedDurationSeconds(fallbackDurationSeconds)
            )
        } else {
            formattedLine(clockLabel: nil)
        }
    }
}

/// Shared expandable command row implementing `v2-ds-process-weight` & `v2-ds-turn-expanded`.
private struct ExecutedCommandExpandableView: View {
    let showsStepError: Bool
    let command: RunCommandPayload
    let sentence: StepSentence
    let isRunning: Bool
    let shouldAnimateLive: Bool
    let isExpanded: Bool
    let isInsideEvidenceCard: Bool
    let workspacePath: String?
    let lang: AppLanguage
    let onToggleExpanded: () -> Void
    let onOpenFullScreen: (() -> Void)?

    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @State private var didCopyCommand: Bool = false

    private var expandAnimation: Animation {
        reduceMotion
            ? .easeOut(duration: PocketIonMotionSpec.expandReduceMotionFadeDuration)
            : EvidenceCardMetrics.expandSpring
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

    private var rowLeadingInset: CGFloat {
        isInsideEvidenceCard ? EvidenceCardMetrics.stepIndent : 0
    }

    private var headerSentenceText: Text {
        var combined = stepSentenceText(sentence, lang: lang)
        if command.isFailedExit, let code = command.exitCode {
            combined = combined
                + Text(" · ")
                    .font(.footnote)
                    .foregroundStyle(AntigravityTheme.inkMuted)
                + Text(lang.t("Exited with code \(code)", "退出码 \(code)"))
                    .font(.footnote)
                    .foregroundStyle(AntigravityTheme.inkMuted)
        }
        return combined
    }

    // Give the ring and chevron the same first line box as the command, even at larger text sizes.
    private func commandLineSlot<Content: View>(@ViewBuilder content: () -> Content) -> some View {
        Text("M")
            .font(.footnote)
            .lineLimit(1)
            .fixedSize()
            .hidden()
            .frame(width: 16)
            .overlay { content() }
    }

    var body: some View {
        let tail = outputTail
        VStack(alignment: .leading, spacing: 0) {
            // Entire sentence row acts as the expand/collapse toggle
            Button {
                AntigravityHaptics.selection()
                withAnimation(expandAnimation) {
                    onToggleExpanded()
                }
            } label: {
                HStack(alignment: .top, spacing: PocketIonSpacing.s6) {
                    if showsStepError {
                        commandLineSlot {
                            Image(systemName: "exclamationmark.circle.fill")
                                .font(.system(size: 12))
                                .foregroundStyle(PocketIonAccentSlot.coral.textColor)
                                .accessibilityLabel(lang.t("Step error", "步骤出错"))
                        }
                    } else if isRunning && shouldAnimateLive && command.exitCode == nil {
                        commandLineSlot {
                            PocketIonRingSpinner(
                                size: 12,
                                tint: AntigravityTheme.inkSecondary,
                                respectsShowDelay: false
                            )
                        }
                    }

                    headerSentenceText
                        .lineLimit(2)
                        .multilineTextAlignment(.leading)
                        .fixedSize(horizontal: false, vertical: true)

                    Spacer(minLength: PocketIonSpacing.s6)

                    commandLineSlot {
                        Image(systemName: "chevron.right")
                            .font(.system(size: 11, weight: .medium))
                            .foregroundStyle(AntigravityTheme.inkMuted)
                            .rotationEffect(.degrees(isExpanded ? 90 : 0))
                            .animation(expandAnimation, value: isExpanded)
                    }
                }
                .padding(.leading, rowLeadingInset)
                .padding(.trailing, EvidenceCardMetrics.trailingInset)
                .padding(.vertical, 4)
                .frame(minHeight: EvidenceCardMetrics.rowMinHeight)
                .contentShape(Rectangle())
            }
            .buttonStyle(.plain)

            if isExpanded {
                VStack(alignment: .leading, spacing: 6) {
                    Text(sanitizedCommandLine)
                        .font(.caption.monospaced())
                        .foregroundStyle(AntigravityTheme.inkSecondary)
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
                                .font(.caption2.monospaced())
                                .foregroundStyle(AntigravityTheme.inkMuted)
                                .padding(.bottom, 2)
                            }
                            ForEach(tail.tailLines.indices, id: \.self) { idx in
                                let line = tail.tailLines[idx]
                                Text(line.isEmpty ? " " : line)
                                    .font(.caption2.monospaced())
                                    .foregroundStyle(AntigravityTheme.inkMuted)
                                    .lineLimit(1)
                                    .truncationMode(.tail)
                            }
                        }
                        .padding(.horizontal, 10)
                        .padding(.vertical, 8)
                        .frame(maxWidth: .infinity, alignment: .leading)
                        .background(AntigravityTheme.surfaceCodeBlock)
                        .clipShape(RoundedRectangle(cornerRadius: 10, style: .continuous))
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
                                    .font(.caption2)
                                Text(didCopyCommand ? lang.t("Copied", "已复制") : lang.t("Copy", "复制"))
                                    .font(.caption)
                            }
                            .foregroundStyle(
                                didCopyCommand
                                    ? PocketIonAccentSlot.emerald.textColor
                                    : AntigravityTheme.inkMuted
                            )
                        }
                        .buttonStyle(.plain)

                        if let onOpenFullScreen {
                            Text("·")
                                .font(.caption)
                                .foregroundStyle(AntigravityTheme.inkMuted)
                                .accessibilityHidden(true)

                            Button {
                                AntigravityHaptics.selection()
                                onOpenFullScreen()
                            } label: {
                                HStack(spacing: 4) {
                                    Image(systemName: "arrow.up.left.and.arrow.down.right")
                                        .font(.caption2)
                                    Text(lang.t("Full screen", "全屏"))
                                        .font(.caption)
                                }
                                .foregroundStyle(AntigravityTheme.inkMuted)
                            }
                            .buttonStyle(.plain)
                        }

                        Spacer(minLength: 0)
                    }
                    .padding(.top, 2)
                }
                .padding(.leading, rowLeadingInset)
                .padding(.trailing, EvidenceCardMetrics.trailingInset)
                .padding(.bottom, 8)
                .transition(.opacity.animation(.easeOut(duration: 0.15)))
            }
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
    @Environment(\.accessibilityReduceMotion) private var reduceMotion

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

    private var earlierStepCount: Int {
        guard currentStep != nil else { return 0 }
        return max(0, stepCount - 1)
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

    private var chevronAnimation: Animation {
        reduceMotion
            ? .easeOut(duration: PocketIonMotionSpec.expandReduceMotionFadeDuration)
            : EvidenceCardMetrics.expandSpring
    }

    private func summaryLineText(plan: StepPlanPayload?) -> Text {
        var combined = Text(summaryTitle)
            .font(.footnote.weight(.medium))
            .foregroundStyle(AntigravityTheme.inkSecondary)

        if let plan {
            combined = combined + Text(
                lang.t(
                    " · Plan \(plan.completedCount)/\(plan.totalCount)",
                    " · 计划 \(plan.completedCount)/\(plan.totalCount)"
                )
            )
            .font(.footnote.monospacedDigit())
            .foregroundStyle(AntigravityTheme.inkMuted)
        }

        return combined
    }

    public var body: some View {
        let plan = metadata.stepPlan.flatMap { $0.steps.isEmpty ? nil : $0 }
        VStack(alignment: .leading, spacing: 6) {
            if isActivelyRunning {
                if let plan {
                    StepPlanCardView(
                        plan: plan,
                        isLive: shouldAnimateLive || hasActiveStep,
                        groupId: groupId,
                        onOpenPlanReview: onOpenPlanReview
                    )
                }
                if currentStep != nil || trimmedActiveFocus != nil || hasActiveStep {
                    runningCurrentStepRow(for: currentStep)
                        .transition(.opacity)
                }
            } else {
                // Finished / stopped / failed turn: one quiet grey summary line (no card, no glyph,
                // no step/file counts; plan progress folded inline as "· Plan N/M ›").
                completedSummaryButton(plan: plan)
                    .transition(.opacity)

                if let plan, isExpanded || isPlanExpanded {
                    StepPlanCardView(
                        plan: plan,
                        isLive: false,
                        groupId: groupId,
                        onOpenPlanReview: onOpenPlanReview
                    )
                }
            }
        }
        .animation(reduceMotion ? nil : .easeInOut(duration: 0.2), value: isActivelyRunning)
        .padding(.top, EvidenceCardMetrics.processTopSpacing)
        .padding(.bottom, isExpanded ? 0 : EvidenceCardMetrics.processBottomSpacing)
    }

    private func runningStepSentence(for step: CascadeStep?) -> String {
        let isZh = (lang == .zhHans)
        if let cleanFocus = trimmedActiveFocus.map({
            StepDisplayPathFormatter.sanitizeDisplayText($0, workspacePath: workspacePath, isChinese: isZh)
        }), !cleanFocus.isEmpty {
            return cleanFocus
        }
        guard let step else {
            return lang.t("Thinking…", "思考中…")
        }
        return step.stepSentence(workspacePath: workspacePath, isChinese: isZh).text
    }

    @ViewBuilder
    private func runningCurrentStepRow(for step: CascadeStep?) -> some View {
        let sentence = isExpanded && trimmedActiveFocus == nil
            ? lang.t("Working…", "执行中…")
            : runningStepSentence(for: step)
        let rowContent = HStack(alignment: .center, spacing: 8) {
            Group {
                if shouldAnimateLive {
                    PocketIonRingSpinner(
                        size: 12,
                        tint: AntigravityTheme.inkSecondary,
                        respectsShowDelay: false
                    )
                } else {
                    Circle()
                        .strokeBorder(AntigravityTheme.inkSecondary, lineWidth: 1.5)
                        .frame(width: 12, height: 12)
                }
            }
            .frame(width: 12, height: 12, alignment: .center)

            LiveTurnClockSentenceView(
                sentence: sentence,
                startedAt: resolvedTurnStartedAt,
                fallbackDurationSeconds: metadata.cachedWorkedDurationSeconds,
                shouldAnimateLive: shouldAnimateLive
            )

            Spacer(minLength: 0)
        }
        .padding(.trailing, EvidenceCardMetrics.trailingInset)
        .padding(.vertical, 3)
        .frame(minHeight: EvidenceCardMetrics.rowMinHeight)
        .contentShape(Rectangle())

        if canExpandActions {
            Button(action: triggerToggleExpanded) {
                HStack {
                    rowContent
                    Image(systemName: isExpanded ? "chevron.down" : "chevron.right").font(.caption)
                }
            }
            .buttonStyle(.plain)
            .accessibilityIdentifier("row-worked-for-\(groupId)")
        } else {
            rowContent
                .accessibilityIdentifier("row-running-step-\(groupId)")
        }
    }

    private var summaryTitle: String {
        let duration = CascadeEvidenceGroupMetadata.formatWorkedDurationSeconds(baseDurationSeconds)
        switch resolvedOutcome {
        case .completed:
            return lang.t("Worked for \(duration)", "已执行 \(duration)")
        case .stopped:
            return lang.t("Stopped after \(duration)", "已停止 · 用时 \(duration)")
        case .failed:
            return lang.t("Failed after \(duration)", "运行失败 · 用时 \(duration)")
        }
    }

    @ViewBuilder
    private func completedSummaryButton(plan: StepPlanPayload?) -> some View {
        let isExpandable = canExpandActions || plan != nil
        let isDisclosed = isExpanded || (!canExpandActions && isPlanExpanded)
        let labelView = HStack(spacing: 6) {
            summaryLineText(plan: plan)
                .lineLimit(1)
                .truncationMode(.tail)

            if isExpandable {
                Image(systemName: "chevron.right")
                    .font(.system(size: 12, weight: .medium))
                    .foregroundStyle(AntigravityTheme.inkMuted)
                    .rotationEffect(.degrees(isDisclosed ? 90 : 0))
                    .animation(chevronAnimation, value: isDisclosed)
            }

            Spacer(minLength: 0)
        }
        .padding(.trailing, EvidenceCardMetrics.trailingInset)
        .frame(minHeight: EvidenceCardMetrics.summaryMinHeight)
        .contentShape(Rectangle())

        if isExpandable {
            Button {
                if canExpandActions {
                    triggerToggleExpanded()
                } else {
                    onTogglePlanExpanded()
                }
            } label: {
                labelView
            }
            .buttonStyle(.plain)
            .accessibilityIdentifier("row-worked-for-\(groupId)")
        } else {
            labelView
                .accessibilityIdentifier("row-worked-for-\(groupId)")
        }
    }
}

/// Reveal the preceding slice above the current steps.
public struct CascadeEvidenceShowMoreRowView: View, Equatable {
    public let groupId: String
    public let remainingCount: Int
    public let lang: AppLanguage
    public let onShowMore: () -> Void
    @State private var revealing = false

    nonisolated public static func == (lhs: CascadeEvidenceShowMoreRowView, rhs: CascadeEvidenceShowMoreRowView) -> Bool {
        lhs.groupId == rhs.groupId
            && lhs.remainingCount == rhs.remainingCount
            && lhs.lang == rhs.lang
    }

    public init(
        groupId: String,
        remainingCount: Int,
        lang: AppLanguage,
        onShowMore: @escaping () -> Void
    ) {
        self.groupId = groupId
        self.remainingCount = remainingCount
        self.lang = lang
        self.onShowMore = onShowMore
    }

    public var body: some View {
        Button {
            AntigravityHaptics.selection()
            guard !revealing else { return }
            revealing = true
        } label: {
            HStack(spacing: PocketIonSpacing.s6) {
                Text(
                    lang.t(
                        "\(remainingCount) earlier steps",
                        "前面还有 \(remainingCount) 步"
                    )
                )
                .font(.footnote.weight(.medium))
                .foregroundStyle(AntigravityTheme.inkSecondary)
                if revealing {
                    PocketIonRingSpinner(size: 12, tint: AntigravityTheme.inkSecondary, respectsShowDelay: false)
                }
                Spacer(minLength: 0)
            }
            .padding(.leading, EvidenceCardMetrics.stepIndent)
            .padding(.trailing, EvidenceCardMetrics.trailingInset)
            .padding(.vertical, 4)
            .frame(minHeight: EvidenceCardMetrics.rowMinHeight)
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
        .padding(.bottom, EvidenceCardMetrics.processBottomSpacing)
    }
}

/// Individual virtualized row inside an expanded evidence group — one borderless sentence per step
/// indented 16pt under the summary line (zero card fill, zero border, zero rail, zero leading icons).
public struct CascadeEvidenceStepRowView: View, Equatable {
    public let outputSource: String?
    public let step: CascadeStep
    public let position: EvidenceRowPosition
    public let isTerminalExpanded: Bool
    public let workspacePath: String?
    public let lang: AppLanguage
    public let onOpenCodeAction: (CodeActionPayload, Int) -> Void
    public let onOpenViewFile: (ViewFilePayload, Int) -> Void
    public let onToggleTerminalOutput: (String) -> Void
    public let onOpenFullScreenCommand: ((RunCommandPayload, Bool) -> Void)?

    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @Environment(\.openURL) private var openURL
    @State private var isInlineDetailExpanded: Bool = false

    nonisolated public static func == (lhs: CascadeEvidenceStepRowView, rhs: CascadeEvidenceStepRowView) -> Bool {
        lhs.step == rhs.step
            && lhs.position == rhs.position
            && lhs.outputSource == rhs.outputSource
            && lhs.isTerminalExpanded == rhs.isTerminalExpanded
            && lhs.workspacePath == rhs.workspacePath
            && lhs.lang == rhs.lang
    }

    public init(
        step: CascadeStep,
        outputSource: String? = nil,
        position: EvidenceRowPosition,
        isTerminalExpanded: Bool,
        workspacePath: String? = nil,
        lang: AppLanguage,
        onOpenCodeAction: @escaping (CodeActionPayload, Int) -> Void,
        onOpenViewFile: @escaping (ViewFilePayload, Int) -> Void,
        onToggleTerminalOutput: @escaping (String) -> Void,
        onOpenFullScreenCommand: ((RunCommandPayload, Bool) -> Void)? = nil
    ) {
        self.step = step
        self.outputSource = outputSource
        self.position = position
        self.isTerminalExpanded = isTerminalExpanded
        self.workspacePath = workspacePath
        self.lang = lang
        self.onOpenCodeAction = onOpenCodeAction
        self.onOpenViewFile = onOpenViewFile
        self.onToggleTerminalOutput = onToggleTerminalOutput
        self.onOpenFullScreenCommand = onOpenFullScreenCommand
    }

    private var isLastRowInCard: Bool {
        position == .last || position == .only
    }

    private var inlineExpandAnimation: Animation {
        reduceMotion
            ? .easeOut(duration: PocketIonMotionSpec.expandReduceMotionFadeDuration)
            : EvidenceCardMetrics.expandSpring
    }

    public var body: some View {
        rowContent
            .frame(maxWidth: .infinity, alignment: .leading)
            .overlay(alignment: .topLeading) {
                if step.showsStepError && step.runCommand == nil {
                    Image(systemName: "exclamationmark.circle.fill")
                        .font(.caption2)
                        .foregroundStyle(PocketIonAccentSlot.coral.textColor)
                        .accessibilityLabel(lang.t("Step error", "步骤出错"))
                        .allowsHitTesting(false)
                }
            }
            .padding(.bottom, isLastRowInCard ? EvidenceCardMetrics.processBottomSpacing : 0)
    }

    @ViewBuilder
    private var rowContent: some View {
        let isZh = (lang == .zhHans)
        let sentence = outputSource.map { StepSentence(text: lang.t("Read the output of \($0)", "读取 \($0) 的输出")) }
            ?? step.stepSentence(workspacePath: workspacePath, isChinese: isZh)

        if let ca = step.codeAction {
            Button {
                onOpenCodeAction(ca, step.stepIndex)
            } label: {
                HStack(alignment: .firstTextBaseline, spacing: PocketIonSpacing.s6) {
                    stepSentenceText(sentence, lang: lang)
                        .lineLimit(2)
                        .multilineTextAlignment(.leading)
                        .fixedSize(horizontal: false, vertical: true)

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
                        .font(.caption2.monospaced())
                    }

                    Image(systemName: "chevron.right")
                        .font(.system(size: 11, weight: .medium))
                        .foregroundStyle(AntigravityTheme.inkMuted)
                }
                .padding(.leading, EvidenceCardMetrics.stepIndent)
                .padding(.trailing, EvidenceCardMetrics.trailingInset)
                .padding(.vertical, 4)
                .frame(minHeight: EvidenceCardMetrics.rowMinHeight)
                .contentShape(Rectangle())
            }
            .buttonStyle(.plain)
        } else if let vf = step.viewFile {
            Button {
                onOpenViewFile(vf, step.stepIndex)
            } label: {
                HStack(alignment: .firstTextBaseline, spacing: PocketIonSpacing.s6) {
                    stepSentenceText(sentence, lang: lang)
                        .lineLimit(2)
                        .multilineTextAlignment(.leading)
                        .fixedSize(horizontal: false, vertical: true)

                    Spacer(minLength: PocketIonSpacing.s6)

                    Image(systemName: "chevron.right")
                        .font(.system(size: 11, weight: .medium))
                        .foregroundStyle(AntigravityTheme.inkMuted)
                }
                .padding(.leading, EvidenceCardMetrics.stepIndent)
                .padding(.trailing, EvidenceCardMetrics.trailingInset)
                .padding(.vertical, 4)
                .frame(minHeight: EvidenceCardMetrics.rowMinHeight)
                .contentShape(Rectangle())
            }
            .buttonStyle(.plain)
        } else if let sc = step.search {
            let sanitizedQuery = StepDisplayPathFormatter.sanitizeDisplayText(
                sc.query,
                workspacePath: workspacePath,
                isChinese: isZh
            )
            VStack(alignment: .leading, spacing: 0) {
                Button {
                    AntigravityHaptics.selection()
                    withAnimation(inlineExpandAnimation) {
                        isInlineDetailExpanded.toggle()
                    }
                } label: {
                    HStack(alignment: .firstTextBaseline, spacing: PocketIonSpacing.s6) {
                        stepSentenceText(sentence, lang: lang)
                            .lineLimit(2)
                            .multilineTextAlignment(.leading)
                            .fixedSize(horizontal: false, vertical: true)

                        Spacer(minLength: PocketIonSpacing.s6)

                        Image(systemName: "chevron.right")
                            .font(.system(size: 11, weight: .medium))
                            .foregroundStyle(AntigravityTheme.inkMuted)
                            .rotationEffect(.degrees(isInlineDetailExpanded ? 90 : 0))
                            .animation(inlineExpandAnimation, value: isInlineDetailExpanded)
                    }
                    .padding(.leading, EvidenceCardMetrics.stepIndent)
                    .padding(.trailing, EvidenceCardMetrics.trailingInset)
                    .padding(.vertical, 4)
                    .frame(minHeight: EvidenceCardMetrics.rowMinHeight)
                    .contentShape(Rectangle())
                }
                .buttonStyle(.plain)

                if isInlineDetailExpanded, !sanitizedQuery.isEmpty {
                    Text(sanitizedQuery)
                        .font(.caption.monospaced())
                        .foregroundStyle(AntigravityTheme.inkMuted)
                        .fixedSize(horizontal: false, vertical: true)
                        .padding(.leading, EvidenceCardMetrics.stepIndent)
                        .padding(.trailing, EvidenceCardMetrics.trailingInset)
                        .padding(.bottom, 6)
                        .transition(.opacity.animation(.easeOut(duration: 0.15)))
                }
            }
        } else if let cmd = step.runCommand {
            let isCmdRunning = step.status == .inProgress || step.status == .pending
            ExecutedCommandExpandableView(
                showsStepError: step.showsStepError,
                command: cmd,
                sentence: sentence,
                isRunning: isCmdRunning,
                shouldAnimateLive: true,
                isExpanded: isTerminalExpanded,
                isInsideEvidenceCard: true,
                workspacePath: workspacePath,
                lang: lang,
                onToggleExpanded: { onToggleTerminalOutput(step.id) },
                onOpenFullScreen: onOpenFullScreenCommand.map { handler in
                    { handler(cmd, isCmdRunning) }
                }
            )
        } else if step.type == .readUrlContent || step.type == .browserSubagent {
            let rawUrl = step.plannerResponse?.response.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
            Button {
                if let url = URL(string: rawUrl), url.scheme == "http" || url.scheme == "https" {
                    openURL(url)
                }
            } label: {
                HStack(alignment: .firstTextBaseline, spacing: PocketIonSpacing.s6) {
                    stepSentenceText(sentence, lang: lang)
                        .lineLimit(2)
                        .multilineTextAlignment(.leading)
                        .fixedSize(horizontal: false, vertical: true)

                    Spacer(minLength: PocketIonSpacing.s6)

                    Image(systemName: "arrow.up.right")
                        .font(.system(size: 11, weight: .medium))
                        .foregroundStyle(AntigravityTheme.inkMuted)
                }
                .padding(.leading, EvidenceCardMetrics.stepIndent)
                .padding(.trailing, EvidenceCardMetrics.trailingInset)
                .padding(.vertical, 4)
                .frame(minHeight: EvidenceCardMetrics.rowMinHeight)
                .contentShape(Rectangle())
            }
            .buttonStyle(.plain)
        } else if let thinking = step.plannerResponse?.thinking?.trimmingCharacters(in: .whitespacesAndNewlines),
                  !thinking.isEmpty {
            VStack(alignment: .leading, spacing: 0) {
                Button {
                    AntigravityHaptics.selection()
                    withAnimation(inlineExpandAnimation) {
                        isInlineDetailExpanded.toggle()
                    }
                } label: {
                    HStack(alignment: .firstTextBaseline, spacing: PocketIonSpacing.s6) {
                        stepSentenceText(sentence, lang: lang)
                            .lineLimit(2)
                            .multilineTextAlignment(.leading)
                            .fixedSize(horizontal: false, vertical: true)

                        Spacer(minLength: PocketIonSpacing.s6)

                        Image(systemName: "chevron.right")
                            .font(.system(size: 11, weight: .medium))
                            .foregroundStyle(AntigravityTheme.inkMuted)
                            .rotationEffect(.degrees(isInlineDetailExpanded ? 90 : 0))
                            .animation(inlineExpandAnimation, value: isInlineDetailExpanded)
                    }
                    .padding(.leading, EvidenceCardMetrics.stepIndent)
                    .padding(.trailing, EvidenceCardMetrics.trailingInset)
                    .padding(.vertical, 4)
                    .frame(minHeight: EvidenceCardMetrics.rowMinHeight)
                    .contentShape(Rectangle())
                }
                .buttonStyle(.plain)

                if isInlineDetailExpanded {
                    Text(thinking)
                        .font(.caption)
                        .foregroundStyle(AntigravityTheme.inkMuted)
                        .fixedSize(horizontal: false, vertical: true)
                        .padding(.leading, EvidenceCardMetrics.stepIndent)
                        .padding(.trailing, EvidenceCardMetrics.trailingInset)
                        .padding(.bottom, 6)
                        .transition(.opacity.animation(.easeOut(duration: 0.15)))
                }
            }
        } else {
            HStack(alignment: .firstTextBaseline, spacing: PocketIonSpacing.s6) {
                stepSentenceText(sentence, lang: lang)
                    .lineLimit(2)
                    .multilineTextAlignment(.leading)
                    .fixedSize(horizontal: false, vertical: true)

                Spacer(minLength: 0)
            }
            .padding(.leading, EvidenceCardMetrics.stepIndent)
            .padding(.trailing, EvidenceCardMetrics.trailingInset)
            .padding(.vertical, 4)
            .frame(minHeight: EvidenceCardMetrics.rowMinHeight)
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
                    let lastUserIdx = precomputedLastUserStepIndex
                        ?? store.stepsByCascadeId[step.cascadeId]?.last(where: { $0.type == .userInput })?.stepIndex
                    if step.stepIndex == lastUserIdx && !trimmedFailed.isEmpty && trimmedStep == trimmedFailed {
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
                    && store.isCascadeStreaming
                    && isTrailingItem
                let prose = step.plannerResponse?.response ?? ""

                VStack(alignment: .leading, spacing: 8) {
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
                    }
                    if !store.isVerificationMode, let voice = step.voiceSummary {
                        VoiceCallSummaryCardView(summary: voice)
                    }
                    if !store.isVerificationMode {
                        let prs = AntigravityMarkdownParser.extractGitHubPRLinks(from: prose)
                        if !prs.isEmpty {
                            GitHubPRStatusPillsRow(
                                pullRequests: prs.map { store.resolvedPullRequest($0) },
                                onAppearPRs: { store.resolveGitHubPullRequests(prs) },
                                onOpenPR: { pr in store.markPullRequestOpenedExternally(pr) }
                            )
                        }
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
                        shouldAnimateLive: shouldAnimateLive,
                        isExpanded: isExpanded,
                        isInsideEvidenceCard: false,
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
                    .padding(.top, EvidenceCardMetrics.processTopSpacing)
                    .padding(.bottom, EvidenceCardMetrics.processBottomSpacing)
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
                                minHeight: PocketIonSpacing.streamCardMinHeight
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
                            minHeight: PocketIonSpacing.streamCardMinHeight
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
                        minHeight: PocketIonSpacing.streamCardMinHeight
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
                let isDockedLiveApproval = shouldAnimateLive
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
        !store.isCascadeStreaming && isTerminalError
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
