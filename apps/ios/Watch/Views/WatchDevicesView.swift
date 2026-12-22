import SwiftUI
import AntigravityData

/// Screen `W02_DEVICES`: Watch v4 Devices built on `WatchFrame`, `WatchRow`, `WatchCard`, and `WatchMark`.
public struct WatchDevicesView: View {
    @Bindable public var store: WatchAppStore
    public var onBack: () -> Void

    public init(store: WatchAppStore, onBack: @escaping () -> Void) {
        self.store = store
        self.onBack = onBack
    }

    public var body: some View {
        let link = store.homeLinkState

        WatchFrame(title: "Devices") {
            WatchGlassCircleButton(
                systemName: "chevron.left",
                accessibilityLabel: "Back",
                accessibilityId: "watch.devices.back",
                action: onBack
            )
        } bodyContent: {
            VStack(alignment: .leading, spacing: WatchMetrics.sibling) {
                if !store.isAwaitingInitialSync && link.isPhoneLevelBreak {
                    diagnosticCard(for: link)
                        .padding(.horizontal, WatchMetrics.shapeEdge)
                }

                if store.snapshot.devices.isEmpty {
                    emptyDevicesCard
                        .padding(.horizontal, WatchMetrics.shapeEdge)
                } else {
                    if link == .phoneUnreachable {
                        Text("Last synced \(store.cachedAgeLabel())")
                            .watchFont(.glance)
                            .foregroundStyle(WatchTheme.soft)
                            .padding(.horizontal, WatchMetrics.wordEdge)
                            .accessibilityIdentifier("watch.devices.lastSynced")
                    }

                    LazyVStack(spacing: WatchMetrics.sibling) {
                        ForEach(store.snapshot.devices) { device in
                            deviceCard(device, link: link)
                        }
                    }
                    .opacity(link == .phoneUnreachable ? 0.45 : (link == .phoneNoNetwork ? 0.70 : 1.0))
                    .padding(.horizontal, WatchMetrics.shapeEdge)
                }
            }
        }
    }

    // MARK: - Connection Diagnostic Card

    private func diagnosticCard(for link: WatchLinkState) -> some View {
        WatchMessageCard(
            heading: link.devicesDiagnosticTitle ?? "iPhone not connected",
            message: link.devicesDiagnosticBody ?? "",
            iconSystemName: link.topChipSymbolName,
            iconColor: WatchTheme.coral
        )
        .accessibilityIdentifier("watch.devices.diagnosticCard")
    }

    // MARK: - Device Row (`WatchRow` + `WatchMark.tile`)

    private func deviceCard(_ device: WatchDeviceSnapshot, link: WatchLinkState) -> some View {
        WatchRow(
            title: device.name,
            action: {
                store.selectDevice(device)
            },
            lead: {
                WatchMark.tile(
                    deviceSymbolName(for: device),
                    tone: deviceBadgeTone(for: device, link: link)
                )
            },
            subtitle: {
                Text(deviceSubtitle(for: device, link: link))
                    .watchFont(.glance)
                    .foregroundStyle(deviceSubtitleColor(for: device, link: link))
            },
            trailing: {
                if device.isSelected {
                    Image(systemName: "checkmark")
                        .font(.system(size: 14, weight: .bold))
                        .foregroundStyle(WatchTheme.ink)
                }
            }
        )
        .disabled(link.isPhoneLevelBreak)
        .accessibilityIdentifier("watch.devices.row.\(device.id)")
    }

    private func deviceSymbolName(for device: WatchDeviceSnapshot) -> String {
        switch device.kind {
        case .allHosts: return "square.stack.3d.up"
        case .cloud: return "cloud.fill"
        case .laptop: return "laptopcomputer"
        case .desktop: return "desktopcomputer"
        }
    }

    private func deviceBadgeTone(for device: WatchDeviceSnapshot, link: WatchLinkState) -> WatchIconTone {
        if link == .phoneUnreachable {
            return .neutral
        }
        if link == .phoneNoNetwork || !device.isOnline {
            return .coral
        }
        return (device.kind == .cloud || device.kind == .allHosts) ? .neutral : .emerald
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
            if device.kind == .allHosts {
                return device.runningCount > 0 ? "\(device.runningCount) running" : "Online"
            }
            if device.kind == .cloud {
                return device.runningCount > 0 ? device.subtitleText : "Always on"
            }
            return device.runningCount > 0 ? device.subtitleText : "Online"
        }
        return device.subtitleText
    }

    private func deviceSubtitleColor(for device: WatchDeviceSnapshot, link: WatchLinkState) -> Color {
        if link == .phoneUnreachable {
            return WatchTheme.soft
        }
        if link == .phoneNoNetwork || !device.isOnline {
            return WatchTheme.coral
        }
        return (device.kind == .cloud || device.kind == .allHosts) ? WatchTheme.soft : WatchTheme.emerald
    }

    // MARK: - Empty Devices Card

    private var emptyDevicesCard: some View {
        WatchMessageCard(
            heading: store.hasSyncedFromPhone ? "No paired devices" : "Waiting for iPhone",
            message: store.hasSyncedFromPhone
                ? "Sign in or pair a desktop host in PocketIon on iPhone."
                : "Open PocketIon on iPhone to sync paired hosts and Cloud.",
            buttonTitle: "Sync now",
            buttonAction: {
                store.requestRefreshFromPhone(userInitiated: true)
            }
        )
    }
}
