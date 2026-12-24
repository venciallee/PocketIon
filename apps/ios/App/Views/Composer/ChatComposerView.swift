import SwiftUI
import PhotosUI
import UniformTypeIdentifiers
import AntigravityData
#if canImport(UIKit)
import UIKit
#endif

/// PocketIon v2 3-Part Floating Liquid Glass Composer (`+ │ text │ one action`) pinned at the bottom of
/// Home (`UE01`) and Chat (`002`, `034`, `035`, `041`, `044`, `045`, `049`, `158`, `159`).
/// - Collapsed single-line: `50pt` floating Liquid Glass pill (`r=25pt`).
/// - Expanded multi-line / with attachments: concentric `r=29pt` glass container (`spring 0.25/1.0`).
/// - Single morphing trailing action slot: `mic` (empty & idle) → monochrome `↑` send (draft/attachments)
///   → neutral circle + coral `■` stop (running & empty).
/// - Voice dictation morphs inline into the 2-row `r=30pt` dictation bar (`× | waveform | 0:07 | ■`) and
///   never auto-sends.
/// - Model & Permissions live inside the `+` Add Context sheet (`091`) and `/model` · `/permissions`.
public struct ChatComposerView: View {
    private enum PendingPostSheetAction: Equatable {
        case photos
        case files
        case focusInput
        case openModel
        case openPermissions
        case openDriveSetup
    }

    private enum ComposerModalSheet: Equatable, Identifiable {
        case addContext
        case modelAndMode
        case permissions
        case queuedMessages
        case feedbackIssue(initialTitle: String?)

        var id: String {
            switch self {
            case .addContext: return "addContext"
            case .modelAndMode: return "modelAndMode"
            case .permissions: return "permissions"
            case .queuedMessages: return "queuedMessages"
            case .feedbackIssue(let initialTitle): return "feedbackIssue-\(initialTitle ?? "")"
            }
        }
    }

    private struct PreparedMediaPayload: Sendable {
        let base64: String
        let mimeType: String
        let byteSize: Int
        let fileExtension: String
    }

    @Bindable public var store: AntigravitySessionStore
    public var placeholderOverride: String?
    public var isHomeComposer: Bool
    public var isHostOffline: Bool
    public var isRemoteSessionOverride: Bool?
    public var externalDraftText: Binding<String>?
    public var presentsInlineSlashPopup: Bool
    public var presentsInlineMentionPopup: Bool
    public var isSendBlocked: Bool
    public var onRequestOpenMentions: ((String) -> Void)?
    public var onRequestOpenActions: (() -> Void)?
    public var onSubmitDraft: ((String) -> Void)?
    public var isWaitingForApproval: Bool?
    public var isWaitingForQuestion: Bool?
    public var hasExistingMessages: Bool?
    public var showsQueuedMessagesPill: Bool
    public var isEditingQueuedMessage: Bool
    public var onSendNow: ((String) -> Void)?
    public var onConfirmQueuedEdit: (() -> Void)?
    public var onUnsendQueuedEdit: (() -> Void)?
    public var onCancelQueuedEdit: (() -> Void)?
    public var onSubmitApprovalFeedback: ((String) -> Void)?
    public var onSubmitQuestionAnswer: ((String) -> Void)?
    public var onSelectHighlightedAutocomplete: (() -> Bool)?
    @FocusState private var isInputFocused: Bool

    @State private var attachedChipLabels: [String]
    @State private var draftMessageText: String
    @State private var standaloneTopSlashCommand: SlashCommandItem? = nil
    @State private var standaloneTopMentionCandidate: ContextCandidateItem? = nil
    @State private var activeModalSheet: ComposerModalSheet? = nil
    @State private var isShowingPhotoPicker: Bool = false
    @State private var isShowingFileImporter: Bool = false
    @State private var pendingPostSheetAction: PendingPostSheetAction? = nil
    @State private var pendingPostSheetTask: Task<Void, Never>? = nil
    @State private var selectedPhotoItems: [PhotosPickerItem] = []
    @State private var isImportingMedia: Bool = false
    @State private var mediaErrorMessage: String? = nil
    @State private var imagePreviewPresentation: ImagePreviewPresentation? = nil
    @State private var viewingPastedTextChip: ComposerAttachmentChip? = nil
    @Namespace private var pastedTextZoomNamespace
    @State private var lastPastedCard: (text: String, at: Date)? = nil
    @State private var voiceManager = VoiceInputManager()
    @State private var voiceRecordingStartedAt: Date? = nil
    @State private var voiceBaselineDraft: String = ""
    @State private var isMentionPopupDismissed: Bool = false
    @State private var isStandaloneSlashPopupForced: Bool = false
    @State private var voiceEditHandoffHighlight: Bool = false
    @State private var voiceEditHandoffTask: Task<Void, Never>? = nil
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @Environment(\.openURL) private var openURL

    public init(
        store: AntigravitySessionStore,
        placeholderOverride: String? = nil,
        isHomeComposer: Bool = false,
        isHostOffline: Bool = false,
        isRemoteSessionOverride: Bool? = nil,
        externalDraftText: Binding<String>? = nil,
        presentsInlineSlashPopup: Bool = true,
        presentsInlineMentionPopup: Bool = true,
        isSendBlocked: Bool = false,
        onRequestOpenMentions: ((String) -> Void)? = nil,
        onRequestOpenActions: (() -> Void)? = nil,
        onSubmitDraft: ((String) -> Void)? = nil,
        isWaitingForApproval: Bool? = nil,
        isWaitingForQuestion: Bool? = nil,
        hasExistingMessages: Bool? = nil,
        showsQueuedMessagesPill: Bool = true,
        isEditingQueuedMessage: Bool = false,
        onSendNow: ((String) -> Void)? = nil,
        onConfirmQueuedEdit: (() -> Void)? = nil,
        onUnsendQueuedEdit: (() -> Void)? = nil,
        onCancelQueuedEdit: (() -> Void)? = nil,
        onSubmitApprovalFeedback: ((String) -> Void)? = nil,
        onSubmitQuestionAnswer: ((String) -> Void)? = nil,
        onSelectHighlightedAutocomplete: (() -> Bool)? = nil
    ) {
        self.store = store
        self.placeholderOverride = placeholderOverride
        self.isHomeComposer = isHomeComposer
        self.isHostOffline = isHostOffline
        self.isRemoteSessionOverride = isRemoteSessionOverride
        self.externalDraftText = externalDraftText
        self.presentsInlineSlashPopup = presentsInlineSlashPopup
        self.presentsInlineMentionPopup = presentsInlineMentionPopup
        self.isSendBlocked = isSendBlocked
        self.onRequestOpenMentions = onRequestOpenMentions
        self.onRequestOpenActions = onRequestOpenActions
        self.onSubmitDraft = onSubmitDraft
        self.isWaitingForApproval = isWaitingForApproval
        self.isWaitingForQuestion = isWaitingForQuestion
        self.hasExistingMessages = hasExistingMessages
        self.showsQueuedMessagesPill = showsQueuedMessagesPill
        self.isEditingQueuedMessage = isEditingQueuedMessage
        self.onSendNow = onSendNow
        self.onConfirmQueuedEdit = onConfirmQueuedEdit
        self.onUnsendQueuedEdit = onUnsendQueuedEdit
        self.onCancelQueuedEdit = onCancelQueuedEdit
        self.onSubmitApprovalFeedback = onSubmitApprovalFeedback
        self.onSubmitQuestionAnswer = onSubmitQuestionAnswer
        self.onSelectHighlightedAutocomplete = onSelectHighlightedAutocomplete
        if isHomeComposer || !store.isVerificationMode || store.hasPairedBackend || store.isLiveBackendConnected {
            self._attachedChipLabels = State(initialValue: isHomeComposer ? [] : store.composerAttachments.map(\.label))
            self._draftMessageText = State(initialValue: externalDraftText?.wrappedValue ?? (isHomeComposer ? store.homeDraftText : store.composerDraftText))
        } else {
            self._attachedChipLabels = State(initialValue: ["@ratelimit.go"])
            self._draftMessageText = State(initialValue: externalDraftText?.wrappedValue ?? "Use 1000/s instead — staging is smaller than prod.")
        }
    }

    private var currentDraftText: String {
        externalDraftText?.wrappedValue ?? draftMessageText
    }

    private func trySelectHighlightedAutocomplete() -> Bool {
        if let onSelectHighlightedAutocomplete, onSelectHighlightedAutocomplete() {
            return true
        }
        if presentsInlineSlashPopup, let cmd = standaloneTopSlashCommand, !activeSlashCommands.isEmpty {
            handleSlashCommandSelection(cmd)
            return true
        }
        if presentsInlineMentionPopup, activeMentionContext != nil, let candidate = standaloneTopMentionCandidate {
            let chip = MentionAutocompleteEngine.toAttachmentChip(
                candidate: candidate,
                workspaceUri: activeMentionWorkspaceUri
            )
            withAnimation(AntigravityMotion.composerChipInsert(reduceMotion: reduceMotion)) {
                if !store.composerAttachments.contains(where: { $0.id == chip.id || $0.label == chip.label }) {
                    store.composerAttachments.append(chip)
                }
                if !attachedChipLabels.contains(chip.label) {
                    attachedChipLabels.append(chip.label)
                }
            }
            let updated = MentionAutocompleteEngine.applySelection(toDraft: currentDraftText)
            setCurrentDraftText(updated)
            return true
        }
        return false
    }

    private func setCurrentDraftText(_ newValue: String) {
        let previous = currentDraftText
        if let externalDraftText {
            if externalDraftText.wrappedValue != newValue {
                externalDraftText.wrappedValue = newValue
            }
        } else if draftMessageText != newValue {
            draftMessageText = newValue
        }
        if newValue != previous {
            voiceManager.handleDraftTextChanged(newValue)
            if store.isSlashPopupDismissedManually {
                store.isSlashPopupDismissedManually = false
            }
            if isMentionPopupDismissed {
                isMentionPopupDismissed = false
            }
            if isStandaloneSlashPopupForced {
                isStandaloneSlashPopupForced = false
            }
        }
    }

    private func addPastedTextCard(_ text: String) {
        // TextField can report one paste twice in a row; the repeat must not add a second card.
        let now = Date()
        if let last = lastPastedCard, last.text == text, now.timeIntervalSince(last.at) < 0.5 { return }
        lastPastedCard = (text, now)
        let chip = ComposerAttachmentChip.pastedText(text: text)
        withAnimation(
            reduceMotion
                ? .easeInOut(duration: 0.2)
                : .spring(response: 0.35, dampingFraction: 0.86)
        ) {
            store.composerAttachments.append(chip)
            if !attachedChipLabels.contains(chip.label) {
                attachedChipLabels.append(chip.label)
            }
        }
    }

    private var lang: AppLanguage { store.appearancePreferences.language }

    private var voiceContextHint: String? {
        var parts: [String] = []
        let trimmedDraft = currentDraftText.trimmingCharacters(in: .whitespacesAndNewlines)
        if !trimmedDraft.isEmpty {
            parts.append(trimmedDraft)
        }
        if !isHomeComposer {
            let recentUserInputs = store.activeSteps
                .compactMap { $0.userInput?.trimmingCharacters(in: .whitespacesAndNewlines) }
                .filter { !$0.isEmpty }
                .suffix(2)
            parts.append(contentsOf: recentUserInputs)
            if let title = store.activeSummary?.title.trimmingCharacters(in: .whitespacesAndNewlines),
               !title.isEmpty, title != "New Conversation" {
                parts.append(title)
            }
        } else {
            let recentTitles = store.summaries
                .prefix(3)
                .map { $0.title.trimmingCharacters(in: .whitespacesAndNewlines) }
                .filter { !$0.isEmpty && $0 != "New Conversation" }
            parts.append(contentsOf: recentTitles)
        }
        let joined = parts.joined(separator: " ")
        return joined.isEmpty ? nil : joined
    }

    private var activeMentionContext: MentionMatchContext? {
        guard presentsInlineMentionPopup, !isMentionPopupDismissed, !isInlineSlashPopupVisible else { return nil }
        return MentionAutocompleteEngine.activeMentionContext(in: currentDraftText)
    }

    private var activeMentionWorkspaceUri: String {
        if !isHomeComposer, let ws = store.activeSummary?.workspaceUri, !ws.isEmpty {
            return ws
        }
        return store.selectedWorkspaceUri
    }

    private var activeMentionInstanceUuidOverride: String? {
        if !isHomeComposer {
            if let uuid = store.activeSummary?.originInstanceUuid?.trimmingCharacters(in: .whitespacesAndNewlines),
               !uuid.isEmpty {
                return uuid
            }
            return nil
        }
        if !AntigravityCloudDetector.isExplicitNoProjectSelection(store.selectedProjectId) {
            let selectedId = store.selectedProjectId.trimmingCharacters(in: .whitespacesAndNewlines)
            if !selectedId.isEmpty,
               let project = store.projects.first(where: { !$0.isNoProject && ($0.id == selectedId || $0.name == selectedId) }),
               let uuid = project.originInstanceUuid?.trimmingCharacters(in: .whitespacesAndNewlines),
               !uuid.isEmpty {
                return uuid
            }
        }
        if case .localHost(let hostId, _) = store.selectedHostScope {
            let trimmed = hostId.trimmingCharacters(in: .whitespacesAndNewlines)
            if !trimmed.isEmpty {
                return trimmed
            }
        }
        return nil
    }

