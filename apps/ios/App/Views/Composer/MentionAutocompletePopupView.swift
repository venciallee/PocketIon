import SwiftUI
import AntigravityData

/// Floating, categorized `@` Mention Context autocomplete card aligned with Antigravity Web
/// and `SlashCommandAutocompletePopupView`.
///
/// Key layout invariants:
/// - Hosted in a parent `ZStack(alignment: .bottom)` above the docked composer card (including the
///   Home project/branch header row) so typing `@` never expands the composer container or pushes
///   project/branch controls upward.
/// - Treats `maxHeight` as the total popup card height budget (chrome + scrollable list) and computes
///   explicit bounded scroll height (`min(contentHeight, availableScrollHeight)`) so the popup stays
///   below the top navigation bar even when the software keyboard is open.
public struct MentionAutocompletePopupView: View {
    public var query: String
    public var candidates: [ContextCandidateItem]
    public var isCloudSession: Bool
    public var isSearchingHostFiles: Bool
    public var hostSearchUnsupportedMessage: String?
    public var hostSearchErrorMessage: String?
    public var activeBrowseFilter: MentionBrowseCategory?
    public var language: AppLanguage
    public var maxHeight: CGFloat
    public var isGoogleDriveEnabled: Bool
    public var onSelectBrowseFilter: (MentionBrowseCategory?) -> Void
    public var onSelectCandidate: (ContextCandidateItem) -> Void
    public var onSelectGoogleDrive: (() -> Void)?
    public var onRetryHostSearch: (() -> Void)?
    public var onDismiss: () -> Void

    @Environment(\.colorScheme) private var colorScheme
    @State private var measuredChromeHeight: CGFloat = 0
    @State private var measuredContentHeight: CGFloat = 0

    public init(
        query: String,
        candidates: [ContextCandidateItem],
        isCloudSession: Bool,
        isSearchingHostFiles: Bool,
        hostSearchUnsupportedMessage: String?,
        hostSearchErrorMessage: String? = nil,
        activeBrowseFilter: MentionBrowseCategory?,
        language: AppLanguage,
        maxHeight: CGFloat = 300,
        isGoogleDriveEnabled: Bool = false,
        onSelectBrowseFilter: @escaping (MentionBrowseCategory?) -> Void,
        onSelectCandidate: @escaping (ContextCandidateItem) -> Void,
        onSelectGoogleDrive: (() -> Void)? = nil,
        onRetryHostSearch: (() -> Void)? = nil,
        onDismiss: @escaping () -> Void
    ) {
        self.query = query
        self.candidates = candidates
        self.isCloudSession = isCloudSession
        self.isSearchingHostFiles = isSearchingHostFiles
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
        self.onDismiss = onDismiss
    }

    private var browseCategories: [MentionBrowseCategory] {
        MentionAutocompleteEngine.browseCategories(isCloudSession: isCloudSession)
    }

    private var recentFiles: [ContextCandidateItem] {
        candidates.filter { $0.isRecent && ($0.category == .files || $0.category == .folder) }
    }

    private var otherFiles: [ContextCandidateItem] {
        candidates.filter { !$0.isRecent && ($0.category == .files || $0.category == .folder) }
    }

    private var rules: [ContextCandidateItem] {
        candidates.filter { $0.category == .rules }
    }

    private var conversations: [ContextCandidateItem] {
        candidates.filter { $0.category == .mentions }
    }

    private var plugins: [ContextCandidateItem] {
        candidates.filter { $0.category == .plugins }
    }

    private var resolvedHostNoticeBanner: (message: String, accessibilityId: String)? {
        guard !isCloudSession else { return nil }
        if let unsupported = hostSearchUnsupportedMessage, !unsupported.isEmpty {
            return (unsupported, "mention-host-unsupported-banner")
        }
        if let err = hostSearchErrorMessage, !err.isEmpty {
            return (err, "mention-host-error-banner")
        }
        return nil
    }

