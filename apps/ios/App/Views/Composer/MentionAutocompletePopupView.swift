import SwiftUI
import AntigravityData

/// Floating `@` Mention Context autocomplete card aligned with PocketIon UE v4 (`v2-ds-composer-budget`,
/// `v2-ios-composer-mention-light`, `v2-ios-composer-mention`, `v2-ios-composer-offline-light`).
///
/// Key layout invariants:
/// - Anchored 8 pt above the docked composer, growing upward to fit its rows up to 8 pt under the top bar.
/// - No title, no `✕` button, no filter pills, and no section headers: one muted hint line at the top
///   (with a spinner while the host searches) and each row states its kind on the right.
/// - Host errors render as one quiet plain-word line with Retry (never raw `"HTTP 503: ..."`).
/// - Swipe down on the header or pull past the top of the list to dismiss.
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

    @Environment(\.colorScheme) private var colorScheme
    @State private var measuredChromeHeight: CGFloat = 0
    @State private var measuredContentHeight: CGFloat = 0
    @State private var hasTriggeredOverscrollDismiss: Bool = false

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
        let recentFiles = candidates.filter { $0.isRecent && ($0.category == .files || $0.category == .folder) }
        let otherFiles = candidates.filter { !$0.isRecent && ($0.category == .files || $0.category == .folder) }
        let conversations = candidates.filter { $0.category == .mentions }
        let rules = candidates.filter { $0.category == .rules }
        let plugins = candidates.filter { $0.category == .plugins }
        let others = candidates.filter {
            $0.category != .files
                && $0.category != .folder
                && $0.category != .mentions
                && $0.category != .rules
                && $0.category != .plugins
        }
        return recentFiles + otherFiles + conversations + rules + plugins + others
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

    private var estimatedChromeHeight: CGFloat {
        var total: CGFloat = 44 // single muted hint line
        if resolvedHostNotice != nil {
            total += 44 // quiet one-line host notice + retry
        }
        return total
    }

    private func estimatedContentHeight(rowCount: Int) -> CGFloat {
        let total = 12 + CGFloat(rowCount) * 52
        return max(56, total)
    }

    private var highlightedRowFill: Color {
        colorScheme == .dark
            ? Color.white.opacity(0.07)
            : Color.black.opacity(0.07)
    }

    private func resolvedScrollHeight(rowCount: Int) -> CGFloat {
        let chromeHeight = measuredChromeHeight > 1 ? measuredChromeHeight : estimatedChromeHeight
        let availableScroll = max(56, maxHeight - chromeHeight)
        let desired = measuredContentHeight > 1 ? measuredContentHeight : estimatedContentHeight(rowCount: rowCount)
        return min(desired, availableScroll)
    }

    private var swipeDownDismissGesture: some Gesture {
        DragGesture(minimumDistance: 18, coordinateSpace: .local)
            .onEnded { value in
                if value.translation.height > 28 && value.translation.height > abs(value.translation.width) {
                    onDismiss()
                }
            }
    }

    public var body: some View {
        let items = orderedCandidates
        let firstCandidate = items.first
        let totalRows = items.count + (showsGoogleDriveRow ? 1 : 0)

        VStack(alignment: .leading, spacing: 0) {
            VStack(alignment: .leading, spacing: 0) {
                // Single muted hint line (no title, no close button, no filter pills)
                HStack(spacing: PocketIonSpacing.s8) {
                    Text(
                        isCloudSession
                            ? language.t("Search conversations and rules", "搜索对话和规则")
                            : language.t("Search files, conversations, rules, plugins", "搜索文件、对话、规则、插件")
                    )
                    .font(.system(size: 15, weight: .regular))
                    .foregroundStyle(AntigravityTheme.inkMuted)
                    .lineLimit(1)
                    .truncationMode(.tail)

                    Spacer(minLength: PocketIonSpacing.s4)

                    if isSearchingHostFiles {
                        PocketIonRingSpinner(size: 13)
                    }
                }
                .padding(.horizontal, PocketIonSpacing.s20)
                .padding(.top, PocketIonSpacing.s16)
                .padding(.bottom, PocketIonSpacing.s10)
                .contentShape(Rectangle())
                .gesture(swipeDownDismissGesture)
                .accessibilityIdentifier("composer-mention-hint")

                if let notice = resolvedHostNotice {
                    HStack(spacing: PocketIonSpacing.s8) {
                        Circle()
                            .fill(PocketIonAccentSlot.amber.glyphColor)
                            .frame(width: 7, height: 7)
                            .accessibilityHidden(true)

                        Text(notice.message)
                            .font(.system(size: 13.5, weight: .regular))
                            .foregroundStyle(AntigravityTheme.inkReading)
                            .lineLimit(2)
                            .fixedSize(horizontal: false, vertical: true)

                        if notice.isRetryable,
                           let onRetryHostSearch,
                           !isSearchingHostFiles {
                            Spacer(minLength: PocketIonSpacing.s4)
                            Button(action: onRetryHostSearch) {
                                Text(language.t("Retry", "重试"))
                                    .font(.system(size: 13.5, weight: .semibold))
                                    .foregroundStyle(AntigravityTheme.inkReading)
                                    .padding(.horizontal, 4)
                                    .padding(.vertical, 2)
                                    .contentShape(Rectangle())
                            }
                            .buttonStyle(AntigravityTactileButtonStyle(pressedScale: 0.96, pressedOpacity: 0.78))
                            .accessibilityIdentifier("mention-host-retry-button")
                        }
                    }
                    .padding(.horizontal, 10)
                    .padding(.vertical, 8)
                    .frame(maxWidth: .infinity, alignment: .leading)
                    .background(
                        PocketIonAccentSlot.amber.glyphColor.opacity(colorScheme == .dark ? 0.14 : 0.10),
                        in: RoundedRectangle(cornerRadius: 12, style: .continuous)
                    )
                    .padding(.horizontal, 12)
                    .padding(.bottom, 4)
                    .gesture(swipeDownDismissGesture)
                    .accessibilityIdentifier(
                        notice.isUnsupported ? "mention-host-unsupported-banner" : "mention-host-error-banner"
                    )
                }
            }
            .onGeometryChange(for: CGFloat.self) { $0.size.height } action: { newHeight in
                if newHeight > 1, abs(measuredChromeHeight - newHeight) > 1 {
                    measuredChromeHeight = newHeight
                }
            }

            if items.isEmpty && !showsGoogleDriveRow {
                Text(
                    isSearchingHostFiles
                        ? language.t("Searching workspace files…", "正在搜索主机文件…")
                        : (isCloudSession
                            ? language.t("No matching conversations or rules", "未找到匹配的对话或规则")
                            : language.t("No matching files, conversations, rules, or plugins", "未找到匹配的文件、对话、规则或插件"))
                )
                .font(.system(size: 14, weight: .regular))
                .foregroundStyle(AntigravityTheme.inkMuted)
                .padding(.horizontal, PocketIonSpacing.s20)
                .padding(.bottom, PocketIonSpacing.s16)
                .contentShape(Rectangle())
                .gesture(swipeDownDismissGesture)
            } else {
                ScrollView(.vertical, showsIndicators: true) {
                    LazyVStack(alignment: .leading, spacing: PocketIonSpacing.s2) {
                        ForEach(items) { item in
                            candidateRow(item, isHighlighted: item.id == firstCandidate?.id)
                        }
                        if showsGoogleDriveRow, let onSelectGoogleDrive {
                            googleDriveRow(
                                isHighlighted: items.isEmpty,
                                action: onSelectGoogleDrive
                            )
                        }
                    }
                    .padding(.horizontal, PocketIonSpacing.s6)
                    .padding(.bottom, PocketIonSpacing.s8)
                    .onGeometryChange(for: CGFloat.self) { $0.size.height } action: { newHeight in
                        if newHeight > 1, abs(measuredContentHeight - newHeight) > 1 {
                            measuredContentHeight = newHeight
                        }
                    }
                }
                .frame(height: resolvedScrollHeight(rowCount: totalRows))
                .onScrollGeometryChange(for: Bool.self) { geometry in
                    geometry.contentOffset.y < -44
                } action: { _, pulledPastTop in
                    if pulledPastTop && !hasTriggeredOverscrollDismiss {
                        hasTriggeredOverscrollDismiss = true
                        onDismiss()
                    } else if !pulledPastTop && hasTriggeredOverscrollDismiss {
                        hasTriggeredOverscrollDismiss = false
                    }
                }
                .antigravitySoftVerticalScrollEdges()
            }
        }
        .antigravityLiquidGlassPopover(cornerRadius: PocketIonRadii.menu)
        .onChange(of: firstCandidate?.id, initial: true) { _, _ in
            onTopCandidateChanged?(firstCandidate)
        }
        .accessibilityElement(children: .contain)
        .accessibilityIdentifier("composer-mention-popup")
    }

    private func candidateRow(_ item: ContextCandidateItem, isHighlighted: Bool) -> some View {
        let isFileOrFolder = item.category == .files || item.category == .folder
        let isMono = isFileOrFolder

        return Button {
            AntigravityHaptics.selection()
            onSelectCandidate(item)
        } label: {
            HStack(spacing: PocketIonSpacing.s12) {
                leadingTile(for: item)

                VStack(alignment: .leading, spacing: 1) {
                    highlightedTitleText(item.title, isMono: isMono)
                        .lineLimit(1)
                        .truncationMode(.tail)

                    if !item.subtitle.isEmpty {
                        Text(item.subtitle)
                            .font(.system(size: 13, weight: .regular))
                            .foregroundStyle(AntigravityTheme.inkSecondary)
                            .lineLimit(1)
                            .truncationMode(.middle)
                    }
                }
                .frame(maxWidth: .infinity, alignment: .leading)

                Text(localizedKind(for: item))
                    .font(.system(size: 13, weight: .regular))
                    .foregroundStyle(AntigravityTheme.inkMuted)
                    .lineLimit(1)
                    .fixedSize()
            }
            .padding(.horizontal, PocketIonSpacing.s12)
            .padding(.vertical, 5)
            .frame(minHeight: 50, alignment: .leading)
            .background(
                RoundedRectangle(cornerRadius: 16, style: .continuous)
                    .fill(isHighlighted ? highlightedRowFill : Color.clear)
            )
            .contentShape(Rectangle())
        }
        .buttonStyle(AntigravityTactileButtonStyle(pressedScale: 0.985, pressedOpacity: 0.88))
        .accessibilityIdentifier("mention-row-\(item.id)")
    }

    @ViewBuilder
    private func leadingTile(for item: ContextCandidateItem) -> some View {
        let isFileOrFolder = item.category == .files || item.category == .folder
        ZStack {
            RoundedRectangle(cornerRadius: 9, style: .continuous)
                .fill(AntigravityTheme.surfaceWell)
            if isFileOrFolder {
                AntigravityFileIconView(
                    path: item.subtitle.isEmpty ? item.title : item.subtitle,
                    isDirectory: item.category == .folder,
                    size: 18,
                    style: .bare
                )
            } else {
                Image(systemName: nonFileSymbol(for: item))
                    .font(.system(size: 12, weight: .medium))
                    .foregroundStyle(nonFileGlyphColor(for: item))
            }
        }
        .frame(width: 30, height: 30)
        .accessibilityHidden(true)
    }

    /// Highlights the first case-insensitive match of `query` in semibold inside the title.
    private func highlightedTitleText(_ title: String, isMono: Bool) -> Text {
        let baseSize: CGFloat = isMono ? 15 : 16
        let baseFont: Font = isMono
            ? .system(size: baseSize, weight: .regular, design: .monospaced)
            : .system(size: baseSize, weight: .regular)
        let matchFont: Font = isMono
            ? .system(size: baseSize, weight: .semibold, design: .monospaced)
            : .system(size: baseSize, weight: .semibold)
        let idleFont: Font = isMono
            ? .system(size: baseSize, weight: .medium, design: .monospaced)
            : .system(size: baseSize, weight: .medium)

        let trimmedQuery = query.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmedQuery.isEmpty,
              let range = title.range(of: trimmedQuery, options: [.caseInsensitive, .diacriticInsensitive]) else {
            return Text(title)
                .font(idleFont)
                .foregroundStyle(AntigravityTheme.inkReading)
        }

        let prefix = String(title[..<range.lowerBound])
        let matched = String(title[range])
        let suffix = String(title[range.upperBound...])
        let prefixText = Text(prefix).font(baseFont).foregroundStyle(AntigravityTheme.inkSecondary)
        let matchedText = Text(matched).font(matchFont).foregroundStyle(AntigravityTheme.inkReading)
        let suffixText = Text(suffix).font(baseFont).foregroundStyle(AntigravityTheme.inkSecondary)
        return Text("\(prefixText)\(matchedText)\(suffixText)")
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
        case .mentions: return language.t("Conversation", "对话")
        case .rules: return language.t("Rule", "规则")
        case .plugins, .drive: return language.t("Plugin", "插件")
        case .actions: return language.t("Command", "命令")
        case .skills: return language.t("Skill", "技能")
        }
    }

    private func googleDriveRow(isHighlighted: Bool, action: @escaping () -> Void) -> some View {
        Button(action: action) {
            HStack(spacing: PocketIonSpacing.s12) {
                ZStack {
                    RoundedRectangle(cornerRadius: 9, style: .continuous)
                        .fill(AntigravityTheme.surfaceWell)
                    Image(systemName: "externaldrive.fill")
                        .font(.system(size: 12, weight: .medium))
                        .foregroundStyle(isGoogleDriveEnabled ? PocketIonAccentSlot.ionBlue.glyphColor : AntigravityTheme.inkSecondary)
                }
                .frame(width: 30, height: 30)
                .accessibilityHidden(true)

                VStack(alignment: .leading, spacing: 1) {
                    Text(language.t("Google Drive", "Google Drive"))
                        .font(.system(size: 16, weight: .medium))
                        .foregroundStyle(isGoogleDriveEnabled ? AntigravityTheme.inkReading : AntigravityTheme.inkSecondary)
                        .lineLimit(1)
                    Text(
                        isGoogleDriveEnabled
                            ? language.t("Search files with @drive: or paste Drive links", "使用 @drive: 搜索文件或粘贴 Drive 链接")
                            : language.t("Enable Google Drive plugin in Customizations", "在自定义中启用 Google Drive 插件")
                    )
                    .font(.system(size: 13, weight: .regular))
                    .foregroundStyle(AntigravityTheme.inkSecondary)
                    .lineLimit(1)
                    .truncationMode(.tail)
                }
                .frame(maxWidth: .infinity, alignment: .leading)

                Text(isGoogleDriveEnabled ? language.t("Plugin", "插件") : language.t("Set up", "去配置"))
                    .font(.system(size: 13, weight: isGoogleDriveEnabled ? .regular : .semibold))
                    .foregroundStyle(isGoogleDriveEnabled ? AntigravityTheme.inkMuted : PocketIonAccentSlot.ionBlue.textColor)
                    .lineLimit(1)
                    .fixedSize()
            }
            .padding(.horizontal, PocketIonSpacing.s12)
            .padding(.vertical, 5)
            .frame(minHeight: 50, alignment: .leading)
            .background(
                RoundedRectangle(cornerRadius: 16, style: .continuous)
                    .fill(isHighlighted ? highlightedRowFill : Color.clear)
            )
            .contentShape(Rectangle())
        }
        .buttonStyle(AntigravityTactileButtonStyle(pressedScale: 0.985, pressedOpacity: 0.88))
        .accessibilityIdentifier("mention-row-google-drive")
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

    private var searchTaskKey: String {
        "\(isCloudSession ? "cloud" : "local")|\(workspaceUri)|\(instanceUuidOverride ?? "")|\(mentionContext.query)|\(mentionSearchRetryNonce)"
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
            if !mentionContext.query.isEmpty {
                try? await Task.sleep(for: .milliseconds(180))
                guard !Task.isCancelled else { return }
            }
            let res = await store.searchWorkspaceFilesForMention(
                query: mentionContext.query,
                workspaceUri: workspaceUri,
                isCloudSession: isCloudSession,
                instanceUuidOverride: instanceUuidOverride
            )
            guard !Task.isCancelled else { return }
            mentionHostSearchResult = res
            isSearchingMentionHostFiles = false
        }
    }
}
