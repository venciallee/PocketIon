import SwiftUI
import AntigravityData

/// Files, conversations, rules and plugins while you type `@` (UE `v2-ios-composer-mention`, `v2-ios-composer-offline`).
/// It brings the rows; `PocketIonSuggestionPanel` is the rest. A computer that doesn't answer is one plain line above
/// them, never its raw error, and what the phone has itself stays in the list.
public struct MentionAutocompletePopupView: View {
    public var query: String
    public var candidates: [ContextCandidateItem]
    public var isCloudSession: Bool
    public var isSearchingHostFiles: Bool
    public var hostDisplayName: String?
    public var hostSearchUnsupportedMessage: String?
    public var hostSearchErrorMessage: String?
    public var activeBrowseFilter: MentionBrowseCategory?
    public var language: AppLanguage
    public var maxHeight: CGFloat
    public var isGoogleDriveEnabled: Bool
    public var onSelectBrowseFilter: ((MentionBrowseCategory?) -> Void)?
    public var onSelectCandidate: (ContextCandidateItem) -> Void
    public var onSelectGoogleDrive: (() -> Void)?
    public var onRetryHostSearch: (() -> Void)?
    public var onTopCandidateChanged: ((ContextCandidateItem?) -> Void)?
    public var onDismiss: () -> Void

    public init(
        query: String,
        candidates: [ContextCandidateItem],
        isCloudSession: Bool,
        isSearchingHostFiles: Bool,
        hostDisplayName: String? = nil,
        hostSearchUnsupportedMessage: String?,
        hostSearchErrorMessage: String? = nil,
        activeBrowseFilter: MentionBrowseCategory? = nil,
        language: AppLanguage,
        maxHeight: CGFloat = 480,
        isGoogleDriveEnabled: Bool = false,
        onSelectBrowseFilter: ((MentionBrowseCategory?) -> Void)? = nil,
        onSelectCandidate: @escaping (ContextCandidateItem) -> Void,
        onSelectGoogleDrive: (() -> Void)? = nil,
        onRetryHostSearch: (() -> Void)? = nil,
        onTopCandidateChanged: ((ContextCandidateItem?) -> Void)? = nil,
        onDismiss: @escaping () -> Void
    ) {
        self.query = query
        self.candidates = candidates
        self.isCloudSession = isCloudSession
        self.isSearchingHostFiles = isSearchingHostFiles
        self.hostDisplayName = hostDisplayName
        self.hostSearchUnsupportedMessage = hostSearchUnsupportedMessage
        self.hostSearchErrorMessage = hostSearchErrorMessage
        self.activeBrowseFilter = activeBrowseFilter
        self.language = language
        self.maxHeight = maxHeight
        self.isGoogleDriveEnabled = isGoogleDriveEnabled
        self.onSelectBrowseFilter = onSelectBrowseFilter
        self.onSelectCandidate = onSelectCandidate
        self.onSelectGoogleDrive = onSelectGoogleDrive
        self.onRetryHostSearch = onRetryHostSearch
        self.onTopCandidateChanged = onTopCandidateChanged
        self.onDismiss = onDismiss
    }

