package dev.antigravity.android.ui.home

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.Measurable
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import dev.antigravity.android.core.ui.components.PocketIonBrandMark
import dev.antigravity.android.core.ui.motion.AntigravityMotion
import dev.antigravity.android.core.ui.motion.withUnscaledMotion
import dev.antigravity.android.core.ui.theme.LocalPocketIonStyle
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.pow

/** Sizes of Home's greeting in dp (`v2-and-home`, `v2-and-home-running`, `v2-ds-home-greeting`). */
internal object HomeGreetingMetrics {
    val Edge = 16.dp
    val LargeIcon = 48.dp
    val SmallIcon = 40.dp
    val LargeIconRadius = 11.dp
    val LargeMark = 36.dp

    val IconToHello = 20.dp
    val HelloToHeadline = 8.dp
    val LargeAir = 16.dp
    val LargeListsBottom = 24.dp

    val SmallTop = 8.dp
    val SmallIconToText = 14.dp
    val SmallToLists = 10.dp
    val SmallListsBottom = 8.dp
}

/**
 * Where Home's greeting stands between large (progress 0: the icon over the text) and small
 * (progress 1: the icon at the left, the counts beside it), in pixels.
 *
 * Pure numbers from measured sizes, so one path holds for every text size, name and screen: the icon
 * goes in a straight line, "Welcome back" follows under it and tucks in beside it (x = p^2.5,
 * y = p^4), the lists go with the same value. Where the way up is short or the text is tall the text
 * would run into the icon; there it rises later. The lists never run over the text.
 */
@Immutable
internal data class HomeGreetingPath(
    val edge: Float,
    val largeIcon: Float,
    val smallIcon: Float,
    val largeIconTop: Float,
    val smallIconTop: Float,
    val smallTextLeft: Float,
    val largeHelloTop: Float,
    val smallHelloTop: Float,
    /** "Welcome back" and the counts under it. */
    val textHeight: Float,
    val largeListsTop: Float,
    val smallListsTop: Float,
    val listsGap: Float,
) {
    /** 4, more where the text has to wait until it is past the icon. */
    private val rise: Float = resolveRise()

    fun iconScale(progress: Float): Float = lerp(1f, smallIcon / largeIcon, clamp(progress))

    fun iconTop(progress: Float): Float = lerp(largeIconTop, smallIconTop, clamp(progress))

    fun helloLeft(progress: Float): Float = lerp(edge, smallTextLeft, clamp(progress).pow(2.5f))

    fun helloTop(progress: Float): Float = lerp(largeHelloTop, smallHelloTop, clamp(progress).pow(rise))

    fun listsTop(progress: Float): Float {
        val p = clamp(progress)
        val way = lerp(largeListsTop, smallListsTop, p)
        // At both ends the lists are clear of the text by themselves.
        return if (p == 0f || p == 1f) way else max(way, helloTop(p) + textHeight + listsGap)
    }

    private fun isBesideIcon(p: Float): Boolean =
        helloLeft(p) >= edge + largeIcon * iconScale(p) + largeIcon * PASSING_GAP

    /** The text may stand beside the icon only once it is past its right edge; until then it stays below. */
    private fun resolveRise(): Float {
        var clearFrom = 1f
        for (step in PATH_STEPS - 1 downTo 1) {
            val p = step / PATH_STEPS.toFloat()
            if (!isBesideIcon(p)) break
            clearFrom = p
        }
        val way = largeHelloTop - smallHelloTop
        if (clearFrom >= 1f || way <= 0f) return RISE
        val room = largeHelloTop - (iconTop(clearFrom) + largeIcon * iconScale(clearFrom))
        val allowed = room / way
        if (allowed <= 0f || allowed >= 1f) return RISE
        return max(RISE, ln(allowed) / ln(clearFrom))
    }

    companion object {
        private const val RISE = 4f
        private const val PATH_STEPS = 100
        private const val PASSING_GAP = 1f / 24f
        private const val HEADLINE_GONE = 0.3f
        private const val COUNTS_FROM = 0.72f

        /** The big line fades where it stands, gone at 30 % of the way. */
        fun headlineAlpha(progress: Float): Float = clamp(1f - progress / HEADLINE_GONE)

        /** The counts appear over the last quarter. */
        fun countsAlpha(progress: Float): Float = clamp((progress - COUNTS_FROM) / (1f - COUNTS_FROM))

        private fun lerp(from: Float, to: Float, t: Float): Float = from + (to - from) * t

        private fun clamp(value: Float): Float = value.coerceIn(0f, 1f)
    }
}

