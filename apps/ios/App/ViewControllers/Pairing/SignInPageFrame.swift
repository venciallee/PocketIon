import AntigravityData
import SwiftUI

/// What can be tapped on the sign-in page.
struct SignInPageActions {
    let close: () -> Void
    let reload: () -> Void
    let useAnotherAccount: () -> Void
    let continueSignIn: () -> Void
    let retry: () -> Void
}

/// Sign in with Google as one page: a bar, and under it Google's page down to the edge. While there is something to wait
/// for a cover lies over that page. `v2-ios-signin*`.
///
/// It gets plain values and the page to show, so pictures and tests need neither a web view nor a network. When to show
/// what is decided in `CloudRelaySignInPage`.
struct SignInPageFrame<Web: View>: View {
    @Environment(\.appLanguage) private var lang

    let stage: CloudRelaySignInPage.Stage
    let address: String
    /// How far the page has loaded, 0 to 1.
    let progress: Double
    let isLoading: Bool
    /// The computer's name as the app has it, also when that is only a placeholder.
    let computer: String?
    let failureCode: String?
    let actions: SignInPageActions
    @ViewBuilder let web: Web

    var body: some View {
        VStack(spacing: 0) {
            SignInHeader(address: address, actions: actions)
                .overlay(alignment: .bottom) { SignInProgressLine(progress: progress, isShown: showsProgress) }

            ZStack {
                web
                    .allowsHitTesting(!stage.hasCover)
                    .accessibilityHidden(stage.hasCover)

                if stage.hasCover {
                    SignInCover(stage: stage, computer: computer, failureCode: failureCode, actions: actions)
                        .transition(.opacity)
                }
            }
            .frame(maxWidth: .infinity, maxHeight: .infinity)
            .animation(.signInCover, value: stage.hasCover)
            // The page goes to the edge of the screen, and makes room for the keyboard by itself.
            .ignoresSafeArea(edges: .bottom)
        }
        .background { AntigravityTheme.surfaceSheet.ignoresSafeArea() }
        .onChange(of: SignInCover.spokenWords(stage, computer: computer, lang), initial: true) { _, words in
            guard let words else { return }
            AccessibilityNotification.Announcement(words).post()
        }
    }

    private var showsProgress: Bool {
        isLoading && stage != .unreachable && stage != .signedInContinue
    }
}

extension View {
    /// One way to come up for the sign-in page and its pictures: full height, closed with its X and never by a swipe.
    func signInPagePresentation() -> some View {
        pocketIonModalSheetPresentation(
            preset: .largeOnly,
            dragIndicator: .hidden,
            disableDuoVerticalBar: true,
            duoPlacement: .centered
        )
        .interactiveDismissDisabled(true)
    }
}

private extension Animation {
    /// The cover comes and goes, and its words change.
    static let signInCover = Animation.easeInOut(duration: PocketIonSpec.Motion.SignIn.cover)
}

// MARK: - Bar

private struct SignInHeader: View {
    @Environment(\.appLanguage) private var lang

    let address: String
    let actions: SignInPageActions

    var body: some View {
        HStack(spacing: PocketIonSpacing.s8) {
            AntigravityGlassIconButton(
                systemImage: "xmark",
                diameter: PocketIonSpec.Button.bar,
                // ui-standard-allow: ios-icon-size the X of this bar, as its board draws it
                iconSize: 17,
                accessibilityLabel: lang.t("Close", "关闭"),
                accessibilityIdentifier: "btn-signin-cancel",
                action: actions.close
            )
            titleAndAddress
            moreMenu
        }
        .padding(.horizontal, PocketIonSpec.Distance.edge)
        .padding(.top, PocketIonSpacing.s16)
        .padding(.bottom, PocketIonSpacing.s12)
    }

    private var titleAndAddress: some View {
        VStack(spacing: 0) {
            Text(CloudRelaySignInWords.title(lang))
                .pocketIonFont(.headline)
                .foregroundStyle(AntigravityTheme.inkReading)
                .multilineTextAlignment(.center)
                .fixedSize(horizontal: false, vertical: true)
                .accessibilityAddTraits(.isHeader)

            HStack(spacing: PocketIonSpacing.s4) {
                Image(systemName: "lock.fill")
                    // ui-standard-allow: ios-icon-size a sign beside small print, no icon
                    .font(.system(size: 11, weight: .semibold))
                    .foregroundStyle(PocketIonAccentSlot.emerald.textColor)
                Text(address)
                    .pocketIonFont(.footnote)
                    .foregroundStyle(AntigravityTheme.inkSecondary)
                    .lineLimit(1)
                    .truncationMode(.middle)
            }
            .accessibilityElement(children: .ignore)
            .accessibilityLabel(lang.t("Address \(address)", "地址 \(address)"))
            .accessibilityAddTraits(.isStaticText)
            .accessibilityIdentifier("signin-address")
        }
        .frame(maxWidth: .infinity)
    }

