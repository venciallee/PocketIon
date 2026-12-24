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
            let needsFreshTail = resolvedSession == nil
                || resolvedSession?.status == .running
                || resolvedSession?.status == .waitingApproval
                || Date().timeIntervalSince(store.lastSnapshotAppliedAt) >= 5.0
            if needsFreshTail {
                store.requestRefreshFromPhone(
                    userInitiated: false,
                    allowColdWakeRetry: false,
                    focusCascadeId: cascadeId
                )
            }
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
    /// Starts without an edge: a position tied to one ignores the first move to an offset.
    @State private var scrollPosition = ScrollPosition()
    @State private var place = WatchScrollPlace()
    @State private var lastSeenMessageId: String?
    @State private var isOpening = true
    @State private var lastReplyTop: CGFloat?

    private struct OpeningStep: Equatable {
        var isLoaded: Bool
        var top: CGFloat?
    }

    /// Long enough for a page of messages to be laid out.
    private static let openingSettleTime: Duration = .milliseconds(300)

    private var sessionLinkState: WatchLinkState {
        store.linkState(for: session)
    }

    private var renderedMessages: [WatchChatBubbleItem] {
        store.displayedMessages(for: session)
    }

    private var transcript: WatchTranscript? {
        store.transcripts[session.cascadeId]
    }

    /// Messages that arrived below while the user was reading further up.
    private var unseenCount: Int {
        guard !place.isAtEnd, let lastSeenMessageId,
              let seen = renderedMessages.lastIndex(where: { $0.id == lastSeenMessageId }) else { return 0 }
        return renderedMessages.count - 1 - seen
    }

    /// The reply to start reading at. Nil opens at the end: at a command to approve, or at your own message.
    private var openingReplyId: String? {
        guard isOpening, activePendingApproval == nil, let last = renderedMessages.last, !last.isUser else { return nil }
        return last.id
    }

    /// Your last message, while the conversation has not confirmed it yet.
    private var justSentText: String? {
        guard let last = renderedMessages.last, last.isUser, last.stepIndex == nil else { return nil }
        return last.text
    }

    private var hasNewerPage: Bool { transcript?.hasNewerPage == true }

    private func showLatest() {
        store.showLatestMessages(for: session.cascadeId)
        scrollPosition.scrollTo(edge: .bottom)
    }

    private var scrollBehavior: WatchScrollBehavior {
        WatchScrollBehavior(
            position: $scrollPosition,
            isOpening: $isOpening,
            openingTop: openingReplyId == nil ? nil : lastReplyTop,
            pageAbove: transcript?.lastChange == .earlier ? transcript?.earlierCursor ?? 0 : nil,
            onPlaceChange: { newPlace in
                if newPlace != place {
                    place = newPlace
                    if newPlace.isAtEnd {
                        lastSeenMessageId = renderedMessages.last?.id
                        if hasNewerPage { showLatest() }
                    }
                }
                loadEarlier(from: newPlace)
            },
            onScrollingChange: { store.isChatScrolling = $0 }
        )
    }

    /// Takes the place as an argument: `place` can still hold the previous one right after it is set.
    private func loadEarlier(from place: WatchScrollPlace) {
        guard !isOpening, place.isNearStart else { return }
        store.loadEarlierMessages(for: session.cascadeId)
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
            scrollBehavior: scrollBehavior,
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

                        if let approval = activePendingApproval, transcript?.messages.isEmpty != false {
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
                                    retryDetailButton
                                }
                            }
                        } else {
                            if store.hasEarlierMessages(for: session.cascadeId) {
                                earlierRow
                            }
                            ForEach(renderedMessages) { message in
                                messageRow(message)
                            }
                            if !session.hasHydratedDetails, store.detailFailureByCascadeId[session.cascadeId] != nil,
                               !store.isLoadingSessionDetail(for: session.cascadeId) {
                                retryDetailButton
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
        .onDisappear { store.isChatScrolling = false }
        .onChange(of: store.isPhoneReachable) { _, reachable in
            if reachable {
                store.requestSessionDetailIfNeeded(for: session.cascadeId)
                loadEarlier(from: place)
            }
        }
        .onChange(of: transcript) { old, new in
            if hasNewerPage, place.isAtEnd {
                showLatest()
                return
            }
            // A page of tool steps can add nothing to read. Then nothing scrolls either, so go on from here.
            guard place.isNearStart, let old, let new, old.earlierCursor != new.earlierCursor,
                  old.messages.count == new.messages.count else { return }
            store.loadEarlierMessages(for: session.cascadeId)
        }
        .onChange(of: renderedMessages.last?.id, initial: true) { _, last in
            if place.isAtEnd || isOpening { lastSeenMessageId = last }
        }
        .onChange(of: justSentText) { _, text in
            if text != nil { scrollPosition.scrollTo(edge: .bottom) }
        }
        .task(id: OpeningStep(isLoaded: transcript != nil, top: lastReplyTop)) {
            guard transcript != nil, (try? await Task.sleep(for: Self.openingSettleTime)) != nil else { return }
            isOpening = false
        }
        .onChange(of: isOpening) { loadEarlier(from: place) }
        .overlay(alignment: .bottom) {
            if unseenCount > 0 || hasNewerPage { newMessagesPill }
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

    /// Same height in every state, so messages below never move when it changes.
    private var earlierRow: some View {
        let load = store.earlierLoads[session.cascadeId]
        return Group {
            if case .failed(let failure) = load {
                Button {
                    store.loadEarlierMessages(for: session.cascadeId, isRetry: true)
                } label: {
                    Text(WatchAppStore.retryLabel(for: failure))
                        .watchFont(.glance, weight: .semibold)
                        .foregroundStyle(WatchTheme.blue)
                }
                .buttonStyle(.plain)
                .accessibilityIdentifier("watch.chat.retryEarlier")
            } else if !store.canReachPhone {
                Text("Earlier ones need iPhone")
                    .accessibilityIdentifier("watch.chat.earlierNeedsPhone")
            } else if load == .loading {
                HStack(spacing: WatchMetrics.pair) {
                    ProgressView()
                        .tint(WatchTheme.soft)
                        .fixedSize()
                    Text("Loading earlier…")
                }
                .accessibilityElement(children: .combine)
                .accessibilityIdentifier("watch.chat.loadingEarlier")
            } else {
                Color.clear
            }
        }
        .watchFont(.glance)
        .foregroundStyle(WatchTheme.soft)
        .lineLimit(1)
        .minimumScaleFactor(0.8)
        .frame(maxWidth: .infinity, alignment: .leading)
        .frame(height: WatchMetrics.control)
    }

    private var newMessagesPill: some View {
        Button(action: showLatest) {
            Label(hasNewerPage ? "Latest" : "\(unseenCount) new", systemImage: "arrow.down")
                .watchFont(.glance, weight: .semibold)
                .foregroundStyle(WatchTheme.ink)
                .padding(.horizontal, WatchMetrics.padding)
                .padding(.vertical, WatchMetrics.sibling)
                .background(WatchTheme.platterPressed, in: .capsule)
                .background(.black, in: .capsule)
        }
        .buttonStyle(WatchTactileButtonStyle())
        .padding(.bottom, activePendingApproval == nil ? WatchMetrics.pair : WatchMetrics.button + WatchMetrics.padding * 2)
        .accessibilityIdentifier("watch.chat.newMessages")
    }

    private var retryDetailButton: some View {
        Button {
            store.requestSessionDetailIfNeeded(for: session.cascadeId, force: true)
        } label: {
            Text(WatchAppStore.retryLabel(for: store.detailFailureByCascadeId[session.cascadeId]))
                .watchFont(.glance, weight: .semibold)
                .foregroundStyle(WatchTheme.blue)
        }
        .buttonStyle(.plain)
        .accessibilityIdentifier("watch.chat.retryDetail")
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
                .background {
                    if message.id == openingReplyId {
                        Color.clear.onGeometryChange(for: CGFloat.self) {
                            $0.frame(in: .named(WatchScrollBehavior.contentSpace)).minY
                        } action: {
                            lastReplyTop = $0
                        }
                    }
                }
            if message.isTruncated {
                WatchQuietLink(
                    "Full reply on iPhone",
                    systemName: "iphone",
                    accessibilityId: "watch.chat.fullReply"
                ) {
                    store.openOnPhone(cascadeId: session.cascadeId, target: .chat)
                }
            }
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
