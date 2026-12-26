package dev.antigravity.shared.model

import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

// How the app's first picture, the launch screen, opens into Home (`v2-ds-launch-motion`). Milliseconds since the first
// picture, degrees clockwise from three o'clock, lengths in the caller's own unit.
// `LaunchPlan.swift` is its twin: same names, same rules, same reference values in the tests.

/** What a start shows over the first page. */
public enum class LaunchShow {
    /** The page is there at once. */
    NOTHING,

    /** The launch picture stays until the stored data is there, then it fades. */
    FADE,

    /** The ring turns, comes off and opens Home. */
    OPEN,
    ;

    public companion object {
        /**
         * [isFirst]: the first page of this process, never a second window or a return to the app.
         * [isStaged]: verify and showcase scenes and UI tests.
         */
        public fun of(
            isFirst: Boolean,
            startedInBackground: Boolean,
            isStaged: Boolean,
            page: LaunchPage,
            reduceMotion: Boolean,
        ): LaunchShow = when {
            !isFirst || startedInBackground || isStaged -> NOTHING
            page == LaunchPage.OTHER || reduceMotion -> FADE
            else -> OPEN
        }
    }
}

/** The page on top when the app opens. */
public enum class LaunchPage { HOME, WELCOME, OTHER }

/** Where an ion lands. */
public enum class LaunchMarkKind {
    /** Swells once. */
    DOT,

    /** Springs up: an icon, or the ring of a computer that is still connecting. */
    ICON,
}

/** A mark on Home that an ion turns into. [x], [y]: its middle, in Home's own space, before Home is scaled. */
public data class LaunchMark(
    /** 0 is the computer's, then the rows from the top. */
    val order: Int,
    val x: Float,
    val y: Float,
    val kind: LaunchMarkKind,
)

/** A point from the middle of the ring. */
public data class LaunchPoint(val x: Float, val y: Float)

public object LaunchPlan {
    private val M = UeSpec.Motion.Launch

    /** Where the ring's line starts and how far it goes, when it hasn't turned. */
    public const val RING_START: Float = -25f
    public const val RING_SWEEP: Float = 305f

    /** The middle of the ring's gap. */
    public const val GAP: Float = RING_START - (360f - RING_SWEEP) / 2f

    /** Where on the ring each ion starts, clockwise from the gap: far enough apart not to touch. */
    private val BEGIN = floatArrayOf(0f, M.ION_FIRST, M.ION_SECOND, M.ION_THIRD)

    /**
     * When it goes. [readyAt]: one frame after the stored data was there, null while it isn't.
     * Opening shows the first round of the ring; a fade has nothing to show and goes with the data.
     */
    public fun goAt(show: LaunchShow, readyAt: Float?): Float {
        val data = minOf(readyAt ?: M.LATEST.toFloat(), M.LATEST.toFloat())
        return if (show == LaunchShow.OPEN) maxOf(data, M.GO.toFloat()) else maxOf(data, 0f)
    }

    /** The marks that get an ion: the computer's, then the first three rows. Welcome has none. */
    public fun ions(marks: List<LaunchMark>, page: LaunchPage): List<LaunchMark> =
        if (page != LaunchPage.HOME) emptyList() else marks.sortedBy { it.order }.take(M.ION_MOST)

    /** The launch picture under [LaunchShow.FADE], [sinceGo] after go. */
    public fun fade(sinceGo: Float): Float = 1f - smooth(0f, M.FADE.toFloat(), sinceGo)

    // ---------------------------------------------------------------- marks and Home, after the ring

    /** A mark, [sinceLanding] of its ion. 0 before. */
    public fun markScale(kind: LaunchMarkKind, sinceLanding: Float): Float = when {
        sinceLanding < 0f -> 0f
        kind == LaunchMarkKind.DOT ->
            1f + (M.SWELL - 1f) * sin(PI * share(sinceLanding, M.SWELL_TIME)).toFloat()
        else -> lerp(M.ICON_SCALE, 1f, spring(sinceLanding, UeSpec.Motion.Spring.ICON_STIFFNESS, UeSpec.Motion.Spring.ICON_DAMPING))
    }

    /** Home, from inside to its size. */
    public fun homeScale(sinceGo: Float): Float = lerp(
        M.HOME_SCALE,
        1f,
        spring(sinceGo - M.HOME_AFTER, UeSpec.Motion.Spring.HOME_STIFFNESS, UeSpec.Motion.Spring.HOME_DAMPING),
    )

    /** The ring of the mark on Home: one round into its place. */
    public fun badgeTurn(sinceGo: Float): Float =
        360f * (curve(UeSpec.Motion.Curve.settle, share(sinceGo - M.BADGE_AFTER, M.BADGE)) - 1f)

