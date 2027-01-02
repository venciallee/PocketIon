import SwiftUI
import AntigravityData

/// Shared action capsule used across `Open`, `Review` / `Retry`, and `Proceed` (`v2-ds-turn-cards`).
/// One component with two looks (`.tonal` and `.prominent`) at `PocketIonSpec.Button.row` (36pt)
/// with a 44pt minimum touch height and a 300ms delayed working ring that preserves button width.
internal enum TurnCardActionStyle: Equatable {
    case tonal
    case prominent
}

internal struct TurnCardActionCapsuleFace: View {
    let title: String
    let style: TurnCardActionStyle
    var isWorking: Bool = false

    @State private var showsRing: Bool = false
    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    private var capsuleHeight: CGFloat {
        max(PocketIonSpec.Button.row, 36)
    }

    private var foregroundColor: Color {
        style == .prominent ? AntigravityTheme.canvasObsidian : AntigravityTheme.inkReading
    }

    private var backgroundColor: Color {
        style == .prominent ? AntigravityTheme.inkReading : AntigravityTheme.surfaceTonalCapsule
    }

    var body: some View {
        Text(verbatim: title)
            .font(.subheadline.weight(.semibold))
            .foregroundStyle(foregroundColor)
            .lineLimit(1)
            .fixedSize()
            .opacity(showsRing ? 0 : 1)
            .overlay {
                if showsRing {
                    PocketIonRingSpinner(size: PocketIonSpec.Ring.row, tint: foregroundColor)
                        .accessibilityHidden(true)
                        .accessibilityIdentifier("button-working-ring")
                }
            }
            .padding(.horizontal, PocketIonSpacing.s16)
            .frame(height: capsuleHeight)
            .background(backgroundColor, in: Capsule())
            .animation(reduceMotion ? nil : .easeOut(duration: 0.2), value: showsRing)
            .task(id: isWorking) {
                guard isWorking else {
                    showsRing = false
                    return
                }
                try? await Task.sleep(for: .milliseconds(300))
                if !Task.isCancelled && isWorking {
                    showsRing = true
                }
            }
    }
}

internal struct TurnCardActionButton: View {
    let title: String
    let style: TurnCardActionStyle
    var isWorking: Bool = false
    let accessibilityIdentifier: String
    let action: () -> Void

    private var capsuleHeight: CGFloat {
        max(PocketIonSpec.Button.row, 36)
    }

    private var touchHeight: CGFloat {
        max(PocketIonMetrics.GlassControl.iconButtonSize, capsuleHeight)
    }

    var body: some View {
        Button(action: {
            guard !isWorking else { return }
            action()
        }) {
            TurnCardActionCapsuleFace(title: title, style: style, isWorking: isWorking)
                .frame(minHeight: touchHeight)
                .contentShape(Rectangle())
        }
        .buttonStyle(AntigravityTactileButtonStyle())
        .disabled(isWorking)
        .padding(.vertical, (capsuleHeight - touchHeight) / 2)
        .accessibilityLabel(title)
        .accessibilityIdentifier(accessibilityIdentifier)
    }
}

/// One deliverable card under a finished turn (`v2-ds-turn-cards`): document, HTML page, or link.
///
/// - Cards with `Open`: the whole card is **one** button; the capsule is its visual sign.
/// - Plans with `Proceed`: two sibling stops — tapping the card opens the plan page, tapping
///   `Proceed` starts execution directly without confirmation.
/// - Adaptive narrow / large-text layout: keeps at least `Cards.words` (144pt scaled) beside the
///   button; otherwise places the button below (beside the second line if both fit, else alone at
///   the trailing edge; from accessibility text sizes on, always alone with up to 3 lines for title).
internal struct TurnDeliverableCardView: View {
    let card: TurnDeliverableCard
    let onOpen: () -> Void
    let onProceed: () -> Void

    @Environment(\.dynamicTypeSize) private var textSize
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @ScaledMetric(relativeTo: .body) private var minWordsWidth: CGFloat = PocketIonSpec.Cards.words

    @State private var cardWidth: CGFloat = 0

    private var isAccessibilityText: Bool {
        textSize.isAccessibilitySize
    }

    private var titleLineLimit: Int {
        isAccessibilityText ? 3 : 2
    }

    private var actionStyle: TurnCardActionStyle {
        card.hasSolidProceedButton ? .prominent : .tonal
    }

