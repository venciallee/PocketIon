package dev.antigravity.android.ui.launch

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.center
import androidx.compose.ui.graphics.Color
import dev.antigravity.android.core.ui.components.BRAND_LINE_WIDTH
import dev.antigravity.android.core.ui.components.BRAND_RING_RADIUS
import dev.antigravity.android.core.ui.motion.withUnscaledMotion
import dev.antigravity.shared.model.LaunchMark
import dev.antigravity.shared.model.LaunchPage
import dev.antigravity.shared.model.LaunchPlan
import dev.antigravity.shared.model.LaunchPoint
import dev.antigravity.shared.model.LaunchRing
import dev.antigravity.shared.model.LaunchShow
import dev.antigravity.shared.model.UeSpec
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlin.math.hypot

/** The launch that is going on, for the marks on Home. Null: there is none, and everything is simply there. */
internal val LocalLaunchMotion = staticCompositionLocalOf<LaunchMotion?> { null }

/** What is known when the page is made. */
@Immutable
internal data class LaunchStart(
    /** The first page of this process, and not one that comes back with its state. */
    val isFirst: Boolean,
    val startedInBackground: Boolean,
    /** Verify and showcase scenes. */
    val isStaged: Boolean,
    /** From the launcher. A notification, a link, a share or the widget has something else on top. */
    val isFromIcon: Boolean,
    val reduceMotion: Boolean,
) {
    fun showWith(page: LaunchPage): LaunchShow = LaunchShow.of(
        isFirst = isFirst,
        startedInBackground = startedInBackground,
        isStaged = isStaged,
        page = if (isFromIcon) page else LaunchPage.OTHER,
        reduceMotion = reduceMotion,
    )
}

/** The mark and the words of the system's launch screen, in dp from the page's top left corner. */
@Immutable
internal data class LaunchPicture(
    val middle: Offset,
    /** Across the disc behind the mark. */
    val disc: Float = DISC,
    /** Null: the launch screen has no words, as on Android 10 and 11. */
    val words: Rect? = null,
) {
    /** One step of the mark's grid. */
    val unit: Float get() = disc / DISC * UNIT
    val ringRadius: Float get() = BRAND_RING_RADIUS * unit
    val ringLine: Float get() = BRAND_LINE_WIDTH * unit

    companion object {
        /** The disc and the grid of `ic_splash_foreground` on it. */
        const val DISC: Float = 160f
        private const val UNIT = 5f

        /** `launch_wordmark` and its place in Android's own launch screen. */
        private val Words = Size(200f, 80f)
        private const val WORDS_ABOVE_BOTTOM = 60f

        /** Where Android puts both on a page of this size. Right from the first drawing on, before the system has said it. */
        fun on(screen: Size, hasWords: Boolean) = LaunchPicture(
            middle = screen.center,
            words = if (hasWords) {
                Rect(
                    offset = Offset(screen.center.x - Words.width / 2f, screen.height - WORDS_ABOVE_BOTTOM - Words.height),
                    size = Words,
                )
            } else {
                null
            },
        )
    }
}

/** A mark of Home on its way: from the ring to ([x], [y]) from the ring's middle, where it is at [landsAt]. */
@Immutable
internal data class LaunchIon(
    val owner: Any,
    /** 0 is the computer's, then the rows from the top. */
    val number: Int,
    val mark: LaunchMark,
    val color: Color,
    val x: Float,
    val y: Float,
    val landsAt: Float,
) {
    /** The computer's mark can change its shape on the way; a row keeps its own while others come in above it. */
    fun belongsTo(owner: Any, order: Int): Boolean = if (order == 0) mark.order == 0 else this.owner == owner
}

/**
 * The first second of the app: the launch picture over the first page, when it goes, and what is still on its way then.
 *
 * It decides, [LaunchPlan] has the numbers, [LaunchOverlay] draws. Lengths are dp, times are milliseconds since the
 * system's launch screen went. [clock] is read while drawing and placing, never while composing, so a frame of it
 * composes nothing.
 */
