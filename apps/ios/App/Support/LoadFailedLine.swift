import AntigravityData
import SwiftUI

/// What is on the page stays, and one banner says that it could not be brought up to date.
/// Where nothing is on the page `LoadFailedCard` says it.
struct LoadFailedLine: View {
    let store: AntigravitySessionStore
    let text: String
    let failure: SheetListFailure?
    /// It is tried again: a ring takes the place of the button's word.
    var isWorking = false
    let identifier: String
    let retryIdentifier: String
    let onRetry: () -> Void

    @Environment(\.appLanguage) private var lang
    @State private var isShowingSignIn = false

    var body: some View {
        let asksForSignIn = store.asksForGoogleSignIn(failure)
        PocketIonStatusBanner(
            title: text,
            tone: .warning,
            language: lang,
            accessibilityIdentifier: identifier,
            actionTitle: asksForSignIn ? PocketIonWords.signInToGoogle(lang) : PocketIonWords.retry(lang),
            actionIdentifier: retryIdentifier,
            isActionWorking: isWorking
        ) {
            if asksForSignIn {
                isShowingSignIn = true
            } else {
                onRetry()
            }
        }
        .googleSignInSheet(isPresented: $isShowingSignIn, store: store, onSignedIn: onRetry)
    }
}