    private var cardAccessibilityId: String {
        if card.opensPlanReview {
            return "card-artifact-plan"
        }
        return "turn-card-\(card.id)"
    }

    private var needsStackedLayout: Bool {
        if isAccessibilityText { return true }
        guard cardWidth > 0 else { return false }
        // Horizontal padding (32) + glyph slot (24 + 12) + button (~96 + 12) = ~176pt
        let availableForWords = cardWidth - (PocketIonSpacing.s16 * 2 + 24 + PocketIonSpacing.s12 + 108)
        return availableForWords < minWordsWidth
    }

    var body: some View {
        Group {
            if card.hasSolidProceedButton {
                twoActionCardBody
            } else {
                singleActionCardBody
            }
        }
        .onGeometryChange(for: CGFloat.self) { proxy in
            proxy.size.width
        } action: { newWidth in
            if abs(newWidth - cardWidth) > 0.5 {
                cardWidth = newWidth
            }
        }
        .markdownSurface()
        .animation(reduceMotion ? nil : .easeOut(duration: 0.2), value: card.planState)
        .animation(reduceMotion ? nil : .easeOut(duration: 0.2), value: card.glyph)
        .animation(reduceMotion ? nil : .easeOut(duration: 0.2), value: card.secondLine)
    }

    private var singleActionCardBody: some View {
        Button(action: onOpen) {
            cardContent(interactiveProceedButton: false)
                .contentShape(Rectangle())
        }
        .buttonStyle(.pocketIonRow)
        .accessibilityLabel(card.accessibilityLabel)
        .accessibilityIdentifier(cardAccessibilityId)
    }

    private var twoActionCardBody: some View {
        Group {
            if needsStackedLayout {
                VStack(alignment: .leading, spacing: PocketIonSpacing.s8) {
                    Button(action: onOpen) {
                        HStack(alignment: .top, spacing: PocketIonSpacing.s12) {
                            leadingGlyph
                            titleAndSecondLine(includeSecondLine: true)
                        }
                        .frame(maxWidth: .infinity, alignment: .leading)
                        .contentShape(Rectangle())
                    }
                    .buttonStyle(.plain)
                    .accessibilityLabel(card.accessibilityLabel)
                    .accessibilityIdentifier(cardAccessibilityId)

                    HStack {
                        Spacer(minLength: 0)
                        proceedButton
                    }
                }
                .padding(.horizontal, PocketIonSpacing.s16)
                .padding(.vertical, PocketIonSpacing.s12)
                .frame(minHeight: 60)
            } else {
                HStack(alignment: .center, spacing: PocketIonSpacing.s12) {
                    Button(action: onOpen) {
                        HStack(alignment: .center, spacing: PocketIonSpacing.s12) {
                            leadingGlyph
                            titleAndSecondLine(includeSecondLine: true)
                        }
                        .frame(maxWidth: .infinity, alignment: .leading)
                        .frame(minHeight: PocketIonMetrics.GlassControl.iconButtonSize)
                        .contentShape(Rectangle())
                    }
                    .buttonStyle(.plain)
                    .accessibilityLabel(card.accessibilityLabel)
                    .accessibilityIdentifier(cardAccessibilityId)

                    proceedButton
                }
                .padding(.horizontal, PocketIonSpacing.s16)
                .padding(.vertical, PocketIonSpacing.s12)
                .frame(minHeight: 60)
            }
        }
        .accessibilityElement(children: .contain)
    }

    @ViewBuilder
    private func cardContent(interactiveProceedButton: Bool) -> some View {
        if needsStackedLayout {
            VStack(alignment: .leading, spacing: PocketIonSpacing.s8) {
                HStack(alignment: .top, spacing: PocketIonSpacing.s12) {
                    leadingGlyph
                    titleAndSecondLine(includeSecondLine: isAccessibilityText)
                }
                .frame(maxWidth: .infinity, alignment: .leading)

                if isAccessibilityText {
                    HStack {
                        Spacer(minLength: 0)
                        visualActionCapsule
                    }
                } else {
                    ViewThatFits(in: .horizontal) {
                        HStack(spacing: PocketIonSpacing.s8) {
                            secondLineText
                                .fixedSize(horizontal: true, vertical: false)
                            Spacer(minLength: PocketIonSpacing.s8)
                            visualActionCapsule
                        }
                        VStack(alignment: .leading, spacing: PocketIonSpacing.s8) {
                            secondLineText
                            HStack {
                                Spacer(minLength: 0)
                                visualActionCapsule
                            }
                        }
                    }
                }
            }
            .padding(.horizontal, PocketIonSpacing.s16)
            .padding(.vertical, PocketIonSpacing.s12)
            .frame(minHeight: 60)
        } else {
            HStack(alignment: .center, spacing: PocketIonSpacing.s12) {
                leadingGlyph
                titleAndSecondLine(includeSecondLine: true)
                visualActionCapsule
            }
            .padding(.horizontal, PocketIonSpacing.s16)
            .padding(.vertical, PocketIonSpacing.s12)
            .frame(minHeight: 60)
        }
    }

