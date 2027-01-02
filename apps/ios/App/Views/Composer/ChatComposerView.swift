import SwiftUI
import PhotosUI
import UniformTypeIdentifiers
import AntigravityData
#if canImport(UIKit)
import UIKit
#endif

/// The composer at the bottom of Home and of a conversation: one row that never moves, `+ │ text │ one button`
/// (`v2-ds-composer-model`, sizes in `PocketIonMetrics.Composer`).
/// - Focused or holding something to send, the text goes up a line and the model's capsule takes its place.
/// - The one button: microphone (empty) → `↑` (something to send) → `■` (running and empty) → `✓` (editing a queued message).
/// - Speaking is the same row: `✕ │ wave and time │ ■`. It never sends by itself.
/// - Model & Permissions live inside the `+` Add Context sheet (`091`) and `/model` · `/permissions`.
public struct ChatComposerView: View {
    private enum PendingPostSheetAction: Equatable {
        case photos
        case files
        case focusInput
        case runCommand(SlashCommandItem)
    }

    private enum ComposerModalSheet: Equatable, Identifiable {
        case addContext
        case modelAndMode
        case permissions
        case feedbackIssue(initialTitle: String?)

        var id: String {
            switch self {
            case .addContext: return "addContext"
            case .modelAndMode: return "modelAndMode"
            case .permissions: return "permissions"
            case .feedbackIssue(let initialTitle): return "feedbackIssue-\(initialTitle ?? "")"
            }
        }
    }

    @Bindable public var store: AntigravitySessionStore
    public var placeholderOverride: String?
    public var isHomeComposer: Bool
    public var isHostOffline: Bool
    public var isRemoteSessionOverride: Bool?
    public var externalDraft: Binding<ComposerDraft>?
    public var externalCursorOffset: Binding<Int>?
    public var externalHasTouched: Binding<Bool>?
    public var presentsInlineSlashPopup: Bool
    public var presentsInlineMentionPopup: Bool
    public var isSendBlocked: Bool
    public var onRequestOpenMentions: ((String) -> Void)?
    public var onSubmitDraft: ((ComposerDraft) -> Void)?
    public var isWaitingForApproval: Bool?
    public var isWaitingForQuestion: Bool?
    public var hasExistingMessages: Bool?
    public var isEditingQueuedMessage: Bool
    public var onSendNow: ((String) -> Void)?
    public var onConfirmQueuedEdit: (() -> Void)?
    public var onUnsendQueuedEdit: (() -> Void)?
    public var onCancelQueuedEdit: (() -> Void)?
    public var onSubmitApprovalFeedback: ((String) -> Void)?
    public var onSubmitQuestionAnswer: ((String) -> Void)?
    public var onSelectHighlightedAutocomplete: (() -> Bool)?
    public var onDismissExternalAutocomplete: (() -> Bool)?
    @State private var isInputFocused: Bool = false
    @State private var hasMarkedText: Bool = false
    @State private var measuredInputHeightBucket: Int = 0

    @State private var localDraft: ComposerDraft
    @State private var localCursorOffset: Int = 0
    @State private var localHasTouched: Bool = false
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
    @State private var voiceBaselineDraft: ComposerDraft = .empty
    @State private var voiceBaselineCursor: Int = 0
    @State private var isMentionPopupDismissed: Bool = false
    @State private var isStandaloneSlashPopupForced: Bool = false
    @State private var voiceEditHandoffHighlight: Bool = false
    @State private var voiceEditHandoffTask: Task<Void, Never>? = nil
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @Environment(\.dynamicTypeSize) private var dynamicTypeSize
    @Environment(\.openURL) private var openURL

    public init(
        store: AntigravitySessionStore,
        placeholderOverride: String? = nil,
        isHomeComposer: Bool = false,
        isHostOffline: Bool = false,
        isRemoteSessionOverride: Bool? = nil,
        externalDraft: Binding<ComposerDraft>? = nil,
        externalCursorOffset: Binding<Int>? = nil,
        externalHasTouched: Binding<Bool>? = nil,
        presentsInlineSlashPopup: Bool = true,
        presentsInlineMentionPopup: Bool = true,
        isSendBlocked: Bool = false,
        onRequestOpenMentions: ((String) -> Void)? = nil,
        onSubmitDraft: ((ComposerDraft) -> Void)? = nil,
        isWaitingForApproval: Bool? = nil,
        isWaitingForQuestion: Bool? = nil,
        hasExistingMessages: Bool? = nil,
        isEditingQueuedMessage: Bool = false,
        onSendNow: ((String) -> Void)? = nil,
        onConfirmQueuedEdit: (() -> Void)? = nil,
        onUnsendQueuedEdit: (() -> Void)? = nil,
        onCancelQueuedEdit: (() -> Void)? = nil,
        onSubmitApprovalFeedback: ((String) -> Void)? = nil,
        onSubmitQuestionAnswer: ((String) -> Void)? = nil,
        onSelectHighlightedAutocomplete: (() -> Bool)? = nil,
        onDismissExternalAutocomplete: (() -> Bool)? = nil
    ) {
        self.store = store
        self.placeholderOverride = placeholderOverride
        self.isHomeComposer = isHomeComposer
        self.isHostOffline = isHostOffline
        self.isRemoteSessionOverride = isRemoteSessionOverride
        self.externalDraft = externalDraft
        self.externalCursorOffset = externalCursorOffset
        self.externalHasTouched = externalHasTouched
        self.presentsInlineSlashPopup = presentsInlineSlashPopup
        self.presentsInlineMentionPopup = presentsInlineMentionPopup
        self.isSendBlocked = isSendBlocked
        self.onRequestOpenMentions = onRequestOpenMentions
        self.onSubmitDraft = onSubmitDraft
        self.isWaitingForApproval = isWaitingForApproval
        self.isWaitingForQuestion = isWaitingForQuestion
        self.hasExistingMessages = hasExistingMessages
        self.isEditingQueuedMessage = isEditingQueuedMessage
        self.onSendNow = onSendNow
        self.onConfirmQueuedEdit = onConfirmQueuedEdit
        self.onUnsendQueuedEdit = onUnsendQueuedEdit
        self.onCancelQueuedEdit = onCancelQueuedEdit
        self.onSubmitApprovalFeedback = onSubmitApprovalFeedback
        self.onSubmitQuestionAnswer = onSubmitQuestionAnswer
        self.onSelectHighlightedAutocomplete = onSelectHighlightedAutocomplete
        self.onDismissExternalAutocomplete = onDismissExternalAutocomplete
        let initialDraft: ComposerDraft
        if let external = externalDraft?.wrappedValue {
            initialDraft = external
        } else if isHomeComposer || !store.isVerificationMode || store.hasPairedBackend || store.isLiveBackendConnected {
            initialDraft = isHomeComposer ? store.homeDraft : store.composerDraft
        } else {
            let ratelimit = ComposerNameRef(
                kind: .file,
                label: "ratelimit.go",
                address: "file:///Users/dev/code/ledger-svc/ratelimit.go",
                scopeKind: .file
            )
            initialDraft = ComposerDraft(parts: [.name(ratelimit), .text(" Use 1000/s instead — staging is smaller than prod.")])
        }
        self._localDraft = State(initialValue: initialDraft)
        self._localCursorOffset = State(initialValue: (initialDraft.toAttachmentSnapshot().text as NSString).length)
    }