    private var orderedCandidates: [ContextCandidateItem] {
        if !query.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
            return candidates
        }
        return MentionAutocompleteEngine.orderForBrowse(candidates)
    }

    private var resolvedHostNotice: MentionHostNotice? {
        guard !isCloudSession else { return nil }
        return MentionAutocompleteEngine.formatHostNotice(
            hostDisplayName: hostDisplayName,
            unsupportedMessage: hostSearchUnsupportedMessage,
            errorMessage: hostSearchErrorMessage,
            language: language
        )
    }

    private var showsGoogleDriveRow: Bool {
        guard !isCloudSession, isGoogleDriveEnabled, onSelectGoogleDrive != nil else { return false }
        let q = query.trimmingCharacters(in: .whitespacesAndNewlines).lowercased()
        if !q.isEmpty {
            return "drive".hasPrefix(q) || "gdrive".hasPrefix(q) || "google drive".contains(q)
        }
        return true
    }

    private var trailing: PocketIonSuggestionTrailing {
        isSearchingHostFiles
            ? .working(on: language.t("files", "文件"), identifier: "composer-mention-loading")
            : .nothing
    }

    private var noticeLine: PocketIonSuggestionNotice? {
        resolvedHostNotice.map { notice in
            PocketIonSuggestionNotice(
                message: notice.message,
                identifier: notice.isUnsupported ? "mention-host-unsupported-banner" : "mention-host-error-banner",
                retryIdentifier: "mention-host-retry-button",
                onRetry: notice.isRetryable && !isSearchingHostFiles ? onRetryHostSearch : nil
            )
        }
    }

    private var emptyLine: PocketIonSuggestionEmptyLine {
        if isSearchingHostFiles {
            return .says(
                language.t("Searching project files…", "正在搜索项目文件…"),
                identifier: "composer-mention-searching"
            )
        }
        let typed = query.trimmingCharacters(in: .whitespacesAndNewlines)
        let text: String = if !typed.isEmpty {
            PocketIonWords.noMatches(typed, language)
        } else if isCloudSession {
            language.t("No matching conversations or rules", "未找到匹配的对话或规则")
        } else {
            language.t("No matching files, conversations, rules, or plugins", "未找到匹配的文件、对话、规则或插件")
        }
        return .says(text, identifier: "composer-mention-empty")
    }

    public var body: some View {
        let items = orderedCandidates
        let first = items.first
        PocketIonSuggestionPanel(
            hint: isCloudSession
                ? language.t("Search conversations and rules", "搜索对话和规则")
                : language.t("Search files, conversations, rules, plugins", "搜索文件、对话、规则、插件"),
            hintIdentifier: "composer-mention-hint",
            trailing: trailing,
            notice: noticeLine,
            rowCount: items.count + (showsGoogleDriveRow ? 1 : 0),
            emptyLine: emptyLine,
            language: language,
            maxHeight: maxHeight,
            accessibilityIdentifier: "composer-mention-popup",
            onDismiss: onDismiss
        ) {
            ForEach(items) { item in
                row(item, isHighlighted: item.id == first?.id)
            }
            if showsGoogleDriveRow, let onSelectGoogleDrive {
                googleDriveRow(isHighlighted: items.isEmpty, action: onSelectGoogleDrive)
            }
        }
        .onChange(of: first?.id, initial: true) { _, _ in
            onTopCandidateChanged?(first)
        }
    }

    private func row(_ item: ContextCandidateItem, isHighlighted: Bool) -> some View {
        let isFile = item.category == .files || item.category == .folder
        return PocketIonSuggestionRow(
            title: item.title,
            typed: query,
            isMono: isFile,
            line: item.timedSubtitle(language),
            lineTruncation: .middle,
            kind: localizedKind(for: item),
            isHighlighted: isHighlighted,
            identifier: "mention-row-\(item.id)",
            action: { onSelectCandidate(item) }
        ) {
            PocketIonSuggestionTile {
                if isFile {
                    AntigravityFileIconView(
                        path: item.subtitle.isEmpty ? item.title : item.subtitle,
                        isDirectory: item.category == .folder,
                        size: 18,
                        style: .bare
                    )
                } else {
                    glyph(nonFileSymbol(for: item), color: nonFileGlyphColor(for: item))
                }
            }
        }
    }

    private func glyph(_ systemImage: String, color: Color) -> some View {
        Image(systemName: systemImage)
            .font(.system(size: PocketIonSpec.Icon.inline, weight: .medium))
            .foregroundStyle(color)
    }

    private func nonFileSymbol(for item: ContextCandidateItem) -> String {
        switch item.category {
        case .rules: return "doc.text.fill"
        case .plugins: return "puzzlepiece.extension.fill"
        case .mentions: return "bubble.left.fill"
        case .actions: return "bolt.fill"
        case .skills: return "sparkles"
        case .drive: return "externaldrive.fill"
        case .folder: return "folder.fill"
        case .files: return "doc.text.fill"
        }
    }

    private func nonFileGlyphColor(for item: ContextCandidateItem) -> Color {
        switch item.category {
        case .plugins: return PocketIonAccentSlot.cyan.glyphColor
        case .drive: return PocketIonAccentSlot.ionBlue.glyphColor
        case .actions: return PocketIonAccentSlot.ionBlue.glyphColor
        case .skills: return PocketIonAccentSlot.cyan.glyphColor
        case .rules, .mentions, .folder, .files: return AntigravityTheme.inkSecondary
        }
    }

    private func localizedKind(for item: ContextCandidateItem) -> String {
        switch item.category {
        case .files: return language.t("File", "文件")
        case .folder: return language.t("Folder", "文件夹")
        case .mentions: return PocketIonWords.conversation(language)
        case .rules: return language.t("Rule", "规则")
        case .plugins, .drive: return PocketIonWords.pluginCard(language)
        case .actions: return language.t("Command", "命令")
        case .skills: return language.t("Skill", "技能")
        }
    }

    private func googleDriveRow(isHighlighted: Bool, action: @escaping () -> Void) -> some View {
        PocketIonSuggestionRow(
            title: "Google Drive",
            line: TimedText(
                [language.t("Search files with @drive: or paste Drive links", "使用 @drive: 搜索文件或粘贴 Drive 链接")],
                nil,
                language
            ),
            kind: PocketIonWords.pluginCard(language),
            isHighlighted: isHighlighted,
            identifier: "mention-row-google-drive",
            action: action
        ) {
            PocketIonSuggestionTile {
                glyph("externaldrive.fill", color: PocketIonAccentSlot.ionBlue.glyphColor)
            }
        }
    }
}

/// Self-contained floating `@` mention autocomplete host shared across `AgentsHomeViewController`,
/// `CascadeChatViewController`, and standalone `ChatComposerView` fallbacks.
public struct ComposerMentionAutocompleteHostView: View {
    @Bindable public var store: AntigravitySessionStore
    public var mentionContext: MentionMatchContext
    public var isCloudSession: Bool
    public var workspaceUri: String
    public var instanceUuidOverride: String?
    public var activeCascadeIdOverride: String?
    public var hostDisplayNameOverride: String?
    public var language: AppLanguage
    public var maxHeight: CGFloat
    public var onSelectCandidate: (ContextCandidateItem) -> Void
    public var onSelectGoogleDrive: (() -> Void)?
    public var onTopCandidateChanged: ((ContextCandidateItem?) -> Void)?
    public var onDismiss: () -> Void

