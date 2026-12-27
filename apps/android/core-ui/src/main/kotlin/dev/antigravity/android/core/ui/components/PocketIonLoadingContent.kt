package dev.antigravity.android.core.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import dev.antigravity.android.core.ui.theme.LocalPocketIonStyle
import dev.antigravity.shared.model.LoadingPhase
import dev.antigravity.shared.model.UeSpec
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** The one thing to do when a wait gets long: `UeWords.retry` or `UeWords.cancel`. */
@Immutable
data class PocketIonWayOut(val text: String, val onClick: () -> Unit)

/**
 * Waits for [content] the way every page and sheet does (`LoadingPhase`): for 300 ms nothing shows, then
 * [placeholder], after 2 s also what is going on, and after 10 s also a way out. What showed stays for at least
 * 500 ms, and then the content fades in.
 *
 * Pass `isLoading = true` only while there is nothing to show. What is there already stays, and is refreshed in place.
 * Content that makes room for other content (another folder) stays for the 300 ms, too, so [content] keeps what it had.
 *
 * @param atOnce in a sheet: its own way up takes the time in which nothing shows
 * @param says `UeWords.connectingTo(computer, language)`. null where the page says the name of the computer already
 * @param wayOut Retry or Cancel. Leaving the page never stops the work
 * @param placeholder [PocketIonSkeletonListCard] for a list, a ring of `UeSpec.Ring.ALONE` for one thing
 * @param alignment where the placeholder sits in the room it has: in the middle for a ring
 */
@Composable
fun PocketIonLoadingContent(
    isLoading: Boolean,
    modifier: Modifier = Modifier,
    atOnce: Boolean = false,
    says: String? = null,
    wayOut: PocketIonWayOut? = null,
    alignment: Alignment = Alignment.TopCenter,
    placeholder: @Composable () -> Unit,
    content: @Composable () -> Unit,
) {
    val loading = rememberPocketIonLoadingState(isLoading = isLoading, atOnce = atOnce)
    Box(modifier = modifier) {
        if (loading.isWaiting && !loading.keepsContent) {
            PocketIonWaitingRoom(
                loading = loading,
                says = says,
                wayOut = wayOut,
                placeholder = placeholder,
                modifier = Modifier.align(alignment),
            )
        } else {
            Box(modifier = Modifier.graphicsLayer { alpha = loading.contentAlpha }) {
                content()
            }
        }
    }
}

/**
 * What stands in the place of the content while [loading] waits. For lists that can't put their rows into
 * [PocketIonLoadingContent]: one item with this while [PocketIonLoadingState.isWaiting], the rows after that.
 */
@Composable
fun PocketIonWaitingRoom(
    loading: PocketIonLoadingState,
    modifier: Modifier = Modifier,
    says: String? = null,
    wayOut: PocketIonWayOut? = null,
    placeholder: @Composable () -> Unit,
) {
    if (!loading.isShowing) return
    val style = LocalPocketIonStyle.current
    Column(modifier = modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        placeholder()
        if (says != null && loading.phase >= LoadingPhase.SAYS) {
            Text(
                text = says,
                style = style.typography.bodyMedium,
                color = style.colors.inkSecondary,
                textAlign = TextAlign.Center,
                modifier = Modifier
                    .padding(top = style.spacing.s12, start = style.spacing.s16, end = style.spacing.s16)
                    .testTag("loading-says")
                    .semantics { liveRegion = LiveRegionMode.Polite },
            )
        }
        if (wayOut != null && loading.phase >= LoadingPhase.WAY_OUT) {
            PocketIonSecondaryButton(
                text = wayOut.text,
                onClick = {
                    loading.startAgain()
                    wayOut.onClick()
                },
                size = PocketIonButtonSize.REGULAR_48,
                modifier = Modifier
                    .padding(top = style.spacing.s12)
                    .testTag("btn-loading-way-out"),
            )
        }
    }
}

