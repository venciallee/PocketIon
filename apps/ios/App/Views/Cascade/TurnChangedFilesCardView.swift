import SwiftUI
import AntigravityData

/// Inline per-turn Changed Files card (`v2-ds-turn-changes`, `v2-ios-chat-changes*`), rendered
/// between a completed turn's answer and its footer actions (`16pt` above, `8pt` below).
///
/// - Uses `markdownSurface()` (`Corner.reply` 16pt, no border, no divider between header and list).
/// - Header toggle and `Review` (`Retry` when offline) are sibling buttons, never nested.
/// - Switches seamlessly between 1-line and 2-line layouts via `ViewThatFits(in: .horizontal)`.
/// - Expands in place with a lazy scrollable file list capped at `Changes.list` (274pt) and
///   masked over `Changes.fade` (32pt) wherever rows are clipped.
internal struct TurnChangedFilesCardView: View {
    let summary: TurnChangesSummary
    let projectRoot: String?
    let isExpanded: Bool
    let offlineComputerName: String?
    let onToggleExpand: () -> Void
    let onReview: () -> Void
    let onSelectFile: (String) -> Void

    @Environment(\.appLanguage) private var lang
    @Environment(\.dynamicTypeSize) private var textSize
    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    @State private var measuredContent: (fileCount: Int, height: CGFloat)? = nil
    @State private var fadeEdges: TurnChangesScrollFadeEdges = .none

    private var fileCountText: String {
        TurnChangesFormatting.formatFilesChanged(summary.fileCount, lang)
    }

    private var additionsText: String {
        TurnChangesFormatting.formatAdditions(summary.totalAdditions)
    }

    private var deletionsText: String {
        TurnChangesFormatting.formatDeletions(summary.totalDeletions)
    }

    private var headerAccessibilityLabel: String {
        TurnChangesFormatting.formatAccessibilityHeader(
            fileCount: summary.fileCount,
            additions: summary.totalAdditions,
            deletions: summary.totalDeletions,
            language: lang
        )
    }

    private var headerAccessibilityValue: String {
        TurnChangesFormatting.formatAccessibilityExpandState(isExpanded, lang)
    }

    private var reviewButtonTitle: String {
        offlineComputerName == nil ? PocketIonWords.review(lang) : PocketIonWords.retry(lang)
    }

    private var expandAnimation: Animation {
        if reduceMotion {
            return .easeOut(duration: 0.2)
        }
        return isExpanded
            ? AntigravityMotion.expandHeight(reduceMotion: false)
            : AntigravityMotion.collapseHeight(reduceMotion: false)
    }

    var body: some View {
        VStack(alignment: .leading, spacing: 0) {
            headerRow
            if let offlineComputerName {
                Text(verbatim: PocketIonWords.isOffline(offlineComputerName, lang))
                    .markdownText(.footnote)
                    .foregroundStyle(AntigravityTheme.inkMuted)
                    .padding(.horizontal, PocketIonSpacing.s16)
                    .padding(.bottom, PocketIonSpacing.s12)
                    .accessibilityIdentifier("turn-changes-offline-\(summary.requestStepIndex)")
            }
            if isExpanded {
                expandedFileList
            }
        }
        .markdownSurface()
        .accessibilityElement(children: .contain)
        .accessibilityIdentifier("turn-changes-card-\(summary.requestStepIndex)")
    }

    // MARK: - Header (1-line or 2-line via ViewThatFits)

    private var headerRow: some View {
        ViewThatFits(in: .horizontal) {
            oneLineHeader
            twoLineHeader
        }
        .padding(.horizontal, PocketIonSpacing.s16)
        .padding(.vertical, PocketIonSpacing.s8)
        .frame(minHeight: PocketIonSpec.Row.one)
    }

