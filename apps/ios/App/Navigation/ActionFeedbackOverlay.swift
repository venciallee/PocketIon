import AntigravityData
import SwiftUI
import UIKit

/// The one line that says how an action ended: 10 above the composer in a chat, just above the bottom elsewhere. The app
/// has one over everything. A sheet covers that one, so a sheet that needs it has its own.
struct ActionFeedbackOverlay: View {
    let store: AntigravitySessionStore
    var isInSheet = false
    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    private var language: AppLanguage { store.appearancePreferences.language }

    private var bottomPadding: CGFloat {
        if !isInSheet, case .cascadeChat = store.activeRoute { return 84 }
        return 18
    }

    var body: some View {
        let feedback = store.currentActionFeedback
        ZStack(alignment: .bottom) {
            if let feedback {
                PocketIonToast(
                    feedback: feedback,
                    isChinese: language == .zhHans,
                    onAction: { store.invokeCurrentActionFeedbackAction() },
                    onDismiss: {
                        withAnimation(AntigravityMotion.disclosure(reduceMotion: reduceMotion)) {
                            store.dismissActionFeedback(id: feedback.id)
                        }
                    }
                )
                .padding(.horizontal, PocketIonSpacing.pageMargin)
                .padding(.bottom, bottomPadding)
                .transition(reduceMotion ? .opacity : .move(edge: .bottom).combined(with: .opacity))
            }
        }
        .animation(AntigravityMotion.disclosure(reduceMotion: reduceMotion), value: feedback?.id)
        .onChange(of: feedback?.id) { _, _ in
            // The app's own one has read it aloud already.
            guard !isInSheet, let current = store.currentActionFeedback else { return }
            UIAccessibility.post(notification: .announcement, argument: current.localizedText(isChinese: language == .zhHans))
        }
    }
}