    private var activeSlashCommands: [SlashCommandItem] {
        guard presentsInlineSlashPopup, !store.isSlashPopupDismissedManually else { return [] }
        if isStandaloneSlashPopupForced {
            return store.filteredSlashCommands(
                for: "/",
                isRemoteOverride: resolvedIsRemoteSession,
                isNewConversation: isHomeComposer
            )
        }
        return store.filteredSlashCommands(
            for: currentDraftText,
            isRemoteOverride: resolvedIsRemoteSession,
            isNewConversation: isHomeComposer
        )
    }

    /// Changes when the focused composer needs other `@`, Files, Folders, and `/` content; `nil` while unfocused.
    private var contextPrewarmKey: String? {
        guard isInputFocused, !isHostOffline, !resolvedIsRemoteSession, store.isLiveBackendConnected else { return nil }
        return "\(activeMentionWorkspaceUri)|\(activeMentionInstanceUuidOverride ?? "")"
    }

    private var isInlineSlashPopupVisible: Bool {
        guard presentsInlineSlashPopup, !store.isSlashPopupDismissedManually else { return false }
        return !activeSlashCommands.isEmpty || store.isAwaitingSlashMatches(
            draft: currentDraftText,
            hasMatches: false,
            isRemoteAgent: resolvedIsRemoteSession
        )
    }

    private var activeQueuedMessages: [QueuedMessageItem] {
        guard showsQueuedMessagesPill, !isHomeComposer, !store.activeCascadeId.isEmpty else { return [] }
        let cid = store.activeCascadeId
        let queued = store.queuedMessages.filter { $0.cascadeId == cid }
        // Reading the steps composes the input box again with every step, so only do it when something is queued.
        guard !queued.isEmpty else { return [] }
        let activeClientIds = Set(store.activeSteps.compactMap(\.clientMessageId))
        return queued.filter { !activeClientIds.contains("msg-queued-\($0.id)") }
    }

    private var resolvedIsWaitingForQuestion: Bool {
        guard !isHomeComposer else { return false }
        if let isWaitingForQuestion {
            return isWaitingForQuestion
        }
        guard let kind = store.pendingWaitingStep?.effectiveRequestedInteraction?.kind else {
            return false
        }
        return kind == .askQuestion || kind == .elicitation
    }

    private var resolvedIsWaitingForApproval: Bool {
        guard !isHomeComposer else { return false }
        if let isWaitingForApproval {
            return isWaitingForApproval
        }
        guard let waitingStep = store.pendingWaitingStep else { return false }
        if let kind = waitingStep.effectiveRequestedInteraction?.kind,
           kind == .askQuestion || kind == .elicitation {
            return false
        }
        return true
    }

    private var isWaitingForUserDecision: Bool {
        resolvedIsWaitingForApproval || resolvedIsWaitingForQuestion
    }

    private var effectiveIsSendBlocked: Bool {
        isWaitingForUserDecision ? false : isSendBlocked
    }

    private var resolvedIsExistingChat: Bool {
        guard !isHomeComposer else { return false }
        if let hasExistingMessages {
            return hasExistingMessages
        }
        guard !store.activeCascadeId.isEmpty else { return false }
        if !store.activeSteps.isEmpty {
            return true
        }
        return (store.activeSummary?.stepCount ?? 0) > 0
    }

    private var isMidTurnStreaming: Bool {
        !isHomeComposer && !isWaitingForUserDecision && store.isMidTurnStreamingForComposerDisplay
    }

    private var activeWorkspaceShortName: String? {
        let uri = activeMentionWorkspaceUri.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !uri.isEmpty else { return nil }
        let stripped = uri
            .replacingOccurrences(of: "file://", with: "")
            .trimmingCharacters(in: CharacterSet(charactersIn: "/"))
        let last = stripped.split(separator: "/").last.map(String.init)
        return (last?.isEmpty ?? true) ? nil : last
    }

    private var canSendDraft: Bool {
        let hasText = !currentDraftText.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty
        let hasAttachments = !attachedChipLabels.isEmpty || !store.composerAttachments.isEmpty
        let hasWorkflow = !(store.composerWorkflowCommand?.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty ?? true)
        return hasText || hasAttachments || hasWorkflow
    }

    private var hasAttachmentsOrWorkflow: Bool {
        !attachedChipLabels.isEmpty
            || !store.composerAttachments.isEmpty
            || isImportingMedia
            || !(store.composerWorkflowCommand?.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty ?? true)
    }

    private var trailingActionMode: PocketIonComposerActionMode {
        if voiceManager.isVoiceSessionUIActive {
            return .voiceStop
        }
        if isEditingQueuedMessage {
            return .confirmEdit
        }
        if canSendDraft {
            return .send
        }
        // Check `!isHomeComposer` BEFORE `store.isCascadeStreamingForDisplay` so Home composer
        // never evaluates or subscribes to active-chat `stepsByCascadeId` when empty.
        if !isHomeComposer && store.isCascadeStreamingForDisplay {
            return .stop
        }
        return .mic
    }

    private var resolvedIsRemoteSession: Bool {
        isRemoteSessionOverride ?? store.isActiveSessionCloud
    }

    /// Two-state floating Liquid Glass composer (`v2-ds-composer-model`):
    /// - Collapsed (`50pt` `r=25` single row): empty draft, not focused, no attachments/workflow, voice inactive, not editing queued message.
    /// - Expanded (concentric `r=29` two rows): focused, holding a draft, holding attachments/workflow, voice active, or editing a queued message.
    private var isComposerExpanded: Bool {
        if isEditingQueuedMessage {
            return true
        }
        return ComposerModelChipFormatting.isComposerExpanded(
            isInputFocused: isInputFocused,
            draftText: currentDraftText,
            hasAttachmentsOrWorkflow: hasAttachmentsOrWorkflow,
            isVoiceActive: voiceManager.isVoiceSessionUIActive
        )
    }

    /// Something is above the text inside the box: a queued edit, attachments, a workflow or an error.
    private func composerHasHeaderStrip(isVoiceActive: Bool) -> Bool {
        if voiceManager.errorMessage != nil || mediaErrorMessage != nil { return true }
        guard !isVoiceActive else { return false }
        return isEditingQueuedMessage || hasAttachmentsOrWorkflow
    }

    private func trailingActionAccessibilityId(for mode: PocketIonComposerActionMode) -> String {
        switch mode {
        case .mic:
            return PocketIonAccessibilityID.Composer.mic
        case .send:
            return PocketIonAccessibilityID.Composer.send
        case .stop:
            return PocketIonAccessibilityID.Composer.stop
        case .voiceStop:
            return PocketIonAccessibilityID.Composer.voiceStop
        case .confirmEdit:
            return PocketIonAccessibilityID.Composer.confirmQueuedEdit
        }
    }

