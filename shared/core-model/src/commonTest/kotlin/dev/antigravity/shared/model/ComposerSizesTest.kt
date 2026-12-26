package dev.antigravity.shared.model

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The composer's sizes hang together (`v2-ds-composer-model`). One of them changed alone would move the row. */
class ComposerSizesTest {
    @Test
    fun oneLineIsAsHighAsTheButtonAndItsDistances() {
        assertEquals(UeSpec.Composer.HEIGHT, UeSpec.Composer.BUTTON + 2 * UeSpec.Composer.INSET)
    }

    @Test
    fun theCornerFollowsTheButton() {
        assertEquals(UeSpec.Composer.CORNER, UeSpec.Composer.BUTTON / 2 + UeSpec.Composer.INSET)
    }

    @Test
    fun theCircleFitsInTheRoomOfTheButton() {
        assertTrue(UeSpec.Composer.CIRCLE <= UeSpec.Composer.BUTTON)
    }
}
