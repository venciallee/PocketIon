import SwiftUI
import AntigravityData

/// Screen `W01_SESSIONS`: Watch v4 PocketIon Home built on `WatchFrame`, `WatchRow`, `WatchCard`, and `WatchMark`.
public struct WatchSessionsListView: View {
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @Environment(\.accessibilityVoiceOverEnabled) private var voiceOverEnabled
    @Bindable public var store: WatchAppStore

    @State private var lastTapWasInMiddleStrip: Bool = false

    public init(store: WatchAppStore) {
        self.store = store
    }

    public var body: some View {
        WatchFrame(
            title: "PocketIon",
            titleAccessibilityId: "watch.home.title",
            controlRow: {
                homeControlRow
            },
            bodyContent: {
                if !store.canStartVoiceTask {
                    preHostStateCard
                        .padding(.horizontal, WatchMetrics.shapeEdge)
                } else {
                    let sessions = store.displayedSessions
                    if sessions.isEmpty {
                        noActiveAgentsCard
                            .padding(.horizontal, WatchMetrics.shapeEdge)
                    } else {
                        LazyVStack(spacing: WatchMetrics.sibling) {
                            ForEach(sessions) { session in
                                sessionRowCard(session)
                            }
                        }
                        .padding(.horizontal, WatchMetrics.shapeEdge)
                    }
                }
            }
        )
    }

    // MARK: - Top Control Row

    @ViewBuilder
    private var homeControlRow: some View {
        if !store.canStartVoiceTask {
            preHostStatusPill
        } else {
            morphingHostAndVoiceRow
        }
    }

    /// Pre-sync / unpaired status pill (Voice control hidden).
    /// Sync running and Nothing came back share identical geometry for zero layout shift.
    private var preHostStatusPill: some View {
        let isUnpaired = store.hasSyncedFromPhone && store.snapshot.concreteDevices.isEmpty
        let isSyncRunning = !store.hasSyncedFromPhone && store.isInitialSyncRunning
        let isUnreachable = !store.hasSyncedFromPhone && !isSyncRunning && store.homeLinkState == .phoneUnreachable

        let labelText: String = {
            if isUnpaired { return "Not paired" }
            if isSyncRunning { return "Syncing…" }
            if isUnreachable { return "No iPhone" }
            return "Not synced"
        }()

        let dotColor: Color = {
            if isUnpaired { return WatchTheme.coral }
            if isSyncRunning { return WatchTheme.blue }
            return WatchTheme.soft
        }()

        return HStack(spacing: 0) {
            Button {
                store.navigationPath.append(.devices)
            } label: {
                ZStack {
                    if isUnreachable {
                        Image(systemName: "iphone.slash")
                            .font(.system(size: 13, weight: .semibold))
                            .foregroundStyle(WatchTheme.coral)
                    } else {
                        WatchMark.dot(dotColor, size: 7)
                    }
                }
                .frame(width: 16, height: WatchMetrics.control)
                .padding(.leading, WatchMetrics.shapeEdge)
                .padding(.trailing, WatchMetrics.pair)
            }
            .buttonStyle(.plain)
            .accessibilityLabel("Host, \(labelText)")
            .accessibilityIdentifier("watch.home.devicesButton")

            Button {
                store.navigationPath.append(.devices)
            } label: {
                Text(labelText)
                    .watchFont(.act, weight: .semibold)
                    .foregroundStyle(isUnreachable ? WatchTheme.coral : WatchTheme.ink)
                    .lineLimit(1)
                    .truncationMode(.tail)
                    .padding(.leading, WatchMetrics.pair)
                    .padding(.trailing, WatchMetrics.shapeEdge)
                    .frame(height: WatchMetrics.control)
            }
            .buttonStyle(.plain)
            .accessibilityIdentifier("watch.home.activeDeviceLabel")
        }
        .background(WatchGlassCapsuleBackground())
        .frame(maxWidth: .infinity, alignment: .leading)
    }

