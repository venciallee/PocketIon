package dev.antigravity.shared.markdown

import kotlin.math.ceil
import kotlin.math.roundToInt

/**
 * Resolved inline display height and truncation state for an embedded HTML/SVG/web card.
 */
public data class InlineEmbedHeightMetrics(
    public val displayHeight: Int,
    public val isTruncated: Boolean,
)

/**
 * Shared sizing policy for inline `<agent-embed>` HTML/SVG/web previews across iOS and Android.
 *
 * Caps inline cards at roughly 1/3 of the viewport height (bounded by sensible ergonomics across
 * compact landscape/folded viewports, standard phones, and expanded tablet workbenches) while
 * letting shorter widgets shrink to their measured content height without bottom fade masks.
 */
public object InlineEmbedSizingPolicy {

    public const val VIEWPORT_HEIGHT_FRACTION: Double = 1.0 / 3.0
    public const val DEFAULT_MIN_INLINE_HEIGHT: Int = 140
    public const val TRUNCATION_TOLERANCE: Int = 4

    public const val COMPACT_MIN_CAP: Int = 180
    public const val COMPACT_MAX_CAP: Int = 260
    public const val COMPACT_FALLBACK_CAP: Int = 200

    public const val STANDARD_MIN_CAP: Int = 240
    public const val STANDARD_MAX_CAP: Int = 420
    public const val STANDARD_FALLBACK_CAP: Int = 284

    public const val EXPANDED_MIN_CAP: Int = 280
    public const val EXPANDED_MAX_CAP: Int = 480
    public const val EXPANDED_FALLBACK_CAP: Int = 380

    public const val PLACEHOLDER_MIN_HEIGHT: Int = 180
    public const val PLACEHOLDER_MAX_HEIGHT: Int = 260
    public const val MAX_MEASURED_CONTENT_HEIGHT: Int = 4000

    /** A video whose proportions nobody knows (yet). */
    public const val UNKNOWN_VIDEO_HEIGHT: Int = 168

    /**
     * Computes the maximum inline body height (in logical pt/dp) for the given viewport height.
     */
    public fun maxInlineHeight(
        viewportHeight: Double,
        isCompactVertical: Boolean = false,
        isExpandedWorkbench: Boolean = false,
    ): Int {
        if (!viewportHeight.isFinite() || viewportHeight <= 0.0) {
            return when {
                isCompactVertical -> COMPACT_FALLBACK_CAP
                isExpandedWorkbench -> EXPANDED_FALLBACK_CAP
                else -> STANDARD_FALLBACK_CAP
            }
        }
        val target = (viewportHeight * VIEWPORT_HEIGHT_FRACTION).roundToInt()
        return when {
            isCompactVertical -> target.coerceIn(COMPACT_MIN_CAP, COMPACT_MAX_CAP)
            isExpandedWorkbench -> target.coerceIn(EXPANDED_MIN_CAP, EXPANDED_MAX_CAP)
            else -> target.coerceIn(STANDARD_MIN_CAP, STANDARD_MAX_CAP)
        }
    }

    /**
     * Streaming/loading placeholder and uncached initial WebView height chosen close to the
     * target cap to minimize layout jump once the widget reports its measured height.
     */
    public fun placeholderHeight(maxInlineHeight: Int): Int {
        val safeMax = maxInlineHeight.coerceAtLeast(DEFAULT_MIN_INLINE_HEIGHT)
        val ideal = (safeMax * 0.78).roundToInt().coerceIn(PLACEHOLDER_MIN_HEIGHT, PLACEHOLDER_MAX_HEIGHT)
        return ideal.coerceAtMost(safeMax).coerceAtLeast(DEFAULT_MIN_INLINE_HEIGHT)
    }

    /**
     * Resolves the inline container height and whether the bottom truncation fade should appear.
     */
    public fun resolveDisplayHeight(
        measuredHeight: Double?,
        maxInlineHeight: Int,
        minInlineHeight: Int = DEFAULT_MIN_INLINE_HEIGHT,
    ): InlineEmbedHeightMetrics {
        val safeMin = minInlineHeight.coerceAtLeast(40)
        val safeMax = maxInlineHeight.coerceAtLeast(safeMin)
        if (measuredHeight == null || !measuredHeight.isFinite() || measuredHeight < 40.0) {
            return InlineEmbedHeightMetrics(
                displayHeight = placeholderHeight(safeMax),
                isTruncated = false,
            )
        }
        val clamped = ceil(measuredHeight).toInt().coerceIn(safeMin, safeMax)
        val isTruncated = measuredHeight > (safeMax + TRUNCATION_TOLERANCE).toDouble()
        return InlineEmbedHeightMetrics(
            displayHeight = clamped,
            isTruncated = isTruncated,
        )
    }

    /**
     * How tall a video is at this width: as its own proportions say, within the limits of a page.
     *
     * @param aspectRatio its width divided by its height, or null if unknown.
     */
    public fun videoHeight(width: Double, aspectRatio: Double?, maxInlineHeight: Int): Int {
        if (aspectRatio == null || !aspectRatio.isFinite() || aspectRatio <= 0.0 || !width.isFinite() || width <= 0.0) {
            return UNKNOWN_VIDEO_HEIGHT
        }
        return resolveDisplayHeight(
            measuredHeight = (width / aspectRatio).coerceAtLeast(DEFAULT_MIN_INLINE_HEIGHT.toDouble()),
            maxInlineHeight = maxInlineHeight,
        ).displayHeight
    }
}
