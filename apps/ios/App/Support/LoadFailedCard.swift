import AntigravityData
import SwiftUI

/// Why nothing is here: the computer refused, can't be reached, or gave nothing. With the one thing to do about it.
/// Where something is on the page `LoadFailedLine` says it. Kotlin twin: `LoadFailedCard` in `WaitingForComputer.kt`.
struct LoadFailedCard: View {
    let store: AntigravitySessionStore
    /// `.refused`, `.offline` or `.failed`.
    let content: PageContent
    let computer: String
    /// “load artifacts” · “加载产物”
    let what: String
    var failure: SheetListFailure?
    /// Why it failed, when `failure` can't say it.
    var failedLine: String?
    /// What can still be done without the computer.
    var offlineLine: String?
    var place: PocketIonStateCardPlace = .page
    var isWorking = false
    var retryIdentifier = "btn-state-action"
    let onRetry: () -> Void

    @Environment(\.appLanguage) private var lang
    @State private var isShowingSignIn = false

    var body: some View {
        PocketIonStateCard(
            systemImage: systemImage,
            slot: content == .offline ? .neutral : .coral,
            title: title,
            message: message,
            actionTitle: asksForGoogleSignIn ? lang.t("Sign in to Google", "重新登录 Google") : PocketIonWords.retry(lang),
            place: place,
            isWorking: isWorking,
            actionIdentifier: retryIdentifier
        ) {
            if asksForGoogleSignIn {
                isShowingSignIn = true
            } else {
                onRetry()
            }
        }
        .googleSignInSheet(isPresented: $isShowingSignIn, store: store, onSignedIn: onRetry)
    }

    /// Over the relay it is this phone's own Google sign-in that ran out, so the way back is here and not on the computer.
    private var asksForGoogleSignIn: Bool {
        content == .failed && failure?.kind == .signIn && failure?.isHostRefusal == false
    }

    private var systemImage: String {
        switch content {
        case .refused: "lock.fill"
        case .offline: "wifi.slash"
        default: "exclamationmark.triangle.fill"
        }
    }

    private var title: String {
        switch content {
        case .refused: PocketIonWords.refusedAccess(computer, lang)
        case .offline: PocketIonWords.isOffline(computer, lang)
        default: PocketIonWords.couldnt(what, lang)
        }
    }

    private var message: String? {
        switch content {
        case .refused: PocketIonWords.signInAgain(computer, lang)
        case .offline: offlineLine
        default:
            failedLine
                ?? failure?.message(computer: computer, language: lang)
                ?? PocketIonWords.didntAnswer(computer, lang)
        }
    }
}