    private var currentDraft: ComposerDraft {
        externalDraft?.wrappedValue ?? localDraft
    }

    private var currentDraftText: String {
        currentDraft.plainText
    }

    private var currentCursorOffset: Int {
        externalCursorOffset?.wrappedValue ?? localCursorOffset
    }

    private var currentHasTouched: Bool {
        externalHasTouched?.wrappedValue ?? localHasTouched
    }

    private var draftBinding: Binding<ComposerDraft> {
        Binding(
            get: { currentDraft },
            set: { setCurrentDraft($0) }
        )
    }

    private var cursorOffsetBinding: Binding<Int> {
        Binding(
            get: { currentCursorOffset },
            set: { newVal in
                if let externalCursorOffset {
                    if externalCursorOffset.wrappedValue != newVal { externalCursorOffset.wrappedValue = newVal }
                } else if localCursorOffset != newVal {
                    localCursorOffset = newVal
                }
            }
        )
    }

    private var hasTouchedBinding: Binding<Bool> {
        Binding(
            get: { currentHasTouched },
            set: { newVal in
                if let externalHasTouched {
                    if externalHasTouched.wrappedValue != newVal { externalHasTouched.wrappedValue = newVal }
                } else if localHasTouched != newVal {
                    localHasTouched = newVal
                }
            }
        )
    }

    /// Above-text attachments only: pictures, video, audio, pasted long text, quotes, phone files.
    /// Named items (commands, skills, files on the computer, rules, conversations, plugins) live inline in `currentDraft`.
    private var aboveTextAttachments: [ComposerAttachmentChip] {
        store.composerAttachments.filter(\.isAboveTextAttachment)
    }