    private var oneLineHeader: some View {
        HStack(spacing: PocketIonSpacing.s8) {
            Button(action: handleToggle) {
                HStack(spacing: PocketIonSpacing.s8) {
                    Text(verbatim: fileCountText)
                        .font(.subheadline.weight(.semibold))
                        .foregroundStyle(AntigravityTheme.inkReading)
                        .lineLimit(1)
                        .fixedSize(horizontal: true, vertical: false)
                    lineCountsView
                        .fixedSize(horizontal: true, vertical: false)
                    chevronView
                    Spacer(minLength: 0)
                }
                .frame(minHeight: PocketIonMetrics.GlassControl.iconButtonSize)
                .contentShape(Rectangle())
            }
            .buttonStyle(.plain)
            .accessibilityLabel(headerAccessibilityLabel)
            .accessibilityValue(headerAccessibilityValue)
            .accessibilityIdentifier("turn-changes-header-\(summary.requestStepIndex)")

            reviewButton
        }
    }

    private var twoLineHeader: some View {
        VStack(alignment: .leading, spacing: PocketIonSpacing.s8) {
            Button(action: handleToggle) {
                HStack(spacing: PocketIonSpacing.s8) {
                    Text(verbatim: fileCountText)
                        .font(.subheadline.weight(.semibold))
                        .foregroundStyle(AntigravityTheme.inkReading)
                        .fixedSize(horizontal: false, vertical: true)
                    Spacer(minLength: PocketIonSpacing.s8)
                    chevronView
                }
                .frame(minHeight: PocketIonMetrics.GlassControl.iconButtonSize)
                .contentShape(Rectangle())
            }
            .buttonStyle(.plain)
            .accessibilityLabel(headerAccessibilityLabel)
            .accessibilityValue(headerAccessibilityValue)
            .accessibilityIdentifier("turn-changes-header-\(summary.requestStepIndex)")

            HStack(spacing: PocketIonSpacing.s8) {
                lineCountsView
                Spacer(minLength: PocketIonSpacing.s8)
                reviewButton
            }
        }
    }

    private var lineCountsView: some View {
        HStack(spacing: PocketIonSpacing.s6) {
            Text(verbatim: additionsText)
                .font(.subheadline)
                .monospacedDigit()
                .foregroundStyle(PocketIonAccentSlot.emerald.textColor)
                .lineLimit(1)
            Text(verbatim: deletionsText)
                .font(.subheadline)
                .monospacedDigit()
                .foregroundStyle(PocketIonAccentSlot.coral.textColor)
                .lineLimit(1)
        }
    }

    private var chevronView: some View {
        Image(systemName: reduceMotion && isExpanded ? "chevron.down" : "chevron.right")
            .font(.system(size: PocketIonMetrics.IconSize.inline, weight: .semibold))
            .foregroundStyle(AntigravityTheme.inkMuted)
            .rotationEffect(reduceMotion ? .zero : .degrees(isExpanded ? 90 : 0))
            .animation(expandAnimation, value: isExpanded)
            .accessibilityHidden(true)
    }

    private var reviewButton: some View {
        TurnCardActionButton(
            title: reviewButtonTitle,
            style: .tonal,
            accessibilityIdentifier: "turn-changes-review-\(summary.requestStepIndex)",
            action: onReview
        )
    }

    private func handleToggle() {
        // Toggle directly without wrapping in a SwiftUI `withAnimation` transaction: the chat
        // timeline is backed by UIKit `UICollectionView` (`selfSizingInvalidation`), and leaking
        // a SwiftUI spring transaction across `UIHostingConfiguration` causes sibling cards
        // (such as Pull Request deliverable cards in the same slot) to bounce/jitter against
        // UIKit's immediate cell resize and bottom-pinning contentOffset adjustment.
        onToggleExpand()
    }

    // MARK: - Expandable Lazy File List