/** One value from 0 (large) to 1 (small) drives the whole greeting; it turns around from where it is. */
@Stable
internal class HomeGreetingProgress(isSmall: Boolean) {
    private val progress = Animatable(if (isSmall) 1f else 0f)
    private val fade = Animatable(1f)

    /** Read these where things are drawn. */
    val value: Float get() = progress.value
    val alpha: Float get() = fade.value

    suspend fun moveTo(isSmall: Boolean, motion: HomeMotion) {
        val target = if (isSmall) 1f else 0f
        if (progress.value == target && progress.targetValue == target) {
            fade.snapTo(1f)
            return
        }
        when (motion) {
            HomeMotion.FULL -> {
                fade.snapTo(1f)
                progress.animateTo(
                    targetValue = target,
                    animationSpec = AntigravityMotion.responsiveSpring(responseSeconds = 0.4f, dampingFraction = 1f),
                )
            }
            HomeMotion.FADE -> {
                fade.snapTo(0f)
                progress.snapTo(target)
                withUnscaledMotion {
                    fade.animateTo(1f, tween(HomeListTiming.REDUCED_FADE_MS, easing = LinearEasing))
                }
            }
            HomeMotion.NONE -> {
                fade.snapTo(1f)
                progress.snapTo(target)
            }
        }
    }
}

/** The words of the greeting. [counts]: "5 need you · 9 running". */
@Immutable
internal data class HomeGreetingText(
    val hello: String,
    val headline: String,
    val counts: String,
)

/**
 * Home between its bar and its composer: banners, the greeting and the lists.
 *
 * Large with one list or none: the greeting stands in the middle of its room, the lists at the bottom.
 * Small with two or more: the greeting is at the top, the lists right under it. There is one icon and
 * one "Welcome back"; between the two sizes they travel. All of it is measured once, for both ends of
 * the way; the way itself is only translation, scale and alpha in the draw phase.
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
            { if (greeting != null) HomeGreetingIcon() },
            { if (greeting != null) HomeGreetingHello(greeting.hello) },
            { if (greeting != null) HomeGreetingHeadline(greeting.headline, isShown = !isSmall) },
            { if (greeting != null) HomeGreetingCounts(greeting.counts, isShown = isSmall) },
            lists,
        ),
        modifier = modifier.fillMaxWidth(),
    ) { (bannerSlot, heroSlot, iconSlot, helloSlot, headlineSlot, countsSlot, listsSlot), constraints ->
        val metrics = HomeGreetingMetrics
        val width = constraints.maxWidth
        val edge = metrics.Edge.roundToPx()
        val smallTextLeft = edge + metrics.SmallIcon.roundToPx() + metrics.SmallIconToText.roundToPx()
        fun List<Measurable>.one(maxWidth: Int) =
            firstOrNull()?.measure(Constraints(maxWidth = maxWidth.coerceAtLeast(0)))

        val banner = bannerSlot.one(width)
        val icon = iconSlot.one(width)
        // The same width in both sizes: the words never break differently on the way.
        val hello = helloSlot.one(width - smallTextLeft - edge)
        val counts = countsSlot.one(width - smallTextLeft - edge)
        val headline = headlineSlot.one(width - edge * 2)
        val list = listsSlot.one(width)

        val top = banner?.height ?: 0
        val listHeight = list?.height ?: 0
        val textHeight = (hello?.height ?: 0) + (counts?.height ?: 0)
        val largeIcon = icon?.height ?: 0
        val smallIcon = if (icon != null) metrics.SmallIcon.roundToPx() else 0

        // Large
        val helloInLarge = if (icon != null) largeIcon + metrics.IconToHello.roundToPx() else 0
        val headlineInLarge = helloInLarge + (hello?.height ?: 0) + metrics.HelloToHeadline.roundToPx()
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
        val smallHeight = max(smallIcon, textHeight)
        val smallTop = top + metrics.SmallTop.roundToPx()
        val smallListsTop = if (icon != null) smallTop + smallHeight + metrics.SmallToLists.roundToPx() else largeListsTop
        val smallTotal = max(
            constraints.minHeight,
            smallListsTop + listHeight + metrics.SmallListsBottom.roundToPx(),
        )

        val path = HomeGreetingPath(
            edge = edge.toFloat(),
            largeIcon = largeIcon.coerceAtLeast(1).toFloat(),
            smallIcon = smallIcon.toFloat(),
            largeIconTop = largeTop.toFloat(),
            smallIconTop = (smallTop + (smallHeight - smallIcon) / 2).toFloat(),
            smallTextLeft = smallTextLeft.toFloat(),
            largeHelloTop = (largeTop + helloInLarge).toFloat(),
            smallHelloTop = (smallTop + (smallHeight - textHeight) / 2).toFloat(),
            textHeight = textHeight.toFloat(),
            largeListsTop = largeListsTop.toFloat(),
            smallListsTop = smallListsTop.toFloat(),
            listsGap = metrics.SmallToLists.toPx(),
        )
        val hero = heroSlot.first().measure(
            Constraints.fixed(width, if (isSmall) smallHeight else largeHeight),
        )

        layout(width, if (isSmall) smallTotal else largeTotal) {
            hero.place(0, if (isSmall) smallTop else largeTop)
            banner?.place(0, 0)
            headline?.placeWithLayer(edge, largeTop + headlineInLarge) {
                alpha = HomeGreetingPath.headlineAlpha(progress.value) * progress.alpha
            }
            list?.placeWithLayer(0, 0) { translationY = path.listsTop(progress.value) }
            counts?.placeWithLayer(0, 0) {
                translationX = path.helloLeft(progress.value)
                translationY = path.helloTop(progress.value) + (hello?.height ?: 0)
                alpha = HomeGreetingPath.countsAlpha(progress.value) * progress.alpha
            }
            hello?.placeWithLayer(0, 0) {
                translationX = path.helloLeft(progress.value)
                translationY = path.helloTop(progress.value)
                alpha = progress.alpha
            }
            icon?.placeWithLayer(edge, 0) {
                translationY = path.iconTop(progress.value)
                transformOrigin = TransformOrigin(0f, 0f)
                scaleX = path.iconScale(progress.value)
                scaleY = path.iconScale(progress.value)
                alpha = progress.alpha
            }
        }
    }
}

private operator fun <T> List<T>.component6(): T = get(5)
private operator fun <T> List<T>.component7(): T = get(6)

/** Compose cuts the first and the last line to the letters; the boards have whole lines. */
private val WholeLines = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.None)

