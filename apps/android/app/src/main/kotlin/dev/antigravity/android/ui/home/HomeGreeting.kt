package dev.antigravity.android.ui.home

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.Measurable
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import dev.antigravity.android.core.ui.components.PocketIonBrandTile
import dev.antigravity.android.core.ui.motion.withUnscaledMotion
import dev.antigravity.android.core.ui.theme.LocalPocketIonStyle
import dev.antigravity.android.ui.launch.LocalLaunchMotion
import dev.antigravity.shared.model.TopBarPolicy
import dev.antigravity.shared.model.UeSpec
import kotlin.math.max
import kotlin.math.roundToInt
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Sizes of Home's greeting in dp, from `v2-and-home`, `v2-and-home-unread` and `v2-ds-home-greeting`.
 */
internal object HomeGreetingMetrics {
    val Edge = 16.dp
    val LargeIcon = UeSpec.Tile.HOME.dp
    val LargeIconRadius = 12.dp

    val IconToHello = 20.dp
    val HelloToHeadline = 8.dp
    val LargeAir = 16.dp
    val LargeListsBottom = 24.dp

    /** From the bar to what stands first, a banner or the small greeting, and from a banner to that greeting. */
    val Top = TopBarPolicy.contentTop().dp
    val SmallToLists = 10.dp
    val SmallListsBottom = 8.dp
}

/**
 * Where Home's greeting stands between large (progress 0: the icon over the text at the left) and small
 * (progress 1: one "Welcome back" line at the top left, no icon and no sum), in pixels.
 *
 * Pure numbers from measured sizes: "Welcome back" goes straight up (`y = p`) and the lists follow
 * with the same `p`. The logo and the big line fade where they stand on their own channel.
 */
@Immutable
internal data class HomeGreetingPath(
    val largeHelloTop: Float,
    val smallHelloTop: Float,
    val largeListsTop: Float,
    val smallListsTop: Float,
) {
    fun helloTop(progress: Float): Float = lerp(largeHelloTop, smallHelloTop, clamp(progress))

    fun listsTop(progress: Float): Float = lerp(largeListsTop, smallListsTop, clamp(progress))

    companion object {
        /** Logo scale from its fade channel (`1` when shown, `Motion.Greeting.SCALE` when gone). */
        fun logoScale(largeAlpha: Float): Float = lerp(UeSpec.Motion.Greeting.SCALE, 1f, clamp(largeAlpha))

        private fun lerp(from: Float, to: Float, t: Float): Float = from + (to - from) * t

        private fun clamp(value: Float): Float = value.coerceIn(0f, 1f)
    }
}

/**
 * Delays and durations for the two greeting channels (`Motion.Greeting`).
 * Delays apply only when starting from rest; mid-flight reversals turn around immediately.
 */
internal object HomeGreetingTiming {
    private const val REST_EPS = 0.001f

    fun moveDelayMs(toSmall: Boolean, progress: Float, largeAlpha: Float): Long =
        if (toSmall && progress <= REST_EPS && largeAlpha > REST_EPS) {
            UeSpec.Motion.Greeting.MOVE_AFTER.toLong()
        } else {
            0L
        }

    fun fadeDelayMs(toSmall: Boolean, progress: Float, largeAlpha: Float): Long =
        if (!toSmall && largeAlpha <= REST_EPS && progress > REST_EPS) {
            UeSpec.Motion.Greeting.IN_AFTER.toLong()
        } else {
            0L
        }

    fun fadeDurationMs(toSmall: Boolean, largeAlpha: Float): Int {
        val distance = if (toSmall) largeAlpha.coerceIn(0f, 1f) else (1f - largeAlpha).coerceIn(0f, 1f)
        val full = if (toSmall) UeSpec.Motion.Greeting.OUT else UeSpec.Motion.Greeting.IN
        return (distance * full).roundToInt()
    }
}

/**
 * Two independent channels drive Home's greeting:
 * - [value]: 0 (large) to 1 (small) for "Welcome back" and the lists (`Motion.Spring.GREETING`).
 * - [largeAlpha]: 1 (shown) to 0 (hidden) for the logo and big line (`Motion.Greeting`).
 *
 * Each turns around smoothly from where it is when interrupted mid-flight.
 */
@Stable
internal class HomeGreetingProgress(isSmall: Boolean) {
    private val progress = Animatable(if (isSmall) 1f else 0f)
    private val large = Animatable(if (isSmall) 0f else 1f)
    private val fade = Animatable(1f)