@Stable
internal class LaunchMotion private constructor(
    private val start: LaunchStart,
    show: LaunchShow,
    showsMark: Boolean,
    private val showsWords: Boolean,
    /** Milliseconds since the first frame of the page. */
    private val clock: () -> Float,
) {
    private enum class Phase {
        /** The launch picture covers everything. */
        WAITING,

        /** The ring opens the page. */
        OPENING,

        /** The ring is outside the screen, Home and its marks still move. */
        SETTLING,

        /** What is left of the launch picture fades. */
        FADING,
        OVER,
    }

    private class Reported(val mark: LaunchMark, val color: Color)

    private var phase by mutableStateOf(Phase.WAITING)

    /** On [clock]. Before the system's launch screen is gone the picture stands still. */
    private var zero by mutableFloatStateOf(0f)
    private var hasStarted by mutableStateOf(!start.isFromIcon)
    private var isDataReady = false

    /** It went without a word of the system, whose launch screen can still be there. */
    private var hasGivenUp = false
    private var screen = Size.Zero

    // Whatever is drawn is state: the clock doesn't draw a picture again that stands still.
    private var known: LaunchPicture? by mutableStateOf(null)
    private var ring: LaunchRing? by mutableStateOf(null)
    private var ions: List<LaunchIon> = emptyList()
    private var computerFrom: Float? = null
    private var fadesFrom = 0f
    private val reported = LinkedHashMap<Any, Reported>()

    /** Asked for again at go: another page can be on top by then. */
    var show: LaunchShow = show
        private set

    /** The page on top. */
    var page: LaunchPage by mutableStateOf(if (start.isFromIcon) LaunchPage.HOME else LaunchPage.OTHER)
        private set

    /** One frame after the stored data was there. */
    var readyAt: Float? = null
        private set
    var go: Float? = null
        private set

    /** Android 12 and later can start with the colour alone. */
    var showsMark: Boolean by mutableStateOf(showsMark)
        private set

    /** Since when the picture stands still, because it only fades. Null while the ring turns. */
    private var stillFrom: Float? by mutableStateOf(if (show == LaunchShow.OPEN) null else 0f)

    // ---------------------------------------------------------------- what the pages ask

    /** The launch picture hides the page and takes the finger. From go on the page has it. */
    val isCovering: Boolean get() = phase == Phase.WAITING

    val hasGone: Boolean get() = phase != Phase.WAITING

    val isOverlayShown: Boolean
        get() = phase == Phase.WAITING || phase == Phase.OPENING || phase == Phase.FADING

    /** Home grows and its marks land. */
    val isHomeMoving: Boolean get() = phase == Phase.OPENING || phase == Phase.SETTLING

    val isOver: Boolean get() = phase == Phase.OVER

    val ms: Float get() = if (hasStarted) (clock() - zero).coerceAtLeast(0f) else 0f

    private val sinceGo: Float get() = ms - (go ?: ms)

    val homeScale: Float get() = if (isHomeMoving) LaunchPlan.homeScale(sinceGo) else 1f

    /** Degrees the ring of the mark on Home still has to go. */
    val badgeTurn: Float get() = if (isHomeMoving) LaunchPlan.badgeTurn(sinceGo) else 0f

    /** The mark comes with an ion and isn't on the page before that has landed. */
    fun hasIon(owner: Any, order: Int): Boolean = isHomeMoving && ions.any { it.belongsTo(owner, order) }

    fun markScale(owner: Any, order: Int): Float {
        if (!isHomeMoving) return 1f
        val ion = ions.firstOrNull { it.belongsTo(owner, order) } ?: return 1f
        return LaunchPlan.markScale(ion.mark.kind, ms - ion.landsAt)
    }

    // ---------------------------------------------------------------- what the overlay asks

    /** Where the launch picture is: at its usual place as long as the system has not said it. */
    val picture: LaunchPicture get() = known ?: LaunchPicture.on(screen, hasWords = showsWords)

    val overlayAlpha: Float get() = if (phase == Phase.FADING) LaunchPlan.fade(ms - fadesFrom) else 1f

    /** The moment to draw: a picture that only fades doesn't turn and isn't pressed. */
    val drawnMs: Float get() = stillFrom ?: ms

    /** Null while the picture is whole, and for one that fades as a whole. */
    val drawnGo: Float? get() = ring?.go

    fun drawnRing(): LaunchRing = ring ?: ringOf(go = null)

    /** The ions on the ring at [ms], each with its place from the ring's middle and its size from 0 to 1. */
    fun forEachIon(ms: Float, draw: (Color, LaunchPoint, Float) -> Unit) {
        if (show != LaunchShow.OPEN || stillFrom != null) return
        val ring = drawnRing()
        if (ring.go == null) {
            val computer = computerMark() ?: return
            draw(computer.color, ring.waitingIon(ms), computerScale(ring, ms))
            return
        }
        ions.forEach { ion ->
            if (ms >= ion.landsAt) return@forEach
            val scale = if (ion.number == 0) computerScale(ring, ms) else ring.ionScale(ion.number, ms, ion.landsAt)
            draw(ion.color, ring.ion(ion.number, ms, ion.x, ion.y, ion.landsAt), scale)
        }
    }

    /** It grows when the ring starts, or when Home with its computer is there later than that. */
    private fun computerScale(ring: LaunchRing, ms: Float): Float {
        val late = ((computerFrom ?: 0f) - UeSpec.Motion.Launch.ION_FROM).coerceAtLeast(0f)
        return ring.ionScale(0, ms - late, null)
    }

    private fun computerMark(): Reported? =
        if (page == LaunchPage.HOME) reported.values.firstOrNull { it.mark.order == 0 } else null

    // ---------------------------------------------------------------- what happens

    fun measured(screen: Size) {
        this.screen = screen
    }

    /**
     * The system's launch screen goes, the same picture is under it, and the clock starts.
     * [picture] is null when the system showed no icon: then there is no mark to go on with, and the colour fades.
     */
    fun start(picture: LaunchPicture?) {
        if (hasGivenUp) {
            // Nobody has seen the fade under the system's launch screen, so it begins now.
            hasGivenUp = false
            fadesFrom = ms
            phase = Phase.FADING
        } else if (hasStarted || !isCovering) {
            return
        } else {
            zero = clock()
            hasStarted = true
            if (isDataReady) readyAt = 0f
        }
        known = picture
        if (picture == null) {
            showsMark = false
            onlyFade()
        }
    }

    /** The stored data is there and Home has its layout. */
    fun dataReady() {
        if (isDataReady) return
        isDataReady = true
        if (hasStarted) readyAt = ms
    }

    /** After go another page ends the motion: what is still on its way is there at once. */
    fun pageChanged(page: LaunchPage) {
        if (page == this.page) return
        this.page = page
        when (phase) {
            Phase.WAITING -> if (page == LaunchPage.OTHER) onlyFade()
            Phase.OPENING -> {
                fadesFrom = ms
                phase = Phase.FADING
            }
            Phase.SETTLING -> end()
            Phase.FADING, Phase.OVER -> Unit
        }
    }

    fun wentToBackground() {
        hasGivenUp = false
        end()
    }

    /** A mark of Home says where it is, before Home is scaled. After go only its look can change, not its place. */
    fun report(owner: Any, mark: LaunchMark, color: Color) {
        if (phase == Phase.WAITING) {
            reported[owner] = Reported(mark, color)
            if (mark.order == 0 && computerFrom == null) computerFrom = ms
        } else if (isHomeMoving) {
            ions = ions.map { ion ->
                if (ion.belongsTo(owner, mark.order)) {
                    ion.copy(color = color, mark = ion.mark.copy(kind = mark.kind))
                } else {
                    ion
                }
            }
        }
    }

    /** The mark left the page, or the part of it that can be seen. */
    fun forget(owner: Any) {
        reported.remove(owner)
    }

    /** Does what is due. Once a frame. */
    fun tick() {
        if (phase == Phase.WAITING) goWhenDue()
        if (phase == Phase.OPENING && LaunchPlan.isOpen(sinceGo)) phase = Phase.SETTLING
        if (phase == Phase.SETTLING && LaunchPlan.isDone(sinceGo)) end()
        if (phase == Phase.FADING && LaunchPlan.fade(ms - fadesFrom) <= 0f) end()
    }

    private fun goWhenDue() {
        if (!hasStarted) {
            // The system may never say that its launch screen is gone, or say it late on a busy phone.
            if (clock() < UeSpec.Motion.Launch.LATEST) return
            hasStarted = true
            hasGivenUp = true
            onlyFade()
        }
        val due = LaunchPlan.goAt(show, readyAt)
        // A frame that comes late doesn't skip the beginning.
        if (ms >= due) letGo(maxOf(due, ms - FRAME))
    }

    private fun letGo(at: Float) {
        go = at
        if (show == LaunchShow.OPEN) show = start.showWith(page)
        if (show != LaunchShow.OPEN) {
            onlyFade()
            fadesFrom = at
            phase = Phase.FADING
        } else {
            val opening = ringOf(go = at)
            ring = opening
            ions = ionsOn(opening)
            phase = Phase.OPENING
        }
        reported.clear()
    }

    private fun onlyFade() {
        show = LaunchShow.FADE
        if (stillFrom == null) stillFrom = ms
    }

    private fun end() {
        if (go == null) go = ms
        reported.clear()
        ions = emptyList()
        phase = Phase.OVER
    }

    private fun ringOf(go: Float?): LaunchRing {
        val picture = picture
        val middle = picture.middle
        return LaunchRing(
            startRadius = picture.ringRadius,
            startLine = picture.ringLine,
            reach = hypot(maxOf(middle.x, screen.width - middle.x), maxOf(middle.y, screen.height - middle.y)),
            go = go,
        )
    }

    private fun ionsOn(ring: LaunchRing): List<LaunchIon> {
        val marks = reported.entries.distinctBy { it.value.mark.order }.associateBy { it.value.mark.order }
        val chosen = LaunchPlan.ions(marks.values.map { it.value.mark }, page)
        // Number 0 is only ever the computer's.
        val first = if (chosen.firstOrNull()?.order == 0) 0 else 1
        val middle = picture.middle
        return chosen.take(UeSpec.Motion.Launch.ION_MOST - first).mapIndexed { index, mark ->
            val (owner, report) = marks.getValue(mark.order)
            val x = mark.x - middle.x
            val y = mark.y - middle.y
            LaunchIon(
                owner = owner,
                number = first + index,
                mark = mark,
                color = report.color,
                x = x,
                y = y,
                landsAt = ring.landsAt(x, y),
            )
        }
    }

    companion object {
        private const val FRAME = 17f

        /** Null: this start shows nothing. [showsMark], [showsWords]: the system's launch screen had them on it. */
        fun of(start: LaunchStart, showsMark: Boolean, showsWords: Boolean, clock: () -> Float): LaunchMotion? {
            val show = start.showWith(if (start.isFromIcon) LaunchPage.HOME else LaunchPage.OTHER)
            return if (show == LaunchShow.NOTHING) null else LaunchMotion(start, show, showsMark, showsWords, clock)
        }
    }
}