    /// Morphing Home control row with two shapes: Name out and Settled.
    /// Host icon stays pinned left; mic icon stays pinned right; only widths change.
    private var morphingHostAndVoiceRow: some View {
        let isNameOut = (store.hostControlState.shape == .nameOut)
        let link = store.homeLinkState
        let showsAllHosts = store.snapshot.isShowingAllHosts
        let hostCount = store.snapshot.concreteDevices.count
        let hostLabelText: String = {
            if let broken = link.topChipLabel {
                return broken
            }
            if showsAllHosts {
                return "All hosts"
            }
            return store.snapshot.activeDeviceName
        }()
        let showsChevron = hostCount > 1 && !link.isPhoneLevelBreak
        let widthAnimation = WatchMotion.adaptive(WatchMotion.move, reduceMotion: reduceMotion)
        let hostTextAnimation: Animation = reduceMotion
            ? WatchMotion.fade
            : (isNameOut ? .easeOut(duration: 0.20).delay(0.15) : .easeOut(duration: 0.12))
        let speakTextAnimation: Animation = reduceMotion
            ? WatchMotion.fade
            : (!isNameOut ? .easeOut(duration: 0.20).delay(0.15) : .easeOut(duration: 0.12))

        return GeometryReader { geo in
            let totalWidth = max(WatchMetrics.control * 2 + WatchMetrics.sibling, geo.size.width)
            let circleWidth = WatchMetrics.control
            let gap = WatchMetrics.sibling
            let expandedWidth = max(circleWidth, totalWidth - circleWidth - gap)
            let leftWidth = isNameOut ? min(148, expandedWidth) : circleWidth
            let rightWidth = isNameOut ? circleWidth : expandedWidth

            HStack(spacing: gap) {
                hostControlPill(
                    width: leftWidth,
                    isNameOut: isNameOut,
                    link: link,
                    showsAllHosts: showsAllHosts,
                    hostLabelText: hostLabelText,
                    showsChevron: showsChevron,
                    textAnimation: hostTextAnimation
                )

                if isNameOut && (leftWidth + gap + rightWidth < totalWidth) {
                    Spacer(minLength: 0)
                }

                voiceControlPill(
                    width: rightWidth,
                    isNameOut: isNameOut,
                    textAnimation: speakTextAnimation
                )
            }
            .frame(width: totalWidth, height: WatchMetrics.control, alignment: .leading)
            .animation(widthAnimation, value: isNameOut)
            .simultaneousGesture(
                DragGesture(minimumDistance: 0)
                    .onChanged { value in
                        let x = value.startLocation.x
                        lastTapWasInMiddleStrip = (x > circleWidth && x < totalWidth - circleWidth)
                        if !store.hostControlState.isPointerDown {
                            store.setHomeControlPointerDown(true)
                        }
                    }
                    .onEnded { _ in
                        store.setHomeControlPointerDown(false)
                    }
            )
        }
        .frame(height: WatchMetrics.control)
    }

    @ViewBuilder
    private func hostControlPill(
        width: CGFloat,
        isNameOut: Bool,
        link: WatchLinkState,
        showsAllHosts: Bool,
        hostLabelText: String,
        showsChevron: Bool,
        textAnimation: Animation
    ) -> some View {
        let hostAccessibilityLabel = "Host, \(hostLabelText)"

        if voiceOverEnabled {
            Button {
                store.handleHomeLeftControlTap(isVoiceOverRunning: true, isInMiddleStrip: false)
            } label: {
                HStack(spacing: 0) {
                    hostIconSlot(link: link, showsAllHosts: showsAllHosts)
                        .frame(width: WatchMetrics.control, height: WatchMetrics.control)

                    if isNameOut {
                        hostLabelContent(
                            hostLabelText: hostLabelText,
                            isBrokenPhoneLink: link.isPhoneLevelBreak,
                            showsChevron: showsChevron
                        )
                        .opacity(isNameOut ? 1 : 0)
                        .animation(textAnimation, value: isNameOut)
                    }
                }
                .frame(width: width, height: WatchMetrics.control, alignment: .leading)
                .background(WatchGlassCapsuleBackground())
                .clipShape(Capsule())
            }
            .buttonStyle(WatchTactileButtonStyle())
            .accessibilityLabel(hostAccessibilityLabel)
            .accessibilityIdentifier("watch.home.devicesButton")
        } else {
            HStack(spacing: 0) {
                Button {
                    let middle = lastTapWasInMiddleStrip
                    lastTapWasInMiddleStrip = false
                    store.handleHomeLeftControlTap(isVoiceOverRunning: false, isInMiddleStrip: middle)
                } label: {
                    hostIconSlot(link: link, showsAllHosts: showsAllHosts)
                        .frame(width: WatchMetrics.control, height: WatchMetrics.control)
                }
                .buttonStyle(.plain)
                .accessibilityLabel(hostAccessibilityLabel)
                .accessibilityValue(hostLabelText)
                .accessibilityIdentifier("watch.home.devicesButton")

                if isNameOut {
                    Button {
                        let middle = lastTapWasInMiddleStrip
                        lastTapWasInMiddleStrip = false
                        store.handleHomeLeftControlTap(isVoiceOverRunning: false, isInMiddleStrip: middle)
                    } label: {
                        hostLabelContent(
                            hostLabelText: hostLabelText,
                            isBrokenPhoneLink: link.isPhoneLevelBreak,
                            showsChevron: showsChevron
                        )
                    }
                    .buttonStyle(.plain)
                    .opacity(isNameOut ? 1 : 0)
                    .animation(textAnimation, value: isNameOut)
                    .accessibilityLabel(hostLabelText)
                    .accessibilityIdentifier("watch.home.activeDeviceLabel")
                    .onChange(of: hostLabelText, initial: true) { _, name in
                        store.recordHostNameShown(name)
                    }
                }
            }
            .frame(width: width, height: WatchMetrics.control, alignment: .leading)
            .background(WatchGlassCapsuleBackground())
            .clipShape(Capsule())
        }
    }

