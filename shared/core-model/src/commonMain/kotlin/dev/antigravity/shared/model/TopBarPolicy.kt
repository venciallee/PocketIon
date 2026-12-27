package dev.antigravity.shared.model

import kotlin.math.max

/**
 * Where the title of a page's top bar goes and how far the page starts under it (`STANDARD.md`, "Top bar").
 * The numbers are in `UeSpec.Bar`. The twin of Swift `TopBarPolicy` (AntigravityData), where the system
 * itself says from which text size on a title goes under the bar.
 */
public object TopBarPolicy {
    public enum class TitlePlace {
        /** One line between the buttons. It gets smaller, down to [leastTitleSize], then it is cut. */
        IN_BAR,

        /** Below the buttons, from the edge of the page, with up to `UeSpec.Bar.TITLE_LINES` lines. */
        UNDER_BAR,
    }

    /**
     * The computer's capsule on Home is a control, not a title, and doesn't ask: it stays in the bar.
     *
     * @param textScale the text size the person has set, 1 is the normal one.
     */
    public fun titlePlace(textScale: Float): TitlePlace =
        // Whole percents: 1.15f * 100 is a little under 115.
        if ((textScale * 100 + 0.5f).toInt() >= UeSpec.Bar.TITLE_UNDER) TitlePlace.UNDER_BAR else TitlePlace.IN_BAR

    /** The smallest size of a title that is [size] when it has room. */
    public fun leastTitleSize(size: Float): Float = size * UeSpec.Bar.TITLE_LEAST / 100

    /**
     * What a page leaves free between the lower edge of its bar and its first thing, so that this is
     * `UeSpec.Bar.UNDER` under the buttons. The rest is already in the bar.
     *
     * @param underButtons what the bar itself has under its buttons.
     */
    public fun contentTop(underButtons: Int = (UeSpec.Bar.HEIGHT - UeSpec.Button.BAR) / 2): Int =
        max(0, UeSpec.Bar.UNDER - underButtons)
}
