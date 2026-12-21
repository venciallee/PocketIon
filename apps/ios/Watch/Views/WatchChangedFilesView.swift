import SwiftUI
import AntigravityData

/// Screens `W05_CHANGED_FILES_COMPACT` (`150_Watch_改动文件_少.html`, <= 5 files AND zero risk items)
/// & `W06_CHANGED_FILES_GROUPED` (`151_Watch_改动文件_多.html`, > 5 files OR any risk item).
/// Never displays source code diffs on Apple Watch — strictly file status, Material Icon Theme file-type
/// hints on drill-down, concise summaries, and iPhone Handoff for full code review.
public struct WatchChangedFilesView: View {
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @Bindable public var store: WatchAppStore
    public let cascadeId: String
    public var onBack: () -> Void

    @State private var isWorthALookExpanded: Bool = false
    @State private var expandedCompactFileIds: Set<String> = []
    @State private var expandedGroupIds: Set<String> = []

    public init(store: WatchAppStore, cascadeId: String, onBack: @escaping () -> Void) {
        self.store = store
        self.cascadeId = cascadeId
        self.onBack = onBack
    }

    private var session: WatchSessionSnapshot? {
        store.session(for: cascadeId) ?? store.snapshot.sessions.first
    }

    private var changes: WatchChangesSnapshot {
        session?.changes ?? WatchVerificationFixtures.makeCompactChanges()
    }

    private var isReviewed: Bool {
        store.acceptedChangesCascadeIds.contains(cascadeId)
    }

    private var showsCompactReviewBar: Bool {
        changes.canAcceptAllOnWatch
    }

    private var headlineText: String {
        let unit = changes.totalFiles == 1 ? "file" : "files"
        return "\(changes.totalFiles) \(unit) changed"
    }

    public var body: some View {
        ZStack(alignment: .bottom) {
            ScrollView {
                VStack(alignment: .leading, spacing: WatchMetrics.contentStackGap) {
                    WatchTopChromeBar(topInset: WatchMetrics.topSafeInsetCompact) {
                        WatchGlassCircleButton(
                            systemName: "chevron.left",
                            accessibilityLabel: "Back",
                            accessibilityId: "watch.nav.back",
                            action: onBack
                        )
                    } trailing: {
                        WatchDiffStatsLabel(
                            additions: changes.totalAdditions,
                            deletions: changes.totalDeletions
                        )
                    }

                    VStack(alignment: .leading, spacing: WatchMetrics.contentStackGap) {
                        Text(headlineText)
                            .font(WatchTypography.screenTitle)
                            .foregroundStyle(WatchTheme.v2InkPrimary)
                            .lineLimit(1)
                            .minimumScaleFactor(0.9)
                            .accessibilityHint("Changes")
                            .accessibilityIdentifier("watch.changes.headline")

                        if changes.isGroupedMode || !changes.worthALookFiles.isEmpty {
                            groupedChangesCard
                        } else {
                            compactChangesCard
                            compactHandoffFooter
                        }
                    }
                    .padding(.horizontal, WatchMetrics.contentHorizontalInset)
                    .padding(.bottom, WatchMetrics.scrollBottomClearanceWithCTA)
                }
            }
            .contentMargins(.vertical, 0, for: .scrollContent)
            .watchBackdrop()

            bottomActionDock
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity)
        .ignoresSafeArea(.container, edges: [.top, .bottom])
        .navigationBarBackButtonHidden(true)
        .toolbar(.hidden, for: .automatic)
        .onAppear {
            store.advertiseHandoff(cascadeId: cascadeId, target: .changes)
        }
    }

    // MARK: - W05 Compact Mode (`150_Watch_改动文件_少.html`)

    private var compactChangesCard: some View {
        WatchPlatterCard(
            cornerRadius: WatchMetrics.contentCardCornerRadius,
            horizontalPadding: WatchMetrics.fileGroupHorizontalPadding,
            verticalPadding: WatchMetrics.fileGroupVerticalPadding
        ) {
            VStack(alignment: .leading, spacing: 0) {
                ForEach(changes.compactFiles) { file in
                    compactFileRow(file)
                }
            }
        }
    }

