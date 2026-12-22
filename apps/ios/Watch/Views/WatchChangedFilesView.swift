import SwiftUI
import AntigravityData

/// Screens `W05_CHANGED_FILES_COMPACT` (<= 5 files AND zero risk items)
/// & `W06_CHANGED_FILES_GROUPED` (> 5 files OR any risk item) built on `WatchFrame`, `WatchCard`, `WatchButton`, and `WatchMark`.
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
        store.session(for: cascadeId)
    }

    public var body: some View {
        if let changes = session?.changes {
            WatchChangedFilesContentView(
                store: store,
                cascadeId: cascadeId,
                session: session,
                changes: changes,
                onBack: onBack,
                isWorthALookExpanded: $isWorthALookExpanded,
                expandedCompactFileIds: $expandedCompactFileIds,
                expandedGroupIds: $expandedGroupIds
            )
        } else {
            emptyChangesView
        }
    }

    private var emptyChangesView: some View {
        WatchFrame(
            title: "Changes",
            hasBottomDock: false,
            leftControl: {
                WatchGlassCircleButton(
                    systemName: "chevron.left",
                    accessibilityLabel: "Back",
                    accessibilityId: "watch.nav.back",
                    action: onBack
                )
            },
            bodyContent: {
                WatchWords(spacing: WatchMetrics.sibling) {
                    WatchMark.tile("doc.badge.ellipsis", tone: .neutral)
                    Text("No changed files")
                        .watchFont(.read, weight: .semibold)
                        .foregroundStyle(WatchTheme.ink)
                    Text("Changed files will appear here after the agent edits your workspace.")
                        .watchFont(.glance)
                        .foregroundStyle(WatchTheme.soft)
                        .fixedSize(horizontal: false, vertical: true)
                    WatchQuietLink(
                        "Open on iPhone",
                        systemName: "iphone",
                        accessibilityId: "watch.changes.openOnPhone"
                    ) {
                        store.openOnPhone(cascadeId: cascadeId, target: .changes)
                    }
                    .padding(.top, WatchMetrics.pair)
                }
                .accessibilityIdentifier("watch.changes.empty")
            },
            bottomDock: { EmptyView() }
        )
    }
}

private struct WatchChangedFilesContentView: View {
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @Bindable var store: WatchAppStore
    let cascadeId: String
    let session: WatchSessionSnapshot?
    let changes: WatchChangesSnapshot
    var onBack: () -> Void
    @Binding var isWorthALookExpanded: Bool
    @Binding var expandedCompactFileIds: Set<String>
    @Binding var expandedGroupIds: Set<String>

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

    var body: some View {
        let link = store.linkState(for: session)

        WatchFrame(
            title: "Changes",
            hasBottomDock: true,
            leftControl: {
                WatchGlassCircleButton(
                    systemName: "chevron.left",
                    accessibilityLabel: "Back",
                    accessibilityId: "watch.nav.back",
                    action: onBack
                )
            },
            rightControl: {
                WatchDiffStatsLabel(
                    additions: changes.totalAdditions,
                    deletions: changes.totalDeletions
                )
            },
            bodyContent: {
                VStack(alignment: .leading, spacing: WatchMetrics.sibling) {
                    Text(headlineText)
                        .watchFont(.read, weight: .semibold)
                        .foregroundStyle(WatchTheme.ink)
                        .lineLimit(1)
                        .minimumScaleFactor(0.9)
                        .padding(.horizontal, WatchMetrics.wordEdge)
                        .accessibilityHint("Changes")
                        .accessibilityIdentifier("watch.changes.headline")

                    VStack(alignment: .leading, spacing: WatchMetrics.sibling) {
                        if changes.isGroupedMode || !changes.worthALookFiles.isEmpty {
                            groupedChangesCard
                        } else {
                            compactChangesCard
                            compactHandoffFooter
                        }
                    }
                    .padding(.horizontal, WatchMetrics.shapeEdge)
                }
            },
            bottomDock: {
                if showsCompactReviewBar {
                    if link.isBlockedForApproval {
                        WatchLockedApprovalDock(
                            linkState: link,
                            buttonTitle: "Mark reviewed",
                            accessibilityId: "watch.changes.acceptAll"
                        )
                    } else {
                        WatchButton(
                            isReviewed ? "Reviewed" : "Mark reviewed",
                            isConfirmed: isReviewed,
                            enableDoubleTap: !isReviewed,
                            accessibilityId: "watch.changes.acceptAll"
                        ) {
                            store.acceptAllChanges(for: cascadeId)
                        }
                    }
                } else {
                    WatchButton(
                        "Review on iPhone",
                        systemName: "iphone",
                        enableDoubleTap: true,
                        accessibilityId: "watch.changes.handoffIPhone"
                    ) {
                        store.openOnPhone(cascadeId: cascadeId, target: .changes)
                    }
                }
            }
        )
        .onAppear {
            store.advertiseHandoff(cascadeId: cascadeId, target: .changes)
        }
    }

