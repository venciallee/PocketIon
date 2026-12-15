import SwiftUI
import AntigravityData

/// Screen `W03_CHAT_STREAM` (Board `146_Watch_会话`): Watch · 会话
/// Renders the v2 ambient OLED backdrop, `32×32` Liquid Glass back button + open-ring step fraction (`4/7`),
/// bold session title, concise agent status summary, translucent pending-command card with `26×22` Amber
/// capsule badge + `40pt` monochrome `Review` CTA, and scrollable conversation / artifact / diff continuation.
public struct WatchChatStreamView: View {
    @Bindable public var store: WatchAppStore
    public let cascadeId: String
    public var onBack: () -> Void

    public init(store: WatchAppStore, cascadeId: String, onBack: @escaping () -> Void) {
        self.store = store
        self.cascadeId = cascadeId
        self.onBack = onBack
    }

    private var session: WatchSessionSnapshot {
        store.session(for: cascadeId)
            ?? store.snapshot.sessions.first
            ?? WatchVerificationFixtures.makeSnapshot(for: .chatStream).sessions[0]
    }

    private var activePendingApproval: WatchPendingApproval? {
        guard session.status == .waitingApproval else { return nil }
        return session.pendingApproval
    }

    private var clampedCurrentStep: Int {
        max(1, session.currentStepIndex)
    }

    private var clampedTotalSteps: Int {
        max(clampedCurrentStep, max(1, session.totalSteps))
    }

    private var stepProgressFraction: Double {
        Double(clampedCurrentStep) / Double(clampedTotalSteps)
    }

    private var stepLabelText: String {
        "\(clampedCurrentStep)/\(clampedTotalSteps)"
    }

    private var headlineSummaryMessage: WatchChatBubbleItem? {
        session.recentMessages.last(where: { !$0.isUser }) ?? session.recentMessages.last
    }

    public var body: some View {
        ZStack(alignment: .bottomTrailing) {
            ScrollView {
                VStack(alignment: .leading, spacing: WatchMetrics.contentStackGap) {
                    topBar

                    VStack(alignment: .leading, spacing: WatchMetrics.contentStackGap) {
                        Text(session.title)
                            .font(WatchTypography.screenTitle)
                            .foregroundStyle(WatchTheme.v2InkPrimary)
                            .lineLimit(2)
                            .fixedSize(horizontal: false, vertical: true)

                        if let approval = activePendingApproval {
                            approvalFocusedStream(approval)
                        } else {
                            standardChatStream
                        }

                        if let artifact = session.artifactSummary {
                            artifactCard(artifact)
                        }

                        if let changes = session.changes, changes.totalFiles > 0 {
                            diffSummaryPill(changes)
                        }

                        if activePendingApproval != nil {
                            replyByVoiceRow
                        }
                    }
                    .padding(.horizontal, WatchMetrics.contentHorizontalInset)
                    .padding(.bottom, WatchMetrics.scrollBottomClearanceWithCTA)
                }
            }
            .contentMargins(.vertical, 0, for: .scrollContent)

            if let approval = activePendingApproval {
                WatchBottomActionDock {
                    WatchPrimaryCTAButton(
                        "Review",
                        accessibilityId: "watch.chat.reviewButton"
                    ) {
                        WatchHaptics.notification()
                        store.activeApprovalSheet = approval
                    }
                }
            } else {
                voiceReplyFab
                    .padding(.trailing, WatchMetrics.listHorizontalInset)
                    .padding(.bottom, WatchMetrics.bottomBezelInset)
            }
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity)
        .watchBackdrop()
        .ignoresSafeArea(.container, edges: [.top, .bottom])
        .navigationBarBackButtonHidden(true)
        .toolbar(.hidden, for: .automatic)
        .onAppear {
            store.advertiseHandoff(cascadeId: session.cascadeId, target: .chat)
        }
    }

    // MARK: - Top Bar (`146`: 32×32 Glass Back + 18×18 Open Ring & Step Fraction)

    private var topBar: some View {
        WatchTopChromeBar {
            WatchGlassCircleButton(
                systemName: "chevron.left",
                accessibilityLabel: "Back",
                accessibilityId: "watch.nav.back",
                action: onBack
            )
        } trailing: {
            HStack(spacing: WatchSpacing.sm) {
                stepIndicatorMark
                Text(stepLabelText)
                    .font(WatchTypography.groupCount)
                    .foregroundStyle(WatchTheme.v2InkSecondary)
                    .lineLimit(1)
            }
            .accessibilityLabel("Step \(clampedCurrentStep) of \(clampedTotalSteps)")
        }
    }