    private func trailingActionAccessibilityLabel(
        for mode: PocketIonComposerActionMode,
        isMidTurn: Bool
    ) -> String {
        switch mode {
        case .mic:
            return lang.t("Dictate message", "语音输入")
        case .send:
            if isMidTurn {
                return lang.t(
                    "Send (queues while the agent runs). Long-press to send now",
                    "发送（运行中将排队发送，长按立即发送）"
                )
            }
            return lang.t("Send message", "发送消息")
        case .stop:
            return lang.t("Stop response", "停止回复")
        case .voiceStop:
            return lang.t("Stop dictation and edit", "停止收音并编辑")
        case .confirmEdit:
            if currentDraftText.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
                return lang.t("Unsend queued message", "撤回排队消息")
            }
            return lang.t("Save", "保存")
        }
    }

    private var resolvedPlaceholder: String {
        if voiceManager.isStarting {
            return lang.t("Starting microphone…", "正在启动麦克风…")
        }
        if voiceManager.isRecording || voiceManager.isFinishingForSend {
            return lang.t("Listening…", "正在聆听…")
        }
        if let placeholderOverride {
            return placeholderOverride
        }
        if isEditingQueuedMessage {
            return lang.t("Edit message (empty to unsend)…", "编辑消息（清空即撤回）…")
        }
        if !isHomeComposer {
            if resolvedIsWaitingForQuestion {
                return lang.t("Or type your own answer…", "或输入你的回答…")
            }
            if resolvedIsWaitingForApproval {
                return lang.t("Or tell the agent what to do instead…", "或者告诉 agent 改做什么…")
            }
            if isHostOffline {
                return lang.t("Queue a message for when it’s back", "离线排队，恢复连接后自动发送")
            }
            if isMidTurnStreaming {
                return lang.t("Queue for after this turn…", "本轮结束后发送…")
            }
            if resolvedIsExistingChat {
                return lang.t("Reply…", "回复…")
            }
        }
        return lang.t("Ask anything…", "输入任何问题…")
    }

    public var body: some View {
        let isVoiceActive = voiceManager.isVoiceSessionUIActive
        let expanded = isComposerExpanded
        let hasHeaderStrip = composerHasHeaderStrip(isVoiceActive: isVoiceActive)
        let isBorderElevated = isInputFocused || isVoiceActive
        let shellCornerRadius: CGFloat = isVoiceActive
            ? PocketIonRadii.floatingTabBar
            : PocketIonSpec.Composer.corner
        let shellShape = RoundedRectangle(cornerRadius: shellCornerRadius, style: .continuous)

        VStack(alignment: .leading, spacing: PocketIonSpacing.s8) {
            // Contextual Slash Command Popup (fallback when embedded standalone without a parent floating host)
            if isInlineSlashPopupVisible {
                let hasActiveSlashQuery = !isStandaloneSlashPopupForced
                    && !(SlashCommandItem.activeSlashContext(in: currentDraftText)?.query.isEmpty ?? true)
                SlashCommandAutocompletePopupView(
                    commands: activeSlashCommands,
                    workspaceName: activeWorkspaceShortName,
                    language: lang,
                    maxHeight: 360,
                    hasActiveQuery: hasActiveSlashQuery,
                    isLoading: !resolvedIsRemoteSession && store.isRefreshingSlashCommands,
                    onSelect: { cmd in
                        handleSlashCommandSelection(cmd)
                    },
                    onTopCommandChanged: { top in
                        standaloneTopSlashCommand = top
                    },
                    onDismiss: {
                        store.isSlashPopupDismissedManually = true
                        isStandaloneSlashPopupForced = false
                    }
                )
                .layoutPriority(2)
            }

            // Categorized @Mention Autocomplete Popup (fallback when embedded standalone without a parent floating host)
            if let mentionCtx = activeMentionContext {
                ComposerMentionAutocompleteHostView(
                    store: store,
                    mentionContext: mentionCtx,
                    isCloudSession: resolvedIsRemoteSession,
                    workspaceUri: activeMentionWorkspaceUri,
                    instanceUuidOverride: activeMentionInstanceUuidOverride,
                    language: lang,
                    maxHeight: 360,
                    onSelectCandidate: { candidate in
                        let chip = MentionAutocompleteEngine.toAttachmentChip(
                            candidate: candidate,
                            workspaceUri: activeMentionWorkspaceUri
                        )
                        withAnimation(AntigravityMotion.composerChipInsert(reduceMotion: reduceMotion)) {
                            if !store.composerAttachments.contains(where: { $0.id == chip.id || $0.label == chip.label }) {
                                store.composerAttachments.append(chip)
                            }
                            if !attachedChipLabels.contains(chip.label) {
                                attachedChipLabels.append(chip.label)
                            }
                        }
                        let updated = MentionAutocompleteEngine.applySelection(toDraft: currentDraftText)
                        setCurrentDraftText(updated)
                    },
                    onSelectGoogleDrive: {
                        if MentionAutocompleteEngine.hasGoogleDrivePluginEnabled(in: store.customizations.plugins) {
                            let updated = MentionAutocompleteEngine.appendMentionTrigger(
                                toDraft: MentionAutocompleteEngine.applySelection(toDraft: currentDraftText),
                                token: "@drive:"
                            )
                            setCurrentDraftText(updated)
                        } else {
                            isMentionPopupDismissed = true
                            dismissComposerKeyboard()
                            store.openGlobalCustomizations()
                        }
                    },
                    onTopCandidateChanged: { top in
                        standaloneTopMentionCandidate = top
                    },
                    onDismiss: {
                        isMentionPopupDismissed = true
                    }
                )
                .layoutPriority(2)
            }

            // Floating Liquid Glass "Queued · N" Pill (legacy fallback; disabled once v3 inline queued bubbles are wired)
            if showsQueuedMessagesPill && !isHomeComposer && !activeQueuedMessages.isEmpty && !isVoiceActive && !isEditingQueuedMessage {
                queuedMessagesTray
                    .transition(
                        reduceMotion
                            ? .opacity
                            : .move(edge: .bottom).combined(with: .opacity)
                    )
                    .accessibilityElement(children: .contain)
                    .accessibilityIdentifier("composer-queued-messages-strip")
            }

            // Voice Dictation Privacy / Edit Hint Caption (Board 044 & Board 159)
            if isVoiceActive {
                Text(lang.t("On-device dictation · tap ■ to edit before sending", "端侧语音听写 · 点 ■ 停止并编辑后再发送"))
                    .pocketIonFont(.footnote, maxPointSize: 15)
                    .foregroundStyle(AntigravityTheme.inkSecondary)
                    .frame(maxWidth: .infinity, alignment: .center)
                    .transition(.opacity)
                    .accessibilityIdentifier("composer-voice-hint")
            }

            // 3-Part Floating Liquid Glass Composer (`+ │ text │ one action`, Board 002 & Board 158)
            AntigravityGlassEffectGroup(spacing: PocketIonSpacing.s6) {
                VStack(alignment: .leading, spacing: PocketIonSpacing.s8) {
                    // In-Place Queued Message Edit Header Strip (`v2-ios-queued-edit`)
                    if isEditingQueuedMessage && !isVoiceActive {
                        PocketIonComposerQueuedEditBar(
                            title: lang.t("Editing queued message", "正在编辑排队消息"),
                            cancelAccessibilityLabel: lang.t("Cancel editing", "取消编辑")
                        ) {
                            cancelQueuedMessageEdit()
                        }
                        .padding(.horizontal, ComposerRowsLayout.openTextInset)
                        .transition(
                            reduceMotion
                                ? .opacity
                                : .move(edge: .top).combined(with: .opacity)
                        )
                    }

                    // Context, Image & Pasted-Text Cards Strip (Board 002, 041 & v2-ios-longtext-composer)
                    if (!store.composerAttachments.isEmpty || !attachedChipLabels.isEmpty || isImportingMedia) && !isVoiceActive {
                        let legacyLabels = attachedChipLabels.filter { label in
                            !store.composerAttachments.contains(where: { $0.label == label })
                        }
                        ScrollView(.horizontal, showsIndicators: false) {
                            HStack(spacing: PocketIonSpacing.s8) {
                                ForEach(store.composerAttachments) { chip in
                                    attachmentChipView(for: chip)
                                        .transition(
                                            reduceMotion
                                                ? .opacity
                                                : .scale(scale: chip.isPastedText ? 0.92 : 0.86).combined(with: .opacity)
                                        )
                                }
                                ForEach(legacyLabels, id: \.self) { label in
                                    attachmentChipView(for: label)
                                        .transition(
                                            reduceMotion
                                                ? .opacity
                                                : .scale(scale: 0.86).combined(with: .opacity)
                                        )
                                }
                                if isImportingMedia {
                                    HStack(spacing: PocketIonSpacing.s6) {
                                        PocketIonRingSpinner(size: 13)
                                        Text(lang.t("Adding photo…", "正在添加图片…"))
                                            .pocketIonFont(.footnote, maxPointSize: 15)
                                            .foregroundStyle(AntigravityTheme.inkSecondary)
                                    }
                                    .padding(.horizontal, PocketIonSpacing.s12)
                                    .frame(height: PocketIonMetrics.AttachmentChip.height)
                                    .pocketIonGlassNestedSurface(.composerNestedChip, in: Capsule())
                                }
                            }
                            .padding(.horizontal, ComposerRowsLayout.textStart)
                        }
                        .contentShape(Rectangle())
                        .onTapGesture {
                            focusComposerInput()
                        }
                        .animation(
                            reduceMotion
                                ? .easeInOut(duration: 0.2)
                                : .spring(response: 0.35, dampingFraction: 0.86),
                            value: store.composerAttachments.map(\.id)
                        )
                        .animation(AntigravityMotion.composerChipInsert(reduceMotion: reduceMotion), value: attachedChipLabels)
                    }

                    // Workflow Command Pill (e.g. `/automation` or `/browser`)
                    if !isVoiceActive,
                       let rawWorkflow = store.composerWorkflowCommand?.trimmingCharacters(in: .whitespacesAndNewlines),
                       !rawWorkflow.isEmpty {
                        let workflowName = rawWorkflow.hasPrefix("/") ? String(rawWorkflow.dropFirst()) : rawWorkflow
                        let workflowDisplay = "/\(workflowName)"
                        let workflowIcon: String = {
                            switch workflowName.lowercased() {
                            case "automation": return "clock.fill"
                            case "browser": return "globe"
                            default: return "sparkles"
                            }
                        }()
                        HStack(spacing: PocketIonSpacing.s6) {
                            Button {
                                withAnimation(AntigravityMotion.composerChipInsert(reduceMotion: reduceMotion)) {
                                    store.composerWorkflowCommand = nil
                                }
                            } label: {
                                HStack(spacing: PocketIonSpacing.s6) {
                                    Image(systemName: workflowIcon)
                                        .font(.system(size: PocketIonMetrics.IconSize.inline - 0.5, weight: .semibold))
                                        .foregroundStyle(PromptCapsuleColors.slashForeground)
                                    Text(workflowDisplay)
                                        .pocketIonFont(.monoSmall, maxPointSize: 15)
                                        .fontWeight(.semibold)
                                        .foregroundStyle(PromptCapsuleColors.slashForeground)
                                    Image(systemName: "xmark")
                                        .font(.system(size: PocketIonMetrics.AttachmentChip.removeGlyphSize, weight: .bold))
                                        .foregroundStyle(PromptCapsuleColors.slashForeground.opacity(0.75))
                                }
                                .padding(.horizontal, PocketIonSpacing.s10)
                                .frame(height: PocketIonMetrics.AttachmentChip.height)
                                .background(PromptCapsuleColors.slashFill, in: Capsule())
                                .overlay(
                                    Capsule()
                                        .strokeBorder(PromptCapsuleColors.slashBorder, lineWidth: 1)
                                )
                                .contentShape(Capsule())
                            }
                            .buttonStyle(.plain)
                            .accessibilityLabel(lang.t("Workflow \(workflowName). Tap to remove.", "工作流 \(workflowName)，点击移除"))
                            .accessibilityIdentifier("composer-workflow-chip")

                            Spacer(minLength: 0)
                        }
                        .padding(.horizontal, ComposerRowsLayout.textStart)
                    }

                    if let voiceErr = voiceManager.errorMessage {
                        Text(voiceErr)
                            .pocketIonFont(.caption1, maxPointSize: 14)
                            .foregroundStyle(PocketIonAccentSlot.amber.textColor)
                            .padding(.horizontal, ComposerRowsLayout.textStart)
                            .accessibilityIdentifier("composer-voice-error")
                            .onTapGesture {
                                voiceManager.clearError()
                            }
                    }

                    if let mediaErr = mediaErrorMessage {
                        Text(mediaErr)
                            .pocketIonFont(.caption1, maxPointSize: 14)
                            .foregroundStyle(PocketIonAccentSlot.amber.textColor)
                            .padding(.horizontal, ComposerRowsLayout.textStart)
                    }

                    // The row with + and the one button stays at the bottom in both states; opening only moves the
                    // text up a line and fades the model in. NEVER unmounts the TextField across the states or voice!
                    ComposerRowsLayout(
                        isExpanded: expanded,
                        topInset: isVoiceActive ? 0 : (hasHeaderStrip ? PocketIonSpacing.s2 : PocketIonSpacing.s6)
                    ) {
                        ZStack {
                            if isVoiceActive {
                                // Voice bar (`× | waveform | 0:07 | ■`)
                                inlineVoiceControlRow
                                    .transition(.opacity)
                            } else {
                                HStack(spacing: PocketIonSpacing.s8) {
                                    composerPlusButton
                                        .layoutPriority(2)
                                    if expanded {
                                        ComposerModelChipView(
                                            store: store,
                                            conversationCascadeId: isHomeComposer ? nil : store.activeCascadeId,
                                            lang: lang,
                                            reduceMotion: reduceMotion
                                        ) {
                                            openComposerSheet(.modelAndMode)
                                        }
                                        .layoutPriority(1)
                                        .transition(modelChipTransition)
                                    }
                                    Color.clear
                                        .frame(minWidth: 0, maxWidth: .infinity)
                                        .frame(height: PocketIonSpec.Composer.button)
                                        .contentShape(Rectangle())
                                        .onTapGesture {
                                            focusComposerInput()
                                        }
                                        .accessibilityHidden(true)
                                    composerTrailingActionSlot
                                        .layoutPriority(2)
                                }
                                .transition(.opacity)
                                .accessibilityElement(children: .contain)
                                .accessibilityIdentifier("composer-idle-toolbar")
                            }
                        }

                        ZStack(alignment: isVoiceActive ? .topLeading : .leading) {
                            TextField(
                                resolvedPlaceholder,
                                text: Binding(
                                    get: { currentDraftText },
                                    set: { newValue in
                                        if MentionAutocompleteEngine.isAutocompleteReturnInsertion(
                                            previous: currentDraftText,
                                            updated: newValue
                                        ), trySelectHighlightedAutocomplete() {
                                            return
                                        }
                                        if !voiceManager.isVoiceSessionUIActive,
                                           let extraction = LongText.extractLongPaste(
                                               previous: currentDraftText,
                                               updated: newValue,
                                               columns: LongText.defaultColumns,
                                               limit: LongTextDeviceThreshold.lineLimit
                                           ) {
                                            addPastedTextCard(extraction.card.text)
                                            let targetRemaining = extraction.remainingText
                                            if targetRemaining == currentDraftText {
                                                setCurrentDraftText(targetRemaining + "\u{200B}")
                                                Task { @MainActor in
                                                    if currentDraftText == targetRemaining + "\u{200B}" {
                                                        setCurrentDraftText(targetRemaining)
                                                    }
                                                }
                                            } else {
                                                setCurrentDraftText(targetRemaining)
                                            }
                                            return
                                        }
                                        setCurrentDraftText(newValue)
                                    }
                                ),
                                prompt: Text(resolvedPlaceholder).foregroundStyle(AntigravityTheme.inkMuted),
                                axis: .vertical
                            )
                            .lineLimit(1...PocketIonMetrics.Composer.maxVisibleLines)
                            .font(.system(size: 16))
                            .foregroundStyle(AntigravityTheme.inkReading)
                            .focused($isInputFocused)
                            .onChange(of: currentDraftText) { _, newValue in
                                voiceManager.handleDraftTextChanged(newValue)
                                guard externalDraftText == nil else { return }
                                if isHomeComposer {
                                    if store.homeDraftText != newValue {
                                        store.homeDraftText = newValue
                                    }
                                } else if store.composerDraftText != newValue {
                                    store.composerDraftText = newValue
                                }
                            }
                            .onSubmit {
                                if trySelectHighlightedAutocomplete() {
                                    return
                                }
                                if isEditingQueuedMessage {
                                    confirmQueuedMessageEdit()
                                } else {
                                    submitMessage()
                                }
                            }
                            .padding(.horizontal, ComposerRowsLayout.textFieldInset)
                            .padding(.vertical, PocketIonSpacing.s4)
                            .background(
                                RoundedRectangle(cornerRadius: 10, style: .continuous)
                                    .fill(AntigravityTheme.inkReading.opacity(voiceEditHandoffHighlight ? 0.10 : 0.0))
                                    .allowsHitTesting(false)
                            )
                            .opacity(isVoiceActive ? 0.0 : 1.0)
                            .allowsHitTesting(!isVoiceActive)
                            .accessibilityIdentifier(PocketIonAccessibilityID.Composer.textInput)
                            // The new width is there at once: a text view that gets another size on every frame of the
                            // spring lays out its text, caret and selection each time, while the keyboard comes up.
                            .animation(nil, value: expanded)

                            if isVoiceActive {
                                voiceLiveTranscriptRow
                                    .padding(.horizontal, ComposerRowsLayout.textFieldInset)
                                    .padding(.top, PocketIonSpacing.s2)
                                    .padding(.bottom, PocketIonSpacing.s2)
                                    .transition(.opacity)
                            }
                        }
                        .frame(
                            maxWidth: .infinity,
                            minHeight: ComposerRowsLayout.textLineHeight,
                            alignment: isVoiceActive ? .topLeading : .leading
                        )
                        .background {
                            if !isVoiceActive {
                                Color.clear
                                    .contentShape(Rectangle())
                                    .onTapGesture {
                                        focusComposerInput()
                                    }
                                    .accessibilityHidden(true)
                            }
                        }
                        .offset(expanded ? .zero : ComposerRowsLayout.oneRowTextShift)
                    }
                }
                .padding(
                    isVoiceActive
                        ? EdgeInsets(top: PocketIonSpacing.s10, leading: PocketIonSpacing.s10, bottom: PocketIonSpacing.s10, trailing: PocketIonSpacing.s10)
                        : EdgeInsets(
                            top: hasHeaderStrip ? PocketIonSpacing.s10 : PocketIonSpec.Composer.inset,
                            leading: PocketIonSpec.Composer.inset,
                            bottom: PocketIonSpec.Composer.inset,
                            trailing: PocketIonSpec.Composer.inset
                        )
                )
                .frame(minHeight: PocketIonSpec.Composer.height)
                .background {
                    if !isVoiceActive {
                        Color.clear
                            .contentShape(shellShape)
                            .allowsHitTesting(!isInputFocused)
                            .onTapGesture {
                                focusComposerInput()
                            }
                            .accessibilityHidden(true)
                    }
                }
                .antigravityLiquidGlass(in: shellShape, isInteractive: false)
                .overlay {
                    if isBorderElevated {
                        shellShape
                            .strokeBorder(AntigravityTheme.specularRimFocusTop, lineWidth: 1)
                            .allowsHitTesting(false)
                    }
                }
                .contentShape(shellShape)
                .gesture(
                    DragGesture(minimumDistance: 36, coordinateSpace: .local)
                        .onEnded { value in
                            // Board 159: swipe left on the voice bar cancels dictation & restores draft
                            if voiceManager.isVoiceSessionUIActive,
                               value.translation.width < -52,
                               abs(value.translation.height) < 48 {
                                triggerVoiceHaptic(.soft)
                                voiceManager.cancelRecordingAndRestoreDraft()
                            }
                        },
                    including: isVoiceActive ? .all : .subviews
                )
                .animation(
                    isVoiceActive
                        ? AntigravityMotion.voiceStartMorph(reduceMotion: reduceMotion)
                        : AntigravityMotion.composerHeight(reduceMotion: reduceMotion),
                    value: expanded
                )
                .animation(
                    isVoiceActive
                        ? AntigravityMotion.voiceStartMorph(reduceMotion: reduceMotion)
                        : AntigravityMotion.voiceStopMorph(reduceMotion: reduceMotion),
                    value: isVoiceActive
                )
                .animation(
                    AntigravityMotion.composerHeight(reduceMotion: reduceMotion),
                    value: isEditingQueuedMessage
                )
            }
        }
        .animation(AntigravityMotion.composerQueuePill(reduceMotion: reduceMotion), value: activeQueuedMessages.count)
        .onAppear {
            let isLiveSurface = !store.isVerificationMode || store.hasPairedBackend || store.isLiveBackendConnected
            if isHomeComposer {
                if currentDraftText != store.homeDraftText {
                    setCurrentDraftText(store.homeDraftText)
                }
            } else if isLiveSurface {
                if currentDraftText != store.composerDraftText {
                    setCurrentDraftText(store.composerDraftText)
                }
            } else if !store.composerDraftText.isEmpty && currentDraftText.isEmpty {
                setCurrentDraftText(store.composerDraftText)
            }
            if !store.composerAttachments.isEmpty {
                attachedChipLabels = store.composerAttachments.map(\.label)
            }
        }
        .onChange(of: isEditingQueuedMessage) { _, editingNow in
            if editingNow && !voiceManager.isVoiceSessionUIActive {
                isInputFocused = true
            }
        }
        .onChange(of: voiceManager.isVoiceSessionUIActive) { _, isActive in
            if isActive {
                voiceRecordingStartedAt = Date()
                voiceBaselineDraft = currentDraftText
            } else {
                voiceRecordingStartedAt = nil
                voiceBaselineDraft = ""
            }
        }
        .onChange(of: store.activeCascadeId) { _, _ in
            if !isHomeComposer {
                voiceManager.stopRecording()
            }
            if activeModalSheet == .queuedMessages {
                activeModalSheet = nil
            }
        }
        .onChange(of: activeQueuedMessages.count) { _, newCount in
            if newCount == 0 && activeModalSheet == .queuedMessages {
                activeModalSheet = nil
            }
        }
        .onChange(of: store.homeDraftText) { _, newValue in
            guard externalDraftText == nil else { return }
            if isHomeComposer && draftMessageText != newValue {
                draftMessageText = newValue
            }
        }
        .onChange(of: store.composerDraftText) { _, newValue in
            guard externalDraftText == nil else { return }
            if !isHomeComposer && draftMessageText != newValue {
                draftMessageText = newValue
            }
        }
        .onChange(of: store.composerAttachments.map(\.id)) { _, _ in
            if !store.composerAttachments.isEmpty || !store.isVerificationMode || isHomeComposer {
                attachedChipLabels = store.composerAttachments.map(\.label)
            }
        }
        .onChange(of: selectedPhotoItems) { _, newItems in
            guard !newItems.isEmpty else { return }
            let picked = newItems
            selectedPhotoItems = []
            Task {
                await importSelectedPhotoItems(picked)
            }
        }
        .task(id: contextPrewarmKey) {
            guard contextPrewarmKey != nil else { return }
            // Let the keyboard animation finish first.
            try? await Task.sleep(for: .milliseconds(350))
            guard !Task.isCancelled else { return }
            await store.prewarmComposerContext(
                workspaceUri: activeMentionWorkspaceUri,
                isCloudSession: resolvedIsRemoteSession,
                instanceUuidOverride: activeMentionInstanceUuidOverride
            )
        }
        .onDisappear {
            if isInputFocused || !isHomeComposer {
                dismissComposerKeyboard()
            } else {
                isInputFocused = false
            }
            voiceManager.stopRecording()
            voiceEditHandoffTask?.cancel()
            voiceEditHandoffTask = nil
            pendingPostSheetTask?.cancel()
            pendingPostSheetTask = nil
        }
        .background {
            // Isolate PhotosPicker and FileImporter on separate sibling presentation anchors so
            // iOS 18+ SwiftUI never stacks multiple modal presentation hosts on the same view.
            Color.clear
                .frame(width: 0, height: 0)
                .photosPicker(
                    isPresented: $isShowingPhotoPicker,
                    selection: $selectedPhotoItems,
                    maxSelectionCount: 5,
                    matching: .images
                )
            Color.clear
                .frame(width: 0, height: 0)
                .fileImporter(
                    isPresented: $isShowingFileImporter,
                    allowedContentTypes: [.item, .pdf, .image, .audio, .movie, .zip],
                    allowsMultipleSelection: true
                ) { result in
                    if case .success(let urls) = result {
                        Task {
                            await importSelectedFileURLs(urls)
                        }
                    }
                }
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
            Color.clear
                .frame(width: 0, height: 0)
                .fullScreenCover(item: $viewingPastedTextChip) { chip in
                    let fullText = chip.decodedPastedText ?? ""
                    let card = LongTextCard(
                        index: 0,
                        text: fullText,
                        title: chip.label,
                        size: LongText.size(fullText, lineThreshold: LongTextDeviceThreshold.lineLimit),
                        layout: LongText.layout(fullText, monoLineThreshold: LongTextDeviceThreshold.lineLimit)
                    )
                    LongTextViewerView(
                        card: card,
                        store: store,
                        onClose: { viewingPastedTextChip = nil },
                        onEdit: { editPastedTextChipInComposer(chip) }
                    )
                    .pocketIonZoomTransitionDestination(sourceID: chip.id, in: pastedTextZoomNamespace)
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
            Color.clear
                .frame(width: 0, height: 0)
                .sheet(item: $viewingPastedTextChip) { chip in
                    let fullText = chip.decodedPastedText ?? ""
                    let card = LongTextCard(
                        index: 0,
                        text: fullText,
                        title: chip.label,
                        size: LongText.size(fullText, lineThreshold: LongTextDeviceThreshold.lineLimit),
                        layout: LongText.layout(fullText, monoLineThreshold: LongTextDeviceThreshold.lineLimit)
                    )
                    LongTextViewerView(
                        card: card,
                        store: store,
                        onClose: { viewingPastedTextChip = nil },
                        onEdit: { editPastedTextChipInComposer(chip) }
                    )
                    .pocketIonZoomTransitionDestination(sourceID: chip.id, in: pastedTextZoomNamespace)
                }
            #endif
        }
        .sheet(item: $activeModalSheet, onDismiss: {
            presentPendingPostSheetActionIfNeeded()
        }) { sheet in
            switch sheet {
            case .addContext:
                AddContextSheetView(
                    store: store,
                    startExpanded: true,
                    showHomeBackdrop: false,
                    isPresentedAsNativeSheet: true,
                    isCloudSession: resolvedIsRemoteSession,
                    isNewConversationContext: isHomeComposer,
                    workspaceUri: activeMentionWorkspaceUri,
                    instanceUuidOverride: activeMentionInstanceUuidOverride,
                    onAddLabels: { added in
                        for item in added where !attachedChipLabels.contains(item) {
                            attachedChipLabels.append(item)
                        }
                    },
                    onAttachChips: { chips in
                        for chip in chips {
                            if !store.composerAttachments.contains(where: { $0.id == chip.id || $0.label == chip.label }) {
                                store.composerAttachments.append(chip)
                            }
                            if !attachedChipLabels.contains(chip.label) {
                                attachedChipLabels.append(chip.label)
                            }
                        }
                    },
                    onPickPhotos: {
                        pendingPostSheetAction = .photos
                        activeModalSheet = nil
                    },
                    onPickDeviceFile: {
                        pendingPostSheetAction = .files
                        activeModalSheet = nil
                    },
                    // The `@` and `/` popups are plain overlays: open them at once, while the sheet slides away.
                    onTriggerMentions: { token in
                        openMentionPopup(token: token)
                        pendingPostSheetAction = .focusInput
                        activeModalSheet = nil
                    },
                    onTriggerActions: {
                        openActionsPopup()
                        pendingPostSheetAction = .focusInput
                        activeModalSheet = nil
                    },
                    onActivateBrowserWorkflow: {
                        store.composerWorkflowCommand = "/browser"
                        activeModalSheet = nil
                    },
                    onOpenDriveSetup: {
                        pendingPostSheetAction = .openDriveSetup
                        activeModalSheet = nil
                    },
                    onOpenModel: {
                        pendingPostSheetAction = .openModel
                        activeModalSheet = nil
                    },
                    onOpenPermissions: {
                        pendingPostSheetAction = .openPermissions
                        activeModalSheet = nil
                    },
                    onDismiss: {
                        activeModalSheet = nil
                    }
                )

            case .modelAndMode:
                ModelAndModeSheetView(
                    store: store,
                    isPresentedAsNativeSheet: true,
                    conversationCascadeId: isHomeComposer ? nil : store.activeCascadeId,
                    onDismiss: {
                        activeModalSheet = nil
                    }
                )
                .pocketIonModalSheetPresentation(preset: .tallLarge)

            case .permissions:
                PermissionsSheetView(
                    store: store,
                    isRemoteOverride: resolvedIsRemoteSession,
                    isGlobalSettings: isHomeComposer,
                    conversationCascadeId: isHomeComposer ? "" : store.activeCascadeId,
                    onDismiss: {
                        activeModalSheet = nil
                    }
                )
                .pocketIonModalSheetPresentation(
                    preset: .custom([.height(resolvedIsRemoteSession ? 364 : 436), .large])
                )

            case .queuedMessages:
                QueuedMessagesSheetView(
                    store: store,
                    cascadeId: store.activeCascadeId,
                    onEditItem: { id in
                        store.restoreQueuedMessageToComposer(id: id)
                        activeModalSheet = nil
                        Task { @MainActor in
                            try? await Task.sleep(for: .milliseconds(220))
                            isInputFocused = true
                        }
                    },
                    onDismiss: {
                        activeModalSheet = nil
                    }
                )

            case .feedbackIssue(let initialTitle):
                FeedbackIssueSheetView(
                    initialTitle: initialTitle,
                    environment: GitHubFeedbackService.currentEnvironmentSnapshot(for: store),
                    language: lang,
                    onCompleted: { outcome in
                        setCurrentDraftText("")
                        if isHomeComposer {
                            store.homeDraftText = ""
                        } else {
                            store.composerDraftText = ""
                        }
                        switch outcome {
                        case .posted(let issue):
                            store.postActionFeedback(.feedbackPosted(issueNumber: issue.number)) {
                                if let url = URL(string: issue.htmlURL) {
                                    openURL(url)
                                }
                            }
                        case .openedInBrowser(let bodyCopiedSeparately):
                            if bodyCopiedSeparately {
                                store.postActionFeedback(.feedbackBodyCopied())
                            }
                        }
                    },
                    onClose: {
                        activeModalSheet = nil
                    }
                )
                .pocketIonModalSheetPresentation(preset: .largeOnly)
            }
        }
    }

    // MARK: - Floating Liquid Glass "Queued · N" Pill (Board 045 & Board 158)

    private func queuedPreviewText(for queued: QueuedMessageItem) -> String {
        let trimmed = queued.text.trimmingCharacters(in: .whitespacesAndNewlines)
        if !trimmed.isEmpty {
            return trimmed.replacingOccurrences(of: "\n", with: " ")
        }
        let labels = queued.attachments.map(\.label).filter { !$0.isEmpty }
        if !labels.isEmpty {
            return labels.joined(separator: ", ")
        }
        let count = queued.attachments.count
        return count == 1
            ? lang.t("1 attachment", "1 个附件")
            : lang.t("\(count) attachments", "\(count) 个附件")
    }

    @ViewBuilder
    private var queuedMessagesTray: some View {
        if let head = activeQueuedMessages.first {
            let count = activeQueuedMessages.count
            let isMultiple = count >= 2
            let preview = queuedPreviewText(for: head)

            HStack {
                Spacer(minLength: PocketIonSpacing.s16)

                PocketIonQueuedBannerPill(
                    count: count,
                    label: lang.t("Queued · \(count)", "排队中 · \(count)"),
                    accessibilityIdentifier: "btn-queued-bubble"
                ) {
                    openComposerSheet(.queuedMessages)
                }
                .contentShape(.contextMenuPreview, Capsule())
                .contextMenu {
                    Button {
                        AntigravityHaptics.selection()
                        openComposerSheet(.queuedMessages)
                    } label: {
                        Label(
                            isMultiple
                                ? lang.t("View all \(count) queued", "查看全部 \(count) 条")
                                : lang.t("Show full message", "查看全文"),
                            systemImage: "arrow.up.left.and.arrow.down.right"
                        )
                    }
                    .accessibilityIdentifier("btn-queued-menu-show-all")

                    Button {
                        AntigravityHaptics.lightImpact()
                        withAnimation(AntigravityMotion.disclosure(reduceMotion: reduceMotion)) {
                            store.steerOrSendQueuedMessage(id: head.id)
                        }
                    } label: {
                        Label(
                            isMultiple
                                ? (store.isCascadeStreamingForDisplay
                                    ? lang.t("Steer next now", "立即引导下一条")
                                    : lang.t("Send next now", "立即发送下一条"))
                                : (store.isCascadeStreamingForDisplay
                                    ? lang.t("Steer now", "立即引导")
                                    : lang.t("Send now", "立即发送")),
                            systemImage: store.isCascadeStreamingForDisplay ? "bolt.fill" : "arrow.up"
                        )
                    }
                    .accessibilityIdentifier("btn-queued-menu-send-now")

                    Button {
                        AntigravityHaptics.selection()
                        let targetId = isMultiple ? (activeQueuedMessages.last?.id ?? head.id) : head.id
                        store.restoreQueuedMessageToComposer(id: targetId)
                        isInputFocused = true
                    } label: {
                        Label(
                            isMultiple
                                ? lang.t("Undo last queued", "撤回最近一条")
                                : lang.t("Edit in composer", "回填编辑"),
                            systemImage: "arrow.uturn.backward"
                        )
                    }
                    .accessibilityIdentifier("btn-queued-menu-undo")

                    Divider()

                    Button(role: .destructive) {
                        AntigravityHaptics.lightImpact()
                        let idsToRemove = isMultiple ? activeQueuedMessages.map(\.id) : [head.id]
                        withAnimation(AntigravityMotion.disclosure(reduceMotion: reduceMotion)) {
                            for id in idsToRemove {
                                store.removeQueuedMessage(id: id)
                            }
                        }
                    } label: {
                        Label(
                            isMultiple
                                ? lang.t("Clear all (\(count))", "清空全部 (\(count))")
                                : lang.t("Remove", "删除"),
                            systemImage: "trash"
                        )
                    }
                    .accessibilityIdentifier("btn-queued-menu-delete")
                }
                .accessibilityLabel(
                    isMultiple
                        ? lang.t(
                            "\(count) queued messages. \(preview). Tap to manage.",
                            "\(count) 条排队消息：\(preview)，点击管理"
                        )
                        : lang.t(
                            "Queued message: \(preview). Tap to manage.",
                            "排队消息：\(preview)，点击管理"
                        )
                )
            }
        }
    }

    private func focusComposerInput() {
        guard !voiceManager.isVoiceSessionUIActive else { return }
        if !isInputFocused {
            isInputFocused = true
        }
    }

    private func openComposerSheet(_ sheet: ComposerModalSheet) {
        dismissComposerKeyboard()
        activeModalSheet = sheet
    }

    private func dismissComposerKeyboard() {
        isInputFocused = false
        #if canImport(UIKit)
        UIApplication.shared.sendAction(#selector(UIResponder.resignFirstResponder), to: nil, from: nil, for: nil)
        for scene in UIApplication.shared.connectedScenes {
            guard let windowScene = scene as? UIWindowScene else { continue }
            for window in windowScene.windows {
                _ = window.endEditing(true)
            }
        }
        #endif
    }

    private enum VoiceHapticKind {
        case light
        case soft
        case medium
    }

    private func triggerVoiceHaptic(_ kind: VoiceHapticKind) {
        #if canImport(UIKit) && os(iOS)
        let style: UIImpactFeedbackGenerator.FeedbackStyle = switch kind {
        case .light: .light
        case .soft: .soft
        case .medium: .medium
        }
        let generator = UIImpactFeedbackGenerator(style: style)
        generator.impactOccurred()
        #endif
    }

    /// Brief tactile accent wash + keyboard focus handoff when stopping dictation into text editing.
    private func triggerVoiceEditHandoffHighlight() {
        voiceEditHandoffTask?.cancel()
        guard !currentDraftText.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty else { return }
        isInputFocused = true
        withAnimation(.easeOut(duration: 0.16)) {
            voiceEditHandoffHighlight = true
        }
        voiceEditHandoffTask = Task { @MainActor in
            try? await Task.sleep(for: .milliseconds(260))
            guard !Task.isCancelled else { return }
            withAnimation(.easeOut(duration: 0.34)) {
                voiceEditHandoffHighlight = false
            }
        }
    }

    // MARK: - Attachment Chip / Image Thumbnail Preview

    #if canImport(UIKit)
    @MainActor
    private static let thumbnailImageCache: NSCache<NSString, UIImage> = {
        let cache = NSCache<NSString, UIImage>()
        cache.countLimit = 48
        return cache
    }()

    @MainActor
    private static func cachedThumbnailImage(for chip: ComposerAttachmentChip) -> UIImage? {
        let cacheKey = "\(chip.id):\(chip.byteSize ?? 0)" as NSString
        if let cached = thumbnailImageCache.object(forKey: cacheKey) {
            AntigravityImageCache.cacheThumbnail(cached, itemId: chip.id, uri: nil)
            return cached
        }
        guard let b64 = chip.inlineBase64Data,
              let thumbImage = AntigravityImageCache.decodeFillThumbnail(
                  base64Data: b64,
                  targetWidthPx: 168,
                  targetHeightPx: 168,
                  maxCeilingPx: 640
              ) else {
            return nil
        }
        thumbnailImageCache.setObject(thumbImage, forKey: cacheKey)
        AntigravityImageCache.cacheThumbnail(thumbImage, itemId: chip.id, uri: nil)
        return thumbImage
    }
    #endif

    private func editPastedTextChipInComposer(_ chip: ComposerAttachmentChip) {
        let fullText = chip.decodedPastedText ?? ""
        viewingPastedTextChip = nil
        withAnimation(AntigravityMotion.composerChipInsert(reduceMotion: reduceMotion)) {
            store.composerAttachments.removeAll { $0.id == chip.id }
            attachedChipLabels = store.composerAttachments.map(\.label)
        }
        guard !fullText.isEmpty else { return }
        let existing = currentDraftText
        let merged = existing.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty
            ? fullText
            : "\(fullText)\n\n\(existing)"
        setCurrentDraftText(merged)
        focusComposerInput()
    }

    @ViewBuilder
    private func attachmentChipView(for chip: ComposerAttachmentChip) -> some View {
        if chip.isPastedText {
            pastedTextChipView(for: chip)
        } else {
            attachmentChipView(for: chip.label)
        }
    }

    private func pastedTextChipView(for chip: ComposerAttachmentChip) -> some View {
        let fullText = chip.decodedPastedText ?? ""
        let cardSize = LongText.size(fullText, lineThreshold: LongTextDeviceThreshold.lineLimit)
        let subtitle = cardSize.subtitle(isChinese: lang == .zhHans)
        return ZStack(alignment: .topTrailing) {
            Button {
                AntigravityHaptics.selection()
                dismissComposerKeyboard()
                viewingPastedTextChip = chip
            } label: {
                HStack(alignment: .center, spacing: 10) {
                    ZStack {
                        RoundedRectangle(cornerRadius: 9, style: .continuous)
                            .fill(AntigravityTheme.inkReading.opacity(0.08))
                            .frame(width: 36, height: 36)
                        Image(systemName: "doc.text")
                            .font(.system(size: 16, weight: .medium))
                            .foregroundStyle(AntigravityTheme.inkReading)
                    }
                    .accessibilityHidden(true)

                    VStack(alignment: .leading, spacing: 1) {
                        Text(chip.label)
                            .font(.system(size: 14.5, weight: .semibold))
                            .foregroundStyle(AntigravityTheme.inkReading)
                            .lineLimit(1)
                            .truncationMode(.tail)
                        Text(subtitle)
                            .font(.system(size: 12.5, weight: .regular))
                            .foregroundStyle(AntigravityTheme.inkSecondary)
                            .lineLimit(1)
                            .truncationMode(.tail)
                    }
                    .frame(maxWidth: .infinity, alignment: .leading)
                }
                .padding(.horizontal, 10)
                .frame(width: 204, height: 56, alignment: .leading)
                .background(AntigravityTheme.surfaceBubble, in: RoundedRectangle(cornerRadius: 12, style: .continuous))
                .overlay(
                    RoundedRectangle(cornerRadius: 12, style: .continuous)
                        .strokeBorder(AntigravityTheme.cardBorder, lineWidth: 1)
                )
            }
            .buttonStyle(AntigravityTactileButtonStyle(pressedScale: 0.96, pressedOpacity: 0.92))
            .accessibilityLabel(lang.t("\(chip.label). \(subtitle).", "\(chip.label)。\(subtitle)。"))
            .accessibilityIdentifier("composer-pasted-text-card-\(chip.id)")
            .pocketIonZoomTransitionSource(id: chip.id, in: pastedTextZoomNamespace)

            Button {
                withAnimation(AntigravityMotion.composerChipInsert(reduceMotion: reduceMotion)) {
                    store.composerAttachments.removeAll { $0.id == chip.id }
                    attachedChipLabels = store.composerAttachments.map(\.label)
                }
            } label: {
                Image(systemName: "xmark")
                    .font(.system(size: 9, weight: .bold))
                    .foregroundStyle(Color.white)
                    .frame(width: 20, height: 20)
                    .background(Color.black.opacity(0.72), in: Circle())
                    .overlay(
                        Circle()
                            .strokeBorder(Color.white.opacity(0.25), lineWidth: 0.75)
                    )
            }
            .buttonStyle(.plain)
            .offset(x: 4, y: -4)
            .accessibilityLabel(lang.t("Remove \(chip.label)", "移除 \(chip.label)"))
            .accessibilityIdentifier("composer-pasted-text-remove-\(chip.id)")
        }
        .padding(.top, 4)
        .padding(.trailing, 4)
        .accessibilityElement(children: .contain)
        .accessibilityIdentifier("composer-pasted-text-chip-\(chip.id)")
    }

    @ViewBuilder
    private func attachmentChipView(for label: String) -> some View {
        let chip = store.composerAttachments.first(where: { $0.label == label })
        #if canImport(UIKit)
        if let chip,
           chip.kind == .imageScreenshot,
           let uiImage = Self.cachedThumbnailImage(for: chip) {
            ZStack(alignment: .topTrailing) {
                Button {
                    openComposerImagePreview(startingAt: chip)
                } label: {
                    Image(uiImage: uiImage)
                        .resizable()
                        .scaledToFill()
                        .frame(width: 56, height: 56)
                        .clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous))
                        .overlay(
                            RoundedRectangle(cornerRadius: 12, style: .continuous)
                                .strokeBorder(AntigravityTheme.cardBorder, lineWidth: 1)
                        )
                }
                .buttonStyle(AntigravityTactileButtonStyle(pressedScale: 0.94, pressedOpacity: 0.90))
                .accessibilityLabel(lang.t("Preview image \(label)", "预览图片 \(label)"))
                .accessibilityIdentifier("composer-image-preview-\(label)")

                Button {
                    attachedChipLabels.removeAll { $0 == label }
                    store.composerAttachments.removeAll { $0.label == label }
                } label: {
                    Image(systemName: "xmark")
                        .font(.system(size: 9, weight: .bold))
                        .foregroundStyle(Color.white)
                        .frame(width: 20, height: 20)
                        .background(Color.black.opacity(0.72), in: Circle())
                        .overlay(
                            Circle()
                                .strokeBorder(Color.white.opacity(0.25), lineWidth: 0.75)
                        )
                }
                .buttonStyle(.plain)
                .offset(x: 4, y: -4)
                .accessibilityLabel(lang.t("Remove image \(label)", "移除图片 \(label)"))
                .accessibilityIdentifier("composer-image-remove-\(label)")
            }
            .padding(.top, 4)
            .padding(.trailing, 4)
            .accessibilityElement(children: .contain)
            .accessibilityIdentifier("composer-image-chip-\(label)")
        } else {
            textAttachmentChipButton(label: label, chip: chip, isMedia: chip?.inlineBase64Data != nil)
        }
        #else
        textAttachmentChipButton(label: label, chip: chip, isMedia: chip?.inlineBase64Data != nil)
        #endif
    }

    private func openComposerImagePreview(startingAt tappedChip: ComposerAttachmentChip) {
        let imageChips = store.composerAttachments.filter {
            $0.kind == .imageScreenshot && !($0.inlineBase64Data ?? "").isEmpty
        }
        let items = imageChips.map(ImagePreviewItem.fromComposerChip)
        guard !items.isEmpty else { return }
        let startIndex = imageChips.firstIndex(where: { $0.id == tappedChip.id || $0.label == tappedChip.label }) ?? 0
        AntigravityHaptics.selection()
        dismissComposerKeyboard()
        imagePreviewPresentation = ImagePreviewPresentation(items: items, initialIndex: startIndex)
    }

    private func textAttachmentChipButton(
        label: String,
        chip: ComposerAttachmentChip?,
        isMedia: Bool
    ) -> some View {
        let parsedCapsule = chip.map { UserPromptCapsuleParser.fromComposerChip($0) }
            ?? UserPromptCapsuleParser.classifyChip(label)
        let removeChip: () -> Void = {
            withAnimation(AntigravityMotion.composerChipInsert(reduceMotion: reduceMotion)) {
                attachedChipLabels.removeAll { $0 == label }
                store.composerAttachments.removeAll { $0.label == label }
            }
        }
        return Group {
            if isMedia {
                PocketIonAttachmentChip(
                    label: parsedCapsule.label,
                    systemImage: "paperclip",
                    isMonospaced: false,
                    removeAccessibilityLabel: lang.t("Remove \(parsedCapsule.label)", "移除 \(parsedCapsule.label)"),
                    onRemove: removeChip
                )
            } else {
                Button(action: removeChip) {
                    PromptCapsulePillView(capsule: parsedCapsule, showRemoveIcon: true)
                }
                .buttonStyle(.plain)
            }
        }
        .accessibilityLabel(label)
        .accessibilityIdentifier(
            label.contains("ratelimit")
                ? "composer-chip-ratelimit"
                : "composer-chip-\(label)"
        )
    }

    // MARK: - 3-Part Floating Liquid Glass Composer Controls (Board 002, 041, 044, 158, 159)

    private var composerPlusButton: some View {
        PocketIonComposerPlusButton(
            slotSize: PocketIonSpec.Composer.button,
            accessibilityLabel: lang.t("Add context and permissions", "添加上下文与权限"),
            accessibilityIdentifier: PocketIonAccessibilityID.Composer.addContext
        ) {
            openComposerSheet(.addContext)
        }
        .overlay(alignment: .topTrailing) {
            ComposerCollapsedTurboDot(
                store: store,
                isHomeComposer: isHomeComposer,
                isRemoteSession: resolvedIsRemoteSession
            )
            .padding(PocketIonSpacing.s4)
        }
    }

    @ViewBuilder
    private var composerTrailingActionSlot: some View {
        let mode = trailingActionMode
        let hasWorkflow = !(store.composerWorkflowCommand?.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty ?? true)
        let isFeedbackDraft = !hasWorkflow && SlashCommandItem.isFeedbackCommand(currentDraftText)
        let isActionDisabled = (mode == .send && effectiveIsSendBlocked && !isFeedbackDraft)
        let isMidTurn = (mode == .send && isMidTurnStreaming && !isFeedbackDraft)

        PocketIonComposerActionButton(
            mode: mode,
            slotSize: PocketIonSpec.Composer.button,
            isDisabled: isActionDisabled,
            accessibilityLabel: trailingActionAccessibilityLabel(for: mode, isMidTurn: isMidTurn),
            accessibilityIdentifier: trailingActionAccessibilityId(for: mode)
        ) {
            handleTrailingAction()
        }
        .contentShape(.contextMenuPreview, Circle())
        .contextMenu {
            if mode == .mic {
                Section(lang.t("Voice Dictation Language", "语音识别语言")) {
                    ForEach(VoiceDictationLanguage.allCases) { option in
                        Button {
                            voiceManager.selectLanguage(
                                option,
                                existingDraft: currentDraftText,
                                appLanguage: lang,
                                contextTextHint: voiceContextHint
                            ) { updatedDraft in
                                setCurrentDraftText(updatedDraft)
                            }
                        } label: {
                            if voiceManager.preferredLanguage == option {
                                Label(option.localizedTitle(for: lang), systemImage: "checkmark")
                            } else {
                                Text(option.localizedTitle(for: lang))
                            }
                        }
                    }
                }
            } else if isMidTurn && !effectiveIsSendBlocked {
                // v3 Simple (`v2-ios-typing`): tap Send queues; long-press offers single "Send now" action.
                Button {
                    AntigravityHaptics.lightImpact()
                    submitMessage(deliveryStrategyOverride: .nextInvocation, isSendNowAction: true)
                } label: {
                    Label(
                        lang.t("Send now", "立即发送"),
                        systemImage: "arrow.up"
                    )
                }
                .accessibilityIdentifier("btn-send-menu-send-now")
            }
        }
    }

    /// The model fades in where the text was, and is gone at once when the text comes back down to that place.
    private var modelChipTransition: AnyTransition {
        AnyTransition.asymmetric(
            insertion: AnyTransition.opacity.animation(AntigravityMotion.composerToolbarFade(reduceMotion: reduceMotion)),
            removal: AnyTransition.identity
        )
    }

    /// Live dictation transcript row (Board 044 & 159):
    /// Confirmed prefix renders in primary ink; trailing tentative clause renders in secondary ink.
    @ViewBuilder
    private var voiceLiveTranscriptRow: some View {
        let trimmed = currentDraftText.trimmingCharacters(in: .whitespacesAndNewlines)
        if trimmed.isEmpty {
            Text(
                voiceManager.isStarting
                    ? lang.t("Starting microphone…", "正在启动麦克风…")
                    : lang.t("Listening…", "正在聆听…")
            )
            .font(.system(size: 16, weight: .regular))
            .foregroundStyle(AntigravityTheme.inkSecondary)
            .lineLimit(3)
            .frame(maxWidth: .infinity, alignment: .leading)
        } else {
            let split = splitVoiceTranscriptSegments(fullDraft: trimmed, baseline: voiceBaselineDraft)
            let confirmed = Text(split.confirmed).foregroundStyle(AntigravityTheme.inkReading)
            let tentative = Text(split.tentative).foregroundStyle(AntigravityTheme.inkSecondary)
            let caret = Text(verbatim: "|").foregroundStyle(AntigravityTheme.inkReading)
            Text("\(confirmed)\(tentative)\(caret)")
                .font(.system(size: 16, weight: .regular))
                .accessibilityLabel(trimmed)
            .lineLimit(3)
            .frame(maxWidth: .infinity, alignment: .leading)
        }
    }

    private func splitVoiceTranscriptSegments(fullDraft: String, baseline: String) -> (confirmed: String, tentative: String) {
        let cleanBaseline = baseline.trimmingCharacters(in: .whitespacesAndNewlines)
        if !cleanBaseline.isEmpty, fullDraft.hasPrefix(cleanBaseline) {
            let tail = String(fullDraft.dropFirst(cleanBaseline.count))
            return (cleanBaseline, tail)
        }
        // Highlight the trailing in-progress word/clause softly while earlier words stay crisp primary ink
        if let lastBreak = fullDraft.lastIndex(where: { $0 == " " || $0 == "，" || $0 == "," || $0 == "。" || $0 == "." }) {
            let confirmed = String(fullDraft[...lastBreak])
            let tentative = String(fullDraft[fullDraft.index(after: lastBreak)...])
            return (confirmed, tentative)
        }
        return (fullDraft, "")
    }

    /// 2nd row of the inline Liquid Glass voice dictation bar (Board 044 & 159):
    /// `40×40 ×` cancel | `36pt` live scrolling waveform | isolated `0:07` timer | `40×40` inverted `■` stop-to-edit.
    /// Voice NEVER auto-sends: stopping hands off editable text + keyboard focus back to the composer.
    private var inlineVoiceControlRow: some View {
        HStack(spacing: PocketIonSpacing.s10) {
            PocketIonSheetNestedIconButton(
                systemImage: "xmark",
                diameter: 40,
                iconSize: 15,
                iconWeight: .bold,
                accessibilityLabel: lang.t("Cancel dictation", "取消语音输入"),
                accessibilityIdentifier: PocketIonAccessibilityID.Composer.voiceCancel
            ) {
                triggerVoiceHaptic(.soft)
                voiceManager.cancelRecordingAndRestoreDraft()
            }

            VoiceWaveformStripView(
                feed: voiceManager.waveformFeed,
                isStarting: voiceManager.isStarting,
                isRecording: voiceManager.isRecording,
                isFlushing: voiceManager.isFinishingForSend,
                revealProgress: 1.0
            )
            .frame(maxWidth: .infinity)
            .frame(height: 36)
            .allowsHitTesting(false)
            .accessibilityElement(children: .ignore)
            .accessibilityLabel(
                voiceManager.isStarting
                    ? lang.t("Starting microphone", "正在启动麦克风")
                    : (voiceManager.isFinishingForSend
                        ? lang.t("Finalizing speech", "正在收尾语音")
                        : lang.t("Listening to voice input", "正在聆听语音输入"))
            )
            .accessibilityIdentifier("composer-voice-waveform")

            VoiceElapsedTimerLabel(startedAt: voiceRecordingStartedAt)

            PocketIonComposerActionButton(
                mode: .voiceStop,
                isExpanded: false,
                isDisabled: voiceManager.isFinishingForSend,
                accessibilityLabel: lang.t("Stop dictation and edit", "停止收音并编辑"),
                accessibilityIdentifier: PocketIonAccessibilityID.Composer.voiceStop
            ) {
                triggerVoiceHaptic(.light)
                voiceManager.stopRecordingAndKeepDraft()
                triggerVoiceEditHandoffHighlight()
            }
        }
        .accessibilityElement(children: .contain)
        .accessibilityIdentifier("composer-voice-recording-bar")
    }

    // MARK: - Post-Sheet Action Handoff (PhotosPicker, FileImporter, Mentions, Actions, Drive Setup)

    private func presentPendingPostSheetActionIfNeeded() {
        guard let next = pendingPostSheetAction else { return }
        pendingPostSheetAction = nil
        pendingPostSheetTask?.cancel()
        if next == .focusInput { isInputFocused = true }
        pendingPostSheetTask = Task { @MainActor in
            // Allow UIKit sheet dismissal transition to finish cleanly before presenting system pickers or navigation.
            try? await Task.sleep(for: .milliseconds(220))
            guard !Task.isCancelled, activeModalSheet == nil else { return }
            switch next {
            case .photos:
                isShowingPhotoPicker = true
            case .files:
                isShowingFileImporter = true
            case .focusInput:
                // UIKit can drop first responder requests made while the sheet is still leaving.
                if !isInputFocused { isInputFocused = true }
            case .openModel:
                activeModalSheet = .modelAndMode
            case .openPermissions:
                activeModalSheet = .permissions
            case .openDriveSetup:
                store.openGlobalCustomizations()
            }
        }
    }

    private func openMentionPopup(token: String) {
        if let onRequestOpenMentions {
            onRequestOpenMentions(token)
        } else {
            setCurrentDraftText(MentionAutocompleteEngine.appendMentionTrigger(toDraft: currentDraftText, token: token))
            isMentionPopupDismissed = false
        }
    }

    private func openActionsPopup() {
        store.isSlashPopupDismissedManually = false
        if let onRequestOpenActions {
            onRequestOpenActions()
        } else if let prepared = MentionAutocompleteEngine.prepareSlashTriggerDraft(forDraft: currentDraftText) {
            setCurrentDraftText(prepared)
        } else {
            isStandaloneSlashPopupForced = true
        }
    }

    private func importSelectedPhotoItems(_ items: [PhotosPickerItem]) async {
        isImportingMedia = true
        mediaErrorMessage = nil
        defer { isImportingMedia = false }

        let existingImageCount = store.composerAttachments.filter {
            $0.kind == .imageScreenshot && !($0.inlineBase64Data ?? "").isEmpty
        }.count
        let expectedTotalImages = existingImageCount + items.count

        var failedCount = 0
        for item in items {
            let preferredMime = item.supportedContentTypes.first?.preferredMIMEType
            guard let rawData = try? await item.loadTransferable(type: Data.self), !rawData.isEmpty else {
                failedCount += 1
                continue
            }
            let prepared = await Task.detached(priority: .userInitiated) {
                Self.prepareImagePayload(
                    from: rawData,
                    preferredMimeType: preferredMime,
                    expectedTotalImages: expectedTotalImages
                )
            }.value
            guard let prepared else {
                failedCount += 1
                continue
            }
            let label = uniqueAttachmentLabel(base: "photo", ext: prepared.fileExtension)
            let chipId = UUID().uuidString
            let chip = ComposerAttachmentChip(
                id: chipId,
                kind: .imageScreenshot,
                label: label,
                targetUri: "attachment://photo/\(chipId)/\(label)",
                mimeType: prepared.mimeType,
                byteSize: prepared.byteSize,
                inlineBase64Data: prepared.base64
            )
            store.composerAttachments.append(chip)
            if !attachedChipLabels.contains(label) {
                attachedChipLabels.append(label)
            }
        }
        await rebalanceAttachedImagesIfNeeded()
        if failedCount > 0 {
            mediaErrorMessage = failedCount == 1
                ? lang.t("Could not load 1 selected photo.", "无法加载 1 张所选照片。")
                : lang.t("Could not load \(failedCount) selected photos.", "无法加载 \(failedCount) 张所选照片。")
        }
    }

    private func importSelectedFileURLs(_ urls: [URL]) async {
        isImportingMedia = true
        mediaErrorMessage = nil
        defer { isImportingMedia = false }

        let incomingImageCount = urls.filter {
            ["png", "jpg", "jpeg", "webp", "heic", "heif", "gif"].contains($0.pathExtension.lowercased())
        }.count
        let existingImageCount = store.composerAttachments.filter {
            $0.kind == .imageScreenshot && !($0.inlineBase64Data ?? "").isEmpty
        }.count
        let expectedTotalImages = max(1, existingImageCount + incomingImageCount)

        var failedCount = 0
        for url in urls {
            let ext = url.pathExtension.lowercased()
            let originalName = url.lastPathComponent.isEmpty ? "file" : url.lastPathComponent
            let kind: ComposerAttachmentChip.Kind = {
                if ext == "pdf" { return .pdfDocument }
                if ext == "zip" { return .archiveZip }
                if ["png", "jpg", "jpeg", "webp", "heic", "heif", "gif"].contains(ext) { return .imageScreenshot }
                if ["m4a", "mp3", "wav", "aac", "flac"].contains(ext) { return .audioRecording }
                if ["mp4", "mov", "m4v"].contains(ext) { return .videoClip }
                return .genericFile
            }()
            let inferredMime = UTType(filenameExtension: ext)?.preferredMIMEType ?? "application/octet-stream"

            let prepared: PreparedMediaPayload? = await Task.detached(priority: .userInitiated) {
                let accessed = url.startAccessingSecurityScopedResource()
                defer {
                    if accessed { url.stopAccessingSecurityScopedResource() }
                }
                guard let rawData = try? Data(contentsOf: url), !rawData.isEmpty else {
                    return nil
                }
                if kind == .imageScreenshot {
                    return Self.prepareImagePayload(
                        from: rawData,
                        preferredMimeType: inferredMime,
                        expectedTotalImages: expectedTotalImages
                    )
                }
                let maxFileBytes = 8 * 1024 * 1024
                guard rawData.count <= maxFileBytes else { return nil }
                return PreparedMediaPayload(
                    base64: rawData.base64EncodedString(),
                    mimeType: inferredMime,
                    byteSize: rawData.count,
                    fileExtension: ext.isEmpty ? "bin" : ext
                )
            }.value

            guard let prepared else {
                failedCount += 1
                continue
            }

            let chipLabel: String = {
                if kind == .imageScreenshot && (ext == "heic" || ext == "heif") {
                    let stem = (originalName as NSString).deletingPathExtension
                    return "\(stem).\(prepared.fileExtension)"
                }
                return originalName
            }()
            let uniqueLabel = attachedChipLabels.contains(chipLabel)
                ? uniqueAttachmentLabel(base: (chipLabel as NSString).deletingPathExtension, ext: prepared.fileExtension)
                : chipLabel
            let chipId = UUID().uuidString
            let chip = ComposerAttachmentChip(
                id: chipId,
                kind: kind,
                label: uniqueLabel,
                targetUri: "attachment://file/\(chipId)/\(uniqueLabel)",
                mimeType: prepared.mimeType,
                byteSize: prepared.byteSize,
                inlineBase64Data: prepared.base64
            )
            store.composerAttachments.append(chip)
            if !attachedChipLabels.contains(uniqueLabel) {
                attachedChipLabels.append(uniqueLabel)
            }
        }
        await rebalanceAttachedImagesIfNeeded()
        if failedCount > 0 {
            mediaErrorMessage = lang.t("Some files could not be attached (exceeds 8 MB or unreadable).", "部分文件无法附加（超过 8 MB 或不可读）。")
        }
    }

    private func rebalanceAttachedImagesIfNeeded() async {
        let snapshot = store.composerAttachments
        guard InlineMediaBudget.totalInlineImageRawBytes(in: snapshot) > InlineMediaBudget.maxTotalTurnImageBytes else {
            return
        }
        let imageCount = snapshot.filter {
            $0.kind == .imageScreenshot && !($0.inlineBase64Data ?? "").isEmpty
        }.count
        guard imageCount > 0 else { return }
        let perChipBudget = InlineMediaBudget.perImageByteBudget(totalImageCount: imageCount)
        let rebalanced = await Task.detached(priority: .userInitiated) {
            snapshot.map { chip -> ComposerAttachmentChip in
                guard chip.kind == .imageScreenshot,
                      let b64 = chip.inlineBase64Data,
                      !b64.isEmpty else {
                    return chip
                }
                let currentBytes = chip.byteSize ?? InlineMediaBudget.estimatedRawBytesFromBase64(b64.count)
                guard currentBytes > perChipBudget,
                      let raw = Data(base64Encoded: b64),
                      let recompressed = Self.prepareImagePayload(
                          from: raw,
                          preferredMimeType: chip.mimeType,
                          expectedTotalImages: imageCount
                      ) else {
                    return chip
                }
                var updated = chip
                updated.mimeType = recompressed.mimeType
                updated.byteSize = recompressed.byteSize
                updated.inlineBase64Data = recompressed.base64
                return updated
            }
        }.value
        store.composerAttachments = rebalanced
    }

    private func uniqueAttachmentLabel(base: String, ext: String) -> String {
        let cleanBase = base.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty ? "photo" : base
        let cleanExt = ext.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty ? "jpg" : ext
        var counter = 1
        while true {
            let candidate = "\(cleanBase)-\(counter).\(cleanExt)"
            if !attachedChipLabels.contains(candidate)
                && !store.composerAttachments.contains(where: { $0.label == candidate }) {
                return candidate
            }
            counter += 1
        }
    }

    private nonisolated static func prepareImagePayload(
        from rawData: Data,
        preferredMimeType: String?,
        expectedTotalImages: Int = 1
    ) -> PreparedMediaPayload? {
        #if canImport(UIKit)
        guard let image = UIImage(data: rawData) else { return nil }
        // Enforce both per-image and total-turn raw byte budgets (`<= 1,536 KB` total raw across all
        // attached photos) so double Base64 encoding over Desktop Cloud Relay stays well under gRPC's 4 MB ceiling.
        let maxEncodedBytes = InlineMediaBudget.perImageByteBudget(totalImageCount: expectedTotalImages)
        let maxPassthroughBytes = maxEncodedBytes
        let maxPassthroughDimension = CGFloat(InlineMediaBudget.maxPassthroughDimensionPx)
        let maxDimension = CGFloat(InlineMediaBudget.maxDimensionPx(forByteBudget: maxEncodedBytes))
        let pixelWidth = image.size.width * image.scale
        let pixelHeight = image.size.height * image.scale
        let largest = max(pixelWidth, pixelHeight)

        let lowerMime = (preferredMimeType ?? "").lowercased()
        let isStandardWebImage = lowerMime == "image/png" || lowerMime == "image/jpeg" || lowerMime == "image/jpg"
        let hasUpOrientation = image.imageOrientation == .up
        if isStandardWebImage && hasUpOrientation && largest <= maxPassthroughDimension && rawData.count <= maxPassthroughBytes {
            let normalizedMime = lowerMime == "image/png" ? "image/png" : "image/jpeg"
            let ext = normalizedMime == "image/png" ? "png" : "jpg"
            return PreparedMediaPayload(
                base64: rawData.base64EncodedString(),
                mimeType: normalizedMime,
                byteSize: rawData.count,
                fileExtension: ext
            )
        }

        let baseScale: CGFloat = largest > maxDimension && largest > 0 ? (maxDimension / largest) : 1.0
        let encodingPlan: [(scale: CGFloat, qualities: [CGFloat])] = [
            (1.0, [0.88, 0.82, 0.74, 0.66]),
            (0.82, [0.82, 0.74, 0.64]),
            (0.66, [0.76, 0.66, 0.56]),
            (0.50, [0.68, 0.56, 0.44])
        ]
        var encoded: Data? = nil
        var encodedMime = "image/jpeg"
        var encodedExt = "jpg"
        var lastRenderedImage: UIImage? = nil

        for step in encodingPlan {
            let effectiveScale = baseScale * step.scale
            let targetSize = CGSize(
                width: max(1, (pixelWidth * effectiveScale).rounded()),
                height: max(1, (pixelHeight * effectiveScale).rounded())
            )
            let format = UIGraphicsImageRendererFormat()
            format.scale = 1.0
            format.opaque = (lowerMime != "image/png") || step.scale < 1.0
            let renderer = UIGraphicsImageRenderer(size: targetSize, format: format)
            let normalizedImage = renderer.image { _ in
                image.draw(in: CGRect(origin: .zero, size: targetSize))
            }
            lastRenderedImage = normalizedImage

            if lowerMime == "image/png" && step.scale == 1.0
                && Int(targetSize.width * targetSize.height) <= InlineMediaBudget.maxPngPreservePixels,
               let png = normalizedImage.pngData(),
               png.count <= maxEncodedBytes {
                encoded = png
                encodedMime = "image/png"
                encodedExt = "png"
                break
            }

            var fitWithinBudget = false
            for quality in step.qualities {
                if let jpeg = normalizedImage.jpegData(compressionQuality: quality) {
                    encoded = jpeg
                    encodedMime = "image/jpeg"
                    encodedExt = "jpg"
                    if jpeg.count <= maxEncodedBytes {
                        fitWithinBudget = true
                        break
                    }
                }
            }
            if fitWithinBudget {
                break
            }
        }
        guard let finalData = encoded ?? lastRenderedImage?.pngData(), !finalData.isEmpty else {
            return nil
        }
        let mime = encoded != nil ? encodedMime : "image/png"
        let ext = encoded != nil ? encodedExt : "png"
        return PreparedMediaPayload(
            base64: finalData.base64EncodedString(),
            mimeType: mime,
            byteSize: finalData.count,
            fileExtension: ext
        )
        #else
        let mime = preferredMimeType ?? "image/jpeg"
        let ext = mime.contains("png") ? "png" : "jpg"
        return PreparedMediaPayload(
            base64: rawData.base64EncodedString(),
            mimeType: mime,
            byteSize: rawData.count,
            fileExtension: ext
        )
        #endif
    }

    // MARK: - Actions

    private func handleSlashCommandSelection(_ cmd: SlashCommandItem) {
        isStandaloneSlashPopupForced = false
        if !cmd.insertsDraftOnSelection {
            setCurrentDraftText("")
            handleImmediateClientAction(cmd)
            return
        }
        let updated = SlashCommandItem.applySelection(cmd, toDraft: currentDraftText)
        setCurrentDraftText(updated)
    }

    private func handleImmediateClientAction(_ cmd: SlashCommandItem, rawDraft: String? = nil) {
        dismissComposerKeyboard()
        switch cmd.command.lowercased() {
        case "/model":
            openComposerSheet(.modelAndMode)
        case "/permissions":
            openComposerSheet(.permissions)
        case "/feedback":
            let initialTitle = rawDraft.flatMap { SlashCommandItem.extractFeedbackInitialTitle(from: $0) }
            openComposerSheet(.feedbackIssue(initialTitle: initialTitle))
        case "/new":
            attachedChipLabels.removeAll()
            store.composerAttachments.removeAll()
            if !isHomeComposer {
                _ = store.executeImmediateSlashClientAction(cmd)
            }
        default:
            _ = store.executeImmediateSlashClientAction(cmd, rawDraft: rawDraft)
        }
    }

    private func handleTrailingAction() {
        switch trailingActionMode {
        case .mic:
            triggerVoiceHaptic(.light)
            voiceManager.toggleRecording(
                existingDraft: currentDraftText,
                appLanguage: lang,
                contextTextHint: voiceContextHint
            ) { updatedDraft in
                setCurrentDraftText(updatedDraft)
            }
        case .stop:
            voiceManager.stopRecording()
            store.stopActiveCascadeStreaming()
        case .send:
            submitMessage()
        case .voiceStop:
            triggerVoiceHaptic(.light)
            voiceManager.stopRecordingAndKeepDraft()
            triggerVoiceEditHandoffHighlight()
        case .confirmEdit:
            confirmQueuedMessageEdit()
        }
    }

    private func confirmQueuedMessageEdit() {
        voiceManager.stopRecording()
        mediaErrorMessage = nil
        let trimmed = currentDraftText.trimmingCharacters(in: .whitespacesAndNewlines)
        if externalDraftText == nil && store.composerDraftText != currentDraftText {
            store.composerDraftText = currentDraftText
        }
        if trimmed.isEmpty, let onUnsendQueuedEdit {
            onUnsendQueuedEdit()
        } else {
            onConfirmQueuedEdit?()
        }
        if !isHomeComposer {
            dismissComposerKeyboard()
        }
    }

    private func cancelQueuedMessageEdit() {
        voiceManager.stopRecording()
        mediaErrorMessage = nil
        onCancelQueuedEdit?()
        if !isHomeComposer {
            dismissComposerKeyboard()
        }
    }

    private func submitMessage(
        deliveryStrategyOverride: MessageDeliveryStrategy? = nil,
        isSendNowAction: Bool = false
    ) {
        voiceManager.stopRecording()
        mediaErrorMessage = nil
        let trimmed = currentDraftText.trimmingCharacters(in: .whitespacesAndNewlines)
        let hasWorkflow = !(store.composerWorkflowCommand?.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty ?? true)

        // `/feedback` (and `/feedback <title>`) MUST work even when host is offline/blocked and NEVER send to Antigravity.
        if !hasWorkflow,
           let clientCmd = SlashCommandItem.matchImmediateClientAction(for: trimmed),
           clientCmd.command.lowercased() == "/feedback" {
            handleImmediateClientAction(clientCmd, rawDraft: trimmed)
            return
        }

        guard !effectiveIsSendBlocked else { return }
        guard !trimmed.isEmpty || !attachedChipLabels.isEmpty || !store.composerAttachments.isEmpty || hasWorkflow else { return }

        if !hasWorkflow, !isWaitingForUserDecision, let clientCmd = SlashCommandItem.matchImmediateClientAction(for: trimmed) {
            setCurrentDraftText("")
            handleImmediateClientAction(clientCmd)
            return
        }

        let existingByLabel = Dictionary(
            store.composerAttachments.map { ($0.label, $0) },
            uniquingKeysWith: { first, _ in first }
        )
        let effectiveLabels: [String] = {
            var merged = attachedChipLabels
            for chip in store.composerAttachments where !merged.contains(chip.label) {
                merged.append(chip.label)
            }
            return merged
        }()
        let resolvedAttachments: [ComposerAttachmentChip] = effectiveLabels.map { label in
            if let existing = existingByLabel[label] {
                return existing
            }
            let cleanFile = label.replacingOccurrences(of: "@", with: "")
            let mentionWorkspaceUri = activeMentionWorkspaceUri
            let targetUri: String
            if mentionWorkspaceUri.hasPrefix("cloud://") || mentionWorkspaceUri.isEmpty {
                targetUri = store.isVerificationMode
                    ? "file:///Users/dev/code/ledger-svc/\(cleanFile)"
                    : "antigravity://file/\(cleanFile)"
            } else {
                let rawPath = mentionWorkspaceUri
                    .replacingOccurrences(of: "file://", with: "")
                    .trimmingCharacters(in: CharacterSet(charactersIn: "/"))
                targetUri = "file:///\(rawPath)/\(cleanFile)"
            }
            return ComposerAttachmentChip(
                kind: .fileMention,
                label: label,
                targetUri: targetUri
            )
        }
        if store.composerAttachments != resolvedAttachments {
            store.composerAttachments = resolvedAttachments
        }
        let resolvedStrategy: MessageDeliveryStrategy? = {
            if let deliveryStrategyOverride {
                return deliveryStrategyOverride
            }
            if !isHomeComposer && !isWaitingForUserDecision && store.isMidTurnStreamingForComposer {
                return .whenIdle
            }
            return nil
        }()
        let didDispatch: Bool
        if isSendNowAction, let onSendNow {
            onSendNow(trimmed)
            didDispatch = true
        } else if resolvedIsWaitingForQuestion, let onSubmitQuestionAnswer {
            onSubmitQuestionAnswer(trimmed)
            didDispatch = true
        } else if resolvedIsWaitingForApproval, let onSubmitApprovalFeedback {
            onSubmitApprovalFeedback(trimmed)
            didDispatch = true
        } else if let onSubmitDraft {
            onSubmitDraft(trimmed)
            didDispatch = true
        } else {
            if store.composerDraftText.trimmingCharacters(in: .whitespacesAndNewlines) != trimmed {
                store.composerDraftText = trimmed
            }
            didDispatch = store.sendCurrentDraft(
                bypassStreamingQueue: isSendNowAction || resolvedStrategy == .nextInvocation || isWaitingForUserDecision,
                deliveryStrategyOverride: isWaitingForUserDecision ? nil : resolvedStrategy
            )
        }
        if didDispatch {
            setCurrentDraftText("")
            if !attachedChipLabels.isEmpty {
                attachedChipLabels.removeAll()
            }
            if !isHomeComposer {
                dismissComposerKeyboard()
            }
        }
    }
}