    // MARK: - W05 Compact Mode

    private var compactChangesCard: some View {
        WatchCard(
            horizontalPadding: WatchMetrics.shapeEdge,
            verticalPadding: WatchMetrics.pair
        ) {
            VStack(alignment: .leading, spacing: WatchMetrics.pair) {
                ForEach(changes.compactFiles) { file in
                    compactFileRow(file)
                }
            }
        }
    }

    private func compactFileRow(_ file: WatchChangedFileItem) -> some View {
        let isExpanded = expandedCompactFileIds.contains(file.id)
        return VStack(alignment: .leading, spacing: WatchMetrics.pair) {
            Button {
                let anim = isExpanded ? WatchMotion.leave : WatchMotion.move
                withAnimation(WatchMotion.adaptive(anim, reduceMotion: reduceMotion)) {
                    if isExpanded {
                        expandedCompactFileIds.remove(file.id)
                    } else {
                        expandedCompactFileIds.insert(file.id)
                    }
                }
            } label: {
                HStack(spacing: WatchMetrics.sibling) {
                    fileStatusBadge(file.statusLetter)

                    Text(file.displayName)
                        .watchFont(.mono)
                        .foregroundStyle(WatchTheme.ink)
                        .lineLimit(1)
                        .truncationMode(.middle)
                        .frame(maxWidth: .infinity, alignment: .leading)
                        .layoutPriority(1)

                    Text(compactDeltaLabel(for: file))
                        .watchFont(.mono)
                        .foregroundStyle(WatchTheme.soft)
                        .lineLimit(1)
                        .fixedSize(horizontal: true, vertical: false)
                }
                .frame(minHeight: WatchMetrics.control)
            }
            .buttonStyle(WatchTactileButtonStyle())

            if isExpanded {
                HStack(spacing: WatchMetrics.pair) {
                    WatchMaterialFileTypeBadge(path: file.filePath)

                    Text(file.summary)
                        .watchFont(.glance)
                        .foregroundStyle(WatchTheme.soft)
                        .lineLimit(2)
                        .fixedSize(horizontal: false, vertical: true)
                }
                .padding(.leading, 28)
                .padding(.bottom, WatchMetrics.pair)
                .transition(.opacity)
            }
        }
        .accessibilityElement(children: .combine)
        .accessibilityIdentifier("watch.changes.file.\(file.filePath)")
    }