    private var showsHostSearchUnsupportedBanner: Bool {
        resolvedHostNoticeBanner != nil
    }

    private var estimatedChromeHeight: CGFloat {
        var total: CGFloat = 45 // header bar + divider
        if query.isEmpty {
            total += 34 // browse category filter pills
        }
        if showsHostSearchUnsupportedBanner {
            total += 44 // unsupported notice banner
        }
        return total
    }

    private var showsGoogleDriveRow: Bool {
        guard !isCloudSession, isGoogleDriveEnabled, onSelectGoogleDrive != nil else { return false }
        let q = query.trimmingCharacters(in: .whitespacesAndNewlines).lowercased()
        if !q.isEmpty {
            return "drive".hasPrefix(q) || "gdrive".hasPrefix(q) || "google drive".contains(q)
        }
        return activeBrowseFilter == nil || activeBrowseFilter == .plugins
    }

    private var estimatedContentHeight: CGFloat {
        let nonEmptySections = [
            !recentFiles.isEmpty,
            !otherFiles.isEmpty,
            !rules.isEmpty,
            !conversations.isEmpty,
            !plugins.isEmpty,
            showsGoogleDriveRow
        ].filter { $0 }.count
        let totalRows = recentFiles.count + otherFiles.count + rules.count + conversations.count + plugins.count + (showsGoogleDriveRow ? 1 : 0)
        let total = 12 + CGFloat(nonEmptySections) * 24 + CGFloat(totalRows) * 52
        return max(60, total)
    }

    private var firstCandidateId: String? {
        recentFiles.first?.id
            ?? otherFiles.first?.id
            ?? rules.first?.id
            ?? conversations.first?.id
            ?? plugins.first?.id
    }

    private var highlightedRowFill: Color {
        colorScheme == .dark
            ? Color.white.opacity(0.08)
            : Color.black.opacity(0.05)
    }

    private var resolvedScrollHeight: CGFloat {
        let chromeHeight = measuredChromeHeight > 1 ? measuredChromeHeight : estimatedChromeHeight
        let availableScroll = max(60, maxHeight - chromeHeight)
        let desired = measuredContentHeight > 1 ? measuredContentHeight : estimatedContentHeight
        return min(desired, availableScroll)
    }