    @State private var mentionHostSearchResult: WorkspaceFileSearchResult = .empty
    @State private var searchedWorkspaceKey: String = ""
    @State private var isSearchingMentionHostFiles: Bool = false
    @State private var mentionSearchRetryNonce: Int = 0

    public init(
        store: AntigravitySessionStore,
        mentionContext: MentionMatchContext,
        isCloudSession: Bool,
        workspaceUri: String,
        instanceUuidOverride: String? = nil,
        activeCascadeIdOverride: String? = nil,
        hostDisplayNameOverride: String? = nil,
        language: AppLanguage,
        maxHeight: CGFloat = 480,
        onSelectCandidate: @escaping (ContextCandidateItem) -> Void,
        onSelectGoogleDrive: (() -> Void)? = nil,
        onTopCandidateChanged: ((ContextCandidateItem?) -> Void)? = nil,
        onDismiss: @escaping () -> Void
    ) {
        self.store = store
        self.mentionContext = mentionContext
        self.isCloudSession = isCloudSession
        self.workspaceUri = workspaceUri
        self.instanceUuidOverride = instanceUuidOverride
        self.activeCascadeIdOverride = activeCascadeIdOverride
        self.hostDisplayNameOverride = hostDisplayNameOverride
        self.language = language
        self.maxHeight = maxHeight
        self.onSelectCandidate = onSelectCandidate
        self.onSelectGoogleDrive = onSelectGoogleDrive
        self.onTopCandidateChanged = onTopCandidateChanged
        self.onDismiss = onDismiss
    }

    private var workspaceKey: String {
        "\(isCloudSession ? "cloud" : "local")|\(workspaceUri)|\(instanceUuidOverride ?? "")"
    }

    private var searchTaskKey: String {
        "\(workspaceKey)|\(mentionContext.query)|\(mentionSearchRetryNonce)"
    }

    private var resolvedHostDisplayName: String? {
        if let explicit = hostDisplayNameOverride?.trimmingCharacters(in: .whitespacesAndNewlines),
           !explicit.isEmpty {
            return explicit
        }
        if let targetId = instanceUuidOverride?.trimmingCharacters(in: .whitespacesAndNewlines),
           !targetId.isEmpty,
           let matched = store.pairedLocalHosts.first(where: { $0.instanceId.caseInsensitiveCompare(targetId) == .orderedSame }) {
            return matched.hostname
        }
        if case let .localHost(_, name) = store.selectedHostScope,
           !name.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
            return name
        }
        let activeName = store.activeHost.hostname.trimmingCharacters(in: .whitespacesAndNewlines)
        return activeName.isEmpty ? nil : activeName
    }

    public var body: some View {
        let matches = store.filteredMentionCandidates(
            for: mentionContext.query,
            isCloudSession: isCloudSession,
            workspaceUri: workspaceUri,
            hostSearchFiles: mentionHostSearchResult.files,
            browseFilter: nil,
            activeCascadeId: activeCascadeIdOverride
        )
        let driveEnabled = MentionAutocompleteEngine.hasGoogleDrivePluginEnabled(in: store.customizations.plugins)
        MentionAutocompletePopupView(
            query: mentionContext.query,
            candidates: matches,
            isCloudSession: isCloudSession,
            isSearchingHostFiles: isSearchingMentionHostFiles,
            hostDisplayName: resolvedHostDisplayName,
            hostSearchUnsupportedMessage: mentionHostSearchResult.unsupportedMessage,
            hostSearchErrorMessage: mentionHostSearchResult.errorMessage,
            language: language,
            maxHeight: maxHeight,
            isGoogleDriveEnabled: driveEnabled,
            onSelectCandidate: onSelectCandidate,
            onSelectGoogleDrive: onSelectGoogleDrive,
            onRetryHostSearch: { mentionSearchRetryNonce += 1 },
            onTopCandidateChanged: onTopCandidateChanged,
            onDismiss: onDismiss
        )
        .task(id: searchTaskKey) {
            if isCloudSession {
                isSearchingMentionHostFiles = false
                mentionHostSearchResult = .empty
                return
            }
            isSearchingMentionHostFiles = true
            if searchedWorkspaceKey != workspaceKey {
                searchedWorkspaceKey = workspaceKey
                mentionHostSearchResult = .empty
            }
            let res = await store.searchWorkspaceFilesForMention(
                query: mentionContext.query,
                workspaceUri: workspaceUri,
                isCloudSession: isCloudSession,
                instanceUuidOverride: instanceUuidOverride,
                previousFiles: mentionHostSearchResult.files,
                typingDebounceMs: mentionContext.query.isEmpty ? 0 : 180,
                onPartialResult: { mentionHostSearchResult = $0 }
            )
            guard !Task.isCancelled else { return }
            mentionHostSearchResult = res
            isSearchingMentionHostFiles = false
        }
    }
}