/** The brand mark on its tile, drawn once at 48 and scaled to 40. */
@Composable
private fun HomeGreetingIcon() {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    val shape = RoundedCornerShape(HomeGreetingMetrics.LargeIconRadius)
    val tile = remember(colors) {
        if (colors.isDark) {
            Brush.verticalGradient(listOf(colors.surfaceElevated, colors.surfaceObsidian))
        } else {
            Brush.verticalGradient(listOf(colors.surfacePopover, colors.surfacePopover))
        }
    }
    Box(
        modifier = Modifier
            .size(HomeGreetingMetrics.LargeIcon)
            .clip(shape)
            .background(tile)
            .border(style.metrics.dividerThickness, colors.cardBorder, shape),
        contentAlignment = Alignment.Center,
    ) {
        PocketIonBrandMark(size = HomeGreetingMetrics.LargeMark, tint = colors.inkReading)
    }
}

@Composable
private fun HomeGreetingHello(text: String) {
    val style = LocalPocketIonStyle.current
    Text(
        text = text,
        style = style.typography.bodyMedium.copy(lineHeightStyle = WholeLines),
        color = style.colors.inkSecondary,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier.testTag("home-greeting"),
    )
}

@Composable
private fun HomeGreetingHeadline(text: String, isShown: Boolean) {
    val style = LocalPocketIonStyle.current
    Text(
        text = text,
        style = style.typography.headlineMedium.copy(
            fontSize = 32.sp,
            lineHeight = 40.sp,
            letterSpacing = (-0.01).em,
            fontWeight = FontWeight.Medium,
            lineHeightStyle = WholeLines,
        ),
        color = style.colors.inkReading,
        modifier = Modifier.subtitleSemantics(isShown),
    )
}

/** 22, or as small as 17 where three counts and a large text size need the room; never two lines. */
@Composable
private fun HomeGreetingCounts(text: String, isShown: Boolean) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    BasicText(
        text = text,
        style = style.typography.titleLarge.copy(
            fontWeight = FontWeight.Medium,
            color = colors.inkReading,
            fontFeatureSettings = "tnum",
            lineHeightStyle = WholeLines,
        ),
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        autoSize = TextAutoSize.StepBased(minFontSize = 17.sp, maxFontSize = 22.sp, stepSize = 0.5.sp),
        modifier = Modifier.subtitleSemantics(isShown),
    )
}

/** Both sizes have a second line; only the one that is there is read out. */
private fun Modifier.subtitleSemantics(isShown: Boolean): Modifier =
    if (isShown) testTag("home-greeting-subtitle") else clearAndSetSemantics {}