    private func fileStatusBadge(_ status: WatchFileStatusLetter) -> some View {
        let tone: WatchIconTone = {
            switch status {
            case .added: return .emerald
            case .modified: return .blue
            case .deleted: return .coral
            case .renamed: return .neutral
            }
        }()
        return Text(status.rawValue)
            .watchFont(.glance, weight: .semibold)
            .foregroundStyle(tone.color)
            .frame(width: 22, height: 22)
            .background(Circle().fill(tone.tileFill))
            .accessibilityLabel(status.rawValue)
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
            WatchQuietLink(
                "Open on iPhone",
                systemName: "iphone",
                accessibilityId: "watch.changes.openOnPhone"
            ) {
                store.openOnPhone(cascadeId: cascadeId, target: .changes)
            }
            Spacer(minLength: 0)
        }
    }

    // MARK: - W06 Grouped Triage Mode

    private var groupedChangesCard: some View {
        WatchCard(
            horizontalPadding: WatchMetrics.shapeEdge,
            verticalPadding: WatchMetrics.pair
        ) {
            VStack(alignment: .leading, spacing: WatchMetrics.pair) {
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
            HStack(spacing: WatchMetrics.sibling) {
                WatchMark.dot(WatchTheme.amber, size: 7)

                Text("Worth a look")
                    .watchFont(.act, weight: .semibold)
                    .foregroundStyle(WatchTheme.ink)
                    .lineLimit(1)
                    .frame(maxWidth: .infinity, alignment: .leading)

                Text("\(changes.worthALookFiles.count)")
                    .watchFont(.glance, weight: .semibold)
                    .foregroundStyle(WatchTheme.soft)

                Image(systemName: "chevron.right")
                    .font(.system(size: 12, weight: .semibold))
                    .foregroundStyle(WatchTheme.soft)
                    .rotationEffect(.degrees(isWorthALookExpanded ? 90 : 0))
            }
            .frame(minHeight: WatchMetrics.control)
        } bodyContent: {
            VStack(alignment: .leading, spacing: WatchMetrics.sibling) {
                ForEach(changes.worthALookFiles) { file in
                    worthALookExpandedRow(file)
                }
            }
            .padding(.bottom, WatchMetrics.pair)
        }
        .accessibilityElement(children: .contain)
        .accessibilityIdentifier("watch.changes.worthALookSection")
    }

    private func worthALookExpandedRow(_ file: WatchChangedFileItem) -> some View {
        HStack(alignment: .top, spacing: WatchMetrics.pair) {
            WatchMaterialFileTypeBadge(path: file.filePath)
                .padding(.top, 2)

            VStack(alignment: .leading, spacing: WatchMetrics.pair / 2) {
                Text(file.displayName)
                    .watchFont(.mono)
                    .foregroundStyle(WatchTheme.ink)
                    .lineLimit(1)
                    .truncationMode(.middle)

                Text(file.summary)
                    .watchFont(.glance)
                    .foregroundStyle(WatchTheme.amber)
                    .lineLimit(1)
                    .truncationMode(.tail)
            }
            .frame(maxWidth: .infinity, alignment: .leading)
        }
        .padding(.leading, WatchMetrics.pair)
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
            HStack(spacing: WatchMetrics.sibling) {
                Text(group.title)
                    .watchFont(.act)
                    .foregroundStyle(WatchTheme.ink)
                    .lineLimit(1)
                    .truncationMode(.tail)
                    .frame(maxWidth: .infinity, alignment: .leading)

                Text("\(group.count)")
                    .watchFont(.glance, weight: .semibold)
                    .foregroundStyle(WatchTheme.soft)

                Image(systemName: "chevron.right")
                    .font(.system(size: 12, weight: .semibold))
                    .foregroundStyle(WatchTheme.soft)
                    .rotationEffect(.degrees(isExpanded ? 90 : 0))
            }
            .frame(minHeight: WatchMetrics.control)
        } bodyContent: {
            VStack(alignment: .leading, spacing: WatchMetrics.pair) {
                if !group.subtitle.isEmpty {
                    Text(group.subtitle)
                        .watchFont(.glance)
                        .foregroundStyle(WatchTheme.soft)
                        .lineLimit(1)
                }
                ForEach(group.filePaths.prefix(5), id: \.self) { path in
                    HStack(spacing: WatchMetrics.pair) {
                        WatchMaterialFileTypeBadge(path: path)
                        Text(path)
                            .watchFont(.mono)
                            .foregroundStyle(WatchTheme.soft)
                            .lineLimit(1)
                            .truncationMode(.head)
                    }
                }
                if group.filePaths.count > 5 {
                    Text("+\(group.filePaths.count - 5) more on iPhone")
                        .watchFont(.glance)
                        .foregroundStyle(WatchTheme.blue)
                }
            }
            .padding(.leading, WatchMetrics.pair)
            .padding(.bottom, WatchMetrics.pair)
        }
        .accessibilityIdentifier("watch.changes.group.\(group.id)")
    }
}

// MARK: - File-Type Badge Mapped Strictly onto the 9 Watch Kit Colours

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
        case .go, .typescript, .tsx, .jsx, .python, .docker, .markdown, .css, .sql,
             .kotlin, .protobuf, .graphql, .lua, .c, .cpp, .csharp, .java, .ruby, .php, .dart:
            return .blue
        case .swift, .rust, .shell, .yaml, .html, .git, .diff:
            return .coral
        case .json, .javascript, .env, .lockfile, .license:
            return .amber
        case .vue, .toml, .csv, .archive:
            return .emerald
        default:
            return .neutral
        }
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
            RoundedRectangle(cornerRadius: 6, style: .continuous)
                .fill(tone.tileFill)
                .overlay(
                    RoundedRectangle(cornerRadius: 6, style: .continuous)
                        .strokeBorder(tone.tileBorder, lineWidth: 0.75)
                )
            Image(systemName: fallbackSymbol)
                .font(.system(size: 12, weight: .semibold))
                .foregroundStyle(tone.color)
        }
        .frame(width: 22, height: 22)
        .accessibilityHidden(true)
    }
}