    private func hostLabelContent(
        hostLabelText: String,
        isBrokenPhoneLink: Bool,
        showsChevron: Bool
    ) -> some View {
        HStack(spacing: WatchMetrics.pair) {
            Text(hostLabelText)
                .watchFont(.act, weight: .semibold)
                .foregroundStyle(isBrokenPhoneLink ? WatchTheme.coral : WatchTheme.ink)
                .lineLimit(1)
                .truncationMode(.tail)

            if showsChevron {
                Image(systemName: "chevron.down")
                    .font(.system(size: 12, weight: .semibold))
                    .foregroundStyle(WatchTheme.soft)
            }
        }
        .padding(.trailing, WatchMetrics.shapeEdge)
        .frame(maxWidth: .infinity, minHeight: WatchMetrics.control, alignment: .leading)
    }

    private func hostIconSlot(link: WatchLinkState, showsAllHosts: Bool) -> some View {
        let iconName: String = {
            if let brokenSymbol = link.topChipSymbolName {
                return brokenSymbol
            }
            if showsAllHosts {
                return "square.stack.3d.up"
            }
            return store.snapshot.activeDeviceKind.sfSymbolName
        }()
        let iconColor: Color = link.isPhoneLevelBreak ? WatchTheme.coral : WatchTheme.ink
        let dotColor: Color? = {
            if link.isPhoneLevelBreak || showsAllHosts {
                return nil
            }
            return store.snapshot.activeDeviceOnline ? WatchTheme.emerald : WatchTheme.coral
        }()

        return ZStack(alignment: .bottomTrailing) {
            Image(systemName: iconName)
                .font(.system(size: 14, weight: .semibold))
                .foregroundStyle(iconColor)
                .frame(width: 22, height: 22)

            if let dotColor {
                Circle()
                    .fill(dotColor)
                    .frame(width: 6, height: 6)
                    .overlay(
                        Circle()
                            .stroke(Color.black, lineWidth: 1)
                    )
                    .offset(x: 1, y: 1)
            }
        }
    }

    private func voiceControlPill(
        width: CGFloat,
        isNameOut: Bool,
        textAnimation: Animation
    ) -> some View {
        Button {
            let middle = lastTapWasInMiddleStrip
            lastTapWasInMiddleStrip = false
            if !voiceOverEnabled, middle, store.shouldIgnoreHomeMiddleStripTouch() {
                return
            }
            store.openNewVoiceTask()
        } label: {
            ZStack(alignment: .trailing) {
                if !isNameOut {
                    Text("Speak")
                        .watchFont(.act, weight: .semibold)
                        .foregroundStyle(WatchTheme.ink)
                        .lineLimit(1)
                        .padding(.leading, WatchMetrics.padding)
                        .padding(.trailing, WatchMetrics.control)
                        .frame(maxWidth: .infinity, alignment: .leading)
                        .opacity(isNameOut ? 0 : 1)
                        .animation(textAnimation, value: isNameOut)
                }

                Image(systemName: "mic.fill")
                    .font(.system(size: 15, weight: .semibold))
                    .foregroundStyle(WatchTheme.ink)
                    .frame(width: WatchMetrics.control, height: WatchMetrics.control)
            }
            .frame(width: width, height: WatchMetrics.control, alignment: .trailing)
            .background(WatchGlassCapsuleBackground())
            .clipShape(Capsule())
        }
        .buttonStyle(WatchTactileButtonStyle())
        .accessibilityLabel("Speak, new voice task")
        .accessibilityIdentifier("watch.home.voiceButton")
    }