    // ---------------------------------------------------------------- the launch picture itself

    /** The launch colour inside the ring. */
    public fun colour(sinceGo: Float): Float = 1f - smooth(M.COLOUR_FROM.toFloat(), M.COLOUR_TO.toFloat(), sinceGo)

    public fun words(sinceGo: Float): Float = 1f - smooth(0f, M.WORDS_OUT.toFloat(), sinceGo)

    /** The prompt, with the mark's press until go. */
    public fun promptScale(ms: Float, go: Float?): Float =
        press(ms).let { if (go == null || ms <= go) it else lerp(it, M.PROMPT_SCALE, smooth(0f, M.PROMPT_OUT.toFloat(), ms - go)) }

    public fun prompt(sinceGo: Float): Float = 1f - smooth(0f, M.PROMPT_OUT.toFloat(), sinceGo)

    /** Android's disc, with the mark's press until go. */
    public fun discScale(ms: Float, go: Float?): Float =
        press(ms).let { if (go == null || ms <= go) it else lerp(it, M.DISC_SCALE, smooth(0f, M.DISC_OUT.toFloat(), ms - go)) }

    public fun disc(sinceGo: Float): Float = 1f - smooth(0f, M.DISC_OUT.toFloat(), sinceGo)

    /** The whole mark is pressed a little before the ring comes off. */
    public fun press(ms: Float): Float = lerp(1f, M.PRESS_SCALE, smooth(0f, M.PRESS.toFloat(), ms))

    /** How much of the hole's radius is quite clear. A soft edge from black to white looks like smoke. */
    public fun holeClear(sameAppearance: Boolean): Float = if (sameAppearance) M.HOLE_CLEAR else M.HOLE_CLEAR_OTHER

    /** From here on the ring is outside the screen and the overlay goes. */
    public fun isOpen(sinceGo: Float): Boolean = sinceGo >= M.WIDEN

    /** Home and all its marks stand still: whatever scaled or hid them is taken off. */
    public fun isDone(sinceGo: Float): Boolean = sinceGo >= M.DONE

    // ---------------------------------------------------------------- turning

    /**
     * How far the ring has turned. [go] is null while it waits: when its first round has slowed down to 900 ms a round it
     * keeps that speed, so it never stands still.
     */
    public fun turn(ms: Float, go: Float?): Float {
        if (go == null || ms <= go) return waitingTurn(ms)
        val more = M.TURN_MORE * curve(UeSpec.Motion.Curve.away, share(ms - go, M.WIDEN))
        if (go <= M.GO) return waitingCurve(ms) + more
        val left = 1f - share(ms - go, M.TURN_AFTER)
        return waitingTurn(go) + ROUND_SPEED * M.TURN_AFTER / 2f * (1f - left * left) + more
    }

    private val firstRound = (M.GO + M.TURN_AFTER).toFloat()
    private const val ROUND_SPEED: Float = 360f / UeSpec.Motion.Launch.ROUND

    private fun waitingCurve(ms: Float): Float = 360f * curve(UeSpec.Motion.Curve.turn, (ms / firstRound).coerceIn(0f, 1f))

    private fun waitingTurn(ms: Float): Float =
        if (ms <= handover) waitingCurve(ms) else waitingCurve(handover) + ROUND_SPEED * (ms - handover)

    /** Where the first round has slowed down to the speed of the next ones. */
    private val handover: Float by lazy {
        var from = firstRound / 2f
        var to = firstRound
        repeat(16) {
            val middle = (from + to) / 2f
            if (waitingCurve(middle + 1f) - waitingCurve(middle - 1f) > 2f * ROUND_SPEED) from = middle else to = middle
        }
        to
    }

    // ---------------------------------------------------------------- helpers

    internal fun share(ms: Float, length: Int): Float = (ms / length).coerceIn(0f, 1f)

    internal fun lerp(from: Float, to: Float, x: Float): Float = from + (to - from) * x

    internal fun smooth(from: Float, to: Float, ms: Float): Float =
        ((ms - from) / (to - from)).coerceIn(0f, 1f).let { it * it * (3f - 2f * it) }

    /** A spring from 0 to 1, let go at 0 ms. */
    internal fun spring(ms: Float, stiffness: Float, damping: Float): Float {
        if (ms <= 0f) return 0f
        val w = sqrt(stiffness.toDouble())
        val t = ms / 1_000.0
        if (damping >= 1f) return (1.0 - (1.0 + w * t) * exp(-w * t)).toFloat()
        val d = w * sqrt(1.0 - damping * damping)
        return (1.0 - exp(-damping * w * t) * (cos(d * t) + damping * w / d * sin(d * t))).toFloat()
    }