    private var expandedFileList: some View {
        let listMaxHeight = PocketIonSpec.Changes.list
        let fileCount = summary.files.count
        let isGuaranteedScrollable = fileCount >= TurnChangesListLayoutMetrics.scrollThresholdCount
        let currentMeasuredHeight: CGFloat = (measuredContent?.fileCount == fileCount)
            ? (measuredContent?.height ?? 0)
            : 0
        let resolvedHeight = CGFloat(
            TurnChangesListLayoutMetrics.resolvedViewportHeight(
                fileCount: fileCount,
                measuredContentHeight: Double(currentMeasuredHeight),
                isAccessibilityText: textSize.isAccessibilitySize,
                maxHeight: Double(listMaxHeight)
            )
        )

        return ScrollView(.vertical, showsIndicators: true) {
            Group {
                if isGuaranteedScrollable {
                    LazyVStack(alignment: .leading, spacing: 0) {
                        fileRows
                    }
                } else {
                    // At most 4 rows: eager VStack measures exact natural height in a single pass.
                    VStack(alignment: .leading, spacing: 0) {
                        fileRows
                    }
                    .onGeometryChange(for: CGFloat.self) { proxy in
                        proxy.size.height
                    } action: { newHeight in
                        guard newHeight > 0.5 else { return }
                        if measuredContent?.fileCount != fileCount || abs((measuredContent?.height ?? 0) - newHeight) > 0.5 {
                            measuredContent = (fileCount: fileCount, height: newHeight)
                        }
                    }
                }
            }
        }
        .scrollBounceBehavior(.basedOnSize)
        .onScrollGeometryChange(for: TurnChangesScrollFadeEdges.self) { geo in
            let offsetY = max(0, geo.contentOffset.y + geo.contentInsets.top)
            return TurnChangesListLayoutMetrics.fadeEdges(
                contentHeight: Double(geo.contentSize.height),
                viewportHeight: Double(geo.containerSize.height),
                scrollOffsetY: Double(offsetY),
                maxHeight: Double(listMaxHeight)
            )
        } action: { _, newEdges in
            if fadeEdges != newEdges {
                fadeEdges = newEdges
            }
        }
        .frame(height: resolvedHeight)
        .frame(maxHeight: listMaxHeight)
        .mask {
            fadeMask
        }
        .accessibilityIdentifier("turn-changes-list-\(summary.requestStepIndex)")
    }

    @ViewBuilder
    private var fileRows: some View {
        ForEach(Array(summary.files.enumerated()), id: \.element.uri) { index, file in
            if index > 0 {
                Divider()
                    .padding(.leading, MarkdownSurfaceMetrics.separatorInset)
            }
            fileRow(file)
        }
    }

    private var fadeMask: some View {
        VStack(spacing: 0) {
            if fadeEdges.showTop {
                LinearGradient(
                    colors: [.clear, .black],
                    startPoint: .top,
                    endPoint: .bottom
                )
                .frame(height: PocketIonSpec.Changes.fade)
            }
            Color.black
            if fadeEdges.showBottom {
                LinearGradient(
                    colors: [.black, .clear],
                    startPoint: .top,
                    endPoint: .bottom
                )
                .frame(height: PocketIonSpec.Changes.fade)
            }
        }
    }

    private func fileRow(_ file: TurnChangeFileSummary) -> some View {
        let folder = file.relativeFolder(projectRoot: projectRoot)
        let a11yLabel = TurnChangesFormatting.formatAccessibilityFileRow(
            fileName: file.fileName,
            folder: folder,
            additions: file.additions,
            deletions: file.deletions,
            hasLineCounts: file.hasLineCounts,
            language: lang
        )
        return Button {
            onSelectFile(file.uri)
        } label: {
            if textSize.isAccessibilitySize {
                accessibilityFileRowContent(file: file, folder: folder)
            } else {
                MarkdownSurfaceRow(
                    title: file.fileName,
                    subtitle: folder,
                    wrapsTitle: true,
                    subtitleTruncation: .middle
                ) {
                    AntigravityFileIconView(path: file.normalizedPath, size: 22, style: .bare)
                } trailing: {
                    if file.hasLineCounts {
                        fileStatsView(additions: file.additions, deletions: file.deletions)
                    }
                }
            }
        }
        .buttonStyle(.pocketIonRow)
        .accessibilityLabel(a11yLabel)
        .accessibilityIdentifier("turn-changes-file-\(file.fileName)")
    }