    @ViewBuilder
    private var stepIndicatorMark: some View {
        switch session.status {
        case .running:
            WatchProgressRing(
                progress: clampedTotalSteps > 1 ? stepProgressFraction : nil,
                size: WatchMetrics.markHeaderRingSize,
                tint: WatchTheme.v2InkGlyph,
                isAnimated: !store.isVerificationMode
            )
        case .waitingApproval:
            WatchPocketIonMark(
                variant: .openRingOnly(tint: WatchTheme.v2InkGlyph),
                size: WatchMetrics.markHeaderRingSize
            )
        case .done:
            WatchPocketIonMark(
                variant: .openRingOnly(tint: WatchTheme.slotEmerald),
                size: WatchMetrics.markHeaderRingSize
            )
        case .error:
            WatchPocketIonMark(
                variant: .openRingOnly(tint: WatchTheme.slotCoralGlyph),
                size: WatchMetrics.markHeaderRingSize
            )
        case .idle:
            WatchPocketIonMark(
                variant: .openRingOnly(tint: WatchTheme.v2InkMuted),
                size: WatchMetrics.markHeaderRingSize
            )
        }
    }

    // MARK: - Board 146 Approval-Focused Layout

    @ViewBuilder
    private func approvalFocusedStream(_ approval: WatchPendingApproval) -> some View {
        if let summary = headlineSummaryMessage {
            Text(summary.text)
                .font(WatchTypography.body)
                .foregroundStyle(WatchTheme.v2InkBody)
                .lineSpacing(WatchTypography.bodyLineSpacing)
                .lineLimit(3)
                .fixedSize(horizontal: false, vertical: true)
        } else if let detail = approval.detailSummary, !detail.isEmpty {
            Text(detail)
                .font(WatchTypography.body)
                .foregroundStyle(WatchTheme.v2InkBody)
                .lineSpacing(WatchTypography.bodyLineSpacing)
                .lineLimit(3)
                .fixedSize(horizontal: false, vertical: true)
        }

        pendingCommandCard(approval)

        let remainingMessages = session.recentMessages.filter { $0.id != headlineSummaryMessage?.id }
        ForEach(remainingMessages) { message in
            messageRow(message)
        }
    }

    private func pendingCommandCard(_ approval: WatchPendingApproval) -> some View {
        Button {
            WatchHaptics.notification()
            store.activeApprovalSheet = approval
        } label: {
            WatchPlatterCard(
                cornerRadius: WatchMetrics.contentCardCornerRadius,
                horizontalPadding: WatchMetrics.inlineCardHorizontalPadding,
                verticalPadding: WatchMetrics.inlineCardVerticalPadding
            ) {
                VStack(alignment: .leading, spacing: WatchMetrics.listStackGap) {
                    HStack(spacing: WatchMetrics.glassPillSpacing) {
                        WatchIconBadge(
                            systemName: "terminal.fill",
                            tone: .amber,
                            size: .compact
                        )
                        Text(approval.promptTitle)
                            .font(WatchTypography.cardHeader)
                            .foregroundStyle(WatchTheme.v2InkPrimary)
                            .lineLimit(1)
                            .truncationMode(.tail)
                    }

                    Text(approval.commandLine)
                        .font(WatchTypography.monoCommand)
                        .foregroundStyle(WatchTheme.v2InkSecondary)
                        .lineLimit(1)
                        .truncationMode(.tail)
                }
            }
        }
        .buttonStyle(WatchTactileButtonStyle())
        .accessibilityIdentifier("watch.chat.pendingApprovalBanner")
    }

    // MARK: - Running / Completed Conversation Stream

    @ViewBuilder
    private var standardChatStream: some View {
        ForEach(session.recentMessages) { message in
            messageRow(message)
        }
    }

    @ViewBuilder
    private func messageRow(_ message: WatchChatBubbleItem) -> some View {
        if message.isUser {
            HStack {
                Spacer(minLength: WatchSpacing.xs)
                HStack(spacing: WatchSpacing.xs) {
                    if message.isVoiceInput {
                        Image(systemName: "mic")
                            .font(WatchTypography.metaCompact)
                            .foregroundStyle(WatchTheme.v2InkSecondary)
                    }
                    Text(message.text)
                        .font(WatchTypography.meta)
                        .foregroundStyle(WatchTheme.v2InkPrimary)
                        .fixedSize(horizontal: false, vertical: true)
                }
                .padding(.horizontal, WatchMetrics.sessionRowHorizontalPadding)
                .padding(.vertical, WatchSpacing.sm)
                .background(
                    RoundedRectangle(cornerRadius: WatchMetrics.contentCardCornerRadius, style: .continuous)
                        .fill(WatchTheme.platterFill)
                )
            }
        } else {
            Text(message.text)
                .font(WatchTypography.body)
                .foregroundStyle(WatchTheme.v2InkBody)
                .lineSpacing(WatchTypography.bodyLineSpacing)
                .fixedSize(horizontal: false, vertical: true)
        }
    }

    // MARK: - Artifact Card & Diff Pill (v2 Platter + 7-Slot Capsule Badges)