/** The one clock of the launch, from the first frame of the page. It runs whatever the phone's animator scale is. */
@Stable
internal class LaunchClock {
    private val time = Animatable(0f)

    val ms: Float get() = time.value

    /** Until it is cancelled, which is at the end of the motion; or until a time no launch takes. */
    suspend fun run(onFrame: () -> Unit) {
        withUnscaledMotion {
            time.animateTo(LONGEST_MS.toFloat(), tween(LONGEST_MS, easing = LinearEasing)) { onFrame() }
        }
    }

    private companion object {
        const val LONGEST_MS = 60_000
    }
}

/** Only the first page of a process that was started for it shows the launch picture. */
internal class LaunchGate {
    @Volatile
    var startedInBackground: Boolean = false
        private set
    private var isClaimed = false
    private val moving = MutableStateFlow(false)

    /** A launch picture is up or Home is still on its way: what takes the main thread waits. */
    val isMoving: StateFlow<Boolean> = moving.asStateFlow()

    fun launchBegins() {
        moving.value = true
    }

    fun launchIsOver() {
        moving.value = false
    }

    /** [isForPage]: the process was started for a page and not for a service, a widget or a notification. */
    @Synchronized
    fun processStarted(isForPage: Boolean) {
        startedInBackground = !isForPage
        isClaimed = false
        moving.value = false
    }

    /** True for the first page only. */
    @Synchronized
    fun claimFirstPage(): Boolean = !isClaimed.also { isClaimed = true }
}
