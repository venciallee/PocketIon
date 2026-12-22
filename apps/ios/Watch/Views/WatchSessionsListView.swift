import SwiftUI
import AntigravityData

/// Screen `W01_SESSIONS` (Board `144` · Watch v2 Agents):
/// Ambient OLED canvas, Liquid Glass top bar (host status pill + voice circle), and translucent session platters
/// featuring the unified PocketIon open-ring + prompt mark (`WatchPocketIonMark`).
public struct WatchSessionsListView: View {
    @Bindable public var store: WatchAppStore

    public init(store: WatchAppStore) {
        self.store = store
    }

    public var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 0) {
                topActionBar

                let sessions = store.displayedSessions
                if sessions.isEmpty {
                    emptyStateCard
                        .padding(.horizontal, WatchMetrics.listHorizontalInset)
                        .padding(.top, WatchMetrics.listStackGap)
                        .padding(.bottom, WatchMetrics.scrollBottomClearanceList)
                } else {
                    LazyVStack(spacing: WatchMetrics.listStackGap) {
                        ForEach(sessions) { session in
                            sessionRowCard(session)
                        }
                    }
                    .padding(.horizontal, WatchMetrics.listHorizontalInset)
                    .padding(.top, WatchMetrics.listStackGap)
                    .padding(.bottom, WatchMetrics.scrollBottomClearanceList)
                }
            }
        }
        .contentMargins(.vertical, 0, for: .scrollContent)
        .overlay(alignment: .topLeading) {
            // Compact watchOS clock-band title opposite the system clock (keeps rows above the fold).
            Text("Agents")
                .font(WatchTypography.pageEyebrow)
                .foregroundStyle(WatchTheme.v2InkSecondary)
                .lineLimit(1)
                .padding(.leading, WatchMetrics.chromeHorizontalInset)
                .padding(.top, WatchMetrics.topBarTopOffset)
                .allowsHitTesting(false)
        }
        .watchBackdrop()
        .ignoresSafeArea(.container, edges: [.top, .bottom])
        .toolbar(.hidden, for: .automatic)
    }

    // MARK: - Top Liquid Glass Action Bar (`144`: `[ ● MacBook ]` + `( 🎤 )`)

    private var topActionBar: some View {
        WatchTopChromeBar(
            topInset: WatchMetrics.topSafeInsetWithRightChrome,
            horizontalInset: WatchMetrics.chromeHorizontalInset
        ) {
            deviceSwitcherGlassPill
        } trailing: {
            WatchGlassCircleButton(
                systemName: "mic",
                accessibilityLabel: "New request by voice",
                accessibilityId: "watch.home.voiceButton"
            ) {
                store.openNewVoiceTask()
            }
        }
    }

    /// Single cohesive `30pt` Liquid Glass capsule (`144` & `v2-watch-home-*`) naming the exact broken link
    /// (`No iPhone` / `No network` / coral host dot) without adding a banner above the fold.
    private var deviceSwitcherGlassPill: some View {
        let awaitingSync = store.isAwaitingInitialSync
        let link = store.homeLinkState
        let labelText = awaitingSync
            ? "Syncing…"
            : (link.topChipLabel ?? store.snapshot.activeDeviceName)
        let statusColor: Color = {
            if awaitingSync {
                return WatchTheme.slotIonBlue
            }
            return store.snapshot.activeDeviceOnline
                ? WatchTheme.slotEmerald
                : WatchTheme.slotCoralGlyph
        }()

        return HStack(spacing: 0) {
            Button {
                WatchHaptics.click()
                store.navigationPath.append(.devices)
            } label: {
                Group {
                    if !awaitingSync, let symbolName = link.topChipSymbolName {
                        Image(systemName: symbolName)
                            .font(.system(size: 12.5, weight: .semibold))
                            .foregroundStyle(WatchTheme.slotCoralGlyph)
                    } else {
                        Circle()
                            .fill(statusColor)
                            .frame(width: WatchMetrics.glassPillDotSize, height: WatchMetrics.glassPillDotSize)
                    }
                }
                .padding(.leading, WatchMetrics.glassPillHorizontalPadding)
                .padding(.trailing, WatchSpacing.xs)
                .frame(height: WatchMetrics.glassPillHeight)
            }
            .buttonStyle(.plain)
            .accessibilityLabel("Devices")
            .accessibilityIdentifier("watch.home.devicesButton")

            Button {
                WatchHaptics.click()
                store.navigationPath.append(.devices)
            } label: {
                Text(labelText)
                    .font(WatchTypography.glassPill)
                    .foregroundStyle(WatchTheme.v2InkPrimary)
                    .lineLimit(1)
                    .truncationMode(.tail)
                    .padding(.leading, WatchMetrics.glassPillSpacing - WatchSpacing.xs)
                    .padding(.trailing, WatchMetrics.glassPillHorizontalPadding)
                    .frame(height: WatchMetrics.glassPillHeight)
            }
            .buttonStyle(.plain)
            .accessibilityIdentifier("watch.home.activeDeviceLabel")
        }
        .background(WatchGlassCapsuleBackground())
    }

    // MARK: - Session Platter Row (`144`: `54pt`, `r18`, `white 11%`, `24pt` Open-Ring Mark)

    private func sessionRowCard(_ session: WatchSessionSnapshot) -> some View {
        Button {
            WatchHaptics.click()
            store.navigationPath.append(.chat(cascadeId: session.cascadeId))
        } label: {
            WatchPlatterCard(
                cornerRadius: WatchMetrics.platterCornerRadius,
                horizontalPadding: WatchMetrics.sessionRowHorizontalPadding,
                verticalPadding: WatchMetrics.sessionRowVerticalPadding,
                minHeight: WatchMetrics.sessionRowMinHeight
            ) {
                HStack(alignment: .center, spacing: WatchMetrics.rowLeadGap) {
                    WatchPocketIonMark(
                        variant: markVariant(for: session),
                        size: WatchMetrics.markListSize
                    )

                    VStack(alignment: .leading, spacing: WatchSpacing.xxs) {
                        Text(session.title)
                            .font(WatchTypography.rowTitle)
                            .foregroundStyle(WatchTheme.v2InkPrimary)
                            .lineLimit(1)
                            .truncationMode(.tail)

                        sessionSubtitleView(for: session)
                            .lineLimit(1)
                            .truncationMode(.tail)
                    }

                    Spacer(minLength: 0)
                }
            }
        }
        .buttonStyle(WatchTactileButtonStyle())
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
                        .foregroundStyle(WatchTheme.slotCoralGlyph)
                    + Text(" · Send again")
                        .foregroundStyle(WatchTheme.v2InkSecondary)
                )
                .font(WatchTypography.rowSubtitle)
            } else {
                (
                    Text("Queued")
                        .fontWeight(.semibold)
                        .foregroundStyle(WatchTheme.slotAmber)
                    + Text(" · \(queued.rowReason)")
                        .foregroundStyle(WatchTheme.v2InkSecondary)
                )
                .font(WatchTypography.rowSubtitle)
            }
        } else if let queuedBubble = snapshotQueued {
            if queuedBubble.deliveryState == .failed {
                (
                    Text("Not sent")
                        .fontWeight(.semibold)
                        .foregroundStyle(WatchTheme.slotCoralGlyph)
                    + Text(" · Send again")
                        .foregroundStyle(WatchTheme.v2InkSecondary)
                )
                .font(WatchTypography.rowSubtitle)
            } else {
                (
                    Text("Queued")
                        .fontWeight(.semibold)
                        .foregroundStyle(WatchTheme.slotAmber)
                    + Text(" · \(queuedBubble.queuedReason ?? sessionLink.queuedRowSuffix)")
                        .foregroundStyle(WatchTheme.v2InkSecondary)
                )
                .font(WatchTypography.rowSubtitle)
            }
        } else if !sessionLink.isOk && session.status != .done {
            if session.status == .waitingApproval {
                HStack(spacing: 4) {
                    Image(systemName: "lock.fill")
                        .font(.system(size: 10.5, weight: .semibold))
                        .foregroundStyle(WatchTheme.v2InkMuted)
                    Text(lockedApprovalRowLabel(for: sessionLink))
                        .font(WatchTypography.rowSubtitle)
                        .foregroundStyle(WatchTheme.v2InkSecondary)
                }
            } else if case .hostOffline(let hostName) = sessionLink {
                Text("\(hostName) offline")
                    .font(WatchTypography.rowSubtitle)
                    .foregroundStyle(WatchTheme.v2InkMuted)
            } else {
                Text("Cached · \(store.cachedAgeLabel())")
                    .font(WatchTypography.rowSubtitle)
                    .foregroundStyle(WatchTheme.v2InkMuted)
            }
        } else {
            switch session.status {
            case .waitingApproval:
                Text(session.statusSubtitle.isEmpty ? "Needs approval" : session.statusSubtitle)
                    .font(WatchTypography.rowSubtitle)
                    .foregroundStyle(WatchTheme.slotAmber)
            case .running:
                Text(session.statusSubtitle.isEmpty ? "Running" : session.statusSubtitle)
                    .font(WatchTypography.rowSubtitle)
                    .foregroundStyle(WatchTheme.v2InkSecondary)
            case .done:
                if session.additions > 0 || session.deletions > 0 {
                    (
                        Text("Done · ")
                            .foregroundStyle(WatchTheme.v2InkSecondary)
                        + Text("+\(session.additions)")
                            .foregroundStyle(WatchTheme.slotEmerald)
                        + Text(" ")
                            .foregroundStyle(WatchTheme.v2InkSecondary)
                        + Text("\u{2212}\(session.deletions)")
                            .foregroundStyle(WatchTheme.slotCoralGlyph)
                    )
                    .font(WatchTypography.rowSubtitle)
                } else {
                    Text(session.statusSubtitle.isEmpty ? "Done" : session.statusSubtitle)
                        .font(WatchTypography.rowSubtitle)
                        .foregroundStyle(WatchTheme.v2InkSecondary)
                }
            case .error:
                Text(session.statusSubtitle.isEmpty ? "Needs attention" : session.statusSubtitle)
                    .font(WatchTypography.rowSubtitle)
                    .foregroundStyle(WatchTheme.slotCoralGlyph)
            case .idle:
                Text(session.statusSubtitle.isEmpty ? "Ready" : session.statusSubtitle)
                    .font(WatchTypography.rowSubtitle)
                    .foregroundStyle(WatchTheme.v2InkSecondary)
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

    // MARK: - Empty / Awaiting Sync Card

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

        return WatchPlatterCard(
            cornerRadius: WatchMetrics.platterCornerRadius,
            horizontalPadding: WatchMetrics.inlineCardHorizontalPadding,
            verticalPadding: WatchMetrics.inlineCardVerticalPadding
        ) {
            VStack(alignment: .leading, spacing: WatchMetrics.listStackGap) {
                HStack(spacing: WatchMetrics.glassPillSpacing) {
                    WatchAppIconTile(size: WatchMetrics.appIconTileSize)
                    Text(titleText)
                        .font(WatchTypography.rowTitle)
                        .foregroundStyle(WatchTheme.v2InkPrimary)
                        .lineLimit(1)
                }

                Text(bodyText)
                    .font(WatchTypography.metaCompact)
                    .foregroundStyle(WatchTheme.v2InkSecondary)

                WatchPrimaryCTAButton(
                    "Sync now",
                    height: WatchMetrics.compactCTAHeight,
                    enableDoubleTap: false,
                    accessibilityId: "watch.home.syncNow"
                ) {
                    store.requestRefreshFromPhone(userInitiated: true)
                }
                .padding(.top, WatchSpacing.xs)
            }
        }
    }
}