    private var leadingGlyph: some View {
        ZStack {
            switch card.glyph {
            case .document:
                Image(systemName: "doc.text")
                    .font(.system(size: 20, weight: .regular))
                    .foregroundStyle(AntigravityTheme.inkSecondary)
            case .globe:
                Image(systemName: "globe")
                    .font(.system(size: 20, weight: .regular))
                    .foregroundStyle(AntigravityTheme.inkSecondary)
            case .prOpen:
                PocketIonGlyphView(.prOpen, side: 20)
                    .foregroundStyle(PocketIonAccentSlot.emerald.textColor)
            case .prMerged:
                PocketIonGlyphView(.prMerged, side: 20)
                    .foregroundStyle(PocketIonAccentSlot.violet.textColor)
            case .prDraft:
                PocketIonGlyphView(.prDraft, side: 20)
                    .foregroundStyle(AntigravityTheme.inkSecondary)
            case .prClosed:
                PocketIonGlyphView(.prClosed, side: 20)
                    .foregroundStyle(PocketIonAccentSlot.coral.textColor)
            case .prUnknown:
                PocketIonGlyphView(.prOpen, side: 20)
                    .foregroundStyle(AntigravityTheme.inkSecondary)
            }
        }
        .id(card.glyph)
        .transition(.opacity)
        .frame(width: 24, height: 24)
        .accessibilityHidden(true)
    }

    @ViewBuilder
    private func titleAndSecondLine(includeSecondLine: Bool) -> some View {
        VStack(alignment: .leading, spacing: PocketIonSpacing.s2) {
            titleText
            if includeSecondLine && !card.secondLine.text.isEmpty {
                secondLineText
            }
        }
        .frame(maxWidth: .infinity, alignment: .leading)
    }

    private var titleText: some View {
        let base = Text(verbatim: card.title)
            .font(.body)
            .foregroundStyle(AntigravityTheme.inkReading)
        let combined: Text = if card.showsTitleChevron {
            base
                + Text("\u{00A0}")
                + Text(Image(systemName: "chevron.right"))
                    .font(.caption.weight(.semibold))
                    .foregroundStyle(AntigravityTheme.inkMuted)
        } else {
            base
        }
        return combined
            .lineLimit(titleLineLimit)
            .fixedSize(horizontal: false, vertical: true)
    }

    private var secondLineText: some View {
        let parts = card.secondLine.parts
        let hasTone = parts.contains(where: { $0.tone != .quiet && $0.tone != .command })
        return Group {
            if hasTone {
                styledSecondLine(parts)
            } else {
                Text(verbatim: card.secondLine.text)
                    .font(.footnote)
                    .foregroundStyle(AntigravityTheme.inkMuted)
                    .lineLimit(isAccessibilityText ? nil : 1)
                    .truncationMode(card.isPathSecondLine ? .middle : .tail)
            }
        }
        .id(card.secondLine)
        .transition(.opacity)
    }

    private func styledSecondLine(_ parts: [SheetRowLine.Part]) -> some View {
        var result = Text("")
        for (idx, part) in parts.enumerated() {
            if idx > 0 {
                result = result + Text(" · ").font(.footnote).foregroundStyle(AntigravityTheme.inkMuted)
            }
            let color: Color = switch part.tone {
            case .open: PocketIonAccentSlot.emerald.textColor
            case .merged: PocketIonAccentSlot.violet.textColor
            case .secondary: AntigravityTheme.inkSecondary
            case .needsYou: PocketIonAccentSlot.amber.textColor
            case .failed: PocketIonAccentSlot.coral.textColor
            case .quiet, .command: AntigravityTheme.inkMuted
            }
            result = result + Text(verbatim: part.text).font(.footnote).foregroundStyle(color)
        }
        return result
            .lineLimit(isAccessibilityText ? nil : 1)
            .truncationMode(.tail)
            .fixedSize(horizontal: false, vertical: true)
    }

