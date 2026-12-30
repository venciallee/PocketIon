import SwiftUI
import AntigravityData

/// What to put next to a message (`v2-ios-sheet-context`): something from this phone, from the project, or a command.
///
/// Files, folders, mentions, actions and the permission open inside the same sheet. What is picked on one of these pages
/// stays picked on the others until it is added. Files, folders and Drive need a computer, so Cloud doesn't have them.
public struct AddContextSheetView: View {
    enum Page: Hashable { case files, folders, mentions, actions, permission }

    static let backIdentifier = "btn-add-context-back"

    @Bindable public var store: AntigravitySessionStore
    public var isCloudSession: Bool
    public var isNewConversationContext: Bool
    public var workspaceUri: String
    public var instanceUuidOverride: String?
    public var onAttachChips: (([ComposerAttachmentChip]) -> Void)?
    public var onPickPhotos: (() -> Void)?
    public var onPickDeviceFile: (() -> Void)?
    public var onPickCommand: ((SlashCommandItem) -> Void)?
    public var onTriggerMentions: ((String) -> Void)?
    public var onActivateBrowserWorkflow: (() -> Void)?
    public var onDismiss: (() -> Void)?

    @Environment(\.dismiss) private var dismiss
    @State private var path: [Page] = []
    @State private var picks: [ContextCandidateItem] = []

    /// Without a closure the store takes what is picked: the sheet can also be opened from outside the composer.
    public init(
        store: AntigravitySessionStore,
        isCloudSession: Bool = false,
        isNewConversationContext: Bool,
        workspaceUri: String = "",
        instanceUuidOverride: String? = nil,
        onAttachChips: (([ComposerAttachmentChip]) -> Void)? = nil,
        onPickPhotos: (() -> Void)? = nil,
        onPickDeviceFile: (() -> Void)? = nil,
        onPickCommand: ((SlashCommandItem) -> Void)? = nil,
        onTriggerMentions: ((String) -> Void)? = nil,
        onActivateBrowserWorkflow: (() -> Void)? = nil,
        onDismiss: (() -> Void)? = nil
    ) {
        self.store = store
        self.isCloudSession = isCloudSession
        self.isNewConversationContext = isNewConversationContext
        self.workspaceUri = workspaceUri
        self.instanceUuidOverride = instanceUuidOverride
        self.onAttachChips = onAttachChips
        self.onPickPhotos = onPickPhotos
        self.onPickDeviceFile = onPickDeviceFile
        self.onPickCommand = onPickCommand
        self.onTriggerMentions = onTriggerMentions
        self.onActivateBrowserWorkflow = onActivateBrowserWorkflow
        self.onDismiss = onDismiss
    }

    private var lang: AppLanguage { store.appearancePreferences.language }

    public var body: some View {
        PocketIonSheetStack(.short, path: $path) {
            root
        } destination: { page in
            switch page {
            case .files: browse(.files)
            case .folders: browse(.folders)
            case .mentions:
                AddContextMentionsPage(
                    store: store,
                    isCloudSession: isCloudSession,
                    isNewConversation: isNewConversationContext,
                    workspaceUri: workspaceUri,
                    picks: $picks,
                    onAdd: addPicks
                )
                .pageNow()
            case .actions:
                SlashCommandsSheet(
                    store: store,
                    isCloudSession: isCloudSession,
                    isNewConversation: isNewConversationContext,
                    workspaceUri: workspaceUri,
                    instanceUuidOverride: instanceUuidOverride,
                    backIdentifier: Self.backIdentifier,
                    onPick: onPickCommand,
                    onDismiss: close
                )
            case .permission:
                PermissionsSheetView(
                    store: store,
                    isRemoteOverride: isCloudSession,
                    isGlobalSettings: isNewConversationContext,
                    conversationCascadeId: isNewConversationContext ? "" : store.activeCascadeId,
                    backIdentifier: Self.backIdentifier,
                    onDismiss: close
                )
            }
        }
        .task(id: prewarmKey) { await prewarm() }
    }

    private func browse(_ kind: AddContextBrowsePage.Kind) -> some View {
        AddContextBrowsePage(
            store: store,
            kind: kind,
            workspaceUri: workspaceUri,
            instanceUuidOverride: instanceUuidOverride,
            computer: rawComputerName,
            isOffline: !isComputerOnline,
            picks: $picks,
            onAdd: addPicks
        )
        .pageNow()
    }

    // MARK: - First page

    private var root: some View {
        PocketIonModalSheet(
            .short,
            header: .title(lang.t("Add context", "添加上下文")),
            identifiers: .init(close: PocketIonAccessibilityID.AddContext.close),
            onClose: onDismiss
        ) {
            if onPickPhotos != nil || onPickDeviceFile != nil { tiles }
            tools
            conversation
        }
        .accessibilityIdentifier(PocketIonAccessibilityID.AddContext.liveMenu)
    }