/// Isolated 1Hz elapsed voice recording timer leaf view (`0:07` mono) so ticking seconds
/// never invalidates `ChatComposerView.body` or its underlying UIKit `TextViewAdaptor`.
private struct VoiceElapsedTimerLabel: View {
    let startedAt: Date?

    var body: some View {
        TimelineView(.periodic(from: .now, by: 1.0)) { context in
            let elapsedSeconds: Int = {
                guard let startedAt else { return 0 }
                return max(0, Int(context.date.timeIntervalSince(startedAt)))
            }()
            let minutes = elapsedSeconds / 60
            let seconds = elapsedSeconds % 60
            Text(String(format: "%d:%02d", minutes, seconds))
                .pocketIonFont(.monoSmall, maxPointSize: 14)
                .foregroundStyle(AntigravityTheme.inkSecondary)
                .monospacedDigit()
                .fixedSize()
                .accessibilityIdentifier("composer-voice-elapsed")
        }
    }
}

/// Isolated leaf capsule for the expanded composer model chip (`v2-ds-composer-model`):
/// - `36pt` interactive Liquid Glass capsule (`.glassEffect(.regular.interactive())` on iOS 26+).
/// - Hugs its text with no fixed max width (`.layoutPriority(1)` in the expanded toolbar so it claims
///   room before the trailing empty space). Only when the row runs out of room does the model name
///   truncate in the middle (`Gemini…4 Neon`), keeping the version; the effort level never truncates.
/// - Animates label changes via `.contentTransition(.numericText())` and width via `spring 0.30 / 0.82`.
/// - Keeps `store.selectedModelConfig` observation isolated so model changes never invalidate `ChatComposerView`.
private struct ComposerModelChipView: View {
    let store: AntigravitySessionStore
    let conversationCascadeId: String?
    let lang: AppLanguage
    let reduceMotion: Bool
    let onTap: () -> Void