    public var body: some View {
        VStack(alignment: .leading, spacing: 0) {
            VStack(alignment: .leading, spacing: 0) {
                // Compact header matching Board 042 ("Files matching “...”" when filtering)
                HStack(spacing: PocketIonSpacing.s8) {
                    if !query.isEmpty {
                        Text(
                            language.t(
                                "Files matching “\(query)”",
                                "匹配 “\(query)” 的文件"
                            )
                        )
                        .pocketIonFont(.caption1, maxPointSize: 14)
                        .fontWeight(.semibold)
                        .foregroundStyle(AntigravityTheme.inkSecondary)
                        .lineLimit(1)
                    } else {
                        Text(
                            isCloudSession
                                ? language.t("Mention (Cloud)", "引用上下文（云端）")
                                : language.t("Mention Context", "引用上下文")
                        )
                        .pocketIonFont(.caption1, maxPointSize: 14)
                        .fontWeight(.semibold)
                        .foregroundStyle(AntigravityTheme.inkSecondary)
                        .lineLimit(1)
                    }

                    if isSearchingHostFiles {
                        PocketIonRingSpinner(size: 13)
                    }

                    Spacer(minLength: PocketIonSpacing.s4)

                    Button(action: onDismiss) {
                        Image(systemName: "xmark")
                            .font(.system(size: 11, weight: .semibold))
                            .foregroundStyle(AntigravityTheme.inkSecondary)
                            .frame(width: 24, height: 24)
                            .contentShape(Circle())
                    }
                    .buttonStyle(.plain)
                    .accessibilityLabel(language.t("Dismiss mention menu", "关闭引用菜单"))
                    .accessibilityIdentifier("composer-mention-dismiss")
                }
                .padding(.horizontal, PocketIonSpacing.s14)
                .padding(.top, PocketIonSpacing.s10)
                .padding(.bottom, query.isEmpty ? PocketIonSpacing.s8 : PocketIonSpacing.s4)

                // Browse filter pills on bare `@` using v2 PocketIonFilterPill (`32pt`)
                if query.isEmpty {
                    ScrollView(.horizontal, showsIndicators: false) {
                        HStack(spacing: PocketIonSpacing.s6) {
                            PocketIonFilterPill(
                                language.t("All", "全部"),
                                isSelected: activeBrowseFilter == nil,
                                accessibilityIdentifier: "mention-filter-all"
                            ) {
                                onSelectBrowseFilter(nil)
                            }
                            ForEach(browseCategories) { cat in
                                PocketIonFilterPill(
                                    cat.localizedTitle(for: language),
                                    isSelected: activeBrowseFilter == cat,
                                    accessibilityIdentifier: "mention-filter-\(cat.rawValue.lowercased())"
                                ) {
                                    onSelectBrowseFilter(activeBrowseFilter == cat ? nil : cat)
                                }
                            }
                        }
                        .padding(.horizontal, PocketIonSpacing.s12)
                        .padding(.bottom, PocketIonSpacing.s8)
                    }
                }

                if let notice = resolvedHostNoticeBanner {
                    HStack(spacing: PocketIonSpacing.s8) {
                        Image(systemName: "info.circle.fill")
                            .font(.system(size: 12, weight: .semibold))
                            .foregroundStyle(PocketIonAccentSlot.amber.glyphColor)
                        Text(notice.message)
                            .pocketIonFont(.caption1, maxPointSize: 14)
                            .foregroundStyle(AntigravityTheme.inkReading)
                            .lineLimit(2)
                        if notice.accessibilityId == "mention-host-error-banner",
                           let onRetryHostSearch,
                           !isSearchingHostFiles {
                            Spacer(minLength: PocketIonSpacing.s4)
                            Button(action: onRetryHostSearch) {
                                Text(language.t("Retry", "重试"))
                                    .pocketIonFont(.caption1, maxPointSize: 13)
                                    .fontWeight(.semibold)
                                    .foregroundStyle(PocketIonAccentSlot.ionBlue.textColor)
                                    .padding(.horizontal, PocketIonSpacing.s10)
                                    .padding(.vertical, PocketIonSpacing.s4)
                                    .background(
                                        PocketIonAccentSlot.ionBlue.softCarrierFill,
                                        in: Capsule()
                                    )
                            }
                            .buttonStyle(AntigravityTactileButtonStyle(pressedScale: 0.96, pressedOpacity: 0.85))
                            .accessibilityIdentifier("mention-host-retry-button")
                        }
                    }
                    .padding(.horizontal, PocketIonSpacing.s10)
                    .padding(.vertical, PocketIonSpacing.s6)
                    .frame(maxWidth: .infinity, alignment: .leading)
                    .background(
                        PocketIonAccentSlot.amber.softCarrierFill,
                        in: RoundedRectangle(cornerRadius: 12, style: .continuous)
                    )
                    .padding(.horizontal, PocketIonSpacing.s10)
                    .padding(.bottom, PocketIonSpacing.s6)
                    .accessibilityIdentifier(notice.accessibilityId)
                }

                if query.isEmpty {
                    PocketIonInsetDivider(leadingInset: PocketIonSpacing.s12, trailingInset: PocketIonSpacing.s12)
                }
            }
            .onGeometryChange(for: CGFloat.self) { $0.size.height } action: { newHeight in
                if newHeight > 1, abs(measuredChromeHeight - newHeight) > 1 {
                    measuredChromeHeight = newHeight
                }
            }

            if candidates.isEmpty && !showsGoogleDriveRow {
                Text(
                    isSearchingHostFiles
                        ? language.t("Searching workspace files…", "正在搜索主机文件…")
                        : (isCloudSession
                            ? language.t("No matching rules or conversations. Cloud sessions support Rules and Conversations only.", "未找到匹配的规则或对话。云端对话仅支持引用规则与对话。")
                            : language.t("No matching files, rules, conversations, or plugins.", "未找到匹配的文件、规则、对话或插件。"))
                )
                .pocketIonFont(.footnote, maxPointSize: 15)
                .foregroundStyle(AntigravityTheme.inkMuted)
                .padding(.horizontal, PocketIonSpacing.s14)
                .padding(.vertical, PocketIonSpacing.s14)
            } else {
                ScrollView(.vertical, showsIndicators: true) {
                    VStack(alignment: .leading, spacing: PocketIonSpacing.s2) {
                        if !recentFiles.isEmpty {
                            if query.isEmpty {
                                sectionHeader(language.t("Recently opened", "最近打开"))
                            }
                            ForEach(recentFiles) { item in
                                candidateRow(item, isHighlighted: item.id == firstCandidateId)
                            }
                        }
                        if !otherFiles.isEmpty {
                            if query.isEmpty {
                                sectionHeader(language.t("Files", "文件"))
                            }
                            ForEach(otherFiles) { item in
                                candidateRow(item, isHighlighted: item.id == firstCandidateId)
                            }
                        }
                        if !rules.isEmpty {
                            sectionHeader(language.t("Rules", "规则"))
                            ForEach(rules) { item in
                                candidateRow(item, isHighlighted: item.id == firstCandidateId)
                            }
                        }
                        if !conversations.isEmpty {
                            sectionHeader(language.t("Conversations", "对话"))
                            ForEach(conversations) { item in
                                candidateRow(item, isHighlighted: item.id == firstCandidateId)
                            }
                        }
                        if !plugins.isEmpty {
                            sectionHeader(language.t("Plugins", "插件"))
                            ForEach(plugins) { item in
                                candidateRow(item, isHighlighted: item.id == firstCandidateId)
                            }
                        }
                        if showsGoogleDriveRow, let onSelectGoogleDrive {
                            sectionHeader(language.t("Integrations", "扩展集成"))
                            googleDriveRow(action: onSelectGoogleDrive)
                        }
                    }
                    .padding(PocketIonSpacing.s6)
                    .onGeometryChange(for: CGFloat.self) { $0.size.height } action: { newHeight in
                        if newHeight > 1, abs(measuredContentHeight - newHeight) > 1 {
                            measuredContentHeight = newHeight
                        }
                    }
                }
                .frame(height: resolvedScrollHeight)
                .antigravitySoftVerticalScrollEdges()
            }
        }
        .antigravityLiquidGlassPopover(cornerRadius: PocketIonRadii.menu)
        .accessibilityElement(children: .contain)
        .accessibilityIdentifier("composer-mention-popup")
    }