    private func accessibilityFileRowContent(file: TurnChangeFileSummary, folder: String) -> some View {
        HStack(alignment: .top, spacing: PocketIonSpacing.s12) {
            AntigravityFileIconView(path: file.normalizedPath, size: 22, style: .bare)
                .frame(width: 24, height: 24)
                .padding(.top, PocketIonSpacing.s2)
                .accessibilityHidden(true)
            VStack(alignment: .leading, spacing: PocketIonSpacing.s4) {
                Text(verbatim: file.fileName)
                    .markdownText(.rowTitle)
                    .foregroundStyle(AntigravityTheme.inkReading)
                    .fixedSize(horizontal: false, vertical: true)
                if !folder.isEmpty {
                    Text(verbatim: folder)
                        .markdownText(.footnote)
                        .foregroundStyle(AntigravityTheme.inkMuted)
                        .lineLimit(1)
                        .truncationMode(.middle)
                }
                if file.hasLineCounts {
                    fileStatsView(additions: file.additions, deletions: file.deletions)
                }
            }
            .frame(maxWidth: .infinity, alignment: .leading)
        }
        .padding(.horizontal, PocketIonSpacing.s16)
        .padding(.vertical, PocketIonSpacing.s8)
        .frame(minHeight: 60)
        .contentShape(Rectangle())
    }

    private func fileStatsView(additions: Int, deletions: Int) -> some View {
        HStack(spacing: PocketIonSpacing.s6) {
            Text(verbatim: TurnChangesFormatting.formatAdditions(additions))
                .font(.subheadline)
                .monospacedDigit()
                .foregroundStyle(PocketIonAccentSlot.emerald.textColor)
                .lineLimit(1)
            Text(verbatim: TurnChangesFormatting.formatDeletions(deletions))
                .font(.subheadline)
                .monospacedDigit()
                .foregroundStyle(PocketIonAccentSlot.coral.textColor)
                .lineLimit(1)
        }
        .fixedSize()
    }
}

/// Self-contained timeline slot placed between a completed turn's answer and its footer actions.
///
/// Triggers a serialized `GetTurnDiff(stats_only = true)` request when the anchored turn comes into
/// view (only if the turn contains an edit or command) and fades the card in once files arrive.
/// Renders nothing while unknown, empty, failed, offline, or unsupported.
internal struct TurnChangedFilesSlotView: View {
    @Bindable var store: AntigravitySessionStore
    let step: CascadeStep
    let isStepActive: Bool
    let hasFooterActionsBelow: Bool

    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    private var cascadeId: String {
        step.cascadeId.isEmpty ? store.activeCascadeId : step.cascadeId
    }

    private var anchor: TurnChangesAnchor? {
        guard !isStepActive else { return nil }
        return store.turnChangesAnchor(
            forStepId: step.id,
            cascadeId: cascadeId,
            isRunning: store.isCascadeStreamingForDisplay
        )
    }

    var body: some View {
        let currentAnchor = anchor
        let summary: TurnChangesSummary? = currentAnchor.flatMap { a in
            store.turnChangesSummary(for: cascadeId, stepIndex: a.queryStepIndex)
        }
        let visibleSummary = (summary != nil && !(summary?.isEmpty ?? true)) ? summary : nil

        Group {
            if let visibleSummary {
                TurnChangedFilesCardView(
                    summary: visibleSummary,
                    projectRoot: store.activeSummary?.workspaceUri ?? store.selectedWorkspaceUri,
                    isExpanded: store.isTurnChangesExpanded(
                        cascadeId: cascadeId,
                        stepIndex: visibleSummary.requestStepIndex
                    ),
                    offlineComputerName: store.turnChangesOfflineNoticeComputer(
                        for: cascadeId,
                        stepIndex: visibleSummary.requestStepIndex
                    ),
                    onToggleExpand: {
                        store.toggleTurnChangesExpanded(
                            cascadeId: cascadeId,
                            stepIndex: visibleSummary.requestStepIndex
                        )
                    },
                    onReview: {
                        store.openTurnDiffReview(summary: visibleSummary, focusFileUri: nil)
                    },
                    onSelectFile: { uri in
                        store.openTurnDiffReview(summary: visibleSummary, focusFileUri: uri)
                    }
                )
                .padding(.top, PocketIonSpacing.s16)
                .padding(.bottom, hasFooterActionsBelow ? PocketIonSpacing.s8 : 0)
                .transition(.opacity)
            }
        }
        .animation(AntigravityMotion.stateTint(reduceMotion: reduceMotion), value: visibleSummary?.fileCount ?? 0)
        .task(id: currentAnchor?.turnKey) {
            guard let currentAnchor, currentAnchor.hasEditOrCommand else { return }
            store.requestTurnChangesSummary(
                cascadeId: cascadeId,
                stepIndex: currentAnchor.queryStepIndex
            )
        }
    }
}