    var body: some View {
        let parts = ComposerModelChipFormatting.formatParts(
            for: store.effectiveModelConfig(for: conversationCascadeId),
            language: lang
        )
        let accessibilityText = ComposerModelChipFormatting.accessibilityLabel(
            for: parts,
            language: lang
        )
        let animationKey = "\(parts.modelName)|\(parts.effortLabel ?? "")"

        Button {
            AntigravityHaptics.selection()
            onTap()
        } label: {
            HStack(spacing: 5) {
                Text(parts.modelName)
                    .font(.system(size: 15, weight: .semibold))
                    .foregroundStyle(AntigravityTheme.inkReading)
                    .lineLimit(1)
                    .truncationMode(.middle)
                    .layoutPriority(0)
                    .contentTransition(.numericText())

                if let effort = parts.effortLabel, !effort.isEmpty {
                    Text("· \(effort)")
                        .font(.system(size: 15, weight: .medium))
                        .foregroundStyle(AntigravityTheme.inkSecondary)
                        .lineLimit(1)
                        .fixedSize(horizontal: true, vertical: false)
                        .layoutPriority(1)
                        .contentTransition(.numericText())
                }

                Image(systemName: "chevron.down")
                    .font(.system(size: 8, weight: .semibold))
                    .foregroundStyle(AntigravityTheme.inkSecondary)
                    .fixedSize()
                    .accessibilityHidden(true)
            }
            .padding(.leading, 13)
            .padding(.trailing, 10)
            .frame(height: 36)
            .antigravityFlatLiquidGlass(in: Capsule(), isInteractive: true)
            .contentShape(Capsule())
        }
        .buttonStyle(AntigravityTactileButtonStyle(pressedScale: 0.96, pressedOpacity: 0.85))
        .animation(AntigravityMotion.composerModelChipWidth(reduceMotion: reduceMotion), value: animationKey)
        .accessibilityLabel(accessibilityText)
        .accessibilityIdentifier(PocketIonAccessibilityID.Composer.model)
    }
}

