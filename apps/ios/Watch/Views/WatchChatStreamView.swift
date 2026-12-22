import SwiftUI
import AntigravityData

/// Screen `W03_CHAT_STREAM`: Watch v4 Conversation built on `WatchFrame`, `WatchWords`, `WatchRow`, `WatchButton`, and `WatchMark`.
public struct WatchChatStreamView: View {
    @Bindable public var store: WatchAppStore
    public let cascadeId: String
    public var onBack: () -> Void

    public init(store: WatchAppStore, cascadeId: String, onBack: @escaping () -> Void) {
        self.store = store
        self.cascadeId = cascadeId
        self.onBack = onBack
    }

    private var resolvedSession: WatchSessionSnapshot? {
        store.session(for: cascadeId)
    }

    public var body: some View {
        Group {
            if let session = resolvedSession {
                WatchChatStreamContentView(store: store, session: session, onBack: onBack)
            } else {
                unavailableSessionView
            }
        }
        .onAppear {
            store.requestRefreshFromPhone(
                userInitiated: false,
                allowColdWakeRetry: false,
                focusCascadeId: cascadeId
            )
        }
    }

    private var unavailableSessionView: some View {
        WatchFrame(
            title: "Session",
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
                    WatchMark.tile("applewatch.radiowaves.left.and.right", tone: .neutral)
                    Text("Session unavailable")
                        .watchFont(.read, weight: .semibold)
                        .foregroundStyle(WatchTheme.ink)
                    Text("Waiting for iPhone sync or the session has ended.")
                        .watchFont(.glance)
                        .foregroundStyle(WatchTheme.soft)
                        .fixedSize(horizontal: false, vertical: true)
                    WatchQuietLink(
                        "Open on iPhone",
                        systemName: "iphone",
                        accessibilityId: "watch.chat.unavailable.openOnPhone"
                    ) {
                        store.openOnPhone(cascadeId: cascadeId, target: .chat)
                    }
                    .padding(.top, WatchMetrics.pair)
                }
                .accessibilityIdentifier("watch.chat.unavailable")
            },
            bottomDock: { EmptyView() }
        )
    }
}

private struct WatchChatStreamContentView: View {
    @Bindable var store: WatchAppStore
    let session: WatchSessionSnapshot
    var onBack: () -> Void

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