/** How far a wait is, and whether its content may show yet. Made by [rememberPocketIonLoadingState]. */
@Stable
class PocketIonLoadingState internal constructor(
    private val isLoading: Boolean,
    private val wait: LoadingWait,
) {
    /** Nothing has come yet, or it came so soon after the bars that they would flicker. */
    val isWaiting: Boolean get() = isLoading || wait.isHeld

    /** The wait has just begun over content: it stays until the bars come, instead of 300 ms with nothing. */
    internal val keepsContent: Boolean
        get() = isWaiting && wait.hasShownContent && wait.phase == LoadingPhase.NOTHING

    /** The bars or the ring are on the screen. */
    val isShowing: Boolean get() = isWaiting && wait.phase != LoadingPhase.NOTHING

    /** The content has just taken the place of the bars, and [contentAlpha] still changes. */
    val isComingIn: Boolean get() = !isWaiting && wait.phase != LoadingPhase.NOTHING

    /** Read it in a `graphicsLayer`: content that comes after bars fades in. */
    val contentAlpha: Float get() = wait.contentAlpha.value

    internal val phase: LoadingPhase get() = wait.phase

    /** Another try has begun: the words and the way out come back when it, too, takes long. */
    internal fun startAgain() {
        wait.attempt += 1
    }
}

/**
 * @param of what is waited for, on a page that changes from one thing to another: each has a wait of its own.
 * Use this and no `key` around the call: with one, the chat crashed when a conversation and its suggestions came in one step.
 */
@Composable
fun rememberPocketIonLoadingState(isLoading: Boolean, atOnce: Boolean = false, of: Any? = null): PocketIonLoadingState {
    val scope = rememberCoroutineScope()
    val wait = remember(scope, of) { LoadingWait(scope = scope, showsAtOnce = isLoading && atOnce) }

    LaunchedEffect(wait, isLoading, atOnce, wait.attempt) {
        if (isLoading) wait.run(atOnce) else wait.finish()
    }
    return remember(wait, isLoading) { PocketIonLoadingState(isLoading = isLoading, wait = wait) }
}

/** One wait and its clock. The clock is `delay`, so a test can turn it. */
@Stable
internal class LoadingWait(private val scope: CoroutineScope, showsAtOnce: Boolean) {
    var phase by mutableStateOf(if (showsAtOnce) LoadingPhase.SHOWS else LoadingPhase.NOTHING)
        private set
    var isHeld by mutableStateOf(showsAtOnce)
        private set
    var hasShownContent by mutableStateOf(false)
        private set
    var attempt by mutableIntStateOf(0)
    val contentAlpha = Animatable(if (showsAtOnce) 0f else 1f)

    private var isOver = true
    private var hold: Job? = null

    suspend fun run(atOnce: Boolean) {
        // Bars that are still there from a moment ago stay: they don't go and come back.
        val goesOn = !isOver && phase != LoadingPhase.NOTHING
        val neverLeft = goesOn && contentAlpha.value == 0f
        var hasShown = neverLeft
        var waitedMs = if (goesOn) UeSpec.Wait.SHOW else 0L
        isOver = false
        while (true) {
            val now = LoadingPhase.at(waitedMs, atOnce)
            if (now != LoadingPhase.NOTHING && !hasShown) {
                hasShown = true
                holdBars()
            }
            phase = now
            val endsAtMs = now.endsAtMs ?: return
            delay(endsAtMs - waitedMs)
            waitedMs = endsAtMs
        }
    }

    /** What came waits until the bars were there for long enough, fades in, and the next wait starts from nothing. */
    suspend fun finish() {
        if (phase != LoadingPhase.NOTHING) {
            hold?.join()
            withContext(FadesAlways) {
                contentAlpha.animateTo(1f, tween(durationMillis = UeSpec.Motion.Base.FADE))
            }
            phase = LoadingPhase.NOTHING
        }
        hasShownContent = true
        isOver = true
    }

    private suspend fun holdBars() {
        isHeld = true
        contentAlpha.snapTo(0f)
        hold = scope.launch {
            delay(LoadingPhase.holdMs(shownMs = 0L))
            isHeld = false
        }
    }
}

/** A fade is what is left of a movement when animations are off, so this one also runs then. */
private object FadesAlways : MotionDurationScale {
    override val scaleFactor: Float = 1f
}