    private var visualActionCapsule: some View {
        TurnCardActionCapsuleFace(
            title: card.actionLabel,
            style: actionStyle,
            isWorking: card.isProceeding
        )
        .accessibilityHidden(true)
    }

    private var proceedButton: some View {
        TurnCardActionButton(
            title: card.actionLabel,
            style: .prominent,
            isWorking: card.isProceeding,
            accessibilityIdentifier: "btn-turn-card-proceed",
            action: onProceed
        )
    }
}

/// Overflow row shown when a turn made more than `Limit.cards` (3) deliverables (`"2 more ›"`).
/// Tapping opens Artifacts (`conversationOverview`).
internal struct TurnDeliverablesMoreRowView: View {
    let overflowCount: Int
    let onTap: () -> Void

    @Environment(\.appLanguage) private var lang

    var body: some View {
        let label = PocketIonWords.more(overflowCount, lang)
        Button(action: onTap) {
            HStack(spacing: PocketIonSpacing.s8) {
                Text(verbatim: label)
                    .font(.subheadline.weight(.medium))
                    .foregroundStyle(AntigravityTheme.inkReading)
                    .lineLimit(1)
                Spacer(minLength: 0)
                Image(systemName: "chevron.right")
                    .font(.system(size: PocketIonMetrics.IconSize.inline, weight: .semibold))
                    .foregroundStyle(AntigravityTheme.inkMuted)
                    .accessibilityHidden(true)
            }
            .padding(.horizontal, PocketIonSpacing.s16)
            .frame(minHeight: PocketIonSpec.Row.one)
            .contentShape(Rectangle())
        }
        .buttonStyle(.pocketIonRow)
        .markdownSurface()
        .accessibilityLabel(label)
        .accessibilityIdentifier("turn-cards-more")
    }
}

/// Unified bottom stack under a completed turn's answer:
/// deliverable cards (8pt apart) + optional `"N more ›"` + Changed Files card (8pt below),
/// placed 16pt under the answer and 8pt above the footer actions.
internal struct TurnBottomCardsSlotView: View {
    @Bindable var store: AntigravitySessionStore
    let step: CascadeStep
    let isStepActive: Bool
    let hasFooterActionsBelow: Bool

    @Environment(\.openURL) private var openURL
    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    private var cascadeId: String {
        step.cascadeId.isEmpty ? store.activeCascadeId : step.cascadeId
    }

    private var deliverablesSlot: TurnDeliverablesSlot? {
        guard !isStepActive else { return nil }
        return store.turnDeliverablesSlot(
            forStepId: step.id,
            cascadeId: cascadeId,
            isRunning: store.isCascadeStreamingForDisplay
        )
    }

    private var changesAnchor: TurnChangesAnchor? {
        guard !isStepActive else { return nil }
        return store.turnChangesAnchor(
            forStepId: step.id,
            cascadeId: cascadeId,
            isRunning: store.isCascadeStreamingForDisplay
        )
    }

    private var visibleChangesSummary: TurnChangesSummary? {
        guard let anchor = changesAnchor,
              let summary = store.turnChangesSummary(for: cascadeId, stepIndex: anchor.queryStepIndex),
              !summary.isEmpty else {
            return nil
        }
        return summary
    }