/// The composer's two rows (`v2-ds-composer-model`): first subview the row with + and the one button, second the text.
///
/// The row is at the bottom in both states and never moves. The text always has the place it has when the composer is
/// open; while it is closed `oneRowTextShift` brings it down beside the +. So opening gives the text field its new
/// width once and then only moves it, instead of giving it another size on every frame.
private struct ComposerRowsLayout: Layout {
    let isExpanded: Bool
    /// Room above the text.
    let topInset: CGFloat

    static let textLineHeight: CGFloat = 28
    private static let rowSpacing: CGFloat = PocketIonSpacing.s8
    /// What the text field has of its own on each side, for the highlight behind it.
    static let textFieldInset: CGFloat = PocketIonSpacing.s6
    static let openTextInset: CGFloat = 3
    /// Where the text and everything above it starts: 16 from the edge of the box.
    static let textStart: CGFloat = openTextInset + textFieldInset
    /// In one row the text starts as far from the + as the model does when the box is open.
    private static let oneRowTextInset: CGFloat = PocketIonSpec.Composer.button + rowSpacing - textFieldInset

    static let oneRowTextShift = CGSize(
        width: oneRowTextInset - openTextInset,
        height: (PocketIonSpec.Composer.button + textLineHeight) / 2 + rowSpacing
    )