    private func setCurrentDraft(_ newValue: ComposerDraft, cursor: Int? = nil) {
        let previous = currentDraft
        if let externalDraft {
            if externalDraft.wrappedValue != newValue {
                externalDraft.wrappedValue = newValue
            }
        } else if localDraft != newValue {
            localDraft = newValue
        }
        if let cursor {
            cursorOffsetBinding.wrappedValue = cursor
        }
        if newValue != previous {
            voiceManager.handleDraftTextChanged(newValue.plainText)
            if store.isSlashPopupDismissedManually {
                store.isSlashPopupDismissedManually = false
            }
            if isMentionPopupDismissed {
                isMentionPopupDismissed = false
            }
            if isStandaloneSlashPopupForced {
                isStandaloneSlashPopupForced = false
            }
            if externalDraft == nil {
                if isHomeComposer {
                    if store.homeDraft != newValue { store.homeDraft = newValue }
                } else if store.composerDraft != newValue {
                    store.composerDraft = newValue
                }
            }
        }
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
            handleStandaloneMentionSelection(candidate)
            return true
        }
        return false
    }

    private func handleStandaloneMentionSelection(_ candidate: ContextCandidateItem) {
        let ref = ComposerNameRef.fromMentionCandidate(candidate, workspaceUri: activeMentionWorkspaceUri)
        if case .mention(_, let start, let endExclusive) = currentDraft.activeTrigger(atAttachmentCursor: currentCursorOffset) {
            let res = currentDraft.picking(ref, replacingAttachmentRange: start, endExclusive: endExclusive)
            setCurrentDraft(res.draft, cursor: res.cursor)
        } else {
            let res = currentDraft.insertingFromSheet(ref, atAttachmentCursor: currentCursorOffset, wasTouched: currentHasTouched)
            setCurrentDraft(res.draft, cursor: res.cursor)
        }
    }

    private func addPastedTextCard(_ text: String) {
        // Guard against duplicate paste events for the same text.
        let now = Date()
        if let last = lastPastedCard, last.text == text, now.timeIntervalSince(last.at) < 0.5 { return }
        lastPastedCard = (text, now)
        let chip = ComposerAttachmentChip.pastedText(text: text)
        withAnimation(
            reduceMotion
                ? AntigravityMotion.reduceMotionCrossfade()
                : .spring(response: 0.35, dampingFraction: 0.86)
        ) {
            store.composerAttachments.append(chip)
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

    private var activeTrigger: ActiveComposerTrigger? {
        currentDraft.activeTrigger(atAttachmentCursor: currentCursorOffset)
    }

    private var activeMentionContext: MentionMatchContext? {
        guard presentsInlineMentionPopup, !isMentionPopupDismissed, !isInlineSlashPopupVisible else { return nil }
        if case .mention(let query, _, _) = activeTrigger {
            return MentionMatchContext(query: query, tokenStartIndex: query.startIndex)
        }
        return nil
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
            let prefix = localDraft.plainText.trimmingCharacters(in: .whitespacesAndNewlines)
            return store.filteredSlashCommands(
                for: prefix.isEmpty ? "/" : "\(prefix) /",
                isRemoteOverride: resolvedIsRemoteSession,
                isNewConversation: isHomeComposer
            )
        }
        guard case .slash(_, _, let endExclusive) = activeTrigger else { return [] }
        let filterDraft = localDraft.copyText(forAttachmentRange: 0, endExclusive: endExclusive)
        return store.filteredSlashCommands(
            for: filterDraft,
            isRemoteOverride: resolvedIsRemoteSession,
            isNewConversation: isHomeComposer
        )
    }

    /// Changes when the focused composer needs other `@`, Files, Folders, and `/` content; `nil` while unfocused.
    private var contextPrewarmKey: String? {
        guard isInputFocused, !isHostOffline, !resolvedIsRemoteSession, store.isLiveBackendConnected else { return nil }
        return "\(activeMentionWorkspaceUri)|\(activeMentionInstanceUuidOverride ?? "")"
    }

    /// The letters after the `/`. The list stays as long as a command is being typed, also when nothing matches.
    private var typedSlashQuery: String? {
        guard presentsInlineSlashPopup, !store.isSlashPopupDismissedManually else { return nil }
        if isStandaloneSlashPopupForced { return "" }
        if case .slash(let query, _, _) = activeTrigger {
            return query
        }
        return nil
    }

    private var isInlineSlashPopupVisible: Bool { typedSlashQuery != nil }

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

    private var canSendDraft: Bool {
        !currentDraft.isBlank || !aboveTextAttachments.isEmpty || !store.composerAttachments.isEmpty
    }

    private var hasAboveTextRow: Bool {
        !aboveTextAttachments.isEmpty || isImportingMedia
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
        // Check `!isHomeComposer` BEFORE `store.canStopTurnFromComposer` so Home composer
        // never evaluates or subscribes to active-chat `stepsByCascadeId` when empty.
        if !isHomeComposer && store.canStopTurnFromComposer {
            return .stop
        }
        return .mic
    }

    private var resolvedIsRemoteSession: Bool {
        isRemoteSessionOverride ?? store.isActiveSessionCloud
    }

    /// Whether the text stands above the row (`v2-ds-composer-model`): focused, holding a draft, attachments or a workflow,
    /// speaking, or editing a queued message. Otherwise it is the placeholder in the row.
    private var isComposerExpanded: Bool {
        if isEditingQueuedMessage {
            return true
        }
        return ComposerModelChipFormatting.isComposerExpanded(
            isInputFocused: isInputFocused,
            draftText: (currentDraft.isEmpty && !hasMarkedText) ? "" : (currentDraftText.isEmpty ? "x" : currentDraftText),
            hasAttachmentsOrWorkflow: hasAboveTextRow || currentDraft.hasNames,
            isVoiceActive: voiceManager.isVoiceSessionUIActive
        )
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
            // Only where a message can wait: the first one of a new conversation can't, its Send is off.
            if isHostOffline && !isSendBlocked {
                return lang.t("Queue a message for when it’s back", "离线排队，恢复连接后自动发送")
            }
            if resolvedIsWaitingForQuestion {
                return lang.t("Or type your own answer…", "或输入你的回答…")
            }
            if resolvedIsWaitingForApproval {
                return lang.t("Or tell the agent what to do instead…", "或者告诉 Agent 改做什么…")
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

        VStack(alignment: .leading, spacing: PocketIonSpacing.s8) {
            // Contextual Slash Command Popup (fallback when embedded standalone without a parent floating host)
            if isInlineSlashPopupVisible {
                SlashCommandAutocompletePopupView(
                    commands: activeSlashCommands,
                    query: typedSlashQuery ?? "",
                    language: lang,
                    maxHeight: 360,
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
                .transition(PocketIonRise.transition(reduceMotion: reduceMotion).animation(PocketIonRise.animation))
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
                        handleStandaloneMentionSelection(candidate)
                    },
                    onSelectGoogleDrive: {
                        if MentionAutocompleteEngine.hasGoogleDrivePluginEnabled(in: store.customizations.plugins) {
                            if case .mention(_, let start, let endExclusive) = currentDraft.activeTrigger(atAttachmentCursor: currentCursorOffset) {
                                let snap = currentDraft.toAttachmentSnapshot()
                                let ns = snap.text as NSString
                                let prefix = ComposerDraft.fromAttachmentSnapshot(
                                    text: ns.substring(to: start),
                                    namesByOffset: snap.namesByOffset.filter { $0.key < start }
                                )
                                let suffix = ComposerDraft.fromAttachmentSnapshot(
                                    text: ns.substring(from: endExclusive),
                                    namesByOffset: Dictionary(uniqueKeysWithValues: snap.namesByOffset.compactMap { k, v in
                                        k >= endExclusive ? (k - endExclusive, v) : nil
                                    })
                                )
                                let next = ComposerDraft(parts: prefix.parts + [.text("@drive:")] + suffix.parts)
                                setCurrentDraft(next, cursor: start + 7)
                            } else {
                                let res = currentDraft.insertingText("@drive:", atAttachmentCursor: currentCursorOffset)
                                setCurrentDraft(res.draft, cursor: res.cursor)
                            }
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
                .transition(PocketIonRise.transition(reduceMotion: reduceMotion).animation(PocketIonRise.animation))
                .layoutPriority(2)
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

            composerBox(expanded: expanded, isVoiceActive: isVoiceActive)
        }
        .onAppear {
            let isLiveSurface = !store.isVerificationMode || store.hasPairedBackend || store.isLiveBackendConnected
            if isHomeComposer {
                if currentDraft != store.homeDraft {
                    setCurrentDraft(store.homeDraft, cursor: (store.homeDraft.toAttachmentSnapshot().text as NSString).length)
                }
            } else if isLiveSurface {
                if currentDraft != store.composerDraft {
                    setCurrentDraft(store.composerDraft, cursor: (store.composerDraft.toAttachmentSnapshot().text as NSString).length)
                }
            } else if !store.composerDraft.isEmpty && currentDraft.isEmpty {
                setCurrentDraft(store.composerDraft, cursor: (store.composerDraft.toAttachmentSnapshot().text as NSString).length)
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
                voiceBaselineDraft = currentDraft
                voiceBaselineCursor = currentCursorOffset
            } else {
                voiceRecordingStartedAt = nil
                voiceBaselineDraft = .empty
                voiceBaselineCursor = 0
            }
        }
        .onChange(of: store.activeCascadeId) { _, _ in
            if !isHomeComposer {
                voiceManager.stopRecording()
                hasTouchedBinding.wrappedValue = false
            }
        }
        .onChange(of: store.homeDraft) { _, newValue in
            guard externalDraft == nil else { return }
            if isHomeComposer && localDraft != newValue {
                localDraft = newValue
                localCursorOffset = (newValue.toAttachmentSnapshot().text as NSString).length
            }
        }
        .onChange(of: store.composerDraft) { _, newValue in
            guard externalDraft == nil else { return }
            if !isHomeComposer && localDraft != newValue {
                localDraft = newValue
                localCursorOffset = (newValue.toAttachmentSnapshot().text as NSString).length
            }
        }
        .onChange(of: store.sharedFilesFailure, initial: true) { _, failure in
            guard isHomeComposer, let failure else { return }
            mediaErrorMessage = lang.t(failure.textEn, failure.textZh)
            store.sharedFilesFailure = nil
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
                    let fullText = chip.decodedPastedText ?? chip.decodedReplyQuote ?? ""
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
                        onEdit: chip.isPastedText ? { editPastedTextChipInComposer(chip) } : nil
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
                    let fullText = chip.decodedPastedText ?? chip.decodedReplyQuote ?? ""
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
                        onEdit: chip.isPastedText ? { editPastedTextChipInComposer(chip) } : nil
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
                    isCloudSession: resolvedIsRemoteSession,
                    isNewConversationContext: isHomeComposer,
                    workspaceUri: activeMentionWorkspaceUri,
                    instanceUuidOverride: activeMentionInstanceUuidOverride,
                    onAttachChips: { chips in
                        var workingDraft = currentDraft
                        var workingCursor = currentCursorOffset
                        let touched = currentHasTouched
                        for chip in chips {
                            if let ref = ComposerNameRef.fromAttachmentChip(chip, known: store.knownCommands) {
                                let res = workingDraft.insertingFromSheet(
                                    ref,
                                    atAttachmentCursor: workingCursor,
                                    wasTouched: touched
                                )
                                workingDraft = res.draft
                                workingCursor = res.cursor
                            } else if !store.composerAttachments.contains(where: { $0.id == chip.id || $0.label == chip.label }) {
                                store.composerAttachments.append(chip)
                            }
                        }
                        if workingDraft != currentDraft {
                            setCurrentDraft(workingDraft, cursor: workingCursor)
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
                    onPickCommand: { command in
                        pickCommandFromSheet(command)
                        activeModalSheet = nil
                    },
                    // The `@` popup is a plain overlay: open it at once, while the sheet slides away.
                    onTriggerMentions: { token in
                        openMentionPopup(token: token)
                        pendingPostSheetAction = .focusInput
                        activeModalSheet = nil
                    },
                    onActivateBrowserWorkflow: {
                        let ref = ComposerNameRef.command(label: "/browser")
                        let res = currentDraft.insertingFromSheet(
                            ref,
                            atAttachmentCursor: currentCursorOffset,
                            wasTouched: currentHasTouched
                        )
                        setCurrentDraft(res.draft, cursor: res.cursor)
                        activeModalSheet = nil
                    },
                    onDismiss: {
                        activeModalSheet = nil
                    }
                )

            case .modelAndMode:
                ModelAndModeSheetView(
                    store: store,
                    conversationCascadeId: isHomeComposer ? nil : store.activeCascadeId,
                    onDismiss: {
                        activeModalSheet = nil
                    }
                )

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

            case .feedbackIssue(let initialTitle):
                FeedbackIssueSheetView(
                    initialTitle: initialTitle,
                    environment: GitHubFeedbackService.currentEnvironmentSnapshot(for: store),
                    language: lang,
                    onCompleted: { outcome in
                        setCurrentDraft(.empty, cursor: 0)
                        if isHomeComposer {
                            store.homeDraft = .empty
                        } else {
                            store.composerDraft = .empty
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
            }
        }
    }

    // MARK: - The Box (`v2-ds-composer-model`)

    /// Everything but the keyboard that can make the box higher or lower, so that all of it grows the same way.
    /// Deliberately excludes raw `draft` text so typing characters on the same line never restarts a
    /// Liquid Glass spring animation on every keystroke.
    private struct BoxContents: Equatable {
        let isVoiceActive: Bool
        let attachmentCount: Int
        let isImportingMedia: Bool
        let errors: [String]
        let isExpandedWithoutFocus: Bool
        let inputHeightBucket: Int
    }

    private var errorLines: [String] {
        [voiceManager.errorMessage, mediaErrorMessage].compactMap { $0 }
    }

    /// From here the placeholder needs more than a line, and a model's name one of its own: it doesn't fit between two buttons.
    private var isTextLarge: Bool { dynamicTypeSize.isAccessibilitySize }

    private func boxContents(expanded: Bool, isVoiceActive: Bool) -> BoxContents {
        BoxContents(
            isVoiceActive: isVoiceActive,
            attachmentCount: aboveTextAttachments.count,
            isImportingMedia: isImportingMedia,
            errors: errorLines,
            isExpandedWithoutFocus: !isInputFocused && expanded,
            inputHeightBucket: measuredInputHeightBucket
        )
    }

    private func composerBox(expanded: Bool, isVoiceActive: Bool) -> some View {
        let isActive = isInputFocused || isVoiceActive
        let rowIdentifier = isVoiceActive ? "composer-voice-recording-bar" : "composer-idle-toolbar"
        let tapEmptySpace: (() -> Void)? = isActive ? nil : { focusComposerInput() }
        let growth = AntigravityMotion.composerHeight(reduceMotion: reduceMotion)

        return PocketIonComposerChromeContainer(
            isExpanded: expanded,
            isFocused: isActive,
            rowAccessibilityIdentifier: rowIdentifier,
            onTapEmptySpace: tapEmptySpace,
            content: { composerText(expanded: expanded, isVoiceActive: isVoiceActive) },
            leading: { composerLeadingButton(isVoiceActive: isVoiceActive) },
            middle: { composerMiddle(isVoiceActive: isVoiceActive) },
            trailing: { composerTrailingActionSlot }
        )
        .accessibilityElement(children: .contain)
        .accessibilityIdentifier(PocketIonAccessibilityID.Composer.box)
        .gesture(swipeToCancelVoice, including: isVoiceActive ? .all : .subviews)
        // When the keyboard comes or goes, it carries the box: a spring of its own at the same time gives the text view
        // another size on every frame, and the text lags behind. Editing a queued message brings the keyboard too.
        .animation(isVoiceActive ? growth : nil, value: isInputFocused)
        .animation(isEditingQueuedMessage ? nil : growth, value: isEditingQueuedMessage)
        .animation(growth, value: boxContents(expanded: expanded, isVoiceActive: isVoiceActive))
    }

    /// Swiping left while speaking cancels and brings the draft back.
    private var swipeToCancelVoice: some Gesture {
        DragGesture(minimumDistance: 36, coordinateSpace: .local)
            .onEnded { value in
                if voiceManager.isVoiceSessionUIActive,
                   value.translation.width < -52,
                   abs(value.translation.height) < 48 {
                    AntigravityHaptics.sent()
                    voiceManager.cancelRecordingAndRestoreDraft()
                }
            }
    }

    /// The text with everything that stands above it. It starts at 16, only the placeholder stands beside the `+`.
    private func composerText(expanded: Bool, isVoiceActive: Bool) -> some View {
        VStack(alignment: .leading, spacing: expanded ? PocketIonSpacing.s8 : 0) {
            Group {
                if isEditingQueuedMessage && !isVoiceActive {
                    PocketIonComposerQueuedEditBar(
                        title: lang.t("Editing queued message", "正在编辑排队消息"),
                        cancelAccessibilityLabel: lang.t("Cancel editing", "取消编辑"),
                        onCancel: cancelQueuedMessageEdit
                    )
                    .transition(reduceMotion ? .opacity : .move(edge: .top).combined(with: .opacity))
                }
                if hasAboveTextRow && !isVoiceActive {
                    aboveTextRow
                        // As far from the top of the box as from its side.
                        .padding(
                            .top,
                            isEditingQueuedMessage
                                ? 0
                                : PocketIonMetrics.Composer.textInset - PocketIonMetrics.Composer.topPadding
                        )
                        // The line of the text has room of its own above it.
                        .padding(.bottom, errorLines.isEmpty ? -PocketIonSpacing.s4 : 0)
                }
                composerErrors
                    .padding(.top, expanded ? 0 : PocketIonMetrics.Composer.topPadding)
            }
            .padding(.horizontal, PocketIonMetrics.Composer.textInset)

            composerInputLine(expanded: expanded, isVoiceActive: isVoiceActive)

            if expanded && !isVoiceActive && isTextLarge {
                modelCapsule
                    .padding(.horizontal, PocketIonMetrics.Composer.textInset)
                    .transition(.opacity)
            }
        }
        .frame(maxWidth: .infinity, alignment: .leading)
    }

    /// Pictures, pasted long text, audio/video, and files from this phone above the text.
    private var aboveTextRow: some View {
        let chips = aboveTextAttachments
        let count = chips.count + (isImportingMedia ? 1 : 0)
        return ComposerChipLines(count: count) {
            ForEach(chips) { chip in
                attachmentChipView(for: chip)
                    .transition(chipTransition)
            }
            if isImportingMedia {
                importingPhotoChip
            }
        }
        .contentShape(Rectangle())
        .onTapGesture {
            focusComposerInput()
        }
        .animation(
            AntigravityMotion.composerChipInsert(reduceMotion: reduceMotion),
            value: chips.map(\.id)
        )
    }

    /// A chip only fades with Reduce Motion.
    private var chipTransition: AnyTransition {
        reduceMotion ? .opacity : .scale(scale: 0.86).combined(with: .opacity)
    }

    private var importingPhotoChip: some View {
        HStack(spacing: PocketIonSpec.Chip.between) {
            PocketIonRingSpinner(size: PocketIonSpec.Chip.glyph)
            Text(lang.t("Adding photo…", "正在添加图片…"))
                .pocketIonFont(.subhead)
                .fontWeight(.medium)
                .foregroundStyle(AntigravityTheme.inkReading)
        }
        .padding(.horizontal, PocketIonSpec.Chip.before)
        .frame(minHeight: PocketIonSpec.Button.chip)
        .pocketIonGlassNestedSurface(.composerNestedChip, in: Capsule())
    }

    @ViewBuilder
    private var composerErrors: some View {
        if let voiceErr = voiceManager.errorMessage {
            composerErrorLine(voiceErr)
                .accessibilityIdentifier("composer-voice-error")
                .onTapGesture {
                    voiceManager.clearError()
                }
        }
        if let mediaErr = mediaErrorMessage {
            composerErrorLine(mediaErr)
        }
    }

    private func composerErrorLine(_ message: String) -> some View {
        Text(message)
            .pocketIonFont(.caption1, maxPointSize: 14)
            .foregroundStyle(PocketIonAccentSlot.amber.textColor)
    }

    /// Minimum text input height when composer expands above the action row (UE 02 composer geometry).
    private static let expandedInputMinHeight: CGFloat = 28

    /// The one text field, in every state: it keeps the keyboard, so it must never leave the view tree.
    private func composerInputLine(expanded: Bool, isVoiceActive: Bool) -> some View {
        ZStack(alignment: .leading) {
            if ComposerModelChipFormatting.shouldShowPlaceholder(
                isDraftEmpty: currentDraft.isEmpty,
                hasMarkedText: hasMarkedText,
                isVoiceActive: isVoiceActive
            ) {
                placeholderView
                    .padding(.vertical, PocketIonSpacing.s4)
            }
            composerTextField
                .frame(maxWidth: .infinity, alignment: .leading)
                .padding(.vertical, PocketIonSpacing.s4)
                .background(
                    RoundedRectangle(cornerRadius: PocketIonRadii.codeBlock, style: .continuous)
                        .fill(AntigravityTheme.inkReading.opacity(voiceEditHandoffHighlight ? 0.10 : 0.0))
                        .padding(.horizontal, -PocketIonSpacing.s6)
                        .allowsHitTesting(false)
                )
                .opacity(isVoiceActive ? 0.0 : 1.0)
                .allowsHitTesting(!isVoiceActive)

            if isVoiceActive {
                voiceLiveTranscriptRow
                    .transition(.opacity)
            }
        }
        .frame(
            maxWidth: .infinity,
            minHeight: expanded ? Self.expandedInputMinHeight : PocketIonMetrics.Composer.pillHeight,
            alignment: .leading
        )
        .padding(.horizontal, expanded ? PocketIonMetrics.Composer.textInset : PocketIonMetrics.Composer.besideButton)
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
    }

    /// Wraps naturally at large Dynamic Type sizes instead of truncating on one line.
    private var placeholderView: some View {
        Text(resolvedPlaceholder)
            .pocketIonFont(.callout)
            .foregroundStyle(AntigravityTheme.inkMuted)
            .lineLimit(isTextLarge ? nil : 1)
            .fixedSize(horizontal: false, vertical: isTextLarge)
            .allowsHitTesting(false)
            .accessibilityHidden(true)
    }

    @ViewBuilder
    private var composerTextField: some View {
        #if canImport(UIKit)
        ComposerInlineTextView(
            draft: draftBinding,
            cursorOffset: cursorOffsetBinding,
            isFocused: $isInputFocused,
            hasTouched: hasTouchedBinding,
            hasMarkedText: $hasMarkedText,
            measuredHeightBucket: $measuredInputHeightBucket,
            placeholder: resolvedPlaceholder,
            isLargePlaceholderHidden: isTextLarge,
            knownCommands: store.knownCommands,
            resolveSlashCommand: { token in
                store.activeSlashCommandsForEncoding.first {
                    $0.command.caseInsensitiveCompare(token) == .orderedSame
                }
            },
            language: lang,
            isVoiceActive: voiceManager.isVoiceSessionUIActive,
            maxVisibleLines: PocketIonMetrics.Composer.maxVisibleLines,
            onSelectHighlightedAutocomplete: {
                trySelectHighlightedAutocomplete()
            },
            onDismissAutocomplete: {
                if let onDismissExternalAutocomplete, onDismissExternalAutocomplete() {
                    return true
                }
                if isInlineSlashPopupVisible {
                    store.isSlashPopupDismissedManually = true
                    isStandaloneSlashPopupForced = false
                    return true
                }
                if activeMentionContext != nil {
                    isMentionPopupDismissed = true
                    return true
                }
                return false
            },
            onSubmit: {
                if trySelectHighlightedAutocomplete() {
                    return
                }
                if isEditingQueuedMessage {
                    confirmQueuedMessageEdit()
                } else {
                    submitMessage()
                }
            },
            onPasteLongText: { pasted in
                addPastedTextCard(pasted)
            }
        )
        #else
        TextField(
            resolvedPlaceholder,
            text: Binding(
                get: { currentDraft.plainText },
                set: { setCurrentDraft(ComposerDraft.plain($0)) }
            ),
            axis: .vertical
        )
        .lineLimit(1...PocketIonMetrics.Composer.maxVisibleLines)
        .pocketIonFont(.callout)
        .foregroundStyle(AntigravityTheme.inkReading)
        #endif
    }

    private var modelCapsule: some View {
        ComposerModelChipView(
            store: store,
            conversationCascadeId: isHomeComposer ? nil : store.activeCascadeId,
            lang: lang,
            reduceMotion: reduceMotion
        ) {
            openComposerSheet(.modelAndMode)
        }
    }

    /// Between the two buttons once the text stands above them: the model's capsule, or wave and time while speaking.
    private func composerMiddle(isVoiceActive: Bool) -> some View {
        ZStack(alignment: .leading) {
            if isVoiceActive {
                voiceWaveAndTime
                    .transition(.opacity)
            } else {
                HStack(spacing: PocketIonMetrics.Composer.gap) {
                    if !isTextLarge {
                        modelCapsule
                            .layoutPriority(1)
                    }
                    Color.clear
                        .frame(minWidth: 0, maxWidth: .infinity)
                        .contentShape(Rectangle())
                        .onTapGesture {
                            focusComposerInput()
                        }
                        .accessibilityHidden(true)
                }
                .transition(.opacity)
            }
        }
        .animation(AntigravityMotion.composerActionMorph(reduceMotion: reduceMotion), value: isVoiceActive)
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

    /// After speaking, the text is lit for a moment and the keyboard is there to change it.
    private func triggerVoiceEditHandoffHighlight() {
        voiceEditHandoffTask?.cancel()
        guard !currentDraftText.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty else { return }
        isInputFocused = true
        withAnimation(AntigravityMotion.fade(0.16, reduceMotion: reduceMotion)) {
            voiceEditHandoffHighlight = true
        }
        voiceEditHandoffTask = Task { @MainActor in
            try? await Task.sleep(for: .milliseconds(260))
            guard !Task.isCancelled else { return }
            withAnimation(AntigravityMotion.fade(0.34, reduceMotion: reduceMotion)) {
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
        }
        guard !fullText.isEmpty else { return }
        let merged: ComposerDraft
        if currentDraft.isBlank {
            merged = ComposerDraft.plain(fullText)
        } else {
            merged = ComposerDraft(parts: [.text("\(fullText)\n\n")] + currentDraft.parts)
        }
        setCurrentDraft(merged, cursor: (merged.toAttachmentSnapshot().text as NSString).length)
        focusComposerInput()
    }

    @ViewBuilder
    private func attachmentChipView(for chip: ComposerAttachmentChip) -> some View {
        if chip.isPastedText || chip.isReplyQuote {
            pastedTextChipView(for: chip)
        } else {
            attachmentChipView(for: chip.label)
        }
    }

    private func pastedTextChipView(for chip: ComposerAttachmentChip) -> some View {
        let isQuote = chip.isReplyQuote
        let fullText = isQuote ? (chip.decodedReplyQuote ?? "") : (chip.decodedPastedText ?? "")
        let cardSize = LongText.size(fullText, lineThreshold: LongTextDeviceThreshold.lineLimit)
        let subtitle = isQuote
            ? "\(PocketIonWords.quote(lang)) · \(cardSize.formatted(isChinese: lang == .zhHans))"
            : cardSize.subtitle(isChinese: lang == .zhHans)
        let idPrefix = isQuote ? "composer-quote" : "composer-pasted-text"
        return ZStack(alignment: .topTrailing) {
            Button {
                dismissComposerKeyboard()
                viewingPastedTextChip = chip
            } label: {
                HStack(alignment: .center, spacing: PocketIonSpacing.s8) {
                    ZStack {
                        RoundedRectangle(cornerRadius: PocketIonRadii.codeBlock, style: .continuous)
                            .fill(AntigravityTheme.inkReading.opacity(0.08))
                            .frame(width: 36, height: 36)
                        Image(systemName: isQuote ? "text.quote" : "doc.text")
                            .font(.system(size: PocketIonMetrics.IconSize.badge, weight: .medium))
                            .foregroundStyle(AntigravityTheme.inkReading)
                    }
                    .accessibilityHidden(true)

                    VStack(alignment: .leading, spacing: 1) {
                        Text(chip.label)
                            .pocketIonFont(.subheadSemibold)
                            .foregroundStyle(AntigravityTheme.inkReading)
                            .lineLimit(1)
                            .truncationMode(.tail)
                        Text(subtitle)
                            .pocketIonFont(.footnote)
                            .foregroundStyle(AntigravityTheme.inkSecondary)
                            .lineLimit(1)
                            .truncationMode(.tail)
                    }
                    .frame(maxWidth: .infinity, alignment: .leading)
                }
                .padding(.horizontal, PocketIonSpacing.s12)
                .frame(width: 204, height: 56, alignment: .leading)
                .background(AntigravityTheme.surfaceBubble, in: RoundedRectangle(cornerRadius: PocketIonRadii.codeBlock, style: .continuous))
                .overlay(
                    RoundedRectangle(cornerRadius: PocketIonRadii.codeBlock, style: .continuous)
                        .strokeBorder(AntigravityTheme.cardBorder, lineWidth: 1)
                )
            }
            .buttonStyle(AntigravityTactileButtonStyle())
            .accessibilityLabel(lang.t("\(chip.label). \(subtitle).", "\(chip.label)。\(subtitle)。"))
            .accessibilityIdentifier("\(idPrefix)-card-\(chip.id)")
            .pocketIonZoomTransitionSource(id: chip.id, in: pastedTextZoomNamespace)

            Button {
                withAnimation(AntigravityMotion.composerChipInsert(reduceMotion: reduceMotion)) {
                    store.composerAttachments.removeAll { $0.id == chip.id }
                }
            } label: {
                Image(systemName: "xmark")
                    .font(.system(size: PocketIonMetrics.IconSize.inline, weight: .bold))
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
            .accessibilityLabel(PocketIonWords.removeWhat(chip.label, lang))
            .accessibilityIdentifier("\(idPrefix)-remove-\(chip.id)")
        }
        .padding(.top, PocketIonSpacing.s4)
        .padding(.trailing, PocketIonSpacing.s4)
        .accessibilityElement(children: .contain)
        .accessibilityIdentifier("\(idPrefix)-chip-\(chip.id)")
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
                        .clipShape(RoundedRectangle(cornerRadius: PocketIonRadii.codeBlock, style: .continuous))
                        .overlay(
                            RoundedRectangle(cornerRadius: PocketIonRadii.codeBlock, style: .continuous)
                                .strokeBorder(AntigravityTheme.cardBorder, lineWidth: 1)
                        )
                }
                .buttonStyle(AntigravityTactileButtonStyle())
                .accessibilityLabel(lang.t("Preview image \(label)", "预览图片 \(label)"))
                .accessibilityIdentifier("composer-image-preview-\(label)")

                Button {
                    store.composerAttachments.removeAll { $0.label == label }
                } label: {
                    Image(systemName: "xmark")
                        .font(.system(size: PocketIonMetrics.IconSize.inline, weight: .bold))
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
            .padding(.top, PocketIonSpacing.s4)
            .padding(.trailing, PocketIonSpacing.s4)
            .accessibilityElement(children: .contain)
            .accessibilityIdentifier("composer-image-chip-\(label)")
        } else {
            textAttachmentChip(label: label, chip: chip)
        }
        #else
        textAttachmentChip(label: label, chip: chip)
        #endif
    }

    private func openComposerImagePreview(startingAt tappedChip: ComposerAttachmentChip) {
        let imageChips = store.composerAttachments.filter {
            $0.kind == .imageScreenshot && !($0.inlineBase64Data ?? "").isEmpty
        }
        let items = imageChips.map(ImagePreviewItem.fromComposerChip)
        guard !items.isEmpty else { return }
        let startIndex = imageChips.firstIndex(where: { $0.id == tappedChip.id || $0.label == tappedChip.label }) ?? 0
        dismissComposerKeyboard()
        imagePreviewPresentation = ImagePreviewPresentation(items: items, initialIndex: startIndex)
    }

    private func textAttachmentChip(label: String, chip: ComposerAttachmentChip?) -> some View {
        PromptCapsulePillView(
            capsule: chip.map { UserPromptCapsuleParser.fromComposerChip($0) }
                ?? UserPromptCapsuleParser.classifyChip(label),
            identifier: "composer-chip-\(label)"
        ) {
            withAnimation(AntigravityMotion.composerChipInsert(reduceMotion: reduceMotion)) {
                store.composerAttachments.removeAll { $0.label == label }
            }
        }
    }

    // MARK: - The Two Buttons of the Row

    /// `+`, and `✕` in its place while speaking.
    private func composerLeadingButton(isVoiceActive: Bool) -> some View {
        PocketIonComposerPlusButton(
            mode: isVoiceActive ? .cancelVoice : .add,
            accessibilityLabel: isVoiceActive
                ? lang.t("Cancel dictation", "取消语音输入")
                : lang.t("Add context and permissions", "添加上下文与权限"),
            accessibilityIdentifier: isVoiceActive
                ? PocketIonAccessibilityID.Composer.voiceCancel
                : PocketIonAccessibilityID.Composer.addContext
        ) {
            if voiceManager.isVoiceSessionUIActive {
                voiceManager.cancelRecordingAndRestoreDraft()
            } else {
                openComposerSheet(.addContext)
            }
        }
        .overlay(alignment: .topTrailing) {
            if !isVoiceActive {
                ComposerCollapsedTurboDot(
                    store: store,
                    isHomeComposer: isHomeComposer,
                    isRemoteSession: resolvedIsRemoteSession
                )
                .padding(PocketIonSpacing.s4)
            }
        }
    }

    @ViewBuilder
    private var composerTrailingActionSlot: some View {
        let mode = trailingActionMode
        let isFeedbackDraft = !currentDraft.hasNames && SlashCommandItem.isFeedbackCommand(currentDraftText)
        let isActionDisabled = (mode == .send && effectiveIsSendBlocked && !isFeedbackDraft)
            || (mode == .voiceStop && voiceManager.isFinishingForSend)
        let isMidTurn = (mode == .send && isMidTurnStreaming && !isFeedbackDraft)

        PocketIonComposerActionButton(
            mode: mode,
            isDisabled: isActionDisabled,
            accessibilityLabel: trailingActionAccessibilityLabel(for: mode, isMidTurn: isMidTurn),
            accessibilityIdentifier: trailingActionAccessibilityId(for: mode)
        ) {
            handleTrailingAction()
        }
        .contentShape(.contextMenuPreview, Circle())
        .contextMenu {
            if mode == .mic {
                Section(lang.t("Voice dictation language", "语音识别语言")) {
                    ForEach(VoiceDictationLanguage.allCases) { option in
                        Button {
                            if voiceManager.preferredLanguage != option { AntigravityHaptics.changed() }
                            let base = currentDraft
                            let baseCursor = currentCursorOffset
                            voiceManager.selectLanguage(
                                option,
                                existingDraft: "",
                                appLanguage: lang,
                                contextTextHint: voiceContextHint
                            ) { dictatedChunk in
                                applyDictatedChunk(dictatedChunk, onto: base, at: baseCursor)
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
                    AntigravityHaptics.sent()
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
            .pocketIonFont(.callout)
            .foregroundStyle(AntigravityTheme.inkSecondary)
            .frame(maxWidth: .infinity, alignment: .leading)
        } else {
            let split = splitVoiceTranscriptSegments(fullDraft: trimmed, baseline: voiceBaselineDraft.plainText)
            let confirmed = Text(split.confirmed).foregroundStyle(AntigravityTheme.inkReading)
            let tentative = Text(split.tentative).foregroundStyle(AntigravityTheme.inkSecondary)
            let caret = Text(verbatim: "|").foregroundStyle(AntigravityTheme.inkReading)
            let transcript = Text("\(confirmed)\(tentative)\(caret)")
                .pocketIonFont(.callout)
                .frame(maxWidth: .infinity, alignment: .leading)
            // As high as the field would be with this text, and always at the last word.
            transcript
                .lineLimit(PocketIonMetrics.Composer.maxVisibleLines)
                .hidden()
                .overlay {
                    ScrollView(showsIndicators: false) {
                        transcript.accessibilityLabel(trimmed)
                    }
                    .defaultScrollAnchor(.bottom)
                    .scrollBounceBehavior(.basedOnSize)
                }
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

    /// Between `✕` and `■` while speaking. It never sends by itself: `■` leaves the text and the keyboard in the composer.
    private var voiceWaveAndTime: some View {
        HStack(spacing: PocketIonMetrics.Composer.gap) {
            VoiceWaveformStripView(
                feed: voiceManager.waveformFeed,
                isStarting: voiceManager.isStarting,
                isRecording: voiceManager.isRecording,
                isFlushing: voiceManager.isFinishingForSend,
                revealProgress: 1.0
            )
            .frame(maxWidth: .infinity)
            .frame(height: PocketIonMetrics.Composer.button)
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
        }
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
            case .runCommand(let command):
                handleSlashCommandSelection(command)
            }
        }
    }

    private func applyDictatedChunk(_ dictatedChunk: String, onto baseline: ComposerDraft, at cursor: Int) {
        let cleaned = dictatedChunk.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !cleaned.isEmpty else {
            setCurrentDraft(baseline, cursor: cursor)
            return
        }
        let snap = baseline.toAttachmentSnapshot()
        let ns = snap.text as NSString
        let safeCursor = max(0, min(cursor, ns.length))
        let needsLeadingSpace: Bool = {
            guard safeCursor > 0 else { return false }
            let prev = ns.character(at: safeCursor - 1)
            if prev == ComposerDraft.attachmentUTF16 { return true }
            if let scalar = UnicodeScalar(prev) {
                return !CharacterSet.whitespacesAndNewlines.contains(scalar)
            }
            return false
        }()
        let needsTrailingSpace: Bool = {
            guard safeCursor < ns.length else { return false }
            let next = ns.character(at: safeCursor)
            if next == ComposerDraft.attachmentUTF16 { return true }
            if let scalar = UnicodeScalar(next) {
                return !CharacterSet.whitespacesAndNewlines.contains(scalar)
            }
            return false
        }()
        let insertion = (needsLeadingSpace ? " " : "") + cleaned + (needsTrailingSpace ? " " : "")
        let res = baseline.insertingText(insertion, atAttachmentCursor: safeCursor)
        setCurrentDraft(res.draft, cursor: res.cursor)
    }

    private func openMentionPopup(token: String) {
        if let onRequestOpenMentions {
            onRequestOpenMentions(token)
        } else {
            let snap = currentDraft.toAttachmentSnapshot()
            let ns = snap.text as NSString
            let safeCursor = max(0, min(currentCursorOffset, ns.length))
            let needsSpace: Bool = {
                guard safeCursor > 0 else { return false }
                let prev = ns.character(at: safeCursor - 1)
                if prev == ComposerDraft.attachmentUTF16 { return true }
                if let scalar = UnicodeScalar(prev) { return !CharacterSet.whitespacesAndNewlines.contains(scalar) }
                return false
            }()
            let res = currentDraft.insertingText((needsSpace ? " " : "") + token, atAttachmentCursor: safeCursor)
            setCurrentDraft(res.draft, cursor: res.cursor)
            isMentionPopupDismissed = false
        }
    }

    /// One that writes into the draft does it while the sheet slides away. One that does something at once may open a
    /// sheet of its own, which has to wait until this one is gone.
    private func pickCommandFromSheet(_ command: SlashCommandItem) {
        guard command.insertsDraftOnSelection else {
            pendingPostSheetAction = .runCommand(command)
            return
        }
        let ref = ComposerNameRef.fromSlashCommand(command)
        let res = currentDraft.insertingFromSheet(
            ref,
            atAttachmentCursor: currentCursorOffset,
            wasTouched: currentHasTouched
        )
        setCurrentDraft(res.draft, cursor: res.cursor)
        pendingPostSheetAction = .focusInput
    }

    private func importSelectedPhotoItems(_ items: [PhotosPickerItem]) async {
        isImportingMedia = true
        mediaErrorMessage = nil
        defer { isImportingMedia = false }

        let expectedTotalImages = store.composerAttachments.filter(\.isInlineImage).count + items.count

        var failedCount = 0
        for item in items {
            let preferredMime = item.supportedContentTypes.first?.preferredMIMEType
            guard let rawData = try? await item.loadTransferable(type: Data.self), !rawData.isEmpty else {
                failedCount += 1
                continue
            }
            let prepared = await Task.detached(priority: .userInitiated) {
                AttachmentImporter.prepareImage(
                    from: rawData,
                    preferredMimeType: preferredMime,
                    expectedTotalImages: expectedTotalImages
                )
            }.value
            guard let prepared else {
                failedCount += 1
                continue
            }
            let label = AttachmentImporter.uniqueLabel(
                base: "photo",
                fileExtension: prepared.fileExtension,
                taken: Set(store.composerAttachments.map(\.label))
            )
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
        }
        await store.rebalanceAttachedImages()
        if failedCount > 0 {
            mediaErrorMessage = failedCount == 1
                ? PocketIonWords.couldnt(lang.t("load 1 selected photo", "加载 1 张所选照片"), lang)
                : PocketIonWords.couldnt(lang.t("load \(failedCount) selected photos", "加载 \(failedCount) 张所选照片"), lang)
        }
    }

    private func importSelectedFileURLs(_ urls: [URL]) async {
        isImportingMedia = true
        mediaErrorMessage = nil
        defer { isImportingMedia = false }

        let failedNames = await store.attachFiles(
            urls.map { AttachmentSource(url: $0) },
            reservedLabels: Set(store.composerAttachments.map(\.label))
        )
        if !failedNames.isEmpty {
            let failure = ActionFeedback.failedAttachments(names: failedNames)
            mediaErrorMessage = lang.t(failure.textEn, failure.textZh)
        }
    }

    // MARK: - Actions

    private func handleSlashCommandSelection(_ cmd: SlashCommandItem) {
        isStandaloneSlashPopupForced = false
        if !cmd.insertsDraftOnSelection {
            setCurrentDraft(.empty, cursor: 0)
            handleImmediateClientAction(cmd)
            return
        }
        let ref = ComposerNameRef.fromSlashCommand(cmd)
        if case .slash(_, let start, let endExclusive) = currentDraft.activeTrigger(atAttachmentCursor: currentCursorOffset) {
            let res = currentDraft.picking(ref, replacingAttachmentRange: start, endExclusive: endExclusive)
            setCurrentDraft(res.draft, cursor: res.cursor)
        } else {
            let res = currentDraft.insertingFromSheet(ref, atAttachmentCursor: currentCursorOffset, wasTouched: currentHasTouched)
            setCurrentDraft(res.draft, cursor: res.cursor)
        }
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
            let base = currentDraft
            let baseCursor = currentCursorOffset
            voiceManager.toggleRecording(
                existingDraft: "",
                appLanguage: lang,
                contextTextHint: voiceContextHint
            ) { dictatedChunk in
                applyDictatedChunk(dictatedChunk, onto: base, at: baseCursor)
            }
        case .stop:
            voiceManager.stopRecording()
            store.stopActiveCascadeStreaming()
        case .send:
            submitMessage()
        case .voiceStop:
            voiceManager.stopRecordingAndKeepDraft()
            triggerVoiceEditHandoffHighlight()
        case .confirmEdit:
            confirmQueuedMessageEdit()
        }
    }

    private func confirmQueuedMessageEdit() {
        voiceManager.stopRecording()
        mediaErrorMessage = nil
        if externalDraft == nil && store.composerDraft != currentDraft {
            store.composerDraft = currentDraft
        }
        if currentDraft.isBlank && aboveTextAttachments.isEmpty, let onUnsendQueuedEdit {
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
        let submittedDraft = currentDraft
        let trimmed = submittedDraft.plainText.trimmingCharacters(in: .whitespacesAndNewlines)

        // `/feedback` (and `/feedback <title>`) MUST work even when host is offline/blocked and NEVER send to Antigravity.
        if !submittedDraft.hasNames,
           let clientCmd = SlashCommandItem.matchImmediateClientAction(for: trimmed),
           clientCmd.command.lowercased() == "/feedback" {
            handleImmediateClientAction(clientCmd, rawDraft: trimmed)
            return
        }

        guard !effectiveIsSendBlocked else { return }
        guard !submittedDraft.isBlank || !store.composerAttachments.isEmpty else { return }

        if !submittedDraft.hasNames, !isWaitingForUserDecision, let clientCmd = SlashCommandItem.matchImmediateClientAction(for: trimmed) {
            setCurrentDraft(.empty, cursor: 0)
            handleImmediateClientAction(clientCmd)
            return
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
        var isEmptiedAlready = false
        if isSendNowAction, let onSendNow {
            onSendNow(trimmed)
            didDispatch = true
        } else if let onAnswer = resolvedIsWaitingForQuestion ? onSubmitQuestionAnswer
            : resolvedIsWaitingForApproval ? onSubmitApprovalFeedback : nil {
            // Emptied before, not after: an answer that isn't taken is back in the field at once.
            isEmptiedAlready = true
            setCurrentDraft(.empty, cursor: 0)
            onAnswer(trimmed)
            didDispatch = true
        } else if let onSubmitDraft {
            onSubmitDraft(submittedDraft)
            didDispatch = true
        } else {
            if store.composerDraft != submittedDraft {
                store.composerDraft = submittedDraft
            }
            didDispatch = store.sendCurrentDraft(
                bypassStreamingQueue: isSendNowAction || resolvedStrategy == .nextInvocation || isWaitingForUserDecision,
                deliveryStrategyOverride: isWaitingForUserDecision ? nil : resolvedStrategy
            )
        }
        if didDispatch {
            if !isEmptiedAlready { setCurrentDraft(.empty, cursor: 0) }
            hasTouchedBinding.wrappedValue = false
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
            Text(PocketIonTime.clock(elapsedSeconds))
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
    @Environment(\.dynamicTypeSize) private var textSize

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
            onTap()
        } label: {
            if textSize.isAccessibilitySize {
                // On its own line under the text there is room to wrap, so nothing is cut.
                let shape = RoundedRectangle(cornerRadius: PocketIonMetrics.Composer.button / 2, style: .continuous)
                HStack(spacing: PocketIonSpacing.s4) {
                    ViewThatFits(in: .horizontal) {
                        HStack(spacing: PocketIonSpacing.s4) {
                            name(parts).fixedSize()
                            effort(parts, dot: true).fixedSize()
                        }
                        VStack(alignment: .leading, spacing: 0) {
                            name(parts)
                            effort(parts, dot: false)
                        }
                        .multilineTextAlignment(.leading)
                        .fixedSize(horizontal: false, vertical: true)
                    }
                    chevron
                }
                .padding(.horizontal, PocketIonSpacing.s12)
                .padding(.vertical, PocketIonSpacing.s6)
                .frame(minHeight: PocketIonMetrics.Composer.button)
                .antigravityFlatLiquidGlass(in: shape, isInteractive: true)
                .contentShape(shape)
            } else {
                // ui-standard-allow: ios-space composer geometry (UE 02)
                HStack(spacing: 5) {
                    name(parts)
                        .lineLimit(1)
                        .truncationMode(.middle)
                        .layoutPriority(0)
                        .contentTransition(.numericText())
                    effort(parts, dot: true)
                        .lineLimit(1)
                        .fixedSize(horizontal: true, vertical: false)
                        .layoutPriority(1)
                        .contentTransition(.numericText())
                    chevron
                }
                // ui-standard-allow: ios-space composer geometry (UE 02)
                .padding(.leading, 13)
                // ui-standard-allow: ios-space composer geometry (UE 02)
                .padding(.trailing, 10)
                .frame(minHeight: PocketIonMetrics.Composer.button)
                .antigravityFlatLiquidGlass(in: Capsule(), isInteractive: true)
                .contentShape(Capsule())
            }
        }
        .buttonStyle(AntigravityTactileButtonStyle())
        .animation(AntigravityMotion.composerModelChipWidth(reduceMotion: reduceMotion), value: animationKey)
        .accessibilityLabel(accessibilityText)
        .accessibilityIdentifier(PocketIonAccessibilityID.Composer.model)
    }

    private func name(_ parts: ComposerModelChipParts) -> some View {
        Text(parts.modelName)
            .pocketIonFont(.subheadSemibold)
            .foregroundStyle(AntigravityTheme.inkReading)
    }

    @ViewBuilder
    private func effort(_ parts: ComposerModelChipParts, dot: Bool) -> some View {
        if let effort = parts.effortLabel, !effort.isEmpty {
            Text(dot ? "· \(effort)" : effort)
                .pocketIonFont(.subhead)
                .fontWeight(.medium)
                .foregroundStyle(AntigravityTheme.inkSecondary)
        }
    }

    private var chevron: some View {
        Image(systemName: "chevron.down")
            // ui-standard-allow: ios-icon-size composer geometry (UE 02)
            .font(.system(size: 8, weight: .semibold))
            .foregroundStyle(AntigravityTheme.inkSecondary)
            .fixedSize()
            .accessibilityHidden(true)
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