    // MARK: - Session Row (`WatchRow` + `WatchMark`)

    private func sessionRowCard(_ session: WatchSessionSnapshot) -> some View {
        WatchRow(
            title: session.title,
            action: {
                store.navigationPath.append(.chat(cascadeId: session.cascadeId))
            },
            lead: {
                WatchMark.ring(markVariant(for: session), size: 24)
            },
            subtitle: {
                sessionSubtitleView(for: session)
            }
        )
        .accessibilityIdentifier("watch.home.session.\(session.cascadeId)")
    }

    private func markVariant(for session: WatchSessionSnapshot) -> WatchMarkVariant {
        let hasQueued = !store.localQueuedMessages(for: session.cascadeId).isEmpty || session.latestQueuedBubble != nil
        // While a message still waits to be sent, what went on here may be out of date.
        let isConnected = store.linkState(for: session).isOk && (session.status == .done || !hasQueued)
        let state = session.conversationState(isConnected: isConnected)
        if state.hasGreyMark(isConnected: isConnected) {
            return .cached
        }
        switch state {
        case .needsYou:
            return .waitingApproval
        case .running:
            return .running(isAnimated: !store.isVerificationMode)
        case .failed:
            return .error
        case .unread:
            return .done(isUnread: true)
        case .read:
            return session.status == .idle ? .idle : .done()
        case .notConnected:
            return .cached
        }
    }

    private func cleanedSingleHostSubtitle(_ raw: String, session: WatchSessionSnapshot) -> String {
        let trimmed = raw.trimmingCharacters(in: .whitespacesAndNewlines)
        for prefix in ["\(session.hostName) · ", "Cloud · "] where trimmed.hasPrefix(prefix) {
            return String(trimmed.dropFirst(prefix.count))
        }
        return trimmed
    }

