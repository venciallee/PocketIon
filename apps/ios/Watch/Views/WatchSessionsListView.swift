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

                if store.snapshot.sessions.isEmpty {
                    emptyStateCard
                        .padding(.horizontal, WatchMetrics.listHorizontalInset)
                        .padding(.top, WatchMetrics.listStackGap)
                        .padding(.bottom, WatchMetrics.scrollBottomClearanceList)
                } else {
                    LazyVStack(spacing: WatchMetrics.listStackGap) {
                        ForEach(store.snapshot.sessions) { session in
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

    /// Single cohesive `30pt` Liquid Glass capsule (`144`) exposing both `watch.home.devicesButton`
    /// and `watch.home.activeDeviceLabel` cleanly with zero visual seam.
    private var deviceSwitcherGlassPill: some View {
        let statusColor = store.snapshot.activeDeviceOnline
            ? WatchTheme.slotEmerald
            : WatchTheme.slotCoralGlyph

        return HStack(spacing: 0) {
            Button {
                WatchHaptics.click()
                store.navigationPath.append(.devices)
            } label: {
                Circle()
                    .fill(statusColor)
                    .frame(width: WatchMetrics.glassPillDotSize, height: WatchMetrics.glassPillDotSize)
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
                Text(store.snapshot.activeDeviceName)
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
