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

    private var sessionLinkState: WatchLinkState {
        store.linkState(for: session)
    }

    private var renderedMessages: [WatchChatBubbleItem] {
        store.displayedMessages(for: session)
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
        renderedMessages.last(where: { !$0.isUser }) ?? renderedMessages.last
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

                        if !sessionLinkState.isOk && session.status != .done {
                            Text(cachedLineText)
                                .font(WatchTypography.metaCompact)
                                .foregroundStyle(WatchTheme.v2InkMuted)
                                .accessibilityIdentifier("watch.chat.cachedLabel")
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

    private var cachedLineText: String {
        if case .hostOffline(let name) = sessionLinkState {
            return "\(name) offline · \(store.cachedAgeLabel())"
        }
        return "Cached · \(store.cachedAgeLabel())"
    }

    @ViewBuilder
    private var stepIndicatorMark: some View {
        if !sessionLinkState.isOk && session.status != .done {
            WatchPocketIonMark(
                variant: .openRingOnly(tint: WatchTheme.v2InkMuted),
                size: WatchMetrics.markHeaderRingSize
            )
        } else {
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

        let remainingMessages = renderedMessages.filter { $0.id != headlineSummaryMessage?.id }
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
        ForEach(renderedMessages) { message in
            messageRow(message)
        }
    }

    @ViewBuilder
    private func messageRow(_ message: WatchChatBubbleItem) -> some View {
        if message.isUser {
            if let state = message.deliveryState, state == .queued || state == .failed {
                queuedUserMessageRow(message, state: state)
            } else {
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
            }
        } else {
            Text(message.text)
                .font(WatchTypography.body)
                .foregroundStyle(WatchTheme.v2InkBody)
                .lineSpacing(WatchTypography.bodyLineSpacing)
                .fixedSize(horizontal: false, vertical: true)
        }
    }

    /// Dashed user bubble with honest `Queued · Waiting for iPhone` or coral `Not sent · Send again` tail (`v2-watch-chat-queued`).
    private func queuedUserMessageRow(_ message: WatchChatBubbleItem, state: WatchQueuedDeliveryState) -> some View {
        let isFailed = (state == .failed)
        let reason = message.queuedReason ?? sessionLinkState.queuedBubbleSuffix

        return VStack(alignment: .trailing, spacing: WatchSpacing.xs) {
            HStack {
                Spacer(minLength: WatchSpacing.lg)
                Text(message.text)
                    .font(WatchTypography.body)
                    .foregroundStyle(WatchTheme.v2InkBody)
                    .fixedSize(horizontal: false, vertical: true)
                    .padding(.horizontal, WatchMetrics.sessionRowHorizontalPadding)
                    .padding(.vertical, 7)
                    .background(
                        RoundedRectangle(cornerRadius: WatchMetrics.contentCardCornerRadius, style: .continuous)
                            .fill(Color.white.opacity(0.10))
                            .overlay(
                                RoundedRectangle(cornerRadius: WatchMetrics.contentCardCornerRadius, style: .continuous)
                                    .stroke(
                                        Color.white.opacity(0.22),
                                        style: StrokeStyle(lineWidth: 1, dash: [4, 3])
                                    )
                            )
                    )
            }

            HStack(spacing: 4) {
                Spacer(minLength: 0)
                Image(systemName: "clock")
                    .font(.system(size: 10.5, weight: .semibold))
                    .foregroundStyle(isFailed ? WatchTheme.slotCoralGlyph : WatchTheme.slotAmber)

                if isFailed {
                    Text("Not sent")
                        .font(WatchTypography.metaCompact)
                        .fontWeight(.semibold)
                        .foregroundStyle(WatchTheme.slotCoralGlyph)
                    Text("·")
                        .font(WatchTypography.metaCompact)
                        .foregroundStyle(WatchTheme.v2InkSecondary)
                    Button {
                        WatchHaptics.click()
                        if let commandId = message.commandId {
                            store.retryQueuedMessage(commandId: commandId)
                        } else {
                            store.openVoiceInput(for: session.cascadeId)
                        }
                    } label: {
                        Text("Send again")
                            .font(WatchTypography.metaCompact)
                            .fontWeight(.semibold)
                            .foregroundStyle(WatchTheme.v2InkGlyph)
                            .underline()
                    }
                    .buttonStyle(.plain)
                    .accessibilityIdentifier("watch.chat.sendAgain")
                } else {
                    Text("Queued")
                        .font(WatchTypography.metaCompact)
                        .fontWeight(.semibold)
                        .foregroundStyle(WatchTheme.slotAmber)
                    Text("· \(reason)")
                        .font(WatchTypography.metaCompact)
                        .foregroundStyle(WatchTheme.v2InkSecondary)
                        .lineLimit(1)
                }
            }
            .accessibilityIdentifier(isFailed ? "watch.chat.failedTail" : "watch.chat.queuedTail")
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