    private func sectionHeader(_ title: String) -> some View {
        Text(title)
            .pocketIonFont(.caption1, maxPointSize: 13)
            .fontWeight(.semibold)
            .foregroundStyle(AntigravityTheme.inkSecondary)
            .padding(.horizontal, PocketIonSpacing.s10)
            .padding(.top, PocketIonSpacing.s6)
            .padding(.bottom, PocketIonSpacing.s2)
    }

    private func candidateRow(_ item: ContextCandidateItem, isHighlighted: Bool) -> some View {
        let isFileOrFolder = item.category == .files || item.category == .folder
        let isMono = isFileOrFolder || item.category == .rules

        return Button {
            AntigravityHaptics.selection()
            onSelectCandidate(item)
        } label: {
            HStack(spacing: PocketIonSpacing.s12) {
                if isFileOrFolder {
                    PocketIonFileIconCapsule(
                        path: item.subtitle.isEmpty ? item.title : item.subtitle,
                        isDirectory: item.category == .folder
                    )
                } else {
                    AntigravityIconBadge(
                        systemName: nonFileSymbol(for: item),
                        slot: nonFileSlot(for: item)
                    )
                }

                VStack(alignment: .leading, spacing: PocketIonSpacing.s2) {
                    highlightedTitleText(item.title, isMono: isMono)
                        .lineLimit(1)
                        .truncationMode(.tail)

                    if !item.subtitle.isEmpty {
                        Text(item.subtitle)
                            .pocketIonFont(.caption1, maxPointSize: 14)
                            .foregroundStyle(AntigravityTheme.inkSecondary)
                            .lineLimit(1)
                            .truncationMode(.middle)
                    }
                }

                Spacer(minLength: PocketIonSpacing.s4)

                if item.category == .folder {
                    Image(systemName: "chevron.right")
                        .font(.system(size: 11, weight: .semibold))
                        .foregroundStyle(AntigravityTheme.inkMuted)
                        .flipsForRightToLeftLayoutDirection(true)
                        .accessibilityHidden(true)
                }
            }
            .padding(.horizontal, PocketIonSpacing.s10)
            .padding(.vertical, PocketIonSpacing.s6)
            .frame(minHeight: 48, alignment: .leading)
            .background(
                RoundedRectangle(cornerRadius: 16, style: .continuous)
                    .fill(isHighlighted ? highlightedRowFill : Color.clear)
            )
            .contentShape(Rectangle())
        }
        .buttonStyle(AntigravityTactileButtonStyle(pressedScale: 0.985, pressedOpacity: 0.88))
        .accessibilityIdentifier("mention-row-\(item.id)")
    }

