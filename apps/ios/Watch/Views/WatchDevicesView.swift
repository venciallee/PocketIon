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
                if !store.isInitialSyncRunning && link.isPhoneLevelBreak {
                    diagnosticCard(for: link)
                        .padding(.horizontal, WatchMetrics.shapeEdge)
                }

                let concreteDevices = store.snapshot.concreteDevices
                if concreteDevices.isEmpty {
                    emptyDevicesCard
                        .padding(.horizontal, WatchMetrics.shapeEdge)
                } else {
                    if link == .phoneUnreachable {
                        WatchCachedText(words: "Last synced", snapshot: store.snapshot, separator: " ")
                            .watchFont(.glance)
                            .foregroundStyle(WatchTheme.soft)
                            .padding(.horizontal, WatchMetrics.wordEdge)
                            .accessibilityIdentifier("watch.devices.lastSynced")
                    }

                    LazyVStack(spacing: WatchMetrics.sibling) {
                        if concreteDevices.count >= 2 {
                            allHostsRow(concreteDevices: concreteDevices, link: link)
                        }

                        ForEach(concreteDevices) { device in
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

    // MARK: - All Hosts Row (`watch.devices.row.all`)

    private func allHostsRow(concreteDevices: [WatchDeviceSnapshot], link: WatchLinkState) -> some View {
        let onlineCount = concreteDevices.filter(\.isOnline).count
        let totalCount = concreteDevices.count
        let subtitle: String = {
            if link == .phoneUnreachable {
                return "Cached"
            }
            if link == .phoneNoNetwork {
                return "Can’t reach"
            }
            return "\(onlineCount) of \(totalCount) online"
        }()
        let subtitleColor: Color = {
            if link == .phoneUnreachable { return WatchTheme.soft }
            if link == .phoneNoNetwork || onlineCount == 0 { return WatchTheme.coral }
            return WatchTheme.soft
        }()

        return WatchRow(
            title: "All hosts",
            action: {
                store.selectAllHosts()
            },
            lead: {
                WatchMark.tile(
                    "square.stack.3d.up",
                    tone: (link == .phoneNoNetwork || onlineCount == 0) ? .coral : .neutral
                )
            },
            subtitle: {
                WatchCachedText(
                    words: subtitle,
                    snapshot: store.snapshot,
                    separator: " ",
                    showsAge: link == .phoneUnreachable
                )
                .watchFont(.glance)
                .foregroundStyle(subtitleColor)
            },
            trailing: {
                if store.snapshot.isShowingAllHosts {
                    Image(systemName: "checkmark")
                        .font(.system(size: 14, weight: .bold))
                        .foregroundStyle(WatchTheme.ink)
                }
            }
        )
        .disabled(link.isPhoneLevelBreak)
        .accessibilityIdentifier("watch.devices.row.all")
    }

    // MARK: - Device Row (`WatchRow` + `WatchMark.tile`)

    private func deviceCard(_ device: WatchDeviceSnapshot, link: WatchLinkState) -> some View {
        let isIndividuallySelected = (!store.snapshot.isShowingAllHosts) && device.isSelected
        return WatchRow(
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
                WatchCachedText(
                    words: deviceSubtitle(for: device, link: link),
                    snapshot: store.snapshot,
                    separator: " ",
                    showsAge: link == .phoneUnreachable && device.kind != .cloud && device.isOnline
                )
                .watchFont(.glance)
                .foregroundStyle(deviceSubtitleColor(for: device, link: link))
            },
            trailing: {
                if isIndividuallySelected {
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
            return device.isOnline ? "Online" : device.subtitleText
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
            heading: store.hasSyncedFromPhone ? "Sign in on iPhone" : "Waiting for iPhone",
            message: store.hasSyncedFromPhone
                ? "Open PocketIon on iPhone to sign in or pair."
                : "Open PocketIon on iPhone to sync.",
            buttonTitle: "Sync now",
            buttonEnabled: !store.isInitialSyncRunning,
            buttonDisabledOpacity: 0.35,
            buttonAction: {
                store.requestRefreshFromPhone(userInitiated: true)
            }
        )
    }
}
