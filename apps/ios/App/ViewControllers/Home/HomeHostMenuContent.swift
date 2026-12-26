import SwiftUI
import AntigravityData

/// What the Home host menu shows. A change to any of these values replaces an open menu.
struct HomeHostMenuSnapshot: Equatable {
    struct Host: Equatable, Identifiable {
        let id: String
        let target: AgentsHostFilterScope
        let title: String
        let subtitle: String?
        let accessibilityLabel: String
        let isOnline: Bool
        let isSyncDelayed: Bool
        let isSelected: Bool
    }

    struct Offline: Equatable {
        let hint: String
        let hostName: String
        let needsGoogleSignIn: Bool
    }

    let isPaired: Bool
    /// Set while the selected host is offline.
    let offline: Offline?
    /// Set while the selected host is late: its last check failed.
    let isLate: Bool
    let isAllHostsSelected: Bool
    let isCloudSelected: Bool
    let hosts: [Host]
    let language: AppLanguage
    let isDark: Bool
    let displayScale: CGFloat
}

/// Rows of the Home host menu, compared by `snapshot`. Use with `.equatable()`.
///
/// Home re-evaluates on every host update and hands its children new closures each time. Building the rows inline
/// replaced the open `UIMenu` on each update, and a tap that landed during a replacement was dropped. See
/// `ChatOverflowMenuContent` for the same fix in chat.
struct HomeHostMenuContent: View, Equatable {
    let snapshot: HomeHostMenuSnapshot
    let onSelect: (AgentsHostFilterScope) -> Void
    let onPair: () -> Void
    let onGoogleSignIn: () -> Void
    let onReconnect: () -> Void
    let onRetry: () -> Void

    nonisolated static func == (lhs: Self, rhs: Self) -> Bool {
        lhs.snapshot == rhs.snapshot
    }

    var body: some View {
        let lang = snapshot.language
        if !snapshot.isPaired {
            Section {
                Button(action: onPair) {
                    Label(lang.t("Pair Mac / Cloud Host...", "配对 Mac / 云端主机..."), systemImage: "qrcode.viewfinder")
                }
            }
        } else if let offline = snapshot.offline {
            Section {
                if offline.needsGoogleSignIn {
                    Button(action: onGoogleSignIn) {
                        Label(
                            lang.t("Sign in with Google", "重新登录 Google"),
                            systemImage: "person.crop.circle.badge.exclamationmark"
                        )
                    }
                }
                Button(action: onReconnect) {
                    Label(
                        lang.t("Reconnect \(offline.hostName)", "重新连接 \(offline.hostName)"),
                        systemImage: "bolt.horizontal.circle"
                    )
                }
            } header: {
                Text(offline.hint)
            }
        } else if snapshot.isLate {
            Section {
                Button(action: onRetry) {
                    Label(PocketIonWords.retry(lang), systemImage: "arrow.clockwise")
                }
                .accessibilityIdentifier("host-option-retry")
            }
        }

        Section {
            Button {
                onSelect(.allHosts)
            } label: {
                Label {
                    Text(lang.t("All Hosts (Cloud & Local)", "全部主机（云端与本地）"))
                } icon: {
                    scopeIcon("square.stack.3d.up", isSelected: snapshot.isAllHostsSelected)
                }
            }
            .accessibilityAddTraits(snapshot.isAllHostsSelected ? .isSelected : [])

            Button {
                onSelect(.antigravityCloud)
            } label: {
                Label {
                    Text(lang.t("Antigravity (Cloud)", "Antigravity（云端）"))
                } icon: {
                    scopeIcon("cloud", isSelected: snapshot.isCloudSelected)
                }
            }
            .accessibilityAddTraits(snapshot.isCloudSelected ? .isSelected : [])

            ForEach(snapshot.hosts) { host in
                Button {
                    onSelect(host.target)
                } label: {
                    Label {
                        Text(host.title)
                        if let subtitle = host.subtitle {
                            Text(subtitle)
                        }
                    } icon: {
                        deviceIcon(host)
                    }
                }
                .accessibilityLabel(host.accessibilityLabel)
                .accessibilityAddTraits(host.isSelected ? .isSelected : [])
            }
        }
    }

    @ViewBuilder
    private func scopeIcon(_ symbol: String, isSelected: Bool) -> some View {
        #if canImport(UIKit)
        if isSelected,
           let uiImage = DeviceStatusMenuIconRenderer.selectedSymbolImage(
               systemName: "\(symbol).fill",
               isDark: snapshot.isDark,
               scale: snapshot.displayScale
           ) {
            Image(uiImage: uiImage)
                .renderingMode(.original)
        } else {
            Image(systemName: isSelected ? "\(symbol).fill" : symbol)
        }
        #else
        Image(systemName: isSelected ? "\(symbol).fill" : symbol)
        #endif
    }

    @ViewBuilder
    private func deviceIcon(_ host: HomeHostMenuSnapshot.Host) -> some View {
        #if canImport(UIKit)
        Image(
            uiImage: DeviceStatusMenuIconRenderer.image(
                isOnline: host.isOnline,
                isSelected: host.isSelected,
                delayed: host.isSyncDelayed,
                isDark: snapshot.isDark,
                scale: snapshot.displayScale
            )
        )
        .renderingMode(.original)
        #else
        Image(systemName: host.isOnline ? "laptopcomputer" : "laptopcomputer.slash")
        #endif
    }
}