    /** Read these where things are drawn. */
    val value: Float get() = progress.value
    val largeAlpha: Float get() = large.value
    val logoScale: Float get() = HomeGreetingPath.logoScale(large.value)
    val alpha: Float get() = fade.value

    suspend fun moveTo(isSmall: Boolean, motion: HomeMotion) {
        val targetProgress = if (isSmall) 1f else 0f
        val targetLarge = if (isSmall) 0f else 1f
        if (progress.value == targetProgress && progress.targetValue == targetProgress &&
            large.value == targetLarge && large.targetValue == targetLarge
        ) {
            fade.snapTo(1f)
            return
        }
        when (motion) {
            HomeMotion.FULL -> {
                fade.snapTo(1f)
                val moveDelayMs = HomeGreetingTiming.moveDelayMs(isSmall, progress.value, large.value)
                val fadeDelayMs = HomeGreetingTiming.fadeDelayMs(isSmall, progress.value, large.value)
                val fadeDurationMs = HomeGreetingTiming.fadeDurationMs(isSmall, large.value)
                coroutineScope {
                    launch {
                        if (moveDelayMs > 0L) delay(moveDelayMs)
                        progress.animateTo(
                            targetValue = targetProgress,
                            animationSpec = spring(
                                dampingRatio = UeSpec.Motion.Spring.GREETING_DAMPING,
                                stiffness = UeSpec.Motion.Spring.GREETING_STIFFNESS,
                            ),
                        )
                    }
                    launch {
                        if (fadeDelayMs > 0L) delay(fadeDelayMs)
                        if (fadeDurationMs <= 0) {
                            large.snapTo(targetLarge)
                        } else {
                            large.animateTo(
                                targetValue = targetLarge,
                                animationSpec = tween(fadeDurationMs, easing = LinearEasing),
                            )
                        }
                    }
                }
            }
            HomeMotion.FADE -> {
                fade.snapTo(0f)
                progress.snapTo(targetProgress)
                large.snapTo(targetLarge)
                withUnscaledMotion {
                    fade.animateTo(1f, tween(UeSpec.Motion.Base.FADE, easing = LinearEasing))
                }
            }
            HomeMotion.NONE -> {
                fade.snapTo(1f)
                progress.snapTo(targetProgress)
                large.snapTo(targetLarge)
            }
        }
    }
}

/** The words of the greeting. */
@Immutable
internal data class HomeGreetingText(
    val hello: String,
    val headline: String,
)

/**
 * Home between its bar and its composer: banners, the greeting and the lists.
 *
 * Large with one list or none: the greeting stands in the middle of its room, the lists at the bottom.
 * Small with two or more: one "Welcome back" line stands at the top left, the lists right under it.
 * All of it is measured once, for both ends of the way; the way itself is only translation, scale and
 * alpha in the draw phase.
 *
 * [settleKey]: when it changes (first data, another computer) the greeting has the right size at once.
 */
