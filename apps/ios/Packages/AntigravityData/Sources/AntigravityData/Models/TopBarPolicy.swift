import CoreGraphics

/// Where the title of a page's top bar goes and how far the page starts under it (`STANDARD.md`, "Top bar").
/// The numbers are in `PocketIonSpec.Bar`. Mirrors Kotlin `TopBarPolicy` (`shared/core-model`) case for case.
public enum TopBarPolicy {
    public enum TitlePlace: Sendable {
        /// One line between the buttons. It gets smaller, down to `leastTitleSize`, then it is cut.
        case inBar
        /// Below the buttons, from the edge of the page, with up to `PocketIonSpec.Bar.titleLines` lines.
        case underBar
    }

    /// The computer's capsule on Home is a control, not a title, and doesn't ask: it stays in the bar.
    /// - Parameter textScale: the text size the person has set, 1 is the normal one.
    public static func titlePlace(textScale: CGFloat) -> TitlePlace {
        // Whole percents: 1.15 * 100 is a little under 115.
        Int(textScale * 100 + 0.5) >= Int(PocketIonSpec.Bar.titleUnder) ? .underBar : .inBar
    }

    /// The system's own line between large and very large text. The first accessibility size is 165 percent.
    public static func titlePlace(isAccessibilitySize: Bool) -> TitlePlace {
        isAccessibilitySize ? .underBar : .inBar
    }

    /// The smallest size of a title that is `size` when it has room.
    public static func leastTitleSize(_ size: CGFloat) -> CGFloat {
        size * PocketIonSpec.Bar.titleLeast / 100
    }

    /// What a page leaves free between the lower edge of its bar and its first thing, so that this is
    /// `PocketIonSpec.Bar.under` under the buttons. The rest is already in the bar.
    /// - Parameter underButtons: what the bar itself has under its buttons.
    public static func contentTop(
        underButtons: CGFloat = (PocketIonSpec.Bar.height - PocketIonSpec.Button.bar) / 2
    ) -> CGFloat {
        max(0, PocketIonSpec.Bar.under - underButtons)
    }
}