    func sizeThatFits(proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) -> CGSize {
        guard subviews.count == 2 else { return .zero }
        let row = subviews[0].sizeThatFits(ProposedViewSize(width: proposal.width, height: nil))
        let width = max(proposal.width ?? row.width, row.width)
        guard isExpanded else { return CGSize(width: width, height: row.height) }
        let text = subviews[1].sizeThatFits(textProposal(width: width, height: proposal.height, rowHeight: row.height))
        return CGSize(width: width, height: topInset + text.height + Self.rowSpacing + row.height)
    }

    func placeSubviews(in bounds: CGRect, proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) {
        guard subviews.count == 2 else { return }
        let rowProposal = ProposedViewSize(width: bounds.width, height: nil)
        let rowHeight = subviews[0].sizeThatFits(rowProposal).height
        subviews[0].place(at: CGPoint(x: bounds.minX, y: bounds.maxY), anchor: .bottomLeading, proposal: rowProposal)
        let textBottom = CGPoint(x: bounds.minX + Self.openTextInset, y: bounds.maxY - rowHeight - Self.rowSpacing)
        subviews[1].place(
            at: textBottom,
            anchor: .bottomLeading,
            proposal: textProposal(width: bounds.width, height: isExpanded ? bounds.height : nil, rowHeight: rowHeight)
        )
    }

    private func textProposal(width: CGFloat, height: CGFloat?, rowHeight: CGFloat) -> ProposedViewSize {
        let inset = isExpanded ? Self.openTextInset : Self.oneRowTextInset
        return ProposedViewSize(
            width: max(0, width - inset * 2),
            height: height.map { max(Self.textLineHeight, $0 - topInset - Self.rowSpacing - rowHeight) }
        )
    }
}

/// Isolated micro amber dot shown on the `+` anchor only when Turbo permission is armed,
/// keeping `ChatComposerView.body` free of direct `effectivePermissionPreset` invalidation.
private struct ComposerCollapsedTurboDot: View {
    let store: AntigravitySessionStore
    let isHomeComposer: Bool
    let isRemoteSession: Bool

    var body: some View {
        let preset = store.effectivePermissionPreset(
            for: isHomeComposer ? "" : store.activeCascadeId,
            isRemoteOverride: isRemoteSession
        )
        if preset == .turbo {
            Circle()
                .fill(PocketIonAccentSlot.amber.swatchColor)
                .frame(width: 5.5, height: 5.5)
                .allowsHitTesting(false)
        }
    }
}