    private func compactFileRow(_ file: WatchChangedFileItem) -> some View {
        let isExpanded = expandedCompactFileIds.contains(file.id)
        return VStack(alignment: .leading, spacing: WatchSpacing.xs) {
            Button {
                WatchHaptics.click()
                let anim = isExpanded ? WatchMotion.collapseSpring : WatchMotion.expandSpring
                withAnimation(WatchMotion.adaptive(anim, reduceMotion: reduceMotion)) {
                    if isExpanded {
                        expandedCompactFileIds.remove(file.id)
                    } else {
                        expandedCompactFileIds.insert(file.id)
                    }
                }
            } label: {
                HStack(spacing: WatchMetrics.compactRowGap) {
                    WatchFileChangeBadge(status: file.statusLetter)

                    Text(file.displayName)
                        .font(WatchTypography.monoFileName)
                        .foregroundStyle(WatchTheme.v2InkPrimary)
                        .lineLimit(1)
                        .truncationMode(.middle)
                        .frame(maxWidth: .infinity, alignment: .leading)
                        .layoutPriority(1)

                    Text(compactDeltaLabel(for: file))
                        .font(WatchTypography.monoDelta)
                        .foregroundStyle(WatchTheme.v2InkSecondary)
                        .lineLimit(1)
                        .fixedSize(horizontal: true, vertical: false)
                }
                .frame(minHeight: WatchMetrics.compactFileRowMinHeight)
            }
            .buttonStyle(WatchTactileButtonStyle())

            if isExpanded {
                HStack(spacing: WatchSpacing.sm) {
                    WatchMaterialFileTypeBadge(path: file.filePath)

                    Text(file.summary)
                        .font(WatchTypography.metaCompact)
                        .foregroundStyle(WatchTheme.v2InkSecondary)
                        .lineLimit(2)
                        .fixedSize(horizontal: false, vertical: true)
                }
                .padding(.leading, WatchMetrics.fileLetterDiameter + WatchMetrics.compactRowGap)
                .padding(.bottom, WatchSpacing.xs)
                .transition(.opacity)
            }
        }
        .accessibilityElement(children: .combine)
        .accessibilityIdentifier("watch.changes.file.\(file.filePath)")
    }

    private func compactDeltaLabel(for file: WatchChangedFileItem) -> String {
        if file.additions > 0 && file.deletions > 0 {
            return "+\(file.additions)/\u{2212}\(file.deletions)"
        }
        if file.deletions > 0 {
            return "\u{2212}\(file.deletions)"
        }
        return "+\(file.additions)"
    }

    private var compactHandoffFooter: some View {
        HStack {
            Spacer(minLength: 0)
            WatchSecondaryTextAction(
                "Open on iPhone",
                systemName: "iphone",
                accessibilityId: "watch.changes.openOnPhone"
            ) {
                store.openOnPhone(cascadeId: cascadeId, target: .changes)
            }
            Spacer(minLength: 0)
        }
    }

    // MARK: - W06 Grouped Triage Mode (`151_Watch_改动文件_多.html`)

    private var groupedChangesCard: some View {
        WatchPlatterCard(
            cornerRadius: WatchMetrics.contentCardCornerRadius,
            horizontalPadding: WatchMetrics.fileGroupHorizontalPadding,
            verticalPadding: WatchMetrics.fileGroupVerticalPadding
        ) {
            VStack(alignment: .leading, spacing: 0) {
                if !changes.worthALookFiles.isEmpty {
                    worthALookSection
                }

                ForEach(changes.intentGroups) { group in
                    intentGroupSection(group)
                }
            }
        }
    }