    /** y of a cubic curve at [x]. Halving instead of Newton: `turn` is flat at both ends. */
    internal fun curve(c: List<Float>, x: Float): Float {
        if (x <= 0f) return 0f
        if (x >= 1f) return 1f
        fun at(a: Float, b: Float, t: Double): Double = 3 * (1 - t) * (1 - t) * t * a + 3 * (1 - t) * t * t * b + t * t * t
        var low = 0.0
        var high = 1.0
        repeat(24) {
            val t = (low + high) / 2
            if (at(c[0], c[2], t) < x) low = t else high = t
        }
        return at(c[1], c[3], (low + high) / 2).toFloat()
    }

    internal fun beginOf(ion: Int): Float = BEGIN[ion]
}

/**
 * The ring once it is known when it goes: its size at every moment, and the way of the ions on it.
 * [startRadius] and [startLine]: the launch picture's own. [reach]: from the ring's middle to the farthest corner.
 */
public class LaunchRing(
    public val startRadius: Float,
    public val startLine: Float,
    public val reach: Float,
    /** Null while it waits for the stored data. */
    public val go: Float?,
) {
    private val pressed = startRadius * UeSpec.Motion.Launch.PRESS_SCALE
    private val end = reach + UeSpec.Motion.Launch.BEYOND

    public fun radius(ms: Float): Float {
        if (go == null || ms <= go) return startRadius * LaunchPlan.press(ms)
        val x = LaunchPlan.curve(UeSpec.Motion.Curve.widen, LaunchPlan.share(ms - go, UeSpec.Motion.Launch.WIDEN))
        return pressed * (end / pressed).pow(x)
    }

    public fun line(ms: Float): Float {
        if (go == null || ms <= go) return startLine * LaunchPlan.press(ms)
        val thin = UeSpec.Motion.Launch.LINE
        return thin + (startLine * UeSpec.Motion.Launch.PRESS_SCALE - thin) * (pressed / radius(ms)).pow(UeSpec.Motion.Launch.LINE_THINS)
    }

    /** When the ring reaches the mark at ([x], [y]) from its middle, with Home as large as it is then. */
    public fun landsAt(x: Float, y: Float): Float {
        val go = requireNotNull(go) { "The ring is still waiting" }
        val far = hypot(x, y)
        fun isThere(ms: Float) = radius(ms) >= far * LaunchPlan.homeScale(ms - go)
        var to = go
        while (!isThere(to) && to < go + UeSpec.Motion.Launch.WIDEN) to += STEP
        if (to == go) return go
        var from = to - STEP
        repeat(8) {
            val middle = (from + to) / 2f
            if (isThere(middle)) to = middle else from = middle
        }
        return minOf(to, go + UeSpec.Motion.Launch.WIDEN)
    }

    /** Before go only the computer's ion is there. After it has landed there is none. */
    public fun ionScale(ion: Int, ms: Float, landsAt: Float?): Float = when {
        landsAt != null && ms >= landsAt -> 0f
        ion == 0 -> LaunchPlan.smooth(UeSpec.Motion.Launch.ION_FROM.toFloat(), UeSpec.Motion.Launch.ION_TO.toFloat(), ms)
        go == null -> 0f
        else -> LaunchPlan.smooth(0f, UeSpec.Motion.Launch.ION_IN.toFloat(), ms - go)
    }

    /** The computer's ion in the ring's gap, before go. */
    public fun waitingIon(ms: Float): LaunchPoint = at(LaunchPlan.GAP + LaunchPlan.turn(ms, go), radius(ms))

    /**
     * Ion number [ion] on its way to the mark at ([x], [y]) from the ring's middle, which it reaches at [landsAt].
     * It goes round at least half a circle, slower and slower.
     */
    public fun ion(ion: Int, ms: Float, x: Float, y: Float, landsAt: Float): LaunchPoint {
        val go = requireNotNull(go) { "The ring is still waiting" }
        val begin = LaunchPlan.GAP + LaunchPlan.turn(minOf(ms, go), go) + LaunchPlan.beginOf(ion)
        if (ms <= go || landsAt <= go) return at(begin, radius(ms))
        val there = atan2(y, x) * 180f / PI.toFloat()
        val round = (there - begin).mod(360f)
        val way = if (round < 180f) round + 360f else round
        val left = 1f - ((ms - go) / (landsAt - go)).coerceIn(0f, 1f)
        return at(there - way * left.pow(UeSpec.Motion.Launch.ION_SLOWS), radius(ms))
    }

    private fun at(angle: Float, radius: Float): LaunchPoint {
        val a = angle * PI / 180.0
        return LaunchPoint((radius * cos(a)).toFloat(), (radius * sin(a)).toFloat())
    }

    private companion object {
        /** Half a frame. */
        const val STEP = 8f
    }
}