@Composable
internal fun HomeCanvas(
    isSmall: Boolean,
    greeting: HomeGreetingText?,
    motion: HomeMotion,
    settleKey: Any?,
    modifier: Modifier = Modifier,
    banners: @Composable () -> Unit,
    lists: @Composable () -> Unit,
) {
    val progress = remember(settleKey) { HomeGreetingProgress(isSmall) }
    LaunchedEffect(progress, isSmall, motion) { progress.moveTo(isSmall, motion) }

    Layout(
        contents = listOf(
            banners,
            { Box(Modifier.testTag("home-hero-canvas")) },
            { if (greeting != null) HomeGreetingIcon(isTurnEnabled = !isSmall) },
            { if (greeting != null) HomeGreetingHello(greeting.hello) },
            { if (greeting != null) HomeGreetingHeadline(greeting.headline, isShown = !isSmall) },
            lists,
        ),
        modifier = modifier.fillMaxWidth(),
    ) { (bannerSlot, heroSlot, iconSlot, helloSlot, headlineSlot, listsSlot), constraints ->
        val metrics = HomeGreetingMetrics
        val width = constraints.maxWidth
        val edge = metrics.Edge.roundToPx()
        fun List<Measurable>.one(maxWidth: Int) =
            firstOrNull()?.measure(Constraints(maxWidth = maxWidth.coerceAtLeast(0)))

        val banner = bannerSlot.one(width)
        val icon = iconSlot.one(width)
        val hello = helloSlot.one(width - edge * 2)
        val headline = headlineSlot.one(width - edge * 2)
        val list = listsSlot.one(width)

        val bannerTop = metrics.Top.roundToPx()
        val bannerHeight = banner?.height ?: 0
        val top = if (bannerHeight > 0) bannerTop + bannerHeight else 0
        val listHeight = list?.height ?: 0
        val helloHeight = hello?.height ?: 0
        val largeIcon = icon?.height ?: 0

        // Large
        val helloInLarge = if (icon != null) largeIcon + metrics.IconToHello.roundToPx() else 0
        val headlineInLarge = helloInLarge + helloHeight + metrics.HelloToHeadline.roundToPx()
        val largeHeight = if (icon != null) headlineInLarge + (headline?.height ?: 0) else 0
        val air = metrics.LargeAir.roundToPx()
        val largeListsBottom = if (listHeight > 0) metrics.LargeListsBottom.roundToPx() else 0
        val largeTotal = max(
            constraints.minHeight,
            top + air + largeHeight + air + listHeight + largeListsBottom,
        )
        val largeListsTop = largeTotal - largeListsBottom - listHeight
        val largeTop = top + (largeListsTop - top - largeHeight) / 2

        // Small
        val smallHeight = helloHeight
        val smallTop = top + metrics.Top.roundToPx()
        val smallListsTop = if (icon != null) smallTop + smallHeight + metrics.SmallToLists.roundToPx() else largeListsTop
        val smallTotal = max(
            constraints.minHeight,
            smallListsTop + listHeight + metrics.SmallListsBottom.roundToPx(),
        )

        val path = HomeGreetingPath(
            largeHelloTop = (largeTop + helloInLarge).toFloat(),
            smallHelloTop = smallTop.toFloat(),
            largeListsTop = largeListsTop.toFloat(),
            smallListsTop = smallListsTop.toFloat(),
        )
        val hero = heroSlot.first().measure(
            Constraints.fixed(width, if (isSmall) smallHeight else largeHeight),
        )

        layout(width, if (isSmall) smallTotal else largeTotal) {
            hero.place(0, if (isSmall) smallTop else largeTop)
            banner?.place(0, bannerTop)
            headline?.placeWithLayer(edge, largeTop + headlineInLarge) {
                alpha = progress.largeAlpha * progress.alpha
            }
            list?.placeWithLayer(0, 0) { translationY = path.listsTop(progress.value) }
            hello?.placeWithLayer(edge, 0) {
                translationY = path.helloTop(progress.value)
                alpha = progress.alpha
            }
            icon?.placeWithLayer(edge, largeTop) {
                scaleX = progress.logoScale
                scaleY = progress.logoScale
                alpha = progress.largeAlpha * progress.alpha
            }
        }
    }
}

private operator fun <T> List<T>.component6(): T = get(5)

/** Compose cuts the first and the last line to the letters; the boards have whole lines. */
private val WholeLines = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.None)

/** The mark on its tile. After launch its ring turns into place only when Home has the logo (large). */
@Composable
private fun HomeGreetingIcon(isTurnEnabled: Boolean) {
    val launch = LocalLaunchMotion.current
    PocketIonBrandTile(
        size = HomeGreetingMetrics.LargeIcon,
        cornerRadius = HomeGreetingMetrics.LargeIconRadius,
        ringRotation = { if (isTurnEnabled) launch?.badgeTurn ?: 0f else 0f },
    )
}

@Composable
private fun HomeGreetingHello(text: String) {
    val style = LocalPocketIonStyle.current
    Text(
        text = text,
        style = style.typography.bodyLarge.copy(lineHeightStyle = WholeLines),
        color = style.colors.inkSecondary,
        modifier = Modifier.testTag("home-greeting"),
    )
}

@Composable
private fun HomeGreetingHeadline(text: String, isShown: Boolean) {
    val style = LocalPocketIonStyle.current
    Text(
        text = text,
        style = style.typography.headlineLarge.copy(
            letterSpacing = (-0.01).em,
            fontWeight = FontWeight.Medium,
            lineHeightStyle = WholeLines,
        ),
        color = style.colors.inkReading,
        modifier = Modifier.subtitleSemantics(isShown),
    )
}

/** Only read out when the big greeting is shown. */
private fun Modifier.subtitleSemantics(isShown: Boolean): Modifier =
    if (isShown) testTag("home-greeting-subtitle") else clearAndSetSemantics {}