    private func artifactCard(_ artifact: WatchArtifactSummarySnapshot) -> some View {
        let tone: WatchIconTone = (artifact.primaryAction == .proceed) ? .violet : .ionBlue
        return Button {
            WatchHaptics.click()
            store.navigationPath.append(.artifact(cascadeId: session.cascadeId))
        } label: {
            WatchPlatterCard(
                cornerRadius: WatchMetrics.contentCardCornerRadius,
                horizontalPadding: WatchMetrics.sessionRowHorizontalPadding,
                verticalPadding: WatchMetrics.sessionRowVerticalPadding
            ) {
                HStack(spacing: WatchMetrics.compactRowGap) {
                    WatchIconBadge(
                        systemName: "doc.text.fill",
                        tone: tone,
                        size: .compact
                    )

                    VStack(alignment: .leading, spacing: WatchSpacing.xxs) {
                        Text(artifact.title)
                            .font(WatchTypography.cardHeader)
                            .foregroundStyle(WatchTheme.v2InkPrimary)
                            .lineLimit(1)
                        Text(artifact.pointsCountLabel)
                            .font(WatchTypography.metaCompact)
                            .foregroundStyle(WatchTheme.v2InkSecondary)
                            .lineLimit(1)
                    }

                    Spacer(minLength: WatchSpacing.xs)

                    Image(systemName: "chevron.right")
                        .font(.system(size: WatchMetrics.trailingChevronSize, weight: .semibold))
                        .foregroundStyle(WatchTheme.v2InkSecondary)
                }
            }
        }
        .buttonStyle(WatchTactileButtonStyle())
        .accessibilityIdentifier("watch.chat.artifactCard")
    }

    private func diffSummaryPill(_ changes: WatchChangesSnapshot) -> some View {
        Button {
            WatchHaptics.click()
            store.navigationPath.append(.changes(cascadeId: session.cascadeId))
        } label: {
            HStack(spacing: WatchSpacing.xs) {
                WatchDiffStatsLabel(
                    additions: changes.totalAdditions,
                    deletions: changes.totalDeletions,
                    font: WatchTypography.monoFileName
                )
                Text("· \(changes.totalFiles) \(changes.totalFiles == 1 ? "file" : "files")")
                    .font(WatchTypography.metaCompact)
                    .foregroundStyle(WatchTheme.v2InkSecondary)
                    .lineLimit(1)
            }
            .padding(.horizontal, WatchMetrics.inlineCardHorizontalPadding)
            .padding(.vertical, WatchSpacing.sm)
            .background(
                Capsule()
                    .fill(WatchTheme.platterFill)
            )
        }
        .buttonStyle(WatchTactileButtonStyle())
        .accessibilityIdentifier("watch.chat.diffPill")
    }

    // MARK: - Monochrome Voice Reply Triggers

    private var voiceReplyFab: some View {
        Button {
            WatchHaptics.click()
            store.openVoiceInput(for: session.cascadeId)
        } label: {
            Image(systemName: "mic")
                .font(.system(size: WatchMetrics.primaryCTAIconSize, weight: .semibold))
                .foregroundStyle(WatchTheme.v2InkOnPrimaryCTA)
                .frame(width: WatchMetrics.compactCTAHeight, height: WatchMetrics.compactCTAHeight)
                .background(
                    Circle()
                        .fill(WatchTheme.v2InkPrimary)
                )
        }
        .buttonStyle(WatchTactileButtonStyle())
        .accessibilityLabel("Reply by voice")
        .accessibilityIdentifier("watch.chat.voiceFab")
    }

    private var replyByVoiceRow: some View {
        Button {
            WatchHaptics.click()
            store.openVoiceInput(for: session.cascadeId)
        } label: {
            WatchPlatterCard(
                cornerRadius: WatchMetrics.contentCardCornerRadius,
                fill: WatchTheme.platterFillSubtle,
                horizontalPadding: WatchMetrics.sessionRowHorizontalPadding,
                verticalPadding: WatchMetrics.sessionRowVerticalPadding
            ) {
                HStack(spacing: WatchMetrics.compactRowGap) {
                    Image(systemName: "mic")
                        .font(.system(size: WatchMetrics.badgeCompactIconSize, weight: .semibold))
                        .foregroundStyle(WatchTheme.v2InkPrimary)
                    Text("Reply by voice")
                        .font(WatchTypography.secondaryAction)
                        .foregroundStyle(WatchTheme.v2InkPrimary)
                        .lineLimit(1)
                    Spacer(minLength: WatchSpacing.xs)
                    Image(systemName: "chevron.right")
                        .font(.system(size: WatchMetrics.trailingChevronSize, weight: .semibold))
                        .foregroundStyle(WatchTheme.v2InkSecondary)
                }
            }
        }
        .buttonStyle(WatchTactileButtonStyle())
        .accessibilityIdentifier("watch.chat.voiceFab")
    }
}
