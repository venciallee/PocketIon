import SwiftUI
import AntigravityData

/// Screen `W02_DEVICES` (Board `145` · Watch v2 Devices):
/// Ambient OLED canvas, Liquid Glass `<` + `"Devices"` top bar, translucent `r18` device platters with
/// `30×26` 7-slot tinted capsule badges (Emerald online local · Neutral Cloud · Coral offline) and crisp checkmark.
public struct WatchDevicesView: View {
    @Bindable public var store: WatchAppStore
    public var onBack: () -> Void

    public init(store: WatchAppStore, onBack: @escaping () -> Void) {
        self.store = store
        self.onBack = onBack
    }

    public var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 0) {
                WatchTopChromeBar(
                    title: "Devices",
                    topInset: WatchMetrics.topSafeInsetCompact,
                    horizontalInset: WatchMetrics.chromeHorizontalInset
                ) {
                    WatchGlassCircleButton(
                        systemName: "chevron.left",
                        accessibilityLabel: "Back",
                        accessibilityId: "watch.devices.back",
                        action: onBack
                    )
                }

                let link = store.homeLinkState
                if !store.isAwaitingInitialSync && link.isPhoneLevelBreak {
                    diagnosticCard(for: link)
                        .padding(.horizontal, WatchMetrics.listHorizontalInset)
                        .padding(.top, WatchMetrics.listStackGap)
                }

                if store.snapshot.devices.isEmpty {
                    emptyDevicesCard
                        .padding(.horizontal, WatchMetrics.listHorizontalInset)
                        .padding(.top, WatchMetrics.listStackGap)
                        .padding(.bottom, WatchMetrics.scrollBottomClearanceList)
                } else {
                    if link == .phoneUnreachable {
                        Text("Last synced \(store.cachedAgeLabel())")
                            .font(WatchTypography.metaCompact)
                            .foregroundStyle(WatchTheme.v2InkMuted)
                            .padding(.horizontal, WatchMetrics.contentHorizontalInset)
                            .padding(.top, WatchMetrics.listStackGap)
                            .accessibilityIdentifier("watch.devices.lastSynced")
                    }

                    LazyVStack(spacing: WatchMetrics.listStackGap) {
                        ForEach(store.snapshot.devices) { device in
                            deviceCard(device, link: link)
                        }
                    }
                    .opacity(link == .phoneUnreachable ? 0.45 : (link == .phoneNoNetwork ? 0.70 : 1.0))
                    .padding(.horizontal, WatchMetrics.listHorizontalInset)
                    .padding(.top, WatchMetrics.listStackGap)
                    .padding(.bottom, WatchMetrics.scrollBottomClearanceList)
                }
            }
        }
        .contentMargins(.vertical, 0, for: .scrollContent)
        .watchBackdrop()
        .ignoresSafeArea(.container, edges: [.top, .bottom])
        .navigationBarBackButtonHidden(true)
        .toolbar(.hidden, for: .automatic)
    }

    // MARK: - Connection Diagnostic Card (`v2-watch-devices-no-iphone` / `v2-watch-devices-no-network`)

    private func diagnosticCard(for link: WatchLinkState) -> some View {
        WatchPlatterCard(
            cornerRadius: WatchMetrics.contentCardCornerRadius,
            horizontalPadding: WatchMetrics.inlineCardHorizontalPadding,
            verticalPadding: WatchMetrics.inlineCardVerticalPadding
        ) {
            VStack(alignment: .leading, spacing: WatchSpacing.xs) {
                HStack(spacing: 6) {
                    if let symbol = link.topChipSymbolName {
                        Image(systemName: symbol)
                            .font(.system(size: 13.5, weight: .semibold))
                            .foregroundStyle(WatchTheme.slotCoralGlyph)
                    }
                    Text(link.devicesDiagnosticTitle ?? "iPhone not connected")
                        .font(WatchTypography.voiceTargetTitle)
                        .fontWeight(.bold)
                        .foregroundStyle(WatchTheme.v2InkPrimary)
                        .lineLimit(1)
                        .minimumScaleFactor(0.85)
                }
                Text(link.devicesDiagnosticBody ?? "")
                    .font(WatchTypography.meta)
                    .foregroundStyle(WatchTheme.v2InkSecondary)
                    .fixedSize(horizontal: false, vertical: true)
            }
        }
        .accessibilityIdentifier("watch.devices.diagnosticCard")
    }

    // MARK: - Device Platter Row (`145`: `52pt`, `r18`, `white 11%`, `30×26` Capsule Badge)

    private func deviceCard(_ device: WatchDeviceSnapshot, link: WatchLinkState) -> some View {
        Button {
            WatchHaptics.click()
            store.selectDevice(device)
        } label: {
            WatchPlatterCard(
                cornerRadius: WatchMetrics.platterCornerRadius,
                horizontalPadding: 0,
                verticalPadding: WatchMetrics.sessionRowVerticalPadding,
                minHeight: WatchMetrics.deviceRowMinHeight
            ) {
                HStack(spacing: WatchMetrics.rowLeadGap) {
                    WatchIconBadge(
                        systemName: deviceSymbolName(for: device),
                        tone: deviceBadgeTone(for: device, link: link),
                        size: .standard
                    )

                    VStack(alignment: .leading, spacing: WatchSpacing.xxs) {
                        Text(device.name)
                            .font(WatchTypography.rowTitle)
                            .foregroundStyle(WatchTheme.v2InkPrimary)
                            .lineLimit(1)
                            .truncationMode(.tail)

                        Text(deviceSubtitle(for: device, link: link))
                            .font(WatchTypography.rowSubtitle)
                            .foregroundStyle(deviceSubtitleColor(for: device, link: link))
                            .lineLimit(1)
                            .truncationMode(.tail)
                    }

                    Spacer(minLength: WatchSpacing.xxs)

                    if device.isSelected {
                        Image(systemName: "checkmark")
                            .font(.system(size: WatchMetrics.trailingCheckmarkSize, weight: .bold))
                            .foregroundStyle(WatchTheme.v2InkGlyph)
                    }
                }
                .padding(.leading, WatchMetrics.deviceRowLeadingPadding)
                .padding(.trailing, WatchMetrics.deviceRowTrailingPadding)
            }
        }
        .buttonStyle(WatchTactileButtonStyle())
        .disabled(link.isPhoneLevelBreak)
        .accessibilityIdentifier("watch.devices.row.\(device.id)")
    }

    private func deviceSymbolName(for device: WatchDeviceSnapshot) -> String {
        switch device.kind {
        case .cloud:
            return "cloud.fill"
        case .laptop:
            return "laptopcomputer"
        case .desktop:
            return "desktopcomputer"
        }
    }

    private func deviceBadgeTone(for device: WatchDeviceSnapshot, link: WatchLinkState) -> WatchIconTone {
        if link == .phoneUnreachable {
            return .neutral
        }
        if link == .phoneNoNetwork {
            return .coral
        }
        if !device.isOnline {
            return .coral
        }
        if device.kind == .cloud {
            return .neutral
        }
        return .emerald
    }

    private func deviceSubtitle(for device: WatchDeviceSnapshot, link: WatchLinkState) -> String {
        if link == .phoneUnreachable {
            if device.kind == .cloud {
                return "Always on"
            }
            return device.isOnline ? "Online \(store.cachedAgeLabel())" : device.subtitleText
        }
        if link == .phoneNoNetwork {
            return "Can’t reach"
        }
        if device.isOnline {
            if device.kind == .cloud {
                return device.runningCount > 0 ? device.subtitleText : "Always on"
            }
            return device.runningCount > 0 ? device.subtitleText : "Online"
        }
        return device.subtitleText
    }

    private func deviceSubtitleColor(for device: WatchDeviceSnapshot, link: WatchLinkState) -> Color {
        if link == .phoneUnreachable {
            return WatchTheme.v2InkSecondary
        }
        if link == .phoneNoNetwork {
            return WatchTheme.slotCoralGlyph
        }
        if !device.isOnline {
            return WatchTheme.slotCoralGlyph
        }
        if device.kind == .cloud {
            return WatchTheme.v2InkSecondary
        }
        return WatchTheme.slotEmerald
    }

    // MARK: - Empty Devices Card

    private var emptyDevicesCard: some View {
        WatchPlatterCard(
            cornerRadius: WatchMetrics.platterCornerRadius,
            horizontalPadding: WatchMetrics.inlineCardHorizontalPadding,
            verticalPadding: WatchMetrics.inlineCardVerticalPadding
        ) {
            VStack(alignment: .leading, spacing: WatchMetrics.listStackGap) {
                Text(store.hasSyncedFromPhone ? "No paired devices" : "Waiting for iPhone")
                    .font(WatchTypography.rowTitle)
                    .foregroundStyle(WatchTheme.v2InkPrimary)

                Text(
                    store.hasSyncedFromPhone
                        ? "Sign in or pair a desktop host in PocketIon on iPhone."
                        : "Open PocketIon on iPhone to sync paired hosts and Cloud."
                )
                .font(WatchTypography.metaCompact)
                .foregroundStyle(WatchTheme.v2InkSecondary)

                WatchPrimaryCTAButton(
                    "Sync now",
                    height: WatchMetrics.compactCTAHeight,
                    enableDoubleTap: false
                ) {
                    store.requestRefreshFromPhone(userInitiated: true)
                }
                .padding(.top, WatchSpacing.xs)
            }
        }
    }
}
