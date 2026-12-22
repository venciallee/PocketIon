import SwiftUI
import AntigravityData

@main
public struct PocketIonWatchApp: App {
    @Environment(\.scenePhase) private var scenePhase
    @State private var store = WatchAppStore()

    public init() {}

    public var body: some Scene {
        WindowGroup {
            WatchRootContainerView(store: store)
                .preferredColorScheme(.dark)
                .onAppear {
                    WatchLaunchRouteCoordinator.shared.attach(store: store)
                    store.handleWatchSceneDidBecomeActive()
                }
                .onChange(of: scenePhase) { _, newPhase in
                    if newPhase == .active {
                        store.handleWatchSceneDidBecomeActive()
                    }
                }
                .onOpenURL { url in
                    store.handleDeepLinkURL(url)
                }
        }

        #if os(watchOS)
        WKNotificationScene(
            controller: WatchApprovalNotificationController.self,
            category: WatchConnectivityCodec.approvalNotificationCategory
        )
        #endif
    }
}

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
                let alwaysAllowAction: (@MainActor () -> Void)? = approval.allowsAlwaysAllow
                    ? { @MainActor in store.approveCommand(approval, scope: .always) }
                    : nil
                let voiceConfirmAction: (@MainActor () -> Void)? = approval.allowsVoiceConfirmation
                    ? { @MainActor in
                        if store.isApprovalVoiceListening {
                            store.stopApprovalVoiceConfirmation()
                        } else {
                            store.startApprovalVoiceConfirmation(for: approval)
                        }
                    }
                    : nil
                WatchApprovalNotificationView(
                    approval: approval,
                    linkState: store.linkState(for: approval),
                    snapshotGeneratedAt: store.snapshot.generatedAt,
                    isVoiceConfirmListening: store.isApprovalVoiceListening,
                    voiceConfirmCountdownSeconds: store.voiceApprovalCountdownSecondsRemaining,
                    onAllow: { store.approveCommand(approval, scope: .once) },
                    onAlwaysAllow: alwaysAllowAction,
                    onDeny: { store.denyCommand(approval) },
                    onReplyByVoice: { store.replyByVoice(for: approval) },
                    onStartVoiceConfirm: voiceConfirmAction,
                    onCancelVoiceCountdown: { store.cancelVoiceApprovalCountdown() }
                )
                .environment(\.watchOpenOnPhone) { @MainActor in
                    store.openOnPhone(cascadeId: approval.cascadeId, target: .chat)
                }
                .transition(reduceMotion ? .opacity : .opacity.combined(with: .move(edge: .bottom)))
            } else if store.isVoiceSheetPresented {
                WatchVoiceInputView(store: store) {
                    store.dismissVoiceInput()
                }
                .transition(reduceMotion ? .opacity : .opacity.combined(with: .move(edge: .bottom)))
            } else {
                NavigationStack(path: $store.navigationPath) {
                    WatchSessionsListView(store: store)
                        .navigationDestination(for: WatchNavigationDestination.self) { destination in
                            switch destination {
                            case .devices:
                                WatchDevicesView(store: store) {
                                    popNavigation()
                                }
                            case .chat(let cascadeId):
                                WatchChatStreamView(store: store, cascadeId: cascadeId) {
                                    popNavigation()
                                }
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
                }
            }

            if let toast = store.statusToastMessage {
                WatchToast(toast, showsClockIcon: store.statusToastShowsClock)
                    .transition(reduceMotion ? .opacity : .opacity.combined(with: .move(edge: .bottom)))
            }
        }
        .overlay(alignment: .topLeading) {
            if store.isVerificationMode {
                WatchVerificationToastLog(messages: store.verificationToastLog)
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
        .animation(
            WatchMotion.adaptive(WatchMotion.move, reduceMotion: reduceMotion),
            value: store.isVoiceSheetPresented
        )
    }

    private func popNavigation() {
        if !store.navigationPath.isEmpty {
            store.navigationPath.removeLast()
        }
    }
}

/// Invisible record of the toasts shown in verification mode.
private struct WatchVerificationToastLog: View {
    let messages: [String]

    var body: some View {
        Text(" ")
            .watchFont(.glance)
            .opacity(0.01)
            .frame(width: 1, height: 1)
            .clipped()
            .allowsHitTesting(false)
            .accessibilityLabel("Toast log")
            .accessibilityValue(messages.joined(separator: "\n"))
            .accessibilityIdentifier("watch.toast.log")
    }
}
