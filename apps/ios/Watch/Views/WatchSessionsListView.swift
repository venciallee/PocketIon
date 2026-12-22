import SwiftUI
import AntigravityData

/// Screen `W01_SESSIONS`: Watch v4 Agents Home built on `WatchFrame`, `WatchRow`, `WatchCard`, and `WatchMark`.
public struct WatchSessionsListView: View {
    @Bindable public var store: WatchAppStore

    public init(store: WatchAppStore) {
        self.store = store
    }

    public var body: some View {
        WatchFrame(title: "Agents") {
            deviceSwitcherGlassPill
        } rightControl: {
            WatchGlassCircleButton(
                systemName: "mic",
                accessibilityLabel: "New request by voice",
                accessibilityId: "watch.home.voiceButton"
            ) {
                store.openNewVoiceTask()
            }
        } bodyContent: {
            let sessions = store.displayedSessions
            if sessions.isEmpty {
                emptyStateCard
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

    // MARK: - Top Control Pill

    private var deviceSwitcherGlassPill: some View {
        let awaitingSync = store.isAwaitingInitialSync
        let link = store.homeLinkState
        let labelText = awaitingSync
            ? "Syncing…"
            : (link.topChipLabel ?? store.snapshot.activeDeviceName)
        let statusColor: Color = {
            if awaitingSync {
                return WatchTheme.blue
            }
            return store.snapshot.activeDeviceOnline
                ? WatchTheme.emerald
                : WatchTheme.coral
        }()

        return HStack(spacing: 0) {
            Button {
                store.navigationPath.append(.devices)
            } label: {
                Group {
                    if !awaitingSync, let symbolName = link.topChipSymbolName {
                        Image(systemName: symbolName)
                            .font(.system(size: 13, weight: .semibold))
                            .foregroundStyle(WatchTheme.coral)
                    } else {
                        WatchMark.dot(statusColor, size: 7)
                    }
                }
                .padding(.leading, WatchMetrics.shapeEdge)
                .padding(.trailing, WatchMetrics.pair)
                .frame(height: WatchMetrics.control)
            }
            .buttonStyle(.plain)
            .accessibilityLabel("Devices")
            .accessibilityIdentifier("watch.home.devicesButton")

            Button {
                store.navigationPath.append(.devices)
            } label: {
                Text(labelText)
                    .watchFont(.act, weight: .semibold)
                    .foregroundStyle(WatchTheme.ink)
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
        if session.status == .done {
            return .done
        }
        let hasQueued = !store.localQueuedMessages(for: session.cascadeId).isEmpty || session.latestQueuedBubble != nil
        if hasQueued {
            return .cached(hasPendingApproval: false)
        }
        let sessionLink = store.linkState(for: session)
        if !sessionLink.isOk {
            return .cached(hasPendingApproval: session.status == .waitingApproval)
        }
        switch session.status {
        case .waitingApproval:
            return .waitingApproval
        case .running:
            return .running(isAnimated: !store.isVerificationMode)
        case .done:
            return .done
        case .error:
            return .error
        case .idle:
            return .idle
        }
    }

    @ViewBuilder
    private func sessionSubtitleView(for session: WatchSessionSnapshot) -> some View {
        let localQueued = store.localQueuedMessages(for: session.cascadeId).last
        let snapshotQueued = session.latestQueuedBubble
        let sessionLink = store.linkState(for: session)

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
        } else if !sessionLink.isOk && session.status != .done {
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
                Text("Cached · \(store.cachedAgeLabel())")
                    .watchFont(.glance)
                    .foregroundStyle(WatchTheme.soft)
            }
        } else {
            switch session.status {
            case .waitingApproval:
                Text(session.statusSubtitle.isEmpty ? "Needs approval" : session.statusSubtitle)
                    .watchFont(.glance)
                    .foregroundStyle(WatchTheme.amber)
            case .running:
                Text(session.statusSubtitle.isEmpty ? "Running" : session.statusSubtitle)
                    .watchFont(.glance)
                    .foregroundStyle(WatchTheme.soft)
            case .done:
                if session.additions > 0 || session.deletions > 0 {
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
                    Text(session.statusSubtitle.isEmpty ? "Done" : session.statusSubtitle)
                        .watchFont(.glance)
                        .foregroundStyle(WatchTheme.soft)
                }
            case .error:
                Text(session.statusSubtitle.isEmpty ? "Needs attention" : session.statusSubtitle)
                    .watchFont(.glance)
                    .foregroundStyle(WatchTheme.coral)
            case .idle:
                Text(session.statusSubtitle.isEmpty ? "Ready" : session.statusSubtitle)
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

    // MARK: - Empty / Awaiting Sync Card (`WatchMessageCard`)

    private var emptyStateCard: some View {
        let isUnpairedOnPhone = store.hasSyncedFromPhone && store.snapshot.devices.isEmpty
        let titleText: String = {
            if !store.hasSyncedFromPhone { return "Waiting for iPhone" }
            if isUnpairedOnPhone { return "Sign in on iPhone" }
            return "No active agents"
        }()
        let bodyText: String = {
            if !store.hasSyncedFromPhone {
                if store.phoneNeedsUnlockAfterReboot {
                    return "Unlock your paired iPhone once to reconnect PocketIon."
                }
                if store.isWatchSessionActivated && !store.isCompanionAppInstalled {
                    return "Install the matching PocketIon app on iPhone to sync."
                }
                return "Open PocketIon on iPhone to sync hosts and sessions."
            }
            if isUnpairedOnPhone {
                return "Open PocketIon on iPhone to sign in or pair a desktop host."
            }
            return "Tap the mic above to start a task, or open PocketIon on iPhone."
        }()

        return WatchMessageCard(
            heading: titleText,
            message: bodyText,
            buttonTitle: "Sync now",
            buttonAccessibilityId: "watch.home.syncNow",
            buttonAction: {
                store.requestRefreshFromPhone(userInitiated: true)
            }
        )
    }
}
