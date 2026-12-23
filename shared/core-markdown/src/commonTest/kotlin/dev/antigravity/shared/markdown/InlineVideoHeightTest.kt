package dev.antigravity.shared.markdown

import kotlin.test.Test
import kotlin.test.assertEquals

/** A video in a reply is as tall as an inline page would be. Same cases as the Swift `InlineVideoHeightTests`. */
class InlineVideoHeightTest {

    private val limit = InlineEmbedSizingPolicy.maxInlineHeight(viewportHeight = 852.0)

    private fun height(width: Double, aspectRatio: Double?): Int =
        InlineEmbedSizingPolicy.videoHeight(width, aspectRatio, limit)

    @Test
    fun followsTheProportionsOfTheVideo() {
        assertEquals(204, height(width = 361.0, aspectRatio = 16.0 / 9.0))
        assertEquals(271, height(width = 361.0, aspectRatio = 4.0 / 3.0))
    }

    @Test
    fun staysWithinTheLimitsOfAPage() {
        assertEquals(284, limit)
        assertEquals(limit, height(width = 361.0, aspectRatio = 1.0))
        assertEquals(limit, height(width = 361.0, aspectRatio = 9.0 / 16.0))
        assertEquals(InlineEmbedSizingPolicy.DEFAULT_MIN_INLINE_HEIGHT, height(width = 361.0, aspectRatio = 4.0))
        assertEquals(InlineEmbedSizingPolicy.DEFAULT_MIN_INLINE_HEIGHT, height(width = 361.0, aspectRatio = 40.0))
    }

    @Test
    fun unknownProportionsHaveOneFixedHeight() {
        for (unknown in listOf(null, 0.0, -1.0, Double.NaN, Double.POSITIVE_INFINITY)) {
            assertEquals(InlineEmbedSizingPolicy.UNKNOWN_VIDEO_HEIGHT, height(width = 361.0, aspectRatio = unknown))
        }
        assertEquals(InlineEmbedSizingPolicy.UNKNOWN_VIDEO_HEIGHT, height(width = 0.0, aspectRatio = 1.5))
    }
}