    var body: some View {
        WatchFrame(
            title: session.title,
            hasBottomDock: activePendingApproval != nil,
            leftControl: {
                WatchGlassCircleButton(
                    systemName: "chevron.left",
                    accessibilityLabel: "Back",
                    accessibilityId: "watch.nav.back",
                    action: onBack
                )
            },
            rightControl: {
                if activePendingApproval != nil {
                    stepIndicatorPill
                } else {
                    HStack(spacing: WatchMetrics.sibling) {
                        stepIndicatorPill
                        WatchGlassCircleButton(
                            systemName: "mic",
                            accessibilityLabel: "Reply by voice",
                            accessibilityId: "watch.chat.voiceFab"
                        ) {
                            store.openVoiceInput(for: session.cascadeId)
                        }
                    }
                }
            },
            bodyContent: {
                VStack(alignment: .leading, spacing: WatchMetrics.sibling) {
                    WatchWords(spacing: WatchMetrics.sibling) {
                        Text(session.title)
                            .watchFont(.read, weight: .semibold)
                            .foregroundStyle(WatchTheme.ink)
                            .lineLimit(2)
                            .fixedSize(horizontal: false, vertical: true)

                        if let approval = activePendingApproval {
                            approvalSummaryWords(approval)
                        } else if renderedMessages.isEmpty {
                            if store.isLoadingSessionDetail(for: session.cascadeId) {
                                HStack(spacing: WatchMetrics.pair) {
                                    ProgressView()
                                        .tint(WatchTheme.soft)
                                    Text("Loading messages…")
                                        .watchFont(.glance)
                                        .foregroundStyle(WatchTheme.soft)
                                }
                                .accessibilityIdentifier("watch.chat.loadingDetail")
                            } else if !session.hasHydratedDetails {
                                if !store.isPhoneReachable {
                                    Text("Bring iPhone nearby to load messages")
                                        .watchFont(.glance)
                                        .foregroundStyle(WatchTheme.soft)
                                        .fixedSize(horizontal: false, vertical: true)
                                } else {
                                    Button {
                                        store.requestSessionDetailIfNeeded(for: session.cascadeId, force: true)
                                    } label: {
                                        Text("Tap to load messages")
                                            .watchFont(.glance, weight: .semibold)
                                            .foregroundStyle(WatchTheme.blue)
                                    }
                                    .buttonStyle(.plain)
                                    .accessibilityIdentifier("watch.chat.retryDetail")
                                }
                            }
                        } else {
                            ForEach(renderedMessages) { message in
                                messageRow(message)
                            }
                        }

                        if !sessionLinkState.isOk && session.status != .done {
                            Text(cachedLineText)
                                .watchFont(.glance)
                                .foregroundStyle(WatchTheme.soft)
                                .accessibilityIdentifier("watch.chat.cachedLabel")
                        }
                    }

                    VStack(alignment: .leading, spacing: WatchMetrics.sibling) {
                        if let approval = activePendingApproval {
                            pendingCommandCard(approval)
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
                    .padding(.horizontal, WatchMetrics.shapeEdge)
                }
            },
            bottomDock: {
                if let approval = activePendingApproval {
                    WatchButton(
                        "Review",
                        accessibilityId: "watch.chat.reviewButton"
                    ) {
                        store.activeApprovalSheet = approval
                    }
                }
            }
        )
        .onAppear {
            store.advertiseHandoff(cascadeId: session.cascadeId, target: .chat)
            store.requestSessionDetailIfNeeded(for: session.cascadeId)
        }
        .onChange(of: store.isPhoneReachable) { _, reachable in
            if reachable {
                store.requestSessionDetailIfNeeded(for: session.cascadeId)
            }
        }
    }

    // MARK: - Step Indicator

    private var stepIndicatorPill: some View {
        HStack(spacing: WatchMetrics.pair) {
            stepIndicatorMark
            Text(stepLabelText)
                .watchFont(.glance, weight: .semibold)
                .foregroundStyle(WatchTheme.soft)
                .lineLimit(1)
                .fixedSize(horizontal: true, vertical: false)
        }
        .fixedSize(horizontal: true, vertical: false)
        .accessibilityLabel("Step \(clampedCurrentStep) of \(clampedTotalSteps)")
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
            WatchMark.ring(.openRingOnly(tint: WatchTheme.soft), size: 18)
        } else {
            switch session.status {
            case .running:
                WatchMark.progress(
                    clampedTotalSteps > 1 ? stepProgressFraction : nil,
                    size: 18,
                    tint: WatchTheme.ink,
                    isAnimated: !store.isVerificationMode
                )
            case .waitingApproval:
                WatchMark.ring(.openRingOnly(tint: WatchTheme.ink), size: 18)
            case .done:
                WatchMark.ring(.openRingOnly(tint: WatchTheme.emerald), size: 18)
            case .error:
                WatchMark.ring(.openRingOnly(tint: WatchTheme.coral), size: 18)
            case .idle:
                WatchMark.ring(.openRingOnly(tint: WatchTheme.soft), size: 18)
            }
        }
    }

    // MARK: - Approval-Focused & Standard Messages

    @ViewBuilder
    private func approvalSummaryWords(_ approval: WatchPendingApproval) -> some View {
        if let summary = headlineSummaryMessage {
            Text(summary.text)
                .watchFont(.read)
                .foregroundStyle(WatchTheme.ink)
                .lineSpacing(2)
                .lineLimit(3)
                .fixedSize(horizontal: false, vertical: true)
        } else if let detail = approval.detailSummary, !detail.isEmpty {
            Text(detail)
                .watchFont(.read)
                .foregroundStyle(WatchTheme.ink)
                .lineSpacing(2)
                .lineLimit(3)
                .fixedSize(horizontal: false, vertical: true)
        }

        let remainingMessages = renderedMessages.filter { $0.id != headlineSummaryMessage?.id }
        ForEach(remainingMessages) { message in
            messageRow(message)
        }
    }

    private func pendingCommandCard(_ approval: WatchPendingApproval) -> some View {
        WatchRow(
            title: approval.promptTitle,
            action: {
                store.activeApprovalSheet = approval
            },
            lead: {
                WatchMark.tile("terminal.fill", tone: .amber)
            },
            subtitle: {
                Text(approval.commandLine)
                    .watchFont(.mono)
                    .foregroundStyle(WatchTheme.soft)
            }
        )
        .accessibilityIdentifier("watch.chat.pendingApprovalBanner")
    }

    @ViewBuilder
    private func messageRow(_ message: WatchChatBubbleItem) -> some View {
        if message.isUser {
            if let state = message.deliveryState, state == .queued || state == .failed {
                queuedUserMessageRow(message, state: state)
            } else {
                HStack {
                    Spacer(minLength: WatchMetrics.pair)
                    HStack(spacing: WatchMetrics.pair) {
                        if message.isVoiceInput {
                            Image(systemName: "mic")
                                .font(.system(size: 12, weight: .semibold))
                                .foregroundStyle(WatchTheme.soft)
                        }
                        Text(message.text)
                            .watchFont(.act)
                            .foregroundStyle(WatchTheme.ink)
                            .fixedSize(horizontal: false, vertical: true)
                    }
                    .padding(.horizontal, WatchMetrics.padding)
                    .padding(.vertical, WatchMetrics.sibling)
                    .background(
                        RoundedRectangle(cornerRadius: WatchMetrics.platterCorner, style: .continuous)
                            .fill(WatchTheme.platter)
                    )
                }
            }
        } else {
            Text(message.text)
                .watchFont(.read)
                .foregroundStyle(WatchTheme.ink)
                .lineSpacing(2)
                .fixedSize(horizontal: false, vertical: true)
        }
    }

    private func queuedUserMessageRow(_ message: WatchChatBubbleItem, state: WatchQueuedDeliveryState) -> some View {
        let isFailed = (state == .failed)
        let reason = message.queuedReason ?? sessionLinkState.queuedBubbleSuffix

        return VStack(alignment: .trailing, spacing: WatchMetrics.pair) {
            HStack {
                Spacer(minLength: WatchMetrics.padding)
                Text(message.text)
                    .watchFont(.act)
                    .foregroundStyle(WatchTheme.ink)
                    .fixedSize(horizontal: false, vertical: true)
                    .padding(.horizontal, WatchMetrics.padding)
                    .padding(.vertical, WatchMetrics.sibling)
                    .background(
                        RoundedRectangle(cornerRadius: WatchMetrics.platterCorner, style: .continuous)
                            .fill(WatchTheme.platter)
                            .overlay(
                                RoundedRectangle(cornerRadius: WatchMetrics.platterCorner, style: .continuous)
                                    .stroke(
                                        WatchTheme.glassSpecular,
                                        style: StrokeStyle(lineWidth: 1, dash: [4, 3])
                                    )
                            )
                    )
            }

            HStack(spacing: WatchMetrics.pair) {
                Spacer(minLength: 0)
                Image(systemName: "clock")
                    .font(.system(size: 12, weight: .semibold))
                    .foregroundStyle(isFailed ? WatchTheme.coral : WatchTheme.amber)

                if isFailed {
                    Text("Not sent")
                        .watchFont(.glance, weight: .semibold)
                        .foregroundStyle(WatchTheme.coral)
                    Text("·")
                        .watchFont(.glance)
                        .foregroundStyle(WatchTheme.soft)
                    Button {
                        if let commandId = message.commandId {
                            store.retryQueuedMessage(commandId: commandId)
                        } else {
                            store.openVoiceInput(for: session.cascadeId)
                        }
                    } label: {
                        Text("Send again")
                            .watchFont(.glance, weight: .semibold)
                            .foregroundStyle(WatchTheme.ink)
                            .underline()
                    }
                    .buttonStyle(.plain)
                    .accessibilityIdentifier("watch.chat.sendAgain")
                } else {
                    Text("Queued")
                        .watchFont(.glance, weight: .semibold)
                        .foregroundStyle(WatchTheme.amber)
                    Text("· \(reason)")
                        .watchFont(.glance)
                        .foregroundStyle(WatchTheme.soft)
                        .lineLimit(1)
                }
            }
            .accessibilityIdentifier(isFailed ? "watch.chat.failedTail" : "watch.chat.queuedTail")
        }
    }

    // MARK: - Artifact Row, Diff Pill & Reply Row

    private func artifactCard(_ artifact: WatchArtifactSummarySnapshot) -> some View {
        let tone: WatchIconTone = (artifact.primaryAction == .proceed) ? .blue : .neutral
        return WatchRow(
            title: artifact.title,
            action: {
                store.navigationPath.append(.artifact(cascadeId: session.cascadeId))
            },
            lead: {
                WatchMark.tile("doc.text.fill", tone: tone)
            },
            subtitle: {
                Text(artifact.pointsCountLabel)
                    .watchFont(.glance)
                    .foregroundStyle(WatchTheme.soft)
            },
            trailing: {
                Image(systemName: "chevron.right")
                    .font(.system(size: 12, weight: .semibold))
                    .foregroundStyle(WatchTheme.soft)
            }
        )
        .accessibilityIdentifier("watch.chat.artifactCard")
    }

    private func diffSummaryPill(_ changes: WatchChangesSnapshot) -> some View {
        Button {
            store.navigationPath.append(.changes(cascadeId: session.cascadeId))
        } label: {
            HStack(spacing: WatchMetrics.pair) {
                WatchDiffStatsLabel(
                    additions: changes.totalAdditions,
                    deletions: changes.totalDeletions
                )
                Text("· \(changes.totalFiles) \(changes.totalFiles == 1 ? "file" : "files")")
                    .watchFont(.glance)
                    .foregroundStyle(WatchTheme.soft)
                    .lineLimit(1)
            }
            .padding(.horizontal, WatchMetrics.padding)
            .padding(.vertical, WatchMetrics.sibling)
            .background(
                Capsule()
                    .fill(WatchTheme.platter)
            )
        }
        .buttonStyle(WatchTactileButtonStyle())
        .accessibilityIdentifier("watch.chat.diffPill")
    }

    private var replyByVoiceRow: some View {
        WatchRow(
            title: "Reply by voice",
            action: {
                store.openVoiceInput(for: session.cascadeId)
            },
            lead: {
                WatchMark.tile("mic", tone: .neutral)
            },
            subtitle: {
                Text("Speak a follow-up")
                    .watchFont(.glance)
                    .foregroundStyle(WatchTheme.soft)
            },
            trailing: {
                Image(systemName: "chevron.right")
                    .font(.system(size: 12, weight: .semibold))
                    .foregroundStyle(WatchTheme.soft)
            }
        )
        .accessibilityIdentifier("watch.chat.voiceFab")
    }
}