    var body: some View {
        let slot = deliverablesSlot
        let hasDeliverables = slot != nil && !(slot?.isEmpty ?? true)
        let changesSummary = visibleChangesSummary
        let hasAnyCard = hasDeliverables || changesSummary != nil

        Group {
            if hasAnyCard {
                VStack(alignment: .leading, spacing: PocketIonSpec.Cards.between) {
                    if let slot {
                        ForEach(slot.visibleCards) { card in
                            TurnDeliverableCardView(
                                card: card,
                                onOpen: { handleOpen(card) },
                                onProceed: { handleProceed(card) }
                            )
                        }
                        if slot.overflowCount > 0 {
                            TurnDeliverablesMoreRowView(overflowCount: slot.overflowCount) {
                                store.presentedSheet = .conversationOverview
                            }
                        }
                    }

                    if let changesSummary {
                        TurnChangedFilesSlotRowView(
                            store: store,
                            cascadeId: cascadeId,
                            summary: changesSummary
                        )
                    }
                }
                .padding(.top, PocketIonSpacing.s16)
                .padding(.bottom, hasFooterActionsBelow ? PocketIonSpacing.s8 : 0)
                .transition(.opacity)
            }
        }
        .animation(AntigravityMotion.stateTint(reduceMotion: reduceMotion), value: hasAnyCard)
        .task(id: changesAnchor?.turnKey) {
            guard let anchor = changesAnchor, anchor.hasEditOrCommand else { return }
            store.requestTurnChangesSummary(
                cascadeId: cascadeId,
                stepIndex: anchor.queryStepIndex
            )
        }
        .task(id: unresolvedPullRequestResolutionKey(in: slot)) {
            let prs = unresolvedPullRequests(in: slot)
            guard !prs.isEmpty else { return }
            store.resolveGitHubPullRequests(prs, forceRefresh: false)
        }
    }

    private func unresolvedPullRequests(in slot: TurnDeliverablesSlot?) -> [GitHubPullRequestInfo] {
        guard let slot else { return [] }
        var seen: Set<String> = []
        var out: [GitHubPullRequestInfo] = []
        for card in slot.visibleCards {
            guard let pr = card.pullRequest else { continue }
            if seen.insert(pr.canonicalKey).inserted {
                out.append(store.resolvedPullRequest(pr))
            }
        }
        return out
    }

    private func unresolvedPullRequestResolutionKey(in slot: TurnDeliverablesSlot?) -> String {
        guard let slot else { return "" }
        let keys = Set(slot.visibleCards.compactMap { $0.pullRequest?.canonicalKey }).sorted()
        return keys.joined(separator: "|")
    }

    private func handleOpen(_ card: TurnDeliverableCard) {
        switch card.kind {
        case .link:
            if let rawUrl = card.url, let parsed = URL(string: rawUrl) {
                if let pr = AntigravityMarkdownParser.extractGitHubPRLinks(from: rawUrl).first {
                    store.markPullRequestOpenedExternally(store.resolvedPullRequest(pr))
                }
                openURL(parsed)
            }
        case .page:
            if let path = card.artifactPath {
                store.presentedSheet = .richArtifactViewer(artifactPath: path)
            }
        case .document:
            if card.opensPlanReview {
                if let path = card.artifactPath {
                    store.selectedArtifactPath = path
                }
                store.currentRoute = .planReview
            } else if let path = card.artifactPath {
                store.presentedSheet = .richArtifactViewer(artifactPath: path)
            }
        }
    }

    private func handleProceed(_ card: TurnDeliverableCard) {
        let path = card.artifactPath ?? "/brain/implementation_plan.md"
        store.approveArtifactPlan(artifactPath: path, navigateBackToChat: false)
    }
}

/// Isolates per-turn Changed Files expand/offline `@Observable` reads from sibling deliverable
/// cards (such as Pull Request cards) in `TurnBottomCardsSlotView` so toggling or tapping Review
/// never invalidates or re-resolves deliverable cards above it.
private struct TurnChangedFilesSlotRowView: View {
    @Bindable var store: AntigravitySessionStore
    let cascadeId: String
    let summary: TurnChangesSummary

    var body: some View {
        TurnChangedFilesCardView(
            summary: summary,
            projectRoot: store.activeSummary?.workspaceUri ?? store.selectedWorkspaceUri,
            isExpanded: store.isTurnChangesExpanded(
                cascadeId: cascadeId,
                stepIndex: summary.requestStepIndex
            ),
            offlineComputerName: store.turnChangesOfflineNoticeComputer(
                for: cascadeId,
                stepIndex: summary.requestStepIndex
            ),
            onToggleExpand: {
                store.toggleTurnChangesExpanded(
                    cascadeId: cascadeId,
                    stepIndex: summary.requestStepIndex
                )
            },
            onReview: {
                store.openTurnDiffReview(summary: summary, focusFileUri: nil)
            },
            onSelectFile: { uri in
                store.openTurnDiffReview(summary: summary, focusFileUri: uri)
            }
        )
    }
}