    private var moreMenu: some View {
        Menu {
            Button(action: actions.reload) {
                Label(CloudRelaySignInWords.reload(lang), systemImage: "arrow.clockwise")
            }
            Button(action: actions.useAnotherAccount) {
                Label(CloudRelaySignInWords.anotherAccount(lang), systemImage: "person.crop.circle")
            }
        } label: {
            Image(systemName: "ellipsis")
                .font(.system(size: PocketIonMetrics.IconSize.toolbar, weight: .semibold))
                .foregroundStyle(AntigravityTheme.inkReading)
                .frame(width: PocketIonSpec.Button.bar, height: PocketIonSpec.Button.bar)
                .antigravityLiquidGlass(in: Circle(), isInteractive: true)
                .contentShape(Circle())
        }
        .buttonStyle(.plain)
        .accessibilityLabel(lang.t("More options", "更多选项"))
        .accessibilityIdentifier("btn-signin-more")
    }
}

/// The bar's lower edge: a hairline, and over it how far the page has loaded.
private struct SignInProgressLine: View {
    @Environment(\.displayScale) private var displayScale
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @State private var shownProgress: Double = 0

    let progress: Double
    let isShown: Bool

    var body: some View {
        ZStack(alignment: .bottomLeading) {
            Rectangle()
                .fill(AntigravityTheme.glassHairline)
                .frame(height: 1 / max(1, displayScale))
            if isShown {
                Rectangle()
                    .fill(PocketIonAccentSlot.ionBlue.swatchColor)
                    .frame(height: PocketIonSpec.SignIn.line)
                    .scaleEffect(x: shownProgress, anchor: .leading)
                    .transition(.opacity)
                    .accessibilityIdentifier("signin-progress")
            }
        }
        .animation(.signInCover, value: isShown)
        .onChange(of: progress, initial: true) { old, new in
            // Only forward is a movement. A new load starts from the left again.
            withAnimation(new > old && !reduceMotion ? .signInCover : nil) { shownProgress = min(max(new, 0), 1) }
        }
        .allowsHitTesting(false)
        .accessibilityHidden(true)
    }
}

// MARK: - Cover

/// One thing to say while there is nothing to do on Google's page: the mark, a line or two, sometimes a button.
struct SignInCover: View {
    @Environment(\.appLanguage) private var lang
    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    let stage: CloudRelaySignInPage.Stage
    let computer: String?
    let failureCode: String?
    let actions: SignInPageActions

    /// What VoiceOver says for the words of `stage`, `nil` when there is no cover.
    static func spokenWords(
        _ stage: CloudRelaySignInPage.Stage,
        computer: String?,
        _ language: AppLanguage
    ) -> String? {
        let words = [
            CloudRelaySignInWords.headline(stage, language),
            CloudRelaySignInWords.line(stage, computer: computer, language),
        ].compactMap { $0 }
        return words.isEmpty ? nil : words.joined(separator: language.t(", ", "，"))
    }

    var body: some View {
        GeometryReader { space in
            ScrollView {
                SignInCoverLayout(minHeight: space.size.height) {
                    column
                        .animation(reduceMotion ? nil : .signInCover, value: stage)
                    ZStack { smallPrint }
                        .animation(.signInCover, value: stage)
                }
                .padding(.horizontal, PocketIonSpec.SignIn.sides)
            }
            .scrollBounceBehavior(.basedOnSize)
        }
        .background(AntigravityTheme.surfaceSheet)
        .contentShape(Rectangle())
        .accessibilityElement(children: .contain)
        .accessibilityIdentifier("signin-cover")
    }

    private var column: some View {
        VStack(spacing: PocketIonSpec.SignIn.underMark) {
            sign
            if stage != .unreachable {
                UsualRingUnderStillMark()
                    .accessibilityHidden(true)
            }
            words
            if let button = CloudRelaySignInWords.button(stage, lang) {
                PocketIonCapsuleButton(
                    button,
                    role: .prominent,
                    size: .large,
                    horizontalPadding: PocketIonSpec.SignIn.buttonSides,
                    accessibilityIdentifier: stage == .unreachable ? "btn-signin-retry" : "btn-signin-continue",
                    action: stage == .unreachable ? actions.retry : actions.continueSignIn
                )
                .transition(.opacity)
            }
        }
        .frame(maxWidth: .infinity)
    }