    private var tiles: some View {
        HStack(spacing: PocketIonSpec.Distance.inline) {
            if let onPickPhotos {
                PocketIonSheetActionTile(
                    systemImage: "photo.fill",
                    slot: .coral,
                    title: lang.t("Photos", "相册"),
                    accessibilityIdentifier: PocketIonAccessibilityID.AddContext.pickPhotos,
                    action: onPickPhotos
                )
                .accessibilityLabel(lang.t("Choose images from Photos", "从相册选择图片"))
            }
            if let onPickDeviceFile {
                PocketIonSheetActionTile(
                    systemImage: "paperclip",
                    slot: .cyan,
                    title: lang.t("Device files", "本地文件"),
                    accessibilityIdentifier: PocketIonAccessibilityID.AddContext.attachDeviceFile,
                    action: onPickDeviceFile
                )
                .accessibilityLabel(lang.t("Attach file or media from device", "从设备附加文档或媒体"))
            }
        }
    }

    private var tools: some View {
        PocketIonSheetSection(isCloudSession ? nil : lang.t("Project & tools", "项目与工具"), isLazy: false) {
            if !isCloudSession {
                row(
                    "doc.text.fill", .violet, lang.t("Files", "文件"), lang.t("Browse project files", "浏览项目文件"),
                    id: PocketIonAccessibilityID.AddContext.files
                ) { path.append(.files) }
                row(
                    "folder.fill", .neutral, lang.t("Folder", "文件夹"), lang.t("Attach a folder", "附加文件夹"),
                    id: PocketIonAccessibilityID.AddContext.folder
                ) { path.append(.folders) }
            }
            row(
                "at", .ionBlue, lang.t("Mentions", "引用"),
                isCloudSession
                    ? lang.t("Rules & past conversations", "规则与历史对话")
                    : lang.t("Rules, conversations & plugins", "规则、历史对话与插件"),
                id: PocketIonAccessibilityID.AddContext.mentions
            ) { path.append(.mentions) }
            row(
                "slash.circle.fill", .cyan, lang.t("Actions", "快捷指令"),
                isCloudSession
                    ? lang.t("Commands & built-in skills", "指令与内置技能")
                    : lang.t("Commands, skills & workflows", "指令、技能与工作流"),
                id: PocketIonAccessibilityID.AddContext.actions
            ) { path.append(.actions) }
            browserRow
            if !isCloudSession && MentionAutocompleteEngine.hasGoogleDrivePluginEnabled(in: store.customizations.plugins) {
                row(
                    "externaldrive.fill", .violet, lang.t("Drive", "云端硬盘"),
                    lang.t("Search Google Drive with @drive:", "使用 @drive: 搜索云端硬盘文件"),
                    id: PocketIonAccessibilityID.AddContext.drive
                ) { searchDrive() }
            }
        } trailing: {
            if !isCloudSession {
                PocketIonHostLabel(computerName, slot: isComputerOnline ? .emerald : .amber)
            }
        }
    }

    private var conversation: some View {
        let preset = isNewConversationContext
            ? store.permissionPreset(isRemote: isCloudSession)
            : store.effectivePermissionPreset(for: store.activeCascadeId, isRemoteOverride: isCloudSession)
        return PocketIonSheetSection(
            isNewConversationContext ? lang.t("New conversations", "新对话") : PocketIonWords.thisConversation(lang),
            isLazy: false
        ) {
            Button {
                path.append(.permission)
            } label: {
                PocketIonListRow(
                    leading: .badge(systemName: preset.semanticIcon.sfSymbolName, slot: PermissionPresetRow.slot(for: preset)),
                    title: lang.t("Permission", "权限"),
                    trailingValue: preset.localizedTitle(for: lang),
                    showsChevron: true
                )
            }
            .buttonStyle(.pocketIonRow)
            .accessibilityIdentifier(PocketIonAccessibilityID.AddContext.permission)
        }
    }

    private func row(
        _ icon: String,
        _ slot: PocketIonAccentSlot,
        _ title: String,
        _ subtitle: String,
        id: String,
        action: @escaping () -> Void
    ) -> some View {
        Button {
            action()
        } label: {
            PocketIonListRow(
                leading: .badge(systemName: icon, slot: slot),
                title: title,
                subtitle: subtitle,
                showsChevron: true
            )
        }
        .buttonStyle(.pocketIonRow)
        .accessibilityIdentifier(id)
    }

    /// Opens nothing, so it has no arrow. A check says that it is in the message already.
    private var browserRow: some View {
        let activeDraft = isNewConversationContext ? store.homeDraft : store.composerDraft
        let isAdded = activeDraft.names.contains {
            $0.copyToken.caseInsensitiveCompare(Self.browserCommand) == .orderedSame
        }
        return Button {
            if let onActivateBrowserWorkflow {
                onActivateBrowserWorkflow()
            } else {
                let ref = ComposerNameRef.command(label: Self.browserCommand)
                if isNewConversationContext {
                    store.homeDraft = store.homeDraft.insertingFromSheet(ref, atAttachmentCursor: nil, wasTouched: false).draft
                } else {
                    store.composerDraft = store.composerDraft.insertingFromSheet(ref, atAttachmentCursor: nil, wasTouched: false).draft
                }
                close()
            }
        } label: {
            PocketIonListRow(
                leading: .badge(systemName: "globe", slot: .emerald),
                title: lang.t("Browser", "浏览器"),
                subtitle: lang.t("Adds /browser to your message", "在消息中添加 /browser")
            ) {
                if isAdded {
                    Image(systemName: "checkmark")
                        .font(.system(size: PocketIonMetrics.IconSize.badge, weight: .semibold))
                        .foregroundStyle(AntigravityTheme.inkReading)
                        .accessibilityHidden(true)
                }
            }
        }
        .buttonStyle(.pocketIonRow)
        .accessibilityValue(isAdded ? lang.t("Added", "已添加") : "")
        .accessibilityIdentifier(PocketIonAccessibilityID.AddContext.browser)
    }

