package dev.antigravity.shared.markdown

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class InlineEmbedSizingPolicyTest {

    @Test
    fun maxInlineHeight_scalesToRoughlyOneThirdOfPhoneViewport() {
        assertEquals(284, InlineEmbedSizingPolicy.maxInlineHeight(viewportHeight = 852.0))
        assertEquals(291, InlineEmbedSizingPolicy.maxInlineHeight(viewportHeight = 874.0))
        assertEquals(319, InlineEmbedSizingPolicy.maxInlineHeight(viewportHeight = 956.0))
        assertEquals(305, InlineEmbedSizingPolicy.maxInlineHeight(viewportHeight = 915.0))
    }

    @Test
    fun maxInlineHeight_clampsExtremeViewportsAndRespectsLayoutModes() {
        assertEquals(240, InlineEmbedSizingPolicy.maxInlineHeight(viewportHeight = 667.0))
        assertEquals(420, InlineEmbedSizingPolicy.maxInlineHeight(viewportHeight = 1400.0))

        assertEquals(
            180,
            InlineEmbedSizingPolicy.maxInlineHeight(viewportHeight = 393.0, isCompactVertical = true),
        )
        assertEquals(
            220,
            InlineEmbedSizingPolicy.maxInlineHeight(viewportHeight = 660.0, isCompactVertical = true),
        )
        assertEquals(
            260,
            InlineEmbedSizingPolicy.maxInlineHeight(viewportHeight = 900.0, isCompactVertical = true),
        )

        assertEquals(
            398,
            InlineEmbedSizingPolicy.maxInlineHeight(viewportHeight = 1194.0, isExpandedWorkbench = true),
        )
        assertEquals(
            459,
            InlineEmbedSizingPolicy.maxInlineHeight(viewportHeight = 1376.0, isExpandedWorkbench = true),
        )
        assertEquals(
            480,
            InlineEmbedSizingPolicy.maxInlineHeight(viewportHeight = 1800.0, isExpandedWorkbench = true),
        )
    }

    @Test
    fun maxInlineHeight_fallsBackSafelyForInvalidViewport() {
        assertEquals(284, InlineEmbedSizingPolicy.maxInlineHeight(viewportHeight = 0.0))
        assertEquals(284, InlineEmbedSizingPolicy.maxInlineHeight(viewportHeight = Double.NaN))
        assertEquals(
            200,
            InlineEmbedSizingPolicy.maxInlineHeight(viewportHeight = -10.0, isCompactVertical = true),
        )
        assertEquals(
            380,
            InlineEmbedSizingPolicy.maxInlineHeight(viewportHeight = 0.0, isExpandedWorkbench = true),
        )
    }

    @Test
    fun resolveDisplayHeight_shrinksShortWidgetsAndFlagsTruncationOnlyWhenOverflowing() {
        val unmeasured = InlineEmbedSizingPolicy.resolveDisplayHeight(
            measuredHeight = null,
            maxInlineHeight = 291,
        )
        assertEquals(InlineEmbedSizingPolicy.placeholderHeight(291), unmeasured.displayHeight)
        assertFalse(unmeasured.isTruncated)

        val compact = InlineEmbedSizingPolicy.resolveDisplayHeight(
            measuredHeight = 175.0,
            maxInlineHeight = 291,
        )
        assertEquals(175, compact.displayHeight)
        assertFalse(compact.isTruncated)

        val tiny = InlineEmbedSizingPolicy.resolveDisplayHeight(
            measuredHeight = 64.0,
            maxInlineHeight = 291,
        )
        assertEquals(InlineEmbedSizingPolicy.DEFAULT_MIN_INLINE_HEIGHT, tiny.displayHeight)
        assertFalse(tiny.isTruncated)

        val withinTolerance = InlineEmbedSizingPolicy.resolveDisplayHeight(
            measuredHeight = 295.0,
            maxInlineHeight = 291,
        )
        assertEquals(291, withinTolerance.displayHeight)
        assertFalse(withinTolerance.isTruncated)

        val truncated = InlineEmbedSizingPolicy.resolveDisplayHeight(
            measuredHeight = 460.0,
            maxInlineHeight = 291,
        )
        assertEquals(291, truncated.displayHeight)
        assertTrue(truncated.isTruncated)
    }
}
