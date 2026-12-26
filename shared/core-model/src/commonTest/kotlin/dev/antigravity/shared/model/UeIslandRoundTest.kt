package dev.antigravity.shared.model

import dev.antigravity.shared.model.UeSpec.Mark
import dev.antigravity.shared.model.UeSpec.Motion.Island
import kotlin.test.Test
import kotlin.test.assertTrue

/** The numbers of the round that the mark makes in the Dynamic Island are changed one by one, but have to fit together. */
class UeIslandRoundTest {

    @Test
    fun everyPieceReachesIntoTheNextAndNotPastIt() {
        val piece = Mark.SWEEP / Island.PIECES
        assertTrue(Island.OVERLAP > 0f, "Without an overlap there are thin gaps between the pieces")
        assertTrue(Island.OVERLAP < piece, "A piece of $piece degrees reaches ${Island.OVERLAP} into the next")
    }

    @Test
    fun aPieceIsThinnerByLessThanAPixelOnEachSide() {
        assertTrue(Island.THINNER > 0f, "A piece as wide as the ring makes its soft edges hard")
        assertTrue(Island.THINNER < 2f, "The ring would be seen to grow when all of it comes over the pieces")
    }

    @Test
    fun theWholeRingIsThereOnlyAfterItsLastPiece() {
        val lastPiece = Island.LEAVE + (Island.PIECES - 1) * Island.STEP + Island.PIECE
        val whole = Island.WHOLE + Island.WHOLE_IN
        assertTrue(lastPiece <= whole, "The last piece is there after $lastPiece ms, the whole ring after $whole")
        assertTrue(whole <= Island.ALL && Island.DOT + Island.RIGHT_IN <= Island.ALL, "All of it takes ${Island.ALL} ms")
    }
}