    private var worthALookSection: some View {
        WatchCollapsibleSection(isExpanded: $isWorthALookExpanded) {
            HStack(spacing: WatchMetrics.glassPillSpacing) {
                Circle()
                    .fill(WatchTheme.slotAmber)
                    .frame(width: WatchMetrics.worthALookDotSize, height: WatchMetrics.worthALookDotSize)

                Text("Worth a look")
                    .font(WatchTypography.groupRowBold)
                    .foregroundStyle(WatchTheme.v2InkPrimary)
                    .lineLimit(1)
                    .frame(maxWidth: .infinity, alignment: .leading)

                Text("\(changes.worthALookFiles.count)")
                    .font(WatchTypography.groupCount)
                    .foregroundStyle(WatchTheme.v2InkSecondary)

                Image(systemName: "chevron.right")
                    .font(.system(size: WatchMetrics.trailingChevronSize, weight: .semibold))
                    .foregroundStyle(WatchTheme.v2InkSecondary)
                    .rotationEffect(.degrees(isWorthALookExpanded ? 90 : 0))
            }
            .frame(minHeight: WatchMetrics.compactFileRowMinHeight)
        } bodyContent: {
            VStack(alignment: .leading, spacing: WatchSpacing.sm) {
                ForEach(changes.worthALookFiles) { file in
                    worthALookExpandedRow(file)
                }
            }
            .padding(.bottom, WatchSpacing.xs)
        }
        // `.contain` keeps the header button and each `watch.changes.worthALook.<path>` row
        // reachable by VoiceOver and UI tests instead of folding them into the section id.
        .accessibilityElement(children: .contain)
        .accessibilityIdentifier("watch.changes.worthALookSection")
    }

    private func worthALookExpandedRow(_ file: WatchChangedFileItem) -> some View {
        HStack(alignment: .top, spacing: WatchSpacing.sm) {
            WatchMaterialFileTypeBadge(path: file.filePath)
                .padding(.top, WatchSpacing.xxs)

            VStack(alignment: .leading, spacing: WatchSpacing.xxs) {
                Text(file.displayName)
                    .font(WatchTypography.monoFileName)
                    .foregroundStyle(WatchTheme.v2InkPrimary)
                    .lineLimit(1)
                    .truncationMode(.middle)

                Text(file.summary)
                    .font(WatchTypography.monoDelta)
                    .foregroundStyle(WatchTheme.slotAmber)
                    .lineLimit(1)
                    .truncationMode(.tail)
            }
            .frame(maxWidth: .infinity, alignment: .leading)
        }
        .padding(.leading, WatchSpacing.sm)
        .accessibilityElement(children: .combine)
        .accessibilityIdentifier("watch.changes.worthALook.\(file.filePath)")
    }

    private func intentGroupSection(_ group: WatchFileIntentGroup) -> some View {
        let isExpandedBinding = Binding<Bool>(
            get: { expandedGroupIds.contains(group.id) },
            set: { expanded in
                if expanded {
                    expandedGroupIds.insert(group.id)
                } else {
                    expandedGroupIds.remove(group.id)
                }
            }
        )
        let isExpanded = expandedGroupIds.contains(group.id)

        return WatchCollapsibleSection(isExpanded: isExpandedBinding) {
            HStack(spacing: WatchMetrics.compactRowGap) {
                Text(group.title)
                    .font(WatchTypography.groupRow)
                    .foregroundStyle(WatchTheme.v2InkPrimary)
                    .lineLimit(1)
                    .truncationMode(.tail)
                    .frame(maxWidth: .infinity, alignment: .leading)

                Text("\(group.count)")
                    .font(WatchTypography.groupCount)
                    .foregroundStyle(WatchTheme.v2InkSecondary)

                Image(systemName: "chevron.right")
                    .font(.system(size: WatchMetrics.trailingChevronSize, weight: .semibold))
                    .foregroundStyle(WatchTheme.v2InkSecondary)
                    .rotationEffect(.degrees(isExpanded ? 90 : 0))
            }
            .frame(minHeight: WatchMetrics.compactFileRowMinHeight)
        } bodyContent: {
            VStack(alignment: .leading, spacing: WatchSpacing.xs) {
                if !group.subtitle.isEmpty {
                    Text(group.subtitle)
                        .font(WatchTypography.monoDelta)
                        .foregroundStyle(WatchTheme.v2InkMuted)
                        .lineLimit(1)
                }
                ForEach(group.filePaths.prefix(5), id: \.self) { path in
                    HStack(spacing: WatchSpacing.sm) {
                        WatchMaterialFileTypeBadge(path: path)
                        Text(path)
                            .font(WatchTypography.monoDelta)
                            .foregroundStyle(WatchTheme.v2InkSecondary)
                            .lineLimit(1)
                            .truncationMode(.head)
                    }
                }
                if group.filePaths.count > 5 {
                    Text("+\(group.filePaths.count - 5) more on iPhone")
                        .font(WatchTypography.monoDelta)
                        .foregroundStyle(WatchTheme.slotIonBlue)
                }
            }
            .padding(.leading, WatchSpacing.sm)
            .padding(.bottom, WatchSpacing.xs)
        }
        .accessibilityIdentifier("watch.changes.group.\(group.id)")
    }