    @ViewBuilder
    private func sessionSubtitleView(for session: WatchSessionSnapshot) -> some View {
        let localQueued = store.localQueuedMessages(for: session.cascadeId).last
        let snapshotQueued = session.latestQueuedBubble
        let sessionLink = store.linkState(for: session)
        // Still true without a connection, like a new reply.
        let isUnopenedFailure = session.status == .error && session.hasUnread
        let showsAllHosts = store.snapshot.isShowingAllHosts
        let hostPrefix = session.hostName.trimmingCharacters(in: .whitespacesAndNewlines)

        if let queued = localQueued {
            if queued.state == .failed {
                (
                    Text("Not sent")
                        .fontWeight(.semibold)
                        .foregroundStyle(WatchTheme.coral)
                    + Text(" · Send again")
                        .foregroundStyle(WatchTheme.soft)
                )
                .watchFont(.glance)
            } else {
                (
                    Text("Queued")
                        .fontWeight(.semibold)
                        .foregroundStyle(WatchTheme.amber)
                    + Text(" · \(queued.rowReason)")
                        .foregroundStyle(WatchTheme.soft)
                )
                .watchFont(.glance)
            }
        } else if let queuedBubble = snapshotQueued {
            if queuedBubble.deliveryState == .failed {
                (
                    Text("Not sent")
                        .fontWeight(.semibold)
                        .foregroundStyle(WatchTheme.coral)
                    + Text(" · Send again")
                        .foregroundStyle(WatchTheme.soft)
                )
                .watchFont(.glance)
            } else {
                (
                    Text("Queued")
                        .fontWeight(.semibold)
                        .foregroundStyle(WatchTheme.amber)
                    + Text(" · \(queuedBubble.queuedReason ?? sessionLink.queuedRowSuffix)")
                        .foregroundStyle(WatchTheme.soft)
                )
                .watchFont(.glance)
            }
        } else if !sessionLink.isOk && session.status != .done && !isUnopenedFailure {
            if session.status == .waitingApproval {
                HStack(spacing: WatchMetrics.pair) {
                    Image(systemName: "lock.fill")
                        .font(.system(size: 12, weight: .semibold))
                        .foregroundStyle(WatchTheme.soft)
                    Text(lockedApprovalRowLabel(for: sessionLink))
                        .watchFont(.glance)
                        .foregroundStyle(WatchTheme.soft)
                }
            } else if case .hostOffline(let hostName) = sessionLink {
                Text("\(hostName) offline")
                    .watchFont(.glance)
                    .foregroundStyle(WatchTheme.soft)
            } else {
                WatchCachedText(words: "Cached", snapshot: store.snapshot)
                    .watchFont(.glance)
                    .foregroundStyle(WatchTheme.soft)
            }
        } else {
            let cleanSubtitle = cleanedSingleHostSubtitle(session.statusSubtitle, session: session)
            switch session.status {
            case .waitingApproval:
                let text = (showsAllHosts && !hostPrefix.isEmpty)
                    ? "Approve · \(hostPrefix)"
                    : (cleanSubtitle.isEmpty ? "Approve command" : cleanSubtitle)
                Text(text)
                    .watchFont(.glance)
                    .foregroundStyle(WatchTheme.amber)
            case .running:
                let base = cleanSubtitle.isEmpty
                    ? "\(max(1, session.currentStepIndex)) of \(max(session.currentStepIndex, session.totalSteps))"
                    : cleanSubtitle
                let text = (showsAllHosts && !hostPrefix.isEmpty) ? "\(hostPrefix) · \(base)" : base
                Text(text)
                    .watchFont(.glance)
                    .foregroundStyle(WatchTheme.soft)
            case .done:
                if showsAllHosts && !hostPrefix.isEmpty {
                    Text("\(hostPrefix) · Done")
                        .watchFont(.glance)
                        .foregroundStyle(WatchTheme.soft)
                } else if session.additions > 0 || session.deletions > 0 {
                    (
                        Text("Done · ")
                            .foregroundStyle(WatchTheme.soft)
                        + Text("+\(session.additions)")
                            .foregroundStyle(WatchTheme.emerald)
                        + Text(" ")
                            .foregroundStyle(WatchTheme.soft)
                        + Text("\u{2212}\(session.deletions)")
                            .foregroundStyle(WatchTheme.coral)
                    )
                    .watchFont(.glance)
                } else {
                    Text(cleanSubtitle.isEmpty ? "Done" : cleanSubtitle)
                        .watchFont(.glance)
                        .foregroundStyle(WatchTheme.soft)
                }
            case .error:
                let base = cleanSubtitle.isEmpty ? "Failed" : cleanSubtitle
                let text = (showsAllHosts && !hostPrefix.isEmpty) ? "\(hostPrefix) · \(base)" : base
                Text(text)
                    .watchFont(.glance)
                    .foregroundStyle(isUnopenedFailure ? WatchTheme.coral : WatchTheme.soft)
            case .idle:
                let base = cleanSubtitle.isEmpty ? "Ready" : cleanSubtitle
                let text = (showsAllHosts && !hostPrefix.isEmpty) ? "\(hostPrefix) · \(base)" : base
                Text(text)
                    .watchFont(.glance)
                    .foregroundStyle(WatchTheme.soft)
            }
        }
    }

    private func lockedApprovalRowLabel(for link: WatchLinkState) -> String {
        switch link {
        case .hostOffline(let name):
            return "\(name) offline"
        case .phoneUnreachable, .phoneNoNetwork, .ok:
            return "Needs approval"
        }
    }

    // MARK: - Pre-Host & Empty Cards (`WatchMessageCard`)

    private var preHostStateCard: some View {
        let isUnpairedOnPhone = store.hasSyncedFromPhone && store.snapshot.devices.isEmpty
        let heading = isUnpairedOnPhone ? "Sign in on iPhone" : "Waiting for iPhone"
        let message: String = {
            if isUnpairedOnPhone {
                return "Open PocketIon on iPhone to sign in or pair."
            }
            if store.phoneNeedsUnlockAfterReboot {
                return "Unlock your paired iPhone once to reconnect PocketIon."
            }
            if store.isWatchSessionActivated && !store.isCompanionAppInstalled {
                return "Install the matching PocketIon app on iPhone to sync."
            }
            return "Open PocketIon on iPhone to sync."
        }()
        let syncButtonEnabled = isUnpairedOnPhone || !store.isInitialSyncRunning

        return WatchMessageCard(
            heading: heading,
            message: message,
            buttonTitle: "Sync now",
            buttonEnabled: syncButtonEnabled,
            buttonDisabledOpacity: 0.35,
            buttonAccessibilityId: "watch.home.syncNow",
            buttonAction: {
                store.requestRefreshFromPhone(userInitiated: true)
            }
        )
    }

    private var noActiveAgentsCard: some View {
        WatchMessageCard(
            heading: "No active agents",
            message: "Start one by voice."
        )
    }
}