    private var sign: some View {
        ZStack {
            if stage == .unreachable {
                Image(systemName: "exclamationmark.triangle.fill")
                    .resizable()
                    .scaledToFit()
                    .frame(width: PocketIonSpec.SignIn.warning)
                    .foregroundStyle(PocketIonAccentSlot.amber.textColor)
                    .transition(.opacity)
            } else {
                TurningBrandRing { angle in
                    AntigravityBrandMark(size: PocketIonSpec.SignIn.mark, ringRotation: angle)
                }
                .transition(.opacity)
            }
        }
        .animation(.signInCover, value: stage == .unreachable)
        .accessibilityHidden(true)
    }

    /// Both lines are one thing to VoiceOver. The old words fade while the new ones come.
    private var words: some View {
        let headline = CloudRelaySignInWords.headline(stage, lang)
        let line = CloudRelaySignInWords.line(stage, computer: computer, lang) ?? ""
        return ZStack(alignment: .top) {
            VStack(spacing: PocketIonSpec.SignIn.words) {
                // Without a first line its room stays, so the mark doesn't jump.
                Text(headline ?? " ")
                    .pocketIonFont(.headline)
                    .foregroundStyle(AntigravityTheme.inkReading)
                Text(line)
                    .pocketIonFont(.subhead)
                    .foregroundStyle(AntigravityTheme.inkSecondary)
            }
            .multilineTextAlignment(.center)
            .fixedSize(horizontal: false, vertical: true)
            .id("\(headline ?? "")\n\(line)")
            .transition(.opacity)
        }
        .animation(.signInCover, value: stage)
        .accessibilityElement(children: .ignore)
        .accessibilityLabel(Self.spokenWords(stage, computer: computer, lang) ?? "")
        .accessibilityAddTraits(.isStaticText)
        .accessibilityIdentifier("signin-words")
    }

    /// At the bottom: what happens with the password while Google opens, or the code when it can't be reached.
    @ViewBuilder
    private var smallPrint: some View {
        if let note = CloudRelaySignInWords.note(stage, lang) {
            Text(note)
                .pocketIonFont(.footnote)
                .foregroundStyle(AntigravityTheme.inkSecondary)
                .multilineTextAlignment(.center)
                .fixedSize(horizontal: false, vertical: true)
                .frame(maxWidth: .infinity)
                .transition(.opacity)
                .accessibilityIdentifier("signin-note")
        } else if stage == .unreachable, let failureCode {
            Text(CloudRelaySignInWords.code(failureCode, lang))
                .pocketIonFont(.monoSmall)
                .foregroundStyle(AntigravityTheme.inkSecondary)
                .multilineTextAlignment(.center)
                .fixedSize(horizontal: false, vertical: true)
                .frame(maxWidth: .infinity)
                .transition(.opacity)
                .accessibilityIdentifier("signin-error-code")
        }
    }
}

/// The column a little above the middle of the space, the small print at its bottom. With large text both keep their
/// distance: then the whole gets higher than the space and scrolls. Exactly these two views, the second may be empty.
private struct SignInCoverLayout: Layout {
    let minHeight: CGFloat

    /// The least room above the column, and between the column and the small print.
    private static let gap = PocketIonSpec.SignIn.underMark

    private struct Heights {
        let column: CGFloat
        let print: CGFloat
        var total: CGFloat { column + SignInCoverLayout.gap + footer }
        /// The small print with the room round it, or only the room at the bottom.
        var footer: CGFloat { (print > 0 ? SignInCoverLayout.gap + print : 0) + PocketIonSpec.SignIn.bottom }
    }

    func sizeThatFits(proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) -> CGSize {
        let width = proposal.replacingUnspecifiedDimensions().width
        return CGSize(width: width, height: max(minHeight, heights(width: width, subviews).total))
    }

    func placeSubviews(in bounds: CGRect, proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) {
        guard let column = subviews.first, let print = subviews.last else { return }
        let heights = heights(width: bounds.width, subviews)
        let wanted = bounds.height / 2 - PocketIonSpec.SignIn.higher - heights.column / 2
        let lowest = bounds.height - heights.footer - heights.column
        let size = ProposedViewSize(width: bounds.width, height: nil)
        column.place(
            at: CGPoint(x: bounds.midX, y: bounds.minY + max(Self.gap, min(wanted, lowest))),
            anchor: .top,
            proposal: size
        )
        print.place(
            at: CGPoint(x: bounds.midX, y: bounds.maxY - PocketIonSpec.SignIn.bottom),
            anchor: .bottom,
            proposal: size
        )
    }

    private func heights(width: CGFloat, _ subviews: Subviews) -> Heights {
        let size = ProposedViewSize(width: width, height: nil)
        return Heights(
            column: subviews.first?.sizeThatFits(size).height ?? 0,
            print: subviews.last?.sizeThatFits(size).height ?? 0
        )
    }
}