    private static let browserCommand = "/browser"
    private static let driveToken = "@drive:"

    // MARK: - The computer

    private var computerName: String { PocketIonComputerWords.label(rawComputerName, lang) }

    /// As it came. A sentence with a computer in it puts its own words where there is no name.
    private var rawComputerName: String {
        store.resolvedHostName(forInstanceUuid: instanceUuidOverride, fallback: store.activeHost.hostname)
    }

    private var isComputerOnline: Bool {
        store.isLocalHostOnline(
            instanceId: instanceUuidOverride ?? store.activeHost.instanceId,
            hostname: store.activeHost.hostname
        )
    }

    private var prewarmKey: String {
        "\(isCloudSession)|\(workspaceUri)|\(instanceUuidOverride ?? "")"
    }

    /// The first folder is on its way before anybody taps Files.
    private func prewarm() async {
        guard !store.isVerificationMode, !isCloudSession, store.isLiveBackendConnected,
              let root = store.resolveWorkspaceBrowseRootUri(
                  workspaceUri: workspaceUri,
                  instanceUuidOverride: instanceUuidOverride
              ), !root.isEmpty
        else { return }
        _ = await store.browseWorkspaceDirectoryForMention(
            directoryPath: "",
            workspaceRootUri: root,
            instanceUuidOverride: instanceUuidOverride
        )
        guard !Task.isCancelled else { return }
        await store.prewarmComposerContext(
            workspaceUri: workspaceUri,
            isCloudSession: false,
            instanceUuidOverride: instanceUuidOverride
        )
    }

    // MARK: - What a tap does

    private func addPicks() {
        let chips = picks
            .sorted { $0.title.localizedCaseInsensitiveCompare($1.title) == .orderedAscending }
            .map { MentionAutocompleteEngine.toAttachmentChip(candidate: $0, workspaceUri: workspaceUri) }
        if let onAttachChips {
            onAttachChips(chips)
        } else {
            let known = store.composerAttachments
            store.composerAttachments = known + chips.filter { chip in
                !known.contains { $0.id == chip.id || $0.label == chip.label }
            }
        }
        close()
    }

    private func searchDrive() {
        if let onTriggerMentions {
            onTriggerMentions(Self.driveToken)
            return
        }
        store.composerDraftText = MentionAutocompleteEngine.appendMentionTrigger(
            toDraft: store.composerDraftText,
            token: Self.driveToken
        )
        close()
    }

    private func close() {
        if let onDismiss { onDismiss() } else { dismiss() }
    }
}

// MARK: - Shared by the pages

/// A round mark at the right of a row: more than one can be picked.
struct AddContextPickMark: View {
    let isPicked: Bool

    private static let diameter: CGFloat = 24

    var body: some View {
        ZStack {
            if isPicked {
                Circle().fill(AntigravityTheme.monochromeCTABackground)
                Image(systemName: "checkmark")
                    .font(.system(size: PocketIonSpec.Icon.inline, weight: .bold))
                    .foregroundStyle(AntigravityTheme.monochromeCTAForeground)
            } else {
                Circle().stroke(AntigravityTheme.inkSecondary.opacity(0.45), lineWidth: 1.5)
            }
        }
        .frame(width: Self.diameter, height: Self.diameter)
        .accessibilityHidden(true)
    }
}

/// Adds what is picked on all pages. Without a pick there is nothing to add, and Back or Close leave.
struct AddContextAddButton: View {
    @Environment(\.appLanguage) private var lang
    let count: Int
    let onAdd: () -> Void

    var body: some View {
        PocketIonSheetPinnedButton(
            count == 0
                ? lang.t("Add to message", "添加到消息")
                : PocketIonWords.addToMessage(count, lang),
            isFilled: true,
            accessibilityIdentifier: "btn-add-to-message"
        ) {
            onAdd()
        }
        .disabled(count == 0)
    }
}

extension Binding where Value == [ContextCandidateItem] {
    func contains(_ item: ContextCandidateItem) -> Bool {
        wrappedValue.contains { $0.id == item.id }
    }

    @MainActor
    func toggle(_ item: ContextCandidateItem) {
        AntigravityHaptics.changed()
        wrappedValue = contains(item) ? wrappedValue.filter { $0.id != item.id } : wrappedValue + [item]
    }
}