    /// Highlights the first case-insensitive match of `query` in bold inside the filename (Board 042).
    private func highlightedTitleText(_ title: String, isMono: Bool) -> Text {
        let baseFont: Font = isMono
            ? .system(size: 14, weight: .regular, design: .monospaced)
            : .system(size: 14.5, weight: .regular)
        let matchFont: Font = isMono
            ? .system(size: 14, weight: .bold, design: .monospaced)
            : .system(size: 14.5, weight: .bold)

        let trimmedQuery = query.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmedQuery.isEmpty,
              let range = title.range(of: trimmedQuery, options: [.caseInsensitive, .diacriticInsensitive]) else {
            return Text(title)
                .font(isMono ? .system(size: 14, weight: .semibold, design: .monospaced) : .system(size: 14.5, weight: .semibold))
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
        case .rules: return "list.bullet.rectangle.fill"
        case .plugins: return "puzzlepiece.extension.fill"
        case .mentions: return "bubble.left.fill"
        case .actions: return "bolt.fill"
        case .skills: return "sparkles"
        case .drive: return "externaldrive.fill"
        case .folder: return "folder.fill"
        case .files: return "doc.text.fill"
        }
    }

    private func nonFileSlot(for item: ContextCandidateItem) -> PocketIonAccentSlot {
        switch item.category {
        case .rules: return .amber
        case .plugins: return .violet
        case .mentions: return .ionBlue
        case .actions: return .cyan
        case .skills: return .violet
        case .drive: return .emerald
        case .folder, .files: return .neutral
        }
    }

