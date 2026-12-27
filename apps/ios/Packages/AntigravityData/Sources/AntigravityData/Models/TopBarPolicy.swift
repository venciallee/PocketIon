import CoreGraphics

/// Where the title of a page's top bar goes and how far the page starts under it (`STANDARD.md`, "Top bar").
/// The numbers are in `PocketIonSpec.Bar`. The twin of Kotlin `TopBarPolicy` (`shared/core-model`), except that iOS has
/// its own line between large and very large text, and SwiftUI shrinks a title by a factor.
public enum TopBarPolicy {
    public enum TitlePlace: Sendable {
        /// One line between the buttons. It gets smaller, down to `leastTitleScale`, then it is cut.
        case inBar
        /// Below the buttons, from the edge of the page, with up to `PocketIonSpec.Bar.titleLines` lines.
        case underBar
    }

    /// The computer's capsule on Home is a control, not a title, and doesn't ask: it stays in the bar.
    public static func titlePlace(isAccessibilitySize: Bool) -> TitlePlace {
        isAccessibilitySize ? .underBar : .inBar
    }

    /// The smallest a title gets, as a share of its full size.
    public static let leastTitleScale: CGFloat = PocketIonSpec.Bar.titleLeast / 100

    /// What a page leaves free between the lower edge of its bar and its first thing, so that this is
    /// `PocketIonSpec.Bar.under` under the buttons. The rest is already in the bar.
    /// - Parameter underButtons: what the bar itself has under its buttons.
    public static func contentTop(
        underButtons: CGFloat = (PocketIonSpec.Bar.height - PocketIonSpec.Button.bar) / 2
    ) -> CGFloat {
        max(0, PocketIonSpec.Bar.under - underButtons)
    }
}
