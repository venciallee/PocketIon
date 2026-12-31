import AntigravityData
import SwiftUI

/// Screen `W02_DEVICES`: which computer Home shows. When the way there is broken, what to do about it.
public struct WatchDevicesView: View {
    @Environment(PageNow.self) private var pageNow: PageNow?
    @Environment(\.watchLanguage) private var language
    @Environment(\.dismiss) private var dismiss
    public let store: WatchAppStore
    public let onBack: () -> Void

    public init(store: WatchAppStore, onBack: @escaping () -> Void) {
        self.store = store
        self.onBack = onBack
    }

    private enum Size {
        static let check: CGFloat = 14
        static let titleGap: CGFloat = 10
        static let away: Double = 0.45
        static let offline: Double = 0.70
        /// Which computer it is matters more than an even list, and the smallest Watches have no room for a long name.
        static var nameLines: Int { WatchTypography.isCompactWatch ? 2 : 1 }
    }

    private var link: WatchLinkState { store.homeLinkState }

    private func handleBack() {
        let hadPath = !store.navigationPath.isEmpty
        onBack()
        if !hadPath {
            dismiss()
        }
    }

    public var body: some View {
        WatchFrame(title: "PocketIon", controlRow: {
            HStack(spacing: 0) {
                WatchGlassCircleButton(
                    systemName: "chevron.left",
                    accessibilityLabel: PocketIonWords.back(language),
                    accessibilityId: "watch.devices.back",
                    action: handleBack
                )
                .zIndex(1)
                Text(PocketIonWords.computers(language))
                    .watchFont(.act, weight: .semibold)
                    .foregroundStyle(WatchTheme.ink)
                    .lineLimit(1)
                    .padding(.leading, Size.titleGap)
                    .frame(maxWidth: .infinity, minHeight: WatchMetrics.touchTarget, alignment: .leading)
                    .contentShape(Rectangle())
                    .onTapGesture(perform: handleBack)
                    .accessibilityAddTraits(.isHeader)
                    .accessibilityIdentifier("watch.devices.title")
            }
        }, bodyContent: {
            VStack(spacing: WatchMetrics.sibling) {
                let computers = store.snapshot.concreteDevices
                if computers.isEmpty {
                    WatchBeforeSyncCard(store: store, accessibilityId: "watch.devices.syncNow")
                } else {
                    if link.isPhoneLevelBreak { helpCard }
                    rows(computers)
                    speakSwitch
                }
            }
            .padding(.horizontal, WatchMetrics.shapeEdge)
        })
        .onAppear {
            if link.isPhoneLevelBreak {
                store.requestRefreshFromPhone(
                    userInitiated: false,
                    allowUnreachableProbe: true,
                    ignoreProbeCooldown: true
                )
            }
        }
    }

    private func ago(_ style: PocketIonTime.Style) -> String? {
        (pageNow ?? PageNow()).ago(store.snapshot.generatedAt, style, language)
    }

    private var helpCard: some View {
        let help = link.helpWords(language) ?? ""
        // How old the rows below are matters only when nothing newer can come.
        let age = link == .phoneUnreachable ? ago(.line).map { PocketIonWords.lastSynced($0, language) } : nil
        return Button {
            store.requestRefreshFromPhone(userInitiated: true)
        } label: {
            VStack(alignment: .leading, spacing: WatchMetrics.pair) {
                HStack(spacing: 7) {
                    if let symbol = link.topChipSymbolName {
                        Image(systemName: symbol)
                            .font(.system(size: 12, weight: .semibold))
                            .foregroundStyle(WatchTheme.coral)
                            .frame(width: 15, height: 15)
                            .accessibilityHidden(true)
                    }
                    Text(link.shortWords(language) ?? "")
                        .watchFont(.act, weight: .semibold)
                        .foregroundStyle(WatchTheme.ink)
                }
                Text([help, age].compactMap { $0 }.joined(separator: language == .english ? " " : ""))
                    .watchFont(.glance)
                    .foregroundStyle(WatchTheme.soft)
                    .fixedSize(horizontal: false, vertical: true)
                    .multilineTextAlignment(.leading)
            }
            .padding(.horizontal, WatchMetrics.padding)
            .padding(.vertical, WatchMetrics.padding)
            .frame(maxWidth: .infinity, alignment: .leading)
        }
        .buttonStyle(WatchPlatterButtonStyle(cornerRadius: WatchMetrics.platterCorner))
        .accessibilityHint(PocketIonWords.syncNow(language))
        .accessibilityIdentifier("watch.devices.diagnosticCard")
    }

