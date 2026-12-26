package dev.antigravity.shared.model

/**
 * A button while it works on what you tapped: a ring takes the place of its words or its glyph, and it keeps its size.
 * Quick work shows no ring, and a ring that shows stays long enough to be seen.
 *
 * Mirrored by `WorkingButton.swift`.
 */
public object WorkingButton {
    /** Milliseconds from now until the ring comes or goes. `null`: what shows is right and stays. */
    public fun changeAfter(isWorking: Boolean, showsRing: Boolean, ringShownFor: Long = 0L): Long? = when {
        isWorking == showsRing -> null
        isWorking -> UeSpec.Wait.SHOW
        else -> (UeSpec.Wait.HOLD - ringShownFor).coerceIn(0L, UeSpec.Wait.HOLD)
    }

    /** One tap is enough: it takes no second one while it works, also before the ring shows. */
    public fun takesTaps(isEnabled: Boolean, isWorking: Boolean): Boolean = isEnabled && !isWorking

    /** Grey means "can't be used now". A button that works has its colours, also when the page turned it off meanwhile. */
    public fun looksDisabled(isEnabled: Boolean, isWorking: Boolean): Boolean = !isEnabled && !isWorking

    /** What VoiceOver and TalkBack say as its state. Its name stays the act: "Save, Working". */
    public fun spokenState(isWorking: Boolean, language: AppLanguage, saying: String? = null): String? =
        if (isWorking) saying ?: UeWords.working(language) else null
}
