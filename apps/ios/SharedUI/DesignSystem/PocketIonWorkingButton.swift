import AntigravityData
import SwiftUI

/// The words or the glyph of a button. While the button works a ring lies in their place;
/// they keep their room, so the button keeps its size.
struct PocketIonWorkingLabel<Content: View>: View {
    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    private let showsRing: Bool
    private let tint: Color
    private let content: Content

    init(showsRing: Bool, tint: Color, @ViewBuilder content: () -> Content) {
        self.showsRing = showsRing
        self.tint = tint
        self.content = content()
    }

    var body: some View {
        content
            .opacity(showsRing ? 0 : 1)
            .overlay {
                if showsRing {
                    PocketIonRingSpinner(size: PocketIonMetrics.Progress.inlineRingSize, tint: tint)
                        .transition(.opacity)
                        .accessibilityHidden(true)
                        .accessibilityIdentifier("button-working-ring")
                }
            }
            .animation(reduceMotion ? nil : AntigravityMotion.loadingFadeIn(), value: showsRing)
    }
}

extension View {
    /// What every button does while it works: its ring comes and goes in time, a tap does nothing and
    /// doesn't reach what lies behind the button, and VoiceOver says its state.
    func pocketIonWorking(
        _ isWorking: Bool,
        showsRing: Binding<Bool>,
        saying workingLabel: String? = nil,
        touchShape: some Shape = Rectangle()
    ) -> some View {
        modifier(
            PocketIonWorkingModifier(
                isWorking: isWorking,
                showsRing: showsRing,
                workingLabel: workingLabel,
                touchShape: touchShape
            )
        )
    }
}

extension View {
    /// Grey while it can't be used. A button that works keeps its colours.
    func pocketIonDisabledLook(isWorking: Bool = false) -> some View {
        modifier(PocketIonDisabledLook(isWorking: isWorking))
    }
}

private struct PocketIonDisabledLook: ViewModifier {
    @Environment(\.isEnabled) private var isEnabled
    let isWorking: Bool

    func body(content: Content) -> some View {
        content.opacity(WorkingButton.looksDisabled(isEnabled: isEnabled, isWorking: isWorking) ? 0.45 : 1)
    }
}

extension InsettableShape {
    /// A button lower than 44 can be touched a little above and below itself. The page around it doesn't move.
    func pocketIonTouchTarget(height: CGFloat) -> some InsettableShape {
        inset(by: min(0, (height - PocketIonMetrics.minTouchTargetPt) / 2))
    }
}

extension View {
    /// One line. At the accessibility text sizes two, so that a long title isn't cut.
    func pocketIonButtonTitleLines() -> some View {
        modifier(PocketIonButtonTitleLines())
    }
}

private struct PocketIonButtonTitleLines: ViewModifier {
    @Environment(\.dynamicTypeSize) private var dynamicTypeSize

    func body(content: Content) -> some View {
        content
            .lineLimit(dynamicTypeSize.isAccessibilitySize ? 2 : 1)
            .multilineTextAlignment(.center)
    }
}

private struct PocketIonWorkingModifier<TouchShape: Shape>: ViewModifier {
    @Environment(\.appLanguage) private var language

    let isWorking: Bool
    @Binding var showsRing: Bool
    let workingLabel: String?
    let touchShape: TouchShape

    @State private var ringShownAt: ContinuousClock.Instant?

    func body(content: Content) -> some View {
        content
            .overlay {
                // Not `.allowsHitTesting(false)` on the button: the tap would go to the row behind it.
                if isWorking {
                    Color.clear
                        .contentShape(touchShape)
                        .onTapGesture {}
                        .accessibilityHidden(true)
                }
            }
            .accessibilityValue(
                WorkingButton.spokenState(isWorking: isWorking, language: language, saying: workingLabel) ?? ""
            )
            .task(id: isWorking) { await followTheWork() }
    }

    private func followTheWork() async {
        let shownFor = ringShownAt.map { ContinuousClock.now - $0 } ?? .zero
        guard let wait = WorkingButton.changeAfter(
            isWorking: isWorking,
            showsRing: showsRing,
            ringShownFor: shownFor / .seconds(1)
        ) else { return }
        do {
            try await Task.sleep(for: .seconds(wait))
        } catch {
            return // The work started or ended meanwhile, and the next round has the new wait.
        }
        showsRing = isWorking
        ringShownAt = isWorking ? .now : nil
    }
}