    private func rows(_ computers: [WatchDeviceSnapshot]) -> some View {
        VStack(spacing: WatchMetrics.sibling) {
            // Nothing to choose while no computer can be reached.
            if computers.count > 1, !link.isPhoneLevelBreak { allRow(computers) }
            ForEach(computers) { row($0) }
        }
        .opacity(link == .phoneUnreachable ? Size.away : (link == .phoneNoNetwork ? Size.offline : 1))
    }

    /// The only setting of the Watch app. It stands here because this is its only page that isn't about a conversation.
    private var speakSwitch: some View {
        @Bindable var store = store
        return Toggle(isOn: $store.speaksStatus) {
            Text(PocketIonWords.speakStatus(language))
                .watchFont(.act, weight: .semibold)
                .foregroundStyle(WatchTheme.ink)
                .fixedSize(horizontal: false, vertical: true)
        }
        .toggleStyle(WatchRowToggleStyle())
        .accessibilityIdentifier("watch.devices.speakStatus")
    }

    private func allRow(_ computers: [WatchDeviceSnapshot]) -> some View {
        let running = computers.reduce(0) { $0 + $1.runningCount }
        return WatchRow(
            title: PocketIonWords.allComputers(language),
            titleLines: Size.nameLines,
            action: { store.selectAllHosts() },
            lead: { WatchMark.tile(WatchDeviceKind.allHosts.sfSymbolName) },
            subtitle: {
                if running > 0 { line(PocketIonWords.running(running, language), WatchTheme.soft) }
            },
            trailing: { check(store.snapshot.isShowingAllHosts) }
        )
        .accessibilityAddTraits(store.snapshot.isShowingAllHosts ? .isSelected : [])
        .accessibilityIdentifier("watch.devices.row.all")
    }

    private func row(_ device: WatchDeviceSnapshot) -> some View {
        let isChosen = !store.snapshot.isShowingAllHosts && device.id == store.snapshot.activeDeviceId
        let state = state(of: device)
        return WatchRow(
            title: device.name,
            titleLines: Size.nameLines,
            action: { store.selectDevice(device) },
            lead: { WatchMark.tile(device.kind.sfSymbolName) },
            subtitle: { line(state.words, state.color) },
            trailing: { check(isChosen && !link.isPhoneLevelBreak) }
        )
        .disabled(link.isPhoneLevelBreak)
        .accessibilityAddTraits(isChosen ? .isSelected : [])
        .accessibilityIdentifier("watch.devices.row.\(device.id)")
    }

    private func state(of device: WatchDeviceSnapshot) -> (words: String, color: Color) {
        let isCloud = device.kind == .cloud
        switch link {
        case .phoneNoNetwork:
            return (PocketIonWords.cantReach(language), WatchTheme.coral)
        case .phoneUnreachable where isCloud:
            return (PocketIonWords.cloudAlwaysOn(language), WatchTheme.soft)
        case .phoneUnreachable where device.isOnline:
            return (ago(.line).map { PocketIonWords.onlineAgo($0, language) } ?? PocketIonWords.online(language), WatchTheme.soft)
        case .phoneUnreachable:
            return (PocketIonWords.offline(language), WatchTheme.soft)
        case .ok, .hostOffline, .signInNeeded:
            guard device.isOnline else {
                let isRefused = device.needsSignIn == true
                return (isRefused ? PocketIonWords.signInNeeded(language) : PocketIonWords.offline(language), WatchTheme.coral)
            }
            let words = device.runningCount > 0
                ? PocketIonWords.running(device.runningCount, language)
                : (isCloud ? PocketIonWords.cloudAlwaysOn(language) : PocketIonWords.online(language))
            return (words, isCloud ? WatchTheme.soft : WatchTheme.emerald)
        }
    }

    private func line(_ words: String, _ color: Color) -> some View {
        Text(words)
            .watchFont(.glance)
            .foregroundStyle(color)
            .lineLimit(1)
    }

    @ViewBuilder
    private func check(_ isShown: Bool) -> some View {
        if isShown {
            Image(systemName: "checkmark")
                .font(.system(size: Size.check, weight: .semibold))
                .foregroundStyle(WatchTheme.ink)
                .accessibilityHidden(true)
        }
    }
}
