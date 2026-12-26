import AntigravityData
import SwiftUI

/// The sign-in page standing still at one stage, for pictures and UI tests: made-up values, a drawn page in Google's
/// place. Never a web view, never a network, nobody signs in.
struct SignInShowcaseScene: View {
    @Environment(\.appLanguage) private var lang

    let stage: CloudRelaySignInPage.Stage
    /// What was tapped, one word after the other. The UI tests read it.
    @State private var taps: [String] = []

    var body: some View {
        AntigravityTheme.canvasObsidian
            .ignoresSafeArea()
            .sheet(isPresented: .constant(true)) { sheet }
    }

    private var sheet: some View {
        SignInPageFrame(
            stage: stage,
            address: "accounts.google.com",
            progress: stage == .signedIn || stage == .signedInContinue ? 0.7 : 0.35,
            // Also when Google can't be reached, where the line must not show although something still loads.
            isLoading: stage != .page,
            computer: "MacBook Pro",
            failureCode: stage == .unreachable ? "-1001" : nil,
            actions: SignInPageActions(
                close: { taps.append("close") },
                reload: { taps.append("reload") },
                useAnotherAccount: { taps.append("another-account") },
                continueSignIn: { taps.append("continue") },
                retry: { taps.append("retry") }
            )
        ) {
            Button { taps.append("page") } label: { standIn }
                .buttonStyle(.plain)
                .accessibilityIdentifier("showcase-signin-page")
        }
        .signInPagePresentation()
        .overlay(alignment: .bottom) {
            Color.clear
                .frame(width: 1, height: 1)
                .allowsHitTesting(false)
                .accessibilityElement()
                .accessibilityIdentifier("showcase-signin-taps")
                .accessibilityLabel(taps.isEmpty ? "none" : taps.joined(separator: " "))
        }
    }

    private var standIn: some View {
        VStack(alignment: .leading, spacing: PocketIonSpacing.s16) {
            Text(lang.t("Google’s own page, not drawn here", "Google 自己的页面，这里不画"))
                .pocketIonFont(.footnoteSemibold)
            bar(width: 180, height: 14)
            bar(width: 290, height: 10)
            bar(width: 230, height: 10)
            Spacer()
            Text(lang.t(
                "It fills everything from the bar to the bottom. Account, password and the second step happen here, "
                    + "with the phone’s own keyboard and password manager.",
                "它从顶栏一直铺到屏幕底边。账号、密码和两步验证都在这里完成，用手机自己的键盘和密码管理器。"
            ))
            .pocketIonFont(.footnote)
        }
        .foregroundStyle(Color(white: 0.38))
        .multilineTextAlignment(.leading)
        .padding(PocketIonSpacing.s24)
        .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .leading)
        .overlay {
            RoundedRectangle(cornerRadius: PocketIonRadii.groupInSheet, style: .continuous)
                .strokeBorder(Color(white: 0.74), style: StrokeStyle(lineWidth: 1.5, dash: [5, 5]))
        }
        .padding([.top, .horizontal], PocketIonSpacing.s16)
        .padding(.bottom, PocketIonSpacing.s32)
        .background(Color.white)
        .contentShape(Rectangle())
    }

    private func bar(width: CGFloat, height: CGFloat) -> some View {
        Capsule()
            .fill(Color(white: 0.87))
            .frame(width: width, height: height)
    }
}