    private func googleDriveRow(action: @escaping () -> Void) -> some View {
        Button(action: action) {
            HStack(spacing: PocketIonSpacing.s12) {
                AntigravityIconBadge(
                    systemName: "externaldrive.fill",
                    slot: isGoogleDriveEnabled ? .emerald : .neutral
                )

                VStack(alignment: .leading, spacing: PocketIonSpacing.s2) {
                    Text(language.t("Google Drive", "Google Drive"))
                        .pocketIonFont(.subheadSemibold, maxPointSize: 16)
                        .foregroundStyle(isGoogleDriveEnabled ? AntigravityTheme.inkReading : AntigravityTheme.inkSecondary)
                        .lineLimit(1)
                    Text(
                        isGoogleDriveEnabled
                            ? language.t("Search files with @drive: or paste Drive links", "使用 @drive: 搜索文件或直接粘贴 Drive 链接")
                            : language.t("Install or enable the Google Drive plugin in Customizations to search with @drive:", "在自定义中安装并启用 Google Drive 插件后即可使用 @drive:")
                    )
                    .pocketIonFont(.caption1, maxPointSize: 14)
                    .foregroundStyle(AntigravityTheme.inkSecondary)
                    .lineLimit(2)
                }

                Spacer(minLength: PocketIonSpacing.s4)

                if !isGoogleDriveEnabled {
                    Text(language.t("Set up", "去配置"))
                        .pocketIonFont(.caption1, maxPointSize: 14)
                        .fontWeight(.semibold)
                        .foregroundStyle(PocketIonAccentSlot.ionBlue.textColor)
                }
            }
            .padding(.horizontal, PocketIonSpacing.s10)
            .padding(.vertical, PocketIonSpacing.s6)
            .frame(minHeight: 48, alignment: .leading)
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
    public var language: AppLanguage
    public var maxHeight: CGFloat
    public var onSelectCandidate: (ContextCandidateItem) -> Void
    public var onSelectGoogleDrive: (() -> Void)?
    public var onDismiss: () -> Void

    @State private var mentionBrowseFilter: MentionBrowseCategory? = nil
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
        language: AppLanguage,
        maxHeight: CGFloat = 300,
        onSelectCandidate: @escaping (ContextCandidateItem) -> Void,
        onSelectGoogleDrive: (() -> Void)? = nil,
        onDismiss: @escaping () -> Void
    ) {
        self.store = store
        self.mentionContext = mentionContext
        self.isCloudSession = isCloudSession
        self.workspaceUri = workspaceUri
        self.instanceUuidOverride = instanceUuidOverride
        self.activeCascadeIdOverride = activeCascadeIdOverride
        self.language = language
        self.maxHeight = maxHeight
        self.onSelectCandidate = onSelectCandidate
        self.onSelectGoogleDrive = onSelectGoogleDrive
        self.onDismiss = onDismiss
    }

    private var searchTaskKey: String {
        "\(isCloudSession ? "cloud" : "local")|\(workspaceUri)|\(instanceUuidOverride ?? "")|\(mentionContext.query)|\(mentionSearchRetryNonce)"
    }

    public var body: some View {
        let matches = store.filteredMentionCandidates(
            for: mentionContext.query,
            isCloudSession: isCloudSession,
            workspaceUri: workspaceUri,
            hostSearchFiles: mentionHostSearchResult.files,
            browseFilter: mentionContext.isBareTrigger ? mentionBrowseFilter : nil,
            activeCascadeId: activeCascadeIdOverride
        )
        let driveEnabled = MentionAutocompleteEngine.hasGoogleDrivePluginEnabled(in: store.customizations.plugins)
        MentionAutocompletePopupView(
            query: mentionContext.query,
            candidates: matches,
            isCloudSession: isCloudSession,
            isSearchingHostFiles: isSearchingMentionHostFiles,
            hostSearchUnsupportedMessage: mentionHostSearchResult.unsupportedMessage,
            hostSearchErrorMessage: mentionHostSearchResult.errorMessage,
            activeBrowseFilter: mentionBrowseFilter,
            language: language,
            maxHeight: maxHeight,
            isGoogleDriveEnabled: driveEnabled,
            onSelectBrowseFilter: { mentionBrowseFilter = $0 },
            onSelectCandidate: onSelectCandidate,
            onSelectGoogleDrive: onSelectGoogleDrive,
            onRetryHostSearch: { mentionSearchRetryNonce += 1 },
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
