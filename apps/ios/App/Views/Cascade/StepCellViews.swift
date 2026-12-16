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

        return HStack {
            Spacer(minLength: 48)
            VStack(alignment: .trailing, spacing: PocketIonSpacing.s6) {
                // Board 078 Attachment Chips ABOVE User Bubble (`28pt`, `r=14`, MIT file icon + mono filename)
                if !nonImageMedia.isEmpty {
                    ScrollView(.horizontal, showsIndicators: false) {
                        HStack(spacing: PocketIonSpacing.s6) {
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
                                }
                                .buttonStyle(.plain)
                            }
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
                        ScrollView(.horizontal, showsIndicators: false) {
                            HStack(spacing: PocketIonSpacing.s8) {
                                ForEach(Array(imageMedia.enumerated()), id: \.element.id) { idx, media in
                                    StepMediaThumbnailView(
                                        media: media,
                                        store: store,
                                        width: 88,
                                        height: 88,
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
                            ScrollView(.horizontal, showsIndicators: false) {
                                HStack(spacing: PocketIonSpacing.s6) {
                                    ForEach(parsedPrompt.remainingChips, id: \.self) { chip in
                                        PromptCapsulePillView(capsule: chip)
                                    }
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
                } else if showFooterActions && !isQueuedInOutbox {
                    userBubbleFooterRow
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
        }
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

    @ViewBuilder
    private var userBubbleFooterRow: some View {
        let canCopy = !copyablePromptText.isEmpty
        let canRevert = isRevertEligible && !isQueuedInOutbox && (stepIndex != nil && (onRequestRevert != nil || store != nil))
        let hasTimestamp = createdAt.map { $0.timeIntervalSince1970 > 1_000_000_000 } ?? false
        if hasTimestamp || canCopy || canRevert {
            HStack(spacing: 10) {
                if let createdAt, hasTimestamp {
                    RelativeTimeLabelView(
                        date: createdAt,
                        isAnimated: isAnimatedRelativeTime,
                        fontSize: 12,
                        lang: lang
                    )
                }

                if canCopy {
                    Button {
                        MarkdownClipboardHelper.copyText(copyablePromptText)
                        didCopyPrompt = true
                        Task { @MainActor in
                            try? await Task.sleep(nanoseconds: 1_500_000_000)
                            didCopyPrompt = false
                        }
                    } label: {
                        Image(systemName: didCopyPrompt ? "checkmark" : "doc.on.doc")
                            .font(.system(size: 12.5, weight: .regular))
                            .foregroundStyle(didCopyPrompt ? AntigravityTheme.statusDone : AntigravityTheme.inkSecondary)
                            .frame(minWidth: 26, minHeight: 26)
                            .contentShape(Rectangle())
                    }
                    .buttonStyle(.plain)
                    .accessibilityLabel(didCopyPrompt ? lang.t("Copied", "已复制") : lang.t("Copy message", "复制消息"))
                    .accessibilityIdentifier("btn-user-copy-\(stepIndex ?? 0)")
                }

                if canRevert {
                    Button {
                        if let onRequestRevert {
                            onRequestRevert()
                        } else {
                            isConfirmingRevert = true
                        }
                    } label: {
                        Image(systemName: "arrow.uturn.backward")
                            .font(.system(size: 12.5, weight: .regular))
                            .foregroundStyle(AntigravityTheme.inkSecondary)
                            .frame(minWidth: 26, minHeight: 26)
                            .contentShape(Rectangle())
                    }
                    .buttonStyle(.plain)
                    .accessibilityLabel(lang.t("Revert to this message", "回退到此消息"))
                    .accessibilityIdentifier("btn-user-revert-\(stepIndex ?? 0)")
                }
            }
            .padding(.trailing, 4)
        }
    }
}

/// Subtle left-aligned footer row beneath completed assistant replies (`⧉  ⑂  👍  👎  35m ago`),
/// aligned 1:1 with Antigravity Browser's `CascadeSystemMessageToolbar`.
private struct AssistantMessageFooterRow: View {
    let proseText: String
    let createdAt: Date?
    let stepIndex: Int
    let isAnimatedRelativeTime: Bool
    let selectedFeedback: MessageFeedbackKind?
    let onSelectFeedback: (MessageFeedbackKind) -> Void
    var forkTargets: [ForkConversationTarget] = []
    var isHistoricalFork: Bool = false
    var isForking: Bool = false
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
                        fontSize: 12.5,
                        lang: lang
                    )
                    .padding(.leading, PocketIonSpacing.s4)
                }

                Spacer(minLength: 0)
            }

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
                        TimelineView(.periodic(from: .now, by: 1.0)) { context in
                            let rawElapsed: Int? = {
                                if let startedAt, startedAt.timeIntervalSince1970 > 1_000_000_000 {
                                    let delta = Int(context.date.timeIntervalSince(startedAt))
                                    if delta >= 0 && delta <= 1800 {
                                        return max(durationSeconds, max(1, delta))
                                    }
                                    return durationSeconds > 1 ? durationSeconds : nil
                                }
                                return durationSeconds > 1 ? durationSeconds : nil
                            }()
                            let label = rawElapsed.map { sec in
                                lang.t("Thinking · \(sec)s…", "思考中 · \(sec)秒…")
                            } ?? lang.t("Thinking…", "思考中…")
                            Text(label)
                                .font(.system(size: 14, weight: .semibold))
                                .foregroundStyle(AntigravityTheme.inkReading)
                        }
                    } else {
                        Text(lang.t("Thought for \(durationSeconds)s", "思考了 \(durationSeconds) 秒"))
                            .font(.system(size: 14, weight: .semibold))
                            .foregroundStyle(AntigravityTheme.inkReading)
                    }

                    Spacer(minLength: PocketIonSpacing.s8)

                    Image(systemName: "chevron.down")
                        .font(.system(size: 12.5, weight: .semibold))
                        .foregroundStyle(AntigravityTheme.inkSecondary)
                        .rotationEffect(.degrees(isExpanded ? 180 : 0))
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

    private var subtitleLine: String? {
        let host = hostName?.trimmingCharacters(in: .whitespacesAndNewlines)
            ?? store.activeSummary?.originHostName
            ?? store.activeHost.hostname.trimmingCharacters(in: .whitespacesAndNewlines)
        let preset = store.effectivePermissionPreset(for: store.activeCascadeId).localizedTitle(for: lang)
        if !host.isEmpty {
            return "\(host) · \(preset)"
        }
        return preset
    }

    public var body: some View {
        let riskTokens = CommandRiskAnalyzer.detectTokens(in: displayCommandLine)

        VStack(alignment: .leading, spacing: PocketIonSpacing.s10) {
            HStack(spacing: PocketIonSpacing.s10) {
                AntigravityIconBadge(
                    systemName: resolutionState == .approvedFaceID ? "checkmark" : "terminal.fill",
                    slot: resolutionState == .approvedFaceID ? .emerald : .amber
                )

                VStack(alignment: .leading, spacing: 2) {
                    Text(headerTitle)
                        .font(.system(size: 15, weight: .semibold))
                        .foregroundStyle(AntigravityTheme.inkReading)
                    if let subtitleLine {
                        Text(subtitleLine)
                            .font(.system(size: 12))
                            .foregroundStyle(AntigravityTheme.inkSecondary)
                            .lineLimit(1)
                    }
                }
                Spacer(minLength: PocketIonSpacing.s6)
            }

            if !riskTokens.isEmpty {
                HStack(alignment: .firstTextBaseline, spacing: PocketIonSpacing.s6) {
                    Image(systemName: "exclamationmark.triangle.fill")
                        .font(.system(size: 12, weight: .semibold))
                        .foregroundStyle(PocketIonAccentSlot.amber.textColor)
                    Text(riskBannerAttributed(tokens: riskTokens))
                        .fixedSize(horizontal: false, vertical: true)
                }
            }

            ApprovalScrollableCodeBox(
                text: displayCommandLine,
                highlightedText: CommandRiskAnalyzer.highlightedCommand(displayCommandLine, fontSize: 12),
                lineSpacing: 3.0,
                horizontalPadding: PocketIonSpacing.s12,
                verticalPadding: PocketIonSpacing.s10,
                maxHeight: 108,
                showsContainerChrome: true
            )

            PocketIonApprovalActionPair(
                denyTitle: lang.t("Deny", "拒绝"),
                allowTitle: lang.t("Allow", "允许"),
                allowSystemImage: "checkmark",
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
        .padding(PocketIonSpacing.s14)
        .antigravityLiquidGlass(
            in: RoundedRectangle(cornerRadius: PocketIonRadii.dock, style: .continuous),
            isInteractive: false
        )
        .accessibilityElement(children: .contain)
        .accessibilityIdentifier("card-command-approval")
    }

    private func riskBannerAttributed(tokens: [CommandRiskToken]) -> AttributedString {
        var out = AttributedString(lang.t("Contains ", "包含 "))
        out.swiftUI.font = .system(size: 12.5)
        out.swiftUI.foregroundColor = AntigravityTheme.inkSecondary
        for (idx, item) in tokens.prefix(3).enumerated() {
            if idx > 0 {
                var sep = AttributedString(idx == min(tokens.count, 3) - 1 ? lang.t(" and ", " 和 ") : ", ")
                sep.swiftUI.font = .system(size: 12.5)
                sep.swiftUI.foregroundColor = AntigravityTheme.inkSecondary
                out.append(sep)
            }
            var tok = AttributedString(item.token)
            tok.swiftUI.font = .system(size: 12, weight: .semibold, design: .monospaced)
            tok.swiftUI.foregroundColor = item.isCritical
                ? PocketIonAccentSlot.coral.textColor
                : PocketIonAccentSlot.amber.textColor
            out.append(tok)
        }
        return out
    }

    private func commitDirectApproval() {
        resolutionState = .approvedFaceID
        if let targetIdx = stepIndex ?? store.pendingWaitingStep?.stepIndex {
            store.resolveWaitingStep(stepIndex: targetIdx, decision: .allowOnce)
        }
    }
}

// MARK: - Live Trajectory Step Cell Views (Preserved & Expanded for Full Compatibility)

/// Read-only live TODO checklist card rendered from Antigravity `update_steps` payloads (Board 076).
/// While running (`isLive`), displays only the checklist and optional `Open` action — progress bars
/// and `N of M` counters live exclusively in the top status strip.
public struct StepPlanCardView: View {
    public let plan: StepPlanPayload
    public let isLive: Bool
    public let groupId: String
    public let onOpenPlanReview: (() -> Void)?
    @Environment(\.appLanguage) private var lang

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
        VStack(alignment: .leading, spacing: PocketIonSpacing.s8) {
            HStack(spacing: PocketIonSpacing.s8) {
                Text(lang.t("Plan", "计划"))
                    .font(.system(size: 14, weight: .bold))
                    .foregroundStyle(AntigravityTheme.inkReading)
                Spacer(minLength: PocketIonSpacing.s6)
                if let onOpenPlanReview {
                    Button(action: onOpenPlanReview) {
                        Text(lang.t("Open", "打开"))
                            .font(.system(size: 12.5, weight: .semibold))
                            .foregroundStyle(AntigravityTheme.inkSecondary)
                    }
                    .buttonStyle(.plain)
                    .accessibilityIdentifier("btn-step-plan-open-\(groupId)")
                } else if !isLive {
                    Text("\(plan.completedCount)/\(plan.totalCount)")
                        .font(.system(size: 12.5, weight: .semibold))
                        .monospacedDigit()
                        .foregroundStyle(AntigravityTheme.inkSecondary)
                }
            }

            ForEach(Array(plan.steps.enumerated()), id: \.offset) { _, item in
                HStack(alignment: .center, spacing: PocketIonSpacing.s10) {
                    statusIcon(for: item.status)
                    Text(item.title)
                        .font(.system(size: 13.5, weight: item.status == .inProgress ? .semibold : .regular))
                        .foregroundStyle(textColor(for: item.status))
                        .strikethrough(item.status == .skipped, color: AntigravityTheme.inkSecondary)
                        .lineLimit(2)
                        .fixedSize(horizontal: false, vertical: true)
                    Spacer(minLength: 0)
                }
            }
        }
        .padding(.top, PocketIonSpacing.s12)
        .padding(.bottom, PocketIonSpacing.s12)
        .padding(.leading, PocketIonSpacing.s16)
        .padding(.trailing, PocketIonSpacing.s14)
        .frame(maxWidth: .infinity, alignment: .leading)
        .background(AntigravityTheme.surfaceCard)
        .clipShape(RoundedRectangle(cornerRadius: PocketIonRadii.card, style: .continuous))
        .overlay(
            RoundedRectangle(cornerRadius: PocketIonRadii.card, style: .continuous)
                .strokeBorder(AntigravityTheme.glassHairline, lineWidth: 1)
        )
        .accessibilityElement(children: .contain)
        .accessibilityIdentifier("card-step-plan-\(groupId)")
    }

    @ViewBuilder
    private func statusIcon(for status: StepPlanStatus) -> some View {
        switch status {
        case .done:
            Image(systemName: "checkmark")
                .font(.system(size: 12, weight: .bold))
                .foregroundStyle(PocketIonAccentSlot.emerald.textColor)
                .frame(width: 14, height: 14)
        case .inProgress:
            if isLive {
                PocketIonRingSpinner(size: 13, tint: AntigravityTheme.inkReading, respectsShowDelay: false)
                    .frame(width: 14, height: 14)
            } else {
                PocketIonStatusDot(slot: .amber, diameter: 8)
                    .frame(width: 14, height: 14)
            }
        case .pending:
            Circle()
                .strokeBorder(AntigravityTheme.inkMuted, lineWidth: 1.5)
                .frame(width: 10, height: 10)
                .frame(width: 14, height: 14)
        case .skipped:
            Image(systemName: "minus")
                .font(.system(size: 11, weight: .semibold))
                .foregroundStyle(AntigravityTheme.inkMuted)
                .frame(width: 14, height: 14)
        case .failed:
            Image(systemName: "xmark")
                .font(.system(size: 11.5, weight: .bold))
                .foregroundStyle(PocketIonAccentSlot.coral.textColor)
                .frame(width: 14, height: 14)
        }
    }

    private func textColor(for status: StepPlanStatus) -> Color {
        switch status {
        case .done, .inProgress:
            return AntigravityTheme.inkReading
        case .pending, .skipped:
            return AntigravityTheme.inkSecondary
        case .failed:
            return PocketIonAccentSlot.coral.textColor
        }
    }
}

/// Compact inline `N/M steps` pill shown beside `Worked for X ›` on completed turns with a step plan.
/// Tints icon, label, fill, and hairline border semantically by aggregate plan status.
private struct StepPlanChipButtonView: View {
    let plan: StepPlanPayload
    let isExpanded: Bool
    let groupId: String
    let lang: AppLanguage
    let onTap: () -> Void

    private var statusAccent: Color? {
        switch plan.overallStatus {
        case .completed:
            return AntigravityTheme.statusDone
        case .failed:
            return AntigravityTheme.statusError
        case .inProgress:
            return AntigravityTheme.statusWaiting
        case .pending:
            return nil
        }
    }

    private var pillBackground: Color {
        if let accent = statusAccent {
            return accent.opacity(isExpanded ? 0.16 : 0.10)
        }
        return isExpanded ? AntigravityTheme.surfacePopover : AntigravityTheme.surfaceCard
    }

    private var pillBorder: Color {
        if let accent = statusAccent {
            return accent.opacity(isExpanded ? 0.55 : 0.30)
        }
        return isExpanded ? AntigravityTheme.accentPeriwinkle.opacity(0.6) : AntigravityTheme.glassHairline
    }

    private var labelColor: Color {
        if let accent = statusAccent {
            return accent
        }
        return isExpanded ? AntigravityTheme.inkReading : AntigravityTheme.inkSecondary
    }

    @ViewBuilder
    private var leadingIndicator: some View {
        switch plan.overallStatus {
        case .failed:
            Image(systemName: "xmark.circle.fill")
                .font(.system(size: 12.5, weight: .medium))
                .foregroundStyle(AntigravityTheme.statusError)
                .frame(width: 13, height: 13)
        case .completed where plan.isAllDone:
            Image(systemName: "checkmark.circle.fill")
                .font(.system(size: 12.5, weight: .medium))
                .foregroundStyle(AntigravityTheme.statusDone)
                .frame(width: 13, height: 13)
        case .completed, .inProgress, .pending:
            let ringColor = statusAccent ?? (isExpanded ? AntigravityTheme.accentPeriwinkle : AntigravityTheme.inkSecondary)
            let trackColor = (statusAccent ?? AntigravityTheme.inkMuted).opacity(statusAccent != nil ? 0.24 : 0.28)
            ZStack {
                Circle()
                    .stroke(trackColor, lineWidth: 1.5)
                Circle()
                    .trim(from: 0, to: CGFloat(plan.progressFraction))
                    .stroke(
                        ringColor,
                        style: StrokeStyle(lineWidth: 1.5, lineCap: .round)
                    )
                    .rotationEffect(.degrees(-90))
            }
            .frame(width: 12, height: 12)
        }
    }

    var body: some View {
        Button(action: onTap) {
            HStack(spacing: 5) {
                leadingIndicator

                Text(lang.t("\(plan.completedCount)/\(plan.totalCount) steps", "\(plan.completedCount)/\(plan.totalCount) 步"))
                    .font(.system(size: 12, weight: .medium).monospacedDigit())
                    .foregroundStyle(labelColor)
            }
            .padding(.horizontal, 9)
            .padding(.vertical, 4)
            .background(
                Capsule()
                    .fill(pillBackground)
            )
            .overlay(
                Capsule()
                    .stroke(pillBorder, lineWidth: 0.9)
            )
        }
        .buttonStyle(.plain)
        .accessibilityLabel(lang.t(
            "\(plan.completedCount) of \(plan.totalCount) steps. \(isExpanded ? "Hide plan" : "Show plan")",
            "已完成 \(plan.completedCount)/\(plan.totalCount) 步。\(isExpanded ? "收起计划" : "查看计划")"
        ))
        .accessibilityIdentifier("chip-step-plan-\(groupId)")
    }
}

private enum EvidenceCardMetrics {
    static let summaryLeadingInset: CGFloat = 2
    static let summaryGlyphSlotWidth: CGFloat = 16
    /// Hairline rail center aligned dead-center under the summary glyph.
    static let railCenterX: CGFloat = summaryLeadingInset + (summaryGlyphSlotWidth / 2)
    static let rowLeadingInset: CGFloat = 22
    static let leadSlotWidth: CGFloat = 18
    static let leadGap: CGFloat = 6
    static let textLeadingInset: CGFloat = rowLeadingInset + leadSlotWidth + leadGap
    static let trailingInset: CGFloat = 2
    static let rowMinHeight: CGFloat = 28
    static let processTopSpacing: CGFloat = 6
    static let processBottomSpacing: CGFloat = 10
    static let expandSpring: Animation = .spring(response: 0.32, dampingFraction: 0.90)
}

/// Transparent rail container for expanded process steps (`v2-ds-process-weight`).
/// Draws a single 1 px hairline vertical rail aligned with the summary glyph — zero card fill,
/// zero card border, and zero row dividers.
private struct EvidenceRailRowContainer<Content: View>: View {
    @Environment(\.displayScale) private var displayScale
    private let content: Content

    init(@ViewBuilder content: () -> Content) {
        self.content = content()
    }

    var body: some View {
        let hairlineWidth = 1.0 / max(1.0, displayScale)
        content
            .frame(maxWidth: .infinity, alignment: .leading)
            .overlay(alignment: .leading) {
                Rectangle()
                    .fill(AntigravityTheme.glassHairline)
                    .frame(width: hairlineWidth)
                    .padding(.leading, EvidenceCardMetrics.railCenterX - (hairlineWidth / 2))
                    .allowsHitTesting(false)
            }
    }
}

/// Subtle sweeping shimmer on the active live step title (`v2-ds-process-weight` Panel ③).
private struct ProcessLiveShimmerText: View {
    let text: String
    let isAnimated: Bool
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @State private var shimmerPhase: CGFloat = -1.0

    var body: some View {
        let base = Text(text)
            .font(.footnote.weight(.medium))
            .foregroundStyle(AntigravityTheme.inkSecondary)
            .lineLimit(1)
            .truncationMode(.tail)

        if isAnimated && !reduceMotion {
            base
                .overlay {
                    LinearGradient(
                        stops: [
                            .init(color: .clear, location: max(0, shimmerPhase - 0.28)),
                            .init(color: AntigravityTheme.inkReading.opacity(0.45), location: max(0, min(1, shimmerPhase))),
                            .init(color: .clear, location: min(1, shimmerPhase + 0.28)),
                        ],
                        startPoint: .leading,
                        endPoint: .trailing
                    )
                    .mask(base)
                    .allowsHitTesting(false)
                }
                .onAppear {
                    shimmerPhase = -0.3
                    withAnimation(.linear(duration: 1.8).repeatForever(autoreverses: false)) {
                        shimmerPhase = 1.3
                    }
                }
        } else {
            base
        }
    }
}

/// Shared expandable command row implementing `v2-ds-process-weight` & `v2-ds-turn-expanded`.
private struct ExecutedCommandExpandableView: View {
    let command: RunCommandPayload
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

    private var singleLineCommand: String {
        sanitizedCommandLine
            .replacingOccurrences(of: "\r\n", with: "\n")
            .split(separator: "\n", omittingEmptySubsequences: true)
            .first
            .map(String.init) ?? sanitizedCommandLine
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

    private var metadataLabel: String? {
        let duration = RunCommandPayload.formatDuration(ms: command.durationMs)
        let total = outputTail.totalLines
        let lineCountLabel: String? = total > 0
            ? (total == 1 ? lang.t("1 line", "1 行") : lang.t("\(total) lines", "\(total) 行"))
            : nil
        switch (duration, lineCountLabel) {
        case let (d?, l?):
            return "\(d) · \(l)"
        case let (d?, nil):
            return d
        case let (nil, l?):
            return l
        case (nil, nil):
            return nil
        }
    }

    private var rowLeadingInset: CGFloat {
        isInsideEvidenceCard ? EvidenceCardMetrics.rowLeadingInset : EvidenceCardMetrics.summaryLeadingInset
    }

    private var contentLeadingInset: CGFloat {
        rowLeadingInset + EvidenceCardMetrics.leadSlotWidth + EvidenceCardMetrics.leadGap
    }

    var body: some View {
        let tail = outputTail
        VStack(alignment: .leading, spacing: 0) {
            // Entire header row acts as the expand/collapse toggle
            Button {
                AntigravityHaptics.selection()
                withAnimation(expandAnimation) {
                    onToggleExpanded()
                }
            } label: {
                HStack(spacing: EvidenceCardMetrics.leadGap) {
                    Image(systemName: "terminal")
                        .font(.system(size: 12.5, weight: .regular))
                        .foregroundStyle(AntigravityTheme.inkSecondary)
                        .frame(width: EvidenceCardMetrics.leadSlotWidth, alignment: .center)

                    if isExpanded {
                        Text(lang.t("Ran a command", "运行了命令"))
                            .font(.footnote.weight(.medium))
                            .foregroundStyle(AntigravityTheme.inkSecondary)
                            .lineLimit(1)
                    } else {
                        Text(singleLineCommand)
                            .font(.caption.monospaced())
                            .foregroundStyle(AntigravityTheme.inkSecondary)
                            .lineLimit(1)
                            .truncationMode(.tail)
                    }

                    Spacer(minLength: PocketIonSpacing.s6)

                    trailingStatusAndChevron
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
                        .lineLimit(3)
                        .truncationMode(.tail)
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
                        if let metadataLabel {
                            Text(metadataLabel)
                                .font(.caption)
                                .monospacedDigit()
                                .foregroundStyle(AntigravityTheme.inkMuted)
                                .lineLimit(1)
                        }

                        Spacer(minLength: PocketIonSpacing.s6)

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
                    }
                    .padding(.top, 2)
                }
                .padding(.leading, contentLeadingInset)
                .padding(.trailing, EvidenceCardMetrics.trailingInset)
                .padding(.bottom, 8)
                .transition(.opacity.animation(.easeOut(duration: 0.15)))
            }
        }
    }

    @ViewBuilder
    private var trailingStatusAndChevron: some View {
        HStack(spacing: 6) {
            if let code = command.exitCode {
                Text(code == 0 ? "exit 0" : "exit \(code)")
                    .font(.caption2.monospaced())
                    .foregroundStyle(
                        code == 0
                            ? PocketIonAccentSlot.emerald.textColor
                            : PocketIonAccentSlot.coral.textColor
                    )
            } else if isRunning && shouldAnimateLive {
                HStack(spacing: 5) {
                    PocketIonRingSpinner(
                        size: 11,
                        tint: AntigravityTheme.inkSecondary,
                        respectsShowDelay: false
                    )
                    Text(lang.t("running", "运行中"))
                        .font(.caption2.monospaced())
                        .foregroundStyle(AntigravityTheme.inkMuted)
                }
            }

            Image(systemName: "chevron.down")
                .font(.system(size: 11, weight: .medium))
                .foregroundStyle(AntigravityTheme.inkMuted)
                .rotationEffect(.degrees(isExpanded ? 180 : 0))
                .animation(expandAnimation, value: isExpanded)
        }
    }
}

/// Full-screen `.large` detent command output viewer (`v2-ds-turn-expanded` Panel 4).
public struct CommandOutputFullScreenSheetView: View {
    public let commandLine: String
    public let output: String
    public let exitCode: Int?
    public let durationMs: Int?
    public let hostLabel: String?
    public let isRunning: Bool
    public let lang: AppLanguage
    public let onDismiss: () -> Void

    @State private var isWrapped: Bool = true
    @State private var didCopyOutput: Bool = false

    public init(
        commandLine: String,
        output: String,
        exitCode: Int?,
        durationMs: Int?,
        hostLabel: String?,
        isRunning: Bool,
        lang: AppLanguage,
        onDismiss: @escaping () -> Void
    ) {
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

    private var gutterWidth: CGFloat {
        let digits = max(2, String(max(1, lines.count)).count)
        return CGFloat(digits) * 7.5 + 6
    }

    public var body: some View {
        let allLines = lines
        let durationLabel = RunCommandPayload.formatDuration(ms: durationMs)
        let lineCountLabel = allLines.count == 1
            ? lang.t("1 line", "1 行")
            : lang.t("\(allLines.count) lines", "\(allLines.count) 行")

        VStack(alignment: .leading, spacing: 12) {
            // Sheet top bar: centered title + circular close button
            HStack(spacing: 8) {
                Color.clear
                    .frame(width: 36, height: 36)
                Text(lang.t("Command output", "命令输出"))
                    .font(.system(size: 16, weight: .semibold))
                    .foregroundStyle(AntigravityTheme.inkReading)
                    .frame(maxWidth: .infinity)
                    .lineLimit(1)
                PocketIonSheetNestedIconButton(
                    systemImage: "xmark",
                    diameter: 36,
                    iconSize: 13.5,
                    accessibilityLabel: lang.t("Close", "关闭"),
                    accessibilityIdentifier: "btn-command-output-close",
                    action: onDismiss
                )
            }
            .padding(.horizontal, PocketIonSpacing.s16)
            .padding(.top, PocketIonSpacing.s14)

            // Top command and metadata box
            VStack(alignment: .leading, spacing: 6) {
                Text("$ \(commandLine)")
                    .font(.system(size: 12, design: .monospaced))
                    .foregroundStyle(AntigravityTheme.inkReading)
                    .multilineTextAlignment(.leading)
                    .fixedSize(horizontal: false, vertical: true)
                    .textSelection(.enabled)

                metadataSummaryLine(durationLabel: durationLabel, lineCountLabel: lineCountLabel)
            }
            .padding(.horizontal, 12)
            .padding(.vertical, 10)
            .frame(maxWidth: .infinity, alignment: .leading)
            .background(AntigravityTheme.surfaceCodeBlock)
            .clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous))
            .overlay(
                RoundedRectangle(cornerRadius: 12, style: .continuous)
                    .strokeBorder(AntigravityTheme.glassHairline, lineWidth: 1)
            )
            .padding(.horizontal, PocketIonSpacing.s16)

            // Virtualized output body with line numbers, scrolled to end by default
            Group {
                if allLines.isEmpty {
                    VStack(spacing: 8) {
                        Spacer(minLength: 0)
                        Text(lang.t("No command output", "无命令输出"))
                            .font(.system(size: 13))
                            .foregroundStyle(AntigravityTheme.inkMuted)
                        Spacer(minLength: 0)
                    }
                    .frame(maxWidth: .infinity, maxHeight: .infinity)
                } else {
                    ScrollViewReader { scrollProxy in
                        ScrollView(isWrapped ? .vertical : [.vertical, .horizontal]) {
                            LazyVStack(alignment: .leading, spacing: 2) {
                                ForEach(allLines.indices, id: \.self) { idx in
                                    let line = allLines[idx]
                                    HStack(alignment: .top, spacing: 10) {
                                        Text("\(idx + 1)")
                                            .font(.system(size: 11, design: .monospaced))
                                            .monospacedDigit()
                                            .foregroundStyle(AntigravityTheme.inkMuted)
                                            .frame(width: gutterWidth, alignment: .trailing)
                                        Text(line.isEmpty ? " " : line)
                                            .font(.system(size: 11.5, design: .monospaced))
                                            .foregroundStyle(AntigravityTheme.inkReading)
                                            .lineLimit(isWrapped ? nil : 1)
                                            .fixedSize(horizontal: !isWrapped, vertical: true)
                                            .frame(maxWidth: isWrapped ? .infinity : nil, alignment: .leading)
                                    }
                                    .id(idx)
                                }
                            }
                            .padding(.horizontal, PocketIonSpacing.s16)
                            .padding(.vertical, PocketIonSpacing.s8)
                        }
                        .onAppear {
                            if let lastIdx = allLines.indices.last {
                                scrollProxy.scrollTo(lastIdx, anchor: .bottom)
                            }
                        }
                    }
                }
            }
            .frame(maxWidth: .infinity, maxHeight: .infinity)

            // Bottom action bar: Wrap toggle + Copy output only
            HStack(spacing: 10) {
                Button {
                    AntigravityHaptics.selection()
                    isWrapped.toggle()
                } label: {
                    HStack(spacing: 6) {
                        Image(systemName: "arrow.turn.down.left")
                            .font(.system(size: 13, weight: .semibold))
                        Text(lang.t("Wrap", "自动换行"))
                            .font(.system(size: 13.5, weight: .semibold))
                    }
                    .foregroundStyle(
                        isWrapped ? AntigravityTheme.inkReading : AntigravityTheme.inkSecondary
                    )
                    .padding(.horizontal, 16)
                    .frame(height: 40)
                    .background(
                        Capsule()
                            .fill(
                                isWrapped
                                    ? AntigravityTheme.surfaceRowSelection
                                    : AntigravityTheme.surfaceSubtleBox
                            )
                    )
                    .overlay(
                        Capsule()
                            .strokeBorder(AntigravityTheme.glassHairline, lineWidth: 1)
                    )
                }
                .buttonStyle(.plain)
                .accessibilityIdentifier("btn-command-output-wrap")

                Spacer(minLength: 0)

                Button {
                    AntigravityHaptics.selection()
                    MarkdownClipboardHelper.copyText(output.isEmpty ? commandLine : output)
                    didCopyOutput = true
                    Task { @MainActor in
                        try? await Task.sleep(nanoseconds: 1_500_000_000)
                        didCopyOutput = false
                    }
                } label: {
                    HStack(spacing: 6) {
                        Image(systemName: didCopyOutput ? "checkmark" : "doc.on.doc")
                            .font(.system(size: 13, weight: .semibold))
                        Text(didCopyOutput ? lang.t("Copied", "已复制") : lang.t("Copy output", "复制输出"))
                            .font(.system(size: 13.5, weight: .semibold))
                    }
                    .foregroundStyle(
                        didCopyOutput
                            ? PocketIonAccentSlot.emerald.textColor
                            : AntigravityTheme.inkReading
                    )
                    .padding(.horizontal, 18)
                    .frame(height: 40)
                    .background(Capsule().fill(AntigravityTheme.surfaceSubtleBox))
                    .overlay(
                        Capsule()
                            .strokeBorder(AntigravityTheme.glassHairline, lineWidth: 1)
                    )
                }
                .buttonStyle(.plain)
                .accessibilityIdentifier("btn-command-output-copy")
            }
            .padding(.horizontal, PocketIonSpacing.s16)
            .padding(.bottom, PocketIonSpacing.s16)
        }
        .accessibilityIdentifier("sheet-command-output-fullscreen")
    }

    @ViewBuilder
    private func metadataSummaryLine(durationLabel: String?, lineCountLabel: String) -> some View {
        let trimmedHost = hostLabel?.trimmingCharacters(in: .whitespacesAndNewlines)
        let hasHost = trimmedHost?.isEmpty == false
        HStack(spacing: 4) {
            if let host = trimmedHost, hasHost {
                Text(host)
                    .foregroundStyle(AntigravityTheme.inkSecondary)
                Text("·")
                    .foregroundStyle(AntigravityTheme.inkMuted)
            }
            if let code = exitCode {
                Text(code == 0 ? "exit 0" : "exit \(code)")
                    .font(.system(size: 11.5, weight: .semibold, design: .monospaced))
                    .foregroundStyle(
                        code == 0
                            ? PocketIonAccentSlot.emerald.textColor
                            : PocketIonAccentSlot.coral.textColor
                    )
                Text("·")
                    .foregroundStyle(AntigravityTheme.inkMuted)
            } else if isRunning {
                Text(lang.t("running", "运行中"))
                    .font(.system(size: 11.5, weight: .medium, design: .monospaced))
                    .foregroundStyle(AntigravityTheme.inkSecondary)
                Text("·")
                    .foregroundStyle(AntigravityTheme.inkMuted)
            }
            if let durationLabel {
                Text(durationLabel)
                    .foregroundStyle(AntigravityTheme.inkSecondary)
                Text("·")
                    .foregroundStyle(AntigravityTheme.inkMuted)
            }
            Text(lineCountLabel)
                .foregroundStyle(AntigravityTheme.inkSecondary)
            Spacer(minLength: 0)
        }
        .font(.system(size: 11.5))
        .monospacedDigit()
        .lineLimit(1)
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

    private func summaryLineText(stepCountLabel: String) -> Text {
        var combined = Text(summaryTitle)
            .font(.footnote.weight(.medium))
            .foregroundStyle(AntigravityTheme.inkSecondary)

        if stepCount > 0 {
            let filesPart: String
            if metadata.filesChangedCount > 0 {
                filesPart = metadata.filesChangedCount == 1
                    ? lang.t(" · 1 file", " · 改了 1 个文件")
                    : lang.t(" · \(metadata.filesChangedCount) files", " · 改了 \(metadata.filesChangedCount) 个文件")
            } else {
                filesPart = ""
            }
            combined = combined + Text(" · \(stepCountLabel)\(filesPart)")
                .font(.footnote)
                .foregroundStyle(AntigravityTheme.inkMuted)
            if metadata.failedCommandCount > 0 {
                combined = combined + Text(" · ")
                    .font(.footnote)
                    .foregroundStyle(AntigravityTheme.inkMuted)
                combined = combined + Text(
                    lang.t(
                        "\(metadata.failedCommandCount) failed",
                        "\(metadata.failedCommandCount) 个失败"
                    )
                )
                .font(.footnote)
                .foregroundStyle(PocketIonAccentSlot.coral.textColor)
            }
        }
        return combined
    }

    public var body: some View {
        let plan = metadata.stepPlan.flatMap { $0.steps.isEmpty ? nil : $0 }
        VStack(alignment: .leading, spacing: 6) {
            if isActivelyRunning {
                // Active turn (v2-ds-turn-states & v2-ds-process-weight):
                // 1. Optional checklist-only Plan card.
                // 2. Compact "N earlier steps ›" disclosure row (when earlier steps exist).
                // 3. One quiet live line: 12pt spinner + shimmer title + mono tool·argument, no card.
                if let plan {
                    StepPlanCardView(
                        plan: plan,
                        isLive: shouldAnimateLive,
                        groupId: groupId,
                        onOpenPlanReview: onOpenPlanReview
                    )
                }
                if earlierStepCount > 0 || (isExpanded && canExpandActions) {
                    earlierStepsToggleRow
                }
                if !isExpanded, let activeStep = currentStep {
                    runningCurrentStepRow(for: activeStep)
                        .transition(.opacity)
                }
            } else {
                // Finished turn: optional Plan chip/card sits cleanly above the quiet summary line.
                if let plan {
                    HStack(spacing: 10) {
                        StepPlanChipButtonView(
                            plan: plan,
                            isExpanded: isPlanExpanded,
                            groupId: groupId,
                            lang: lang
                        ) {
                            onTogglePlanExpanded()
                        }
                        Spacer(minLength: 0)
                    }
                    if isPlanExpanded {
                        StepPlanCardView(
                            plan: plan,
                            isLive: false,
                            groupId: groupId,
                            onOpenPlanReview: onOpenPlanReview
                        )
                    }
                }
                if canExpandActions || plan == nil {
                    completedSummaryButton
                        .transition(.opacity)
                }
            }
        }
        .animation(reduceMotion ? nil : .easeInOut(duration: 0.2), value: isActivelyRunning)
        .padding(.top, EvidenceCardMetrics.processTopSpacing)
        .padding(.bottom, isExpanded ? 0 : EvidenceCardMetrics.processBottomSpacing)
    }

    @ViewBuilder
    private var earlierStepsToggleRow: some View {
        let countToShow = earlierStepCount > 0 ? earlierStepCount : stepCount
        let label = earlierStepCount > 0
            ? (countToShow == 1
                ? lang.t("1 earlier step", "1 个先前步骤")
                : lang.t("\(countToShow) earlier steps", "\(countToShow) 个先前步骤"))
            : (countToShow == 1
                ? lang.t("1 step", "1 个步骤")
                : lang.t("\(countToShow) steps", "\(countToShow) 个步骤"))
        Button(action: triggerToggleExpanded) {
            HStack(spacing: 6) {
                Image(systemName: "clock.arrow.circlepath")
                    .font(.system(size: 12, weight: .regular))
                    .foregroundStyle(AntigravityTheme.inkMuted)
                    .frame(width: EvidenceCardMetrics.summaryGlyphSlotWidth, alignment: .center)
                Text(label)
                    .font(.caption)
                    .foregroundStyle(AntigravityTheme.inkMuted)
                    .lineLimit(1)
                Image(systemName: "chevron.right")
                    .font(.system(size: 11, weight: .medium))
                    .foregroundStyle(AntigravityTheme.inkMuted)
                    .rotationEffect(.degrees(isExpanded ? 90 : 0))
                    .animation(chevronAnimation, value: isExpanded)
                Spacer(minLength: 0)
            }
            .padding(.leading, EvidenceCardMetrics.summaryLeadingInset)
            .padding(.vertical, 4)
            .frame(minHeight: 28)
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .accessibilityIdentifier("row-worked-for-\(groupId)")
    }

    private func runningStepTitleAndSubtitle(for step: CascadeStep) -> (title: String, subtitle: String?, isPathSubtitle: Bool) {
        let isZh = (lang == .zhHans)
        let cleanFocus = trimmedActiveFocus.map {
            StepDisplayPathFormatter.sanitizeDisplayText($0, workspacePath: workspacePath, isChinese: isZh)
        }
        if let ca = step.codeAction {
            let cleanPath = StepDisplayPathFormatter.cleanDisplayPath(ca.targetFileUri, workspacePath: workspacePath)
            let title = cleanFocus ?? (ca.hasResolvedFilePath
                ? lang.t("Editing \(ca.fileName)", "正在编辑 \(ca.fileName)")
                : lang.t("Editing file", "正在编辑文件"))
            let subtitle = cleanPath.isEmpty ? "edit_file" : "edit_file · \(cleanPath)"
            return (title, subtitle, true)
        }
        if let vf = step.viewFile {
            let tool = step.type == .listDirectory ? "list_dir" : "view_file"
            let parts = StepDisplayPathFormatter.formatReadStepParts(
                uri: vf.fileUri,
                fallbackFileName: vf.fileName,
                isDirectory: step.type == .listDirectory,
                workspacePath: workspacePath,
                isChinese: isZh
            )
            let title = cleanFocus ?? (parts.isAgentStepFile
                ? "\(parts.verb) \(parts.object) · \(parts.metaSuffix ?? "")"
                : "\(parts.verb) \(parts.object)")
            let arg = vf.endLine > 0 ? "L\(vf.startLine)–\(vf.endLine)" : parts.object
            let subtitle = arg.isEmpty ? tool : "\(tool) · \(arg)"
            return (title, subtitle, vf.endLine <= 0)
        }
        if let sc = step.search {
            let query = StepDisplayPathFormatter.sanitizeDisplayText(
                sc.query.trimmingCharacters(in: .whitespacesAndNewlines),
                workspacePath: workspacePath,
                isChinese: isZh
            )
            let title = cleanFocus ?? (query.isEmpty ? lang.t("Searching", "搜索中") : query)
            let subtitle = query.isEmpty ? "search_files" : "search_files · \(query)"
            return (title, subtitle, false)
        }
        if let cmd = step.runCommand {
            let command = StepDisplayPathFormatter.sanitizeDisplayText(
                cmd.commandLine.trimmingCharacters(in: .whitespacesAndNewlines),
                workspacePath: workspacePath,
                isChinese: isZh
            )
            let title = cleanFocus ?? (command.isEmpty ? lang.t("Running command", "运行命令") : command)
            let subtitle = command.isEmpty ? "run_command" : "run_command · \(command)"
            return (title, subtitle, false)
        }
        if let rawSummary = step.displayToolSummary?.trimmingCharacters(in: .whitespacesAndNewlines), !rawSummary.isEmpty {
            let summary = StepDisplayPathFormatter.sanitizeDisplayText(
                rawSummary,
                workspacePath: workspacePath,
                isChinese: isZh
            )
            if let focus = cleanFocus, focus != summary {
                return (focus, summary, false)
            }
            return (summary, nil, false)
        }
        return (cleanFocus ?? lang.t("Tool call", "工具调用"), nil, false)
    }

    @ViewBuilder
    private func runningCurrentStepRow(for step: CascadeStep) -> some View {
        let info = runningStepTitleAndSubtitle(for: step)
        let rowContent = HStack(alignment: .top, spacing: EvidenceCardMetrics.leadGap) {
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
            .frame(width: EvidenceCardMetrics.summaryGlyphSlotWidth, height: 18, alignment: .center)

            VStack(alignment: .leading, spacing: 2) {
                ProcessLiveShimmerText(
                    text: info.title,
                    isAnimated: shouldAnimateLive
                )
                if let subtitle = info.subtitle, !subtitle.isEmpty {
                    Text(subtitle)
                        .font(.caption2.monospaced())
                        .foregroundStyle(AntigravityTheme.inkMuted)
                        .lineLimit(1)
                        .truncationMode(info.isPathSubtitle ? .middle : .tail)
                }
            }

            Spacer(minLength: PocketIonSpacing.s6)
        }
        .padding(.leading, EvidenceCardMetrics.summaryLeadingInset)
        .padding(.trailing, EvidenceCardMetrics.trailingInset)
        .padding(.vertical, 3)
        .frame(minHeight: EvidenceCardMetrics.rowMinHeight)
        .contentShape(Rectangle())

        if earlierStepCount == 0 && canExpandActions {
            Button(action: triggerToggleExpanded) {
                rowContent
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
            return lang.t("Stopped after \(duration)", "已在 \(duration) 后停止")
        case .failed:
            return lang.t("Failed after \(duration)", "已在 \(duration) 后失败")
        }
    }

    @ViewBuilder
    private var summaryLeadingIcon: some View {
        switch resolvedOutcome {
        case .completed:
            Image(systemName: "checkmark")
                .font(.system(size: 13, weight: .medium))
                .foregroundStyle(AntigravityTheme.inkSecondary)
                .frame(width: EvidenceCardMetrics.summaryGlyphSlotWidth, alignment: .center)
        case .stopped:
            Image(systemName: "stop.circle")
                .font(.system(size: 13, weight: .medium))
                .foregroundStyle(AntigravityTheme.inkSecondary)
                .frame(width: EvidenceCardMetrics.summaryGlyphSlotWidth, alignment: .center)
        case .failed:
            Image(systemName: "exclamationmark.triangle.fill")
                .font(.system(size: 13, weight: .medium))
                .foregroundStyle(PocketIonAccentSlot.coral.textColor)
                .frame(width: EvidenceCardMetrics.summaryGlyphSlotWidth, alignment: .center)
        }
    }

    @ViewBuilder
    private var completedSummaryButton: some View {
        let stepCountLabel = stepCount == 1
            ? lang.t("1 step", "1 个步骤")
            : lang.t("\(stepCount) steps", "\(stepCount) 个步骤")
        let labelView = HStack(spacing: EvidenceCardMetrics.leadGap) {
            summaryLeadingIcon

            summaryLineText(stepCountLabel: stepCountLabel)
                .lineLimit(1)
                .truncationMode(.tail)

            if canExpandActions {
                Image(systemName: "chevron.right")
                    .font(.system(size: 12, weight: .medium))
                    .foregroundStyle(AntigravityTheme.inkMuted)
                    .rotationEffect(.degrees(isExpanded ? 90 : 0))
                    .animation(chevronAnimation, value: isExpanded)
            }

            Spacer(minLength: 0)
        }
        .padding(.leading, EvidenceCardMetrics.summaryLeadingInset)
        .padding(.trailing, EvidenceCardMetrics.trailingInset)
        .frame(minHeight: 30)
        .contentShape(Rectangle().inset(by: -7))

        if canExpandActions {
            Button(action: triggerToggleExpanded) {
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

/// Footer row shown when an expanded evidence group has more than 30 steps (`Show N more`).
public struct CascadeEvidenceShowMoreRowView: View, Equatable {
    public let groupId: String
    public let remainingCount: Int
    public let lang: AppLanguage
    public let onShowMore: () -> Void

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
        EvidenceRailRowContainer {
            Button {
                AntigravityHaptics.selection()
                onShowMore()
            } label: {
                HStack(spacing: EvidenceCardMetrics.leadGap) {
                    Text(
                        lang.t(
                            "Show \(remainingCount) more",
                            "显示其余 \(remainingCount) 个"
                        )
                    )
                    .font(.footnote.weight(.medium))
                    .foregroundStyle(AntigravityTheme.inkSecondary)
                    Spacer(minLength: 0)
                }
                .padding(.leading, EvidenceCardMetrics.textLeadingInset)
                .padding(.trailing, EvidenceCardMetrics.trailingInset)
                .padding(.vertical, 4)
                .frame(minHeight: EvidenceCardMetrics.rowMinHeight)
                .contentShape(Rectangle())
            }
            .buttonStyle(.plain)
            .accessibilityIdentifier("row-worked-for-show-more-\(groupId)")
        }
        .padding(.bottom, EvidenceCardMetrics.processBottomSpacing)
    }
}

/// Individual virtualized row inside an expanded evidence group, rendered directly as a top-level
/// `LazyVStack` item on a 1 px hairline rail with zero card fill or border.
public struct CascadeEvidenceStepRowView: View, Equatable {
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
            && lhs.isTerminalExpanded == rhs.isTerminalExpanded
            && lhs.workspacePath == rhs.workspacePath
            && lhs.lang == rhs.lang
    }

    public init(
        step: CascadeStep,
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

    private func verbObjectText(verb: String, object: String) -> Text {
        Text("\(verb) ")
            .font(.footnote)
            .foregroundStyle(AntigravityTheme.inkSecondary)
        + Text(object)
            .font(.footnote.weight(.medium))
            .foregroundStyle(AntigravityTheme.inkSecondary)
    }

    public var body: some View {
        EvidenceRailRowContainer {
            rowContent
        }
        .padding(.bottom, isLastRowInCard ? EvidenceCardMetrics.processBottomSpacing : 0)
    }

    @ViewBuilder
    private var rowContent: some View {
        let isZh = (lang == .zhHans)
        if let ca = step.codeAction {
            let cleanTarget = ca.hasResolvedFilePath
                ? StepDisplayPathFormatter.cleanDisplayPath(
                    ca.targetFileUri.isEmpty ? ca.fileName : ca.targetFileUri,
                    workspacePath: workspacePath
                )
                : ""
            let displayName = cleanTarget.isEmpty ? ca.fileName : cleanTarget
            Button {
                onOpenCodeAction(ca, step.stepIndex)
            } label: {
                HStack(spacing: EvidenceCardMetrics.leadGap) {
                    AntigravityFileIconView(
                        path: ca.targetFileUri.isEmpty ? ca.fileName : ca.targetFileUri,
                        size: 16
                    )
                    .frame(width: EvidenceCardMetrics.leadSlotWidth, alignment: .center)

                    Group {
                        if ca.hasResolvedFilePath && !displayName.isEmpty {
                            verbObjectText(
                                verb: lang.t("Edited", "已编辑"),
                                object: displayName
                            )
                        } else {
                            Text(lang.t("Edited file", "已编辑文件"))
                                .font(.footnote)
                                .foregroundStyle(AntigravityTheme.inkSecondary)
                        }
                    }
                    .lineLimit(1)
                    .truncationMode(.middle)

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
                .padding(.leading, EvidenceCardMetrics.rowLeadingInset)
                .padding(.trailing, EvidenceCardMetrics.trailingInset)
                .padding(.vertical, 4)
                .frame(minHeight: EvidenceCardMetrics.rowMinHeight)
                .contentShape(Rectangle())
            }
            .buttonStyle(.plain)
        } else if let vf = step.viewFile {
            let parts = StepDisplayPathFormatter.formatReadStepParts(
                uri: vf.fileUri,
                fallbackFileName: vf.fileName,
                isDirectory: step.type == .listDirectory,
                workspacePath: workspacePath,
                isChinese: isZh
            )
            let rangeLabel = vf.endLine > 0 ? "L\(vf.startLine)–\(vf.endLine)" : nil
            let trailingMeta: String? = {
                switch (parts.metaSuffix, rangeLabel) {
                case let (m?, r?): return "\(m) · \(r)"
                case let (m?, nil): return m
                case let (nil, r?): return r
                case (nil, nil): return nil
                }
            }()
            Button {
                onOpenViewFile(vf, step.stepIndex)
            } label: {
                HStack(spacing: EvidenceCardMetrics.leadGap) {
                    AntigravityFileIconView(
                        path: vf.fileUri.isEmpty ? vf.fileName : vf.fileUri,
                        isDirectory: step.type == .listDirectory,
                        size: 16
                    )
                    .frame(width: EvidenceCardMetrics.leadSlotWidth, alignment: .center)

                    verbObjectText(verb: parts.verb, object: parts.object)
                        .lineLimit(1)
                        .truncationMode(.middle)

                    Spacer(minLength: PocketIonSpacing.s6)

                    if let trailingMeta {
                        Text(trailingMeta)
                            .font(.caption)
                            .monospacedDigit()
                            .foregroundStyle(AntigravityTheme.inkMuted)
                            .lineLimit(1)
                    }

                    Image(systemName: "chevron.right")
                        .font(.system(size: 11, weight: .medium))
                        .foregroundStyle(AntigravityTheme.inkMuted)
                }
                .padding(.leading, EvidenceCardMetrics.rowLeadingInset)
                .padding(.trailing, EvidenceCardMetrics.trailingInset)
                .padding(.vertical, 4)
                .frame(minHeight: EvidenceCardMetrics.rowMinHeight)
                .contentShape(Rectangle())
            }
            .buttonStyle(.plain)
        } else if let sc = step.search {
            let isStepRunning = step.status == .inProgress || step.status == .pending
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
                    HStack(spacing: EvidenceCardMetrics.leadGap) {
                        Group {
                            if isStepRunning {
                                PocketIonRingSpinner(size: 12, tint: AntigravityTheme.inkSecondary, respectsShowDelay: false)
                            } else {
                                Image(systemName: "magnifyingglass")
                                    .font(.system(size: 12.5, weight: .regular))
                                    .foregroundStyle(AntigravityTheme.inkSecondary)
                            }
                        }
                        .frame(width: EvidenceCardMetrics.leadSlotWidth, alignment: .center)

                        verbObjectText(
                            verb: lang.t("Searched", "搜索"),
                            object: sanitizedQuery
                        )
                        .lineLimit(1)
                        .truncationMode(.tail)

                        Spacer(minLength: PocketIonSpacing.s6)

                        if sc.matchCount > 0 {
                            Text(lang.t("\(sc.matchCount) matches", "\(sc.matchCount) 处匹配"))
                                .font(.caption)
                                .foregroundStyle(AntigravityTheme.inkMuted)
                                .lineLimit(1)
                        }

                        Image(systemName: "chevron.down")
                            .font(.system(size: 11, weight: .medium))
                            .foregroundStyle(AntigravityTheme.inkMuted)
                            .rotationEffect(.degrees(isInlineDetailExpanded ? 180 : 0))
                            .animation(inlineExpandAnimation, value: isInlineDetailExpanded)
                    }
                    .padding(.leading, EvidenceCardMetrics.rowLeadingInset)
                    .padding(.trailing, EvidenceCardMetrics.trailingInset)
                    .padding(.vertical, 4)
                    .frame(minHeight: EvidenceCardMetrics.rowMinHeight)
                    .contentShape(Rectangle())
                }
                .buttonStyle(.plain)

                if isInlineDetailExpanded {
                    Text(sanitizedQuery)
                        .font(.caption.monospaced())
                        .foregroundStyle(AntigravityTheme.inkMuted)
                        .fixedSize(horizontal: false, vertical: true)
                        .padding(.leading, EvidenceCardMetrics.textLeadingInset)
                        .padding(.trailing, EvidenceCardMetrics.trailingInset)
                        .padding(.bottom, 6)
                        .transition(.opacity.animation(.easeOut(duration: 0.15)))
                }
            }
        } else if let cmd = step.runCommand {
            let isCmdRunning = step.status == .inProgress || step.status == .pending
            ExecutedCommandExpandableView(
                command: cmd,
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
            let sanitizedUrl = StepDisplayPathFormatter.sanitizeDisplayText(
                rawUrl,
                workspacePath: workspacePath,
                isChinese: isZh
            )
            Button {
                if let url = URL(string: rawUrl), url.scheme == "http" || url.scheme == "https" {
                    openURL(url)
                }
            } label: {
                HStack(spacing: EvidenceCardMetrics.leadGap) {
                    Image(systemName: step.type == .browserSubagent ? "safari" : "globe")
                        .font(.system(size: 12.5, weight: .regular))
                        .foregroundStyle(AntigravityTheme.inkSecondary)
                        .frame(width: EvidenceCardMetrics.leadSlotWidth, alignment: .center)

                    Group {
                        if step.type == .browserSubagent {
                            Text(lang.t("Browser subagent", "浏览器子代理"))
                                .font(.footnote)
                                .foregroundStyle(AntigravityTheme.inkSecondary)
                        } else if !sanitizedUrl.isEmpty {
                            verbObjectText(verb: lang.t("Read", "读取"), object: sanitizedUrl)
                        } else {
                            Text(lang.t("Read web page", "读取网页"))
                                .font(.footnote)
                                .foregroundStyle(AntigravityTheme.inkSecondary)
                        }
                    }
                    .lineLimit(1)
                    .truncationMode(.middle)

                    Spacer(minLength: PocketIonSpacing.s6)

                    Image(systemName: "arrow.up.right")
                        .font(.system(size: 11, weight: .medium))
                        .foregroundStyle(AntigravityTheme.inkMuted)
                }
                .padding(.leading, EvidenceCardMetrics.rowLeadingInset)
                .padding(.trailing, EvidenceCardMetrics.trailingInset)
                .padding(.vertical, 4)
                .frame(minHeight: EvidenceCardMetrics.rowMinHeight)
                .contentShape(Rectangle())
            }
            .buttonStyle(.plain)
        } else if let thinking = step.plannerResponse?.thinking?.trimmingCharacters(in: .whitespacesAndNewlines),
                  !thinking.isEmpty {
            let seconds = Int(step.plannerResponse?.thinkingDurationSeconds ?? 0)
            let thoughtTitle = seconds > 0
                ? lang.t("Thought for \(seconds)s", "已思考 \(seconds) 秒")
                : lang.t("Thought", "思考过程")
            VStack(alignment: .leading, spacing: 0) {
                Button {
                    AntigravityHaptics.selection()
                    withAnimation(inlineExpandAnimation) {
                        isInlineDetailExpanded.toggle()
                    }
                } label: {
                    HStack(spacing: EvidenceCardMetrics.leadGap) {
                        Image(systemName: "sparkles")
                            .font(.system(size: 12.5, weight: .regular))
                            .foregroundStyle(AntigravityTheme.inkSecondary)
                            .frame(width: EvidenceCardMetrics.leadSlotWidth, alignment: .center)

                        Text(thoughtTitle)
                            .font(.footnote)
                            .foregroundStyle(AntigravityTheme.inkSecondary)
                            .lineLimit(1)

                        Spacer(minLength: PocketIonSpacing.s6)

                        Image(systemName: "chevron.down")
                            .font(.system(size: 11, weight: .medium))
                            .foregroundStyle(AntigravityTheme.inkMuted)
                            .rotationEffect(.degrees(isInlineDetailExpanded ? 180 : 0))
                            .animation(inlineExpandAnimation, value: isInlineDetailExpanded)
                    }
                    .padding(.leading, EvidenceCardMetrics.rowLeadingInset)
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
                        .padding(.leading, EvidenceCardMetrics.textLeadingInset)
                        .padding(.trailing, EvidenceCardMetrics.trailingInset)
                        .padding(.bottom, 6)
                        .transition(.opacity.animation(.easeOut(duration: 0.15)))
                }
            }
        } else if let rawSummary = step.displayToolSummary, !rawSummary.isEmpty {
            let isStepRunning = step.status == .inProgress || step.status == .pending
            let summary = StepDisplayPathFormatter.sanitizeDisplayText(
                rawSummary,
                workspacePath: workspacePath,
                isChinese: isZh
            )
            HStack(spacing: EvidenceCardMetrics.leadGap) {
                Group {
                    if isStepRunning {
                        PocketIonRingSpinner(size: 12, tint: AntigravityTheme.inkSecondary, respectsShowDelay: false)
                    } else {
                        Image(systemName: "wrench.and.screwdriver")
                            .font(.system(size: 12.5, weight: .regular))
                            .foregroundStyle(AntigravityTheme.inkSecondary)
                    }
                }
                .frame(width: EvidenceCardMetrics.leadSlotWidth, alignment: .center)

                Text(summary)
                    .font(.footnote)
                    .foregroundStyle(AntigravityTheme.inkSecondary)
                    .lineLimit(1)
                    .truncationMode(.middle)

                Spacer(minLength: PocketIonSpacing.s6)
            }
            .padding(.leading, EvidenceCardMetrics.rowLeadingInset)
            .padding(.trailing, EvidenceCardMetrics.trailingInset)
            .padding(.vertical, 4)
            .frame(minHeight: EvidenceCardMetrics.rowMinHeight)
        } else if (step.isGenericToolStep || step.isUnrecognizedForwardStep)
                    && (step.status == .inProgress || step.status == .pending) {
            HStack(spacing: EvidenceCardMetrics.leadGap) {
                PocketIonRingSpinner(size: 12, tint: AntigravityTheme.inkSecondary, respectsShowDelay: false)
                    .frame(width: EvidenceCardMetrics.leadSlotWidth, alignment: .center)

                Text(lang.t("Tool call", "工具调用"))
                    .font(.footnote)
                    .foregroundStyle(AntigravityTheme.inkSecondary)
                    .lineLimit(1)

                Spacer(minLength: 0)
            }
            .padding(.leading, EvidenceCardMetrics.rowLeadingInset)
            .padding(.trailing, EvidenceCardMetrics.trailingInset)
            .padding(.vertical, 4)
            .frame(minHeight: EvidenceCardMetrics.rowMinHeight)
        }
    }
}

public struct CascadeEvidenceGroupCardView: View {
    @Bindable public var store: AntigravitySessionStore
    public let groupId: String
    public let steps: [CascadeStep]
    public let metadata: CascadeEvidenceGroupMetadata
    public let isTrailingItem: Bool

    public init(
        store: AntigravitySessionStore,
        groupId: String,
        steps: [CascadeStep],
        metadata: CascadeEvidenceGroupMetadata = .empty,
        isTrailingItem: Bool = true
    ) {
        self.store = store
        self.groupId = groupId
        self.steps = steps
        self.metadata = metadata
        self.isTrailingItem = isTrailingItem
    }

    private var lang: AppLanguage { store.appearancePreferences.language }

    private var shouldAnimateLive: Bool {
        !store.isVerificationMode || store.isLiveBackendConnected
    }

    private var resolvedHostLabel: String? {
        let host = store.activeSummary?.originHostName?.trimmingCharacters(in: .whitespacesAndNewlines)
        if let host, !host.isEmpty { return host }
        let active = store.activeHost.hostname.trimmingCharacters(in: .whitespacesAndNewlines)
        return active.isEmpty ? nil : active
    }

    public var body: some View {
        let visibleSteps = steps.filter(\.hasVisibleEvidenceRowContent)
        let isExpanded = store.expandedEvidenceGroupIds.contains(groupId) && !visibleSteps.isEmpty
        let resolvedMeta: CascadeEvidenceGroupMetadata = {
            var m = metadata
            if m.cachedWorkedDurationSeconds == nil {
                m.cachedWorkedDurationSeconds = steps.resolveWorkedDurationSeconds(metadata: metadata)
            }
            if m.filesChangedCount == 0 && !steps.isEmpty {
                m.filesChangedCount = CascadeEvidenceGroupMetadata.countDistinctChangedFiles(in: steps)
            }
            if m.failedCommandCount == 0 && !steps.isEmpty {
                m.failedCommandCount = CascadeEvidenceGroupMetadata.countFailedCommands(in: steps)
            }
            return m
        }()
        let hasActiveStep = metadata.hasActiveWork
            || steps.contains(where: { $0.status == .inProgress || $0.status == .pending })
        let stepLimit = CascadeTimelineRow.defaultInitialExpandedStepLimit
        let isTruncated = isExpanded
            && visibleSteps.count > stepLimit
            && !store.revealedFullEvidenceGroupIds.contains(groupId)
        let displayedSteps = isTruncated ? Array(visibleSteps.prefix(stepLimit)) : visibleSteps

        let currentStep = visibleSteps.last(where: { $0.status == .inProgress || $0.status == .pending })
            ?? visibleSteps.last

        let workspacePath = store.activeSummary?.workspaceUri ?? store.selectedWorkspaceUri

        VStack(alignment: .leading, spacing: 0) {
            CascadeEvidenceGroupHeaderView(
                groupId: groupId,
                stepCount: visibleSteps.count,
                hasActiveStep: hasActiveStep,
                metadata: resolvedMeta,
                currentStep: currentStep,
                resolvedOutcome: resolvedMeta.outcome,
                isExpanded: isExpanded,
                isPlanExpanded: store.expandedStepPlanGroupIds.contains(groupId),
                isTrailingItem: isTrailingItem,
                isCascadeStreaming: store.isCascadeStreaming,
                shouldAnimateLive: shouldAnimateLive,
                workspacePath: workspacePath,
                lang: lang,
                onToggleExpanded: { store.toggleEvidenceGroupExpanded(groupId: groupId) },
                onTogglePlanExpanded: { store.toggleStepPlanExpanded(groupId: groupId) },
                onOpenPlanReview: { store.currentRoute = .planReview }
            )

            if isExpanded {
                ForEach(Array(displayedSteps.enumerated()), id: \.element.id) { idx, step in
                    let pos: EvidenceRowPosition = {
                        if isTruncated {
                            return idx == 0 ? .first : .middle
                        }
                        if displayedSteps.count == 1 { return .only }
                        if idx == 0 { return .first }
                        if idx == displayedSteps.count - 1 { return .last }
                        return .middle
                    }()
                    CascadeEvidenceStepRowView(
                        step: step,
                        position: pos,
                        isTerminalExpanded: store.isTerminalOutputExpanded(for: step),
                        workspacePath: workspacePath,
                        lang: lang,
                        onOpenCodeAction: { ca, stepIdx in
                            if ca.isArtifactFile {
                                let lower = ca.targetFileUri.lowercased()
                                if lower.contains("plan") && lower.hasSuffix(".md") {
                                    store.currentRoute = .planReview
                                } else if store.activeArtifacts.contains(where: { $0.artifactPath == ca.targetFileUri }) {
                                    store.presentedSheet = .richArtifactViewer(artifactPath: ca.targetFileUri)
                                } else {
                                    store.presentedSheet = .fileDiffPreview(filePath: ca.targetFileUri, stepIndex: stepIdx)
                                }
                            } else {
                                store.presentedSheet = .fileDiffPreview(filePath: ca.targetFileUri, stepIndex: stepIdx)
                            }
                        },
                        onOpenViewFile: { vf, stepIdx in
                            store.presentedSheet = .fileDiffPreview(filePath: vf.fileUri, stepIndex: stepIdx)
                        },
                        onToggleTerminalOutput: { _ in
                            store.toggleTerminalOutputExpanded(for: step)
                        },
                        onOpenFullScreenCommand: { cmd, isRunning in
                            store.presentedSheet = .commandOutput(
                                commandLine: cmd.commandLine,
                                output: cmd.outputPreview ?? "",
                                exitCode: cmd.exitCode,
                                durationMs: cmd.durationMs,
                                hostLabel: resolvedHostLabel,
                                isRunning: isRunning
                            )
                        }
                    )
                }

                if isTruncated {
                    CascadeEvidenceShowMoreRowView(
                        groupId: groupId,
                        remainingCount: visibleSteps.count - stepLimit,
                        lang: lang,
                        onShowMore: { store.revealAllEvidenceSteps(groupId: groupId) }
                    )
                }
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
    public let showAssistantFooter: Bool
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
        let ignoredOptimisticIndices = store.unconfirmedOptimisticStepIndices(
            for: step.cascadeId.isEmpty ? store.activeCascadeId : step.cascadeId
        )
        let isActiveWaiting = step.isWaitingForUser
            && !CascadeStep.isSupersededWaitingStep(
                step,
                in: store.activeSteps,
                ignoringStepIndices: ignoredOptimisticIndices
            )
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
                    showFooterActions: shouldAnimateLive,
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
                        if step.status == .error {
                            ErrorMessageStepCardView(step: step, store: store)
                        } else {
                            AntigravityMarkdownView(markdown: prose, variant: .assistant, store: store)
                                .accessibilityElement(children: .contain)
                                .accessibilityIdentifier("step-prose-\(step.stepIndex)")

                            if showAssistantFooter && !stepIsActive && shouldAnimateLive {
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
                                    createdAt: step.createdAt,
                                    stepIndex: step.stepIndex,
                                    isAnimatedRelativeTime: shouldAnimateLive,
                                    selectedFeedback: store.feedbackKind(for: step),
                                    onSelectFeedback: { kind in
                                        store.toggleStepFeedback(for: step, kind: kind)
                                    },
                                    forkTargets: forkTargets,
                                    isHistoricalFork: isHistoricalFork,
                                    isForking: store.isForkingConversation,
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
                    ExecutedCommandExpandableView(
                        command: cmd,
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
                    AntigravityMarkdownView(markdown: prose, variant: .assistant, store: store)
                        .accessibilityElement(children: .contain)
                        .accessibilityIdentifier("step-prose-\(step.stepIndex)")
                }
            }

            // Render interactive approval inline in static ESDD verification mode;
            // in live mode, the active approval or question prompt is docked cleanly above the composer
            // while the step inside the transcript displays a calm status line with zero duplicate buttons.
            if let waitingReq = effectiveWaitingReq {
                let isQuestionGate = (waitingReq.kind == .askQuestion || waitingReq.kind == .elicitation)
                // In live mode, the conversation stream never renders interactive approval popups inline;
                // active approvals are always owned by the bottom dock above the composer.
                let isDockedLiveApproval = shouldAnimateLive
                if isDockedLiveApproval {
                    // Board 034 / 035 Warm-Amber Waiting Divider Line above Docked Approval
                    HStack(spacing: PocketIonSpacing.s10) {
                        Rectangle()
                            .fill(PocketIonAccentSlot.amber.swatchColor.opacity(0.28))
                            .frame(height: 1)
                        Text(
                            isQuestionGate
                                ? lang.t("Waiting for your answer below", "请在下方回答问题")
                                : lang.t("Waiting for your approval below", "等待你在下方审批")
                        )
                        .font(.system(size: 12, weight: .medium))
                        .foregroundStyle(PocketIonAccentSlot.amber.textColor)
                        .fixedSize()
                        Rectangle()
                            .fill(PocketIonAccentSlot.amber.swatchColor.opacity(0.28))
                            .frame(height: 1)
                    }
                    .padding(.vertical, PocketIonSpacing.s6)
                    .accessibilityIdentifier("row-step-waiting-status-\(step.stepIndex)")
                } else {
                    StepInlineApprovalCardView(
                        store: store,
                        step: step,
                        requested: waitingReq,
                        presentationStyle: .inlineCard
                    )
                }
            }
        }
    }
}

/// First-class error renderer for upstream `CORTEX_STEP_TYPE_ERROR_MESSAGE` steps
/// (including legacy offline-cached steps decoded before explicit `errorMessage` support).
///
/// - Terminal errors (the latest renderable step in the active trajectory) render as a compact
///   coral-tinted collapsible disclosure card inspired by Antigravity Desktop: concise headline
///   + optional 1-line cause by default, expanding on tap to reveal `Error ID` and full technical
///   details (`Sherlog`, `TraceID`, HTTP headers), paired with `Copy debug info` and a rich cobalt `Retry` CTA.
/// - Non-terminal / recovered / auto-retried errors (e.g. `API error (attempt 1)` followed by a
///   subsequent retry step or newer turn) collapse into a subtle single-line gray disclosure row
///   so they don't clutter the transcript, while still expanding on tap to expose details & debug info.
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

    private var terminalErrorCardBody: some View {
        let canExpand = presentation.hasExpandableContent

        return VStack(alignment: .leading, spacing: PocketIonSpacing.s10) {
            // Board 078 Calm Coral-Rimmed Error Card (`r=18`, `surfaceCard`, trailing plain `Retry`)
            HStack(alignment: .center, spacing: PocketIonSpacing.s10) {
                Button {
                    guard canExpand else { return }
                    withAnimation(.easeInOut(duration: 0.18)) {
                        isDetailExpanded.toggle()
                    }
                } label: {
                    HStack(alignment: .top, spacing: PocketIonSpacing.s10) {
                        Image(systemName: "exclamationmark.triangle.fill")
                            .font(.system(size: 16, weight: .semibold))
                            .foregroundStyle(PocketIonAccentSlot.coral.textColor)
                            .padding(.top, 1)

                        VStack(alignment: .leading, spacing: 2) {
                            Text(displayHeadline)
                                .font(.system(size: 14, weight: .semibold))
                                .foregroundStyle(AntigravityTheme.inkReading)
                                .lineLimit(isDetailExpanded ? nil : 2)
                                .truncationMode(.tail)
                                .multilineTextAlignment(.leading)
                                .fixedSize(horizontal: false, vertical: true)

                            if let reason = shortReason {
                                Text(reason)
                                    .font(.system(size: 12))
                                    .foregroundStyle(AntigravityTheme.inkSecondary)
                                    .lineLimit(isDetailExpanded ? nil : 2)
                                    .truncationMode(.tail)
                                    .multilineTextAlignment(.leading)
                                    .fixedSize(horizontal: false, vertical: true)
                            }
                        }

                        Spacer(minLength: PocketIonSpacing.s6)
                    }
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
                            .font(.system(size: 12.5, weight: .semibold))
                            .foregroundStyle(AntigravityTheme.inkReading)
                            .padding(.horizontal, PocketIonSpacing.s6)
                            .frame(minHeight: 32)
                    }
                    .buttonStyle(.plain)
                    .accessibilityIdentifier("btn-step-error-retry-\(step.stepIndex)")
                } else if canExpand {
                    Button {
                        withAnimation(.easeInOut(duration: 0.18)) {
                            isDetailExpanded.toggle()
                        }
                    } label: {
                        Image(systemName: isDetailExpanded ? "chevron.up" : "chevron.down")
                            .font(.system(size: 12, weight: .semibold))
                            .foregroundStyle(AntigravityTheme.inkSecondary)
                    }
                    .buttonStyle(.plain)
                }
            }

            if isDetailExpanded {
                VStack(alignment: .leading, spacing: PocketIonSpacing.s8) {
                    Rectangle()
                        .fill(AntigravityTheme.glassHairline)
                        .frame(height: 1)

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
        .padding(.top, PocketIonSpacing.s12)
        .padding(.bottom, PocketIonSpacing.s12)
        .padding(.leading, PocketIonSpacing.s16)
        .padding(.trailing, PocketIonSpacing.s14)
        .frame(maxWidth: .infinity, alignment: .leading)
        .background(AntigravityTheme.surfaceCard)
        .clipShape(RoundedRectangle(cornerRadius: PocketIonRadii.card, style: .continuous))
        .overlay(
            RoundedRectangle(cornerRadius: PocketIonRadii.card, style: .continuous)
                .strokeBorder(PocketIonAccentSlot.coral.swatchColor.opacity(0.30), lineWidth: 1)
        )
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