    // MARK: - Bottom Action Dock (`150` / `151`)

    private var bottomActionDock: some View {
        let link = store.linkState(for: session)
        return WatchBottomActionDock {
            if showsCompactReviewBar {
                if link.isBlockedForApproval {
                    WatchLockedApprovalDock(
                        linkState: link,
                        buttonTitle: "Mark reviewed",
                        accessibilityId: "watch.changes.acceptAll"
                    )
                } else {
                    // Honest label: Watch compact action flips local reviewed state (no AcknowledgeCascadeCodeEdit RPC).
                    WatchPrimaryCTAButton(
                        isReviewed ? "Reviewed" : "Mark reviewed",
                        isConfirmed: isReviewed,
                        enableDoubleTap: !isReviewed,
                        accessibilityId: "watch.changes.acceptAll"
                    ) {
                        store.acceptAllChanges(for: cascadeId)
                    }
                }
            } else {
                WatchPrimaryCTAButton(
                    "Review on iPhone",
                    systemName: "iphone",
                    enableDoubleTap: true,
                    accessibilityId: "watch.changes.handoffIPhone"
                ) {
                    store.openOnPhone(cascadeId: cascadeId, target: .changes)
                }
            }
        }
    }
}

// MARK: - Compact Material Icon Theme File-Type Badge (`004_v2_文件类型图标_Material_Icon_Theme_MIT.html`)

/// Lightweight watchOS file-type badge resolved through `AntigravityData.FileTypeIconResolver`
/// and mapped cleanly onto the closed 7-slot `WatchIconTone` palette for expanded changed-file inspection.
private struct WatchMaterialFileTypeBadge: View {
    let kind: FileTypeIconKind
    let isGoModule: Bool

    init(path: String) {
        self.kind = FileTypeIconResolver.resolve(path)
        let basename = (path as NSString).lastPathComponent.lowercased()
        self.isGoModule = (basename == "go.mod" || basename == "go.sum")
    }

    private var tone: WatchIconTone {
        if isGoModule {
            return .coral
        }
        switch kind {
        case .go, .typescript, .tsx, .jsx, .python, .docker, .markdown, .css, .sql:
            return .ionBlue
        case .swift, .rust, .shell, .yaml, .html, .git, .diff:
            return .coral
        case .kotlin, .protobuf, .graphql, .lua:
            return .violet
        case .json, .javascript, .env, .lockfile, .license:
            return .amber
        case .vue, .toml, .csv, .archive:
            return .emerald
        case .c, .cpp, .csharp, .java, .ruby, .php, .dart:
            return .cyan
        default:
            return .neutral
        }
    }

    private var shortGlyphLabel: String? {
        guard let label = kind.badgeLabel, !label.isEmpty else { return nil }
        return String(label.prefix(2))
    }

    private var fallbackSymbol: String {
        switch kind {
        case .docker: return "shippingbox.fill"
        case .git: return "arrow.triangle.branch"
        case .env: return "key.fill"
        case .lockfile: return "lock.fill"
        case .config: return "gearshape.fill"
        case .folder: return "folder.fill"
        default: return "doc.text.fill"
        }
    }

    var body: some View {
        ZStack {
            Capsule()
                .fill(tone.pillFillColor)
                .overlay(
                    Capsule()
                        .strokeBorder(tone.badgeBorderColor, lineWidth: 0.75)
                )

            if let label = shortGlyphLabel {
                Text(label)
                    .font(WatchTypography.fileLetter)
                    .foregroundStyle(tone.glyphColor)
                    .lineLimit(1)
                    .minimumScaleFactor(0.75)
            } else {
                Image(systemName: fallbackSymbol)
                    .font(.system(size: 9, weight: .semibold))
                    .foregroundStyle(tone.glyphColor)
            }
        }
        .frame(width: WatchMetrics.fileLetterDiameter, height: WatchMetrics.fileLetterDiameter - 2)
        .accessibilityHidden(true)
    }
}
