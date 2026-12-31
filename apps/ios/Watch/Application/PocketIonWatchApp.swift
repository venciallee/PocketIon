import SwiftUI
import AntigravityData
#if canImport(UserNotifications) && os(watchOS)
import UserNotifications
#endif
#if canImport(WidgetKit) && os(watchOS)
import WidgetKit
#endif

@main
public struct PocketIonWatchApp: App {
    @Environment(\.scenePhase) private var scenePhase
    @State private var store = WatchAppStore()

    public init() {
        #if canImport(UserNotifications) && os(watchOS)
        WatchNotificationDelegate.shared.install()
        #endif
    }

    public var body: some Scene {
        WindowGroup {
            WatchRootContainerView(store: store)
                .preferredColorScheme(.dark)
                .onAppear {
                    WatchLaunchRouteCoordinator.shared.attach(store: store)
                    store.handleWatchSceneDidBecomeActive()
                }
                .onChange(of: scenePhase) { _, newPhase in
                    switch newPhase {
                    case .active: store.handleWatchSceneDidBecomeActive()
                    case .background: store.handleWatchSceneDidEnterBackground()
                    default:
                        // The wrist went down, or a call came in: keep what was said.
                        store.voice.interrupt()
                        store.handleWatchSceneDidResignActive()
                    }
                }
                .onOpenURL { url in
                    store.handleDeepLinkURL(url)
                }
                #if canImport(WidgetKit) && os(watchOS)
                .onContinueUserActivity(NSUserActivityTypeLiveActivity) { activity in
                    if let url = activity.webpageURL,
                       let route = WatchDeepLinkRoute.parse(url: url) {
                        store.handleDeepLinkRoute(route)
                    } else {
                        store.handleLiveActivityContinuation()
                    }
                }
                #endif
        }
        .backgroundTask(.watchConnectivity) {
            await store.finishBackgroundDelivery()
        }

        #if os(watchOS)
        WKNotificationScene(
            controller: WatchApprovalNotificationController.self,
            category: WatchConnectivityCodec.approvalNotificationCategory
        )
        #endif
    }
}

#if canImport(UserNotifications) && os(watchOS)
/// Routes watchOS taps on mirrored iPhone notifications directly into the corresponding conversation or approval.
@MainActor
private final class WatchNotificationDelegate: NSObject {
    static let shared = WatchNotificationDelegate()

    private override init() {
        super.init()
    }

    func install() {
        UNUserNotificationCenter.current().delegate = self
    }
}

extension WatchNotificationDelegate: UNUserNotificationCenterDelegate {

    nonisolated func userNotificationCenter(
        _ center: UNUserNotificationCenter,
        willPresent notification: UNNotification
    ) async -> UNNotificationPresentationOptions {
        [.banner, .sound, .list]
    }

    nonisolated func userNotificationCenter(
        _ center: UNUserNotificationCenter,
        didReceive response: UNNotificationResponse
    ) async {
        let content = response.notification.request.content
        let route = WatchDeepLinkRoute.fromNotification(
            userInfo: content.userInfo,
            categoryIdentifier: content.categoryIdentifier,
            actionIdentifier: response.actionIdentifier
        )
        let userText = (response as? UNTextInputNotificationResponse)?.userText
            .trimmingCharacters(in: .whitespacesAndNewlines)
        guard let route else { return }
        await MainActor.run {
            if let text = userText, !text.isEmpty {
                switch route {
                case .voiceReply(let cascadeId):
                    WatchLaunchRouteCoordinator.shared.enqueueReply(cascadeId: cascadeId, text: text)
                    return
                case .newVoiceTask:
                    WatchLaunchRouteCoordinator.shared.enqueueReply(cascadeId: "", text: text)
                    return
                default:
                    break
                }
            }
            WatchLaunchRouteCoordinator.shared.enqueue(route)
        }
    }
}
#endif

/// Root navigation & sheet router hosting all Apple Watch companion screens (`W01`..`W08`).
public struct WatchRootContainerView: View {
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @Bindable public var store: WatchAppStore

    public init(store: WatchAppStore) {
        self.store = store
    }

    public var body: some View {
        ZStack(alignment: .bottom) {
            if let approval = store.activeApprovalSheet {
                WatchApprovalNotificationView(
                    approval: approval,
                    linkState: store.linkState(for: approval),
                    previewHoldProgress: store.sampleHoldProgress,
                    onDismiss: { store.activeApprovalSheet = nil },
                    onAllow: { await store.approveCommand(approval) },
                    onDeny: { await store.denyCommand(approval) }
                )
                // The next request gets a page of its own. A hold, or an answer on its way, doesn't go over to it.
                .id(approval.requestKey)
                .environment(\.watchOpenOnPhone) { @MainActor in
                    store.openOnPhone(cascadeId: approval.cascadeId, target: .chat)
                }
                .transition(reduceMotion ? .opacity : .opacity.combined(with: .move(edge: .bottom)))
            } else {
                NavigationStack(path: $store.navigationPath) {
                    WatchSessionsListView(store: store)
                        .watchPageNow()
                        .navigationDestination(for: WatchNavigationDestination.self) { destination in
                            Group {
                                switch destination {
                                case .devices:
                                    WatchDevicesView(store: store) {
                                        popNavigation()
                                    }
                                    .watchPageNow()
                                case .chat(let cascadeId):
                                    WatchChatStreamView(store: store, cascadeId: cascadeId) {
                                        popNavigation()
                                    }
                                    .watchPageNow()
                                case .artifact(let cascadeId):
                                    WatchArtifactSummaryView(store: store, cascadeId: cascadeId) {
                                        popNavigation()
                                    }
                                case .changes(let cascadeId):
                                    WatchChangedFilesView(store: store, cascadeId: cascadeId) {
                                        popNavigation()
                                    }
                                }
                            }
                            .watchEdgeSwipeBack(isEnabled: !store.voice.isSpeaking) {
                                popNavigation()
                            }
                        }
                }
            }

            if let toast = store.statusToastMessage {
                WatchToast(toast, showsClockIcon: store.statusToastShowsClock)
                    .transition(reduceMotion ? .opacity : .opacity.combined(with: .move(edge: .bottom)))
            }
        }
        .overlay(alignment: .topLeading) {
            if store.isVerificationMode {
                WatchVerificationLog(
                    label: "Toast log",
                    identifier: "watch.toast.log",
                    entries: store.verificationToastLog
                )
                WatchVerificationLog(
                    label: "Name log",
                    identifier: "watch.home.name.log",
                    entries: store.verificationHostNameLog
                )
            }
        }
        .watchBackdrop()
        .animation(
            WatchMotion.adaptive(WatchMotion.move, reduceMotion: reduceMotion),
            value: store.statusToastMessage
        )
        .animation(
            WatchMotion.adaptive(WatchMotion.move, reduceMotion: reduceMotion),
            value: store.activeApprovalSheet?.id
        )
        .environment(store.voice)
        .environment(\.watchLanguage, store.language)
    }

    private func popNavigation() {
        if !store.navigationPath.isEmpty {
            store.navigationPath.removeLast()
        }
    }
}

/// Invisible record of what was on screen only for a few seconds in verification mode.
private struct WatchVerificationLog: View {
    let label: String
    let identifier: String
    let entries: [String]

    var body: some View {
        Text(" ")
            .watchFont(.glance)
            .opacity(0.01)
            .frame(width: 1, height: 1)
            .clipped()
            .allowsHitTesting(false)
            .accessibilityLabel(label)
            .accessibilityValue(entries.joined(separator: "\n"))
            .accessibilityIdentifier(identifier)
    }
}
