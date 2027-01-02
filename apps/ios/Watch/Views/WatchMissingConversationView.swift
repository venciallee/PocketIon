import AntigravityData
import SwiftUI

/// The Watch doesn't have this conversation. It asks the iPhone first, and never shows another one in its place.
struct WatchMissingConversationView: View {
    let store: WatchAppStore
    let cascadeId: String
    let onBack: () -> Void

    @Environment(\.dismiss) private var dismiss
    @Environment(\.watchLanguage) private var language
    @State private var hasAsked = false

    private var isLoading: Bool { !hasAsked || store.isLoadingSessionDetail(for: cascadeId) }
    private var needsSignIn: Bool { store.detailFailureByCascadeId[cascadeId] == .signInRequired }

    private func handleBack() {
        let hadPath = !store.navigationPath.isEmpty
        onBack()
        if !hadPath {
            dismiss()
        }
    }

    var body: some View {
        WatchFrame(
            title: PocketIonWords.conversation(language),
            leftControl: {
                WatchGlassCircleButton(
                    systemName: "chevron.left",
                    accessibilityLabel: PocketIonWords.back(language),
                    accessibilityId: "watch.nav.back",
                    action: handleBack
                )
            },
            bodyContent: {
                if isLoading {
                    WatchTurningRing()
                        .frame(maxWidth: .infinity)
                        .padding(.top, WatchChatMetrics.wordsLift)
                        .accessibilityElement()
                        .accessibilityLabel(PocketIonWords.loading(PocketIonWords.conversation(language).lowercased(), language))
                        .accessibilityIdentifier("watch.chat.loadingDetail")
                } else {
                    WatchMessageCard(
                        heading: needsSignIn ? PocketIonWords.signInOnIPhone(language) : PocketIonWords.cantShowThis(language),
                        message: needsSignIn
                            ? PocketIonWords.openIPhoneToSignIn(language) : PocketIonWords.openIPhoneThenRetry(language),
                        buttonTitle: PocketIonWords.retry(language),
                        buttonAccessibilityId: "watch.chat.unavailable.retry",
                        buttonAction: ask
                    )
                    .padding(.horizontal, WatchMetrics.shapeEdge)
                    .accessibilityElement(children: .contain)
                    .accessibilityIdentifier("watch.chat.unavailable")
                }
            }
        )
        .onAppear(perform: ask)
        .onChange(of: store.isPhoneReachable) { _, isReachable in
            if isReachable { ask() }
        }
    }

    private func ask() {
        store.requestSessionDetailIfNeeded(for: cascadeId, force: true)
        hasAsked = true
    }
}
